package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.DeleteOutline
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
import com.example.data.local.DomainRuleEntity
import com.example.data.local.RewriteRuleEntity
import com.example.data.prefs.FeatureGuideId
import com.example.root.RootStatus
import com.example.ui.common.BigEyeFlexibleTopBar
import com.example.ui.common.ExpressiveShapeKind
import com.example.ui.common.FeatureGuideSheet
import com.example.ui.common.InlineEmptyMessage
import com.example.ui.common.SectionHeader
import com.example.ui.common.SegmentedGap
import com.example.ui.common.SegmentedListItem
import com.example.ui.common.ShapedIcon
import com.example.ui.common.animatedRow
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.viewmodel.RulesAndSetupUiState
import com.example.ui.viewmodel.RulesAndSetupViewModel

private val RULE_ACTIONS = listOf(
    "REWRITE_REQ_HEADER",
    "REWRITE_RES_HEADER",
    "REPLACE_REQ_BODY",
    "REPLACE_RES_BODY",
    "MIRROR_HOST",
    "BREAKPOINT",
    "BLOCK_DOMAIN",
)

@Composable
internal fun friendlyRuleActionLabel(actionType: String): String = when (actionType) {
    "REWRITE_REQ_HEADER" -> stringResource(R.string.rules_action_rewrite_req_header)
    "REWRITE_RES_HEADER" -> stringResource(R.string.rules_action_rewrite_res_header)
    "REPLACE_REQ_BODY" -> stringResource(R.string.rules_action_replace_req_body)
    "REPLACE_RES_BODY" -> stringResource(R.string.rules_action_replace_res_body)
    "MIRROR_HOST" -> stringResource(R.string.rules_action_mirror_host)
    "BREAKPOINT" -> stringResource(R.string.rules_action_breakpoint)
    "BLOCK_DOMAIN" -> stringResource(R.string.rules_action_block_domain)
    else -> actionType
}

@Composable
fun RulesAndSetupScreen(
    viewModel: RulesAndSetupViewModel,
    onOpenSetup: () -> Unit,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    RulesAndSetupContent(
        state = state,
        onSaveRule = viewModel::saveRule,
        onToggleRule = viewModel::toggleRule,
        onDeleteRule = viewModel::deleteRule,
        onDeleteDomainRule = viewModel::deleteDomainRule,
        onMarkGuideSeen = viewModel::markGuideSeen,
        onOpenSetup = onOpenSetup,
        onBack = onBack,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RulesAndSetupContent(
    state: RulesAndSetupUiState,
    onSaveRule: (RewriteRuleEntity) -> Unit,
    onToggleRule: (Long, Boolean) -> Unit,
    onDeleteRule: (Long) -> Unit,
    onDeleteDomainRule: (Long) -> Unit,
    onMarkGuideSeen: (FeatureGuideId) -> Unit = {},
    onOpenSetup: () -> Unit,
    onBack: () -> Unit,
) {
    val rules = state.rules
    val domainRules = state.domainRules
    val appNamesByUid = state.appNamesByUid
    val rootStatus = state.rootStatus
    val caStatus = state.caStatus

    var showAddDialog by remember { mutableStateOf(false) }
    var showRulesGuide by remember { mutableStateOf(false) }
    var openDialogAfterGuide by remember { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    val requestNewRule: () -> Unit = {
        if (!state.prefs.hasSeenGuide(FeatureGuideId.RULES_AND_BREAKPOINTS)) {
            openDialogAfterGuide = true
            showRulesGuide = true
        } else {
            showAddDialog = true
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            BigEyeFlexibleTopBar(
                title = { Text(stringResource(R.string.rules_title)) },
                subtitle = stringResource(R.string.rules_subtitle_counts, rules.count { it.enabled }, domainRules.size),
                compact = true,
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("rules_back_button")) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            openDialogAfterGuide = false
                            showRulesGuide = true
                        },
                        modifier = Modifier.testTag("rules_help_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
                            contentDescription = stringResource(R.string.cd_help),
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = requestNewRule,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("fab_add_rule"),
            ) {
                Icon(Icons.Outlined.Add, contentDescription = stringResource(R.string.cd_add_rule))
            }
        },
    ) { padding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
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
                            .weight(0.46f)
                            .fillMaxHeight(),
                        contentPadding = PaddingValues(top = 6.dp, bottom = 96.dp),
                        verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                    ) {
                        if (rootStatus == RootStatus.DENIED) {
                            item(key = "setup_link") {
                                RulesSetupSummaryRow(
                                    rootStatus = rootStatus,
                                    caReady = caStatus.isReadyForMitm,
                                    onOpenSetup = onOpenSetup,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 8.dp),
                                )
                            }
                        }
                        item(key = "domain_rules_header") {
                            SectionHeader(
                                title = stringResource(R.string.section_domain_blocks),
                                trailing = "${domainRules.size}",
                            )
                        }
                        if (domainRules.isEmpty()) {
                            item(key = "empty_domain_rules") {
                                InlineEmptyMessage(
                                    title = stringResource(R.string.rules_select_hint_title),
                                    body = stringResource(R.string.rules_select_hint_body),
                                    icon = Icons.Outlined.Block,
                                )
                            }
                        } else {
                            itemsIndexed(domainRules, key = { _, dr -> "dr_${dr.id}" }) { idx, dr ->
                                DomainRuleItem(
                                    idx = idx,
                                    count = domainRules.size,
                                    rule = dr,
                                    appNamesByUid = appNamesByUid,
                                    onDelete = { onDeleteDomainRule(dr.id) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .animatedRow(this),
                                )
                            }
                        }
                    }

                    LazyColumn(
                        modifier = Modifier
                            .weight(0.54f)
                            .fillMaxHeight(),
                        contentPadding = PaddingValues(top = 6.dp, bottom = 96.dp),
                        verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                    ) {
                        item(key = "rules_header") {
                            SectionHeader(
                                title = stringResource(R.string.section_rewrite_rules),
                                trailing = "${rules.size}",
                            )
                        }
                        if (rules.isEmpty()) {
                            item(key = "empty_rules") {
                                InlineEmptyMessage(
                                    title = stringResource(R.string.rules_title),
                                    body = stringResource(R.string.empty_rules),
                                    icon = Icons.Outlined.Tune,
                                    actionLabel = stringResource(R.string.action_new_rule),
                                    onAction = requestNewRule,
                                )
                            }
                        } else {
                            itemsIndexed(rules, key = { _, r -> "rule_${r.id}" }) { idx, rule ->
                                RewriteRuleItem(
                                    idx = idx,
                                    count = rules.size,
                                    rule = rule,
                                    onToggle = { onToggleRule(rule.id, it) },
                                    onDelete = { onDeleteRule(rule.id) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .animatedRow(this),
                                )
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (rootStatus == RootStatus.DENIED) {
                        item(key = "setup_link") {
                            RulesSetupSummaryRow(
                                rootStatus = rootStatus,
                                caReady = caStatus.isReadyForMitm,
                                onOpenSetup = onOpenSetup,
                                modifier = Modifier
                                    .widthIn(max = 720.dp)
                                    .padding(bottom = 8.dp),
                            )
                        }
                    }

                    if (domainRules.isNotEmpty()) {
                        item(key = "domain_rules_header") {
                            SectionHeader(
                                title = stringResource(R.string.section_domain_blocks),
                                trailing = "${domainRules.size}",
                                modifier = Modifier.widthIn(max = 720.dp),
                            )
                        }

                        itemsIndexed(domainRules, key = { _, dr -> "dr_${dr.id}" }) { idx, dr ->
                            DomainRuleItem(
                                idx = idx,
                                count = domainRules.size,
                                rule = dr,
                                appNamesByUid = appNamesByUid,
                                onDelete = { onDeleteDomainRule(dr.id) },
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
                                .padding(top = if (domainRules.isNotEmpty() || rootStatus == RootStatus.DENIED) 8.dp else 0.dp),
                        )
                    }

                    if (rules.isEmpty()) {
                        item(key = "empty_rules") {
                            InlineEmptyMessage(
                                title = stringResource(R.string.rules_title),
                                body = stringResource(R.string.empty_rules),
                                icon = Icons.Outlined.Tune,
                                actionLabel = stringResource(R.string.action_new_rule),
                                onAction = requestNewRule,
                                modifier = Modifier.widthIn(max = 720.dp),
                            )
                        }
                    } else {
                        itemsIndexed(rules, key = { _, r -> "rule_${r.id}" }) { idx, rule ->
                            RewriteRuleItem(
                                idx = idx,
                                count = rules.size,
                                rule = rule,
                                onToggle = { onToggleRule(rule.id, it) },
                                onDelete = { onDeleteRule(rule.id) },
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

    if (showRulesGuide) {
        FeatureGuideSheet(
            guideId = FeatureGuideId.RULES_AND_BREAKPOINTS,
            onDismiss = {
                showRulesGuide = false
                openDialogAfterGuide = false
            },
            onConfirm = {
                onMarkGuideSeen(FeatureGuideId.RULES_AND_BREAKPOINTS)
                showRulesGuide = false
                if (openDialogAfterGuide) {
                    openDialogAfterGuide = false
                    showAddDialog = true
                }
            },
        )
    }

    if (showAddDialog) {
        AddRuleDialog(
            onDismiss = { showAddDialog = false },
            onSave = { rule ->
                onSaveRule(rule)
                showAddDialog = false
            },
        )
    }
}

@Composable
private fun RulesSetupSummaryRow(
    rootStatus: RootStatus,
    caReady: Boolean,
    onOpenSetup: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SegmentedListItem(
        index = 0,
        count = 1,
        onClick = onOpenSetup,
        headline = { Text(stringResource(R.string.setup_title)) },
        leadingContent = {
            ShapedIcon(
                icon = Icons.Outlined.Security,
                shapeKind = ExpressiveShapeKind.COOKIE_9,
            )
        },
        supportingContent = {
            val rootLabel = if (rootStatus == RootStatus.GRANTED) {
                stringResource(R.string.status_root_granted)
            } else {
                stringResource(R.string.status_root_needed)
            }
            val caLabel = if (caReady) {
                stringResource(R.string.status_ca_installed)
            } else {
                stringResource(R.string.status_chip_off)
            }
            Text("$rootLabel • CA: $caLabel")
        },
        modifier = modifier.testTag("rules_open_setup_row"),
    )
}

@Composable
private fun DomainRuleItem(
    idx: Int,
    count: Int,
    rule: DomainRuleEntity,
    appNamesByUid: Map<Int, String>,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SegmentedListItem(
        index = idx,
        count = count,
        headline = { Text(rule.domain, style = MonoCodeStyle) },
        leadingContent = {
            ShapedIcon(
                icon = Icons.Outlined.Block,
                shapeKind = ExpressiveShapeKind.CLOVER_4,
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            )
        },
        supportingContent = {
            val appLabel = appNamesByUid[rule.uid] ?: "UID ${rule.uid}"
            Text(stringResource(R.string.rules_domain_method_summary, appLabel))
        },
        trailingContent = {
            IconButton(
                onClick = onDelete,
                modifier = Modifier.testTag("delete_domain_rule_${rule.id}"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = stringResource(R.string.action_unblock_domain),
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        },
        modifier = modifier,
    )
}

@Composable
private fun RewriteRuleItem(
    idx: Int,
    count: Int,
    rule: RewriteRuleEntity,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SegmentedListItem(
        index = idx,
        count = count,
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
                    text = "${friendlyRuleActionLabel(rule.actionType)} • ${rule.hostPattern}${if (rule.actionType == "BLOCK_DOMAIN") "" else rule.pathPattern}",
                    style = MonoCodeStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (rule.matchKey.isNotBlank() || rule.targetValue.isNotBlank()) {
                    val detail = when {
                        rule.matchKey.isNotBlank() && rule.targetValue.isNotBlank() -> "${rule.matchKey} -> ${rule.targetValue}"
                        rule.matchKey.isNotBlank() -> rule.matchKey
                        else -> rule.targetValue
                    }
                    Text(detail)
                }
            }
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(
                    checked = rule.enabled,
                    onCheckedChange = onToggle,
                )
                IconButton(
                    onClick = onDelete,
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
        modifier = modifier,
    )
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

    val selectedActionLabel = friendlyRuleActionLabel(actionType)
    val showPathField = actionType != "BLOCK_DOMAIN"
    val showMatchField = actionType != "BLOCK_DOMAIN" && actionType != "MIRROR_HOST"
    val showTargetField = actionType != "BLOCK_DOMAIN" && actionType != "BREAKPOINT"

    val matchFieldLabel = when (actionType) {
        "REWRITE_REQ_HEADER", "REWRITE_RES_HEADER" -> stringResource(R.string.rules_field_header_name)
        "REPLACE_REQ_BODY", "REPLACE_RES_BODY" -> stringResource(R.string.rules_field_find_text)
        "BREAKPOINT" -> stringResource(R.string.rules_field_breakpoint_phase)
        else -> stringResource(R.string.rules_field_match)
    }
    val targetFieldLabel = when (actionType) {
        "REWRITE_REQ_HEADER", "REWRITE_RES_HEADER" -> stringResource(R.string.rules_field_header_value)
        "REPLACE_REQ_BODY", "REPLACE_RES_BODY" -> stringResource(R.string.rules_field_replace_text)
        "MIRROR_HOST" -> stringResource(R.string.rules_field_mirror_host)
        else -> stringResource(R.string.rules_field_target)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.action_new_rule)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.rules_field_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Box {
                    OutlinedButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("rule_action_selector"),
                    ) {
                        Text(selectedActionLabel)
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        RULE_ACTIONS.forEach { act ->
                            DropdownMenuItem(
                                text = { Text(friendlyRuleActionLabel(act)) },
                                onClick = {
                                    actionType = act
                                    if (act == "BREAKPOINT" && matchKey.isBlank()) {
                                        matchKey = "REQUEST"
                                    }
                                    menuExpanded = false
                                },
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = hostPattern,
                    onValueChange = { hostPattern = it },
                    label = { Text(stringResource(R.string.rules_field_host)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (showPathField) {
                    OutlinedTextField(
                        value = pathPattern,
                        onValueChange = { pathPattern = it },
                        label = { Text(stringResource(R.string.rules_field_path)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (showMatchField) {
                    OutlinedTextField(
                        value = matchKey,
                        onValueChange = { matchKey = it },
                        label = { Text(matchFieldLabel) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (showTargetField) {
                    OutlinedTextField(
                        value = targetValue,
                        onValueChange = { targetValue = it },
                        label = { Text(targetFieldLabel) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val normalizedMatch = when (actionType) {
                        "BLOCK_DOMAIN", "MIRROR_HOST" -> ""
                        "BREAKPOINT" -> matchKey.trim().ifBlank { "REQUEST" }
                        else -> matchKey.trim()
                    }
                    val normalizedTarget = if (showTargetField) targetValue else ""
                    val normalizedPath = if (showPathField) pathPattern.ifBlank { "*" } else "*"
                    onSave(
                        RewriteRuleEntity(
                            name = name.ifBlank { selectedActionLabel },
                            hostPattern = hostPattern.ifBlank { "*" },
                            pathPattern = normalizedPath,
                            actionType = actionType,
                            matchKey = normalizedMatch,
                            targetValue = normalizedTarget,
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
