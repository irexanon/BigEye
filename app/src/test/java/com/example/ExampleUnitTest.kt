package com.example

import com.example.daemon.DnsRelayServer
import com.example.daemon.NetstatsDumpParser
import com.example.data.local.AppInspectionPolicyEntity
import com.example.data.local.DomainRuleEntity
import com.example.root.IptablesController
import com.example.root.SystemCaManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun `system ca install script avoids rm on active mount and uses tmpfs plus nsenter`() {
        val script = SystemCaManager.buildInstallScript(
            sourcePath = "/data/user/0/com.aistudio.bigeye.kqzmrx/files/ca/ab12cd34.0",
            hashName = "ab12cd34.0",
            installBootScript = true,
        )
        assertTrue(script.contains("umount -l"))
        assertTrue(script.contains("mount -t tmpfs tmpfs /system/etc/security/cacerts"))
        assertTrue(script.contains("system_security_cacerts_file"))
        assertTrue(script.contains("mount --bind /system/etc/security/cacerts /apex/com.android.conscrypt/cacerts"))
        assertTrue(script.contains("nsenter --mount=/proc/"))
        assertTrue(script.contains("/data/adb/service.d/bigeye_ca.sh"))
        assertFalse(script.contains("rm -rf /apex/com.android.conscrypt/cacerts"))
    }

    @Test
    fun `netstats dump parser handles Android 14-16 multi-line history and ignores non-uid sections`() {
        val sample = """
            Active interfaces:
              iface=wlan0 ident=[{type=WIFI}]
            Dev statistics:
              iface=wlan0 uid=0
                st=1700000000 rxBytes=999999 txBytes=888888
            UID statistics:
              ident=[{type=WIFI}] uid=10234 set=DEFAULT tag=0x0
                NetworkStatsHistory: bucketDuration=3600
                  st=1700000000 rxBytes=4096 rp=4 txBytes=1024 tp=2
                  st=1700003600 rxBytes=2048 rp=2 txBytes=512 tp=1
              ident=[{type=WIFI}] uid=10234 set=DEFAULT tag=0x1
                NetworkStatsHistory: bucketDuration=3600
                  st=1700000000 rxBytes=4096 txBytes=1024
              ident=[{type=MOBILE}] uid=10300 set=FOREGROUND tag=0x0
                st=1700000000 rb=1500 rp=1 tb=300 tp=1
        """.trimIndent()

        val parsed = NetstatsDumpParser.parseDumpsysNetstats(sample)
        assertEquals(6144L, parsed[10234]?.rxBytes)
        assertEquals(1536L, parsed[10234]?.txBytes)
        assertEquals(1500L, parsed[10300]?.rxBytes)
        assertEquals(300L, parsed[10300]?.txBytes)
        assertFalse(parsed.containsKey(0))
    }

    @Test
    fun `iptables controller builds dual stack rules for uid block, opt-in mitm, and resolved domain ips`() {
        val script = IptablesController.buildApplyScript(
            appUid = 10400,
            proxyPort = 18888,
            dnsPort = 18853,
            globalCaptureAll = false,
            interceptDnsForAll = true,
            policies = listOf(
                AppInspectionPolicyEntity(uid = 10201, packageName = "com.test.blocked", blockNetwork = true),
                AppInspectionPolicyEntity(uid = 10202, packageName = "com.test.inspect", inspectHttps = true, dropQuic = true),
            ),
            domainRules = listOf(
                DomainRuleEntity(uid = 10203, domain = "ads.example.com", resolvedIpsCsv = "93.184.216.34, 2606:2800:220:1:248:1893:25c8:1946"),
            ),
        )
        // UID 10201 blocked on both v4 and v6
        assertTrue(script.contains("iptables -t filter -A BIGEYE_FILTER -m owner --uid-owner 10201 -j REJECT"))
        assertTrue(script.contains("ip6tables -t filter -A BIGEYE_FILTER6 -m owner --uid-owner 10201 -j DROP"))
        // UID 10202 targeted REDIRECT + QUIC drop on v4 and v6
        assertTrue(script.contains("--uid-owner 10202 -p tcp --dport 443 -j REDIRECT --to-ports 18888"))
        assertTrue(script.contains("ip6tables -t filter -A BIGEYE_FILTER6 -m owner --uid-owner 10202 -p udp --dport 443 -j DROP"))
        // Per-domain blocks must NOT drop shared CDN IPs in iptables (enforced via DNS NXDOMAIN + TLS SNI)
        assertFalse(script.contains("-d 93.184.216.34 -j DROP"))
        assertFalse(script.contains("-d 2606:2800:220:1:248:1893:25c8:1946 -j DROP"))
        assertTrue(script.contains("--dport 53 -j REDIRECT --to-ports 18853"))
    }

    @Test
    fun `dns relay parses query domain and constructs valid NXDOMAIN response`() {
        // Minimal DNS query for "api.example.com"
        val query = byteArrayOf(
            0x12, 0x34, // ID
            0x01, 0x00, // Standard query, RD=1
            0x00, 0x01, // QDCOUNT=1
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00, // AN/NS/AR = 0
            3, 'a'.code.toByte(), 'p'.code.toByte(), 'i'.code.toByte(),
            7, 'e'.code.toByte(), 'x'.code.toByte(), 'a'.code.toByte(), 'm'.code.toByte(), 'p'.code.toByte(), 'l'.code.toByte(), 'e'.code.toByte(),
            3, 'c'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(),
            0, // root
            0x00, 0x01, 0x00, 0x01, // Type A, Class IN
        )
        assertEquals("api.example.com", DnsRelayServer.companionParseQueryName(query))

        val nx = DnsRelayServer.companionBuildNxDomain(query)
        assertNotNull(nx)
        assertEquals(0x80, nx!![2].toInt() and 0x80) // QR=1
        assertEquals(0x03, nx[3].toInt() and 0x0F)   // RCODE=3 (NXDOMAIN)
    }

    @Test
    fun `safe lsposed trust engine verifies BigEye-signed leaf chains and rejects foreign CAs`() {
        val (caPem, keyPem) = com.example.daemon.DynamicCertManager.generateRootCa()
        val mgr = com.example.daemon.DynamicCertManager.fromPem(caPem, keyPem)
        val (_, leafChain) = mgr.getOrCreateLeaf("api.example.com")

        // Positive: full chain and leaf-only chain both verified cryptographically against BigEye CA
        assertTrue(com.example.daemon.DynamicCertManager.isChainSignedByCa(leafChain.toList(), mgr.caCert))
        assertTrue(com.example.daemon.DynamicCertManager.isChainSignedByCa(listOf(leafChain.first()), mgr.caCert))

        // Negative: different BigEye CA must NOT verify the foreign leaf
        val (otherPem, otherKey) = com.example.daemon.DynamicCertManager.generateRootCa("Other CA")
        val otherMgr = com.example.daemon.DynamicCertManager.fromPem(otherPem, otherKey)
        assertFalse(com.example.daemon.DynamicCertManager.isChainSignedByCa(leafChain.toList(), otherMgr.caCert))
        assertFalse(com.example.daemon.DynamicCertManager.isChainSignedByCa(leafChain.toList(), null))
    }

    @Test
    fun `system ca uninstall script unmounts apex, system cacerts, and removes boot script`() {
        val script = SystemCaManager.buildUninstallScript("ab12cd34.0")
        assertTrue(script.contains("rm -f /data/adb/service.d/bigeye_ca.sh"))
        assertTrue(script.contains("umount -l /apex/com.android.conscrypt/cacerts"))
        assertTrue(script.contains("umount -l /system/etc/security/cacerts"))
    }
}
