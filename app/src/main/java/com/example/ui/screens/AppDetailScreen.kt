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
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Http
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.ExperimentalMaterial3Api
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
import com.example.ui.common.SectionHeader
import com.example.ui.common.SegmentedGap
import com.example.ui.common.SegmentedListItem
import com.example.ui.common.SegmentedSwitchRow
import com.example.ui.common.animatedRow
import com.example.ui.common.formatBytes
import com.example.ui.common.formatTimestamp
import com.example.ui.theme.MonoCodeStyle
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
    val appStats by viewModel.observeAppStats(uid).collectAsStateWithLifecycle(initialValue = null)
    val policyState by viewModel.observePolicyForUid(uid).collectAsStateWithLifecycle(initialValue = null)
    val domains by viewModel.observeDomainsForUid(uid).collectAsStateWithLifecycle(initialValue = emptyList())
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

    val chartBuckets = remember(flows) {
        val bucketCount = 12
        val windowMs = 86_400_000L
        val step = windowMs / bucketCount
        val now = System.currentTimeMillis()
        val sent = LongArray(bucketCount)
        val recv = LongArray(bucketCount)
        val count = IntArray(bucketCount)
        for (f in flows) {
            val age = (now - f.timestamp).coerceIn(0L, windowMs - 1L)
            val idx = (bucketCount - 1 - (age / step).toInt()).coerceIn(0, bucketCount - 1)
            sent[idx] += f.bytesSent
            recv[idx] += f.bytesReceived
            count[idx] += 1
        }
        List(bucketCount) { i ->
            ActivityBucketUi(
                index = i,
                label = if (i == bucketCount - 1) "Now" else "-${(bucketCount - 1 - i) * 2}h",
                sentBytes = sent[i],
                receivedBytes = recv[i],
                flowCount = count[i],
            )
        }
    }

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
                        index = 0,
                        count = 3,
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
                        index = 1,
                        count = 3,
                        modifier = Modifier.testTag("switch_drop_quic"),
                    )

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
                        index = 2,
                        count = 3,
                        modifier = Modifier.testTag("switch_block_network"),
                    )
                }
            }

            item(key = "chart_header") {
                val selected = selectedBucketIdx?.let { chartBuckets.getOrNull(it) }
                SectionHeader(
                    title = stringResource(R.string.section_hourly_chart),
                    trailing = selected?.let { "${it.label}: ↑${formatBytes(it.sentBytes)} ↓${formatBytes(it.receivedBytes)}" },
                    modifier = Modifier.widthIn(max = 720.dp),
                )
            }

            item(key = "chart_box") {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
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
                val domSlice = domains.take(15)
                itemsIndexed(domSlice, key = { _, d -> d.id }) { idx, dom ->
                    SegmentedListItem(
                        index = idx,
                        count = domSlice.size,
                        headline = {
                            Text(dom.domain, style = MonoCodeStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                        leadingContent = { Icon(Icons.Outlined.Dns, contentDescription = null) },
                        supportingContent = { Text("${dom.hitCount} connections") },
                        trailingContent = {
                            Text(
                                text = "↑${formatBytes(dom.bytesSent)} ↓${formatBytes(dom.bytesReceived)}",
                                style = MonoCodeStyle,
                                color = MaterialTheme.colorScheme.secondary,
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
                itemsIndexed(flowSlice, key = { _, f -> f.id }) { idx, flow ->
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
