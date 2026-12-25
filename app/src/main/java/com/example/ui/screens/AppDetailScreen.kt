package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.Launch
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Http
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.common.ActivityBucketUi
import com.example.ui.common.AppIconAvatar
import com.example.ui.common.BigEyeFlexibleTopBar
import com.example.ui.common.ExpressiveActivityChart
import com.example.data.prefs.FeatureGuideId
import com.example.ui.common.FeatureGuideSheet
import com.example.ui.common.FloatingActionToolbar
import com.example.ui.common.PeriodChip
import com.example.ui.common.PinningBypassWarningDialog
import com.example.ui.common.Reveal
import com.example.ui.common.SectionHeader
import com.example.ui.common.SegmentedGap
import com.example.ui.common.SegmentedListItem
import com.example.ui.common.SegmentedSwitchRow
import com.example.ui.common.SmallBadge
import com.example.ui.common.animatedRow
import com.example.ui.common.formatBytes
import com.example.ui.common.formatRelativeTime
import com.example.ui.common.formatTimestamp
import com.example.ui.common.sharedElementIfAvailable
import com.example.ui.theme.BigEyeSeededTheme
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.theme.RowStatStyle
import com.example.ui.theme.TabularStatStyle
import com.example.ui.theme.extractAppSeedColor
import com.example.ui.viewmodel.AppDetailViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
fun AppDetailScreen(
    uid: Int,
    viewModel: AppDetailViewModel,
    onBack: () -> Unit,
    onOpenFlow: (Long) -> Unit,
    onOpenSetup: () -> Unit = {},
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
) {
    val stateFlow = remember(uid, viewModel) { viewModel.observeDetailState(uid) }
    val state by stateFlow.collectAsStateWithLifecycle()

    val appInfo = state.appInfo
    val appStats = state.appStats
    val policy = state.policy
    val domains = state.domains
    val blockedDomainSet = state.blockedDomainSet
    val buckets = state.buckets
    val flows = state.flows

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var selectedBucketIdx by remember { mutableStateOf<Int?>(null) }
    var showPinningDialog by remember { mutableStateOf(false) }
    var showDeepCaptureGuide by remember { mutableStateOf(false) }

    val labelNow = stringResource(R.string.label_now)
    val chartBuckets = remember(buckets, flows, labelNow) {
        val bucketCount = 12
        val windowMs = 86_400_000L
        val step = windowMs / bucketCount
        val latestEvent = maxOf(
            buckets.maxOfOrNull { it.bucketStartMs } ?: 0L,
            flows.maxOfOrNull { it.timestamp } ?: 0L,
        )
        val now = latestEvent.coerceAtLeast(System.currentTimeMillis())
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
                label = if (i == bucketCount - 1) labelNow else "-${(bucketCount - 1 - i) * 2}h",
                sentBytes = sent[i],
                receivedBytes = recv[i],
                blockedCount = blocked[i],
                startMs = slotEnd - step,
                endMs = slotEnd,
            )
        }
    }

    val selectedBucket = selectedBucketIdx?.let { chartBuckets.getOrNull(it) }
    val hasChartTraffic = chartBuckets.any { it.sentBytes + it.receivedBytes > 0L || it.blockedCount > 0 }
    val sentTotal = appStats?.bytesSent ?: 0L
    val recvTotal = appStats?.bytesReceived ?: 0L
    val bgTotal = (appStats?.backgroundTxBytes ?: 0L) + (appStats?.backgroundRxBytes ?: 0L)

    val context = LocalContext.current
    val seedColor by produceState<Color?>(initialValue = null, appInfo?.packageName) {
        val pkg = appInfo?.packageName
        value = if (pkg.isNullOrBlank()) {
            null
        } else {
            withContext(Dispatchers.Default) {
                runCatching { extractAppSeedColor(context.packageManager.getApplicationIcon(pkg)) }.getOrNull()
            }
        }
    }

    BigEyeSeededTheme(seedColor = seedColor) {
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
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
                            size = 42.dp,
                            modifier = Modifier.sharedElementIfAvailable(
                                key = "app_icon_$uid",
                                sharedTransitionScope = sharedTransitionScope,
                                animatedVisibilityScope = animatedVisibilityScope,
                            ),
                        )
                        Text(
                            text = appInfo?.appName ?: "UID $uid",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.sharedElementIfAvailable(
                                key = "app_name_$uid",
                                sharedTransitionScope = sharedTransitionScope,
                                animatedVisibilityScope = animatedVisibilityScope,
                            ),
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
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 104.dp),
                verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                item(key = "app_stat_blocks") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 720.dp)
                            .padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        ConnectedStatBlock(
                            label = stringResource(R.string.label_sent),
                            value = formatBytes(sentTotal),
                            valueColor = MaterialTheme.colorScheme.tertiary,
                            shape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp, topEnd = 4.dp, bottomEnd = 4.dp),
                            modifier = Modifier.weight(1f),
                        )
                        ConnectedStatBlock(
                            label = stringResource(R.string.label_received),
                            value = formatBytes(recvTotal),
                            valueColor = MaterialTheme.colorScheme.primary,
                            shape = RoundedCornerShape(4.dp),
                            modifier = Modifier.weight(1f),
                        )
                        ConnectedStatBlock(
                            label = stringResource(R.string.label_background),
                            value = formatBytes(bgTotal),
                            valueColor = MaterialTheme.colorScheme.onSurface,
                            shape = RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp, topEnd = 24.dp, bottomEnd = 24.dp),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                if (hasChartTraffic) {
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
                            shape = MaterialTheme.shapes.extraLarge,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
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
                }

                item(key = "policy_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 720.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SectionHeader(
                            title = stringResource(R.string.app_detail_policy),
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = { showDeepCaptureGuide = true },
                            modifier = Modifier.testTag("app_detail_deep_help"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
                                contentDescription = stringResource(R.string.cd_help),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                item(key = "policy_switches") {
                    val visibleCount = if (policy.inspectHttps) 4 else 2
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
                            count = visibleCount,
                            modifier = Modifier.testTag("switch_block_network"),
                        )

                        SegmentedSwitchRow(
                            title = stringResource(R.string.policy_inspect_https),
                            summary = stringResource(R.string.policy_inspect_https_desc),
                            checked = policy.inspectHttps,
                            onCheckedChange = { checked ->
                                if (checked && !state.hasSeenGuide(FeatureGuideId.DEEP_CAPTURE)) {
                                    showDeepCaptureGuide = true
                                } else {
                                    viewModel.updateAppPolicy(
                                        uid = uid,
                                        packageName = policy.packageName,
                                        inspectHttps = checked,
                                        dropQuic = policy.dropQuic,
                                        blockNetwork = policy.blockNetwork,
                                        bypassPinningHint = policy.bypassPinningHint,
                                    )
                                }
                            },
                            leadingContent = { Icon(Icons.Outlined.LockOpen, contentDescription = null) },
                            index = 1,
                            count = visibleCount,
                            modifier = Modifier.testTag("switch_inspect_https"),
                        )

                        Reveal(visible = policy.inspectHttps) {
                            Column(verticalArrangement = Arrangement.spacedBy(SegmentedGap)) {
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
                                        if (checked) {
                                            showPinningDialog = true
                                        } else {
                                            viewModel.updateAppPolicy(
                                                uid = uid,
                                                packageName = policy.packageName,
                                                inspectHttps = policy.inspectHttps,
                                                dropQuic = policy.dropQuic,
                                                blockNetwork = policy.blockNetwork,
                                                bypassPinningHint = false,
                                            )
                                        }
                                    },
                                    leadingContent = { Icon(Icons.Outlined.Extension, contentDescription = null) },
                                    index = 3,
                                    count = 4,
                                    modifier = Modifier.testTag("switch_bypass_pinning"),
                                )
                            }
                        }
                    }
                }

                item(key = "domains_header") {
                    SectionHeader(
                        title = stringResource(R.string.section_contacted_domains),
                        trailing = "${domains.size}",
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
                    val domSlice = domains.take(25)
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
                                    if (dom.countryCode.isNotBlank()) {
                                        SmallBadge(
                                            text = dom.countryCode,
                                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (isDomainBlocked) {
                                        SmallBadge(
                                            text = stringResource(R.string.badge_blocked),
                                            containerColor = MaterialTheme.colorScheme.errorContainer,
                                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                        )
                                    }
                                }
                            },
                            leadingContent = { Icon(Icons.Outlined.Dns, contentDescription = null) },
                            supportingContent = {
                                val proto = if (dom.lastProtocol.isNotBlank()) "${dom.lastProtocol} • " else ""
                                val hitsText = stringResource(R.string.label_hits_count, dom.hitCount)
                                val blk = if (dom.blockedCount > 0) {
                                    " • ${stringResource(R.string.label_blocked_count, dom.blockedCount)}"
                                } else ""
                                Text("$proto$hitsText$blk • ${formatRelativeTime(dom.lastSeenAt)}")
                            },
                            trailingContent = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (dom.bytesSent + dom.bytesReceived > 0L) {
                                        Text(
                                            text = "↑${formatBytes(dom.bytesSent)}",
                                            style = RowStatStyle,
                                            color = MaterialTheme.colorScheme.tertiary,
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
                            modifier = Modifier.widthIn(max = 720.dp),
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
                                Text("${flow.protocol} • ${formatTimestamp(flow.timestamp)} • ↑${formatBytes(flow.bytesSent)} ↓${formatBytes(flow.bytesReceived)}")
                            },
                            trailingContent = {
                                Text(
                                    text = if (flow.isPinnedError) "PIN" else flow.statusCode.toString(),
                                    style = MonoCodeStyle,
                                    fontWeight = FontWeight.Bold,
                                    color = if (flow.isPinnedError || flow.statusCode >= 400) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.primary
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

            FloatingActionToolbar(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp),
            ) {
                if (policy.blockNetwork) {
                    Button(
                        onClick = { viewModel.toggleAppNetworkBlock(uid, policy.packageName) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("toolbar_block_app"),
                    ) {
                        Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.action_unblock_app))
                    }
                } else {
                    FilledTonalButton(
                        onClick = { viewModel.toggleAppNetworkBlock(uid, policy.packageName) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("toolbar_block_app"),
                    ) {
                        Icon(Icons.Outlined.Block, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.action_block_app))
                    }
                }

                Button(
                    onClick = {
                        if (!policy.inspectHttps && !state.hasSeenGuide(FeatureGuideId.DEEP_CAPTURE)) {
                            showDeepCaptureGuide = true
                        } else {
                            viewModel.toggleAppHttpsInspect(uid, policy.packageName)
                        }
                    },
                    colors = if (policy.inspectHttps) {
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    } else {
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        )
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("toolbar_deep_capture"),
                ) {
                    Icon(Icons.Outlined.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (policy.inspectHttps) stringResource(R.string.action_stop_deep)
                        else stringResource(R.string.action_deep_capture)
                    )
                }
            }
        }
    }

    if (showDeepCaptureGuide) {
        FeatureGuideSheet(
            guideId = FeatureGuideId.DEEP_CAPTURE,
            confirmLabel = if (policy.inspectHttps) stringResource(R.string.guide_got_it) else null,
            statusNote = if (state.isCaTrusted) {
                stringResource(R.string.guide_deep_ca_ready_note)
            } else {
                stringResource(R.string.guide_deep_ca_missing_note)
            },
            isWarningNote = !state.isCaTrusted,
            secondaryActionLabel = if (!state.isCaTrusted) stringResource(R.string.guide_open_setup_now) else null,
            onSecondaryAction = if (!state.isCaTrusted) {
                {
                    showDeepCaptureGuide = false
                    viewModel.markGuideSeen(FeatureGuideId.DEEP_CAPTURE)
                    onOpenSetup()
                }
            } else null,
            onConfirm = {
                showDeepCaptureGuide = false
                viewModel.markGuideSeen(FeatureGuideId.DEEP_CAPTURE)
                if (!policy.inspectHttps) {
                    viewModel.toggleAppHttpsInspect(uid, policy.packageName)
                }
            },
            onDismiss = { showDeepCaptureGuide = false },
        )
    }

    if (showPinningDialog) {
        PinningBypassWarningDialog(
            appName = appInfo?.appName ?: policy.packageName,
            onConfirm = {
                showPinningDialog = false
                viewModel.updateAppPolicy(
                    uid = uid,
                    packageName = policy.packageName,
                    inspectHttps = policy.inspectHttps,
                    dropQuic = policy.dropQuic,
                    blockNetwork = policy.blockNetwork,
                    bypassPinningHint = true,
                )
            },
            onDismiss = { showPinningDialog = false },
        )
    }
    }
}

@Composable
private fun ConnectedStatBlock(
    label: String,
    value: String,
    valueColor: Color,
    shape: RoundedCornerShape,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = TabularStatStyle,
                color = valueColor,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
