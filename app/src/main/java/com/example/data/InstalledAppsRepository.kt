package com.example.data

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

data class InstalledAppInfo(
    val uid: Int,
    val packageName: String,
    val appName: String,
    val versionName: String,
    val isSystem: Boolean,
    val isDebuggable: Boolean,
    val hasInternetPermission: Boolean,
)

class InstalledAppsRepository(private val context: Context) {

    private val pm: PackageManager = context.packageManager
    private val _apps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    val apps: StateFlow<List<InstalledAppInfo>> = _apps.asStateFlow()

    private val _isLoaded = MutableStateFlow(false)
    val isLoaded: StateFlow<Boolean> = _isLoaded.asStateFlow()

    @Volatile
    private var uidMap: Map<Int, InstalledAppInfo> = emptyMap()

    suspend fun refresh() = withContext(Dispatchers.IO) {
        val flags = PackageManager.GET_PERMISSIONS
        val packages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledPackages(flags)
        }
        val list = packages.mapNotNull { pkgInfo ->
            val appInfo = pkgInfo.applicationInfo ?: return@mapNotNull null
            val isSystem = (appInfo.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
            val isDebuggable = (appInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
            val label = runCatching { appInfo.loadLabel(pm).toString() }.getOrDefault(pkgInfo.packageName)
            val hasInternet = pkgInfo.requestedPermissions?.contains(Manifest.permission.INTERNET) == true
            InstalledAppInfo(
                uid = appInfo.uid,
                packageName = pkgInfo.packageName,
                appName = label,
                versionName = pkgInfo.versionName ?: "—",
                isSystem = isSystem,
                isDebuggable = isDebuggable,
                hasInternetPermission = hasInternet,
            )
        }.sortedWith(compareBy<InstalledAppInfo> { it.isSystem }.thenBy { it.appName.lowercase() })

        val map = LinkedHashMap<Int, InstalledAppInfo>()
        for (app in list) {
            val prev = map[app.uid]
            if (prev == null || (!app.isSystem && prev.isSystem)) {
                map[app.uid] = app
            }
        }
        uidMap = map
        _apps.value = list
        _isLoaded.value = true
    }

    fun resolveByUid(uid: Int): InstalledAppInfo? = uidMap[uid]

    fun getAppIcon(packageName: String): Drawable? = runCatching {
        pm.getApplicationIcon(packageName)
    }.getOrNull()

    fun launchApp(packageName: String): Boolean {
        val intent = pm.getLaunchIntentForPackage(packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
