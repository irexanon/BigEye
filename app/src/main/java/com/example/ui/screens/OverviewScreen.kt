package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Http
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.root.RootStatus
import com.example.ui.common.ActivityBucketUi
import com.example.ui.common.BadgedAppAvatar
import com.example.ui.common.BigEyeFlexibleTopBar
import com.example.ui.common.BigEyeMotion
import com.example.ui.common.ExpressiveActivityChart
import com.example.ui.common.ExpressiveShapeKind
import com.example.ui.common.FadeThrough
import com.example.ui.common.InlineEmptyMessage
import com.example.ui.common.OverlappingIconsRow
import com.example.ui.common.Reveal
import com.example.ui.common.SectionHeader
import com.example.ui.common.SegmentedGap
import com.example.ui.common.SegmentedListItem
import com.example.ui.common.ShapedIcon
import com.example.ui.common.animatedRow
import com.example.ui.common.formatBytes
import com.example.ui.common.formatRelativeTime
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.viewmodel.BigEyeViewModel
import com.example.ui.viewmodel.TimeRangeFilter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OverviewScreen(
    viewModel: BigEyeViewModel,
    onOpenAppDetail: (Int) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSetup: () -> Unit,
    onOpenCapture: () -> Unit,
    onOpenRules: () -> Unit,
) {
    val rootStatus by viewModel.rootStatus.collectAsStateWithLifecycle()
    val daemonState by viewModel.daemonState.collectAsStateWithLifecycle()
    val caStatus by viewModel.caStatus.collectAsStateWithLifecycle()
    val xposedStatus by viewModel.xposedStatus.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val selectedRange by viewModel.selectedRange.collectAsStateWithLifecycle()
    val totals by viewModel.trafficTotals.collectAsStateWithLifecycle()
    val timelineFlows by viewModel.timelineFlows.collectAsStateWithLifecycle()
    val appStats by viewModel.appStats.collectAsStateWithLifecycle()
    val policies by viewModel.policies.collectAsStateWithLifecycle()
    val rules by viewModel.rules.collectAsStateWithLifecycle()

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val haptic = LocalHapticFeedback.current
    var selectedBucketIdx by remember { mutableStateOf<Int?>(null) }

    val policyMap = remember(policies) { policies.associateBy { it.uid } }

    val chartBuckets = remember(timelineFlows, selectedRange) {
        val bucketCount = 12
        val windowMs = selectedRange.durationMs ?: 86_400_000L
        val step = (windowMs / bucketCount).coerceAtLeast(1L)
        val now = System.currentTimeMillis()
        val sent = LongArray(bucketCount)
        val recv = LongArray(bucketCount)
        val count = IntArray(bucketCount)
        for (f in timelineFlows) {
            val age = (now - f.timestamp).coerceIn(0L, windowMs - 1L)
            val idx = (bucketCount - 1 - (age / step).toInt()).coerceIn(0, bucketCount - 1)
            sent[idx] += f.bytesSent
            recv[idx] += f.bytesReceived
            count[idx] += 1
        }
        val labels = when (selectedRange) {
            TimeRangeFilter.ONE_HOUR -> List(bucketCount) { i -> if (i == bucketCount - 1) "Now" else "-${(bucketCount - 1 - i) * 5}m" }
            TimeRangeFilter.SEVEN_DAYS -> List(bucketCount) { i -> if (i == bucketCount - 1) "Now" else "-${((bucketCount - 1 - i) * 14)}h" }
            else -> List(bucketCount) { i -> if (i == bucketCount - 1) "Now" else "-${(bucketCount - 1 - i) * 2}h" }
        }
        List(bucketCount) { idx ->
            ActivityBucketUi(
                index = idx,
                label = labels[idx],
                sentBytes = sent[idx],
                receivedBytes = recv[idx],
                flowCount = count[idx],
            )
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            BigEyeFlexibleTopBar(
                title = { Text(stringResource(R.string.overview_title)) },
                subtitle = stringResource(R.string.overview_subtitle),
                actions = {
                    IconButton(
                        onClick = onOpenSetup,
                        modifier = Modifier.testTag("open_setup_action"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Security,
                            contentDescription = stringResource(R.string.cd_setup),
                        )
                    }
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("settings_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = stringResource(R.string.cd_settings),
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = rootStatus == RootStatus.CHECKING,
            onRefresh = { viewModel.refreshDiagnostics() },
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                item(key = "status_cards") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 720.dp),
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
                        Reveal(rootStatus == RootStatus.GRANTED && !caStatus.installedInApex && !caStatus.installedInSystem) {
                            StatusNoticeCard(
                                icon = Icons.Outlined.VerifiedUser,
                                title = stringResource(R.string.status_ca_missing),
                                body = stringResource(R.string.status_ca_missing_body),
                                isError = false,
                                actionLabel = stringResource(R.string.action_mount_ca),
                                testTag = "banner_mount_ca_button",
                                onAction = { viewModel.installSystemCa(prefs.bootCaScriptEnabled) },
                            )
                        }
                        Reveal(rootStatus == RootStatus.GRANTED && !daemonState.running) {
                            StatusNoticeCard(
                                icon = Icons.Outlined.ErrorOutline,
                                title = stringResource(R.string.status_daemon_stopped),
                                body = daemonState.lastError ?: stringResource(R.string.status_daemon_stopped_body),
                                isError = true,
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
                            .widthIn(max = 720.dp)
                            .horizontalScroll(rememberScrollState())
                            .padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                                    selectedBucketIdx = null
                                    viewModel.setTimeRange(range)
                                },
                                label = { Text(label) },
                                modifier = Modifier.testTag("range_${range.name.lowercase()}"),
                            )
                        }
                    }
                }

                item(key = "hero_card") {
                    TrafficHeroCard(
                        totalSent = totals.totalSent,
                        totalReceived = totals.totalReceived,
                        flowCount = totals.totalFlows,
                        pinningAlerts = totals.pinningErrors,
                        daemonRunning = daemonState.running,
                        topApps = appStats.take(5).map { it.packageName to it.appName },
                        extraAppCount = (appStats.size - 5).coerceAtLeast(0),
                        onToggleEngine = { viewModel.toggleRootEngine() },
                        onClick = onOpenCapture,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 720.dp)
                            .padding(bottom = 8.dp),
                    )
                }

                item(key = "timeline_header") {
                    val selectedBucket = selectedBucketIdx?.let { chartBuckets.getOrNull(it) }
                    SectionHeader(
                        title = stringResource(R.string.section_throughput),
                        trailing = selectedBucket?.let {
                            "${it.label}: ↑${formatBytes(it.sentBytes)} ↓${formatBytes(it.receivedBytes)}"
                        },
                        modifier = Modifier.widthIn(max = 720.dp),
                    )
                }

                item(key = "timeline_chart") {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceBright,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 720.dp)
                            .padding(bottom = 8.dp),
                    ) {
                        ExpressiveActivityChart(
                            buckets = chartBuckets,
                            selectedIndex = selectedBucketIdx,
                            onSelectIndex = { selectedBucketIdx = it },
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }

                item(key = "shortcuts_header") {
                    SectionHeader(
                        title = stringResource(R.string.section_shortcuts),
                        modifier = Modifier.widthIn(max = 720.dp),
                    )
                }

                item(key = "shortcuts_group") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 720.dp)
                            .padding(bottom = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                    ) {
                        SegmentedListItem(
                            index = 0,
                            count = 3,
                            onClick = onOpenCapture,
                            leadingContent = {
                                ShapedIcon(
                                    icon = Icons.Outlined.Http,
                                    shapeKind = ExpressiveShapeKind.CLOVER_4,
                                )
                            },
                            supportingContent = {
                                Text("${totals.totalFlows} flows • ${totals.pinningErrors} pinning alerts")
                            },
                            headline = { Text(stringResource(R.string.shortcut_capture_title)) },
                            modifier = Modifier.testTag("shortcut_capture_row"),
                        )

                        SegmentedListItem(
                            index = 1,
                            count = 3,
                            onClick = onOpenSetup,
                            leadingContent = {
                                ShapedIcon(
                                    icon = Icons.Outlined.Security,
                                    shapeKind = ExpressiveShapeKind.GEM,
                                )
                            },
                            supportingContent = {
                                val rootTxt = if (rootStatus == RootStatus.GRANTED) "Root OK" else "No Root"
                                val caTxt = if (caStatus.installedInApex || caStatus.installedInSystem) "CA Mounted" else "CA Missing"
                                val lspTxt = if (xposedStatus.isServiceBound) "${xposedStatus.scopedPackages.size} LSPosed scoped" else "LSPosed idle"
                                Text("$rootTxt • $caTxt • $lspTxt")
                            },
                            headline = { Text(stringResource(R.string.shortcut_setup_title)) },
                            modifier = Modifier.testTag("open_ca_setup_button"),
                        )

                        SegmentedListItem(
                            index = 2,
                            count = 3,
                            onClick = onOpenRules,
                            leadingContent = {
                                ShapedIcon(
                                    icon = Icons.Outlined.Tune,
                                    shapeKind = ExpressiveShapeKind.COOKIE_4,
                                )
                            },
                            supportingContent = {
                                val enabledCount = rules.count { it.enabled }
                                Text("$enabledCount active of ${rules.size} rules")
                            },
                            headline = { Text(stringResource(R.string.shortcut_rules_title)) },
                            modifier = Modifier.testTag("shortcut_rules_row"),
                        )
                    }
                }

                item(key = "top_apps_header") {
                    SectionHeader(
                        title = stringResource(R.string.section_top_apps),
                        trailing = "${appStats.size} tracked",
                        modifier = Modifier.widthIn(max = 720.dp),
                    )
                }

                if (appStats.isEmpty()) {
                    item(key = "empty_overview") {
                        InlineEmptyMessage(
                            title = stringResource(R.string.empty_overview_title),
                            body = stringResource(R.string.empty_overview_body),
                            icon = Icons.Outlined.Radar,
                            actionLabel = stringResource(R.string.action_open_setup),
                            onAction = onOpenSetup,
                            modifier = Modifier.widthIn(max = 720.dp),
                        )
                    }
                } else {
                    val topSlice = appStats.take(10)
                    itemsIndexed(topSlice, key = { _, item -> item.uid }) { index, stat ->
                        val policy = policyMap[stat.uid]
                        val badge = when {
                            policy?.blockNetwork == true -> Icons.Outlined.Block
                            policy?.inspectHttps == true -> Icons.Outlined.LockOpen
                            else -> null
                        }
                        SegmentedListItem(
                            index = index,
                            count = topSlice.size,
                            onClick = { onOpenAppDetail(stat.uid) },
                            leadingContent = {
                                BadgedAppAvatar(
                                    packageName = stat.packageName,
                                    appName = stat.appName,
                                    badgeIcon = badge,
                                    badgeWarning = policy?.blockNetwork == true,
                                )
                            },
                            supportingContent = {
                                Text(
                                    text = "${stat.lastDomain.ifBlank { stat.packageName }} • ${formatRelativeTime(stat.lastActiveAt)}",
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
                            modifier = Modifier
                                .widthIn(max = 720.dp)
                                .animatedRow(this)
                                .testTag("top_app_${stat.uid}"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TrafficHeroCard(
    totalSent: Long,
    totalReceived: Long,
    flowCount: Int,
    pinningAlerts: Int,
    daemonRunning: Boolean,
    topApps: List<Pair<String, String>>,
    extraAppCount: Int,
    onToggleEngine: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val active = daemonRunning || totalSent > 0L || totalReceived > 0L || flowCount > 0
    val colors = MaterialTheme.colorScheme
    val spec = BigEyeMotion.effectsSpec<Color>()
    val container by animateColorAsState(if (active) colors.primaryContainer else colors.surfaceContainerHigh, spec, label = "heroBg")
    val content by animateColorAsState(if (active) colors.onPrimaryContainer else colors.onSurface, spec, label = "heroFg")
    val iconContainer by animateColorAsState(if (active) colors.primary else colors.surfaceContainerHighest, spec, label = "heroIconBg")
    val iconContent by animateColorAsState(if (active) colors.onPrimary else colors.onSurfaceVariant, spec, label = "heroIconFg")

    Card(
        onClick = onClick,
        modifier = modifier,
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

            FadeThrough(totalSent + totalReceived to flowCount, kind = { (b, f) -> b > 0L || f > 0 }) { (bytes, flows) ->
                if (bytes > 0L || flows > 0) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = formatBytes(bytes),
                            style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "$flows ${stringResource(R.string.hero_flows_label)}",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(start = 10.dp, bottom = 4.dp),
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

            if (topApps.isNotEmpty()) {
                OverlappingIconsRow(
                    items = topApps,
                    ringColor = container,
                    extraCount = extraAppCount,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "↑ ${formatBytes(totalSent)}  •  ↓ ${formatBytes(totalReceived)}" +
                        if (pinningAlerts > 0) "  •  $pinningAlerts pin" else "",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.padding(horizontal = 4.dp))
                Button(
                    onClick = onToggleEngine,
                    colors = if (daemonRunning) {
                        ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError)
                    } else {
                        ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary)
                    },
                    modifier = Modifier.testTag("start_stop_engine_button"),
                ) {
                    Icon(
                        imageVector = if (daemonRunning) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                        contentDescription = null,
                    )
                    Spacer(modifier = Modifier.padding(horizontal = 2.dp))
                    Text(
                        if (daemonRunning) stringResource(R.string.action_stop_engine)
                        else stringResource(R.string.action_start_engine)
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
            .padding(vertical = 6.dp),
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
