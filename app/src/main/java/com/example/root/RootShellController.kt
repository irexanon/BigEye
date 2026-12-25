package com.example.root

import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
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
import java.net.InetAddress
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
import com.example.util.runSuspendCatching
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
    private val netStatsLiveBaseline = ConcurrentHashMap<Int, NetstatsDumpParser.UidBytes>()
    private val uidForegroundHints = ConcurrentHashMap<Int, Boolean>()
    private val recentConnectionSeen = ConcurrentHashMap<String, Long>()
    private val appReverseDnsCache = ConcurrentHashMap<String, String>()
    private val appReverseDnsPending = ConcurrentHashMap.newKeySet<String>()
    private val pendingConnMutex = Mutex()
    private val pendingConnections = ArrayList<BigEyeDao.PendingConnectionInsert>(64)
    private val ipcLock = Any()
    private var ipcListenerJob: Job? = null
    private var connFlushJob: Job? = null
    private var passivePollingJob: Job? = null

    @Volatile
    private var netStatsAnchorMs: Long = 0L

    @Volatile
    private var netStatsBackfillDone: Boolean = false

    @Volatile
    private var networkStatsAuthoritative: Boolean = false

    @Volatile
    private var rawIpAlertsCleaned: Boolean = false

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
        if (!rawIpAlertsCleaned) {
            rawIpAlertsCleaned = true
            runSuspendCatching { dao.dismissRawIpNewDestinationAlerts() }
        }
        if (granted) {
            // Auto-grant Usage Access via root so NetworkStatsManager & UsageStatsManager work immediately
            if (!hasUsageStatsPermission()) {
                runRoot("appops set ${context.packageName} GET_USAGE_STATS allow 2>/dev/null || true", bulk = true)
            }
            ensurePassiveTelemetryLoop()
            // Reattach to an already-running daemon (e.g., if UI was killed and reopened)
            if (!_daemonState.value.running && ipcSocket?.isConnected != true && connectIpcClient()) {
                _daemonState.value = _daemonState.value.copy(running = true, passiveTelemetryActive = true)
            }
        } else if (hasUsageStatsPermission()) {
            ensurePassiveTelemetryLoop()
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
                if (hasUsageStatsPermission()) {
                    val synced = runSuspendCatching { syncNetworkStatsManagerOnce() }.getOrDefault(false)
                    if (synced) {
                        networkStatsAuthoritative = true
                    } else if (_rootStatus.value == RootStatus.GRANTED && !_daemonState.value.running) {
                        pollPassiveTelemetryOnce()
                    }
                } else if (_rootStatus.value == RootStatus.GRANTED && !_daemonState.value.running) {
                    pollPassiveTelemetryOnce()
                }
                delay(5_000L)
            }
        }
    }

    suspend fun triggerTelemetrySyncNow() = withContext(Dispatchers.IO) {
        if (hasUsageStatsPermission()) {
            runSuspendCatching { syncNetworkStatsManagerOnce() }
        } else if (_rootStatus.value == RootStatus.GRANTED && !_daemonState.value.running) {
            pollPassiveTelemetryOnce()
        }
    }

    @Suppress("DEPRECATION")
    private fun queryNetworkStatsSummary(
        nsm: NetworkStatsManager,
        startMs: Long,
        endMs: Long,
    ): Map<Int, NetstatsDumpParser.UidBytes> {
        val totals = LinkedHashMap<Int, NetstatsDumpParser.UidBytes>()
        val types = listOf(
            ConnectivityManager.TYPE_WIFI to "WIFI",
            ConnectivityManager.TYPE_MOBILE to "MOBILE",
        )
        val bucket = NetworkStats.Bucket()
        for ((netType, label) in types) {
            runCatching {
                nsm.querySummary(netType, null, startMs, endMs)?.use { stats ->
                    while (stats.hasNextBucket()) {
                        stats.getNextBucket(bucket)
                        val uid = bucket.uid
                        if (uid < 10000) continue
                        val rx = bucket.rxBytes.coerceAtLeast(0L)
                        val tx = bucket.txBytes.coerceAtLeast(0L)
                        if (rx == 0L && tx == 0L) continue
                        val isBg = bucket.state != NetworkStats.Bucket.STATE_FOREGROUND
                        val prev = totals[uid] ?: NetstatsDumpParser.UidBytes()
                        totals[uid] = NetstatsDumpParser.UidBytes(
                            rxBytes = prev.rxBytes + rx,
                            txBytes = prev.txBytes + tx,
                            bgRxBytes = prev.bgRxBytes + if (isBg) rx else 0L,
                            bgTxBytes = prev.bgTxBytes + if (isBg) tx else 0L,
                            lastNetworkType = label,
                        )
                    }
                }
            }
        }
        return totals
    }

    private suspend fun syncNetworkStatsManagerOnce(): Boolean {
        val nsm = context.getSystemService(NetworkStatsManager::class.java) ?: return false
        val now = System.currentTimeMillis()
        val screenOn = isScreenInteractive()

        // One-time 24h backfill when DB has no recent buckets yet so Usage/Apps/AppDetail immediately show real data
        if (!netStatsBackfillDone) {
            netStatsBackfillDone = true
            val existingRecent = dao.countBucketsSince(now - 24L * 60L * 60L * 1000L)
            if (existingRecent == 0) {
                val hourMs = 3_600_000L
                val currentHourStart = (now / hourMs) * hourMs
                for (offset in 23 downTo 0) {
                    val sliceStart = currentHourStart - offset * hourMs
                    val sliceEnd = if (offset == 0) now else (sliceStart + hourMs)
                    val sliceMap = queryNetworkStatsSummary(nsm, sliceStart, sliceEnd)
                    for ((uid, stats) in sliceMap) {
                        val totalBytes = stats.rxBytes + stats.txBytes
                        if (totalBytes <= 0L) continue
                        val appInfo = appsRepo.resolveByUid(uid)
                        val isFg = (stats.bgRxBytes + stats.bgTxBytes) <= (totalBytes / 2L)
                        dao.mergeSocketDelta(
                            uid = uid,
                            packageName = appInfo?.packageName ?: "uid.$uid",
                            appName = appInfo?.appName ?: "UID $uid",
                            domain = "",
                            bytesSentDelta = stats.txBytes,
                            bytesReceivedDelta = stats.rxBytes,
                            timestamp = sliceStart + 60_000L,
                            isSystem = appInfo?.isSystem ?: false,
                            screenOn = true,
                            isForeground = isFg,
                        )
                    }
                }
            }
        }

        // Maintain a fixed anchor window (reset every 6 hours) and emit exact positive live deltas
        if (netStatsAnchorMs == 0L || now - netStatsAnchorMs > 6L * 60L * 60L * 1000L) {
            netStatsAnchorMs = now - 60_000L
            netStatsLiveBaseline.clear()
        }

        val currentSnapshot = queryNetworkStatsSummary(nsm, netStatsAnchorMs, now)
        if (currentSnapshot.isEmpty() && netStatsLiveBaseline.isEmpty()) {
            return false
        }

        for ((uid, totals) in currentSnapshot) {
            val prev = netStatsLiveBaseline.put(uid, totals)
            if (prev != null) {
                val rxDelta = (totals.rxBytes - prev.rxBytes).coerceAtLeast(0L)
                val txDelta = (totals.txBytes - prev.txBytes).coerceAtLeast(0L)
                if (rxDelta > 0L || txDelta > 0L) {
                    val bgDelta = (totals.bgRxBytes - prev.bgRxBytes).coerceAtLeast(0L) +
                        (totals.bgTxBytes - prev.bgTxBytes).coerceAtLeast(0L)
                    val isFg = screenOn && bgDelta <= ((rxDelta + txDelta) / 2L)
                    uidForegroundHints[uid] = isFg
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
                        isForeground = isFg,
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
        return true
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
        browserCaCertPem: String = "",
        browserCaKeyPem: String = "",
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

        val browserCaArgs = if (browserCaCertPem.isNotBlank() && browserCaKeyPem.isNotBlank()) {
            val browserCertFile = File(caDir, "bigeye_browser_ca.crt").apply { writeText(browserCaCertPem) }
            val browserKeyFile = File(caDir, "bigeye_browser_ca.key").apply {
                writeText(browserCaKeyPem)
                setReadable(false, false)
                setWritable(false, false)
                setReadable(true, true)
                setWritable(true, true)
            }
            "                --browser-ca-cert-file=${browserCertFile.absolutePath} \\\n" +
                "                --browser-ca-key-file=${browserKeyFile.absolutePath} \\\n"
        } else {
            ""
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
$browserCaArgs                >/dev/null 2>&1 &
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
        syncPolicyAndRules(
            proxyPort = proxyPort,
            dnsPort = dnsPort,
            globalCaptureAll = globalCaptureAll,
            interceptDnsForAll = interceptDnsForAll,
            caCertPem = caCertPem,
            caKeyPem = caKeyPem,
            pcapEnabled = pcapEnabled,
            browserCaCertPem = browserCaCertPem,
            browserCaKeyPem = browserCaKeyPem,
        )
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
        browserCaCertPem: String = "",
        browserCaKeyPem: String = "",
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
        val browserUids = appsRepo.apps.value
            .filter { BrowserPackageMatcher.isUserCaBrowserPackage(it.packageName) }
            .map { it.uid }
            .toSet() + policies
            .filter { BrowserPackageMatcher.isUserCaBrowserPackage(it.packageName) }
            .map { it.uid }

        sendCommand(
            DaemonCommand.UpdateConfig(
                DaemonConfig(
                    protocolVersion = DaemonProtocolVersion.CURRENT,
                    proxyPort = proxyPort,
                    dnsPort = dnsPort,
                    appUid = Process.myUid(),
                    caCertPem = caCertPem,
                    caKeyPem = caKeyPem,
                    browserCaCertPem = browserCaCertPem,
                    browserCaKeyPem = browserCaKeyPem,
                    globalCaptureAll = globalCaptureAll,
                    inspectedUids = policies.filter { it.inspectHttps && !it.blockNetwork }.map { it.uid }.toSet(),
                    browserUids = browserUids,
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
            browserCaCertPath = File(caDir, "bigeye_browser_ca.crt").absolutePath,
            browserCaKeyPath = File(caDir, "bigeye_browser_ca.key").absolutePath,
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

    suspend fun restoreNetworkPanic(
        caHashName: String,
        browserCaHashName: String? = null,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        sendCommand(DaemonCommand.Shutdown)
        synchronized(ipcLock) {
            ipcListenerJob?.cancel()
            ipcListenerJob = null
            runCatching { ipcSocket?.close() }
            ipcSocket = null
            ipcWriter = null
        }
        CaptureForegroundService.stop(context)
        val res = runRoot(
            IptablesController.buildPanicRestoreScript(
                caHashName = caHashName.ifBlank { "bigeye.0" },
                browserCaHashName = browserCaHashName,
            ),
            bulk = true,
        )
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
        synchronized(ipcLock) {
            ipcListenerJob?.cancel()
            ipcListenerJob = null
            runCatching { ipcSocket?.close() }
            ipcSocket = null
            ipcWriter = null
        }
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
        synchronized(ipcLock) {
            return runCatching {
                // Close any previous IPC client & listener to guarantee zero duplicate event streams
                ipcListenerJob?.cancel()
                ipcListenerJob = null
                runCatching { ipcSocket?.close() }
                ipcSocket = null
                ipcWriter = null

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

                ensureConnectionFlushLoop()
                ipcListenerJob = scope.launch {
                    listenEvents(sock, reader)
                }
                true
            }.getOrDefault(false)
        }
    }

    private fun ensureConnectionFlushLoop() {
        if (connFlushJob?.isActive == true) return
        connFlushJob = scope.launch {
            while (isActive) {
                delay(400L)
                flushPendingConnections()
            }
        }
    }

    private suspend fun flushPendingConnections() {
        val batch = pendingConnMutex.withLock {
            if (pendingConnections.isEmpty()) return
            ArrayList(pendingConnections).also { pendingConnections.clear() }
        }
        val recorded = runSuspendCatching { dao.recordConnectionsBatch(batch) }.getOrNull().orEmpty()
        for (res in recorded) {
            if (!res.event.blocked) {
                alertsEngine.evaluateNewDestination(
                    uid = res.event.uid,
                    appName = res.event.appName,
                    domain = res.event.domain,
                    existingDomainCount = res.existingDomainCountBefore,
                    isFirstSeenForDomain = res.isNewDomain,
                    timestamp = res.event.timestamp,
                )
            }
        }
    }

    private fun scheduleReverseDnsBackfill(ip: String) {
        if (ip.isBlank() || appReverseDnsCache.containsKey(ip) || appReverseDnsCache.size >= 4096) return
        if (!appReverseDnsPending.add(ip)) return
        scope.launch(Dispatchers.IO) {
            try {
                val resolved = runSuspendCatching {
                    InetAddress.getByName(ip).canonicalHostName.trim().trimEnd('.')
                }.getOrNull().orEmpty()
                if (resolved.isNotBlank() && !resolved.equals(ip, ignoreCase = true)) {
                    appReverseDnsCache[ip] = resolved
                    runSuspendCatching { dao.backfillConnectionDomainForIp(ip, resolved) }
                }
            } finally {
                appReverseDnsPending.remove(ip)
            }
        }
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
                        val screenOn = isScreenInteractive()
                        val effectiveForeground = screenOn && evt.isForeground
                        uidForegroundHints[evt.uid] = effectiveForeground
                        // When NetworkStatsManager is authoritative, avoid double-counting daemon byte deltas
                        if (!networkStatsAuthoritative) {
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
                    }
                    is DaemonEvent.ConnectionObserved -> {
                        val dedupKey = "${evt.uid}:${evt.protocol}:${evt.remoteIp}:${evt.remotePort}"
                        val prevSeen = recentConnectionSeen[dedupKey] ?: 0L
                        if (!evt.blocked && evt.timestamp - prevSeen < 10_000L) {
                            continue
                        }
                        recentConnectionSeen[dedupKey] = evt.timestamp
                        if (recentConnectionSeen.size > 4096) {
                            val cutoff = evt.timestamp - 60_000L
                            recentConnectionSeen.entries.removeIf { it.value < cutoff }
                        }

                        val appInfo = appsRepo.resolveByUid(evt.uid)
                        val pkg = appInfo?.packageName ?: if (evt.uid >= 0) "uid.${evt.uid}" else "unknown"
                        val label = appInfo?.appName ?: if (evt.uid >= 0) "UID ${evt.uid}" else "Unknown App"
                        val screenOn = isScreenInteractive()
                        val netType = currentNetworkType()
                        val effectiveDomain = when {
                            evt.domain.isNotBlank() && !evt.domain.equals(evt.remoteIp, ignoreCase = true) -> evt.domain
                            evt.remoteIp.isNotBlank() -> {
                                val cached = appReverseDnsCache[evt.remoteIp]
                                if (cached == null) scheduleReverseDnsBackfill(evt.remoteIp)
                                cached ?: evt.remoteIp
                            }
                            else -> evt.domain
                        }
                        val country = OfflineCountryLookup.lookupCode(effectiveDomain, evt.remoteIp)
                        pendingConnMutex.withLock {
                            pendingConnections.add(
                                BigEyeDao.PendingConnectionInsert(
                                    event = ConnectionEventEntity(
                                        uid = evt.uid,
                                        packageName = pkg,
                                        appName = label,
                                        domain = effectiveDomain,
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
