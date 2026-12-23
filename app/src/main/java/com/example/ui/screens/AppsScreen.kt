package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.InstalledAppInfo
import com.example.data.local.AppInspectionPolicyEntity
import com.example.data.local.AppMonitorStatsEntity
import com.example.ui.common.BadgedAppAvatar
import com.example.ui.common.BigEyeFlexibleTopBar
import com.example.ui.common.SegmentedGap
import com.example.ui.common.SegmentedListItem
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppsScreen(
    viewModel: BigEyeViewModel,
    onOpenAppDetail: (Int) -> Unit,
) {
    val apps by viewModel.installedApps.collectAsStateWithLifecycle()
    val statsList by viewModel.appStats.collectAsStateWithLifecycle()
    val policiesList by viewModel.policies.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val searchQuery by viewModel.appSearchQuery.collectAsStateWithLifecycle()
    val filterMode by viewModel.appFilterMode.collectAsStateWithLifecycle()
    val sortMode by viewModel.appSortMode.collectAsStateWithLifecycle()

    var sortMenuOpen by remember { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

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
            val matchesFilter = when (filterMode) {
                AppFilterMode.ALL -> prefs.showSystemApps || !row.app.isSystem || row.policy?.inspectHttps == true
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

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            BigEyeFlexibleTopBar(
                title = { Text(stringResource(R.string.apps_title)) },
                subtitle = "${rows.size} packages",
                actions = {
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
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            TextField(
                value = searchQuery,
                onValueChange = viewModel::setAppSearchQuery,
                placeholder = { Text(stringResource(R.string.apps_search_hint)) },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { viewModel.setAppSearchQuery("") }) {
                            Icon(Icons.Outlined.Clear, contentDescription = stringResource(R.string.cd_clear))
                        }
                    }
                },
                singleLine = true,
                shape = CircleShape,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
                    .padding(horizontal = 16.dp)
                    .testTag("apps_search_input"),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = filterMode == AppFilterMode.ALL,
                    onClick = { viewModel.setAppFilterMode(AppFilterMode.ALL) },
                    label = { Text(stringResource(R.string.filter_all)) },
                    modifier = Modifier.testTag("app_filter_all"),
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
                    val badge = when {
                        row.policy?.blockNetwork == true -> Icons.Outlined.Block
                        row.policy?.inspectHttps == true -> Icons.Outlined.LockOpen
                        else -> null
                    }
                    SegmentedListItem(
                        index = index,
                        count = rows.size,
                        onClick = { onOpenAppDetail(row.app.uid) },
                        headline = {
                            Text(row.app.appName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                        leadingContent = {
                            BadgedAppAvatar(
                                packageName = row.app.packageName,
                                appName = row.app.appName,
                                badgeIcon = badge,
                                badgeWarning = row.policy?.blockNetwork == true,
                            )
                        },
                        supportingContent = {
                            val domains = row.stats?.domainCount ?: 0
                            val summary = if (domains > 0) {
                                "${row.app.packageName} • $domains domains"
                            } else {
                                "${row.app.packageName} • UID ${row.app.uid}"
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
                        modifier = Modifier
                            .widthIn(max = 720.dp)
                            .animatedRow(this)
                            .testTag("app_card_${row.app.packageName}"),
                    )
                }
            }
        }
    }
}
