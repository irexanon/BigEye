package com.example.daemon

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.Collections
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

data class BlockedDomainRule(
    val uid: Int,
    val domain: String,
    val includeSubdomains: Boolean,
)

class DnsRelayServer(
    private val port: Int,
    private val onDnsObserved: (uid: Int, domain: String, resolvedIps: List<String>, blocked: Boolean) -> Unit,
) {
    private val running = AtomicBoolean(false)
    private var ipv4Socket: DatagramSocket? = null
    private var ipv6Socket: DatagramSocket? = null
    private val ipToDomain: MutableMap<String, String> = Collections.synchronizedMap(
        object : LinkedHashMap<String, String>(512, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean {
                return size > MAX_IP_DOMAIN_ENTRIES
            }
        }
    )

    @Volatile
    var ipv6Bound: Boolean = false
        private set

    @Volatile
    private var blockedRules: List<BlockedDomainRule> = emptyList()

    @Volatile
    private var cachedUpstreamDns: String = "1.1.1.1"

    @Volatile
    private var lastDnsProbeMs: Long = 0L

    private val workerCounter = AtomicInteger(1)
    private var workerPool: ThreadPoolExecutor? = null

    fun resolveHostForIp(ip: String): String? = ipToDomain[ip]

    fun updateBlockedDomains(rules: List<BlockedDomainRule>) {
        blockedRules = rules
    }

    fun start() {
        if (!running.compareAndSet(false, true)) return
        refreshSystemUpstreamDns()
        workerPool = ThreadPoolExecutor(
            2,
            16,
            30L,
            TimeUnit.SECONDS,
            ArrayBlockingQueue(256),
            ThreadFactory { r -> Thread(r, "BigEye-DnsWorker-${workerCounter.getAndIncrement()}").apply { isDaemon = true } },
            ThreadPoolExecutor.DiscardOldestPolicy(),
        )

        startListener("127.0.0.1", "BigEye-DnsServer-v4") { srv ->
            ipv4Socket = srv
        }
        startListener("::1", "BigEye-DnsServer-v6") { srv ->
            ipv6Socket = srv
            ipv6Bound = true
        }
    }

    private fun startListener(bindHost: String, threadName: String, onBound: (DatagramSocket) -> Unit) {
        Thread({
            runCatching {
                val srv = DatagramSocket(port, InetAddress.getByName(bindHost))
                onBound(srv)
                val buf = ByteArray(4096)
                while (running.get() && !srv.isClosed) {
                    val pkt = DatagramPacket(buf, buf.size)
                    srv.receive(pkt)
                    val queryData = pkt.data.copyOfRange(0, pkt.length)
                    val clientAddress = pkt.address
                    val clientPort = pkt.port
                    workerPool?.execute {
                        handleQuery(srv, queryData, clientAddress, clientPort)
                    }
                }
            }
        }, threadName).start()
    }

    fun stop() {
        running.set(false)
        ipv6Bound = false
        runCatching { ipv4Socket?.close() }
        runCatching { ipv6Socket?.close() }
        ipv4Socket = null
        ipv6Socket = null
        runCatching { workerPool?.shutdownNow() }
        workerPool = null
    }

    private fun handleQuery(
        srv: DatagramSocket,
        query: ByteArray,
        clientAddr: InetAddress,
        clientPort: Int,
    ) {
        val domain = parseQueryName(query)
        val callerUid = ProcNetLookup.findUidForLocalPort(clientPort, isUdp = true)

        if (domain.isNotBlank() && callerUid >= 0 && isDomainBlockedForUid(callerUid, domain)) {
            val nx = buildNxDomainResponse(query)
            if (nx != null) {
                runCatching { srv.send(DatagramPacket(nx, nx.size, clientAddr, clientPort)) }
            }
            onDnsObserved(callerUid, domain, emptyList(), true)
            return
        }

        val response = forwardUdp(query) ?: return
        val out = DatagramPacket(response, response.size, clientAddr, clientPort)
        runCatching { srv.send(out) }

        if (domain.isNotBlank()) {
            val ips = parseAnswerIps(response)
            for (ip in ips) {
                ipToDomain[ip] = domain
            }
            if (callerUid >= 0) {
                onDnsObserved(callerUid, domain, ips, false)
            }
        }
    }

    internal fun isDomainBlockedForUid(uid: Int, domain: String): Boolean {
        val clean = domain.lowercase().trimEnd('.')
        return blockedRules.any { rule ->
            if (rule.uid != uid) return@any false
            val target = rule.domain.lowercase().trimEnd('.')
            clean == target || (rule.includeSubdomains && clean.endsWith(".$target"))
        }
    }

    private fun forwardUdp(query: ByteArray): ByteArray? {
        val now = System.currentTimeMillis()
        if (now - lastDnsProbeMs > 30_000L) {
            refreshSystemUpstreamDns()
        }
        val candidates = listOf(cachedUpstreamDns, "1.1.1.1", "8.8.8.8").distinct()
        for (dnsIp in candidates) {
            val reply = runCatching {
                DatagramSocket().use { upstream ->
                    upstream.soTimeout = 2500
                    val addr = InetAddress.getByName(dnsIp)
                    upstream.send(DatagramPacket(query, query.size, addr, 53))
                    val respBuf = ByteArray(4096)
                    val respPkt = DatagramPacket(respBuf, respBuf.size)
                    upstream.receive(respPkt)
                    respPkt.data.copyOfRange(0, respPkt.length)
                }
            }.getOrNull()
            if (reply != null) return reply
        }
        return null
    }

    private fun refreshSystemUpstreamDns() {
        lastDnsProbeMs = System.currentTimeMillis()
        runCatching {
            for (prop in listOf("net.dns1", "net.dns2")) {
                val proc = ProcessBuilder("getprop", prop).redirectErrorStream(true).start()
                val out = proc.inputStream.bufferedReader().use { it.readText().trim() }
                proc.waitFor()
                if (out.isNotBlank() && out != "127.0.0.1" && out != "::1" && !out.startsWith("127.")) {
                    cachedUpstreamDns = out
                    return
                }
            }
        }
    }

    private fun buildNxDomainResponse(query: ByteArray): ByteArray? = companionBuildNxDomain(query)

    private fun parseQueryName(packet: ByteArray): String = companionParseQueryName(packet)

    private fun parseAnswerIps(packet: ByteArray): List<String> = companionParseAnswerIps(packet)

    companion object {
        private const val MAX_IP_DOMAIN_ENTRIES = 4096

        internal fun companionBuildNxDomain(query: ByteArray): ByteArray? {
            if (query.size < 12) return null
            val qdCount = ((query[4].toInt() and 0xFF) shl 8) or (query[5].toInt() and 0xFF)
            var questionEnd = 12
            repeat(qdCount) {
                val afterName = skipName(query, questionEnd)
                if (afterName + 4 > query.size) {
                    questionEnd = query.size
                    return@repeat
                }
                questionEnd = afterName + 4
            }
            // Truncate trailing EDNS0 OPT / additional bytes since ARCOUNT is cleared to 0
            val resp = query.copyOf(questionEnd.coerceIn(12, query.size))
            resp[2] = ((resp[2].toInt() and 0x79) or 0x80).toByte()
            resp[3] = ((resp[3].toInt() and 0x70) or 0x83).toByte()
            resp[6] = 0; resp[7] = 0
            resp[8] = 0; resp[9] = 0
            resp[10] = 0; resp[11] = 0
            return resp
        }

        internal fun companionParseQueryName(packet: ByteArray): String {
            if (packet.size < 13) return ""
            val sb = StringBuilder()
            var idx = 12
            while (idx < packet.size) {
                val len = packet[idx].toInt() and 0xFF
                if (len == 0) break
                if ((len and 0xC0) == 0xC0) break
                idx++
                if (idx + len > packet.size) break
                if (sb.isNotEmpty()) sb.append('.')
                sb.append(String(packet, idx, len, Charsets.US_ASCII))
                idx += len
            }
            return sb.toString().lowercase()
        }

        internal fun companionParseAnswerIps(packet: ByteArray): List<String> {
            if (packet.size < 12) return emptyList()
            val qdCount = ((packet[4].toInt() and 0xFF) shl 8) or (packet[5].toInt() and 0xFF)
            val anCount = ((packet[6].toInt() and 0xFF) shl 8) or (packet[7].toInt() and 0xFF)
            var idx = 12
            repeat(qdCount) {
                idx = skipName(packet, idx) + 4
                if (idx > packet.size) return emptyList()
            }
            val result = mutableListOf<String>()
            repeat(anCount) {
                if (idx >= packet.size) return result
                idx = skipName(packet, idx)
                if (idx + 10 > packet.size) return result
                val type = ((packet[idx].toInt() and 0xFF) shl 8) or (packet[idx + 1].toInt() and 0xFF)
                val rdLen = ((packet[idx + 8].toInt() and 0xFF) shl 8) or (packet[idx + 9].toInt() and 0xFF)
                idx += 10
                if (idx + rdLen > packet.size) return result
                if ((type == 1 && rdLen == 4) || (type == 28 && rdLen == 16)) {
                    runCatching {
                        val addr = InetAddress.getByAddress(packet.copyOfRange(idx, idx + rdLen))
                        addr.hostAddress?.let { result.add(it) }
                    }
                }
                idx += rdLen
            }
            return result
        }

        private fun skipName(packet: ByteArray, start: Int): Int {
            var idx = start
            while (idx < packet.size) {
                val len = packet[idx].toInt() and 0xFF
                if (len == 0) return idx + 1
                if ((len and 0xC0) == 0xC0) return idx + 2
                idx += len + 1
            }
            return idx
        }
    }
}
