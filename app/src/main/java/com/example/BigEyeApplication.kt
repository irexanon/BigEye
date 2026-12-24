package com.example

import android.app.Application
import com.example.data.InstalledAppsRepository
import com.example.data.local.BigEyeDatabase
import com.example.data.prefs.UserPreferencesRepository
import com.example.root.RootShellController
import com.example.root.SystemCaManager
import com.example.xposed.XposedScopeMonitor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class BigEyeContainer(application: Application) {
    val database = BigEyeDatabase.getInstance(application)
    val dao = database.bigEyeDao()
    val prefsRepo = UserPreferencesRepository(application)
    val appsRepo = InstalledAppsRepository(application)
    val rootShell = RootShellController(application, dao, appsRepo)
    val caManager = SystemCaManager(application, rootShell)
    val xposedMonitor = XposedScopeMonitor()
    val replayClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()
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
            val (certPem, _) = container.caManager.ensureRootCa()
            container.xposedMonitor.syncCaCertPem(certPem)
            if (container.rootShell.checkRootAccess()) {
                container.caManager.refreshStatus()
                container.rootShell.pollPassiveTelemetryOnce()
            }
        }
    }
}
