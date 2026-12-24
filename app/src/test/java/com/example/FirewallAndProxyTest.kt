package com.example

import com.example.capture.PcapngWriter
import com.example.daemon.DaemonRule
import com.example.daemon.HttpHeaderEntry
import com.example.daemon.MitmRuleEngine
import com.example.daemon.MutableHttpMessage
import com.example.daemon.NettyMitmServer
import com.example.daemon.ProcNetLookup
import com.example.data.local.AppInspectionPolicyEntity
import com.example.data.local.ConnectionEventEntity
import com.example.data.local.DomainRuleEntity
import com.example.data.local.TrafficFlowEntity
import com.example.privacy.OfflineCountryLookup
import com.example.privacy.PiiCategory
import com.example.privacy.PiiDetector
import com.example.root.IptablesController
import com.example.ui.common.buildCsvExport
import com.example.ui.common.buildHarJson
import com.example.ui.common.encodeHeadersList
import com.example.ui.common.parseHeadersList
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.DeflaterOutputStream
import java.util.zip.GZIPOutputStream

class FirewallAndProxyTest {

    @Test
    fun `dual stack apply script includes IPv4 and IPv6 rules and never blocks shared IPs`() {
        val policy = AppInspectionPolicyEntity(
            uid = 10200,
            packageName = "com.example.demo",
            inspectHttps = true,
            dropQuic = true,
            blockNetwork = false,
            bypassPinningHint = false,
        )
        val domainRule = DomainRuleEntity(
            uid = 10200,
            domain = "tracker.cdn.example.com",
            blockTraffic = true,
            resolvedIpsCsv = "104.16.10.20",
        )
        val script = IptablesController.buildApplyScript(
            appUid = 10100,
            proxyPort = 18080,
            dnsPort = 15353,
            globalCaptureAll = false,
            interceptDnsForAll = true,
            policies = listOf(policy),
            domainRules = listOf(domainRule),
        )

        assertTrue(script.contains("BIGEYE_NAT"))
        assertTrue(script.contains("BIGEYE_NAT6"))
        assertTrue(script.contains("BIGEYE_FILTER"))
        assertTrue(script.contains("BIGEYE_FILTER6"))
        assertTrue(script.contains("--dport 53 -j REDIRECT --to-ports 15353"))
        assertTrue(script.contains("--dport 443 -j REDIRECT --to-ports 18080"))
        // Must NOT block resolved CDN IP in iptables
        assertFalse(
            "Domain blocking must never drop shared CDN IPs in iptables",
            script.contains("104.16.10.20"),
        )
    }

    @Test
    fun `buildNflogScript creates dual-stack NFLOG chains and teardown removes them`() {
        val policy = AppInspectionPolicyEntity(
            uid = 10300,
            packageName = "com.example.demo",
            inspectHttps = true,
        )
        val nflog = IptablesController.buildNflogScript(
            appUid = 10100,
            globalCaptureAll = false,
            policies = listOf(policy),
            nflogGroup = 100,
        )
        assertTrue(nflog.contains("BIGEYE_NFLOG"))
        assertTrue(nflog.contains("BIGEYE_NFLOG6"))
        assertTrue(nflog.contains("--uid-owner 10300 -j NFLOG --nflog-group 100"))

        val teardown = IptablesController.buildTeardownScript()
        assertTrue(teardown.contains("iptables -t filter -X BIGEYE_NFLOG"))
        assertTrue(teardown.contains("ip6tables -t filter -X BIGEYE_NFLOG6"))
    }

    @Test
    fun `safe boot script verifies daemon socket and TCP port readiness before NAT and falls back to filter-only`() {
        val policy = AppInspectionPolicyEntity(
            uid = 10200,
            packageName = "com.example.demo",
            inspectHttps = true,
            dropQuic = true,
            blockNetwork = true,
        )
        val bootScript = IptablesController.buildSafeBootScript(
            packageName = "com.aistudio.bigeye.eamuvj",
            appUid = 10100,
            proxyPort = 18080,
            dnsPort = 15353,
            caCertPath = "/data/user/0/app/files/ca.pem",
            caKeyPath = "/data/user/0/app/files/ca.key",
            globalCaptureAll = false,
            interceptDnsForAll = true,
            policies = listOf(policy),
            domainRules = emptyList(),
        )
        assertTrue(bootScript.contains("kill -0 \"\$DAEMON_PID\""))
        assertTrue(bootScript.contains("/proc/net/unix"))
        assertTrue(bootScript.contains(":46A0 ")) // 18080 in hex
        assertTrue(bootScript.contains("/proc/net/tcp /proc/net/tcp6"))
        assertTrue(bootScript.contains("if [ \"\$READY\" = \"1\" ]"))
        assertTrue(bootScript.contains("# Fallback: daemon not running"))
        assertFalse("CLI args must never contain --token=", bootScript.contains("--token="))
    }

    @Test
    fun `panic restore script removes iptables chains, kills daemon, and deletes boot scripts`() {
        val panic = IptablesController.buildPanicRestoreScript("deadbeef.0")
        assertTrue(panic.contains("BIGEYE_NAT"))
        assertTrue(panic.contains("BIGEYE_NAT6"))
        assertTrue(panic.contains("BIGEYE_FILTER"))
        assertTrue(panic.contains("BIGEYE_FILTER6"))
        assertTrue(panic.contains("pkill -f com.example.daemon.BigEyeRootDaemon"))
        assertTrue(panic.contains("rm -f /data/adb/service.d/bigeye_firewall.sh"))
        assertTrue(panic.contains("rm -f /data/adb/service.d/bigeye_ca.sh"))
    }

    @Test
    fun `sanitizeResponseHeaders strips HTTP2 hop-by-hop and pseudo headers while preserving Set-Cookie`() {
        val raw = listOf(
            HttpHeaderEntry(":status", "200"),
            HttpHeaderEntry("Connection", "keep-alive"),
            HttpHeaderEntry("Keep-Alive", "timeout=5"),
            HttpHeaderEntry("Proxy-Connection", "keep-alive"),
            HttpHeaderEntry("Transfer-Encoding", "chunked"),
            HttpHeaderEntry("Upgrade", "h2c"),
            HttpHeaderEntry("Content-Length", "123"),
            HttpHeaderEntry("Set-Cookie", "sid=1"),
            HttpHeaderEntry("Set-Cookie", "prefs=dark"),
            HttpHeaderEntry("Content-Type", "application/json"),
        )
        val sanitized = NettyMitmServer.sanitizeResponseHeaders(raw, isHttp2 = true, streaming = true)
        val names = sanitized.map { it.name.lowercase() }
        assertFalse(":status" in names)
        assertFalse("connection" in names)
        assertFalse("keep-alive" in names)
        assertFalse("proxy-connection" in names)
        assertFalse("transfer-encoding" in names)
        assertFalse("upgrade" in names)
        assertFalse("content-length" in names)
        assertEquals(2, sanitized.count { it.name.equals("Set-Cookie", true) })
        assertTrue("content-type" in names)
    }

    @Test
    fun `multi-value Set-Cookie headers are preserved and Content-Encoding is stripped on body rewrite`() {
        val json = Json { ignoreUnknownKeys = true }
        val engine = MitmRuleEngine(json) {}
        engine.updateRules(
            listOf(
                DaemonRule(
                    id = 1,
                    name = "Rewrite test",
                    hostPattern = "*.example.com",
                    pathPattern = "*",
                    actionType = "REPLACE_RES_BODY",
                    matchKey = "hello",
                    targetValue = "rewritten",
                )
            )
        )

        val msg = MutableHttpMessage(
            method = "GET",
            scheme = "https",
            host = "api.example.com",
            port = 443,
            path = "/session",
            statusCode = 200,
            headers = mutableListOf(
                HttpHeaderEntry("Set-Cookie", "sid=abc; HttpOnly"),
                HttpHeaderEntry("Set-Cookie", "theme=emerald; Path=/"),
                HttpHeaderEntry("Content-Encoding", "gzip"),
                HttpHeaderEntry("Content-Type", "application/json"),
            ),
            body = """{"msg":"hello"}""",
        )

        val encoded = engine.encodeHeaders(msg.headers)
        val decoded = engine.decodeHeaders(encoded)
        assertEquals(2, decoded.count { it.name.equals("Set-Cookie", true) })

        val uiParsed = parseHeadersList(encoded)
        assertEquals(2, uiParsed.count { it.first.equals("Set-Cookie", true) })

        engine.applyResponseRules(10200, msg)
        assertTrue(msg.bodyRewritten)
        assertEquals("""{"msg":"rewritten"}""", msg.body)
        assertEquals(null, msg.firstHeader("Content-Encoding"))
        assertEquals(2, msg.headers.count { it.name.equals("Set-Cookie", true) })
    }

    @Test
    fun `NettyMitmServer decodes gzip and deflate response bodies cleanly`() {
        val original = """{"status":"ok","items":[1,2,3]}""".toByteArray(Charsets.UTF_8)

        val gzipBytes = ByteArrayOutputStream().use { baos ->
            GZIPOutputStream(baos).use { it.write(original) }
            baos.toByteArray()
        }
        val decodedGzip = NettyMitmServer.decompressIfNeeded(gzipBytes, "gzip")
        assertEquals(String(original), String(decodedGzip))

        val deflateBytes = ByteArrayOutputStream().use { baos ->
            DeflaterOutputStream(baos).use { it.write(original) }
            baos.toByteArray()
        }
        val decodedDeflate = NettyMitmServer.decompressIfNeeded(deflateBytes, "deflate")
        assertEquals(String(original), String(decodedDeflate))
    }

    @Test
    fun `PcapngWriter encodes real IPv4 remoteIp and IPv6 EtherType 0x86DD frames`() {
        val sampleHeaders = encodeHeadersList(
            listOf(
                "Set-Cookie" to "a=1",
                "Set-Cookie" to "b=2",
                "Content-Type" to "application/json",
            )
        )
        val flowV4 = TrafficFlowEntity(
            id = 42,
            uid = 10200,
            packageName = "com.example.app",
            appName = "Demo App",
            protocol = "HTTPS",
            method = "POST",
            scheme = "https",
            host = "api.example.com",
            port = 443,
            path = "/v1/events",
            statusCode = 201,
            requestHeadersJson = sampleHeaders,
            requestBody = """{"email":"alice@example.com"}""",
            responseHeadersJson = sampleHeaders,
            responseBody = """{"ok":true}""",
            contentType = "application/json",
            bytesSent = 128,
            bytesReceived = 64,
            durationMs = 45,
            tlsStatus = "DECRYPTED",
            isPinnedError = false,
            isRewritten = false,
            isWebSocket = false,
            timestamp = 1_700_000_000_000L,
            isEncrypted = true,
            remoteIp = "93.184.216.34",
        )
        val connV6 = ConnectionEventEntity(
            id = 7,
            uid = 10200,
            packageName = "com.example.app",
            appName = "Demo App",
            domain = "v6.example.com",
            remoteIp = "2001:4860:4860::8888",
            remotePort = 443,
            protocol = "TCP",
            blocked = false,
            timestamp = 1_700_000_000_500L,
            blockReason = "",
        )

        val pcapBytes = PcapngWriter.toByteArray(listOf(flowV4), listOf(connV6))
        val buf = ByteBuffer.wrap(pcapBytes).order(ByteOrder.LITTLE_ENDIAN)
        // Verify SHB & IDB
        assertEquals(0x0A0D0D0A, buf.int)
        assertEquals(28, buf.int)
        assertEquals(0x1A2B3C4D, buf.int)
        assertEquals(0x00000001, buf.getInt(28))
        assertEquals(20, buf.getInt(32))

        // First EPB packet payload begins at 48 + 28 = 76; IPv4 dst IP is at Ethernet(14) + 16 = +30
        assertEquals(0x00000006, buf.getInt(48))
        val epb1Len = buf.getInt(52)
        assertEquals(epb1Len, buf.getInt(48 + epb1Len - 4))
        val pkt1Start = 48 + 28
        assertEquals(0x0800.toShort(), ByteBuffer.wrap(pcapBytes, pkt1Start + 12, 2).order(ByteOrder.BIG_ENDIAN).short)
        assertArrayEquals(
            byteArrayOf(93, 184.toByte(), 216.toByte(), 34),
            pcapBytes.copyOfRange(pkt1Start + 14 + 16, pkt1Start + 14 + 20),
        )

        // Walk EPBs to the last one (connV6) and confirm EtherType 0x86DD
        var offset = 48
        var lastEpbStart = 48
        while (offset < pcapBytes.size) {
            lastEpbStart = offset
            offset += buf.getInt(offset + 4)
        }
        val pktLastStart = lastEpbStart + 28
        val etherTypeLast = ByteBuffer.wrap(pcapBytes, pktLastStart + 12, 2).order(ByteOrder.BIG_ENDIAN).short
        assertEquals(0x86DD.toShort(), etherTypeLast)

        // Verify HAR preserves duplicate Set-Cookie headers
        val har = buildHarJson(listOf(flowV4))
        assertTrue(har.contains(""""version": "1.2""""))
        assertTrue(har.contains(""""value": "a=1""""))
        assertTrue(har.contains(""""value": "b=2""""))

        // Verify CSV contains header and flow row
        val csv = buildCsvExport(listOf(flowV4))
        assertTrue(csv.startsWith("timestamp,type,app,package,protocol,method,host,path,status"))
        assertTrue(csv.contains("api.example.com"))
        assertTrue(csv.contains("/v1/events"))
    }

    @Test
    fun `ProcNetLookup zero-regex parsers extract IPv4, IPv6, and conntrack endpoints`() {
        val tcpPortToUid = mutableMapOf<Int, Int>()
        val udpPortToUid = mutableMapOf<Int, Int>()
        val tcpPortToRemote = mutableMapOf<Int, Pair<String, Int>>()
        val activeSockets = mutableListOf<ProcNetLookup.ActiveSocket>()

        // IPv4 ESTABLISHED (01) line: local 0F02000A:A000 (10.0.2.15:40960), rem 22D8B85D:01BB (93.184.216.34:443), uid 10250
        val lineV4 = "   0: 0F02000A:A000 22D8B85D:01BB 01 00000000:00000000 00:00000000 00000000 10250        0 12345 1 00000000 20 4 30 10 -1"
        ProcNetLookup.parseProcNetLine(lineV4, isV6 = false, proto = "TCP", tcpPortToUid, udpPortToUid, tcpPortToRemote, activeSockets)
        assertEquals(10250, tcpPortToUid[40960])
        assertEquals("93.184.216.34" to 443, tcpPortToRemote[40960])
        assertEquals(1, activeSockets.size)

        // IPv6 line: rem 2001:4860:4860::8888 encoded in 4 little-endian 32-bit hex words -> 60480120 00006048 00000000 88880000
        val lineV6 = "   1: 00000000000000000000000001000000:A001 60480120000060480000000088880000:01BB 01 00000000:00000000 00:00000000 00000000 10251        0 12346 1 00000000 20 4 30 10 -1"
        ProcNetLookup.parseProcNetLine(lineV6, isV6 = true, proto = "TCP", tcpPortToUid, udpPortToUid, tcpPortToRemote, activeSockets)
        assertEquals(10251, tcpPortToUid[40961])
        assertEquals("2001:4860:4860:0:0:0:0:8888" to 443, tcpPortToRemote[40961])

        // Conntrack line
        val ctLine = "ipv4     2 tcp      6 431999 ESTABLISHED src=10.0.2.15 dst=93.184.216.34 sport=40960 dport=443 src=93.184.216.34 dst=10.0.2.15 sport=443 dport=40960 [ASSURED]"
        val parsedCt = ProcNetLookup.parseConntrackLine(ctLine)
        assertNotNull(parsedCt)
        assertEquals(40960, parsedCt?.first)
        assertEquals("93.184.216.34" to 443, parsedCt?.second)
    }

    @Test
    fun `PiiDetector flags location, Luhn IMEI, AAID, email, phone, and installed apps`() {
        val payload = """
            {
              "email": "test.user@example.org",
              "latitude": 24.8607,
              "longitude": 67.0011,
              "aaid": "123e4567-e89b-12d3-a456-426614174000",
              "imei": "490154203237518",
              "phone_number": "+923001234567",
              "installed_apps": ["com.whatsapp", "com.android.chrome"]
            }
        """.trimIndent()

        val matches = PiiDetector.scan(payload)
        val cats = matches.map { it.category }.toSet()
        assertTrue(PiiCategory.EMAIL in cats)
        assertTrue(PiiCategory.LOCATION in cats)
        assertTrue(PiiCategory.ADVERTISING_ID in cats)
        assertTrue(PiiCategory.DEVICE_ID in cats)
        assertTrue(PiiCategory.PHONE in cats)
        assertTrue(PiiCategory.INSTALLED_APPS in cats)
        // Non-Luhn 15-digit number must NOT match IMEI
        assertFalse(PiiDetector.passesLuhn("490154203237519"))
    }

    @Test
    fun `OfflineCountryLookup resolves ccTLD, local LAN, and known cloud hosts offline`() {
        assertEquals("PK", OfflineCountryLookup.lookupCode("example.gov.pk"))
        assertEquals("DE", OfflineCountryLookup.lookupCode("metrics.example.de"))
        assertEquals("LAN", OfflineCountryLookup.lookupCode("router.local", "192.168.1.1"))
        assertEquals("US", OfflineCountryLookup.lookupCode("www.googleapis.com"))
    }
}
