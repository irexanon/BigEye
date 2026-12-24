package com.example.daemon

import java.io.File
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

object ProcNetLookup {

    data class ActiveSocket(
        val uid: Int,
        val protocol: String,
        val remoteIp: String,
        val remotePort: Int,
        val localPort: Int,
        val stateCode: String,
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
        if (file.canRead()) {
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
            if (best != null) return best
        }

        // Fallback: inspect live socket table for matching localPort (helps when nf_conntrack is disabled on GKI)
        val sock = readActiveSockets().firstOrNull { it.protocol == "TCP" && it.localPort == clientPort }
        return sock?.let { it.remoteIp to it.remotePort }
    }

    fun readActiveSockets(): List<ActiveSocket> {
        val results = mutableListOf<ActiveSocket>()
        val specs = listOf(
            Triple("/proc/net/tcp", false, "TCP"),
            Triple("/proc/net/tcp6", true, "TCP"),
            Triple("/proc/net/udp", false, "UDP"),
            Triple("/proc/net/udp6", true, "UDP"),
        )
        for ((path, isV6, proto) in specs) {
            val file = File(path)
            if (!file.canRead()) continue
            runCatching {
                file.bufferedReader().useLines { lines ->
                    lines.drop(1).forEach { raw ->
                        val parts = raw.trim().split(Regex("\\s+"))
                        if (parts.size >= 8) {
                            val state = parts[3]
                            // Skip LISTEN (0A) and TIME_WAIT (06)
                            if (state == "0A" || state == "06") return@forEach
                            val loc = parts[1].split(':')
                            val rem = parts[2].split(':')
                            if (loc.size == 2 && rem.size == 2) {
                                val ip = decodeProcIp(rem[0], isV6)
                                val rPort = rem[1].toIntOrNull(16) ?: 0
                                val lPort = loc[1].toIntOrNull(16) ?: 0
                                val uid = parts[7].toIntOrNull() ?: -1
                                if (uid >= 10000 && rPort > 0 && ip.isNotBlank() &&
                                    ip != "0.0.0.0" && ip != "::" && ip != "127.0.0.1" && ip != "::1"
                                ) {
                                    results.add(
                                        ActiveSocket(
                                            uid = uid,
                                            protocol = proto,
                                            remoteIp = ip,
                                            remotePort = rPort,
                                            localPort = lPort,
                                            stateCode = state,
                                        )
                                    )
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
                // Handle IPv4-mapped IPv6 addresses ::ffff:a.b.c.d cleanly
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

/**
 * Parses modern Android 12–16 multi-line `dumpsys netstats` (`NetworkStatsHistory` with `rxBytes`/`txBytes`)
 * as well as legacy `rb`/`tb` format and `/proc/net/xt_qtaguid/stats`.
 */
object NetstatsDumpParser {

    data class UidBytes(
        val rxBytes: Long = 0L,
        val txBytes: Long = 0L,
    )

    private val uidAttrRegex = Regex("""\buid=(\d+)\b""")
    private val rxBytesRegex = Regex("""\b(?:rxBytes|rb)=(\d+)\b""")
    private val txBytesRegex = Regex("""\b(?:txBytes|tb)=(\d+)\b""")

    fun parseDumpsysNetstats(text: String): Map<Int, UidBytes> {
        val totals = LinkedHashMap<Int, UidBytes>()
        var currentUid: Int? = null
        var inXtOrDevNonUidSection = false

        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            // Detect section boundaries so dev/xt interface summaries don't taint UID state
            if (line.startsWith("Dev statistics") || line.startsWith("Xt statistics") || line.startsWith("Active interfaces")) {
                currentUid = null
                inXtOrDevNonUidSection = true
                continue
            }
            if (line.startsWith("UID statistics") || line.startsWith("UID tag statistics")) {
                currentUid = null
                inXtOrDevNonUidSection = false
                continue
            }
            if (inXtOrDevNonUidSection) continue

            // Skip tag != 0x0 sub-buckets so tagged bytes aren't double-counted with tag=0x0
            if (line.contains("tag=0x") && !line.contains("tag=0x0")) {
                currentUid = null
                continue
            }

            val uidMatch = uidAttrRegex.find(line)
            if (uidMatch != null) {
                val parsedUid = uidMatch.groupValues[1].toIntOrNull()
                currentUid = if (parsedUid != null && parsedUid >= 10000) parsedUid else null
            }

            val rxMatch = rxBytesRegex.find(line)
            val txMatch = txBytesRegex.find(line)
            if (currentUid != null && (rxMatch != null || txMatch != null)) {
                val rx = rxMatch?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                val tx = txMatch?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                if (rx > 0L || tx > 0L) {
                    val prev = totals[currentUid] ?: UidBytes()
                    totals[currentUid] = UidBytes(
                        rxBytes = prev.rxBytes + rx,
                        txBytes = prev.txBytes + tx,
                    )
                }
            }
        }
        return totals
    }

    fun parseXtQtaguid(text: String): Map<Int, UidBytes> {
        val map = LinkedHashMap<Int, UidBytes>()
        text.lineSequence().drop(1).forEach { line ->
            val cols = line.trim().split(' ')
            if (cols.size >= 8) {
                val uid = cols[3].toIntOrNull() ?: return@forEach
                val rxBytes = cols[5].toLongOrNull() ?: 0L
                val txBytes = cols[7].toLongOrNull() ?: 0L
                if (uid >= 10000) {
                    val prev = map[uid] ?: UidBytes()
                    map[uid] = UidBytes(prev.rxBytes + rxBytes, prev.txBytes + txBytes)
                }
            }
        }
        return map
    }
}

class NetStatsCollector(
    private val dnsRelay: DnsRelayServer,
    private val onStatsDelta: (DaemonEvent.NetStatsDelta) -> Unit,
    private val onSocketObserved: (DaemonEvent.ConnectionObserved) -> Unit = {},
) {
    private val running = AtomicBoolean(false)
    private val lastUidBytes = ConcurrentHashMap<Int, NetstatsDumpParser.UidBytes>()
    private val lastSocketSeen = ConcurrentHashMap<String, Long>()
    private val reverseDnsCache = ConcurrentHashMap<String, String>()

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

    fun pollOnceNow() = pollOnce()

    private fun pollOnce() {
        val now = System.currentTimeMillis()
        val currentTotals = readXtQtaguidTotals() ?: readDumpsysUidTotals()

        // 1. Observe live TCP & UDP sockets per UID without attributing whole-app bytes to a random IP
        val sockets = ProcNetLookup.readActiveSockets()
        val latestEndpointForUid = HashMap<Int, String>()
        for (sock in sockets) {
            val host = dnsRelay.resolveHostForIp(sock.remoteIp)
                ?: reverseDnsCache[sock.remoteIp]
                ?: sock.remoteIp
            latestEndpointForUid[sock.uid] = host

            val dedupKey = "${sock.uid}:${sock.protocol}:${sock.remoteIp}:${sock.remotePort}"
            val prevSeen = lastSocketSeen[dedupKey] ?: 0L
            if (now - prevSeen > 15_000L) {
                lastSocketSeen[dedupKey] = now
                onSocketObserved(
                    DaemonEvent.ConnectionObserved(
                        uid = sock.uid,
                        domain = host,
                        remoteIp = sock.remoteIp,
                        remotePort = sock.remotePort,
                        protocol = sock.protocol,
                        blocked = false,
                        timestamp = now,
                    )
                )
            }
        }

        // 2. Emit exact UID rx/tx deltas (separated cleanly from random socket IP)
        for ((uid, totals) in currentTotals) {
            val prev = lastUidBytes.put(uid, totals)
            if (prev != null) {
                val rxDelta = (totals.rxBytes - prev.rxBytes).coerceAtLeast(0L)
                val txDelta = (totals.txBytes - prev.txBytes).coerceAtLeast(0L)
                if (rxDelta > 0L || txDelta > 0L) {
                    onStatsDelta(
                        DaemonEvent.NetStatsDelta(
                            uid = uid,
                            domain = latestEndpointForUid[uid] ?: "",
                            bytesSentDelta = txDelta,
                            bytesReceivedDelta = rxDelta,
                            timestamp = now,
                        )
                    )
                }
            }
        }
    }

    private fun readXtQtaguidTotals(): Map<Int, NetstatsDumpParser.UidBytes>? {
        val file = File("/proc/net/xt_qtaguid/stats")
        if (!file.canRead()) return null
        return runCatching { NetstatsDumpParser.parseXtQtaguid(file.readText()) }.getOrNull()
    }

    private fun readDumpsysUidTotals(): Map<Int, NetstatsDumpParser.UidBytes> {
        return runCatching {
            val proc = ProcessBuilder("dumpsys", "netstats", "detail").redirectErrorStream(true).start()
            val text = proc.inputStream.bufferedReader().use { it.readText() }
            proc.waitFor()
            val detailParsed = NetstatsDumpParser.parseDumpsysNetstats(text)
            if (detailParsed.isNotEmpty()) return@runCatching detailParsed

            val procFallback = ProcessBuilder("dumpsys", "netstats").redirectErrorStream(true).start()
            val fallbackText = procFallback.inputStream.bufferedReader().use { it.readText() }
            procFallback.waitFor()
            NetstatsDumpParser.parseDumpsysNetstats(fallbackText)
        }.getOrDefault(emptyMap())
    }
}
