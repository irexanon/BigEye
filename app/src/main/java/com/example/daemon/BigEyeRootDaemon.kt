package com.example.daemon

import android.os.Process
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

object BigEyeRootDaemon {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        classDiscriminator = "type"
    }

    private val running = AtomicBoolean(true)
    private val clients = CopyOnWriteArrayList<ClientSession>()
    private var startedAt = System.currentTimeMillis()
    private var expectedToken = ""

    @Volatile
    private var currentConfig = DaemonConfig()

    @JvmStatic
    fun main(args: Array<String>) {
        var ipcPort = 18890
        var proxyPort = 18888
        var dnsPort = 18853
        var certPem = ""
        var keyPem = ""

        for (arg in args) {
            when {
                arg.startsWith("--ipc-port=") -> ipcPort = arg.removePrefix("--ipc-port=").toIntOrNull() ?: 18890
                arg.startsWith("--token=") -> expectedToken = arg.removePrefix("--token=")
                arg.startsWith("--proxy-port=") -> proxyPort = arg.removePrefix("--proxy-port=").toIntOrNull() ?: 18888
                arg.startsWith("--dns-port=") -> dnsPort = arg.removePrefix("--dns-port=").toIntOrNull() ?: 18853
                arg.startsWith("--ca-cert-file=") -> certPem = runCatching {
                    java.io.File(arg.removePrefix("--ca-cert-file=")).readText()
                }.getOrDefault("")
                arg.startsWith("--ca-key-file=") -> keyPem = runCatching {
                    java.io.File(arg.removePrefix("--ca-key-file=")).readText()
                }.getOrDefault("")
            }
        }

        val certManager = if (certPem.isNotBlank() && keyPem.isNotBlank()) {
            DynamicCertManager.fromPem(certPem, keyPem)
        } else {
            val (c, k) = DynamicCertManager.generateRootCa()
            DynamicCertManager.fromPem(c, k)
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
        )

        val statsCollector = NetStatsCollector(
            dnsRelay = dnsRelay,
            onStatsDelta = { delta -> broadcast(delta) },
            onSocketObserved = { conn -> broadcast(conn) },
        )

        dnsRelay.start()
        mitmServer.start()
        statsCollector.start()

        val serverSocket = ServerSocket(ipcPort, 8, InetAddress.getByName("127.0.0.1"))
        println("BIGEYE_DAEMON_READY pid=${Process.myPid()} ipc=$ipcPort proxy=$proxyPort dns=$dnsPort")

        Thread({
            while (running.get()) {
                broadcast(
                    DaemonEvent.Heartbeat(
                        pid = Process.myPid(),
                        proxyPort = proxyPort,
                        dnsPort = dnsPort,
                        activeConnections = mitmServer.activeConnections.get(),
                        uptimeSec = (System.currentTimeMillis() - startedAt) / 1000L,
                    )
                )
                runCatching { Thread.sleep(2000L) }
            }
        }, "BigEye-Heartbeat").start()

        while (running.get() && !serverSocket.isClosed) {
            val socket = runCatching { serverSocket.accept() }.getOrNull() ?: break
            Thread({
                handleClient(socket, ruleEngine, mitmServer, serverSocket, dnsRelay, statsCollector)
            }, "BigEye-IpcClient").start()
        }
    }

    private fun handleClient(
        socket: Socket,
        ruleEngine: MitmRuleEngine,
        mitmServer: NettyMitmServer,
        serverSocket: ServerSocket,
        dnsRelay: DnsRelayServer,
        statsCollector: NetStatsCollector,
    ) {
        val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
        val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8))
        val session = ClientSession(socket, writer)
        var authenticated = expectedToken.isEmpty()

        try {
            if (authenticated) clients.add(session)
            while (running.get()) {
                val line = reader.readLine() ?: break
                val cmd = runCatching { json.decodeFromString<DaemonCommand>(line) }.getOrNull() ?: continue
                if (!authenticated) {
                    if (cmd is DaemonCommand.Auth && cmd.token == expectedToken) {
                        authenticated = true
                        clients.add(session)
                    } else {
                        break
                    }
                    continue
                }
                when (cmd) {
                    is DaemonCommand.Auth -> Unit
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
                        if (cmd.config.caCertPem.isNotBlank() && cmd.config.caKeyPem.isNotBlank()) {
                            runCatching {
                                mitmServer.updateCertManager(
                                    DynamicCertManager.fromPem(cmd.config.caCertPem, cmd.config.caKeyPem)
                                )
                            }
                        }
                    }
                    is DaemonCommand.ResolveBreakpoint -> {
                        ruleEngine.resolveBreakpoint(cmd)
                    }
                    is DaemonCommand.Shutdown -> {
                        running.set(false)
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

    private fun broadcast(event: DaemonEvent) {
        val line = json.encodeToString(event)
        for (client in clients) {
            if (!client.sendLine(line)) {
                clients.remove(client)
            }
        }
    }

    private class ClientSession(
        private val socket: Socket,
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
