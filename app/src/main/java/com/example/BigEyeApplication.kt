package com.example

import android.app.Application
import com.example.data.InstalledAppsRepository
import com.example.data.local.BigEyeDatabase
import com.example.data.local.BodyFileStore
import com.example.data.prefs.UserPreferencesRepository
import com.example.privacy.AlertsEngine
import com.example.root.RootShellController
import com.example.root.SystemCaManager
import com.example.xposed.XposedScopeMonitor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.example.ui.viewmodel.UndoableDomainUnblock
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class BigEyeContainer(application: Application) {
    val application: Application = application
    val database = BigEyeDatabase.getInstance(application)
    val dao = database.bigEyeDao()
    val bodyFileStore = BodyFileStore(application)
    val alertsEngine = AlertsEngine(dao)
    val prefsRepo = UserPreferencesRepository(application)
    val appsRepo = InstalledAppsRepository(application)
    val rootShell = RootShellController(application, dao, appsRepo, bodyFileStore, alertsEngine)
    val caManager = SystemCaManager(application, rootShell)
    val xposedMonitor = XposedScopeMonitor()
    val statusBanner = MutableStateFlow<String?>(null)
    val undoDomainEvent = MutableStateFlow<UndoableDomainUnblock?>(null)
    val replayClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    suspend fun syncDaemonIfRunning() {
        val prefs = prefsRepo.preferencesFlow.first()
        rootShell.syncPolicyAndRules(
            proxyPort = prefs.proxyPort,
            dnsPort = prefs.dnsPort,
            globalCaptureAll = prefs.globalCaptureAll,
            interceptDnsForAll = prefs.passiveDnsMonitor,
            pcapEnabled = prefs.pcapCaptureEnabled,
        )
    }

    fun getString(@androidx.annotation.StringRes resId: Int, vararg args: Any): String =
        if (args.isEmpty()) application.getString(resId)
        else application.getString(resId, *args)

    fun postBanner(@androidx.annotation.StringRes resId: Int, vararg args: Any) {
        statusBanner.value = getString(resId, *args)
    }

    fun postUndoDomain(
        rule: com.example.data.local.DomainRuleEntity,
        @androidx.annotation.StringRes resId: Int,
        vararg args: Any,
    ) {
        undoDomainEvent.value = UndoableDomainUnblock(rule, getString(resId, *args))
    }
}

class BigEyeApplication : Application() {
    lateinit var container: BigEyeContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = BigEyeContainer(this)
        appScope.launch {
            container.appsRepo.refresh()
            val prefs = container.prefsRepo.preferencesFlow.first()
            container.rootShell.setRetentionDays(prefs.retentionDays)
            val cutoffMs = System.currentTimeMillis() - prefs.retentionDays.toLong() * 24L * 60L * 60L * 1000L
            container.dao.pruneOlderThan(cutoffMs)
            container.bodyFileStore.pruneOlderThan(cutoffMs)
            container.bodyFileStore.pruneUnreferenced(container.dao.getReferencedBodyFiles().toSet())

            val (certPem, _) = container.caManager.ensureRootCa()
            container.xposedMonitor.syncCaCertPem(certPem)
            if (container.rootShell.checkRootAccess()) {
                container.caManager.refreshStatus()
                container.rootShell.pollPassiveTelemetryOnce()
            }
        }
    }
}
