package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.RewriteRuleEntity
import com.example.root.RootStatus
import com.example.ui.common.BigEyeFlexibleTopBar
import com.example.ui.common.ExpressiveShapeKind
import com.example.ui.common.InlineEmptyMessage
import com.example.ui.common.SectionHeader
import com.example.ui.common.SegmentedGap
import com.example.ui.common.SegmentedListItem
import com.example.ui.common.ShapedIcon
import com.example.ui.common.animatedRow
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.viewmodel.BigEyeViewModel

private val RULE_ACTIONS = listOf(
    "REWRITE_REQ_HEADER",
    "REWRITE_RES_HEADER",
    "REPLACE_REQ_BODY",
    "REPLACE_RES_BODY",
    "MIRROR_HOST",
    "BREAKPOINT",
    "BLOCK_DOMAIN",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RulesAndSetupScreen(
    viewModel: BigEyeViewModel,
    onOpenSetup: () -> Unit,
    onBack: () -> Unit,
) {
    val rules by viewModel.rules.collectAsStateWithLifecycle()
    val domainRules by viewModel.domainRules.collectAsStateWithLifecycle()
    val installedApps by viewModel.installedApps.collectAsStateWithLifecycle()
    val rootStatus by viewModel.rootStatus.collectAsStateWithLifecycle()
    val caStatus by viewModel.caStatus.collectAsStateWithLifecycle()
    val xposedStatus by viewModel.xposedStatus.collectAsStateWithLifecycle()

    var showAddDialog by remember { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val appNamesByUid = remember(installedApps) { installedApps.associate { it.uid to it.appName } }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            BigEyeFlexibleTopBar(
                title = { Text(stringResource(R.string.rules_title)) },
                subtitle = "${rules.count { it.enabled }} active • ${domainRules.size} domain blocks",
                compact = true,
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("rules_back_button")) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                modifier = Modifier.testTag("fab_add_rule"),
            ) {
                Icon(Icons.Outlined.Add, contentDescription = stringResource(R.string.cd_add_rule))
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(SegmentedGap),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item(key = "env_header") {
                SectionHeader(
                    title = stringResource(R.string.section_environment_settings),
                    modifier = Modifier.widthIn(max = 720.dp),
                )
            }

            item(key = "env_rows") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 720.dp)
                        .padding(bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                ) {
                    SegmentedListItem(
                        index = 0,
                        count = 2,
                        onClick = onOpenSetup,
                        headline = { Text(stringResource(R.string.setup_title)) },
                        leadingContent = {
                            ShapedIcon(
                                icon = Icons.Outlined.Security,
                                shapeKind = ExpressiveShapeKind.COOKIE_9,
                            )
                        },
                        supportingContent = {
                            val rootLabel = if (rootStatus == RootStatus.GRANTED) "Root Active" else "Root Needed"
                            val caLabel = if (caStatus.isReadyForMitm) "CA Verified" else "CA Optional"
                            Text("$rootLabel • $caLabel")
                        },
                        modifier = Modifier.testTag("rules_open_setup_row"),
                    )

                    SegmentedListItem(
                        index = 1,
                        count = 2,
                        onClick = onOpenSetup,
                        headline = { Text(stringResource(R.string.section_lsposed_status)) },
                        leadingContent = {
                            ShapedIcon(
                                icon = Icons.Outlined.Extension,
                                shapeKind = ExpressiveShapeKind.GEM,
                            )
                        },
                        supportingContent = {
                            Text(
                                if (xposedStatus.isServiceBound) {
                                    "${xposedStatus.frameworkName} • ${xposedStatus.scopedPackages.size} scoped apps"
                                } else {
                                    stringResource(R.string.status_lsposed_inactive)
                                }
                            )
                        },
                    )
                }
            }

            if (domainRules.isNotEmpty()) {
                item(key = "domain_rules_header") {
                    SectionHeader(
                        title = "Per-App Domain Blocks",
                        trailing = "${domainRules.size}",
                        modifier = Modifier.widthIn(max = 720.dp),
                    )
                }

                itemsIndexed(domainRules, key = { _, dr -> "dr_${dr.id}" }) { idx, dr ->
                    SegmentedListItem(
                        index = idx,
                        count = domainRules.size,
                        headline = { Text(dr.domain, style = MonoCodeStyle) },
                        leadingContent = {
                            ShapedIcon(
                                icon = Icons.Outlined.Block,
                                shapeKind = ExpressiveShapeKind.CLOVER_4,
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        },
                        supportingContent = {
                            val appLabel = appNamesByUid[dr.uid] ?: "UID ${dr.uid}"
                            val ips = dr.resolvedIpsCsv.ifBlank { "DNS NXDOMAIN" }
                            Text("$appLabel • $ips")
                        },
                        trailingContent = {
                            IconButton(
                                onClick = { viewModel.deleteDomainRule(dr.id) },
                                modifier = Modifier.testTag("delete_domain_rule_${dr.id}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = stringResource(R.string.action_unblock_domain),
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            }
                        },
                        modifier = Modifier
                            .widthIn(max = 720.dp)
                            .animatedRow(this),
                    )
                }
            }

            item(key = "rules_header") {
                SectionHeader(
                    title = stringResource(R.string.section_rewrite_rules),
                    trailing = "${rules.size}",
                    modifier = Modifier
                        .widthIn(max = 720.dp)
                        .padding(top = 8.dp),
                )
            }

            if (rules.isEmpty()) {
                item(key = "empty_rules") {
                    InlineEmptyMessage(
                        title = "No Intercept Rules",
                        body = stringResource(R.string.empty_rules),
                        icon = Icons.Outlined.Tune,
                        actionLabel = stringResource(R.string.action_new_rule),
                        onAction = { showAddDialog = true },
                        modifier = Modifier.widthIn(max = 720.dp),
                    )
                }
            } else {
                itemsIndexed(rules, key = { _, r -> "rule_${r.id}" }) { idx, rule ->
                    SegmentedListItem(
                        index = idx,
                        count = rules.size,
                        headline = { Text(rule.name) },
                        leadingContent = {
                            ShapedIcon(
                                icon = Icons.Outlined.Tune,
                                shapeKind = ExpressiveShapeKind.COOKIE_4,
                            )
                        },
                        supportingContent = {
                            Column {
                                Text(
                                    text = "${rule.actionType} • ${rule.hostPattern}${rule.pathPattern}",
                                    style = MonoCodeStyle,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                if (rule.matchKey.isNotBlank() || rule.targetValue.isNotBlank()) {
                                    Text("${rule.matchKey} -> ${rule.targetValue}")
                                }
                            }
                        },
                        trailingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Switch(
                                    checked = rule.enabled,
                                    onCheckedChange = { viewModel.toggleRule(rule.id, it) },
                                )
                                IconButton(
                                    onClick = { viewModel.deleteRule(rule.id) },
                                    modifier = Modifier.testTag("delete_rule_${rule.id}"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = stringResource(R.string.delete),
                                        tint = MaterialTheme.colorScheme.error,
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
        }
    }

    if (showAddDialog) {
        AddRuleDialog(
            onDismiss = { showAddDialog = false },
            onSave = { rule ->
                viewModel.saveRule(rule)
                showAddDialog = false
            },
        )
    }
}

@Composable
private fun AddRuleDialog(
    onDismiss: () -> Unit,
    onSave: (RewriteRuleEntity) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var hostPattern by remember { mutableStateOf("*") }
    var pathPattern by remember { mutableStateOf("*") }
    var actionType by remember { mutableStateOf(RULE_ACTIONS.first()) }
    var matchKey by remember { mutableStateOf("") }
    var targetValue by remember { mutableStateOf("") }
    var menuExpanded by remember { mutableStateOf(false) }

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
                        onClick = { menuExpanded = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(actionType)
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        RULE_ACTIONS.forEach { act ->
                            DropdownMenuItem(
                                text = { Text(act) },
                                onClick = { actionType = act; menuExpanded = false },
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = hostPattern,
                    onValueChange = { hostPattern = it },
                    label = { Text("Host Pattern (e.g. *.api.example.com)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = pathPattern,
                    onValueChange = { pathPattern = it },
                    label = { Text("Path Pattern (e.g. /v1/*)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = matchKey,
                    onValueChange = { matchKey = it },
                    label = { Text("Header / Find Text / REQUEST|RESPONSE") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = targetValue,
                    onValueChange = { targetValue = it },
                    label = { Text("New Value / Mirror Host") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        RewriteRuleEntity(
                            name = name.ifBlank { actionType },
                            hostPattern = hostPattern.ifBlank { "*" },
                            pathPattern = pathPattern.ifBlank { "*" },
                            actionType = actionType,
                            matchKey = matchKey.trim(),
                            targetValue = targetValue,
                            enabled = true,
                        )
                    )
                },
                modifier = Modifier.testTag("save_rule_confirm_button"),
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
