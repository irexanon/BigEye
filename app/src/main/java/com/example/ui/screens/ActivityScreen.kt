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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import com.example.data.local.TrafficBucketEntity
import com.example.root.RootStatus
import com.example.ui.common.ActivityBucketUi
import com.example.ui.common.AppIconAvatar
import com.example.ui.common.BigEyeTopSearchHeader
import com.example.ui.common.ExpressiveActivityChart
import com.example.ui.common.InlineEmptyMessage
import com.example.ui.common.PeriodChip
import com.example.ui.common.SectionHeader
import com.example.ui.common.SegmentedGap
import com.example.ui.common.SegmentedListItem
import com.example.ui.common.SmallBadge
import com.example.ui.common.TouchPointMenuBox
import com.example.ui.common.animatedRow
import com.example.ui.common.formatBytes
import com.example.ui.common.formatTimestamp
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.viewmodel.BigEyeViewModel
import com.example.ui.viewmodel.ConnectionFilterChip
import com.example.ui.viewmodel.TimeRangeFilter

/**
 * BigBrother-style Timeline & Firewall activity log: interactive time-bucket chart,
 * live socket & DNS lookup log, and 1-tap / long-press domain & app blocking.
 * (HTTPS MITM / Reqable flows live separately on the Inspector tab.)
 */
@Composable
fun ActivityScreen(
    viewModel: BigEyeViewModel,
    onOpenAppDetail: (Int) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val connections by viewModel.filteredConnections.collectAsStateWithLifecycle()
    val connChip by viewModel.connectionFilterChip.collectAsStateWithLifecycle()
    val searchQuery by viewModel.flowSearchQuery.collectAsStateWithLifecycle()
    val selectedRange by viewModel.selectedRange.collectAsStateWithLifecycle()
    val timelineBuckets by viewModel.timelineBuckets.collectAsStateWithLifecycle()
    val rootStatus by viewModel.rootStatus.collectAsStateWithLifecycle()
    val daemonState by viewModel.daemonState.collectAsStateWithLifecycle()

    var selectedBucketIdx by remember { mutableStateOf<Int?>(null) }

    val chartBuckets = remember(timelineBuckets, selectedRange) {
        buildTimelineBuckets(timelineBuckets, selectedRange)
    }
    val selectedBucket = selectedBucketIdx?.let { chartBuckets.getOrNull(it) }

    val shownConnections = remember(connections, selectedBucket) {
        if (selectedBucket == null) connections
        else connections.filter { it.timestamp in selectedBucket.startMs..selectedBucket.endMs }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BigEyeTopSearchHeader(
            query = searchQuery,
            onQueryChange = viewModel::setFlowSearchQuery,
            placeholder = stringResource(R.string.timeline_search_hint),
            testTag = "timeline_search_input",
            onOpenSettings = onOpenSettings,
            settingsBadge = rootStatus == RootStatus.DENIED || (rootStatus == RootStatus.GRANTED && !daemonState.running),
            extraActions = {
                if (connections.isNotEmpty()) {
                    IconButton(
                        onClick = { viewModel.clearCapturedData() },
                        modifier = Modifier.testTag("clear_flows_button"),
                    ) {
                        Icon(Icons.Outlined.DeleteSweep, contentDescription = stringResource(R.string.clear_flows_confirm))
                    }
                }
            },
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(SegmentedGap),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item(key = "timeline_chart") {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceBright,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 840.dp)
                        .padding(bottom = 8.dp),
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
                            onSelectIndex = { selectedBucketIdx = it },
                        )
                    }
                }
            }

            item(key = "timeline_filters") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 840.dp)
                        .horizontalScroll(rememberScrollState())
                        .padding(bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ConnectionFilterChip.entries.forEach { chip ->
                        val labelRes = when (chip) {
                            ConnectionFilterChip.ALL -> R.string.conn_chip_all
                            ConnectionFilterChip.BLOCKED -> R.string.conn_chip_blocked
                            ConnectionFilterChip.ALLOWED -> R.string.conn_chip_allowed
                            ConnectionFilterChip.DNS -> R.string.conn_chip_dns
                        }
                        FilterChip(
                            selected = connChip == chip,
                            onClick = { viewModel.setConnectionFilterChip(chip) },
                            label = { Text(stringResource(labelRes)) },
                            modifier = Modifier.testTag("conn_chip_${chip.name.lowercase()}"),
                        )
                    }
                    if (selectedBucket != null) {
                        PeriodChip(
                            label = "${selectedBucket.label} (${formatBytes(selectedBucket.sentBytes + selectedBucket.receivedBytes)})",
                            onClear = { selectedBucketIdx = null },
                        )
                    }
                }
            }

            if (shownConnections.isEmpty()) {
                item(key = "empty_connections") {
                    InlineEmptyMessage(
                        title = stringResource(R.string.empty_connections_title),
                        body = stringResource(R.string.empty_connections_body),
                        icon = Icons.Outlined.Dns,
                        actionLabel = if (!daemonState.running && rootStatus == RootStatus.GRANTED) {
                            stringResource(R.string.action_start_engine)
                        } else null,
                        onAction = if (!daemonState.running && rootStatus == RootStatus.GRANTED) {
                            { viewModel.toggleRootEngine() }
                        } else null,
                        modifier = Modifier.widthIn(max = 840.dp),
                    )
                }
            } else {
                itemsIndexed(shownConnections, key = { _, c -> "conn_${c.id}" }) { index, conn ->
                    val targetHost = conn.domain.ifBlank { conn.remoteIp }
                    TouchPointMenuBox(
                        onClick = { if (conn.uid > 0) onOpenAppDetail(conn.uid) },
                        modifier = Modifier
                            .widthIn(max = 840.dp)
                            .animatedRow(this)
                            .testTag("conn_item_${conn.id}"),
                        menuContent = { dismiss ->
                            if (conn.uid > 0 && conn.domain.isNotBlank()) {
                                DropdownMenuItem(
                                    text = { Text("Block ${conn.domain} for ${conn.appName}") },
                                    leadingIcon = { Icon(Icons.Outlined.Block, contentDescription = null) },
                                    onClick = {
                                        viewModel.toggleDomainBlock(conn.uid, conn.domain)
                                        dismiss()
                                    },
                                )
                            }
                            if (conn.uid > 0) {
                                DropdownMenuItem(
                                    text = { Text("Inspect ${conn.appName}") },
                                    leadingIcon = { Icon(Icons.Outlined.Visibility, contentDescription = null) },
                                    onClick = {
                                        onOpenAppDetail(conn.uid)
                                        dismiss()
                                    },
                                )
                            }
                        },
                    ) {
                        SegmentedListItem(
                            index = index,
                            count = shownConnections.size,
                            headline = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    SmallBadge(
                                        text = conn.protocol,
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                    Text(
                                        text = targetHost,
                                        style = MonoCodeStyle,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                }
                            },
                            leadingContent = {
                                AppIconAvatar(
                                    packageName = conn.packageName,
                                    appName = conn.appName,
                                    size = 38.dp,
                                )
                            },
                            supportingContent = {
                                val endpoint = if (conn.remotePort > 0) "${conn.remoteIp}:${conn.remotePort}" else conn.remoteIp
                                Text(
                                    text = "${conn.appName} • $endpoint • ${formatTimestamp(conn.timestamp)}",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            trailingContent = {
                                SmallBadge(
                                    text = if (conn.blocked) "BLOCK" else "ALLOW",
                                    containerColor = if (conn.blocked) {
                                        MaterialTheme.colorScheme.errorContainer
                                    } else {
                                        MaterialTheme.colorScheme.secondaryContainer
                                    },
                                    contentColor = if (conn.blocked) {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    },
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

private fun buildTimelineBuckets(
    buckets: List<TrafficBucketEntity>,
    selectedRange: TimeRangeFilter,
): List<ActivityBucketUi> {
    val bucketCount = 12
    val windowMs = selectedRange.durationMs ?: 86_400_000L
    val step = (windowMs / bucketCount).coerceAtLeast(1L)
    val now = System.currentTimeMillis()
    val sent = LongArray(bucketCount)
    val recv = LongArray(bucketCount)
    val blocked = IntArray(bucketCount)

    for (b in buckets) {
        val age = (now - b.bucketStartMs).coerceIn(0L, windowMs - 1L)
        val idx = (bucketCount - 1 - (age / step).toInt()).coerceIn(0, bucketCount - 1)
        sent[idx] += b.txBytes
        recv[idx] += b.rxBytes
        blocked[idx] += b.blockedCount
    }

    val labels = when (selectedRange) {
        TimeRangeFilter.ONE_HOUR -> List(bucketCount) { i -> if (i == bucketCount - 1) "Now" else "-${(bucketCount - 1 - i) * 5}m" }
        TimeRangeFilter.SEVEN_DAYS -> List(bucketCount) { i -> if (i == bucketCount - 1) "Now" else "-${(bucketCount - 1 - i) * 14}h" }
        else -> List(bucketCount) { i -> if (i == bucketCount - 1) "Now" else "-${(bucketCount - 1 - i) * 2}h" }
    }

    return List(bucketCount) { idx ->
        val slotEnd = now - (bucketCount - 1 - idx) * step
        ActivityBucketUi(
            index = idx,
            label = labels[idx],
            sentBytes = sent[idx],
            receivedBytes = recv[idx],
            blockedCount = blocked[idx],
            startMs = slotEnd - step,
            endMs = slotEnd,
        )
    }
}
