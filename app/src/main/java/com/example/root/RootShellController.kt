package com.example.root

import android.content.Context
import android.os.Process
import com.example.daemon.BigEyeRootDaemon
import com.example.daemon.DaemonCommand
import com.example.daemon.DaemonConfig
import com.example.daemon.DaemonEvent
import com.example.daemon.DaemonRule
import com.example.data.InstalledAppsRepository
import com.example.data.local.BigEyeDao
import com.example.data.local.TrafficFlowEntity
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID

enum class RootStatus {
    CHECKING,
    GRANTED,
    DENIED,
}

data class DaemonRuntimeState(
    val running: Boolean = false,
    val pid: Int = 0,
    val activeConnections: Int = 0,
    val uptimeSec: Long = 0L,
    val lastError: String? = null,
)

data class ShellExecResult(
    val isSuccess: Boolean,
    val stdout: String,
    val stderr: String,
)

class RootShellController(
    private val context: Context,
    private val dao: BigEyeDao,
    private val appsRepo: InstalledAppsRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val shellMutex = Mutex()
    private val bulkMutex = Mutex()
    private var mainShell: Shell? = null
    private var bulkShell: Shell? = null

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        classDiscriminator = "type"
    }

    private val _rootStatus = MutableStateFlow(RootStatus.CHECKING)
    val rootStatus: StateFlow<RootStatus> = _rootStatus.asStateFlow()

    private val _daemonState = MutableStateFlow(DaemonRuntimeState())
    val daemonState: StateFlow<DaemonRuntimeState> = _daemonState.asStateFlow()

    private val _breakpoints = MutableSharedFlow<DaemonEvent.BreakpointPaused>(extraBufferCapacity = 16)
    val breakpoints: SharedFlow<DaemonEvent.BreakpointPaused> = _breakpoints.asSharedFlow()

    private val ipcPort = 18890
    private var ipcToken = UUID.randomUUID().toString()

    @Volatile
    private var ipcWriter: BufferedWriter? = null

    @Volatile
    private var ipcSocket: Socket? = null

    suspend fun checkRootAccess(): Boolean = withContext(Dispatchers.IO) {
        _rootStatus.value = RootStatus.CHECKING
        val shell = getOrBuildRootShell(bulk = false)
        val granted = shell?.isRoot == true
        _rootStatus.value = if (granted) RootStatus.GRANTED else RootStatus.DENIED
        granted
    }

    suspend fun runRoot(command: String, bulk: Boolean = false): ShellExecResult = withContext(Dispatchers.IO) {
        val mutex = if (bulk) bulkMutex else shellMutex
        mutex.withLock {
            val shell = getOrBuildRootShell(bulk = bulk)
            if (shell == null || !shell.isRoot) {
                _rootStatus.value = RootStatus.DENIED
                return@withLock ShellExecResult(false, "", "Root shell unavailable")
            }
            _rootStatus.value = RootStatus.GRANTED
            val res = shell.newJob().add(command).exec()
            ShellExecResult(
                isSuccess = res.isSuccess,
                stdout = res.out.joinToString("\n"),
                stderr = res.err.joinToString("\n"),
            )
        }
    }

    private fun getOrBuildRootShell(bulk: Boolean): Shell? {
        val existing = if (bulk) bulkShell else mainShell
        if (existing != null && existing.isAlive && existing.isRoot) {
            return existing
        }
        val cached = Shell.getCachedShell()
        if (!bulk && cached != null) {
            if (cached.isAlive && cached.isRoot) {
                mainShell = cached
                return cached
            } else {
                runCatching { cached.close() }
            }
        }
        val created = runCatching {
            Shell.Builder.create()
                .setFlags(Shell.FLAG_MOUNT_MASTER)
                .setTimeout(15L)
                .build()
        }.getOrNull() ?: return null

        if (!created.isRoot) {
            runCatching { created.close() }
            return null
        }
        if (bulk) bulkShell = created else mainShell = created
        return created
    }

    suspend fun startEngine(
        proxyPort: Int,
        dnsPort: Int,
        globalCaptureAll: Boolean,
        caCertPem: String,
        caKeyPem: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (!checkRootAccess()) {
            return@withContext Result.failure(IllegalStateException("Root access denied"))
        }

        stopEngineInternal()
        ipcToken = UUID.randomUUID().toString()

        val caDir = File(context.filesDir, "ca").apply { mkdirs() }
        val certFile = File(caDir, "bigeye_ca.crt").apply { writeText(caCertPem) }
        val keyFile = File(caDir, "bigeye_ca.key").apply { writeText(caKeyPem) }

        val daemonClass = BigEyeRootDaemon::class.java.name
        val launchCmd = """
            APK_PATH=${'$'}(pm path ${context.packageName} | head -n 1 | cut -d: -f2)
            CLASSPATH=${'$'}APK_PATH nohup /system/bin/app_process /system/bin $daemonClass \
                --ipc-port=$ipcPort \
                --token=$ipcToken \
                --proxy-port=$proxyPort \
                --dns-port=$dnsPort \
                --ca-cert-file=${certFile.absolutePath} \
                --ca-key-file=${keyFile.absolutePath} \
                >/dev/null 2>&1 &
            echo ${'$'}!
        """.trimIndent()

        val res = runRoot(launchCmd, bulk = true)
        if (!res.isSuccess) {
            _daemonState.value = DaemonRuntimeState(running = false, lastError = res.stderr.ifBlank { "Failed to start root daemon" })
            return@withContext Result.failure(IllegalStateException(_daemonState.value.lastError))
        }

        var connected = false
        for (attempt in 0 until 20) {
            delay(200L)
            if (connectIpcClient()) {
                connected = true
                break
            }
        }
        if (!connected) {
            _daemonState.value = DaemonRuntimeState(running = false, lastError = "Daemon started but IPC socket did not respond")
            return@withContext Result.failure(IllegalStateException(_daemonState.value.lastError))
        }

        syncPolicyAndRules(proxyPort, dnsPort, globalCaptureAll, caCertPem, caKeyPem)
        _daemonState.value = DaemonRuntimeState(running = true)
        Result.success(Unit)
    }

    suspend fun syncPolicyAndRules(
        proxyPort: Int,
        dnsPort: Int,
        globalCaptureAll: Boolean,
        caCertPem: String = "",
        caKeyPem: String = "",
    ) = withContext(Dispatchers.IO) {
        val policies = dao.getAllPolicies()
        val rules = dao.getEnabledRules().map {
            DaemonRule(
                id = it.id,
                name = it.name,
                hostPattern = it.hostPattern,
                pathPattern = it.pathPattern,
                actionType = it.actionType,
                matchKey = it.matchKey,
                targetValue = it.targetValue,
            )
        }
        sendCommand(
            DaemonCommand.UpdateConfig(
                DaemonConfig(
                    proxyPort = proxyPort,
                    dnsPort = dnsPort,
                    appUid = Process.myUid(),
                    caCertPem = caCertPem,
                    caKeyPem = caKeyPem,
                    globalCaptureAll = globalCaptureAll,
                    inspectedUids = policies.filter { it.inspectHttps }.map { it.uid }.toSet(),
                    rules = rules,
                )
            )
        )
        if (_daemonState.value.running || ipcSocket?.isConnected == true) {
            val iptablesScript = IptablesController.buildApplyScript(
                appUid = Process.myUid(),
                proxyPort = proxyPort,
                dnsPort = dnsPort,
                globalCaptureAll = globalCaptureAll,
                policies = policies,
            )
            runRoot(iptablesScript, bulk = true)
        }
    }

    suspend fun stopEngine() = withContext(Dispatchers.IO) {
        stopEngineInternal()
    }

    private suspend fun stopEngineInternal() {
        runRoot(IptablesController.buildTeardownScript(), bulk = true)
        sendCommand(DaemonCommand.Shutdown)
        runCatching { ipcSocket?.close() }
        ipcSocket = null
        ipcWriter = null
        runRoot("pkill -f com.example.daemon.BigEyeRootDaemon 2>/dev/null || true", bulk = true)
        _daemonState.value = DaemonRuntimeState(running = false)
    }

    suspend fun resolveBreakpoint(command: DaemonCommand.ResolveBreakpoint) = withContext(Dispatchers.IO) {
        sendCommand(command)
    }

    suspend fun fetchIptablesDiagnostics(): String {
        val res = runRoot(IptablesController.buildDiagnosticsScript(), bulk = true)
        return if (res.isSuccess) res.stdout else res.stderr
    }

    private fun connectIpcClient(): Boolean {
        return runCatching {
            val sock = Socket()
            sock.connect(InetSocketAddress("127.0.0.1", ipcPort), 1000)
            val writer = BufferedWriter(OutputStreamWriter(sock.getOutputStream(), Charsets.UTF_8))
            val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8))
            ipcSocket = sock
            ipcWriter = writer

            val authLine = json.encodeToString<DaemonCommand>(DaemonCommand.Auth(ipcToken))
            writer.write(authLine)
            writer.newLine()
            writer.flush()

            scope.launch {
                listenEvents(sock, reader)
            }
            true
        }.getOrDefault(false)
    }

    private suspend fun listenEvents(sock: Socket, reader: BufferedReader) {
        try {
            while (!sock.isClosed) {
                val line = reader.readLine() ?: break
                val evt = runCatching { json.decodeFromString<DaemonEvent>(line) }.getOrNull() ?: continue
                when (evt) {
                    is DaemonEvent.Heartbeat -> {
                        _daemonState.value = DaemonRuntimeState(
                            running = true,
                            pid = evt.pid,
                            activeConnections = evt.activeConnections,
                            uptimeSec = evt.uptimeSec,
                        )
                    }
                    is DaemonEvent.FlowCaptured -> {
                        val appInfo = appsRepo.resolveByUid(evt.uid)
                        val pkg = appInfo?.packageName ?: if (evt.uid >= 0) "uid.${evt.uid}" else "unknown"
                        val label = appInfo?.appName ?: if (evt.uid >= 0) "UID ${evt.uid}" else "Unknown App"
                        dao.recordFlowWithAggregates(
                            TrafficFlowEntity(
                                uid = evt.uid,
                                packageName = pkg,
                                appName = label,
                                protocol = evt.protocol,
                                method = evt.method,
                                scheme = evt.scheme,
                                host = evt.host,
                                port = evt.port,
                                path = evt.path,
                                statusCode = evt.statusCode,
                                requestHeadersJson = evt.requestHeadersJson,
                                requestBody = evt.requestBody,
                                responseHeadersJson = evt.responseHeadersJson,
                                responseBody = evt.responseBody,
                                contentType = evt.contentType,
                                bytesSent = evt.bytesSent,
                                bytesReceived = evt.bytesReceived,
                                durationMs = evt.durationMs,
                                tlsStatus = evt.tlsStatus,
                                isPinnedError = evt.isPinnedError,
                                isRewritten = evt.isRewritten,
                                isWebSocket = evt.isWebSocket,
                                timestamp = evt.timestamp,
                            ),
                            isSystem = appInfo?.isSystem ?: false,
                        )
                    }
                    is DaemonEvent.NetStatsDelta -> {
                        val appInfo = appsRepo.resolveByUid(evt.uid)
                        val pkg = appInfo?.packageName ?: "uid.${evt.uid}"
                        val label = appInfo?.appName ?: "UID ${evt.uid}"
                        dao.mergeSocketDelta(
                            uid = evt.uid,
                            packageName = pkg,
                            appName = label,
                            domain = evt.domain,
                            bytesSentDelta = evt.bytesSentDelta,
                            bytesReceivedDelta = evt.bytesReceivedDelta,
                            timestamp = evt.timestamp,
                            isSystem = appInfo?.isSystem ?: false,
                        )
                    }
                    is DaemonEvent.BreakpointPaused -> {
                        _breakpoints.tryEmit(evt)
                    }
                }
            }
        } catch (_: Throwable) {
            // Stream closed
        } finally {
            _daemonState.value = _daemonState.value.copy(running = false)
        }
    }

    @Synchronized
    private fun sendCommand(cmd: DaemonCommand) {
        val writer = ipcWriter ?: return
        runCatching {
            writer.write(json.encodeToString(cmd))
            writer.newLine()
            writer.flush()
        }
    }
}
