package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.SecurityAlertEntity
import com.example.root.RootStatus
import com.example.ui.common.ActivityBucketUi
import com.example.ui.common.AlertContainerShape
import com.example.ui.common.AppIconAvatar
import com.example.ui.common.BigEyeMotion
import com.example.ui.common.BigEyeTopSearchHeader
import com.example.ui.common.ConnectedButtonGroup
import com.example.ui.common.ExpressiveActivityChart
import com.example.ui.common.ExpressiveShapeKind
import com.example.ui.common.InlineEmptyMessage
import com.example.ui.common.PeriodChip
import com.example.ui.common.SectionHeader
import com.example.ui.common.SegmentedGap
import com.example.ui.common.SegmentedListItem
import com.example.ui.common.ShapedIcon
import com.example.ui.common.SmallBadge
import com.example.ui.common.WavyCaptureBar
import com.example.ui.common.HostDisplayFormatter
import com.example.ui.common.animatedRow
import com.example.ui.common.formatBytes
import com.example.ui.common.formatRelativeTime
import com.example.ui.common.sharedElementIfAvailable
import com.example.ui.theme.HeroTotalStyle
import com.example.ui.theme.RowStatStyle
import com.example.ui.theme.TabularStatStyle
import com.example.ui.viewmodel.ConnectionFilterChip
import com.example.ui.viewmodel.OverviewUiState
import com.example.ui.viewmodel.OverviewViewModel
import com.example.ui.viewmodel.TimeRangeFilter

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun OverviewScreen(
    viewModel: OverviewViewModel,
    onToggleRootEngine: () -> Unit,
    onDismissAlert: (Long) -> Unit,
    onDismissAllAlerts: () -> Unit = {},
    onOpenAppDetail: (Int) -> Unit,
    onOpenAppsTab: () -> Unit,
    onOpenTimeline: (ConnectionFilterChip) -> Unit,
    onOpenInspector: () -> Unit,
    onOpenRules: () -> Unit,
    onOpenSetup: () -> Unit,
    onOpenSettings: () -> Unit,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    OverviewContent(
        state = state,
        onSetTimeRange = viewModel::setTimeRange,
        onSetSearchQuery = viewModel::setSearchQuery,
        onToggleRootEngine = onToggleRootEngine,
        onDismissAlert = onDismissAlert,
        onDismissAllAlerts = onDismissAllAlerts,
        onOpenAppDetail = onOpenAppDetail,
        onOpenAppsTab = onOpenAppsTab,
        onOpenTimeline = onOpenTimeline,
        onOpenInspector = onOpenInspector,
        onOpenRules = onOpenRules,
        onOpenSetup = onOpenSetup,
        onOpenSettings = onOpenSettings,
        sharedTransitionScope = sharedTransitionScope,
        animatedVisibilityScope = animatedVisibilityScope,
    )
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun OverviewContent(
    state: OverviewUiState,
    onSetTimeRange: (TimeRangeFilter) -> Unit,
    onSetSearchQuery: (String) -> Unit,
    onToggleRootEngine: () -> Unit,
    onDismissAlert: (Long) -> Unit,
    onDismissAllAlerts: () -> Unit = {},
    onOpenAppDetail: (Int) -> Unit,
    onOpenAppsTab: () -> Unit,
    onOpenTimeline: (ConnectionFilterChip) -> Unit,
    onOpenInspector: () -> Unit,
    onOpenRules: () -> Unit,
    onOpenSetup: () -> Unit,
    onOpenSettings: () -> Unit,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
) {
    val selectedRange = state.selectedRange
    val rootStatus = state.rootStatus
    val daemonState = state.daemonState
    val totals = state.totals
    val buckets = state.buckets
    val activeAlerts = state.activeAlerts
    val topApps = state.topApps
    val policyByUid = state.policyByUid
    val searchQuery = state.searchQuery

    var selectedBucketIdx by remember(selectedRange) { mutableStateOf<Int?>(null) }

    val labelNow = stringResource(R.string.label_now)
    val bucketLabels = remember(selectedRange, labelNow) {
        val count = when (selectedRange) {
            TimeRangeFilter.DAY -> 24
            TimeRangeFilter.WEEK -> 14
            TimeRangeFilter.MONTH -> 15
        }
        List(count) { i ->
            when {
                i == count - 1 -> labelNow
                selectedRange == TimeRangeFilter.DAY -> "${-(count - 1 - i)}h"
                selectedRange == TimeRangeFilter.WEEK -> "${-((count - 1 - i) / 2)}d"
                else -> "${-((count - 1 - i) * 2)}d"
            }
        }
    }
    val chartBuckets = remember(buckets, selectedRange, bucketLabels) {
        val count = bucketLabels.size
        val windowMs = selectedRange.durationMs
        val step = windowMs / count
        val now = buckets.maxOfOrNull { it.timestampMs }?.coerceAtLeast(System.currentTimeMillis())
            ?: System.currentTimeMillis()
        val sent = LongArray(count)
        val recv = LongArray(count)
        val blocked = IntArray(count)

        for (b in buckets) {
            val age = (now - b.timestampMs).coerceIn(0L, windowMs - 1L)
            val idx = (count - 1 - (age / step).toInt()).coerceIn(0, count - 1)
            sent[idx] += b.sentBytes
            recv[idx] += b.receivedBytes
            blocked[idx] += b.blockedCount
        }
        List(count) { i ->
            val slotEnd = now - (count - 1 - i) * step
            ActivityBucketUi(
                index = i,
                label = bucketLabels[i],
                sentBytes = sent[i],
                receivedBytes = recv[i],
                blockedCount = blocked[i],
                startMs = slotEnd - step,
                endMs = slotEnd,
            )
        }
    }

    val selectedBucket = selectedBucketIdx?.let { chartBuckets.getOrNull(it) }
    val displaySent = selectedBucket?.sentBytes ?: totals.totalSent
    val displayRecv = selectedBucket?.receivedBytes ?: totals.totalReceived
    val displayTotal = displaySent + displayRecv

    val rangeOptions = listOf(
        TimeRangeFilter.DAY to stringResource(R.string.range_day),
        TimeRangeFilter.WEEK to stringResource(R.string.range_week),
        TimeRangeFilter.MONTH to stringResource(R.string.range_month),
    )

    val statusText = when {
        rootStatus == RootStatus.DENIED -> stringResource(R.string.status_root_needed)
        daemonState.running -> stringResource(R.string.status_capturing_root)
        else -> stringResource(R.string.status_not_capturing)
    }

    val hasAnyTraffic = displayTotal > 0L || buckets.any { it.sentBytes + it.receivedBytes > 0L || it.blockedCount > 0 }

    Column(modifier = Modifier.fillMaxSize()) {
        BigEyeTopSearchHeader(
            query = searchQuery,
            onQueryChange = onSetSearchQuery,
            placeholder = stringResource(R.string.overview_search_hint),
            testTag = "overview_search_bar",
            onOpenSettings = onOpenSettings,
            settingsBadge = false,
            extraActions = {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    IconButton(
                        onClick = onOpenRules,
                        modifier = Modifier.testTag("overview_rules_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Tune,
                            contentDescription = stringResource(R.string.shortcut_rules_title),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            },
        )

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isWide = maxWidth >= 840.dp

            if (isWide) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .weight(0.52f)
                            .fillMaxHeight(),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                    ) {
                        item(key = "status_bar") {
                            OverviewStatusBar(
                                statusText = statusText,
                                rootStatus = rootStatus,
                                running = daemonState.running,
                                onOpenSetup = onOpenSetup,
                                onToggleRootEngine = onToggleRootEngine,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        item(key = "range_selector") {
                            ConnectedButtonGroup(
                                options = rangeOptions,
                                selected = selectedRange,
                                onSelect = onSetTimeRange,
                                testTagPrefix = "range_selector",
                                modifier = Modifier.padding(vertical = 4.dp),
                            )
                        }
                        item(key = "hero_usage") {
                            OverviewHeroCard(
                                displayTotal = displayTotal,
                                displaySent = displaySent,
                                displayRecv = displayRecv,
                                backgroundBytes = state.backgroundBytes,
                                screenOffTx = state.screenOffTxBytes,
                                blockedCount = totals.blockedCount,
                                isCapturing = daemonState.running,
                                selectedBucket = selectedBucket,
                                onClearBucket = { selectedBucketIdx = null },
                                onOpenAppsTab = onOpenAppsTab,
                                onOpenTimeline = onOpenTimeline,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (hasAnyTraffic) {
                            item(key = "activity_chart") {
                                OverviewChartCard(
                                    chartBuckets = chartBuckets,
                                    selectedBucketIdx = selectedBucketIdx,
                                    selectedBucket = selectedBucket,
                                    onSelectIndex = { selectedBucketIdx = it },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }

                    LazyColumn(
                        modifier = Modifier
                            .weight(0.48f)
                            .fillMaxHeight(),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                    ) {
                        if (activeAlerts.isNotEmpty()) {
                            item(key = "alerts_header") {
                                SectionHeader(
                                    title = stringResource(R.string.section_alerts),
                                    trailing = "${activeAlerts.size}",
                                    actionLabel = stringResource(R.string.action_clear_all),
                                    onAction = onDismissAllAlerts,
                                )
                            }
                            item(key = "top_alert") {
                                SecurityAlertCard(
                                    alert = activeAlerts.first(),
                                    extraAlertCount = (activeAlerts.size - 1).coerceAtLeast(0),
                                    onOpen = {
                                        val uid = activeAlerts.first().uid
                                        if (uid > 0) onOpenAppDetail(uid) else onOpenInspector()
                                    },
                                    onDismiss = { onDismissAlert(activeAlerts.first().id) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 8.dp),
                                )
                            }
                        }

                        item(key = "top_apps_header") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                SectionHeader(
                                    title = stringResource(R.string.section_top_apps),
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(
                                    onClick = onOpenAppsTab,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("overview_see_all_apps"),
                                ) {
                                    Text(stringResource(R.string.overview_see_all))
                                }
                            }
                        }

                        if (topApps.isEmpty()) {
                            item(key = "empty_overview") {
                                OverviewEmptyCard(
                                    rootStatus = rootStatus,
                                    running = daemonState.running,
                                    onOpenSetup = onOpenSetup,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        } else {
                            itemsIndexed(topApps, key = { _, app -> app.uid }) { idx, app ->
                                val policy = policyByUid[app.uid]
                                TopAppOverviewRow(
                                    idx = idx,
                                    count = topApps.size,
                                    app = app,
                                    isBlocked = policy?.blockNetwork == true,
                                    isDeep = policy?.inspectHttps == true,
                                    onClick = { onOpenAppDetail(app.uid) },
                                    sharedTransitionScope = sharedTransitionScope,
                                    animatedVisibilityScope = animatedVisibilityScope,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .animatedRow(this)
                                        .testTag("overview_app_${app.uid}"),
                                )
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    item(key = "status_bar") {
                        OverviewStatusBar(
                            statusText = statusText,
                            rootStatus = rootStatus,
                            running = daemonState.running,
                            onOpenSetup = onOpenSetup,
                            onToggleRootEngine = onToggleRootEngine,
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 720.dp),
                        )
                    }

                    item(key = "range_selector") {
                        ConnectedButtonGroup(
                            options = rangeOptions,
                            selected = selectedRange,
                            onSelect = onSetTimeRange,
                            testTagPrefix = "range_selector",
                            modifier = Modifier
                                .widthIn(max = 720.dp)
                                .padding(vertical = 4.dp),
                        )
                    }

                    item(key = "hero_usage") {
                        OverviewHeroCard(
                            displayTotal = displayTotal,
                            displaySent = displaySent,
                            displayRecv = displayRecv,
                            backgroundBytes = state.backgroundBytes,
                            screenOffTx = state.screenOffTxBytes,
                            blockedCount = totals.blockedCount,
                            isCapturing = daemonState.running,
                            selectedBucket = selectedBucket,
                            onClearBucket = { selectedBucketIdx = null },
                            onOpenAppsTab = onOpenAppsTab,
                            onOpenTimeline = onOpenTimeline,
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 720.dp),
                        )
                    }

                    if (hasAnyTraffic) {
                        item(key = "activity_chart") {
                            OverviewChartCard(
                                chartBuckets = chartBuckets,
                                selectedBucketIdx = selectedBucketIdx,
                                selectedBucket = selectedBucket,
                                onSelectIndex = { selectedBucketIdx = it },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .widthIn(max = 720.dp),
                            )
                        }
                    }

                    if (activeAlerts.isNotEmpty()) {
                        item(key = "alerts_header") {
                            SectionHeader(
                                title = stringResource(R.string.section_alerts),
                                trailing = "${activeAlerts.size}",
                                actionLabel = stringResource(R.string.action_clear_all),
                                onAction = onDismissAllAlerts,
                                modifier = Modifier.widthIn(max = 720.dp),
                            )
                        }
                        item(key = "top_alert") {
                            SecurityAlertCard(
                                alert = activeAlerts.first(),
                                extraAlertCount = (activeAlerts.size - 1).coerceAtLeast(0),
                                onOpen = {
                                    val uid = activeAlerts.first().uid
                                    if (uid > 0) onOpenAppDetail(uid) else onOpenInspector()
                                },
                                onDismiss = { onDismissAlert(activeAlerts.first().id) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .widthIn(max = 720.dp)
                                    .padding(bottom = 8.dp),
                            )
                        }
                    }

                    item(key = "top_apps_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 720.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SectionHeader(
                                title = stringResource(R.string.section_top_apps),
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = onOpenAppsTab,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("overview_see_all_apps"),
                            ) {
                                Text(stringResource(R.string.overview_see_all))
                            }
                        }
                    }

                    if (topApps.isEmpty()) {
                        item(key = "empty_overview") {
                            OverviewEmptyCard(
                                rootStatus = rootStatus,
                                running = daemonState.running,
                                onOpenSetup = onOpenSetup,
                                modifier = Modifier.widthIn(max = 720.dp),
                            )
                        }
                    } else {
                        itemsIndexed(topApps, key = { _, app -> app.uid }) { idx, app ->
                            val policy = policyByUid[app.uid]
                            TopAppOverviewRow(
                                idx = idx,
                                count = topApps.size,
                                app = app,
                                isBlocked = policy?.blockNetwork == true,
                                isDeep = policy?.inspectHttps == true,
                                onClick = { onOpenAppDetail(app.uid) },
                                sharedTransitionScope = sharedTransitionScope,
                                animatedVisibilityScope = animatedVisibilityScope,
                                modifier = Modifier
                                    .widthIn(max = 720.dp)
                                    .animatedRow(this)
                                    .testTag("overview_app_${app.uid}"),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OverviewStatusBar(
    statusText: String,
    rootStatus: RootStatus,
    running: Boolean,
    onOpenSetup: () -> Unit,
    onToggleRootEngine: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .weight(1f)
                .semantics(mergeDescendants = true) {
                    liveRegion = LiveRegionMode.Polite
                },
        ) {
            // Keep WavyCaptureBar as the single ambient loop on Overview; use a crisp spring pop here.
            val dotScale by animateFloatAsState(
                targetValue = if (running && rootStatus != RootStatus.DENIED) 1.15f else 1f,
                animationSpec = BigEyeMotion.spatialSpec(),
                label = "overviewDotScale",
            )
            Surface(
                shape = CircleShape,
                color = when {
                    rootStatus == RootStatus.DENIED -> MaterialTheme.colorScheme.error
                    running -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.outline
                },
                modifier = Modifier
                    .size(10.dp)
                    .graphicsLayer {
                        scaleX = dotScale
                        scaleY = dotScale
                    },
            ) {}
            Text(
                text = statusText,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("overview_status_text"),
            )
        }

        if (rootStatus == RootStatus.DENIED) {
            FilledTonalButton(
                onClick = onOpenSetup,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("overview_open_setup_btn"),
            ) {
                Icon(Icons.Outlined.AdminPanelSettings, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.action_open_setup), maxLines = 1, softWrap = false)
            }
        } else {
            Button(
                onClick = onToggleRootEngine,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                colors = if (running) {
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    )
                } else {
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    )
                },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("overview_toggle_capture_button"),
            ) {
                Icon(
                    imageVector = if (running) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                    contentDescription = if (running) {
                        stringResource(R.string.cd_stop_capture)
                    } else {
                        stringResource(R.string.cd_start_capture)
                    },
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (running) stringResource(R.string.action_stop_engine)
                    else stringResource(R.string.action_start_engine),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun OverviewHeroCard(
    displayTotal: Long,
    displaySent: Long,
    displayRecv: Long,
    backgroundBytes: Long,
    screenOffTx: Long,
    blockedCount: Int,
    isCapturing: Boolean,
    selectedBucket: ActivityBucketUi?,
    onClearBucket: () -> Unit,
    onOpenAppsTab: () -> Unit,
    onOpenTimeline: (ConnectionFilterChip) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.padding(vertical = 6.dp),
    ) {
        Column(
            modifier = Modifier
                .padding(16.dp)
                .animateContentSize(BigEyeMotion.spatialSpec()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = formatBytes(displayTotal),
                    style = HeroTotalStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    modifier = Modifier.testTag("overview_hero_total"),
                )
                if (selectedBucket != null) {
                    PeriodChip(
                        label = selectedBucket.label,
                        onClear = onClearBucket,
                    )
                }
            }

            WavyCaptureBar(
                sentBytes = displaySent,
                receivedBytes = displayRecv,
                isCapturing = isCapturing,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.label_sent),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "↑ ${formatBytes(displaySent)}",
                        style = TabularStatStyle,
                        color = MaterialTheme.colorScheme.tertiary,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = stringResource(R.string.label_received),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "↓ ${formatBytes(displayRecv)}",
                        style = TabularStatStyle,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatPillChip(
                    label = stringResource(R.string.label_background),
                    value = formatBytes(backgroundBytes),
                    onClick = onOpenAppsTab,
                    modifier = Modifier.weight(1f),
                )
                StatPillChip(
                    label = stringResource(R.string.label_screen_off),
                    value = formatBytes(screenOffTx),
                    onClick = { onOpenTimeline(ConnectionFilterChip.UPLOADS) },
                    modifier = Modifier.weight(1f),
                )
                StatPillChip(
                    label = stringResource(R.string.label_blocked),
                    value = blockedCount.toString(),
                    onClick = { onOpenTimeline(ConnectionFilterChip.BLOCKED) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun OverviewChartCard(
    chartBuckets: List<ActivityBucketUi>,
    selectedBucketIdx: Int?,
    selectedBucket: ActivityBucketUi?,
    onSelectIndex: (Int?) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.padding(bottom = 8.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SectionHeader(
                title = stringResource(R.string.section_throughput),
                trailing = selectedBucket?.let {
                    "${it.label}: ↑${formatBytes(it.sentBytes)} ↓${formatBytes(it.receivedBytes)}"
                },
            )
            ExpressiveActivityChart(
                buckets = chartBuckets,
                selectedIndex = selectedBucketIdx,
                onSelectIndex = onSelectIndex,
            )
        }
    }
}

@Composable
private fun OverviewEmptyCard(
    rootStatus: RootStatus,
    running: Boolean,
    onOpenSetup: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth(),
    ) {
        InlineEmptyMessage(
            title = when {
                rootStatus == RootStatus.DENIED -> stringResource(R.string.root_required_banner_title)
                running -> stringResource(R.string.empty_overview_listening_title)
                else -> stringResource(R.string.empty_overview_title)
            },
            body = when {
                rootStatus == RootStatus.DENIED -> stringResource(R.string.root_required_banner_body)
                running -> stringResource(R.string.empty_overview_listening_body)
                else -> stringResource(R.string.empty_overview_body)
            },
            icon = Icons.Outlined.Security,
            compact = true,
            actionLabel = null,
            onAction = null,
        )
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun TopAppOverviewRow(
    idx: Int,
    count: Int,
    app: com.example.data.local.AppMonitorStatsEntity,
    isBlocked: Boolean,
    isDeep: Boolean,
    onClick: () -> Unit,
    sharedTransitionScope: SharedTransitionScope?,
    animatedVisibilityScope: AnimatedVisibilityScope?,
    modifier: Modifier = Modifier,
) {
    SegmentedListItem(
        index = idx,
        count = count,
        onClick = onClick,
        leadingContent = {
            AppIconAvatar(
                packageName = app.packageName,
                appName = app.appName,
                size = 40.dp,
            )
        },
        headline = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = app.appName,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isBlocked) {
                    SmallBadge(
                        text = stringResource(R.string.badge_blocked),
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    )
                } else if (isDeep) {
                    SmallBadge(
                        text = stringResource(R.string.badge_mitm),
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        },
        supportingContent = {
            val readableHost = HostDisplayFormatter.formatOverviewSubtitleHost(app.lastDomain)
            val domainSuffix = if (readableHost != null) " • $readableHost" else ""
            Text(
                text = "${formatRelativeTime(app.lastActiveAt)}$domainSuffix",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = {
            if (app.bytesSent == 0L && app.bytesReceived == 0L) {
                Text(
                    text = "—",
                    style = RowStatStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                )
            } else {
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "↑ ${formatBytes(app.bytesSent)}",
                        style = RowStatStyle,
                        color = MaterialTheme.colorScheme.tertiary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "↓ ${formatBytes(app.bytesReceived)}",
                        style = RowStatStyle,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        modifier = modifier,
    )
}

@Composable
private fun StatPillChip(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.heightIn(min = 52.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = RowStatStyle,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SecurityAlertCard(
    alert: SecurityAlertEntity,
    extraAlertCount: Int = 0,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onOpen,
        shape = AlertContainerShape,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = modifier.testTag("overview_alert_card"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ShapedIcon(
                icon = Icons.Outlined.NotificationsActive,
                shapeKind = ExpressiveShapeKind.COOKIE_9,
                containerColor = MaterialTheme.colorScheme.tertiary,
                contentColor = MaterialTheme.colorScheme.onTertiary,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = alert.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${alert.appName} • ${alert.detail}",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (extraAlertCount > 0) {
                    Text(
                        text = stringResource(R.string.alert_more_count, extraAlertCount),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("dismiss_alert_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.cd_dismiss_alert),
                )
            }
        }
    }
}
