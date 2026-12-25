package com.example.daemon

import android.net.TrafficStats
import java.io.File
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

object ProcNetLookup {

    private const val SNAPSHOT_TTL_MS = 150L

    data class ActiveSocket(
        val uid: Int,
        val protocol: String,
        val remoteIp: String,
        val remotePort: Int,
        val localPort: Int,
        val stateCode: String,
    )

    private data class SocketSnapshot(
        val capturedAtMs: Long,
        val tcpPortToUid: Map<Int, Int>,
        val udpPortToUid: Map<Int, Int>,
        val tcpPortToRemote: Map<Int, Pair<String, Int>>,
        val activeSockets: List<ActiveSocket>,
    )

    private data class ConntrackSnapshot(
        val capturedAtMs: Long,
        val sportToDestination: Map<Int, Pair<String, Int>>,
    )

    @Volatile
    private var cachedSockets: SocketSnapshot? = null

    @Volatile
    private var cachedConntrack: ConntrackSnapshot? = null

    private val socketLock = Any()
    private val conntrackLock = Any()

    fun invalidateCache() {
        cachedSockets = null
        cachedConntrack = null
    }

    fun findUidForLocalPort(localPort: Int, isUdp: Boolean): Int {
        val snap = getSocketSnapshot()
        val found = if (isUdp) snap.udpPortToUid[localPort] else snap.tcpPortToUid[localPort]
        if (found != null) return found

        // Cache miss on brand-new ephemeral port: force an immediate fresh /proc/net scan
        val refreshed = refreshSocketSnapshot(force = true)
        return (if (isUdp) refreshed.udpPortToUid[localPort] else refreshed.tcpPortToUid[localPort]) ?: -1
    }

    fun findOriginalDestination(clientPort: Int): Pair<String, Int>? {
        val ctSnap = getConntrackSnapshot()
        ctSnap.sportToDestination[clientPort]?.let { return it }

        // Retry once with fresh conntrack snapshot on cache miss
        val refreshedCt = refreshConntrackSnapshot()
        refreshedCt.sportToDestination[clientPort]?.let { return it }

        // Fallback: inspect cached/fresh live socket table (helps when nf_conntrack is disabled on GKI)
        val sockSnap = getSocketSnapshot()
        sockSnap.tcpPortToRemote[clientPort]?.let { return it }
        return refreshSocketSnapshot(force = true).tcpPortToRemote[clientPort]
    }

    fun readActiveSockets(): List<ActiveSocket> = getSocketSnapshot().activeSockets

    private fun getSocketSnapshot(): SocketSnapshot {
        val now = System.currentTimeMillis()
        val current = cachedSockets
        if (current != null && now - current.capturedAtMs <= SNAPSHOT_TTL_MS) {
            return current
        }
        return refreshSocketSnapshot(force = false)
    }

    private fun refreshSocketSnapshot(force: Boolean = false): SocketSnapshot {
        synchronized(socketLock) {
            val now = System.currentTimeMillis()
            val current = cachedSockets
            if (!force && current != null && now - current.capturedAtMs <= 25L) {
                return current
            }
            val tcpPortToUid = HashMap<Int, Int>(128)
            val udpPortToUid = HashMap<Int, Int>(64)
            val tcpPortToRemote = HashMap<Int, Pair<String, Int>>(128)
            val activeSockets = ArrayList<ActiveSocket>(128)

            val specs = listOf(
                Triple("/proc/net/tcp6", true, "TCP"),
                Triple("/proc/net/tcp", false, "TCP"),
                Triple("/proc/net/udp6", true, "UDP"),
                Triple("/proc/net/udp", false, "UDP"),
            )
            for ((path, isV6, proto) in specs) {
                val file = File(path)
                if (!file.canRead()) continue
                runCatching {
                    file.bufferedReader().useLines { lines ->
                        lines.drop(1).forEach { raw ->
                            parseProcNetLine(raw, isV6, proto, tcpPortToUid, udpPortToUid, tcpPortToRemote, activeSockets)
                        }
                    }
                }
            }

            return SocketSnapshot(
                capturedAtMs = System.currentTimeMillis(),
                tcpPortToUid = tcpPortToUid,
                udpPortToUid = udpPortToUid,
                tcpPortToRemote = tcpPortToRemote,
                activeSockets = activeSockets,
            ).also { cachedSockets = it }
        }
    }

    internal fun parseProcNetLine(
        raw: String,
        isV6: Boolean,
        proto: String,
        tcpPortToUid: MutableMap<Int, Int>,
        udpPortToUid: MutableMap<Int, Int>,
        tcpPortToRemote: MutableMap<Int, Pair<String, Int>>,
        activeSockets: MutableList<ActiveSocket>,
    ) {
        val cols = tokenizeWhitespace(raw, maxTokens = 9)
        if (cols.size < 8) return
        val locToken = cols[1]
        val remToken = cols[2]
        val locColon = locToken.indexOf(':')
        val remColon = remToken.indexOf(':')
        if (locColon <= 0 || remColon <= 0) return

        val lPort = locToken.substring(locColon + 1).toIntOrNull(16) ?: return
        val state = cols[3]
        val uid = cols[7].toIntOrNull() ?: -1

        if (uid >= 0 && state != "06") {
            val targetMap = if (proto == "UDP") udpPortToUid else tcpPortToUid
            val existing = targetMap[lPort]
            if (existing == null || (existing < 10000 && uid >= 10000)) {
                targetMap[lPort] = uid
            }
        }

        if (state == "0A" || state == "06") return
        val ip = decodeProcIp(remToken.substring(0, remColon), isV6)
        val rPort = remToken.substring(remColon + 1).toIntOrNull(16) ?: 0
        if (rPort > 0 && ip.isNotBlank() &&
            ip != "0.0.0.0" && ip != "::" && ip != "127.0.0.1" && ip != "::1"
        ) {
            if (proto == "TCP") {
                tcpPortToRemote.putIfAbsent(lPort, ip to rPort)
            }
            if (uid >= 10000) {
                activeSockets.add(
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

    internal fun parseConntrackLine(line: String): Pair<Int, Pair<String, Int>>? {
        if (!line.contains("tcp")) return null
        val tokens = tokenizeWhitespace(line, maxTokens = 32)
        var firstDst: String? = null
        var firstDport: Int? = null
        var firstSport: Int? = null
        for (t in tokens) {
            when {
                t.startsWith("dst=") && firstDst == null -> firstDst = t.removePrefix("dst=")
                t.startsWith("sport=") && firstSport == null -> firstSport = t.removePrefix("sport=").toIntOrNull()
                t.startsWith("dport=") && firstDport == null -> firstDport = t.removePrefix("dport=").toIntOrNull()
            }
            if (firstDst != null && firstSport != null && firstDport != null) {
                return firstSport to (firstDst to firstDport)
            }
        }
        return null
    }

    private fun tokenizeWhitespace(input: String, maxTokens: Int): List<String> {
        val result = ArrayList<String>(maxTokens.coerceAtMost(16))
        val len = input.length
        var i = 0
        while (i < len && result.size < maxTokens) {
            while (i < len && input[i] <= ' ') i++
            if (i >= len) break
            val start = i
            while (i < len && input[i] > ' ') i++
            result.add(input.substring(start, i))
        }
        return result
    }

    private fun getConntrackSnapshot(): ConntrackSnapshot {
        val now = System.currentTimeMillis()
        val current = cachedConntrack
        if (current != null && now - current.capturedAtMs <= SNAPSHOT_TTL_MS) {
            return current
        }
        return refreshConntrackSnapshot()
    }

    private fun refreshConntrackSnapshot(): ConntrackSnapshot {
        synchronized(conntrackLock) {
            val now = System.currentTimeMillis()
            val current = cachedConntrack
            if (current != null && now - current.capturedAtMs <= 25L) {
                return current
            }
            val map = HashMap<Int, Pair<String, Int>>(64)
            val file = File("/proc/net/nf_conntrack")
            if (file.canRead()) {
                runCatching {
                    file.bufferedReader().useLines { lines ->
                        for (line in lines) {
                            val parsed = parseConntrackLine(line)
                            if (parsed != null) {
                                map.putIfAbsent(parsed.first, parsed.second)
                            }
                        }
                    }
                }
            }
            return ConntrackSnapshot(
                capturedAtMs = System.currentTimeMillis(),
                sportToDestination = map,
            ).also { cachedConntrack = it }
        }
    }

    internal fun decodeProcIp(hex: String, isV6: Boolean): String {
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

/**
 * Parses modern Android 12–16 multi-line `dumpsys netstats` (`NetworkStatsHistory` with `rxBytes`/`txBytes`)
 * as well as legacy `rb`/`tb` format and `/proc/net/xt_qtaguid/stats`, preserving foreground vs background
 * (`set=FOREGROUND` vs `set=DEFAULT`/`set=BACKGROUND`) and network type (`WIFI` vs `MOBILE`).
 */
object NetstatsDumpParser {

    data class UidBytes(
        val rxBytes: Long = 0L,
        val txBytes: Long = 0L,
        val bgRxBytes: Long = 0L,
        val bgTxBytes: Long = 0L,
        val lastNetworkType: String = "UNKNOWN",
    )

    private val uidAttrRegex = Regex("""\buid=(\d+)\b""")
    private val rxBytesRegex = Regex("""\b(?:rxBytes|rb)=(\d+)\b""")
    private val txBytesRegex = Regex("""\b(?:txBytes|tb)=(\d+)\b""")

    fun parseDumpsysNetstats(text: String): Map<Int, UidBytes> {
        val totals = LinkedHashMap<Int, UidBytes>()
        var currentUid: Int? = null
        var currentIsBackground = false
        var currentNetworkType = "UNKNOWN"
        var inXtOrDevNonUidSection = false

        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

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

            if (line.contains("tag=0x") && !line.contains("tag=0x0")) {
                currentUid = null
                continue
            }

            if (line.contains("type=WIFI", ignoreCase = true)) {
                currentNetworkType = "WIFI"
            } else if (line.contains("type=MOBILE", ignoreCase = true)) {
                currentNetworkType = "MOBILE"
            }

            if (line.contains("set=FOREGROUND", ignoreCase = true)) {
                currentIsBackground = false
            } else if (line.contains("set=DEFAULT", ignoreCase = true) || line.contains("set=BACKGROUND", ignoreCase = true)) {
                currentIsBackground = true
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
                        bgRxBytes = prev.bgRxBytes + if (currentIsBackground) rx else 0L,
                        bgTxBytes = prev.bgTxBytes + if (currentIsBackground) tx else 0L,
                        lastNetworkType = if (currentNetworkType != "UNKNOWN") currentNetworkType else prev.lastNetworkType,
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
                val iface = cols[1]
                val cntSet = cols[4].toIntOrNull() ?: 0
                val uid = cols[3].toIntOrNull() ?: return@forEach
                val rxBytes = cols[5].toLongOrNull() ?: 0L
                val txBytes = cols[7].toLongOrNull() ?: 0L
                if (uid >= 10000) {
                    val isBg = cntSet == 0
                    val netType = when {
                        iface.startsWith("wlan") -> "WIFI"
                        iface.startsWith("rmnet") || iface.startsWith("ccmni") || iface.startsWith("pdp") -> "MOBILE"
                        else -> "UNKNOWN"
                    }
                    val prev = map[uid] ?: UidBytes()
                    map[uid] = UidBytes(
                        rxBytes = prev.rxBytes + rxBytes,
                        txBytes = prev.txBytes + txBytes,
                        bgRxBytes = prev.bgRxBytes + if (isBg) rxBytes else 0L,
                        bgTxBytes = prev.bgTxBytes + if (isBg) txBytes else 0L,
                        lastNetworkType = if (netType != "UNKNOWN") netType else prev.lastNetworkType,
                    )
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
    private val lastXtBytes = ConcurrentHashMap<Int, NetstatsDumpParser.UidBytes>()
    private val lastDumpsysBytes = ConcurrentHashMap<Int, NetstatsDumpParser.UidBytes>()
    private val lastTrafficStatsBytes = ConcurrentHashMap<Int, NetstatsDumpParser.UidBytes>()
    private val lastSocketSeen = ConcurrentHashMap<String, Long>()
    private val reverseDnsCache = ConcurrentHashMap<String, String>()
    private val reverseDnsPending = ConcurrentHashMap.newKeySet<String>()
    private val uidFgHint = ConcurrentHashMap<Int, Boolean>()
    private val uidNetHint = ConcurrentHashMap<Int, String>()
    private val reverseDnsExecutor = java.util.concurrent.Executors.newFixedThreadPool(2) { r ->
        Thread(r, "BigEye-RevDns").apply { isDaemon = true }
    }

    @Volatile
    private var lastDumpsysAtMs = 0L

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
        runCatching { reverseDnsExecutor.shutdownNow() }
    }

    fun pollOnceNow() = pollOnce()

    private fun scheduleReverseDnsLookup(ip: String) {
        if (ip.isBlank() || reverseDnsCache.containsKey(ip) || reverseDnsCache.size >= 4096) return
        if (!reverseDnsPending.add(ip)) return
        runCatching {
            reverseDnsExecutor.execute {
                try {
                    val host = runCatching {
                        InetAddress.getByName(ip).canonicalHostName.trim().trimEnd('.')
                    }.getOrNull().orEmpty()
                    if (host.isNotBlank() && !host.equals(ip, ignoreCase = true)) {
                        reverseDnsCache[ip] = host
                    }
                } finally {
                    reverseDnsPending.remove(ip)
                }
            }
        }.onFailure { reverseDnsPending.remove(ip) }
    }

    private fun pollOnce() {
        val now = System.currentTimeMillis()
        val sockets = ProcNetLookup.readActiveSockets()
        val latestEndpointForUid = HashMap<Int, String>()
        val activeUids = LinkedHashSet<Int>()
        val seenInThisPoll = HashSet<String>(sockets.size)
        for (sock in sockets) {
            activeUids.add(sock.uid)
            val resolvedHost = dnsRelay.resolveHostForIp(sock.remoteIp)
                ?: reverseDnsCache[sock.remoteIp]
            if (resolvedHost == null) {
                scheduleReverseDnsLookup(sock.remoteIp)
            }
            val host = resolvedHost ?: sock.remoteIp
            latestEndpointForUid[sock.uid] = host

            val dedupKey = "${sock.uid}:${sock.protocol}:${sock.remoteIp}:${sock.remotePort}"
            if (!seenInThisPoll.add(dedupKey)) continue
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
                        isEncrypted = sock.remotePort == 443 || sock.remotePort == 853,
                    )
                )
            }
        }

        val xtTotals = readXtQtaguidTotals()
        if (xtTotals != null) {
            emitDeltasFromSource(xtTotals, lastXtBytes, latestEndpointForUid, now)
            return
        }

        // Refresh dumpsys hints & deltas on its own separate baseline (never mixed with TrafficStats)
        if (now - lastDumpsysAtMs >= DUMPSYS_REFRESH_INTERVAL_MS || lastDumpsysBytes.isEmpty()) {
            lastDumpsysAtMs = now
            val dumpsysTotals = readDumpsysUidTotals()
            for ((uid, totals) in dumpsysTotals) {
                uidNetHint[uid] = totals.lastNetworkType
            }
            // Only emit from dumpsys if TrafficStats isn't supplying deltas for this UID
            emitDeltasFromSource(
                currentTotals = dumpsysTotals,
                baselineMap = lastDumpsysBytes,
                latestEndpointForUid = latestEndpointForUid,
                now = now,
                skipIfInMap = lastTrafficStatsBytes,
            )
        }

        val fastTotals = readFastTrafficStatsTotals(activeUids + lastDumpsysBytes.keys)
        if (fastTotals.isNotEmpty()) {
            emitDeltasFromSource(fastTotals, lastTrafficStatsBytes, latestEndpointForUid, now)
        }
    }

    private fun emitDeltasFromSource(
        currentTotals: Map<Int, NetstatsDumpParser.UidBytes>,
        baselineMap: ConcurrentHashMap<Int, NetstatsDumpParser.UidBytes>,
        latestEndpointForUid: Map<Int, String>,
        now: Long,
        skipIfInMap: ConcurrentHashMap<Int, NetstatsDumpParser.UidBytes>? = null,
    ) {
        for ((uid, totals) in currentTotals) {
            uidNetHint[uid] = totals.lastNetworkType
            val prev = baselineMap.put(uid, totals)
            if (prev != null) {
                if (skipIfInMap != null && skipIfInMap.containsKey(uid)) continue
                val rxDelta = (totals.rxBytes - prev.rxBytes).coerceAtLeast(0L)
                val txDelta = (totals.txBytes - prev.txBytes).coerceAtLeast(0L)
                val bgRxDelta = (totals.bgRxBytes - prev.bgRxBytes).coerceAtLeast(0L)
                val bgTxDelta = (totals.bgTxBytes - prev.bgTxBytes).coerceAtLeast(0L)
                if (rxDelta > 0L || txDelta > 0L) {
                    val isMostlyBackground = if (totals.bgRxBytes == prev.bgRxBytes && totals.bgTxBytes == prev.bgTxBytes) {
                        !(uidFgHint[uid] ?: true)
                    } else {
                        val fg = (bgRxDelta + bgTxDelta) <= ((rxDelta + txDelta) / 2L)
                        uidFgHint[uid] = fg
                        !fg
                    }
                    onStatsDelta(
                        DaemonEvent.NetStatsDelta(
                            uid = uid,
                            domain = latestEndpointForUid[uid] ?: "",
                            bytesSentDelta = txDelta,
                            bytesReceivedDelta = rxDelta,
                            timestamp = now,
                            isForeground = !isMostlyBackground,
                            networkType = totals.lastNetworkType,
                        )
                    )
                }
            }
        }
    }

    private fun readFastTrafficStatsTotals(uids: Set<Int>): Map<Int, NetstatsDumpParser.UidBytes> {
        val map = LinkedHashMap<Int, NetstatsDumpParser.UidBytes>(uids.size)
        for (uid in uids) {
            if (uid < 10000) continue
            val rx = runCatching { TrafficStats.getUidRxBytes(uid) }.getOrDefault(-1L)
            val tx = runCatching { TrafficStats.getUidTxBytes(uid) }.getOrDefault(-1L)
            if (rx >= 0L && tx >= 0L) {
                val prev = lastTrafficStatsBytes[uid]
                map[uid] = NetstatsDumpParser.UidBytes(
                    rxBytes = rx,
                    txBytes = tx,
                    bgRxBytes = prev?.bgRxBytes ?: 0L,
                    bgTxBytes = prev?.bgTxBytes ?: 0L,
                    lastNetworkType = uidNetHint[uid] ?: prev?.lastNetworkType ?: "UNKNOWN",
                )
            }
        }
        return map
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

    companion object {
        private const val DUMPSYS_REFRESH_INTERVAL_MS = 15_000L
    }
}
