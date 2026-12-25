package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.CreationExtras
import com.example.BigEyeApplication
import com.example.BigEyeContainer
import com.example.data.InstalledAppInfo
import com.example.data.local.AppInspectionPolicyEntity
import com.example.data.local.AppMonitorStatsEntity
import com.example.data.local.DomainRuleEntity

enum class TimeRangeFilter(val durationMs: Long) {
    DAY(86_400_000L),
    WEEK(7L * 86_400_000L),
    MONTH(30L * 86_400_000L),
}

enum class AppFilterMode {
    ALL,
    ACTIVE,
    INSPECTED,
    BLOCKED,
    SYSTEM,
}

enum class AppSortMode {
    SENT_BYTES,
    TOTAL_BYTES,
    BACKGROUND_BYTES,
    RECENT,
    NAME,
}

enum class InspectorSubTab {
    FLOWS,
    RULES,
    CA_SETUP,
}

enum class ConnectionFilterChip {
    ALL,
    UPLOADS,
    UNENCRYPTED,
    BLOCKED,
    DNS,
}

enum class FlowFilterChip {
    ALL,
    HTTPS,
    UNENCRYPTED,
    PII,
    WEBSOCKET,
    ERRORS,
    PINNING,
    REWRITTEN,
}

data class ReplayResultState(
    val isLoading: Boolean = false,
    val statusCode: Int? = null,
    val durationMs: Long = 0L,
    val headersText: String = "",
    val bodyText: String = "",
    val error: String? = null,
)

data class UndoableDomainUnblock(
    val rule: DomainRuleEntity,
    val message: String,
)

data class AppRowUi(
    val info: InstalledAppInfo,
    val stats: AppMonitorStatsEntity?,
    val policy: AppInspectionPolicyEntity?,
) {
    val sentBytes: Long get() = stats?.bytesSent ?: 0L
    val recvBytes: Long get() = stats?.bytesReceived ?: 0L
    val totalBytes: Long get() = sentBytes + recvBytes
    val backgroundBytes: Long get() = (stats?.backgroundTxBytes ?: 0L) + (stats?.backgroundRxBytes ?: 0L)
}

class BigEyeViewModelFactory(
    private val container: BigEyeContainer,
) : ViewModelProvider.Factory {

    constructor(application: Application) : this((application as BigEyeApplication).container)

    override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
        val savedStateHandle = runCatching { extras.createSavedStateHandle() }
            .getOrElse { SavedStateHandle() }
        return instantiate(modelClass, savedStateHandle)
    }

    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return instantiate(modelClass, SavedStateHandle())
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T : ViewModel> instantiate(
        modelClass: Class<T>,
        savedStateHandle: SavedStateHandle,
    ): T {
        return when {
            modelClass.isAssignableFrom(ShellViewModel::class.java) -> ShellViewModel(container) as T
            modelClass.isAssignableFrom(OverviewViewModel::class.java) -> OverviewViewModel(container, savedStateHandle) as T
            modelClass.isAssignableFrom(AppsViewModel::class.java) -> AppsViewModel(container, savedStateHandle) as T
            modelClass.isAssignableFrom(AppDetailViewModel::class.java) -> AppDetailViewModel(container) as T
            modelClass.isAssignableFrom(LiveViewModel::class.java) -> LiveViewModel(container, savedStateHandle) as T
            modelClass.isAssignableFrom(InspectorViewModel::class.java) -> InspectorViewModel(container, savedStateHandle) as T
            modelClass.isAssignableFrom(FlowDetailViewModel::class.java) -> FlowDetailViewModel(container) as T
            modelClass.isAssignableFrom(RulesAndSetupViewModel::class.java) -> RulesAndSetupViewModel(container) as T
            else -> throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }
}
