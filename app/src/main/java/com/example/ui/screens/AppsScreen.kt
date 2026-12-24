package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Launch
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.InstalledAppInfo
import com.example.data.local.AppInspectionPolicyEntity
import com.example.data.local.AppMonitorStatsEntity
import com.example.root.RootStatus
import com.example.ui.common.BadgedAppAvatar
import com.example.ui.common.BigEyeTopSearchHeader
import com.example.ui.common.SegmentedGap
import com.example.ui.common.SegmentedListItem
import com.example.ui.common.TouchPointMenuBox
import com.example.ui.common.animatedRow
import com.example.ui.common.formatBytes
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.viewmodel.AppFilterMode
import com.example.ui.viewmodel.AppSortMode
import com.example.ui.viewmodel.BigEyeViewModel

private data class AppRowUiModel(
    val app: InstalledAppInfo,
    val stats: AppMonitorStatsEntity?,
    val policy: AppInspectionPolicyEntity?,
)

@Composable
fun AppsScreen(
    viewModel: BigEyeViewModel,
    onOpenAppDetail: (Int) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val apps by viewModel.installedApps.collectAsStateWithLifecycle()
    val statsList by viewModel.appStats.collectAsStateWithLifecycle()
    val policiesList by viewModel.policies.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val searchQuery by viewModel.appSearchQuery.collectAsStateWithLifecycle()
    val filterMode by viewModel.appFilterMode.collectAsStateWithLifecycle()
    val sortMode by viewModel.appSortMode.collectAsStateWithLifecycle()
    val rootStatus by viewModel.rootStatus.collectAsStateWithLifecycle()
    val daemonState by viewModel.daemonState.collectAsStateWithLifecycle()

    var sortMenuOpen by remember { mutableStateOf(false) }

    val rows = remember(apps, statsList, policiesList, prefs.showSystemApps, searchQuery, filterMode, sortMode) {
        val statsMap = statsList.associateBy { it.uid }
        val policyMap = policiesList.associateBy { it.uid }
        val q = searchQuery.trim()

        apps.map { app ->
            AppRowUiModel(
                app = app,
                stats = statsMap[app.uid],
                policy = policyMap[app.uid],
            )
        }.filter { row ->
            val hasActivity = (row.stats?.bytesSent ?: 0L) + (row.stats?.bytesReceived ?: 0L) > 0L ||
                (row.stats?.blockedCount ?: 0) > 0 || (row.stats?.flowCount ?: 0) > 0
            val matchesFilter = when (filterMode) {
                AppFilterMode.ALL -> prefs.showSystemApps || !row.app.isSystem || row.policy?.inspectHttps == true || row.policy?.blockNetwork == true
                AppFilterMode.ACTIVE -> hasActivity && (prefs.showSystemApps || !row.app.isSystem)
                AppFilterMode.INSPECTED -> row.policy?.inspectHttps == true
                AppFilterMode.BLOCKED -> row.policy?.blockNetwork == true
                AppFilterMode.SYSTEM -> row.app.isSystem
            }
            val matchesSearch = q.isEmpty() ||
                row.app.appName.contains(q, ignoreCase = true) ||
                row.app.packageName.contains(q, ignoreCase = true) ||
                row.app.uid.toString().contains(q)
            matchesFilter && matchesSearch
        }.sortedWith(
            when (sortMode) {
                AppSortMode.TOTAL_BYTES -> compareByDescending<AppRowUiModel> {
                    (it.stats?.bytesSent ?: 0L) + (it.stats?.bytesReceived ?: 0L)
                }.thenByDescending { it.policy?.inspectHttps == true }
                    .thenBy { it.app.appName.lowercase() }
                AppSortMode.SENT_BYTES -> compareByDescending<AppRowUiModel> { it.stats?.bytesSent ?: 0L }
                    .thenBy { it.app.appName.lowercase() }
                AppSortMode.RECENT -> compareByDescending<AppRowUiModel> { it.stats?.lastActiveAt ?: 0L }
                    .thenBy { it.app.appName.lowercase() }
                AppSortMode.NAME -> compareBy { it.app.appName.lowercase() }
            }
        )
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BigEyeTopSearchHeader(
            query = searchQuery,
            onQueryChange = viewModel::setAppSearchQuery,
            placeholder = stringResource(R.string.apps_search_hint),
            testTag = "apps_search_input",
            onOpenSettings = onOpenSettings,
            settingsBadge = rootStatus == RootStatus.DENIED || (rootStatus == RootStatus.GRANTED && !daemonState.running),
            extraActions = {
                Box {
                    IconButton(
                        onClick = { sortMenuOpen = true },
                        modifier = Modifier.testTag("apps_sort_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Sort,
                            contentDescription = stringResource(R.string.sort_total_bytes),
                        )
                    }
                    DropdownMenu(
                        expanded = sortMenuOpen,
                        onDismissRequest = { sortMenuOpen = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.sort_total_bytes)) },
                            onClick = { viewModel.setAppSortMode(AppSortMode.TOTAL_BYTES); sortMenuOpen = false },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.sort_sent)) },
                            onClick = { viewModel.setAppSortMode(AppSortMode.SENT_BYTES); sortMenuOpen = false },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.sort_recent)) },
                            onClick = { viewModel.setAppSortMode(AppSortMode.RECENT); sortMenuOpen = false },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.sort_name)) },
                            onClick = { viewModel.setAppSortMode(AppSortMode.NAME); sortMenuOpen = false },
                        )
                    }
                }
            },
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 840.dp)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = filterMode == AppFilterMode.ALL,
                onClick = { viewModel.setAppFilterMode(AppFilterMode.ALL) },
                label = { Text(stringResource(R.string.filter_all)) },
                modifier = Modifier.testTag("app_filter_all"),
            )
            FilterChip(
                selected = filterMode == AppFilterMode.ACTIVE,
                onClick = { viewModel.setAppFilterMode(AppFilterMode.ACTIVE) },
                label = { Text(stringResource(R.string.filter_active)) },
                modifier = Modifier.testTag("app_filter_active"),
            )
            FilterChip(
                selected = filterMode == AppFilterMode.INSPECTED,
                onClick = { viewModel.setAppFilterMode(AppFilterMode.INSPECTED) },
                label = { Text(stringResource(R.string.filter_inspected)) },
                modifier = Modifier.testTag("app_filter_inspected"),
            )
            FilterChip(
                selected = filterMode == AppFilterMode.BLOCKED,
                onClick = { viewModel.setAppFilterMode(AppFilterMode.BLOCKED) },
                label = { Text(stringResource(R.string.filter_blocked)) },
                modifier = Modifier.testTag("app_filter_blocked"),
            )
            FilterChip(
                selected = filterMode == AppFilterMode.SYSTEM,
                onClick = { viewModel.setAppFilterMode(AppFilterMode.SYSTEM) },
                label = { Text(stringResource(R.string.filter_system)) },
                modifier = Modifier.testTag("app_filter_system"),
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(SegmentedGap),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            itemsIndexed(rows, key = { _, it -> "${it.app.uid}:${it.app.packageName}" }) { index, row ->
                val isBlocked = row.policy?.blockNetwork == true
                val isInspecting = row.policy?.inspectHttps == true
                val badge = when {
                    isBlocked -> Icons.Outlined.Block
                    isInspecting -> Icons.Outlined.LockOpen
                    else -> null
                }
                TouchPointMenuBox(
                    onClick = { onOpenAppDetail(row.app.uid) },
                    modifier = Modifier
                        .widthIn(max = 840.dp)
                        .animatedRow(this)
                        .testTag("app_card_${row.app.packageName}"),
                    menuContent = { dismiss ->
                        DropdownMenuItem(
                            text = { Text(if (isBlocked) "Unblock Network" else "Block Network") },
                            leadingIcon = { Icon(Icons.Outlined.Block, contentDescription = null) },
                            onClick = {
                                viewModel.toggleAppNetworkBlock(row.app.uid, row.app.packageName)
                                dismiss()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(if (isInspecting) "Disable HTTPS Inspection" else "Inspect HTTPS") },
                            leadingIcon = { Icon(Icons.Outlined.LockOpen, contentDescription = null) },
                            onClick = {
                                viewModel.toggleAppHttpsInspect(row.app.uid, row.app.packageName)
                                dismiss()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.cd_open_app)) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Launch, contentDescription = null) },
                            onClick = {
                                viewModel.launchApp(row.app.packageName)
                                dismiss()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Inspect Details") },
                            leadingIcon = { Icon(Icons.Outlined.Visibility, contentDescription = null) },
                            onClick = {
                                onOpenAppDetail(row.app.uid)
                                dismiss()
                            },
                        )
                    },
                ) {
                    SegmentedListItem(
                        index = index,
                        count = rows.size,
                        headline = {
                            Text(row.app.appName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                        leadingContent = {
                            BadgedAppAvatar(
                                packageName = row.app.packageName,
                                appName = row.app.appName,
                                badgeIcon = badge,
                                badgeWarning = isBlocked,
                            )
                        },
                        supportingContent = {
                            val domains = row.stats?.domainCount ?: 0
                            val blocked = row.stats?.blockedCount ?: 0
                            val summary = buildString {
                                append(row.app.packageName)
                                if (domains > 0) append(" • $domains hosts") else append(" • UID ${row.app.uid}")
                                if (blocked > 0) append(" • $blocked blocked")
                            }
                            Text(summary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                        trailingContent = {
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "↑ ${formatBytes(row.stats?.bytesSent ?: 0L)}",
                                    style = MonoCodeStyle,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = "↓ ${formatBytes(row.stats?.bytesReceived ?: 0L)}",
                                    style = MonoCodeStyle,
                                    color = MaterialTheme.colorScheme.secondary,
                                )
                            }
                        },
                    )
                }
            }
        }
    }
}
