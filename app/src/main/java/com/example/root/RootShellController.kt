package com.example.root

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import android.os.Process
import com.example.daemon.BigEyeRootDaemon
import com.example.daemon.DaemonCommand
import com.example.daemon.DaemonConfig
import com.example.daemon.DaemonDomainBlock
import com.example.daemon.DaemonEvent
import com.example.daemon.DaemonProtocolVersion
import com.example.daemon.DaemonRule
import com.example.daemon.NetstatsDumpParser
import com.example.data.InstalledAppsRepository
import com.example.data.local.BigEyeDao
import com.example.data.local.BodyFileStore
import com.example.data.local.ConnectionEventEntity
import com.example.data.local.TrafficFlowEntity
import com.example.privacy.AlertsEngine
import com.example.privacy.OfflineCountryLookup
import com.example.privacy.PiiDetector
import com.example.service.CaptureForegroundService
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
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
import java.util.concurrent.ConcurrentHashMap

enum class RootStatus {
    CHECKING,
    GRANTED,
    DENIED,
}

data class DaemonRuntimeState(
    val running: Boolean = false,
    val pid: Int = 0,
    val protocolVersion: Int = DaemonProtocolVersion.CURRENT,
    val activeConnections: Int = 0,
    val uptimeSec: Long = 0L,
    val lastError: String? = null,
    val passiveTelemetryActive: Boolean = false,
    val lastPassivePollAt: Long = 0L,
    val ipv6Bound: Boolean = false,
    val pcapActive: Boolean = false,
    val pcapMode: String = "OFF",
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
    private val bodyFileStore: BodyFileStore,
    private val alertsEngine: AlertsEngine,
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

    @Volatile
    private var ipcWriter: BufferedWriter? = null

    @Volatile
    private var ipcSocket: LocalSocket? = null

    @Volatile
    private var lastProxyPort: Int = 18888

    @Volatile
    private var lastDnsPort: Int = 18853

    @Volatile
    private var lastGlobalCaptureAll: Boolean = false

    @Volatile
    private var lastInterceptDnsForAll: Boolean = true

    @Volatile
    private var lastPcapEnabled: Boolean = false

    val livePcapFile: File
        get() = File(context.cacheDir, "exports/bigeye_live.pcapng").apply { parentFile?.mkdirs() }

    private val passiveBaseline = ConcurrentHashMap<Int, NetstatsDumpParser.UidBytes>()
    private val uidForegroundHints = ConcurrentHashMap<Int, Boolean>()
    private var passivePollingJob: Job? = null

    @Volatile
    private var cachedFgPackages: Set<String> = emptySet()

    @Volatile
    private var cachedFgAtMs: Long = 0L

    @Volatile
    private var retentionDays: Int = 7

    @Volatile
    private var lastPruneAtMs: Long = 0L

    fun setRetentionDays(days: Int) {
        retentionDays = days.coerceIn(1, 365)
    }

    private fun resolveForegroundState(uid: Int, packageName: String, screenOn: Boolean): Boolean {
        if (!screenOn) return false
        if (uid == Process.myUid()) return true
        val fgPkgs = getForegroundPackagesSnapshot()
        if (fgPkgs.isNotEmpty()) {
            return packageName in fgPkgs
        }
        return uidForegroundHints[uid] ?: false
    }

    private fun hasUsageStatsPermission(): Boolean {
        return runCatching {
            val appOps = context.getSystemService(AppOpsManager::class.java) ?: return false
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName,
                )
            } else {
                @Suppress("DEPRECATION")
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName,
                )
            }
            mode == AppOpsManager.MODE_ALLOWED
        }.getOrDefault(false)
    }

    private fun getForegroundPackagesSnapshot(): Set<String> {
        val now = System.currentTimeMillis()
        if (now - cachedFgAtMs <= 2_000L) {
            return cachedFgPackages
        }
        if (!hasUsageStatsPermission()) {
            cachedFgAtMs = now
            cachedFgPackages = emptySet()
            return emptySet()
        }
        val active = runCatching {
            val usm = context.getSystemService(UsageStatsManager::class.java) ?: return@runCatching emptySet()
            val events = usm.queryEvents(now - 120_000L, now) ?: return@runCatching emptySet()
            val event = UsageEvents.Event()
            val latestByPkg = HashMap<String, Boolean>()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val pkg = event.packageName ?: continue
                when (event.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> latestByPkg[pkg] = true
                    UsageEvents.Event.ACTIVITY_PAUSED -> latestByPkg[pkg] = false
                }
            }
            latestByPkg.filterValues { it }.keys.toSet()
        }.getOrDefault(emptySet())
        cachedFgPackages = active
        cachedFgAtMs = now
        return active
    }

    private suspend fun enforceRetentionAndSizeCapIfDue() {
        val now = System.currentTimeMillis()
        if (now - lastPruneAtMs < PRUNE_INTERVAL_MS) return
        lastPruneAtMs = now
        val cutoffMs = now - retentionDays.toLong() * 24L * 60L * 60L * 1000L
        dao.pruneOlderThan(cutoffMs)
        bodyFileStore.pruneOlderThan(cutoffMs)

        repeat(5) {
            val dbBytes = context.getDatabasePath("bigeye_telemetry.db").length()
            val bodyBytes = bodyFileStore.totalSizeBytes()
            if (dbBytes + bodyBytes <= MAX_TELEMETRY_BYTES) return@repeat
            if (dao.countFlows() == 0 && dao.countConnections() == 0) return@repeat
            dao.trimOldestBatch(flowsToDelete = 500, connectionsToDelete = 1000)
            bodyFileStore.pruneUnreferenced(dao.getReferencedBodyFiles().toSet())
        }
        bodyFileStore.pruneUnreferenced(dao.getReferencedBodyFiles().toSet())
    }

    internal fun isScreenInteractive(): Boolean {
        val pm = context.getSystemService(PowerManager::class.java)
        return pm?.isInteractive ?: true
    }

    private fun currentNetworkType(): String {
        return runCatching {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return "UNKNOWN"
            val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return "OFFLINE"
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WIFI"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "MOBILE"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ETHERNET"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
                else -> "OTHER"
            }
        }.getOrDefault("UNKNOWN")
    }

    suspend fun checkRootAccess(): Boolean = withContext(Dispatchers.IO) {
        _rootStatus.value = RootStatus.CHECKING
        val shell = getOrBuildRootShell(bulk = false)
        val granted = shell?.isRoot == true
        _rootStatus.value = if (granted) RootStatus.GRANTED else RootStatus.DENIED
        if (granted) {
            ensurePassiveTelemetryLoop()
            // Reattach to an already-running daemon (e.g., if UI was killed and reopened)
            if (!_daemonState.value.running && connectIpcClient()) {
                _daemonState.value = _daemonState.value.copy(running = true, passiveTelemetryActive = true)
            }
        }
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

    fun ensurePassiveTelemetryLoop() {
        if (passivePollingJob?.isActive == true) return
        passivePollingJob = scope.launch {
            while (isActive) {
                if (_rootStatus.value == RootStatus.GRANTED && !_daemonState.value.running) {
                    pollPassiveTelemetryOnce()
                }
                delay(6_000L)
            }
        }
    }

    suspend fun pollPassiveTelemetryOnce(): Boolean = withContext(Dispatchers.IO) {
        if (_daemonState.value.running) return@withContext true
        val res = runRoot("dumpsys netstats detail 2>/dev/null || dumpsys netstats 2>/dev/null", bulk = true)
        if (!res.isSuccess || res.stdout.isBlank()) return@withContext false

        val parsed = NetstatsDumpParser.parseDumpsysNetstats(res.stdout)
        val now = System.currentTimeMillis()
        val screenOn = isScreenInteractive()
        for ((uid, totals) in parsed) {
            val prev = passiveBaseline.put(uid, totals)
            if (prev != null) {
                val rxDelta = (totals.rxBytes - prev.rxBytes).coerceAtLeast(0L)
                val txDelta = (totals.txBytes - prev.txBytes).coerceAtLeast(0L)
                val bgDelta = ((totals.bgRxBytes - prev.bgRxBytes).coerceAtLeast(0L) +
                    (totals.bgTxBytes - prev.bgTxBytes).coerceAtLeast(0L))
                val isForeground = screenOn && bgDelta <= ((rxDelta + txDelta) / 2L)
                uidForegroundHints[uid] = isForeground
                if (rxDelta > 0L || txDelta > 0L) {
                    val appInfo = appsRepo.resolveByUid(uid)
                    val appLabel = appInfo?.appName ?: "UID $uid"
                    dao.mergeSocketDelta(
                        uid = uid,
                        packageName = appInfo?.packageName ?: "uid.$uid",
                        appName = appLabel,
                        domain = "",
                        bytesSentDelta = txDelta,
                        bytesReceivedDelta = rxDelta,
                        timestamp = now,
                        isSystem = appInfo?.isSystem ?: false,
                        screenOn = screenOn,
                        isForeground = isForeground,
                    )
                    alertsEngine.evaluateStatsDelta(
                        uid = uid,
                        appName = appLabel,
                        bytesSentDelta = txDelta,
                        screenOn = screenOn,
                        timestamp = now,
                    )
                }
            }
        }
        enforceRetentionAndSizeCapIfDue()
        _daemonState.value = _daemonState.value.copy(
            passiveTelemetryActive = true,
            lastPassivePollAt = now,
        )
        true
    }

    suspend fun startEngine(
        proxyPort: Int,
        dnsPort: Int,
        globalCaptureAll: Boolean,
        interceptDnsForAll: Boolean,
        caCertPem: String,
        caKeyPem: String,
        pcapEnabled: Boolean = false,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (!checkRootAccess()) {
            return@withContext Result.failure(IllegalStateException("Root access denied"))
        }

        stopEngineInternal()

        val caDir = File(context.filesDir, "ca").apply { mkdirs() }
        val certFile = File(caDir, "bigeye_ca.crt").apply { writeText(caCertPem) }
        val keyFile = File(caDir, "bigeye_ca.key").apply {
            writeText(caKeyPem)
            setReadable(false, false)
            setWritable(false, false)
            setReadable(true, true)
            setWritable(true, true)
        }

        val daemonClass = BigEyeRootDaemon::class.java.name
        val socketName = DaemonProtocolVersion.UNIX_SOCKET_NAME
        val appUid = Process.myUid()
        val launchCmd = """
            APK_PATH=${'$'}(pm path ${context.packageName} | head -n 1 | cut -d: -f2)
            CLASSPATH=${'$'}APK_PATH nohup /system/bin/app_process /system/bin $daemonClass \
                --socket-name=$socketName \
                --client-uid=$appUid \
                --proxy-port=$proxyPort \
                --dns-port=$dnsPort \
                --ca-cert-file=${certFile.absolutePath} \
                --ca-key-file=${keyFile.absolutePath} \
                >/dev/null 2>&1 &
            echo ${'$'}!
        """.trimIndent()

        val res = runRoot(launchCmd, bulk = true)
        if (!res.isSuccess) {
            _daemonState.value = DaemonRuntimeState(
                running = false,
                lastError = res.stderr.ifBlank { "Failed to start root daemon" },
            )
            return@withContext Result.failure(IllegalStateException(_daemonState.value.lastError))
        }

        val spawnedPid = res.stdout.trim().lines().lastOrNull()?.toIntOrNull() ?: 0
        var connected = false
        for (attempt in 0 until 25) {
            delay(200L)
            if (connectIpcClient()) {
                connected = true
                break
            }
        }
        if (!connected) {
            runRoot(IptablesController.buildTeardownScript(), bulk = true)
            _daemonState.value = DaemonRuntimeState(
                running = false,
                lastError = "Daemon started but Unix IPC socket did not respond",
            )
            return@withContext Result.failure(IllegalStateException(_daemonState.value.lastError))
        }

        // Start fail-safe daemon watchdog so iptables rules tear down automatically if daemon crashes
        if (spawnedPid > 0) {
            runRoot(IptablesController.buildWatchdogScript(spawnedPid), bulk = true)
        }

        _daemonState.value = DaemonRuntimeState(
            running = true,
            pid = spawnedPid,
            protocolVersion = DaemonProtocolVersion.CURRENT,
            passiveTelemetryActive = true,
        )
        lastProxyPort = proxyPort
        lastDnsPort = dnsPort
        lastGlobalCaptureAll = globalCaptureAll
        lastInterceptDnsForAll = interceptDnsForAll
        lastPcapEnabled = pcapEnabled
        syncPolicyAndRules(proxyPort, dnsPort, globalCaptureAll, interceptDnsForAll, caCertPem, caKeyPem, pcapEnabled)
        CaptureForegroundService.start(
            context,
            if (globalCaptureAll) "Capturing traffic for all apps" else "Capturing network activity",
        )
        Result.success(Unit)
    }

    suspend fun syncPolicyAndRules(
        proxyPort: Int,
        dnsPort: Int,
        globalCaptureAll: Boolean,
        interceptDnsForAll: Boolean,
        caCertPem: String = "",
        caKeyPem: String = "",
        pcapEnabled: Boolean = lastPcapEnabled,
    ) = withContext(Dispatchers.IO) {
        lastProxyPort = proxyPort
        lastDnsPort = dnsPort
        lastGlobalCaptureAll = globalCaptureAll
        lastInterceptDnsForAll = interceptDnsForAll
        lastPcapEnabled = pcapEnabled
        val policies = dao.getAllPolicies()
        val domainRules = dao.getAllDomainRules()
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
        val blockedUids = policies.filter { it.blockNetwork }.map { it.uid }.toSet()
        val blockedDomains = domainRules.filter { it.blockTraffic }.map {
            DaemonDomainBlock(
                uid = it.uid,
                domain = it.domain,
                includeSubdomains = it.includeSubdomains,
            )
        }

        sendCommand(
            DaemonCommand.UpdateConfig(
                DaemonConfig(
                    protocolVersion = DaemonProtocolVersion.CURRENT,
                    proxyPort = proxyPort,
                    dnsPort = dnsPort,
                    appUid = Process.myUid(),
                    caCertPem = caCertPem,
                    caKeyPem = caKeyPem,
                    globalCaptureAll = globalCaptureAll,
                    inspectedUids = policies.filter { it.inspectHttps && !it.blockNetwork }.map { it.uid }.toSet(),
                    blockedUids = blockedUids,
                    blockedDomains = blockedDomains,
                    rules = rules,
                    pcapEnabled = pcapEnabled,
                    pcapOutputPath = if (pcapEnabled) livePcapFile.absolutePath else "",
                )
            )
        )

        if (_daemonState.value.running || ipcSocket?.isConnected == true) {
            val iptablesScript = IptablesController.buildApplyScript(
                appUid = Process.myUid(),
                proxyPort = proxyPort,
                dnsPort = dnsPort,
                globalCaptureAll = globalCaptureAll,
                interceptDnsForAll = interceptDnsForAll,
                policies = policies,
                domainRules = domainRules,
                pcapEnabled = pcapEnabled,
            )
            runRoot(iptablesScript, bulk = true)
        }
    }

    suspend fun setBootFirewallScript(
        enabled: Boolean,
        proxyPort: Int,
        dnsPort: Int,
        globalCaptureAll: Boolean,
        interceptDnsForAll: Boolean,
    ): Boolean = withContext(Dispatchers.IO) {
        if (!enabled) {
            return@withContext runRoot("rm -f /data/adb/service.d/bigeye_firewall.sh 2>/dev/null || true", bulk = true).isSuccess
        }
        val policies = dao.getAllPolicies()
        val domainRules = dao.getAllDomainRules()
        val caDir = File(context.filesDir, "ca")
        val bootScript = IptablesController.buildSafeBootScript(
            packageName = context.packageName,
            appUid = Process.myUid(),
            proxyPort = proxyPort,
            dnsPort = dnsPort,
            caCertPath = File(caDir, "bigeye_ca.crt").absolutePath,
            caKeyPath = File(caDir, "bigeye_ca.key").absolutePath,
            globalCaptureAll = globalCaptureAll,
            interceptDnsForAll = interceptDnsForAll,
            policies = policies,
            domainRules = domainRules,
        )
        val scriptCmd = """
            mkdir -p /data/adb/service.d 2>/dev/null || exit 1
            cat << 'BIGEYE_BOOT_EOF' > /data/adb/service.d/bigeye_firewall.sh
$bootScript
BIGEYE_BOOT_EOF
            chmod 0755 /data/adb/service.d/bigeye_firewall.sh
        """.trimIndent()
        runRoot(scriptCmd, bulk = true).isSuccess
    }

    suspend fun stopEngine() = withContext(Dispatchers.IO) {
        stopEngineInternal()
    }

    suspend fun restoreNetworkPanic(caHashName: String): Result<Unit> = withContext(Dispatchers.IO) {
        sendCommand(DaemonCommand.Shutdown)
        runCatching { ipcSocket?.close() }
        ipcSocket = null
        ipcWriter = null
        CaptureForegroundService.stop(context)
        val res = runRoot(IptablesController.buildPanicRestoreScript(caHashName.ifBlank { "bigeye.0" }), bulk = true)
        _daemonState.value = _daemonState.value.copy(
            running = false,
            pid = 0,
            activeConnections = 0,
            pcapActive = false,
            pcapMode = "OFF",
            lastError = null,
        )
        if (res.isSuccess) Result.success(Unit) else Result.failure(IllegalStateException(res.stderr.ifBlank { "Panic restore encountered an error" }))
    }

    private suspend fun stopEngineInternal() {
        CaptureForegroundService.stop(context)
        runRoot(IptablesController.buildTeardownScript(), bulk = true)
        sendCommand(DaemonCommand.Shutdown)
        runCatching { ipcSocket?.close() }
        ipcSocket = null
        ipcWriter = null
        runRoot("pkill -f com.example.daemon.BigEyeRootDaemon 2>/dev/null || true", bulk = true)
        _daemonState.value = _daemonState.value.copy(
            running = false,
            pid = 0,
            activeConnections = 0,
            pcapActive = false,
            pcapMode = "OFF",
        )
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
            val sock = LocalSocket()
            sock.connect(
                LocalSocketAddress(
                    DaemonProtocolVersion.UNIX_SOCKET_NAME,
                    LocalSocketAddress.Namespace.ABSTRACT,
                )
            )
            val writer = BufferedWriter(OutputStreamWriter(sock.outputStream, Charsets.UTF_8))
            val reader = BufferedReader(InputStreamReader(sock.inputStream, Charsets.UTF_8))
            ipcSocket = sock
            ipcWriter = writer

            val helloLine = json.encodeToString<DaemonCommand>(
                DaemonCommand.Hello(
                    protocolVersion = DaemonProtocolVersion.CURRENT,
                    clientUid = Process.myUid(),
                )
            )
            writer.write(helloLine)
            writer.newLine()
            writer.flush()

            scope.launch {
                listenEvents(sock, reader)
            }
            true
        }.getOrDefault(false)
    }

    private suspend fun listenEvents(sock: LocalSocket, reader: BufferedReader) {
        try {
            while (sock.isConnected) {
                val line = reader.readLine() ?: break
                val evt = runCatching { json.decodeFromString<DaemonEvent>(line) }.getOrNull() ?: continue
                when (evt) {
                    is DaemonEvent.Heartbeat -> {
                        if (evt.protocolVersion != DaemonProtocolVersion.CURRENT) {
                            _daemonState.value = _daemonState.value.copy(
                                lastError = "Daemon protocol mismatch (v${evt.protocolVersion} vs v${DaemonProtocolVersion.CURRENT}). Restart capture to update.",
                            )
                        }
                        _daemonState.value = _daemonState.value.copy(
                            running = true,
                            pid = evt.pid,
                            protocolVersion = evt.protocolVersion,
                            activeConnections = evt.activeConnections,
                            uptimeSec = evt.uptimeSec,
                            passiveTelemetryActive = true,
                            ipv6Bound = evt.ipv6Bound,
                            pcapActive = evt.pcapActive,
                            pcapMode = evt.pcapMode,
                        )
                    }
                    is DaemonEvent.FlowCaptured -> {
                        val appInfo = appsRepo.resolveByUid(evt.uid)
                        val pkg = appInfo?.packageName ?: if (evt.uid >= 0) "uid.${evt.uid}" else "unknown"
                        val label = appInfo?.appName ?: if (evt.uid >= 0) "UID ${evt.uid}" else "Unknown App"
                        val screenOn = isScreenInteractive()
                        val netType = currentNetworkType()
                        val fullUrl = "${evt.scheme}://${evt.host}${evt.path}"
                        val piiMatches = PiiDetector.scanFlow(fullUrl, evt.requestHeadersJson, evt.requestBody)
                        val piiCsv = PiiDetector.summarizeCategoriesCsv(piiMatches)
                        val storedReq = bodyFileStore.storeIfLarge(evt.requestBody)
                        val storedRes = bodyFileStore.storeIfLarge(evt.responseBody)
                        val existingCountBefore = dao.countDomainsForUid(evt.uid)
                        val flowEntity = TrafficFlowEntity(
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
                            requestBody = storedReq.inlinePreview,
                            responseHeadersJson = evt.responseHeadersJson,
                            responseBody = storedRes.inlinePreview,
                            contentType = evt.contentType,
                            bytesSent = evt.bytesSent,
                            bytesReceived = evt.bytesReceived,
                            durationMs = evt.durationMs,
                            tlsStatus = evt.tlsStatus,
                            isPinnedError = evt.isPinnedError,
                            isRewritten = evt.isRewritten,
                            isWebSocket = evt.isWebSocket,
                            timestamp = evt.timestamp,
                            isEncrypted = evt.isEncrypted,
                            networkType = netType,
                            screenOn = screenOn,
                            isForeground = resolveForegroundState(evt.uid, pkg, screenOn),
                            piiTagsCsv = piiCsv,
                            requestBodyFile = storedReq.fileRef,
                            responseBodyFile = storedRes.fileRef,
                            remoteIp = evt.remoteIp,
                        )
                        val isNewDomain = dao.recordFlowWithAggregates(flowEntity, isSystem = appInfo?.isSystem ?: false)
                        alertsEngine.evaluateFlow(flowEntity, piiMatches)
                        alertsEngine.evaluateNewDestination(
                            uid = evt.uid,
                            appName = label,
                            domain = evt.host,
                            existingDomainCount = existingCountBefore,
                            isFirstSeenForDomain = isNewDomain,
                            timestamp = evt.timestamp,
                        )
                        enforceRetentionAndSizeCapIfDue()
                    }
                    is DaemonEvent.NetStatsDelta -> {
                        val appInfo = appsRepo.resolveByUid(evt.uid)
                        val pkg = appInfo?.packageName ?: "uid.${evt.uid}"
                        val label = appInfo?.appName ?: "UID ${evt.uid}"
                        val screenOn = isScreenInteractive()
                        val effectiveForeground = screenOn && evt.isForeground
                        uidForegroundHints[evt.uid] = effectiveForeground
                        dao.mergeSocketDelta(
                            uid = evt.uid,
                            packageName = pkg,
                            appName = label,
                            domain = evt.domain,
                            bytesSentDelta = evt.bytesSentDelta,
                            bytesReceivedDelta = evt.bytesReceivedDelta,
                            timestamp = evt.timestamp,
                            isSystem = appInfo?.isSystem ?: false,
                            screenOn = screenOn,
                            isForeground = effectiveForeground,
                        )
                        alertsEngine.evaluateStatsDelta(
                            uid = evt.uid,
                            appName = label,
                            bytesSentDelta = evt.bytesSentDelta,
                            screenOn = screenOn,
                            timestamp = evt.timestamp,
                        )
                        enforceRetentionAndSizeCapIfDue()
                    }
                    is DaemonEvent.ConnectionObserved -> {
                        val appInfo = appsRepo.resolveByUid(evt.uid)
                        val pkg = appInfo?.packageName ?: if (evt.uid >= 0) "uid.${evt.uid}" else "unknown"
                        val label = appInfo?.appName ?: if (evt.uid >= 0) "UID ${evt.uid}" else "Unknown App"
                        val screenOn = isScreenInteractive()
                        val netType = currentNetworkType()
                        val country = OfflineCountryLookup.lookupCode(evt.domain, evt.remoteIp)
                        val existingCountBefore = dao.countDomainsForUid(evt.uid)
                        val isNewDomain = dao.recordConnectionWithAggregates(
                            ConnectionEventEntity(
                                uid = evt.uid,
                                packageName = pkg,
                                appName = label,
                                domain = evt.domain,
                                remoteIp = evt.remoteIp,
                                remotePort = evt.remotePort,
                                protocol = evt.protocol,
                                blocked = evt.blocked,
                                timestamp = evt.timestamp,
                                networkType = netType,
                                isEncrypted = evt.isEncrypted,
                                screenOn = screenOn,
                                blockReason = evt.blockReason,
                                countryCode = country,
                            ),
                            isSystem = appInfo?.isSystem ?: false,
                        )
                        if (!evt.blocked) {
                            alertsEngine.evaluateNewDestination(
                                uid = evt.uid,
                                appName = label,
                                domain = evt.domain,
                                existingDomainCount = existingCountBefore,
                                isFirstSeenForDomain = isNewDomain,
                                timestamp = evt.timestamp,
                            )
                        }
                    }
                    is DaemonEvent.DnsResolved -> {
                        // Record resolved IPs for display/audit without blocking shared CDN IPs in iptables
                        if (evt.ips.isNotEmpty() && evt.domain.isNotBlank()) {
                            val matchingRules = dao.getAllDomainRules().filter { rule ->
                                rule.blockTraffic &&
                                    (evt.uid <= 0 || rule.uid == evt.uid) &&
                                    (rule.domain.equals(evt.domain, ignoreCase = true) ||
                                        (rule.includeSubdomains && evt.domain.endsWith(".${rule.domain}", ignoreCase = true)))
                            }
                            for (rule in matchingRules) {
                                val existingIps = rule.resolvedIpsCsv.split(',').map { it.trim() }.filter { it.isNotBlank() }.toMutableSet()
                                if (existingIps.addAll(evt.ips)) {
                                    dao.upsertDomainRule(rule.copy(resolvedIpsCsv = existingIps.joinToString(",")))
                                }
                            }
                        }
                    }
                    is DaemonEvent.BreakpointPaused -> {
                        _breakpoints.tryEmit(evt)
                    }
                }
            }
        } catch (_: Throwable) {
            // Stream closed
        } finally {
            _daemonState.value = _daemonState.value.copy(
                running = false,
                pid = 0,
                activeConnections = 0,
                pcapActive = false,
                pcapMode = "OFF",
            )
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

    companion object {
        private const val PRUNE_INTERVAL_MS = 15L * 60L * 1000L
        private const val MAX_TELEMETRY_BYTES = 150L * 1024L * 1024L
    }
}
