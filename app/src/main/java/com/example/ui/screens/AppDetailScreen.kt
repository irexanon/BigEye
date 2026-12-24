package com.example.ui.screens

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Launch
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Http
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.AppInspectionPolicyEntity
import com.example.ui.common.ActivityBucketUi
import com.example.ui.common.AppIconAvatar
import com.example.ui.common.BigEyeFlexibleTopBar
import com.example.ui.common.ExpressiveActivityChart
import com.example.ui.common.PeriodChip
import com.example.ui.common.SectionHeader
import com.example.ui.common.SegmentedGap
import com.example.ui.common.SegmentedListItem
import com.example.ui.common.SegmentedSwitchRow
import com.example.ui.common.SmallBadge
import com.example.ui.common.animatedRow
import com.example.ui.common.formatBytes
import com.example.ui.common.formatRelativeTime
import com.example.ui.common.formatTimestamp
import com.example.ui.theme.BigEyeSeededTheme
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.theme.extractAppSeedColor
import com.example.ui.viewmodel.BigEyeViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppDetailScreen(
    uid: Int,
    viewModel: BigEyeViewModel,
    onBack: () -> Unit,
    onOpenFlow: (Long) -> Unit,
) {
    val installedApps by viewModel.installedApps.collectAsStateWithLifecycle()
    val appInfo = remember(installedApps, uid) { installedApps.firstOrNull { it.uid == uid } }
    val context = LocalContext.current

    val seedColor = remember(appInfo?.packageName) {
        val pkg = appInfo?.packageName ?: return@remember null
        val drawable = runCatching { context.packageManager.getApplicationIcon(pkg) }.getOrNull()
        extractAppSeedColor(drawable)
    }

    val since24h = remember { System.currentTimeMillis() - 86_400_000L }
    val appStats by viewModel.observeAppStats(uid).collectAsStateWithLifecycle(initialValue = null)
    val policyState by viewModel.observePolicyForUid(uid).collectAsStateWithLifecycle(initialValue = null)
    val domains by viewModel.observeDomainsForUid(uid).collectAsStateWithLifecycle(initialValue = emptyList())
    val domainRules by viewModel.observeDomainRulesForUid(uid).collectAsStateWithLifecycle(initialValue = emptyList())
    val buckets by viewModel.observeBucketsForUid(uid, since24h).collectAsStateWithLifecycle(initialValue = emptyList())
    val connections by viewModel.observeConnectionsForUid(uid).collectAsStateWithLifecycle(initialValue = emptyList())
    val flows by viewModel.observeFlowsForUid(uid).collectAsStateWithLifecycle(initialValue = emptyList())

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var selectedBucketIdx by remember { mutableStateOf<Int?>(null) }

    val policy = policyState ?: AppInspectionPolicyEntity(
        uid = uid,
        packageName = appInfo?.packageName ?: "uid.$uid",
        inspectHttps = false,
        dropQuic = true,
        blockNetwork = false,
        bypassPinningHint = true,
    )

    val chartBuckets = remember(buckets, flows) {
        val bucketCount = 12
        val windowMs = 86_400_000L
        val step = windowMs / bucketCount
        val now = System.currentTimeMillis()
        val sent = LongArray(bucketCount)
        val recv = LongArray(bucketCount)
        val blocked = IntArray(bucketCount)
        if (buckets.isNotEmpty()) {
            for (b in buckets) {
                val age = (now - b.bucketStartMs).coerceIn(0L, windowMs - 1L)
                val idx = (bucketCount - 1 - (age / step).toInt()).coerceIn(0, bucketCount - 1)
                sent[idx] += b.txBytes
                recv[idx] += b.rxBytes
                blocked[idx] += b.blockedCount
            }
        } else {
            for (f in flows) {
                val age = (now - f.timestamp).coerceIn(0L, windowMs - 1L)
                val idx = (bucketCount - 1 - (age / step).toInt()).coerceIn(0, bucketCount - 1)
                sent[idx] += f.bytesSent
                recv[idx] += f.bytesReceived
            }
        }
        List(bucketCount) { i ->
            val slotEnd = now - (bucketCount - 1 - i) * step
            ActivityBucketUi(
                index = i,
                label = if (i == bucketCount - 1) "Now" else "-${(bucketCount - 1 - i) * 2}h",
                sentBytes = sent[i],
                receivedBytes = recv[i],
                blockedCount = blocked[i],
                startMs = slotEnd - step,
                endMs = slotEnd,
            )
        }
    }

    val selectedBucket = selectedBucketIdx?.let { chartBuckets.getOrNull(it) }
    val filteredConnections = remember(connections, selectedBucket) {
        if (selectedBucket == null) connections
        else connections.filter { it.timestamp in selectedBucket.startMs..selectedBucket.endMs }
    }
    val blockedDomainSet = remember(domainRules) {
        domainRules.filter { it.blockTraffic }.map { it.domain.lowercase() }.toSet()
    }

    BigEyeSeededTheme(seedColor = seedColor) {
        Scaffold(
            modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            topBar = {
                BigEyeFlexibleTopBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            AppIconAvatar(
                                packageName = appInfo?.packageName ?: "",
                                appName = appInfo?.appName ?: "U",
                                size = 36.dp,
                            )
                            Text(
                                text = appInfo?.appName ?: "UID $uid",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    },
                    subtitle = "${appInfo?.packageName ?: "uid.$uid"} • UID $uid",
                    navigationIcon = {
                        IconButton(onClick = onBack, modifier = Modifier.testTag("app_detail_back")) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = stringResource(R.string.cd_back),
                            )
                        }
                    },
                    actions = {
                        if (appInfo != null) {
                            IconButton(
                                onClick = { viewModel.launchApp(appInfo.packageName) },
                                modifier = Modifier.testTag("launch_target_app_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.Launch,
                                    contentDescription = stringResource(R.string.cd_open_app),
                                )
                            }
                        }
                    },
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { padding ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                item(key = "policy_header") {
                    SectionHeader(
                        title = stringResource(R.string.app_detail_policy),
                        trailing = "↑${formatBytes(appStats?.bytesSent ?: 0L)} ↓${formatBytes(appStats?.bytesReceived ?: 0L)}",
                        modifier = Modifier.widthIn(max = 720.dp),
                    )
                }

                item(key = "policy_switches") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 720.dp)
                            .padding(bottom = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                    ) {
                        SegmentedSwitchRow(
                            title = stringResource(R.string.policy_block_network),
                            summary = stringResource(R.string.policy_block_network_desc),
                            checked = policy.blockNetwork,
                            onCheckedChange = { checked ->
                                viewModel.updateAppPolicy(
                                    uid = uid,
                                    packageName = policy.packageName,
                                    inspectHttps = policy.inspectHttps,
                                    dropQuic = policy.dropQuic,
                                    blockNetwork = checked,
                                    bypassPinningHint = policy.bypassPinningHint,
                                )
                            },
                            leadingContent = { Icon(Icons.Outlined.Block, contentDescription = null) },
                            index = 0,
                            count = 4,
                            modifier = Modifier.testTag("switch_block_network"),
                        )

                        SegmentedSwitchRow(
                            title = stringResource(R.string.policy_inspect_https),
                            summary = stringResource(R.string.policy_inspect_https_desc),
                            checked = policy.inspectHttps,
                            onCheckedChange = { checked ->
                                viewModel.updateAppPolicy(
                                    uid = uid,
                                    packageName = policy.packageName,
                                    inspectHttps = checked,
                                    dropQuic = policy.dropQuic,
                                    blockNetwork = policy.blockNetwork,
                                    bypassPinningHint = policy.bypassPinningHint,
                                )
                            },
                            leadingContent = { Icon(Icons.Outlined.LockOpen, contentDescription = null) },
                            index = 1,
                            count = 4,
                            modifier = Modifier.testTag("switch_inspect_https"),
                        )

                        SegmentedSwitchRow(
                            title = stringResource(R.string.policy_drop_quic),
                            summary = stringResource(R.string.policy_drop_quic_desc),
                            checked = policy.dropQuic,
                            onCheckedChange = { checked ->
                                viewModel.updateAppPolicy(
                                    uid = uid,
                                    packageName = policy.packageName,
                                    inspectHttps = policy.inspectHttps,
                                    dropQuic = checked,
                                    blockNetwork = policy.blockNetwork,
                                    bypassPinningHint = policy.bypassPinningHint,
                                )
                            },
                            leadingContent = { Icon(Icons.Outlined.Speed, contentDescription = null) },
                            index = 2,
                            count = 4,
                            modifier = Modifier.testTag("switch_drop_quic"),
                        )

                        SegmentedSwitchRow(
                            title = stringResource(R.string.policy_bypass_pinning),
                            summary = stringResource(R.string.policy_bypass_pinning_desc),
                            checked = policy.bypassPinningHint,
                            onCheckedChange = { checked ->
                                viewModel.updateAppPolicy(
                                    uid = uid,
                                    packageName = policy.packageName,
                                    inspectHttps = policy.inspectHttps,
                                    dropQuic = policy.dropQuic,
                                    blockNetwork = policy.blockNetwork,
                                    bypassPinningHint = checked,
                                )
                            },
                            leadingContent = { Icon(Icons.Outlined.Extension, contentDescription = null) },
                            index = 3,
                            count = 4,
                            modifier = Modifier.testTag("switch_bypass_pinning"),
                        )
                    }
                }

                item(key = "chart_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 720.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SectionHeader(
                            title = stringResource(R.string.section_hourly_chart),
                            trailing = selectedBucket?.let { "${it.label}: ↑${formatBytes(it.sentBytes)} ↓${formatBytes(it.receivedBytes)}" },
                            modifier = Modifier.weight(1f),
                        )
                        if (selectedBucket != null) {
                            PeriodChip(
                                label = selectedBucket.label,
                                onClear = { selectedBucketIdx = null },
                            )
                        }
                    }
                }

                item(key = "chart_box") {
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

                item(key = "domains_header") {
                    SectionHeader(
                        title = stringResource(R.string.section_contacted_domains),
                        trailing = "${domains.size} hosts",
                        modifier = Modifier.widthIn(max = 720.dp),
                    )
                }

                if (domains.isEmpty()) {
                    item(key = "empty_domains") {
                        SegmentedListItem(
                            index = 0,
                            count = 1,
                            headline = { Text(stringResource(R.string.empty_domains)) },
                            leadingContent = { Icon(Icons.Outlined.Dns, contentDescription = null) },
                            modifier = Modifier
                                .widthIn(max = 720.dp)
                                .padding(bottom = 8.dp),
                        )
                    }
                } else {
                    val domSlice = domains.take(20)
                    itemsIndexed(domSlice, key = { _, d -> d.id }) { idx, dom ->
                        val isDomainBlocked = dom.domain.lowercase() in blockedDomainSet ||
                            blockedDomainSet.any { dom.domain.lowercase().endsWith(".$it") }
                        SegmentedListItem(
                            index = idx,
                            count = domSlice.size,
                            headline = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = dom.domain,
                                        style = MonoCodeStyle,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (isDomainBlocked) {
                                        SmallBadge(
                                            text = "BLOCKED",
                                            containerColor = MaterialTheme.colorScheme.errorContainer,
                                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                        )
                                    }
                                }
                            },
                            leadingContent = { Icon(Icons.Outlined.Dns, contentDescription = null) },
                            supportingContent = {
                                val blk = if (dom.blockedCount > 0) " • ${dom.blockedCount} blocked" else ""
                                Text("${dom.hitCount} hits$blk • ${formatRelativeTime(dom.lastSeenAt)}")
                            },
                            trailingContent = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (dom.bytesSent + dom.bytesReceived > 0L) {
                                        Text(
                                            text = "↑${formatBytes(dom.bytesSent)} ↓${formatBytes(dom.bytesReceived)}",
                                            style = MonoCodeStyle,
                                            color = MaterialTheme.colorScheme.secondary,
                                        )
                                    }
                                    FilledTonalIconButton(
                                        onClick = { viewModel.toggleDomainBlock(uid, dom.domain) },
                                        modifier = Modifier.testTag("toggle_domain_block_${dom.id}"),
                                    ) {
                                        Icon(
                                            imageVector = if (isDomainBlocked) Icons.Outlined.CheckCircle else Icons.Outlined.Block,
                                            contentDescription = if (isDomainBlocked) {
                                                stringResource(R.string.action_unblock_domain)
                                            } else {
                                                stringResource(R.string.action_block_domain)
                                            },
                                            tint = if (isDomainBlocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                        )
                                    }
                                }
                            },
                            modifier = Modifier
                                .widthIn(max = 720.dp)
                                .animatedRow(this),
                        )
                    }
                }

                if (filteredConnections.isNotEmpty()) {
                    item(key = "conns_header") {
                        SectionHeader(
                            title = stringResource(R.string.activity_tab_connections),
                            trailing = "${filteredConnections.size}",
                            modifier = Modifier
                                .widthIn(max = 720.dp)
                                .padding(top = 8.dp),
                        )
                    }
                    val connSlice = filteredConnections.take(20)
                    itemsIndexed(connSlice, key = { _, c -> "c_${c.id}" }) { idx, conn ->
                        SegmentedListItem(
                            index = idx,
                            count = connSlice.size,
                            headline = {
                                Text(
                                    text = conn.domain.ifBlank { conn.remoteIp },
                                    style = MonoCodeStyle,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            supportingContent = {
                                Text("${conn.protocol} • ${conn.remoteIp}:${conn.remotePort} • ${formatTimestamp(conn.timestamp)}")
                            },
                            trailingContent = {
                                SmallBadge(
                                    text = if (conn.blocked) "BLOCK" else "ALLOW",
                                    containerColor = if (conn.blocked) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = if (conn.blocked) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            },
                            modifier = Modifier
                                .widthIn(max = 720.dp)
                                .animatedRow(this),
                        )
                    }
                }

                item(key = "flows_header") {
                    SectionHeader(
                        title = stringResource(R.string.section_recent_app_flows),
                        trailing = "${flows.size}",
                        modifier = Modifier
                            .widthIn(max = 720.dp)
                            .padding(top = 8.dp),
                    )
                }

                if (flows.isEmpty()) {
                    item(key = "empty_app_flows") {
                        SegmentedListItem(
                            index = 0,
                            count = 1,
                            headline = { Text(stringResource(R.string.empty_app_flows)) },
                            leadingContent = { Icon(Icons.Outlined.Http, contentDescription = null) },
                            modifier = Modifier.widthIn(max = 720.dp),
                        )
                    }
                } else {
                    val flowSlice = flows.take(40)
                    itemsIndexed(flowSlice, key = { _, f -> "f_${f.id}" }) { idx, flow ->
                        SegmentedListItem(
                            index = idx,
                            count = flowSlice.size,
                            onClick = { onOpenFlow(flow.id) },
                            headline = {
                                Text(
                                    text = "${flow.method} ${flow.host}${flow.path}",
                                    style = MonoCodeStyle,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            supportingContent = {
                                Text("${flow.protocol} • ${formatTimestamp(flow.timestamp)} • ${flow.durationMs}ms")
                            },
                            trailingContent = {
                                Text(
                                    text = if (flow.isPinnedError) "PIN" else flow.statusCode.toString(),
                                    style = MonoCodeStyle,
                                    fontWeight = FontWeight.Bold,
                                    color = if (flow.isPinnedError || flow.statusCode >= 400) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.secondary
                                    },
                                )
                            },
                            modifier = Modifier
                                .widthIn(max = 720.dp)
                                .animatedRow(this),
                        )
                    }
                }
            }
        }
    }
}
