package com.example.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.bigEyeDataStore: DataStore<Preferences> by preferencesDataStore(name = "bigeye_prefs")

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

enum class FeatureGuideId {
    DEEP_CAPTURE,
    GLOBAL_CAPTURE,
    LIVE_PCAP,
    BOOT_PERSISTENCE,
    RULES_AND_BREAKPOINTS,
}

data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    // Emerald palette is default; Material You dynamic color is optional
    val useDynamicColor: Boolean = false,
    val showSystemApps: Boolean = false,
    val proxyPort: Int = 18888,
    val dnsPort: Int = 18853,
    val autoInstallCa: Boolean = true,
    val globalCaptureAll: Boolean = false,
    val bootCaScriptEnabled: Boolean = false,
    val onboardingCompleted: Boolean = false,
    val passiveDnsMonitor: Boolean = true,
    val bootDaemonEnabled: Boolean = false,
    val retentionDays: Int = 7,
    val pcapCaptureEnabled: Boolean = false,
    val seenGuides: Set<String> = emptySet(),
) {
    fun hasSeenGuide(guide: FeatureGuideId): Boolean = guide.name in seenGuides
}

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val USE_DYNAMIC_COLOR = booleanPreferencesKey("use_dynamic_color")
        val SHOW_SYSTEM_APPS = booleanPreferencesKey("show_system_apps")
        val PROXY_PORT = intPreferencesKey("proxy_port")
        val DNS_PORT = intPreferencesKey("dns_port")
        val AUTO_INSTALL_CA = booleanPreferencesKey("auto_install_ca")
        val GLOBAL_CAPTURE_ALL = booleanPreferencesKey("global_capture_all")
        val BOOT_CA_SCRIPT = booleanPreferencesKey("boot_ca_script")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val PASSIVE_DNS_MONITOR = booleanPreferencesKey("passive_dns_monitor")
        val BOOT_DAEMON_ENABLED = booleanPreferencesKey("boot_daemon_enabled")
        val RETENTION_DAYS = intPreferencesKey("retention_days")
        val PCAP_CAPTURE_ENABLED = booleanPreferencesKey("pcap_capture_enabled")
        val SEEN_GUIDES = stringSetPreferencesKey("seen_feature_guides")
    }

    val preferencesFlow: Flow<UserPreferences> = context.bigEyeDataStore.data
        .catch { cause ->
            if (cause is IOException) {
                emit(emptyPreferences())
            } else {
                throw cause
            }
        }
        .map { prefs ->
        val modeName = prefs[Keys.THEME_MODE] ?: ThemeMode.SYSTEM.name
        val themeMode = runCatching { ThemeMode.valueOf(modeName) }.getOrDefault(ThemeMode.SYSTEM)
        UserPreferences(
            themeMode = themeMode,
            useDynamicColor = prefs[Keys.USE_DYNAMIC_COLOR] ?: false,
            showSystemApps = prefs[Keys.SHOW_SYSTEM_APPS] ?: false,
            proxyPort = prefs[Keys.PROXY_PORT] ?: 18888,
            dnsPort = prefs[Keys.DNS_PORT] ?: 18853,
            autoInstallCa = prefs[Keys.AUTO_INSTALL_CA] ?: true,
            globalCaptureAll = prefs[Keys.GLOBAL_CAPTURE_ALL] ?: false,
            bootCaScriptEnabled = prefs[Keys.BOOT_CA_SCRIPT] ?: false,
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            passiveDnsMonitor = prefs[Keys.PASSIVE_DNS_MONITOR] ?: true,
            bootDaemonEnabled = prefs[Keys.BOOT_DAEMON_ENABLED] ?: false,
            retentionDays = (prefs[Keys.RETENTION_DAYS] ?: 7).coerceIn(1, 30),
            pcapCaptureEnabled = prefs[Keys.PCAP_CAPTURE_ENABLED] ?: false,
            seenGuides = prefs[Keys.SEEN_GUIDES] ?: emptySet(),
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.bigEyeDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setUseDynamicColor(enabled: Boolean) {
        context.bigEyeDataStore.edit { it[Keys.USE_DYNAMIC_COLOR] = enabled }
    }

    suspend fun setShowSystemApps(show: Boolean) {
        context.bigEyeDataStore.edit { it[Keys.SHOW_SYSTEM_APPS] = show }
    }

    suspend fun setProxyPort(port: Int) {
        context.bigEyeDataStore.edit { it[Keys.PROXY_PORT] = port.coerceIn(1024, 65535) }
    }

    suspend fun setDnsPort(port: Int) {
        context.bigEyeDataStore.edit { it[Keys.DNS_PORT] = port.coerceIn(1024, 65535) }
    }

    suspend fun setAutoInstallCa(enabled: Boolean) {
        context.bigEyeDataStore.edit { it[Keys.AUTO_INSTALL_CA] = enabled }
    }

    suspend fun setGlobalCaptureAll(enabled: Boolean) {
        context.bigEyeDataStore.edit { it[Keys.GLOBAL_CAPTURE_ALL] = enabled }
    }

    suspend fun setBootCaScriptEnabled(enabled: Boolean) {
        context.bigEyeDataStore.edit { it[Keys.BOOT_CA_SCRIPT] = enabled }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.bigEyeDataStore.edit { it[Keys.ONBOARDING_COMPLETED] = completed }
    }

    suspend fun setPassiveDnsMonitor(enabled: Boolean) {
        context.bigEyeDataStore.edit { it[Keys.PASSIVE_DNS_MONITOR] = enabled }
    }

    suspend fun setBootDaemonEnabled(enabled: Boolean) {
        context.bigEyeDataStore.edit { it[Keys.BOOT_DAEMON_ENABLED] = enabled }
    }

    suspend fun setRetentionDays(days: Int) {
        context.bigEyeDataStore.edit { it[Keys.RETENTION_DAYS] = days.coerceIn(1, 30) }
    }

    suspend fun setPcapCaptureEnabled(enabled: Boolean) {
        context.bigEyeDataStore.edit { it[Keys.PCAP_CAPTURE_ENABLED] = enabled }
    }

    suspend fun markGuideSeen(guide: FeatureGuideId) {
        context.bigEyeDataStore.edit { prefs ->
            val current = prefs[Keys.SEEN_GUIDES] ?: emptySet()
            prefs[Keys.SEEN_GUIDES] = current + guide.name
        }
    }

    suspend fun resetFeatureGuides() {
        context.bigEyeDataStore.edit { prefs ->
            prefs[Keys.SEEN_GUIDES] = emptySet()
        }
    }
}
