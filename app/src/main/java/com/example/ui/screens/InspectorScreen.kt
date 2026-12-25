package com.example.ui.screens

import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Launch
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.example.R
import com.example.capture.ExportFormat
import com.example.data.prefs.FeatureGuideId
import com.example.privacy.PiiDetector
import com.example.ui.common.AlertContainerShape
import com.example.ui.common.AppIconAvatar
import com.example.ui.common.BigEyeMotion
import com.example.ui.common.BigEyeTopSearchHeader
import com.example.ui.common.ConnectedButtonGroup
import com.example.ui.common.ExpressiveShapeKind
import com.example.ui.common.FeatureGuideSheet
import com.example.ui.common.InlineEmptyMessage
import com.example.ui.common.SectionHeader
import com.example.ui.common.SegmentedGap
import com.example.ui.common.SegmentedListItem
import com.example.ui.common.SegmentedSwitchRow
import com.example.ui.common.SensitiveExportWarningDialog
import com.example.ui.common.ShapedIcon
import com.example.ui.common.SmallBadge
import com.example.ui.common.SplitExportButton
import com.example.ui.common.animatedRow
import com.example.ui.common.formatBytes
import com.example.ui.common.formatTimestamp
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.viewmodel.FlowFilterChip
import com.example.ui.viewmodel.InspectorSubTab
import com.example.ui.viewmodel.InspectorViewModel
import kotlinx.coroutines.launch

@Composable
fun InspectorScreen(
    viewModel: InspectorViewModel,
    onToggleRootEngine: () -> Unit,
    onOpenFlow: (Long) -> Unit,
    onOpenAppDetail: (Int) -> Unit,
    onOpenAppsTab: () -> Unit = {},
    onOpenSettings: () -> Unit,
    onOpenRules: () -> Unit = {},
    onOpenFullDiagnostics: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val lazyFlows = viewModel.pagedFlows.collectAsLazyPagingItems()

    val searchQuery = state.searchQuery
    val subTab = state.subTab
    val selectedChip = state.selectedChip
    val rules = state.rules
    val inspectedApps = state.inspectedApps
    val daemonState = state.daemonState
    val caStatus = state.caStatus
    val xposedStatus = state.xposedStatus
    val prefs = state.prefs

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingExportFormat by remember { mutableStateOf<ExportFormat?>(null) }
    var pendingGuide by remember { mutableStateOf<FeatureGuideId?>(null) }

    val tabOptions = listOf(
        InspectorSubTab.FLOWS to stringResource(R.string.inspector_tab_flows),
        InspectorSubTab.RULES to stringResource(R.string.inspector_tab_rules),
        InspectorSubTab.CA_SETUP to stringResource(R.string.inspector_tab_setup),
    )

    val shareCaSubject = stringResource(R.string.ca_identity_title)
    val shareCaChooserTitle = stringResource(R.string.share_ca_title)

    Column(modifier = Modifier.fillMaxSize()) {
        BigEyeTopSearchHeader(
            query = searchQuery,
            onQueryChange = viewModel::setSearchQuery,
            placeholder = stringResource(R.string.inspector_search_hint),
            testTag = "captures_search_bar",
            onOpenSettings = onOpenSettings,
        )

        ConnectedButtonGroup(
            options = tabOptions,
            selected = subTab,
            onSelect = viewModel::setInspectorSubTab,
            testTagPrefix = "captures_tab",
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .widthIn(max = 720.dp)
                .align(Alignment.CenterHorizontally),
        )

        AnimatedContent(
            targetState = subTab,
            transitionSpec = {
                val forward = targetState.ordinal >= initialState.ordinal
                val slideIn = slideInHorizontally(BigEyeMotion.spatialSpec<IntOffset>()) { w ->
                    if (forward) w / 4 else -w / 4
                } + fadeIn(BigEyeMotion.effectsSpec())
                val slideOut = slideOutHorizontally(BigEyeMotion.fastSpatialSpec<IntOffset>()) { w ->
                    if (forward) -w / 5 else w / 5
                } + fadeOut(BigEyeMotion.fastEffectsSpec())
                slideIn togetherWith slideOut using SizeTransform(clip = false) { _, _ -> BigEyeMotion.spatialSpec<IntSize>() }
            },
            label = "inspectorSubTab",
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) { currentSubTab ->
        when (currentSubTab) {
            InspectorSubTab.FLOWS -> {
                Column(modifier = Modifier.fillMaxSize()) {
                val hasCapturedFlows = lazyFlows.itemCount > 0
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 720.dp)
                        .align(Alignment.CenterHorizontally)
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = if (daemonState.running) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outline,
                            modifier = Modifier.size(8.dp),
                        ) {}
                        Text(
                            text = if (daemonState.running) {
                                stringResource(R.string.inspector_proxy_online, prefs.proxyPort)
                            } else {
                                stringResource(R.string.inspector_proxy_offline)
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = if (daemonState.running) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (hasCapturedFlows) {
                        SplitExportButton(
                            enabled = true,
                            emphasized = true,
                            onSelectFormat = { fmt -> pendingExportFormat = fmt },
                            testTag = "captures_export_button",
                        )
                    } else {
                        FilledTonalButton(
                            onClick = onToggleRootEngine,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            colors = if (daemonState.running) {
                                ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                )
                            } else {
                                ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("captures_toggle_engine_button"),
                        ) {
                            Icon(
                                imageVector = if (daemonState.running) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                                contentDescription = if (daemonState.running) {
                                    stringResource(R.string.cd_stop_capture)
                                } else {
                                    stringResource(R.string.cd_start_capture)
                                },
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (daemonState.running) stringResource(R.string.action_stop_engine)
                                else stringResource(R.string.action_start_engine),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }

                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 720.dp)
                        .align(Alignment.CenterHorizontally),
                ) {
                    val chips = listOf(
                        FlowFilterChip.ALL to R.string.chip_all,
                        FlowFilterChip.HTTPS to R.string.chip_https,
                        FlowFilterChip.UNENCRYPTED to R.string.chip_unencrypted,
                        FlowFilterChip.PII to R.string.chip_pii,
                        FlowFilterChip.WEBSOCKET to R.string.chip_ws,
                        FlowFilterChip.ERRORS to R.string.chip_errors,
                        FlowFilterChip.PINNING to R.string.chip_pinned,
                        FlowFilterChip.REWRITTEN to R.string.chip_rewritten,
                    )
                    items(chips, key = { it.first.name }) { (chip, labelRes) ->
                        FilterChip(
                            selected = selectedChip == chip,
                            onClick = { viewModel.setFlowFilterChip(chip) },
                            label = { Text(stringResource(labelRes)) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("flow_chip_${chip.name.lowercase()}"),
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val isEmpty = lazyFlows.itemCount == 0 && lazyFlows.loadState.refresh !is LoadState.Loading
                    if (isEmpty) {
                        item(key = "empty_flows") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .widthIn(max = 720.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                InlineEmptyMessage(
                                    title = stringResource(R.string.empty_capture_title),
                                    body = stringResource(R.string.empty_capture_body),
                                    icon = Icons.Outlined.Inventory2,
                                    actionLabel = if (!daemonState.running) stringResource(R.string.action_start_engine) else null,
                                    onAction = if (!daemonState.running) onToggleRootEngine else null,
                                )
                                if (daemonState.running) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Button(
                                            onClick = onOpenAppsTab,
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("captures_empty_pick_app"),
                                        ) {
                                            Text(stringResource(R.string.action_pick_app), maxLines = 1)
                                        }
                                        if (!prefs.globalCaptureAll) {
                                            FilledTonalButton(
                                                onClick = {
                                                    if (!prefs.hasSeenGuide(FeatureGuideId.GLOBAL_CAPTURE)) {
                                                        pendingGuide = FeatureGuideId.GLOBAL_CAPTURE
                                                    } else {
                                                        viewModel.toggleGlobalCaptureAll(true)
                                                    }
                                                },
                                                modifier = Modifier
                                                    .heightIn(min = 48.dp)
                                                    .testTag("captures_empty_capture_all"),
                                            ) {
                                                Text(stringResource(R.string.action_capture_all_apps), maxLines = 1)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        items(
                            count = lazyFlows.itemCount,
                            key = lazyFlows.itemKey { it.id },
                        ) { idx ->
                            val flow = lazyFlows[idx]
                            if (flow != null) {
                                val piiCategories = remember(flow.piiTagsCsv) {
                                    PiiDetector.parseCategoriesCsv(flow.piiTagsCsv)
                                }
                                SegmentedListItem(
                                    index = idx,
                                    count = lazyFlows.itemCount,
                                    onClick = { onOpenFlow(flow.id) },
                                    leadingContent = {
                                        AppIconAvatar(
                                            packageName = flow.packageName,
                                            appName = flow.appName,
                                            size = 38.dp,
                                        )
                                    },
                                    headline = {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(
                                                text = "${flow.method} ${flow.host}${flow.path}",
                                                style = MonoCodeStyle,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false),
                                            )
                                            if (piiCategories.isNotEmpty()) {
                                                SmallBadge(
                                                    text = stringResource(R.string.badge_pii),
                                                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                                )
                                            }
                                            if (!flow.isEncrypted) {
                                                SmallBadge(
                                                    text = stringResource(R.string.badge_unencrypted),
                                                    containerColor = MaterialTheme.colorScheme.errorContainer,
                                                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                                )
                                            }
                                        }
                                    },
                                    supportingContent = {
                                        Text(
                                            text = "${flow.appName} • ${flow.protocol} • ↑${formatBytes(flow.bytesSent)} ↓${formatBytes(flow.bytesReceived)} • ${formatTimestamp(flow.timestamp)}",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    trailingContent = {
                                        Text(
                                            text = if (flow.isPinnedError) "PIN" else flow.statusCode.toString(),
                                            style = MonoCodeStyle,
                                            fontWeight = FontWeight.Bold,
                                            color = when {
                                                flow.isPinnedError || flow.statusCode >= 400 -> MaterialTheme.colorScheme.error
                                                flow.statusCode in 200..299 -> MaterialTheme.colorScheme.primary
                                                else -> MaterialTheme.colorScheme.tertiary
                                            },
                                        )
                                    },
                                    modifier = Modifier
                                        .widthIn(max = 720.dp)
                                        .animatedRow(this)
                                        .testTag("capture_flow_${flow.id}"),
                                )
                            }
                        }
                    }
                }
                }
            }

            InspectorSubTab.RULES -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    item(key = "capture_options") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 720.dp)
                                .padding(bottom = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                        ) {
                            SegmentedSwitchRow(
                                title = stringResource(R.string.inspector_pcap_toggle),
                                summary = stringResource(R.string.inspector_pcap_toggle_summary),
                                checked = prefs.pcapCaptureEnabled,
                                onCheckedChange = { enabled ->
                                    if (enabled && !prefs.hasSeenGuide(FeatureGuideId.LIVE_PCAP)) {
                                        pendingGuide = FeatureGuideId.LIVE_PCAP
                                    } else {
                                        viewModel.setPcapCaptureEnabled(enabled)
                                    }
                                },
                                leadingContent = { Icon(Icons.Outlined.Lan, contentDescription = null) },
                                index = 0,
                                count = 2,
                                modifier = Modifier.testTag("inspector_pcap_switch"),
                            )
                            SegmentedSwitchRow(
                                title = stringResource(R.string.global_capture_label),
                                summary = stringResource(R.string.global_capture_summary),
                                checked = prefs.globalCaptureAll,
                                onCheckedChange = { enabled ->
                                    if (enabled && !prefs.hasSeenGuide(FeatureGuideId.GLOBAL_CAPTURE)) {
                                        pendingGuide = FeatureGuideId.GLOBAL_CAPTURE
                                    } else {
                                        viewModel.toggleGlobalCaptureAll(enabled)
                                    }
                                },
                                leadingContent = { Icon(Icons.Outlined.Security, contentDescription = null) },
                                index = 1,
                                count = 2,
                                modifier = Modifier.testTag("inspector_global_capture_switch"),
                            )
                        }
                    }

                    item(key = "targets_header") {
                        SectionHeader(
                            title = stringResource(R.string.inspector_target_apps),
                            trailing = "${inspectedApps.size}",
                            modifier = Modifier.widthIn(max = 720.dp),
                        )
                    }

                    if (inspectedApps.isEmpty()) {
                        item(key = "no_targets") {
                            SegmentedListItem(
                                index = 0,
                                count = 1,
                                headline = { Text(stringResource(R.string.inspector_no_targets)) },
                                leadingContent = { Icon(Icons.Outlined.Info, contentDescription = null) },
                                modifier = Modifier
                                    .widthIn(max = 720.dp)
                                    .padding(bottom = 8.dp),
                            )
                        }
                    } else {
                        itemsIndexed(inspectedApps, key = { _, pair -> pair.first.uid }) { idx, (pol, app) ->
                            SegmentedListItem(
                                index = idx,
                                count = inspectedApps.size,
                                onClick = { onOpenAppDetail(pol.uid) },
                                leadingContent = {
                                    AppIconAvatar(
                                        packageName = pol.packageName,
                                        appName = app?.appName ?: pol.packageName,
                                        size = 38.dp,
                                    )
                                },
                                headline = { Text(app?.appName ?: pol.packageName) },
                                supportingContent = {
                                    Text(
                                        if (pol.bypassPinningHint) {
                                            stringResource(R.string.inspector_deep_bypass_on)
                                        } else {
                                            stringResource(R.string.inspector_deep_bypass_off)
                                        }
                                    )
                                },
                                modifier = Modifier.widthIn(max = 720.dp),
                            )
                        }
                    }

                    item(key = "rewrite_rules_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 720.dp)
                                .padding(top = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SectionHeader(
                                title = stringResource(R.string.section_rewrite_rules),
                                trailing = "${rules.size}",
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = onOpenRules,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("inspector_manage_rules_button"),
                            ) {
                                Text(stringResource(R.string.inspector_manage_rules))
                            }
                        }
                    }

                    if (rules.isEmpty()) {
                        item(key = "empty_rules") {
                            InlineEmptyMessage(
                                title = stringResource(R.string.rules_title),
                                body = stringResource(R.string.empty_rules),
                                icon = Icons.Outlined.Tune,
                                actionLabel = stringResource(R.string.action_new_rule),
                                onAction = onOpenRules,
                                modifier = Modifier.widthIn(max = 720.dp),
                            )
                        }
                    } else {
                        itemsIndexed(rules, key = { _, r -> r.id }) { idx, rule ->
                            SegmentedListItem(
                                index = idx,
                                count = rules.size,
                                headline = { Text(rule.name) },
                                supportingContent = {
                                    Text(
                                        "${friendlyRuleActionLabel(rule.actionType)} • ${rule.hostPattern}${rule.pathPattern}",
                                        style = MonoCodeStyle,
                                    )
                                },
                                trailingContent = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Switch(
                                            checked = rule.enabled,
                                            onCheckedChange = { viewModel.toggleRule(rule.id, it) },
                                        )
                                        IconButton(onClick = { viewModel.deleteRule(rule.id) }) {
                                            Icon(
                                                Icons.Outlined.DeleteOutline,
                                                contentDescription = stringResource(R.string.delete),
                                                tint = MaterialTheme.colorScheme.error,
                                            )
                                        }
                                    }
                                },
                                modifier = Modifier.widthIn(max = 720.dp),
                            )
                        }
                    }
                }
            }

            InspectorSubTab.CA_SETUP -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    item(key = "limits_notice") {
                        Surface(
                            shape = AlertContainerShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 720.dp)
                                .padding(bottom = 8.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(Icons.Outlined.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Text(
                                    text = stringResource(R.string.inspector_limits_notice),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    item(key = "ca_lsposed_header") {
                        SectionHeader(
                            title = stringResource(R.string.ca_section_safe_lsposed),
                            trailing = stringResource(R.string.ca_safe_lsposed_badge),
                            modifier = Modifier.widthIn(max = 720.dp),
                        )
                    }

                    item(key = "ca_lsposed_items") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 720.dp)
                                .padding(bottom = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                        ) {
                            SegmentedListItem(
                                index = 0,
                                count = 2,
                                onClick = { viewModel.syncCaToLsposed() },
                                leadingContent = {
                                    ShapedIcon(icon = Icons.Outlined.Extension, shapeKind = ExpressiveShapeKind.GEM)
                                },
                                headline = { Text(stringResource(R.string.ca_safe_sync_title)) },
                                supportingContent = {
                                    Text(
                                        when {
                                            xposedStatus.isServiceBound && xposedStatus.scopedPackages.isNotEmpty() ->
                                                stringResource(R.string.ca_safe_sync_ready, xposedStatus.scopedPackages.size)
                                            xposedStatus.isServiceBound -> stringResource(R.string.ca_safe_sync_need_scope)
                                            else -> stringResource(R.string.ca_safe_sync_need_module)
                                        }
                                    )
                                },
                                modifier = Modifier.testTag("ca_sync_lsposed_button"),
                            )
                            SegmentedListItem(
                                index = 1,
                                count = 2,
                                onClick = { viewModel.openLSPosedManager() },
                                leadingContent = { Icon(Icons.AutoMirrored.Outlined.Launch, contentDescription = null) },
                                headline = { Text(stringResource(R.string.setup_action_open_lsposed)) },
                                supportingContent = {
                                    val scopedPart = stringResource(
                                        R.string.label_scoped_count,
                                        xposedStatus.scopedPackages.size,
                                    )
                                    Text(
                                        if (xposedStatus.isServiceBound) {
                                            "${xposedStatus.frameworkName} • $scopedPart"
                                        } else {
                                            stringResource(R.string.status_lsposed_inactive)
                                        }
                                    )
                                },
                            )
                        }
                    }

                    item(key = "ca_apex_header") {
                        SectionHeader(
                            title = stringResource(R.string.ca_section_apex_fallback),
                            modifier = Modifier.widthIn(max = 720.dp),
                        )
                    }

                    item(key = "ca_apex_items") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 720.dp),
                            verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                        ) {
                            SegmentedListItem(
                                index = 0,
                                count = 4,
                                onClick = { viewModel.installSystemCa(prefs.bootCaScriptEnabled) },
                                leadingContent = { Icon(Icons.Outlined.VerifiedUser, contentDescription = null) },
                                headline = { Text(stringResource(R.string.ca_install_apex)) },
                                supportingContent = {
                                    Text(
                                        if (caStatus.isReadyForMitm) {
                                            stringResource(R.string.inspector_ca_verified, caStatus.hashFilename)
                                        } else {
                                            stringResource(R.string.ca_apex_fallback_note)
                                        }
                                    )
                                },
                                modifier = Modifier.testTag("inspector_mount_ca_button"),
                            )
                            SegmentedListItem(
                                index = 1,
                                count = 4,
                                onClick = {
                                    scope.launch {
                                        val pem = viewModel.getCaCertPem()
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "application/x-pem-file"
                                            putExtra(Intent.EXTRA_SUBJECT, shareCaSubject)
                                            putExtra(Intent.EXTRA_TEXT, pem)
                                        }
                                        context.startActivity(Intent.createChooser(intent, shareCaChooserTitle))
                                    }
                                },
                                leadingContent = { Icon(Icons.Outlined.Share, contentDescription = null) },
                                headline = { Text(stringResource(R.string.setup_action_export_ca)) },
                            )
                            SegmentedListItem(
                                index = 2,
                                count = 4,
                                onClick = { viewModel.regenerateRootCa() },
                                leadingContent = { Icon(Icons.Outlined.Autorenew, contentDescription = null) },
                                headline = { Text(stringResource(R.string.ca_regenerate)) },
                            )
                            SegmentedListItem(
                                index = 3,
                                count = 4,
                                onClick = onOpenFullDiagnostics,
                                leadingContent = { Icon(Icons.Outlined.Security, contentDescription = null) },
                                headline = { Text(stringResource(R.string.setup_title)) },
                                supportingContent = { Text(stringResource(R.string.setup_subtitle)) },
                            )
                        }
                    }
                }
            }
        }
        }
    }

    pendingExportFormat?.let { fmt ->
        SensitiveExportWarningDialog(
            format = fmt,
            onConfirm = {
                pendingExportFormat = null
                viewModel.exportCaptures(context, fmt)
            },
            onDismiss = { pendingExportFormat = null },
        )
    }

    pendingGuide?.let { guide ->
        FeatureGuideSheet(
            guideId = guide,
            onDismiss = { pendingGuide = null },
            onConfirm = {
                viewModel.markGuideSeen(guide)
                pendingGuide = null
                when (guide) {
                    FeatureGuideId.LIVE_PCAP -> viewModel.setPcapCaptureEnabled(true)
                    FeatureGuideId.GLOBAL_CAPTURE -> viewModel.toggleGlobalCaptureAll(true)
                    else -> Unit
                }
            },
        )
    }
}
