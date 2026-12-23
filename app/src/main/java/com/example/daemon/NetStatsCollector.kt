package com.example.daemon

import java.io.File
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

object ProcNetLookup {

    data class ConntrackTuple(
        val protocol: String,
        val srcIp: String,
        val srcPort: Int,
        val dstIp: String,
        val dstPort: Int,
        val origBytes: Long,
        val replyBytes: Long,
    )

    fun findUidForLocalPort(localPort: Int, isUdp: Boolean): Int {
        val paths = if (isUdp) {
            listOf("/proc/net/udp6", "/proc/net/udp")
        } else {
            listOf("/proc/net/tcp6", "/proc/net/tcp")
        }
        val portHex = String.format("%04X", localPort and 0xFFFF)
        for (path in paths) {
            val file = File(path)
            if (!file.canRead()) continue
            runCatching {
                file.bufferedReader().useLines { lines ->
                    lines.drop(1).forEach { raw ->
                        val parts = raw.trim().split(Regex("\\s+"))
                        if (parts.size >= 8) {
                            val localAddr = parts[1]
                            val colonIdx = localAddr.lastIndexOf(':')
                            if (colonIdx > 0 && localAddr.substring(colonIdx + 1).equals(portHex, ignoreCase = true)) {
                                return parts[7].toIntOrNull() ?: -1
                            }
                        }
                    }
                }
            }
        }
        return -1
    }

    fun findOriginalDestination(clientPort: Int): Pair<String, Int>? {
        val file = File("/proc/net/nf_conntrack")
        if (!file.canRead()) return null
        val targetSport = "sport=$clientPort"
        var best: Pair<String, Int>? = null
        runCatching {
            file.bufferedReader().useLines { lines ->
                for (line in lines) {
                    if (!line.contains("tcp") || !line.contains(targetSport)) continue
                    val tokens = line.trim().split(Regex("\\s+"))
                    var firstDst: String? = null
                    var firstDport: Int? = null
                    var firstSport: Int? = null
                    for (t in tokens) {
                        when {
                            t.startsWith("dst=") && firstDst == null -> firstDst = t.removePrefix("dst=")
                            t.startsWith("sport=") && firstSport == null -> firstSport = t.removePrefix("sport=").toIntOrNull()
                            t.startsWith("dport=") && firstDport == null -> firstDport = t.removePrefix("dport=").toIntOrNull()
                        }
                        if (firstDst != null && firstSport != null && firstDport != null) break
                    }
                    if (firstSport == clientPort && firstDst != null && firstDport != null) {
                        best = firstDst to firstDport
                        break
                    }
                }
            }
        }
        return best
    }

    fun readTcpSocketsWithUids(): List<Triple<Int, String, Int>> {
        val results = mutableListOf<Triple<Int, String, Int>>()
        for ((path, isV6) in listOf("/proc/net/tcp" to false, "/proc/net/tcp6" to true)) {
            val file = File(path)
            if (!file.canRead()) continue
            runCatching {
                file.bufferedReader().useLines { lines ->
                    lines.drop(1).forEach { raw ->
                        val parts = raw.trim().split(Regex("\\s+"))
                        if (parts.size >= 8) {
                            val state = parts[3]
                            if (state == "0A" || state == "06") return@forEach // LISTEN or TIME_WAIT
                            val rem = parts[2].split(':')
                            if (rem.size == 2) {
                                val ip = decodeProcIp(rem[0], isV6)
                                val port = rem[1].toIntOrNull(16) ?: 0
                                val uid = parts[7].toIntOrNull() ?: -1
                                if (uid >= 10000 && port > 0 && ip.isNotBlank() && ip != "0.0.0.0" && ip != "::") {
                                    results.add(Triple(uid, ip, port))
                                }
                            }
                        }
                    }
                }
            }
        }
        return results
    }

    private fun decodeProcIp(hex: String, isV6: Boolean): String {
        return runCatching {
            if (!isV6 && hex.length == 8) {
                val bytes = ByteArray(4)
                for (i in 0 until 4) {
                    bytes[3 - i] = hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
                }
                InetAddress.getByAddress(bytes).hostAddress ?: ""
            } else if (isV6 && hex.length == 32) {
                val bytes = ByteArray(16)
                for (word in 0 until 4) {
                    val base = word * 8
                    for (b in 0 until 4) {
                        bytes[word * 4 + (3 - b)] = hex.substring(base + b * 2, base + b * 2 + 2).toInt(16).toByte()
                    }
                }
                InetAddress.getByAddress(bytes).hostAddress ?: ""
            } else {
                ""
            }
        }.getOrDefault("")
    }
}

class NetStatsCollector(
    private val dnsRelay: DnsRelayServer,
    private val onStatsDelta: (DaemonEvent.NetStatsDelta) -> Unit,
) {
    private val running = AtomicBoolean(false)
    private val lastUidBytes = ConcurrentHashMap<Int, Pair<Long, Long>>()
    private val lastSocketSeen = ConcurrentHashMap<String, Long>()

    fun start() {
        if (!running.compareAndSet(false, true)) return
        Thread({
            while (running.get()) {
                runCatching { pollOnce() }
                runCatching { Thread.sleep(3000L) }
            }
        }, "BigEye-NetStats").start()
    }

    fun stop() {
        running.set(false)
    }

    private fun pollOnce() {
        val now = System.currentTimeMillis()
        // 1. Read per-UID rx/tx totals from /proc/net/xt_qtaguid/stats or dumpsys netstats detail
        val currentTotals = readXtQtaguidTotals() ?: readDumpsysUidTotals()
        val activeUids = mutableMapOf<Int, String>()

        // 2. Inspect active TCP sockets to associate UIDs with remote IPs / DNS domains
        for ((uid, ip, _) in ProcNetLookup.readTcpSocketsWithUids()) {
            val domain = dnsRelay.resolveHostForIp(ip) ?: ip
            activeUids[uid] = domain
            val key = "$uid:$domain"
            val prevSeen = lastSocketSeen[key] ?: 0L
            if (now - prevSeen > 15_000L) {
                lastSocketSeen[key] = now
                if (!currentTotals.containsKey(uid)) {
                    onStatsDelta(
                        DaemonEvent.NetStatsDelta(
                            uid = uid,
                            domain = domain,
                            bytesSentDelta = 0L,
                            bytesReceivedDelta = 0L,
                            timestamp = now,
                        )
                    )
                }
            }
        }

        // 3. Emit deltas for UID byte counters
        for ((uid, totals) in currentTotals) {
            val (rx, tx) = totals
            val prev = lastUidBytes.put(uid, rx to tx)
            if (prev != null) {
                val rxDelta = (rx - prev.first).coerceAtLeast(0L)
                val txDelta = (tx - prev.second).coerceAtLeast(0L)
                if (rxDelta > 0L || txDelta > 0L) {
                    onStatsDelta(
                        DaemonEvent.NetStatsDelta(
                            uid = uid,
                            domain = activeUids[uid] ?: "",
                            bytesSentDelta = txDelta,
                            bytesReceivedDelta = rxDelta,
                            timestamp = now,
                        )
                    )
                }
            }
        }
    }

    private fun readXtQtaguidTotals(): Map<Int, Pair<Long, Long>>? {
        val file = File("/proc/net/xt_qtaguid/stats")
        if (!file.canRead()) return null
        val map = mutableMapOf<Int, Pair<Long, Long>>()
        runCatching {
            file.bufferedReader().useLines { lines ->
                lines.drop(1).forEach { line ->
                    val cols = line.trim().split(' ')
                    if (cols.size >= 8) {
                        val uid = cols[3].toIntOrNull() ?: return@forEach
                        val rxBytes = cols[5].toLongOrNull() ?: 0L
                        val txBytes = cols[7].toLongOrNull() ?: 0L
                        if (uid >= 10000) {
                            val prev = map[uid] ?: (0L to 0L)
                            map[uid] = (prev.first + rxBytes) to (prev.second + txBytes)
                        }
                    }
                }
            }
        }
        return map
    }

    private fun readDumpsysUidTotals(): Map<Int, Pair<Long, Long>> {
        val map = mutableMapOf<Int, Pair<Long, Long>>()
        runCatching {
            val proc = ProcessBuilder("dumpsys", "netstats").redirectErrorStream(true).start()
            val text = proc.inputStream.bufferedReader().use { it.readText() }
            proc.waitFor()
            val regex = Regex("""uid=(\d+)\s+.*?rb=(\d+)\s+.*?tb=(\d+)""")
            for (match in regex.findAll(text)) {
                val uid = match.groupValues[1].toIntOrNull() ?: continue
                if (uid < 10000) continue
                val rb = match.groupValues[2].toLongOrNull() ?: 0L
                val tb = match.groupValues[3].toLongOrNull() ?: 0L
                val prev = map[uid] ?: (0L to 0L)
                map[uid] = (prev.first + rb) to (prev.second + tb)
            }
        }
        return map
    }
}
