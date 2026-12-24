package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.Launch
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Http
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.root.RootStatus
import com.example.ui.common.BadgedAppAvatar
import com.example.ui.common.BigEyeMotion
import com.example.ui.common.BigEyeTopSearchHeader
import com.example.ui.common.ExpressiveShapeKind
import com.example.ui.common.FadeThrough
import com.example.ui.common.InlineEmptyMessage
import com.example.ui.common.OverlappingIconsRow
import com.example.ui.common.Reveal
import com.example.ui.common.SectionHeader
import com.example.ui.common.SegmentedGap
import com.example.ui.common.SegmentedListItem
import com.example.ui.common.ShapedIcon
import com.example.ui.common.TouchPointMenuBox
import com.example.ui.common.animatedRow
import com.example.ui.common.formatBytes
import com.example.ui.common.formatRelativeTime
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.viewmodel.BigEyeViewModel
import com.example.ui.viewmodel.ConnectionFilterChip
import com.example.ui.viewmodel.TimeRangeFilter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OverviewScreen(
    viewModel: BigEyeViewModel,
    onOpenAppDetail: (Int) -> Unit,
    onOpenAppsTab: () -> Unit,
    onOpenTimeline: (ConnectionFilterChip) -> Unit,
    onOpenInspector: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val rootStatus by viewModel.rootStatus.collectAsStateWithLifecycle()
    val daemonState by viewModel.daemonState.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val selectedRange by viewModel.selectedRange.collectAsStateWithLifecycle()
    val searchQuery by viewModel.overviewSearchQuery.collectAsStateWithLifecycle()
    val totals by viewModel.trafficTotals.collectAsStateWithLifecycle()
    val appStats by viewModel.appStats.collectAsStateWithLifecycle()
    val policies by viewModel.policies.collectAsStateWithLifecycle()
    val domainRules by viewModel.domainRules.collectAsStateWithLifecycle()
    val recentConnections by viewModel.recentConnections.collectAsStateWithLifecycle()

    val haptic = LocalHapticFeedback.current
    val policyMap = remember(policies) { policies.associateBy { it.uid } }

    val activeApps = remember(appStats, searchQuery) {
        val q = searchQuery.trim()
        appStats.filter { stat ->
            val hasData = stat.bytesSent > 0L || stat.bytesReceived > 0L || stat.blockedCount > 0 || stat.flowCount > 0
            val matchesQuery = q.isEmpty() ||
                stat.appName.contains(q, ignoreCase = true) ||
                stat.packageName.contains(q, ignoreCase = true) ||
                stat.lastDomain.contains(q, ignoreCase = true)
            (q.isNotEmpty() || hasData) && matchesQuery
        }.take(15)
    }

    val topDomainsSummary = remember(recentConnections) {
        recentConnections
            .mapNotNull { it.domain.takeIf { d -> d.isNotBlank() } }
            .distinct()
            .take(3)
            .joinToString(", ")
    }

    val inspectedAppsCount = remember(policies) { policies.count { it.inspectHttps } }
    val blockedAppsCount = remember(policies) { policies.count { it.blockNetwork } }
    val needsAttention = rootStatus == RootStatus.DENIED || (rootStatus == RootStatus.GRANTED && !daemonState.running)

    Column(modifier = Modifier.fillMaxSize()) {
        BigEyeTopSearchHeader(
            query = searchQuery,
            onQueryChange = viewModel::setOverviewSearchQuery,
            placeholder = stringResource(R.string.overview_search_hint),
            testTag = "overview_search_input",
            onOpenSettings = onOpenSettings,
            settingsBadge = needsAttention,
        )

        PullToRefreshBox(
            isRefreshing = rootStatus == RootStatus.CHECKING,
            onRefresh = { viewModel.refreshDiagnostics() },
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                item(key = "status_cards") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 840.dp),
                    ) {
                        Reveal(rootStatus == RootStatus.DENIED) {
                            StatusNoticeCard(
                                icon = Icons.Outlined.AdminPanelSettings,
                                title = stringResource(R.string.root_required_banner_title),
                                body = stringResource(R.string.root_required_banner_body),
                                isError = true,
                                actionLabel = stringResource(R.string.action_grant_root),
                                testTag = "retry_root_button",
                                onAction = { viewModel.refreshDiagnostics() },
                            )
                        }
                        Reveal(rootStatus == RootStatus.GRANTED && !daemonState.running) {
                            StatusNoticeCard(
                                icon = Icons.Outlined.Radar,
                                title = stringResource(R.string.status_daemon_stopped),
                                body = daemonState.lastError ?: stringResource(R.string.status_daemon_stopped_body),
                                isError = daemonState.lastError != null,
                                actionLabel = stringResource(R.string.action_start_engine),
                                testTag = "banner_start_engine_button",
                                onAction = { viewModel.toggleRootEngine() },
                            )
                        }
                    }
                }

                item(key = "time_ranges") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 840.dp)
                            .horizontalScroll(rememberScrollState())
                            .padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TimeRangeFilter.entries.forEach { range ->
                            val label = when (range) {
                                TimeRangeFilter.ONE_HOUR -> stringResource(R.string.range_1h)
                                TimeRangeFilter.TWENTY_FOUR_HOURS -> stringResource(R.string.range_24h)
                                TimeRangeFilter.SEVEN_DAYS -> stringResource(R.string.range_7d)
                                TimeRangeFilter.ALL -> stringResource(R.string.range_all)
                            }
                            FilterChip(
                                selected = selectedRange == range,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    viewModel.setTimeRange(range)
                                },
                                label = { Text(label) },
                                modifier = Modifier.testTag("range_${range.name.lowercase()}"),
                            )
                        }
                    }
                }

                item(key = "hero_card") {
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 840.dp)
                            .padding(bottom = 8.dp),
                    ) {
                        val wide = maxWidth >= 600.dp
                        NetworkHeroCard(
                            activeAppCount = activeApps.size,
                            totalSent = totals.totalSent,
                            totalReceived = totals.totalReceived,
                            blockedCount = totals.blockedCount,
                            topApps = activeApps.take(5).map { it.packageName to it.appName },
                            extraAppCount = (activeApps.size - 5).coerceAtLeast(0),
                            topDomainsSummary = topDomainsSummary,
                            wide = wide,
                            onClick = { onOpenTimeline(ConnectionFilterChip.ALL) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                item(key = "breakdown_header") {
                    SectionHeader(
                        title = stringResource(R.string.overview_breakdown_title),
                        trailing = "3",
                        modifier = Modifier.widthIn(max = 840.dp),
                    )
                }

                item(key = "breakdown_categories") {
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 840.dp)
                            .padding(bottom = 8.dp),
                    ) {
                        val columns = if (maxWidth >= 600.dp) 2 else 1
                        val items = listOf(
                            BreakdownRowModel(
                                title = stringResource(R.string.overview_cat_connections),
                                summary = "${recentConnections.size} recent sockets & DNS lookups",
                                icon = Icons.Outlined.Dns,
                                shapeKind = ExpressiveShapeKind.COOKIE_9,
                                tag = "overview_cat_connections",
                                onClick = { onOpenTimeline(ConnectionFilterChip.ALL) },
                            ),
                            BreakdownRowModel(
                                title = stringResource(R.string.overview_cat_firewall),
                                summary = "$blockedAppsCount blocked apps • ${domainRules.size} domain blocks",
                                icon = Icons.Outlined.Shield,
                                shapeKind = ExpressiveShapeKind.COOKIE_4,
                                tag = "overview_cat_firewall",
                                onClick = { onOpenTimeline(ConnectionFilterChip.BLOCKED) },
                            ),
                            BreakdownRowModel(
                                title = stringResource(R.string.overview_cat_inspector),
                                summary = if (prefs.globalCaptureAll) {
                                    "Global capture active • ${totals.totalFlows} flows"
                                } else {
                                    "$inspectedAppsCount inspected apps • ${totals.totalFlows} HTTPS flows"
                                },
                                icon = Icons.Outlined.Http,
                                shapeKind = ExpressiveShapeKind.CLOVER_4,
                                tag = "overview_cat_inspector",
                                onClick = onOpenInspector,
                            ),
                        )

                        if (columns == 1) {
                            Column(verticalArrangement = Arrangement.spacedBy(SegmentedGap)) {
                                items.forEachIndexed { idx, row ->
                                    SegmentedListItem(
                                        index = idx,
                                        count = items.size,
                                        onClick = row.onClick,
                                        leadingContent = { ShapedIcon(icon = row.icon, shapeKind = row.shapeKind) },
                                        headline = { Text(row.title) },
                                        supportingContent = {
                                            Text(row.summary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        },
                                        modifier = Modifier.testTag(row.tag),
                                    )
                                }
                            }
                        } else {
                            val chunks = items.chunked(2)
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                chunks.forEach { chunk ->
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                                    ) {
                                        chunk.forEachIndexed { idx, row ->
                                            SegmentedListItem(
                                                index = idx,
                                                count = chunk.size,
                                                onClick = row.onClick,
                                                leadingContent = { ShapedIcon(icon = row.icon, shapeKind = row.shapeKind) },
                                                headline = { Text(row.title) },
                                                supportingContent = {
                                                    Text(row.summary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                },
                                                modifier = Modifier.testTag(row.tag),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item(key = "top_apps_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 840.dp)
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.section_top_apps),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = stringResource(R.string.overview_see_all),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clickable { onOpenAppsTab() }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }

                if (activeApps.isEmpty()) {
                    item(key = "empty_overview") {
                        InlineEmptyMessage(
                            title = stringResource(R.string.empty_overview_title),
                            body = stringResource(R.string.empty_overview_body),
                            icon = Icons.Outlined.Radar,
                            actionLabel = if (rootStatus == RootStatus.GRANTED && !daemonState.running) {
                                stringResource(R.string.action_start_engine)
                            } else {
                                stringResource(R.string.nav_apps)
                            },
                            onAction = {
                                if (rootStatus == RootStatus.GRANTED && !daemonState.running) {
                                    viewModel.toggleRootEngine()
                                } else {
                                    onOpenAppsTab()
                                }
                            },
                            modifier = Modifier.widthIn(max = 840.dp),
                        )
                    }
                } else {
                    itemsIndexed(activeApps, key = { _, item -> item.uid }) { index, stat ->
                        val policy = policyMap[stat.uid]
                        val isBlocked = policy?.blockNetwork == true
                        val isInspected = policy?.inspectHttps == true
                        val badge = when {
                            isBlocked -> Icons.Outlined.Block
                            isInspected -> Icons.Outlined.LockOpen
                            else -> null
                        }
                        TouchPointMenuBox(
                            onClick = { onOpenAppDetail(stat.uid) },
                            modifier = Modifier
                                .widthIn(max = 840.dp)
                                .animatedRow(this),
                            menuContent = { dismiss ->
                                DropdownMenuItem(
                                    text = { Text(if (isBlocked) "Allow network" else "Block all network") },
                                    leadingIcon = { Icon(Icons.Outlined.Block, contentDescription = null) },
                                    onClick = {
                                        dismiss()
                                        viewModel.toggleAppNetworkBlock(stat.uid, stat.packageName)
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(if (isInspected) "Disable HTTPS inspect" else "Inspect HTTPS") },
                                    leadingIcon = { Icon(Icons.Outlined.LockOpen, contentDescription = null) },
                                    onClick = {
                                        dismiss()
                                        viewModel.toggleAppHttpsInspect(stat.uid, stat.packageName)
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("Launch app") },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Launch, contentDescription = null) },
                                    onClick = {
                                        dismiss()
                                        viewModel.launchApp(stat.packageName)
                                    },
                                )
                            },
                        ) {
                            SegmentedListItem(
                                index = index,
                                count = activeApps.size,
                                leadingContent = {
                                    BadgedAppAvatar(
                                        packageName = stat.packageName,
                                        appName = stat.appName,
                                        badgeIcon = badge,
                                        badgeWarning = isBlocked,
                                    )
                                },
                                supportingContent = {
                                    val blockedTxt = if (stat.blockedCount > 0) " • ${stat.blockedCount} blocked" else ""
                                    Text(
                                        text = "${stat.lastDomain.ifBlank { stat.packageName }} • ${formatRelativeTime(stat.lastActiveAt)}$blockedTxt",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                trailingContent = {
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            text = "↑ ${formatBytes(stat.bytesSent)}",
                                            style = MonoCodeStyle,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                        Text(
                                            text = "↓ ${formatBytes(stat.bytesReceived)}",
                                            style = MonoCodeStyle,
                                            color = MaterialTheme.colorScheme.secondary,
                                        )
                                    }
                                },
                                headline = {
                                    Text(stat.appName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                },
                                modifier = Modifier.testTag("top_app_${stat.uid}"),
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class BreakdownRowModel(
    val title: String,
    val summary: String,
    val icon: ImageVector,
    val shapeKind: ExpressiveShapeKind,
    val tag: String,
    val onClick: () -> Unit,
)

@Composable
private fun NetworkHeroCard(
    activeAppCount: Int,
    totalSent: Long,
    totalReceived: Long,
    blockedCount: Int,
    topApps: List<Pair<String, String>>,
    extraAppCount: Int,
    topDomainsSummary: String,
    wide: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val active = activeAppCount > 0 || totalSent > 0L || totalReceived > 0L || blockedCount > 0
    val colors = MaterialTheme.colorScheme
    val spec = BigEyeMotion.effectsSpec<Color>()
    val container by animateColorAsState(if (active) colors.primaryContainer else colors.surfaceContainerHigh, spec, label = "heroBg")
    val content by animateColorAsState(if (active) colors.onPrimaryContainer else colors.onSurface, spec, label = "heroFg")
    val iconContainer by animateColorAsState(if (active) colors.primary else colors.surfaceContainerHighest, spec, label = "heroIconBg")
    val iconContent by animateColorAsState(if (active) colors.onPrimary else colors.onSurfaceVariant, spec, label = "heroIconFg")

    Card(
        onClick = onClick,
        modifier = modifier.testTag("overview_hero_card"),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = container, contentColor = content),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ShapedIcon(
                    icon = Icons.Outlined.Radar,
                    shapeKind = ExpressiveShapeKind.COOKIE_9,
                    containerColor = iconContainer,
                    contentColor = iconContent,
                )
                Text(
                    text = stringResource(R.string.hero_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
            }

            FadeThrough(Triple(activeAppCount, totalSent + totalReceived, blockedCount), kind = { (a, b, blk) -> a > 0 || b > 0L || blk > 0 }) { (apps, _, blk) ->
                if (active) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.Bottom,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(
                                    text = apps.toString(),
                                    style = MaterialTheme.typography.displayMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = stringResource(R.string.overview_apps_unit),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(start = 8.dp, bottom = 6.dp),
                                )
                            }
                            if (wide && topApps.isNotEmpty()) {
                                OverlappingIconsRow(
                                    items = topApps,
                                    ringColor = container,
                                    extraCount = extraAppCount,
                                )
                            }
                        }

                        if (!wide && topApps.isNotEmpty()) {
                            OverlappingIconsRow(
                                items = topApps,
                                ringColor = container,
                                extraCount = extraAppCount,
                            )
                        }

                        val statsText = buildList {
                            add("↑ ${formatBytes(totalSent)}  ↓ ${formatBytes(totalReceived)}")
                            if (blk > 0) add("$blk blocked")
                            if (topDomainsSummary.isNotBlank()) add(topDomainsSummary)
                        }.joinToString("  •  ")
                        Text(
                            text = statsText,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Text(
                        text = stringResource(R.string.hero_idle_headline),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusNoticeCard(
    icon: ImageVector,
    title: String,
    body: String,
    isError: Boolean,
    actionLabel: String,
    testTag: String,
    onAction: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val spec = BigEyeMotion.effectsSpec<Color>()
    val container by animateColorAsState(if (isError) colors.errorContainer else colors.tertiaryContainer, spec, label = "noticeBg")
    val content by animateColorAsState(if (isError) colors.onErrorContainer else colors.onTertiaryContainer, spec, label = "noticeFg")

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = container, contentColor = content),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(icon, contentDescription = null)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(body, style = MaterialTheme.typography.bodyMedium)
                Button(
                    onClick = onAction,
                    colors = if (isError) {
                        ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError)
                    } else {
                        ButtonDefaults.buttonColors(containerColor = colors.tertiary, contentColor = colors.onTertiary)
                    },
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .testTag(testTag),
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}
