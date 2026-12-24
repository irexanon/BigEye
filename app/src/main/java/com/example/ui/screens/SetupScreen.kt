package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Launch
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Healing
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.prefs.FeatureGuideId
import com.example.root.RootStatus
import com.example.ui.common.AlertContainerShape
import com.example.ui.common.BigEyeFlexibleTopBar
import com.example.ui.common.ExpressiveShapeKind
import com.example.ui.common.FeatureGuideSheet
import com.example.ui.common.SectionHeader
import com.example.ui.common.SegmentedGap
import com.example.ui.common.SegmentedListItem
import com.example.ui.common.SegmentedSwitchRow
import com.example.ui.common.ShapedIcon
import com.example.ui.common.SmallBadge
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.viewmodel.RulesAndSetupUiState
import com.example.ui.viewmodel.RulesAndSetupViewModel
import kotlinx.coroutines.launch

private enum class HonestStatus {
    ON,
    OFF,
    UNSUPPORTED,
    FAILED,
}

@Composable
fun SetupScreen(
    viewModel: RulesAndSetupViewModel,
    onToggleRootEngine: () -> Unit,
    onRestoreNetworkPanic: () -> Unit,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val shareSubject = stringResource(R.string.ca_identity_title)
    val shareTitle = stringResource(R.string.share_ca_title)

    SetupContent(
        state = state,
        onBack = onBack,
        onRefreshDiagnostics = viewModel::refreshDiagnostics,
        onToggleRootEngine = onToggleRootEngine,
        onRestoreNetworkPanic = onRestoreNetworkPanic,
        onSyncCaToLsposed = viewModel::syncCaToLsposed,
        onInstallSystemCa = viewModel::installSystemCa,
        onOpenLsposed = { viewModel.openLSPosedManager() },
        onSetBootDaemonEnabled = viewModel::setBootDaemonEnabled,
        onShareCa = {
            scope.launch {
                val pem = viewModel.getCaCertPem()
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/x-pem-file"
                    putExtra(Intent.EXTRA_SUBJECT, shareSubject)
                    putExtra(Intent.EXTRA_TEXT, pem)
                }
                context.startActivity(Intent.createChooser(intent, shareTitle))
            }
        },
        onRegenerateRootCa = viewModel::regenerateRootCa,
        onRemoveSystemCa = viewModel::removeSystemCa,
        onDeleteRootCa = viewModel::deleteRootCa,
        onMarkGuideSeen = viewModel::markGuideSeen,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupContent(
    state: RulesAndSetupUiState,
    onBack: () -> Unit,
    onRefreshDiagnostics: () -> Unit,
    onToggleRootEngine: () -> Unit,
    onRestoreNetworkPanic: () -> Unit,
    onSyncCaToLsposed: () -> Unit,
    onInstallSystemCa: (Boolean) -> Unit,
    onOpenLsposed: () -> Unit,
    onSetBootDaemonEnabled: (Boolean) -> Unit,
    onShareCa: () -> Unit,
    onRegenerateRootCa: () -> Unit,
    onRemoveSystemCa: () -> Unit,
    onDeleteRootCa: () -> Unit,
    onMarkGuideSeen: (FeatureGuideId) -> Unit = {},
) {
    val rootStatus = state.rootStatus
    val caStatus = state.caStatus
    val xposedStatus = state.xposedStatus
    val daemonState = state.daemonState
    val prefs = state.prefs
    val diagnostics = state.diagnostics

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var showPanicConfirm by remember { mutableStateOf(false) }
    var showDeleteCaConfirm by remember { mutableStateOf(false) }
    var showBootGuide by remember { mutableStateOf(false) }

    val handleBootToggle: (Boolean) -> Unit = { enabled ->
        if (enabled && !prefs.hasSeenGuide(FeatureGuideId.BOOT_PERSISTENCE)) {
            showBootGuide = true
        } else {
            onSetBootDaemonEnabled(enabled)
        }
    }

    val safeLsposedReady = xposedStatus.isServiceBound &&
        xposedStatus.caSyncedToLsposed &&
        xposedStatus.scopedPackages.isNotEmpty()
    val caReady = caStatus.isReadyForMitm || safeLsposedReady

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            BigEyeFlexibleTopBar(
                title = { Text(stringResource(R.string.setup_title)) },
                subtitle = stringResource(R.string.setup_subtitle),
                compact = true,
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("setup_back_button")) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onRefreshDiagnostics,
                        modifier = Modifier.testTag("setup_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = stringResource(R.string.action_refresh_status),
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
            )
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
                            .weight(0.48f)
                            .fillMaxHeight(),
                        contentPadding = PaddingValues(top = 8.dp, bottom = 36.dp),
                        verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                    ) {
                        item(key = "panic_and_engine") {
                            SetupEngineAndPanicColumn(
                                daemonRunning = daemonState.running,
                                onToggleRootEngine = onToggleRootEngine,
                                onShowPanicConfirm = { showPanicConfirm = true },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        item(key = "steps_header") {
                            SectionHeader(title = stringResource(R.string.setup_section_steps))
                        }
                        item(key = "step_checklist") {
                            SetupChecklistColumn(
                                rootStatus = rootStatus,
                                daemonState = daemonState,
                                caStatus = caStatus,
                                xposedStatus = xposedStatus,
                                caReady = caReady,
                                safeLsposedReady = safeLsposedReady,
                                bootCaScriptEnabled = prefs.bootCaScriptEnabled,
                                onRefreshDiagnostics = onRefreshDiagnostics,
                                onToggleRootEngine = onToggleRootEngine,
                                onSyncCaToLsposed = onSyncCaToLsposed,
                                onInstallSystemCa = onInstallSystemCa,
                                onOpenLsposed = onOpenLsposed,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    LazyColumn(
                        modifier = Modifier
                            .weight(0.52f)
                            .fillMaxHeight(),
                        contentPadding = PaddingValues(top = 8.dp, bottom = 36.dp),
                        verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                    ) {
                        item(key = "ca_tools_header") {
                            SectionHeader(title = stringResource(R.string.setup_section_ca_tools))
                        }
                        item(key = "ca_tools_group") {
                            SetupCaToolsColumn(
                                prefs = prefs,
                                caStatus = caStatus,
                                onSetBootDaemonEnabled = handleBootToggle,
                                onInstallSystemCa = onInstallSystemCa,
                                onShareCa = onShareCa,
                                onRegenerateRootCa = onRegenerateRootCa,
                                onRemoveSystemCa = onRemoveSystemCa,
                                onShowDeleteCaConfirm = { showDeleteCaConfirm = true },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        item(key = "lsposed_header") {
                            SectionHeader(
                                title = stringResource(R.string.setup_section_lsposed_status),
                                trailing = "${xposedStatus.scopedPackages.size}",
                                modifier = Modifier.padding(top = 10.dp),
                            )
                        }
                        item(key = "lsposed_group") {
                            SetupLsposedColumn(
                                xposedStatus = xposedStatus,
                                onOpenLsposed = onOpenLsposed,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        item(key = "diag_header") {
                            SectionHeader(
                                title = stringResource(R.string.setup_section_diagnostics),
                                modifier = Modifier.padding(top = 10.dp),
                            )
                        }
                        item(key = "diag_row") {
                            SetupDiagnosticsCard(
                                diagnostics = diagnostics,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 36.dp),
                    verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    item(key = "panic_and_engine") {
                        SetupEngineAndPanicColumn(
                            daemonRunning = daemonState.running,
                            onToggleRootEngine = onToggleRootEngine,
                            onShowPanicConfirm = { showPanicConfirm = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 720.dp),
                        )
                    }

                    item(key = "steps_header") {
                        SectionHeader(
                            title = stringResource(R.string.setup_section_steps),
                            modifier = Modifier.widthIn(max = 720.dp),
                        )
                    }

                    item(key = "step_checklist") {
                        SetupChecklistColumn(
                            rootStatus = rootStatus,
                            daemonState = daemonState,
                            caStatus = caStatus,
                            xposedStatus = xposedStatus,
                            caReady = caReady,
                            safeLsposedReady = safeLsposedReady,
                            bootCaScriptEnabled = prefs.bootCaScriptEnabled,
                            onRefreshDiagnostics = onRefreshDiagnostics,
                            onToggleRootEngine = onToggleRootEngine,
                            onSyncCaToLsposed = onSyncCaToLsposed,
                            onInstallSystemCa = onInstallSystemCa,
                            onOpenLsposed = onOpenLsposed,
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 720.dp),
                        )
                    }

                    item(key = "ca_tools_header") {
                        SectionHeader(
                            title = stringResource(R.string.setup_section_ca_tools),
                            modifier = Modifier
                                .widthIn(max = 720.dp)
                                .padding(top = 10.dp),
                        )
                    }

                    item(key = "ca_tools_group") {
                        SetupCaToolsColumn(
                            prefs = prefs,
                            caStatus = caStatus,
                            onSetBootDaemonEnabled = handleBootToggle,
                            onInstallSystemCa = onInstallSystemCa,
                            onShareCa = onShareCa,
                            onRegenerateRootCa = onRegenerateRootCa,
                            onRemoveSystemCa = onRemoveSystemCa,
                            onShowDeleteCaConfirm = { showDeleteCaConfirm = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 720.dp),
                        )
                    }

                    item(key = "lsposed_header") {
                        SectionHeader(
                            title = stringResource(R.string.setup_section_lsposed_status),
                            trailing = "${xposedStatus.scopedPackages.size}",
                            modifier = Modifier
                                .widthIn(max = 720.dp)
                                .padding(top = 10.dp),
                        )
                    }

                    item(key = "lsposed_group") {
                        SetupLsposedColumn(
                            xposedStatus = xposedStatus,
                            onOpenLsposed = onOpenLsposed,
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 720.dp),
                        )
                    }

                    item(key = "diag_header") {
                        SectionHeader(
                            title = stringResource(R.string.setup_section_diagnostics),
                            modifier = Modifier
                                .widthIn(max = 720.dp)
                                .padding(top = 10.dp),
                        )
                    }

                    item(key = "diag_row") {
                        SetupDiagnosticsCard(
                            diagnostics = diagnostics,
                            modifier = Modifier.widthIn(max = 720.dp),
                        )
                    }
                }
            }
        }
    }

    if (showPanicConfirm) {
        AlertDialog(
            onDismissRequest = { showPanicConfirm = false },
            title = { Text(stringResource(R.string.panic_confirm_title)) },
            text = { Text(stringResource(R.string.panic_confirm_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        showPanicConfirm = false
                        onRestoreNetworkPanic()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier.testTag("confirm_panic_restore"),
                ) {
                    Text(stringResource(R.string.action_restore_network))
                }
            },
            dismissButton = {
                TextButton(onClick = { showPanicConfirm = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showDeleteCaConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteCaConfirm = false },
            title = { Text(stringResource(R.string.confirm_delete_ca_title)) },
            text = { Text(stringResource(R.string.confirm_delete_ca_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteCaConfirm = false
                        onDeleteRootCa()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteCaConfirm = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showBootGuide) {
        FeatureGuideSheet(
            guideId = FeatureGuideId.BOOT_PERSISTENCE,
            onDismiss = { showBootGuide = false },
            onConfirm = {
                onMarkGuideSeen(FeatureGuideId.BOOT_PERSISTENCE)
                showBootGuide = false
                onSetBootDaemonEnabled(true)
            },
        )
    }
}

@Composable
private fun SetupEngineAndPanicColumn(
    daemonRunning: Boolean,
    onToggleRootEngine: () -> Unit,
    onShowPanicConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Button(
            onClick = onToggleRootEngine,
            colors = if (daemonRunning) {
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
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .testTag("setup_engine_toggle_button"),
        ) {
            Icon(
                imageVector = if (daemonRunning) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                contentDescription = null,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                if (daemonRunning) stringResource(R.string.action_stop_engine)
                else stringResource(R.string.action_start_engine)
            )
        }

        Surface(
            shape = AlertContainerShape,
            color = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ShapedIcon(
                        icon = Icons.Outlined.Healing,
                        shapeKind = ExpressiveShapeKind.COOKIE_9,
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.panic_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = stringResource(R.string.panic_summary),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                Button(
                    onClick = onShowPanicConfirm,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("setup_panic_restore_button"),
                ) {
                    Text(stringResource(R.string.action_restore_network))
                }
            }
        }
    }
}

@Composable
private fun SetupChecklistColumn(
    rootStatus: RootStatus,
    daemonState: com.example.root.DaemonRuntimeState,
    caStatus: com.example.root.CaStatus,
    xposedStatus: com.example.xposed.XposedStatusSnapshot,
    caReady: Boolean,
    safeLsposedReady: Boolean,
    bootCaScriptEnabled: Boolean,
    onRefreshDiagnostics: () -> Unit,
    onToggleRootEngine: () -> Unit,
    onSyncCaToLsposed: () -> Unit,
    onInstallSystemCa: (Boolean) -> Unit,
    onOpenLsposed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(SegmentedGap),
    ) {
        val rootHonest = when (rootStatus) {
            RootStatus.GRANTED -> HonestStatus.ON
            RootStatus.DENIED -> HonestStatus.FAILED
            RootStatus.CHECKING -> HonestStatus.OFF
        }
        HonestChecklistRow(
            index = 0,
            count = 4,
            icon = Icons.Outlined.AdminPanelSettings,
            shapeKind = ExpressiveShapeKind.COOKIE_9,
            title = stringResource(R.string.setup_step1_title),
            summary = when (rootStatus) {
                RootStatus.GRANTED -> stringResource(R.string.setup_step1_ok)
                RootStatus.DENIED -> stringResource(R.string.setup_step1_fail)
                RootStatus.CHECKING -> stringResource(R.string.status_root_checking)
            },
            status = rootHonest,
            testTag = "setup_step_root",
            onClick = onRefreshDiagnostics,
        )

        val daemonHonest = when {
            daemonState.running -> HonestStatus.ON
            !daemonState.lastError.isNullOrBlank() -> HonestStatus.FAILED
            else -> HonestStatus.OFF
        }
        val daemonDetail = if (daemonState.running) {
            val v6 = if (daemonState.ipv6Bound) "IPv4+IPv6" else "IPv4 only"
            "PID ${daemonState.pid} • Unix IPC v${daemonState.protocolVersion} • $v6 • PCAP: ${daemonState.pcapMode}"
        } else {
            daemonState.lastError ?: stringResource(R.string.setup_step4_fail)
        }
        HonestChecklistRow(
            index = 1,
            count = 4,
            icon = Icons.Outlined.Shield,
            shapeKind = ExpressiveShapeKind.COOKIE_4,
            title = stringResource(R.string.setup_step4_title),
            summary = daemonDetail,
            status = daemonHonest,
            testTag = "setup_step_daemon",
            onClick = onToggleRootEngine,
        )

        val caHonest = when {
            caReady -> HonestStatus.ON
            !caStatus.lastError.isNullOrBlank() -> HonestStatus.FAILED
            else -> HonestStatus.OFF
        }
        val caErr = caStatus.lastError
        val caDetail = when {
            safeLsposedReady -> stringResource(
                R.string.setup_ca_lsposed_summary,
                xposedStatus.scopedPackages.size,
                caStatus.hashFilename,
            )
            !caErr.isNullOrBlank() -> caErr
            caStatus.trustedInZygote && caStatus.installedInApex -> stringResource(
                R.string.setup_ca_apex_zygote_summary,
                caStatus.hashFilename,
            )
            caStatus.installedInApex || caStatus.installedInSystem -> stringResource(
                R.string.setup_ca_mounted_summary,
                caStatus.hashFilename,
            )
            else -> stringResource(R.string.setup_step2_fail)
        }
        HonestChecklistRow(
            index = 2,
            count = 4,
            icon = Icons.Outlined.VerifiedUser,
            shapeKind = ExpressiveShapeKind.CLOVER_4,
            title = stringResource(R.string.setup_step2_title),
            summary = caDetail,
            status = caHonest,
            testTag = "setup_step_ca",
            onClick = {
                if (xposedStatus.isServiceBound) onSyncCaToLsposed()
                else onInstallSystemCa(bootCaScriptEnabled)
            },
        )

        val lsposedHonest = if (xposedStatus.isServiceBound) HonestStatus.ON else HonestStatus.UNSUPPORTED
        HonestChecklistRow(
            index = 3,
            count = 4,
            icon = Icons.Outlined.Extension,
            shapeKind = ExpressiveShapeKind.GEM,
            title = stringResource(R.string.setup_step3_title),
            summary = if (xposedStatus.isServiceBound) {
                stringResource(
                    R.string.setup_step3_ok,
                    xposedStatus.frameworkName.ifBlank { "LSPosed" },
                    xposedStatus.frameworkVersion.ifBlank { "API" },
                    xposedStatus.scopedPackages.size,
                )
            } else {
                stringResource(R.string.setup_step3_fail)
            },
            status = lsposedHonest,
            testTag = "setup_step_lsposed",
            onClick = onOpenLsposed,
        )
    }
}

@Composable
private fun SetupCaToolsColumn(
    prefs: com.example.data.prefs.UserPreferences,
    caStatus: com.example.root.CaStatus,
    onSetBootDaemonEnabled: (Boolean) -> Unit,
    onInstallSystemCa: (Boolean) -> Unit,
    onShareCa: () -> Unit,
    onRegenerateRootCa: () -> Unit,
    onRemoveSystemCa: () -> Unit,
    onShowDeleteCaConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(SegmentedGap),
    ) {
        SegmentedSwitchRow(
            title = stringResource(R.string.setting_boot_firewall),
            summary = stringResource(R.string.setting_boot_firewall_summary),
            checked = prefs.bootDaemonEnabled,
            onCheckedChange = onSetBootDaemonEnabled,
            leadingContent = { Icon(Icons.Outlined.Shield, contentDescription = null) },
            index = 0,
            count = 7,
            modifier = Modifier.testTag("setup_boot_fw_switch"),
        )

        SegmentedSwitchRow(
            title = stringResource(R.string.ca_boot_script),
            summary = stringResource(R.string.ca_boot_script_summary),
            checked = prefs.bootCaScriptEnabled,
            onCheckedChange = onInstallSystemCa,
            leadingContent = { Icon(Icons.Outlined.Security, contentDescription = null) },
            index = 1,
            count = 7,
            modifier = Modifier.testTag("setup_boot_ca_switch"),
        )

        SegmentedListItem(
            index = 2,
            count = 7,
            onClick = { onInstallSystemCa(prefs.bootCaScriptEnabled) },
            leadingContent = { Icon(Icons.Outlined.VerifiedUser, contentDescription = null) },
            headline = { Text(stringResource(R.string.ca_install_apex)) },
            supportingContent = {
                Text(
                    text = stringResource(
                        R.string.setup_ca_hash_api,
                        caStatus.hashFilename.ifBlank { "pending" },
                        caStatus.androidApi,
                    ),
                    style = MonoCodeStyle,
                )
            },
            modifier = Modifier.testTag("ca_install_button"),
        )

        SegmentedListItem(
            index = 3,
            count = 7,
            onClick = onShareCa,
            leadingContent = { Icon(Icons.Outlined.Share, contentDescription = null) },
            headline = { Text(stringResource(R.string.setup_action_export_ca)) },
            modifier = Modifier.testTag("ca_share_button"),
        )

        SegmentedListItem(
            index = 4,
            count = 7,
            onClick = onRegenerateRootCa,
            leadingContent = { Icon(Icons.Outlined.Autorenew, contentDescription = null) },
            headline = { Text(stringResource(R.string.ca_regenerate)) },
            modifier = Modifier.testTag("ca_regenerate_button"),
        )

        SegmentedListItem(
            index = 5,
            count = 7,
            onClick = onRemoveSystemCa,
            leadingContent = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null) },
            headline = { Text(stringResource(R.string.ca_remove_apex)) },
            modifier = Modifier.testTag("ca_remove_button"),
        )

        SegmentedListItem(
            index = 6,
            count = 7,
            onClick = onShowDeleteCaConfirm,
            leadingContent = {
                Icon(
                    Icons.Outlined.DeleteForever,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            headline = { Text(stringResource(R.string.ca_delete_key)) },
            supportingContent = { Text(stringResource(R.string.ca_delete_key_summary)) },
            modifier = Modifier.testTag("ca_delete_key_button"),
        )
    }
}

@Composable
private fun SetupLsposedColumn(
    xposedStatus: com.example.xposed.XposedStatusSnapshot,
    onOpenLsposed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(SegmentedGap),
    ) {
        SegmentedListItem(
            index = 0,
            count = 2,
            onClick = onOpenLsposed,
            leadingContent = { Icon(Icons.AutoMirrored.Outlined.Launch, contentDescription = null) },
            headline = { Text(stringResource(R.string.setup_action_open_lsposed)) },
            supportingContent = {
                Text(
                    if (xposedStatus.isServiceBound) {
                        stringResource(
                            R.string.setup_lsposed_connected,
                            xposedStatus.frameworkName,
                            xposedStatus.frameworkVersion,
                        )
                    } else {
                        stringResource(R.string.lsposed_no_scope)
                    }
                )
            },
            modifier = Modifier.testTag("open_lsposed_button"),
        )

        SegmentedListItem(
            index = 1,
            count = 2,
            leadingContent = { Icon(Icons.Outlined.Extension, contentDescription = null) },
            headline = { Text(stringResource(R.string.lsposed_scope_title)) },
            supportingContent = {
                Text(
                    text = if (xposedStatus.scopedPackages.isEmpty()) {
                        stringResource(R.string.lsposed_no_scope)
                    } else {
                        xposedStatus.scopedPackages.joinToString("\n")
                    },
                    style = if (xposedStatus.scopedPackages.isEmpty()) {
                        MaterialTheme.typography.bodyMedium
                    } else {
                        MonoCodeStyle
                    },
                )
            },
        )
    }
}

@Composable
private fun SetupDiagnosticsCard(
    diagnostics: String,
    modifier: Modifier = Modifier,
) {
    SegmentedListItem(
        index = 0,
        count = 1,
        leadingContent = { Icon(Icons.Outlined.Terminal, contentDescription = null) },
        headline = { Text(stringResource(R.string.setup_diag_card_title)) },
        supportingContent = {
            Text(
                text = diagnostics.ifBlank { stringResource(R.string.setup_diag_placeholder) },
                style = MonoCodeStyle,
            )
        },
        modifier = modifier,
    )
}

@Composable
private fun HonestChecklistRow(
    index: Int,
    count: Int,
    icon: ImageVector,
    shapeKind: ExpressiveShapeKind,
    title: String,
    summary: String,
    status: HonestStatus,
    testTag: String,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val (badgeText, badgeBg, badgeFg) = when (status) {
        HonestStatus.ON -> Triple(
            stringResource(R.string.status_chip_on),
            colors.primaryContainer,
            colors.onPrimaryContainer,
        )
        HonestStatus.OFF -> Triple(
            stringResource(R.string.status_chip_off),
            colors.surfaceContainerHighest,
            colors.onSurfaceVariant,
        )
        HonestStatus.UNSUPPORTED -> Triple(
            stringResource(R.string.status_chip_unsupported),
            colors.surfaceContainerHighest,
            colors.onSurfaceVariant,
        )
        HonestStatus.FAILED -> Triple(
            stringResource(R.string.status_chip_failed),
            colors.errorContainer,
            colors.onErrorContainer,
        )
    }

    SegmentedListItem(
        index = index,
        count = count,
        onClick = onClick,
        leadingContent = {
            ShapedIcon(
                icon = icon,
                shapeKind = shapeKind,
                containerColor = if (status == HonestStatus.ON) colors.primaryContainer else colors.surfaceContainerHighest,
                contentColor = if (status == HonestStatus.ON) colors.onPrimaryContainer else colors.onSurfaceVariant,
            )
        },
        headline = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(summary, maxLines = 3, overflow = TextOverflow.Ellipsis) },
        trailingContent = {
            SmallBadge(
                text = badgeText,
                containerColor = badgeBg,
                contentColor = badgeFg,
            )
        },
        modifier = Modifier.testTag(testTag),
    )
}
