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
)

class XposedScopeMonitor {

    private val _status = MutableStateFlow(XposedStatusSnapshot())
    val status: StateFlow<XposedStatusSnapshot> = _status.asStateFlow()

    private val services = MutableStateFlow<Set<XposedService>>(emptySet())

    init {
        runCatching {
            XposedServiceHelper.registerListener(object : XposedServiceHelper.OnServiceListener {
                override fun onServiceBind(service: XposedService) {
                    services.update { it + service }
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
        publishLatest()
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
        _status.value = XposedStatusSnapshot(
            isServiceBound = true,
            frameworkName = name,
            frameworkVersion = if (api > 0) "API $api" else "",
            apiVersion = api,
            scopedPackages = scope,
        )
    }
}
