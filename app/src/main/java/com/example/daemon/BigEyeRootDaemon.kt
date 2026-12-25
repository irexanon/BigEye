package com.example.daemon

import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.Process
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.ArrayDeque
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

object BigEyeRootDaemon {

    private const val RING_BUFFER_CAPACITY = 500

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        classDiscriminator = "type"
    }

    private val running = AtomicBoolean(true)
    private val clients = CopyOnWriteArrayList<ClientSession>()
    private val eventRingBuffer = ArrayDeque<String>(RING_BUFFER_CAPACITY)
    private val ringLock = Any()

    private var startedAt = System.currentTimeMillis()
    private var allowedClientUid: Int = -1

    @Volatile
    private var currentConfig = DaemonConfig()

    @Volatile
    private var tcpdumpProcess: java.lang.Process? = null

    @Volatile
    private var pcapMode: String = "OFF"

    @Volatile
    private var lastPcapUidSignature: String = ""

    @Volatile
    private var nflogSupportedCache: Boolean? = null

    @Volatile
    private var lastAppliedCaCertPem: String = ""

    @Volatile
    private var lastAppliedBrowserCaCertPem: String = ""

    @JvmStatic
    fun main(args: Array<String>) {
        var socketName = DaemonProtocolVersion.UNIX_SOCKET_NAME
        var proxyPort = 18888
        var dnsPort = 18853
        var certPem = ""
        var keyPem = ""
        var browserCertPem = ""
        var browserKeyPem = ""

        for (arg in args) {
            when {
                arg.startsWith("--socket-name=") -> socketName = arg.removePrefix("--socket-name=").ifBlank { DaemonProtocolVersion.UNIX_SOCKET_NAME }
                arg.startsWith("--client-uid=") -> allowedClientUid = arg.removePrefix("--client-uid=").toIntOrNull() ?: -1
                arg.startsWith("--proxy-port=") -> proxyPort = arg.removePrefix("--proxy-port=").toIntOrNull() ?: 18888
                arg.startsWith("--dns-port=") -> dnsPort = arg.removePrefix("--dns-port=").toIntOrNull() ?: 18853
                arg.startsWith("--ca-cert-file=") -> certPem = runCatching {
                    File(arg.removePrefix("--ca-cert-file=")).readText()
                }.getOrDefault("")
                arg.startsWith("--ca-key-file=") -> keyPem = runCatching {
                    File(arg.removePrefix("--ca-key-file=")).readText()
                }.getOrDefault("")
                arg.startsWith("--browser-ca-cert-file=") -> browserCertPem = runCatching {
                    File(arg.removePrefix("--browser-ca-cert-file=")).readText()
                }.getOrDefault("")
                arg.startsWith("--browser-ca-key-file=") -> browserKeyPem = runCatching {
                    File(arg.removePrefix("--browser-ca-key-file=")).readText()
                }.getOrDefault("")
            }
        }

        val certManager = if (certPem.isNotBlank() && keyPem.isNotBlank()) {
            lastAppliedCaCertPem = certPem
            DynamicCertManager.fromPem(certPem, keyPem)
        } else {
            val (c, k) = DynamicCertManager.generateRootCa()
            lastAppliedCaCertPem = c
            DynamicCertManager.fromPem(c, k)
        }
        val browserCertManager = if (browserCertPem.isNotBlank() && browserKeyPem.isNotBlank()) {
            runCatching {
                DynamicCertManager.fromPem(browserCertPem, browserKeyPem).also {
                    lastAppliedBrowserCaCertPem = browserCertPem
                }
            }.getOrNull()
        } else {
            null
        }

        val ruleEngine = MitmRuleEngine(json) { bpEvent ->
            broadcast(bpEvent)
        }

        val dnsRelay = DnsRelayServer(dnsPort) { uid, domain, ips, blocked ->
            val now = System.currentTimeMillis()
            broadcast(
                DaemonEvent.DnsResolved(
                    uid = uid,
                    domain = domain,
                    ips = ips,
                    blocked = blocked,
                    timestamp = now,
                )
            )
            broadcast(
                DaemonEvent.ConnectionObserved(
                    uid = uid,
                    domain = domain,
                    remoteIp = ips.firstOrNull() ?: "",
                    remotePort = 53,
                    protocol = "DNS",
                    blocked = blocked,
                    timestamp = now,
                    blockReason = if (blocked) "Blocked via DNS NXDOMAIN" else "",
                    isEncrypted = false,
                )
            )
        }

        val mitmServer = NettyMitmServer(
            port = proxyPort,
            certManager = certManager,
            ruleEngine = ruleEngine,
            dnsRelay = dnsRelay,
            onFlowCaptured = { flow -> broadcast(flow) },
            onConnectionObserved = { conn -> broadcast(conn) },
            browserCertManager = browserCertManager,
        )

        val statsCollector = NetStatsCollector(
            dnsRelay = dnsRelay,
            onStatsDelta = { delta -> broadcast(delta) },
            onSocketObserved = { conn -> broadcast(conn) },
        )

        dnsRelay.start()
        mitmServer.start()
        statsCollector.start()

        val serverSocket = LocalServerSocket(socketName)
        println(
            "BIGEYE_DAEMON_READY pid=${Process.myPid()} proto=${DaemonProtocolVersion.CURRENT} " +
                "sock=$socketName proxy=$proxyPort dns=$dnsPort ipv6=${mitmServer.ipv6Bound}"
        )

        Thread({
            while (running.get()) {
                val pcapRunning = tcpdumpProcess?.isAlive == true
                if (!pcapRunning && (pcapMode == "TCPDUMP_GLOBAL" || pcapMode == "NFLOG_UID")) {
                    pcapMode = "OFF"
                }
                broadcast(
                    DaemonEvent.Heartbeat(
                        protocolVersion = DaemonProtocolVersion.CURRENT,
                        pid = Process.myPid(),
                        proxyPort = proxyPort,
                        dnsPort = dnsPort,
                        activeConnections = mitmServer.activeConnections.get(),
                        uptimeSec = (System.currentTimeMillis() - startedAt) / 1000L,
                        pcapActive = pcapRunning,
                        pcapMode = pcapMode,
                        ipv6Bound = mitmServer.ipv6Bound && dnsRelay.ipv6Bound,
                    ),
                    bufferInRing = false,
                )
                runCatching { Thread.sleep(2000L) }
            }
        }, "BigEye-Heartbeat").start()

        while (running.get()) {
            val socket = runCatching { serverSocket.accept() }.getOrNull() ?: break
            Thread({
                handleClient(socket, ruleEngine, mitmServer, serverSocket, dnsRelay, statsCollector)
            }, "BigEye-IpcClient").start()
        }
    }

    private fun handleClient(
        socket: LocalSocket,
        ruleEngine: MitmRuleEngine,
        mitmServer: NettyMitmServer,
        serverSocket: LocalServerSocket,
        dnsRelay: DnsRelayServer,
        statsCollector: NetStatsCollector,
    ) {
        // Verify peer UID using kernel SO_PEERCRED — fail closed if --client-uid is missing/invalid
        val peerUid = runCatching { socket.peerCredentials.uid }.getOrDefault(-1)
        if (!isPeerUidAuthorized(peerUid, allowedClientUid)) {
            runCatching { socket.close() }
            return
        }

        val reader = BufferedReader(InputStreamReader(socket.inputStream, Charsets.UTF_8))
        val writer = BufferedWriter(OutputStreamWriter(socket.outputStream, Charsets.UTF_8))
        val session = ClientSession(socket, writer)

        try {
            // Replay missed events buffered while UI was disconnected
            val backlog: List<String> = synchronized(ringLock) { eventRingBuffer.toList() }
            for (line in backlog) {
                if (!session.sendLine(line)) return
            }
            clients.add(session)

            while (running.get()) {
                val line = reader.readLine() ?: break
                val cmd = runCatching { json.decodeFromString<DaemonCommand>(line) }.getOrNull() ?: continue
                when (cmd) {
                    is DaemonCommand.Hello -> {
                        // Acknowledge immediately with a fresh heartbeat carrying protocolVersion
                        session.sendLine(
                            json.encodeToString<DaemonEvent>(
                                DaemonEvent.Heartbeat(
                                    protocolVersion = DaemonProtocolVersion.CURRENT,
                                    pid = Process.myPid(),
                                    proxyPort = currentConfig.proxyPort,
                                    dnsPort = currentConfig.dnsPort,
                                    activeConnections = mitmServer.activeConnections.get(),
                                    uptimeSec = (System.currentTimeMillis() - startedAt) / 1000L,
                                    pcapActive = tcpdumpProcess?.isAlive == true,
                                    pcapMode = pcapMode,
                                    ipv6Bound = mitmServer.ipv6Bound,
                                )
                            )
                        )
                    }
                    is DaemonCommand.UpdateConfig -> {
                        currentConfig = cmd.config
                        ruleEngine.updateRules(cmd.config.rules)
                        dnsRelay.updateBlockedDomains(
                            cmd.config.blockedDomains.map {
                                BlockedDomainRule(
                                    uid = it.uid,
                                    domain = it.domain,
                                    includeSubdomains = it.includeSubdomains,
                                )
                            }
                        )
                        mitmServer.updateBlockedDomains(cmd.config.blockedDomains)
                        mitmServer.updateBrowserUids(cmd.config.browserUids)
                        if (cmd.config.caCertPem.isNotBlank() &&
                            cmd.config.caKeyPem.isNotBlank() &&
                            cmd.config.caCertPem != lastAppliedCaCertPem
                        ) {
                            runCatching {
                                mitmServer.updateCertManager(
                                    DynamicCertManager.fromPem(cmd.config.caCertPem, cmd.config.caKeyPem)
                                )
                                lastAppliedCaCertPem = cmd.config.caCertPem
                            }
                        }
                        if (cmd.config.browserCaCertPem.isNotBlank() &&
                            cmd.config.browserCaKeyPem.isNotBlank() &&
                            cmd.config.browserCaCertPem != lastAppliedBrowserCaCertPem
                        ) {
                            runCatching {
                                mitmServer.updateBrowserCertManager(
                                    DynamicCertManager.fromPem(cmd.config.browserCaCertPem, cmd.config.browserCaKeyPem)
                                )
                                lastAppliedBrowserCaCertPem = cmd.config.browserCaCertPem
                            }
                        }
                        syncPcapCapture(
                            enabled = cmd.config.pcapEnabled,
                            outputPath = cmd.config.pcapOutputPath,
                            inspectedUids = cmd.config.inspectedUids,
                            globalCaptureAll = cmd.config.globalCaptureAll,
                        )
                    }
                    is DaemonCommand.ResolveBreakpoint -> {
                        ruleEngine.resolveBreakpoint(cmd)
                    }
                    is DaemonCommand.Shutdown -> {
                        running.set(false)
                        stopPcapCapture()
                        statsCollector.stop()
                        dnsRelay.stop()
                        mitmServer.stop()
                        runCatching { serverSocket.close() }
                        break
                    }
                }
            }
        } finally {
            clients.remove(session)
            runCatching { socket.close() }
        }
    }

    internal fun isPeerUidAuthorized(peerUid: Int, allowedUid: Int): Boolean {
        if (peerUid < 0) return false
        if (peerUid == 0) return true
        if (allowedUid <= 0) return false
        return peerUid == allowedUid
    }

    internal fun isSafePcapPath(outputPath: String): Boolean {
        if (outputPath.isBlank()) return false
        if (outputPath.any { it.code < 0x20 || it == '\u007f' }) return false
        if (outputPath.contains("..")) return false
        val canonical = runCatching { File(outputPath).canonicalPath }.getOrNull() ?: return false
        val allowedRoots = listOf(
            "/data/data/com.bigeye.app/cache/",
            "/data/data/com.bigeye.app/files/",
            "/data/user/0/com.bigeye.app/cache/",
            "/data/user/0/com.bigeye.app/files/",
            "/data/user_de/0/com.bigeye.app/cache/",
            "/data/user_de/0/com.bigeye.app/files/",
        )
        val inAllowedRoot = allowedRoots.any { canonical.startsWith(it) }
        val validExt = canonical.endsWith(".pcap", ignoreCase = true) ||
            canonical.endsWith(".pcapng", ignoreCase = true)
        return inAllowedRoot && validExt
    }

    private fun syncPcapCapture(
        enabled: Boolean,
        outputPath: String,
        inspectedUids: Set<Int>,
        globalCaptureAll: Boolean,
    ) {
        if (!enabled || outputPath.isBlank()) {
            stopPcapCapture()
            return
        }
        if (!isSafePcapPath(outputPath)) {
            stopPcapCapture()
            pcapMode = "FLOW_PCAPNG"
            return
        }
        val safePath = runCatching { File(outputPath).canonicalPath }.getOrNull() ?: run {
            stopPcapCapture()
            pcapMode = "FLOW_PCAPNG"
            return
        }
        val uidSig = if (globalCaptureAll) "ALL" else inspectedUids.sorted().joinToString(",")
        if (tcpdumpProcess?.isAlive == true && uidSig == lastPcapUidSignature) return
        if (tcpdumpProcess?.isAlive == true) {
            runCatching { tcpdumpProcess?.destroy() }
            tcpdumpProcess = null
        }

        // Only execute tcpdump from read-only system/vendor partitions (never /data/local/tmp)
        val tcpdumpBin = listOf("/system/xbin/tcpdump", "/system/bin/tcpdump", "/vendor/bin/tcpdump")
            .firstOrNull { path ->
                val f = File(path)
                f.isFile && f.canExecute()
            }
        if (tcpdumpBin == null) {
            pcapMode = "FLOW_PCAPNG"
            lastPcapUidSignature = uidSig
            return
        }

        val useNflog = !globalCaptureAll && inspectedUids.isNotEmpty() && supportsNflog(tcpdumpBin)
        val iface = if (useNflog) "nflog:100" else "any"
        runCatching {
            File(safePath).parentFile?.mkdirs()
            tcpdumpProcess = ProcessBuilder(
                tcpdumpBin, "-i", iface, "-s", "0", "-U", "-w", safePath,
            ).redirectErrorStream(true).start()
            pcapMode = if (useNflog) "NFLOG_UID" else "TCPDUMP_GLOBAL"
            lastPcapUidSignature = uidSig
        }.onFailure {
            pcapMode = "FLOW_PCAPNG"
        }
    }

    private fun supportsNflog(tcpdumpBin: String): Boolean {
        nflogSupportedCache?.let { return it }
        val supported = runCatching {
            val proc = ProcessBuilder(tcpdumpBin, "-D").redirectErrorStream(true).start()
            val out = proc.inputStream.bufferedReader().use { it.readText() }
            proc.waitFor()
            out.contains("nflog", ignoreCase = true)
        }.getOrDefault(false)
        nflogSupportedCache = supported
        return supported
    }

    private fun stopPcapCapture() {
        runCatching { tcpdumpProcess?.destroy() }
        tcpdumpProcess = null
        lastPcapUidSignature = ""
        pcapMode = "OFF"
    }

    private fun broadcast(event: DaemonEvent, bufferInRing: Boolean = true) {
        val line = json.encodeToString(event)
        if (bufferInRing) {
            synchronized(ringLock) {
                if (eventRingBuffer.size >= RING_BUFFER_CAPACITY) {
                    eventRingBuffer.removeFirst()
                }
                eventRingBuffer.addLast(line)
            }
        }
        for (client in clients) {
            if (!client.sendLine(line)) {
                clients.remove(client)
            }
        }
    }

    private class ClientSession(
        private val socket: LocalSocket,
        private val writer: BufferedWriter,
    ) {
        @Synchronized
        fun sendLine(line: String): Boolean {
            return runCatching {
                writer.write(line)
                writer.newLine()
                writer.flush()
                true
            }.getOrElse {
                runCatching { socket.close() }
                false
            }
        }
    }
}
