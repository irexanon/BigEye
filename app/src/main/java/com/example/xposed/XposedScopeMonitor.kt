package com.example.xposed

import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class XposedStatusSnapshot(
    val isServiceBound: Boolean = false,
    val frameworkName: String = "",
    val frameworkVersion: String = "",
    val apiVersion: Int = 0,
    val scopedPackages: Set<String> = emptySet(),
    val caSyncedToLsposed: Boolean = false,
)

class XposedScopeMonitor {

    private val _status = MutableStateFlow(XposedStatusSnapshot())
    val status: StateFlow<XposedStatusSnapshot> = _status.asStateFlow()

    private val services = MutableStateFlow<Set<XposedService>>(emptySet())

    @Volatile
    private var latestCaPem: String? = null

    @Volatile
    private var lastSyncedPem: String? = null

    init {
        runCatching {
            XposedServiceHelper.registerListener(object : XposedServiceHelper.OnServiceListener {
                override fun onServiceBind(service: XposedService) {
                    services.update { it + service }
                    latestCaPem?.let { pushCaPemToService(service, it) }
                    publishLatest()
                }

                override fun onServiceDied(service: XposedService) {
                    services.update { it - service }
                    publishLatest()
                }
            })
        }
    }

    fun refresh() {
        val svc = services.value.firstOrNull()
        val pem = latestCaPem
        if (svc != null && !pem.isNullOrBlank()) {
            pushCaPemToService(svc, pem)
        }
        publishLatest()
    }

    fun syncCaCertPem(certPem: String): Boolean {
        latestCaPem = certPem
        val svc = services.value.firstOrNull()
        val pushed = if (svc != null) pushCaPemToService(svc, certPem) else false
        publishLatest()
        return pushed
    }

    fun setPackageUnpinEnabled(packageName: String, enabled: Boolean) {
        val svc = services.value.firstOrNull() ?: return
        runCatching {
            svc.getRemotePreferences(PREFS_GROUP).edit()
                .putBoolean("$KEY_PREFIX$packageName", enabled)
                .apply()
        }
    }

    private fun pushCaPemToService(svc: XposedService, certPem: String): Boolean {
        return runCatching {
            svc.getRemotePreferences(PREFS_GROUP).edit()
                .putString(KEY_CA_PEM, certPem)
                .apply()
            lastSyncedPem = certPem
            true
        }.getOrDefault(false)
    }

    private fun publishLatest() {
        val svc = services.value.firstOrNull()
        if (svc == null) {
            _status.value = XposedStatusSnapshot(isServiceBound = false)
            return
        }
        val name = runCatching { svc.frameworkName }.getOrDefault("LSPosed")
        val api = runCatching { svc.apiVersion }.getOrDefault(0)
        val scope = runCatching { svc.scope.toSet() }.getOrDefault(emptySet())
        val synced = !latestCaPem.isNullOrBlank() && lastSyncedPem == latestCaPem
        _status.value = XposedStatusSnapshot(
            isServiceBound = true,
            frameworkName = name,
            frameworkVersion = if (api > 0) "API $api" else "",
            apiVersion = api,
            scopedPackages = scope,
            caSyncedToLsposed = synced,
        )
    }

    companion object {
        const val PREFS_GROUP = "bigeye_unpin_prefs"
        const val KEY_PREFIX = "bypass_"
        const val KEY_CA_PEM = "bigeye_ca_pem"
    }
}
