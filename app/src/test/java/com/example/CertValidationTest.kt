package com.example

import com.example.daemon.DynamicCertManager
import com.example.xposed.XposedSecurityPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date

class CertValidationTest {

    @Test
    fun `pinning bypass defaults strictly to false`() {
        assertFalse(
            "Pinning bypass must be OFF by default until the user confirms the warning dialog",
            XposedSecurityPolicy.DEFAULT_BYPASS_PINNING,
        )
    }

    @Test
    fun `valid leaf chain signed by BigEye CA passes strict validation and hostname match`() {
        val (caPem, keyPem) = DynamicCertManager.generateRootCa("BigEye Test CA")
        val manager = DynamicCertManager.fromPem(caPem, keyPem)
        val (_, chain) = manager.getOrCreateLeaf("api.example.com")

        assertTrue(
            DynamicCertManager.isChainSignedByCa(
                chain = chain.toList(),
                caCert = manager.caCert,
                expectedHost = "api.example.com",
            )
        )
        // Wildcard SAN (*.api.example.com) matches single label
        assertTrue(
            DynamicCertManager.isChainSignedByCa(
                chain = chain.toList(),
                caCert = manager.caCert,
                expectedHost = "v2.api.example.com",
            )
        )
        // Multi-label wildcard must NOT match (RFC 6125)
        assertFalse(
            DynamicCertManager.isChainSignedByCa(
                chain = chain.toList(),
                caCert = manager.caCert,
                expectedHost = "a.b.api.example.com",
            )
        )
        // Unrelated host must fail
        assertFalse(
            DynamicCertManager.isChainSignedByCa(
                chain = chain.toList(),
                caCert = manager.caCert,
                expectedHost = "evil.example.org",
            )
        )
    }

    @Test
    fun `forged chain that appends BigEye CA onto untrusted leaf is strictly rejected`() {
        val (bigeyeCaPem, bigeyeKeyPem) = DynamicCertManager.generateRootCa("BigEye CA")
        val bigeyeMgr = DynamicCertManager.fromPem(bigeyeCaPem, bigeyeKeyPem)

        val (rogueCaPem, rogueKeyPem) = DynamicCertManager.generateRootCa("Rogue Attacker CA")
        val rogueMgr = DynamicCertManager.fromPem(rogueCaPem, rogueKeyPem)

        val (_, rogueChain) = rogueMgr.getOrCreateLeaf("bank.example.com")
        // Attacker appends BigEye CA to the end of an untrusted leaf chain
        val forgedChain = listOf(rogueChain[0], bigeyeMgr.caCert)

        assertFalse(
            "Forged chain with appended trusted CA must be rejected",
            DynamicCertManager.isChainSignedByCa(
                chain = forgedChain,
                caCert = bigeyeMgr.caCert,
                expectedHost = "bank.example.com",
            )
        )
    }

    @Test
    fun `CA cert itself presented as leaf at index 0 is rejected`() {
        val (caPem, keyPem) = DynamicCertManager.generateRootCa("BigEye CA")
        val manager = DynamicCertManager.fromPem(caPem, keyPem)

        assertFalse(
            "Root CA presented directly as leaf must fail validation",
            DynamicCertManager.isChainSignedByCa(
                chain = listOf(manager.caCert),
                caCert = manager.caCert,
            )
        )
    }

    @Test
    fun `expired or not-yet-valid leaf is rejected`() {
        val (caPem, keyPem) = DynamicCertManager.generateRootCa("BigEye CA")
        val manager = DynamicCertManager.fromPem(caPem, keyPem)
        val (_, chain) = manager.getOrCreateLeaf("api.example.com")

        val farFuture = Date(System.currentTimeMillis() + 5L * 365L * 86_400_000L)
        assertFalse(
            "Expired leaf cert must be rejected",
            DynamicCertManager.isChainSignedByCa(
                chain = chain.toList(),
                caCert = manager.caCert,
                expectedHost = "api.example.com",
                now = farFuture,
            )
        )
    }

    @Test
    fun `WebView SSL error helper accepts only valid BigEye leaf for matching host`() {
        val (caPem, keyPem) = DynamicCertManager.generateRootCa("BigEye CA")
        val bigeyeMgr = DynamicCertManager.fromPem(caPem, keyPem)
        val (_, validChain) = bigeyeMgr.getOrCreateLeaf("login.example.com")

        val (rogueCaPem, rogueKeyPem) = DynamicCertManager.generateRootCa("Rogue CA")
        val rogueMgr = DynamicCertManager.fromPem(rogueCaPem, rogueKeyPem)
        val (_, rogueChain) = rogueMgr.getOrCreateLeaf("login.example.com")

        assertTrue(
            XposedSecurityPolicy.shouldProceedWebViewSslError(
                leaf = validChain[0],
                bigeyeCa = bigeyeMgr.caCert,
                expectedHost = "login.example.com",
            )
        )
        assertFalse(
            XposedSecurityPolicy.shouldProceedWebViewSslError(
                leaf = validChain[0],
                bigeyeCa = bigeyeMgr.caCert,
                expectedHost = "other.example.com",
            )
        )
        assertFalse(
            XposedSecurityPolicy.shouldProceedWebViewSslError(
                leaf = rogueChain[0],
                bigeyeCa = bigeyeMgr.caCert,
                expectedHost = "login.example.com",
            )
        )
        assertFalse(
            XposedSecurityPolicy.shouldProceedWebViewSslError(
                leaf = null,
                bigeyeCa = bigeyeMgr.caCert,
                expectedHost = "login.example.com",
            )
        )
    }
}
