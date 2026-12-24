package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Launch
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Http
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.RewriteRuleEntity
import com.example.root.RootStatus
import com.example.ui.common.AppIconAvatar
import com.example.ui.common.BigEyeTopSearchHeader
import com.example.ui.common.ExpressiveShapeKind
import com.example.ui.common.InlineEmptyMessage
import com.example.ui.common.SectionHeader
import com.example.ui.common.SegmentedGap
import com.example.ui.common.SegmentedListItem
import com.example.ui.common.SegmentedSwitchRow
import com.example.ui.common.ShapedIcon
import com.example.ui.common.SmallBadge
import com.example.ui.common.animatedRow
import com.example.ui.common.buildHarJson
import com.example.ui.common.formatBytes
import com.example.ui.common.formatTimestamp
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.viewmodel.BigEyeViewModel
import com.example.ui.viewmodel.FlowFilterChip
import com.example.ui.viewmodel.InspectorSubTab
import kotlinx.coroutines.launch

private val INSPECTOR_RULE_ACTIONS = listOf(
    "REWRITE_REQ_HEADER",
    "REWRITE_RES_HEADER",
    "REPLACE_REQ_BODY",
    "REPLACE_RES_BODY",
    "MIRROR_HOST",
    "BREAKPOINT",
)

/**
 * Dedicated Reqable-style HTTPS / WebSocket Inspector page.
 * Houses all MITM controls, live decrypted flows, rewrite/breakpoint rules,
 * System CA management, and LSPosed SSL unpinning in one separate workspace.
 */
@Composable
fun InspectorScreen(
    viewModel: BigEyeViewModel,
    onOpenFlow: (Long) -> Unit,
    onOpenAppDetail: (Int) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenFullDiagnostics: () -> Unit,
) {
    val subTab by viewModel.inspectorSubTab.collectAsStateWithLifecycle()
    val flows by viewModel.filteredFlows.collectAsStateWithLifecycle()
    val rules by viewModel.rules.collectAsStateWithLifecycle()
    val policies by viewModel.policies.collectAsStateWithLifecycle()
    val installedApps by viewModel.installedApps.collectAsStateWithLifecycle()
    val searchQuery by viewModel.flowSearchQuery.collectAsStateWithLifecycle()
    val flowChip by viewModel.flowFilterChip.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val rootStatus by viewModel.rootStatus.collectAsStateWithLifecycle()
    val daemonState by viewModel.daemonState.collectAsStateWithLifecycle()
    val caStatus by viewModel.caStatus.collectAsStateWithLifecycle()
    val xposedStatus by viewModel.xposedStatus.collectAsStateWithLifecycle()

    val safeLsposedReady = xposedStatus.isServiceBound &&
        xposedStatus.caSyncedToLsposed &&
        xposedStatus.scopedPackages.isNotEmpty()
    val caReady = caStatus.isReadyForMitm || safeLsposedReady

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showTargetPicker by remember { mutableStateOf(false) }
    var showAddRuleDialog by remember { mutableStateOf(false) }

    val inspectedPolicies = remember(policies) { policies.filter { it.inspectHttps } }
    val filteredRules = remember(rules, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) rules
        else rules.filter {
            it.name.contains(q, ignoreCase = true) ||
                it.hostPattern.contains(q, ignoreCase = true) ||
                it.actionType.contains(q, ignoreCase = true)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        BigEyeTopSearchHeader(
            query = searchQuery,
            onQueryChange = viewModel::setFlowSearchQuery,
            placeholder = stringResource(R.string.inspector_search_hint),
            testTag = "inspector_search_input",
            onOpenSettings = onOpenSettings,
            settingsBadge = rootStatus == RootStatus.DENIED,
            extraActions = {
                if (subTab == InspectorSubTab.FLOWS && flows.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            val har = buildHarJson(flows.take(100))
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "application/json"
                                putExtra(Intent.EXTRA_SUBJECT, "BigEye Capture HAR")
                                putExtra(Intent.EXTRA_TEXT, har)
                            }
                            context.startActivity(Intent.createChooser(shareIntent, "Export HAR"))
                        },
                        modifier = Modifier.testTag("export_har_button"),
                    ) {
                        Icon(Icons.Outlined.Share, contentDescription = stringResource(R.string.action_export_har))
                    }
                    IconButton(
                        onClick = { viewModel.clearCapturedData() },
                        modifier = Modifier.testTag("clear_flows_button"),
                    ) {
                        Icon(Icons.Outlined.DeleteSweep, contentDescription = stringResource(R.string.clear_flows_confirm))
                    }
                } else if (subTab == InspectorSubTab.RULES) {
                    IconButton(
                        onClick = { showAddRuleDialog = true },
                        modifier = Modifier.testTag("inspector_add_rule_button"),
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = stringResource(R.string.action_new_rule))
                    }
                }
            },
        )

        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Reqable Proxy + Target Apps control bar
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp)
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(
                    containerColor = if (daemonState.running && caReady) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Outlined.Http, contentDescription = null)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (daemonState.running) {
                                stringResource(R.string.inspector_proxy_online, prefs.proxyPort)
                            } else {
                                stringResource(R.string.inspector_proxy_offline)
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val caTxt = when {
                            safeLsposedReady -> "Safe CA (LSPosed)"
                            caStatus.isReadyForMitm -> "APEX CA Ready"
                            else -> "CA Setup Needed"
                        }
                        val scopeTxt = if (prefs.globalCaptureAll) "Global Capture" else "${inspectedPolicies.size} apps"
                        Text(
                            text = "$caTxt • $scopeTxt",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    OutlinedButton(
                        onClick = { showTargetPicker = true },
                        modifier = Modifier.testTag("inspector_pick_apps_button"),
                    ) {
                        Text(stringResource(R.string.inspector_pick_apps))
                    }
                    Button(
                        onClick = { viewModel.toggleRootEngine() },
                        colors = if (daemonState.running) {
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                            )
                        } else {
                            ButtonDefaults.buttonColors()
                        },
                        modifier = Modifier.testTag("inspector_toggle_engine_button"),
                    ) {
                        Icon(
                            imageVector = if (daemonState.running) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                            contentDescription = null,
                        )
                    }
                }
            }

            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 840.dp)
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                InspectorSubTab.entries.forEachIndexed { idx, tab ->
                    val labelRes = when (tab) {
                        InspectorSubTab.FLOWS -> R.string.inspector_tab_flows
                        InspectorSubTab.RULES -> R.string.inspector_tab_rules
                        InspectorSubTab.CA_SETUP -> R.string.inspector_tab_setup
                    }
                    SegmentedButton(
                        selected = subTab == tab,
                        onClick = { viewModel.setInspectorSubTab(tab) },
                        shape = SegmentedButtonDefaults.itemShape(idx, InspectorSubTab.entries.size),
                        modifier = Modifier.testTag("inspector_tab_${tab.name.lowercase()}"),
                    ) {
                        Text(stringResource(labelRes), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            when (subTab) {
                InspectorSubTab.FLOWS -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 840.dp)
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FlowFilterChip.entries.forEach { chip ->
                            val labelRes = when (chip) {
                                FlowFilterChip.ALL -> R.string.chip_all
                                FlowFilterChip.HTTPS -> R.string.chip_https
                                FlowFilterChip.WEBSOCKET -> R.string.chip_ws
                                FlowFilterChip.ERRORS -> R.string.chip_errors
                                FlowFilterChip.PINNING -> R.string.chip_pinned
                                FlowFilterChip.REWRITTEN -> R.string.chip_rewritten
                            }
                            FilterChip(
                                selected = flowChip == chip,
                                onClick = { viewModel.setFlowFilterChip(chip) },
                                label = { Text(stringResource(labelRes)) },
                                modifier = Modifier.testTag("chip_${chip.name.lowercase()}"),
                            )
                        }
                    }

                    if (flows.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            InlineEmptyMessage(
                                title = stringResource(R.string.empty_capture_title),
                                body = stringResource(R.string.empty_capture_body),
                                icon = Icons.Outlined.Http,
                                actionLabel = if (!caReady) {
                                    stringResource(R.string.action_setup_ca)
                                } else {
                                    stringResource(R.string.inspector_pick_apps)
                                },
                                onAction = {
                                    if (!caReady) {
                                        viewModel.setInspectorSubTab(InspectorSubTab.CA_SETUP)
                                    } else {
                                        showTargetPicker = true
                                    }
                                },
                                modifier = Modifier.widthIn(max = 840.dp),
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            itemsIndexed(flows, key = { _, f -> f.id }) { index, flow ->
                                SegmentedListItem(
                                    index = index,
                                    count = flows.size,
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
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            SmallBadge(
                                                text = if (flow.isWebSocket) "WS" else flow.method,
                                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                            )
                                            Text(
                                                text = flow.host + flow.path,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    },
                                    supportingContent = {
                                        val tags = buildList {
                                            add(flow.appName)
                                            add(flow.protocol)
                                            if (flow.isPinnedError) add("PINNING")
                                            if (flow.isRewritten) add("REWRITTEN")
                                            add(formatBytes(flow.bytesSent + flow.bytesReceived))
                                            add("${flow.durationMs}ms")
                                            add(formatTimestamp(flow.timestamp))
                                        }.joinToString(" • ")
                                        Text(tags, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    },
                                    trailingContent = {
                                        val codeColor = when {
                                            flow.isPinnedError || flow.statusCode >= 500 -> MaterialTheme.colorScheme.error
                                            flow.statusCode in 200..299 -> MaterialTheme.colorScheme.primary
                                            else -> MaterialTheme.colorScheme.tertiary
                                        }
                                        Text(
                                            text = if (flow.isPinnedError) "TLS!" else flow.statusCode.toString(),
                                            style = MonoCodeStyle,
                                            fontWeight = FontWeight.Bold,
                                            color = codeColor,
                                        )
                                    },
                                    modifier = Modifier
                                        .widthIn(max = 840.dp)
                                        .animatedRow(this)
                                        .testTag("flow_item_${flow.id}"),
                                )
                            }
                        }
                    }
                }

                InspectorSubTab.RULES -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        item(key = "rules_header") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .widthIn(max = 840.dp)
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                SectionHeader(
                                    title = stringResource(R.string.section_rewrite_rules),
                                    modifier = Modifier.weight(1f),
                                )
                                Button(
                                    onClick = { showAddRuleDialog = true },
                                    modifier = Modifier.testTag("add_rule_button"),
                                ) {
                                    Icon(Icons.Outlined.Add, contentDescription = null)
                                    Spacer(Modifier.padding(horizontal = 3.dp))
                                    Text(stringResource(R.string.action_new_rule))
                                }
                            }
                        }

                        if (filteredRules.isEmpty()) {
                            item(key = "empty_rules") {
                                InlineEmptyMessage(
                                    title = stringResource(R.string.rules_title),
                                    body = stringResource(R.string.empty_rules),
                                    icon = Icons.Outlined.Tune,
                                    actionLabel = stringResource(R.string.action_new_rule),
                                    onAction = { showAddRuleDialog = true },
                                    modifier = Modifier.widthIn(max = 840.dp),
                                )
                            }
                        } else {
                            itemsIndexed(filteredRules, key = { _, r -> r.id }) { idx, rule ->
                                SegmentedListItem(
                                    index = idx,
                                    count = filteredRules.size,
                                    headline = { Text(rule.name) },
                                    supportingContent = {
                                        Text("${rule.actionType} • ${rule.hostPattern}${rule.pathPattern}", style = MonoCodeStyle)
                                    },
                                    trailingContent = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Switch(
                                                checked = rule.enabled,
                                                onCheckedChange = { viewModel.toggleRule(rule.id, it) },
                                            )
                                            IconButton(onClick = { viewModel.deleteRule(rule.id) }) {
                                                Icon(Icons.Outlined.DeleteOutline, contentDescription = stringResource(R.string.delete))
                                            }
                                        }
                                    },
                                    modifier = Modifier
                                        .widthIn(max = 840.dp)
                                        .animatedRow(this)
                                        .testTag("rule_item_${rule.id}"),
                                )
                            }
                        }
                    }
                }

                InspectorSubTab.CA_SETUP -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        item(key = "scope_controls") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .widthIn(max = 840.dp)
                                    .padding(bottom = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                            ) {
                                SectionHeader(title = stringResource(R.string.inspector_target_apps))
                                SegmentedSwitchRow(
                                    title = stringResource(R.string.global_capture_label),
                                    summary = stringResource(R.string.global_capture_summary),
                                    checked = prefs.globalCaptureAll,
                                    onCheckedChange = viewModel::toggleGlobalCaptureAll,
                                    leadingContent = {
                                        ShapedIcon(icon = Icons.Outlined.Public, shapeKind = ExpressiveShapeKind.COOKIE_9)
                                    },
                                    index = 0,
                                    count = 2,
                                    modifier = Modifier.testTag("global_capture_switch"),
                                )
                                SegmentedListItem(
                                    index = 1,
                                    count = 2,
                                    onClick = { showTargetPicker = true },
                                    leadingContent = {
                                        ShapedIcon(icon = Icons.Outlined.LockOpen, shapeKind = ExpressiveShapeKind.CLOVER_4)
                                    },
                                    headline = { Text("${inspectedPolicies.size} apps opted into HTTPS inspection") },
                                    supportingContent = {
                                        if (inspectedPolicies.isEmpty()) {
                                            Text(stringResource(R.string.inspector_no_targets))
                                        } else {
                                            Text(
                                                inspectedPolicies.joinToString(", ") { it.packageName },
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    },
                                    modifier = Modifier.testTag("inspector_targets_row"),
                                )
                            }
                        }

                        item(key = "safe_lsposed_ca") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .widthIn(max = 840.dp)
                                    .padding(bottom = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                            ) {
                                SectionHeader(
                                    title = stringResource(R.string.ca_section_safe_lsposed),
                                    trailing = stringResource(R.string.ca_safe_lsposed_badge),
                                )
                                SegmentedListItem(
                                    index = 0,
                                    count = 5,
                                    onClick = { viewModel.syncCaToLsposed() },
                                    leadingContent = {
                                        ShapedIcon(
                                            icon = Icons.Outlined.VerifiedUser,
                                            shapeKind = ExpressiveShapeKind.COOKIE_4,
                                            containerColor = if (safeLsposedReady) {
                                                MaterialTheme.colorScheme.primaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.secondaryContainer
                                            },
                                            contentColor = if (safeLsposedReady) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSecondaryContainer
                                            },
                                        )
                                    },
                                    headline = { Text(stringResource(R.string.ca_safe_sync_title)) },
                                    supportingContent = {
                                        val msg = when {
                                            safeLsposedReady -> stringResource(
                                                R.string.ca_safe_sync_ready,
                                                xposedStatus.scopedPackages.size,
                                            )
                                            xposedStatus.isServiceBound && xposedStatus.caSyncedToLsposed ->
                                                stringResource(R.string.ca_safe_sync_need_scope)
                                            else -> stringResource(R.string.ca_safe_sync_need_module)
                                        }
                                        Text(msg, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    },
                                    trailingContent = {
                                        if (safeLsposedReady) {
                                            Icon(
                                                imageVector = Icons.Filled.CheckCircle,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    },
                                    modifier = Modifier.testTag("sync_lsposed_ca_button"),
                                )
                                SegmentedListItem(
                                    index = 1,
                                    count = 5,
                                    onClick = { viewModel.openLSPosedManager() },
                                    leadingContent = {
                                        ShapedIcon(icon = Icons.Outlined.Extension, shapeKind = ExpressiveShapeKind.GEM)
                                    },
                                    headline = {
                                        Text(
                                            if (xposedStatus.isServiceBound) {
                                                "${xposedStatus.frameworkName} ${xposedStatus.frameworkVersion}"
                                            } else {
                                                stringResource(R.string.setup_action_open_lsposed)
                                            }
                                        )
                                    },
                                    supportingContent = {
                                        val pkgs = xposedStatus.scopedPackages
                                        Text(
                                            if (pkgs.isNotEmpty()) "${pkgs.size} scoped: ${pkgs.joinToString(", ")}"
                                            else stringResource(R.string.lsposed_no_scope),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    trailingContent = {
                                        Icon(Icons.AutoMirrored.Outlined.Launch, contentDescription = null)
                                    },
                                    modifier = Modifier.testTag("open_lsposed_button"),
                                )
                                SegmentedListItem(
                                    index = 2,
                                    count = 5,
                                    onClick = { viewModel.syncCaToLsposed() },
                                    leadingContent = { Icon(Icons.Outlined.Security, contentDescription = null) },
                                    headline = { Text(stringResource(R.string.ca_identity_title)) },
                                    supportingContent = {
                                        val hashPart = caStatus.hashFilename.ifBlank { "bigeye_ca.crt" }
                                        val fpPart = caStatus.caSha256Fingerprint.ifBlank { "Pending" }
                                        Text(
                                            "CN=BigEye Root CA • $hashPart • SHA256 $fpPart",
                                            style = MonoCodeStyle,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    modifier = Modifier.testTag("ca_identity_row"),
                                )
                                SegmentedListItem(
                                    index = 3,
                                    count = 5,
                                    onClick = { viewModel.regenerateRootCa() },
                                    leadingContent = { Icon(Icons.Outlined.Autorenew, contentDescription = null) },
                                    headline = { Text(stringResource(R.string.ca_regenerate)) },
                                    supportingContent = { Text("Rotate CA keys & auto-sync new PEM to LSPosed") },
                                    modifier = Modifier.testTag("regenerate_ca_button"),
                                )
                                SegmentedListItem(
                                    index = 4,
                                    count = 5,
                                    onClick = {
                                        scope.launch {
                                            val pem = viewModel.getCaCertPem()
                                            val share = Intent(Intent.ACTION_SEND).apply {
                                                type = "application/x-pem-file"
                                                putExtra(Intent.EXTRA_SUBJECT, "BigEye Root CA.pem")
                                                putExtra(Intent.EXTRA_TEXT, pem)
                                            }
                                            context.startActivity(Intent.createChooser(share, "Share BigEye Root CA"))
                                        }
                                    },
                                    leadingContent = { Icon(Icons.Outlined.Share, contentDescription = null) },
                                    headline = { Text(stringResource(R.string.setup_action_export_ca)) },
                                    supportingContent = { Text("Export PEM for manual browser or user trust testing") },
                                    modifier = Modifier.testTag("export_ca_button"),
                                )
                            }
                        }

                        item(key = "apex_fallback_controls") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .widthIn(max = 840.dp),
                                verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                            ) {
                                SectionHeader(
                                    title = stringResource(R.string.ca_section_apex_fallback),
                                    trailing = if (caStatus.isReadyForMitm) "Mounted" else "Not Mounted",
                                )
                                Text(
                                    text = stringResource(R.string.ca_apex_fallback_note),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                                )
                                SegmentedListItem(
                                    index = 0,
                                    count = 4,
                                    onClick = { viewModel.installSystemCa(prefs.bootCaScriptEnabled) },
                                    leadingContent = { Icon(Icons.Outlined.VerifiedUser, contentDescription = null) },
                                    headline = { Text(stringResource(R.string.ca_install_apex)) },
                                    supportingContent = {
                                        val msg = when {
                                            caStatus.isReadyForMitm -> "Mounted in Conscrypt APEX (${caStatus.hashFilename})"
                                            caStatus.lastError != null -> caStatus.lastError!!
                                            else -> caStatus.lastMessage.ifBlank { "Temporary RAM tmpfs mount via nsenter (clears on reboot)" }
                                        }
                                        Text(msg, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    },
                                    trailingContent = {
                                        if (caStatus.isReadyForMitm) {
                                            Icon(
                                                imageVector = Icons.Filled.CheckCircle,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    },
                                    modifier = Modifier.testTag("install_ca_button"),
                                )
                                SegmentedListItem(
                                    index = 1,
                                    count = 4,
                                    onClick = { viewModel.removeSystemCa() },
                                    leadingContent = {
                                        Icon(
                                            Icons.Outlined.DeleteOutline,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                        )
                                    },
                                    headline = { Text(stringResource(R.string.ca_remove_apex)) },
                                    supportingContent = { Text("Cleanly unmount tmpfs CA from Zygote & remove boot script") },
                                    modifier = Modifier.testTag("remove_ca_button"),
                                )
                                SegmentedSwitchRow(
                                    title = stringResource(R.string.ca_boot_script),
                                    summary = stringResource(R.string.ca_boot_script_summary),
                                    checked = prefs.bootCaScriptEnabled,
                                    onCheckedChange = { enabled ->
                                        if (enabled) viewModel.installSystemCa(true) else viewModel.removeSystemCa()
                                    },
                                    leadingContent = { Icon(Icons.Outlined.Security, contentDescription = null) },
                                    index = 2,
                                    count = 4,
                                    modifier = Modifier.testTag("boot_ca_switch"),
                                )
                                SegmentedListItem(
                                    index = 3,
                                    count = 4,
                                    onClick = onOpenFullDiagnostics,
                                    leadingContent = { Icon(Icons.Outlined.Security, contentDescription = null) },
                                    headline = { Text("Full Kernel, CA & iptables Diagnostics") },
                                    supportingContent = { Text("Inspect live NAT REDIRECT rules, Zygote trust check, and daemon logs") },
                                    modifier = Modifier.testTag("inspector_open_setup_diag"),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showTargetPicker) {
        TargetAppsPickerDialog(
            apps = installedApps,
            policies = policies,
            onToggleInspect = { uid, pkg -> viewModel.toggleAppHttpsInspect(uid, pkg) },
            onOpenAppDetail = { uid ->
                showTargetPicker = false
                onOpenAppDetail(uid)
            },
            onDismiss = { showTargetPicker = false },
        )
    }

    if (showAddRuleDialog) {
        InspectorAddRuleDialog(
            onDismiss = { showAddRuleDialog = false },
            onSave = { rule ->
                viewModel.saveRule(rule)
                showAddRuleDialog = false
            },
        )
    }
}

@Composable
private fun TargetAppsPickerDialog(
    apps: List<com.example.data.InstalledAppInfo>,
    policies: List<com.example.data.local.AppInspectionPolicyEntity>,
    onToggleInspect: (Int, String) -> Unit,
    onOpenAppDetail: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val policyMap = remember(policies) { policies.associateBy { it.uid } }
    val filtered = remember(apps, policies, query) {
        val q = query.trim()
        apps.filter {
            (!it.isSystem || policyMap[it.uid]?.inspectHttps == true) &&
                (q.isEmpty() || it.appName.contains(q, ignoreCase = true) || it.packageName.contains(q, ignoreCase = true))
        }.sortedByDescending { policyMap[it.uid]?.inspectHttps == true }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.inspector_target_apps)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(stringResource(R.string.apps_search_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    itemsIndexed(filtered.take(80), key = { _, app -> app.uid }) { _, app ->
                        val checked = policyMap[app.uid]?.inspectHttps == true
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { onToggleInspect(app.uid, app.packageName) },
                            )
                            AppIconAvatar(
                                packageName = app.packageName,
                                appName = app.appName,
                                size = 28.dp,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(app.appName, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                Text(app.packageName, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(onClick = { onOpenAppDetail(app.uid) }) {
                                Text("Policy")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text(stringResource(R.string.save_changes))
            }
        },
    )
}

@Composable
private fun InspectorAddRuleDialog(
    onDismiss: () -> Unit,
    onSave: (RewriteRuleEntity) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var hostPattern by remember { mutableStateOf("*") }
    var pathPattern by remember { mutableStateOf("*") }
    var actionType by remember { mutableStateOf(INSPECTOR_RULE_ACTIONS.first()) }
    var targetKey by remember { mutableStateOf("") }
    var replacement by remember { mutableStateOf("") }
    var actionMenuOpen by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.action_new_rule)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Rule Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Box {
                    OutlinedButton(
                        onClick = { actionMenuOpen = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Action: $actionType")
                    }
                    DropdownMenu(
                        expanded = actionMenuOpen,
                        onDismissRequest = { actionMenuOpen = false },
                    ) {
                        INSPECTOR_RULE_ACTIONS.forEach { act ->
                            DropdownMenuItem(
                                text = { Text(act) },
                                onClick = {
                                    actionType = act
                                    actionMenuOpen = false
                                },
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = hostPattern,
                    onValueChange = { hostPattern = it },
                    label = { Text("Host pattern (e.g. *.example.com)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = pathPattern,
                    onValueChange = { pathPattern = it },
                    label = { Text("Path pattern (* for any)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (actionType != "BREAKPOINT") {
                    OutlinedTextField(
                        value = targetKey,
                        onValueChange = { targetKey = it },
                        label = {
                            Text(
                                when {
                                    actionType.contains("HEADER") -> "Header Name"
                                    actionType == "MIRROR_HOST" -> "Source Host (optional)"
                                    else -> "Find Text"
                                }
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = replacement,
                        onValueChange = { replacement = it },
                        label = {
                            Text(
                                if (actionType == "MIRROR_HOST") "Mirror URL (https://staging...)"
                                else "Replacement Value"
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        RewriteRuleEntity(
                            name = name.ifBlank { "$actionType $hostPattern" },
                            hostPattern = hostPattern.ifBlank { "*" },
                            pathPattern = pathPattern.ifBlank { "*" },
                            actionType = actionType,
                            matchKey = targetKey,
                            targetValue = replacement,
                            enabled = true,
                        )
                    )
                },
            ) {
                Text(stringResource(R.string.save_changes))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
