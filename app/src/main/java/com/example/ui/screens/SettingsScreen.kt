package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Brightness6
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Healing
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.TipsAndUpdates
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.data.prefs.FeatureGuideId
import com.example.data.prefs.ThemeMode
import com.example.ui.common.BigEyeFlexibleTopBar
import com.example.ui.common.FeatureGuideSheet
import com.example.ui.common.SectionHeader
import com.example.ui.common.SegmentedGap
import com.example.ui.common.SegmentedListItem
import com.example.ui.common.SegmentedSwitchRow
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.viewmodel.RulesAndSetupUiState
import com.example.ui.viewmodel.RulesAndSetupViewModel

@Composable
fun SettingsScreen(
    viewModel: RulesAndSetupViewModel,
    onRestoreNetworkPanic: () -> Unit,
    onBack: () -> Unit,
    onOpenSetup: () -> Unit,
    onOpenRules: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    SettingsContent(
        state = state,
        onBack = onBack,
        onOpenSetup = onOpenSetup,
        onOpenRules = onOpenRules,
        onRestoreNetworkPanic = onRestoreNetworkPanic,
        onSetPassiveDnsMonitor = viewModel::setPassiveDnsMonitor,
        onSetPcapCaptureEnabled = viewModel::setPcapCaptureEnabled,
        onSetBootDaemonEnabled = viewModel::setBootDaemonEnabled,
        onSetAutoInstallCa = viewModel::setAutoInstallCa,
        onSetProxyPort = viewModel::setProxyPort,
        onSetDnsPort = viewModel::setDnsPort,
        onSetThemeMode = viewModel::setThemeMode,
        onSetUseDynamicColor = viewModel::setUseDynamicColor,
        onSetShowSystemApps = viewModel::setShowSystemApps,
        onSetRetentionDays = viewModel::setRetentionDays,
        onExportDiagnosticLogs = { viewModel.exportDiagnosticLogs(context) },
        onClearCapturedData = viewModel::clearCapturedData,
        onDeleteRootCa = viewModel::deleteRootCa,
        onReopenOnboarding = viewModel::reopenOnboarding,
        onMarkGuideSeen = viewModel::markGuideSeen,
        onResetFeatureGuides = viewModel::resetFeatureGuides,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsContent(
    state: RulesAndSetupUiState,
    onBack: () -> Unit,
    onOpenSetup: () -> Unit,
    onOpenRules: () -> Unit,
    onRestoreNetworkPanic: () -> Unit,
    onSetPassiveDnsMonitor: (Boolean) -> Unit,
    onSetPcapCaptureEnabled: (Boolean) -> Unit,
    onSetBootDaemonEnabled: (Boolean) -> Unit,
    onSetAutoInstallCa: (Boolean) -> Unit,
    onSetProxyPort: (Int) -> Unit,
    onSetDnsPort: (Int) -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetUseDynamicColor: (Boolean) -> Unit,
    onSetShowSystemApps: (Boolean) -> Unit,
    onSetRetentionDays: (Int) -> Unit,
    onExportDiagnosticLogs: () -> Unit,
    onClearCapturedData: () -> Unit,
    onDeleteRootCa: () -> Unit,
    onReopenOnboarding: () -> Unit,
    onMarkGuideSeen: (FeatureGuideId) -> Unit = {},
    onResetFeatureGuides: () -> Unit = {},
) {
    val prefs = state.prefs
    val caStatus = state.caStatus
    val xposedStatus = state.xposedStatus
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    var showThemeDialog by remember { mutableStateOf(false) }
    var showRetentionDialog by remember { mutableStateOf(false) }
    var showPortsDialog by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var showDeleteCaConfirm by remember { mutableStateOf(false) }
    var showPanicConfirm by remember { mutableStateOf(false) }
    var pendingGuide by remember { mutableStateOf<FeatureGuideId?>(null) }

    val handlePcapToggle: (Boolean) -> Unit = { enabled ->
        if (enabled && !prefs.hasSeenGuide(FeatureGuideId.LIVE_PCAP)) {
            pendingGuide = FeatureGuideId.LIVE_PCAP
        } else {
            onSetPcapCaptureEnabled(enabled)
        }
    }
    val handleBootToggle: (Boolean) -> Unit = { enabled ->
        if (enabled && !prefs.hasSeenGuide(FeatureGuideId.BOOT_PERSISTENCE)) {
            pendingGuide = FeatureGuideId.BOOT_PERSISTENCE
        } else {
            onSetBootDaemonEnabled(enabled)
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            BigEyeFlexibleTopBar(
                title = { Text(stringResource(R.string.settings_title)) },
                compact = true,
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("settings_back_button")) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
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
                            .weight(0.5f)
                            .fillMaxHeight(),
                        contentPadding = PaddingValues(top = 6.dp, bottom = 36.dp),
                        verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                    ) {
                        item(key = "env_header") {
                            SectionHeader(title = stringResource(R.string.section_environment_settings))
                        }
                        item(key = "env_group") {
                            SettingsMonitoringColumn(
                                prefs = prefs,
                                onSetPassiveDnsMonitor = onSetPassiveDnsMonitor,
                                onSetPcapCaptureEnabled = handlePcapToggle,
                                onSetBootDaemonEnabled = handleBootToggle,
                                onSetShowSystemApps = onSetShowSystemApps,
                                onShowPortsDialog = { showPortsDialog = true },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp),
                            )
                        }
                        item(key = "display_header") {
                            SectionHeader(title = stringResource(R.string.section_display))
                        }
                        item(key = "display_group") {
                            SettingsDisplayColumn(
                                prefs = prefs,
                                onShowThemeDialog = { showThemeDialog = true },
                                onSetUseDynamicColor = onSetUseDynamicColor,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp),
                            )
                        }
                        item(key = "certs_rules_header") {
                            SectionHeader(title = stringResource(R.string.section_certificates_rules))
                        }
                        item(key = "certs_rules_group") {
                            SettingsCertificatesAndRulesColumn(
                                prefs = prefs,
                                caStatus = caStatus,
                                xposedStatus = xposedStatus,
                                onOpenSetup = onOpenSetup,
                                onSetAutoInstallCa = onSetAutoInstallCa,
                                onOpenRules = onOpenRules,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    LazyColumn(
                        modifier = Modifier
                            .weight(0.5f)
                            .fillMaxHeight(),
                        contentPadding = PaddingValues(top = 6.dp, bottom = 36.dp),
                        verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                    ) {
                        item(key = "data_guides_header") {
                            SectionHeader(title = stringResource(R.string.section_data_help))
                        }
                        item(key = "data_guides_group") {
                            SettingsDataAndGuidesColumn(
                                retentionDays = prefs.retentionDays,
                                onShowRetentionDialog = { showRetentionDialog = true },
                                onExportDiagnosticLogs = onExportDiagnosticLogs,
                                onReopenOnboarding = onReopenOnboarding,
                                onResetFeatureGuides = onResetFeatureGuides,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp),
                            )
                        }
                        item(key = "safety_about_header") {
                            SectionHeader(title = stringResource(R.string.section_safety_about))
                        }
                        item(key = "safety_about_group") {
                            SettingsSafetyColumn(
                                onShowPanicConfirm = { showPanicConfirm = true },
                                onShowClearConfirm = { showClearConfirm = true },
                                onShowDeleteCaConfirm = { showDeleteCaConfirm = true },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 12.dp),
                            )
                        }
                        item(key = "about_card") {
                            SettingsAboutCard(
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 36.dp),
                    verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    item(key = "env_header") {
                        SectionHeader(
                            title = stringResource(R.string.section_environment_settings),
                            modifier = Modifier.widthIn(max = 720.dp),
                        )
                    }
                    item(key = "env_group") {
                        SettingsMonitoringColumn(
                            prefs = prefs,
                            onSetPassiveDnsMonitor = onSetPassiveDnsMonitor,
                            onSetPcapCaptureEnabled = handlePcapToggle,
                            onSetBootDaemonEnabled = handleBootToggle,
                            onSetShowSystemApps = onSetShowSystemApps,
                            onShowPortsDialog = { showPortsDialog = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 720.dp)
                                .padding(bottom = 8.dp),
                        )
                    }

                    item(key = "display_header") {
                        SectionHeader(
                            title = stringResource(R.string.section_display),
                            modifier = Modifier.widthIn(max = 720.dp),
                        )
                    }
                    item(key = "display_group") {
                        SettingsDisplayColumn(
                            prefs = prefs,
                            onShowThemeDialog = { showThemeDialog = true },
                            onSetUseDynamicColor = onSetUseDynamicColor,
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 720.dp)
                                .padding(bottom = 8.dp),
                        )
                    }

                    item(key = "certs_rules_header") {
                        SectionHeader(
                            title = stringResource(R.string.section_certificates_rules),
                            modifier = Modifier.widthIn(max = 720.dp),
                        )
                    }
                    item(key = "certs_rules_group") {
                        SettingsCertificatesAndRulesColumn(
                            prefs = prefs,
                            caStatus = caStatus,
                            xposedStatus = xposedStatus,
                            onOpenSetup = onOpenSetup,
                            onSetAutoInstallCa = onSetAutoInstallCa,
                            onOpenRules = onOpenRules,
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 720.dp)
                                .padding(bottom = 8.dp),
                        )
                    }

                    item(key = "data_guides_header") {
                        SectionHeader(
                            title = stringResource(R.string.section_data_help),
                            modifier = Modifier.widthIn(max = 720.dp),
                        )
                    }
                    item(key = "data_guides_group") {
                        SettingsDataAndGuidesColumn(
                            retentionDays = prefs.retentionDays,
                            onShowRetentionDialog = { showRetentionDialog = true },
                            onExportDiagnosticLogs = onExportDiagnosticLogs,
                            onReopenOnboarding = onReopenOnboarding,
                            onResetFeatureGuides = onResetFeatureGuides,
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 720.dp)
                                .padding(bottom = 8.dp),
                        )
                    }

                    item(key = "safety_about_header") {
                        SectionHeader(
                            title = stringResource(R.string.section_safety_about),
                            modifier = Modifier.widthIn(max = 720.dp),
                        )
                    }
                    item(key = "safety_about_group") {
                        SettingsSafetyColumn(
                            onShowPanicConfirm = { showPanicConfirm = true },
                            onShowClearConfirm = { showClearConfirm = true },
                            onShowDeleteCaConfirm = { showDeleteCaConfirm = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 720.dp)
                                .padding(bottom = 14.dp),
                        )
                    }
                    item(key = "about_card") {
                        SettingsAboutCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 720.dp),
                        )
                    }
                }
            }
        }
    }

    if (showThemeDialog) {
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            title = { Text(stringResource(R.string.setting_theme)) },
            text = {
                Column {
                    ThemeMode.entries.forEach { mode ->
                        val label = when (mode) {
                            ThemeMode.SYSTEM -> stringResource(R.string.theme_system)
                            ThemeMode.LIGHT -> stringResource(R.string.theme_light)
                            ThemeMode.DARK -> stringResource(R.string.theme_dark)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .selectable(
                                    selected = prefs.themeMode == mode,
                                    role = Role.RadioButton,
                                    onClick = {
                                        onSetThemeMode(mode)
                                        showThemeDialog = false
                                    },
                                )
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            RadioButton(selected = prefs.themeMode == mode, onClick = null)
                            Text(label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showThemeDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showRetentionDialog) {
        AlertDialog(
            onDismissRequest = { showRetentionDialog = false },
            title = { Text(stringResource(R.string.setting_retention)) },
            text = {
                Column {
                    listOf(1, 7, 30).forEach { days ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .selectable(
                                    selected = prefs.retentionDays == days,
                                    role = Role.RadioButton,
                                    onClick = {
                                        onSetRetentionDays(days)
                                        showRetentionDialog = false
                                    },
                                )
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            RadioButton(selected = prefs.retentionDays == days, onClick = null)
                            Text(
                                pluralStringResource(R.plurals.setting_retention_days, days, days),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showRetentionDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showPortsDialog) {
        var proxyText by remember(prefs.proxyPort) { mutableStateOf(prefs.proxyPort.toString()) }
        var dnsText by remember(prefs.dnsPort) { mutableStateOf(prefs.dnsPort.toString()) }
        AlertDialog(
            onDismissRequest = { showPortsDialog = false },
            title = { Text(stringResource(R.string.section_network_ports)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = proxyText,
                        onValueChange = { proxyText = it },
                        label = { Text(stringResource(R.string.setting_proxy_port)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = dnsText,
                        onValueChange = { dnsText = it },
                        label = { Text(stringResource(R.string.setting_dns_port)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        proxyText.toIntOrNull()?.let(onSetProxyPort)
                        dnsText.toIntOrNull()?.let(onSetDnsPort)
                        showPortsDialog = false
                    },
                    modifier = Modifier.testTag("save_ports_button"),
                ) {
                    Text(stringResource(R.string.save_changes))
                }
            },
            dismissButton = {
                TextButton(onClick = { showPortsDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text(stringResource(R.string.confirm_clear_db_title)) },
            text = { Text(stringResource(R.string.confirm_clear_db_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        showClearConfirm = false
                        onClearCapturedData()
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
                TextButton(onClick = { showClearConfirm = false }) {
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

    pendingGuide?.let { guide ->
        FeatureGuideSheet(
            guideId = guide,
            onDismiss = { pendingGuide = null },
            onConfirm = {
                onMarkGuideSeen(guide)
                pendingGuide = null
                when (guide) {
                    FeatureGuideId.LIVE_PCAP -> onSetPcapCaptureEnabled(true)
                    FeatureGuideId.BOOT_PERSISTENCE -> onSetBootDaemonEnabled(true)
                    else -> Unit
                }
            },
        )
    }
}

@Composable
private fun SettingsMonitoringColumn(
    prefs: com.example.data.prefs.UserPreferences,
    onSetPassiveDnsMonitor: (Boolean) -> Unit,
    onSetPcapCaptureEnabled: (Boolean) -> Unit,
    onSetBootDaemonEnabled: (Boolean) -> Unit,
    onSetShowSystemApps: (Boolean) -> Unit,
    onShowPortsDialog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(SegmentedGap),
    ) {
        SegmentedSwitchRow(
            title = stringResource(R.string.setting_passive_dns),
            summary = stringResource(R.string.setting_passive_dns_summary),
            checked = prefs.passiveDnsMonitor,
            onCheckedChange = onSetPassiveDnsMonitor,
            leadingContent = { Icon(Icons.Outlined.Dns, contentDescription = null) },
            index = 0,
            count = 5,
            modifier = Modifier.testTag("passive_dns_switch"),
        )

        SegmentedSwitchRow(
            title = stringResource(R.string.inspector_pcap_toggle),
            summary = stringResource(R.string.inspector_pcap_toggle_summary),
            checked = prefs.pcapCaptureEnabled,
            onCheckedChange = onSetPcapCaptureEnabled,
            leadingContent = { Icon(Icons.Outlined.Lan, contentDescription = null) },
            index = 1,
            count = 5,
            modifier = Modifier.testTag("pcap_capture_switch"),
        )

        SegmentedSwitchRow(
            title = stringResource(R.string.setting_boot_firewall),
            summary = stringResource(R.string.setting_boot_firewall_summary),
            checked = prefs.bootDaemonEnabled,
            onCheckedChange = onSetBootDaemonEnabled,
            leadingContent = { Icon(Icons.Outlined.Shield, contentDescription = null) },
            index = 2,
            count = 5,
            modifier = Modifier.testTag("boot_firewall_switch"),
        )

        SegmentedSwitchRow(
            title = stringResource(R.string.setting_show_system_apps),
            summary = stringResource(R.string.setting_show_system_apps_summary),
            checked = prefs.showSystemApps,
            onCheckedChange = onSetShowSystemApps,
            leadingContent = { Icon(Icons.Outlined.VisibilityOff, contentDescription = null) },
            index = 3,
            count = 5,
            modifier = Modifier.testTag("show_system_apps_switch"),
        )

        SegmentedListItem(
            index = 4,
            count = 5,
            onClick = onShowPortsDialog,
            headline = { Text(stringResource(R.string.section_network_ports)) },
            leadingContent = { Icon(Icons.Outlined.Lan, contentDescription = null) },
            supportingContent = {
                Text(
                    text = stringResource(R.string.settings_ports_summary, prefs.proxyPort, prefs.dnsPort),
                    style = MonoCodeStyle,
                )
            },
            modifier = Modifier.testTag("settings_ports_row"),
        )
    }
}

@Composable
private fun SettingsDisplayColumn(
    prefs: com.example.data.prefs.UserPreferences,
    onShowThemeDialog: () -> Unit,
    onSetUseDynamicColor: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(SegmentedGap),
    ) {
        SegmentedListItem(
            index = 0,
            count = 2,
            onClick = onShowThemeDialog,
            headline = { Text(stringResource(R.string.setting_theme)) },
            leadingContent = { Icon(Icons.Outlined.Brightness6, contentDescription = null) },
            supportingContent = {
                Text(
                    when (prefs.themeMode) {
                        ThemeMode.SYSTEM -> stringResource(R.string.theme_system)
                        ThemeMode.LIGHT -> stringResource(R.string.theme_light)
                        ThemeMode.DARK -> stringResource(R.string.theme_dark)
                    }
                )
            },
            modifier = Modifier.testTag("settings_theme_row"),
        )

        SegmentedSwitchRow(
            title = stringResource(R.string.setting_dynamic_color),
            summary = stringResource(R.string.setting_dynamic_color_summary),
            checked = prefs.useDynamicColor,
            onCheckedChange = onSetUseDynamicColor,
            leadingContent = { Icon(Icons.Outlined.Palette, contentDescription = null) },
            index = 1,
            count = 2,
            modifier = Modifier.testTag("dynamic_color_switch"),
        )
    }
}

@Composable
private fun SettingsCertificatesAndRulesColumn(
    prefs: com.example.data.prefs.UserPreferences,
    caStatus: com.example.root.CaStatus,
    xposedStatus: com.example.xposed.XposedStatusSnapshot,
    onOpenSetup: () -> Unit,
    onSetAutoInstallCa: (Boolean) -> Unit,
    onOpenRules: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(SegmentedGap),
    ) {
        SegmentedListItem(
            index = 0,
            count = 3,
            onClick = onOpenSetup,
            headline = { Text(stringResource(R.string.setup_title)) },
            leadingContent = { Icon(Icons.Outlined.Security, contentDescription = null) },
            supportingContent = {
                val safeReady = xposedStatus.isServiceBound &&
                    xposedStatus.caSyncedToLsposed &&
                    xposedStatus.scopedPackages.isNotEmpty()
                Text(
                    when {
                        safeReady -> stringResource(R.string.settings_ca_lsposed_active, xposedStatus.scopedPackages.size)
                        caStatus.isReadyForMitm -> stringResource(R.string.settings_ca_conscrypt_verified, caStatus.hashFilename)
                        else -> stringResource(R.string.setup_subtitle)
                    }
                )
            },
            modifier = Modifier.testTag("settings_open_setup_row"),
        )

        SegmentedSwitchRow(
            title = stringResource(R.string.setting_auto_ca),
            summary = stringResource(R.string.setting_auto_ca_summary),
            checked = prefs.autoInstallCa,
            onCheckedChange = onSetAutoInstallCa,
            leadingContent = { Icon(Icons.Outlined.VerifiedUser, contentDescription = null) },
            index = 1,
            count = 3,
            modifier = Modifier.testTag("auto_ca_switch"),
        )

        SegmentedListItem(
            index = 2,
            count = 3,
            onClick = onOpenRules,
            headline = { Text(stringResource(R.string.shortcut_rules_title)) },
            leadingContent = { Icon(Icons.Outlined.Tune, contentDescription = null) },
            supportingContent = { Text(stringResource(R.string.settings_rules_summary)) },
            modifier = Modifier.testTag("settings_open_rules_row"),
        )
    }
}

@Composable
private fun SettingsDataAndGuidesColumn(
    retentionDays: Int,
    onShowRetentionDialog: () -> Unit,
    onExportDiagnosticLogs: () -> Unit,
    onReopenOnboarding: () -> Unit,
    onResetFeatureGuides: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(SegmentedGap),
    ) {
        SegmentedListItem(
            index = 0,
            count = 4,
            onClick = onShowRetentionDialog,
            headline = { Text(stringResource(R.string.setting_retention)) },
            leadingContent = { Icon(Icons.Outlined.History, contentDescription = null) },
            supportingContent = {
                Text(pluralStringResource(R.plurals.setting_retention_days, retentionDays, retentionDays))
            },
            modifier = Modifier.testTag("settings_retention_row"),
        )

        SegmentedListItem(
            index = 1,
            count = 4,
            onClick = onExportDiagnosticLogs,
            headline = { Text(stringResource(R.string.setting_export_diagnostics)) },
            leadingContent = { Icon(Icons.Outlined.BugReport, contentDescription = null) },
            supportingContent = { Text(stringResource(R.string.setting_export_diagnostics_summary)) },
            modifier = Modifier.testTag("settings_export_diag_row"),
        )

        SegmentedListItem(
            index = 2,
            count = 4,
            onClick = onReopenOnboarding,
            headline = { Text(stringResource(R.string.setting_reopen_onboarding)) },
            leadingContent = { Icon(Icons.Outlined.Radar, contentDescription = null) },
            supportingContent = { Text(stringResource(R.string.setting_reopen_onboarding_summary)) },
            modifier = Modifier.testTag("settings_onboarding_row"),
        )

        SegmentedListItem(
            index = 3,
            count = 4,
            onClick = onResetFeatureGuides,
            headline = { Text(stringResource(R.string.setting_reset_guides)) },
            leadingContent = { Icon(Icons.Outlined.TipsAndUpdates, contentDescription = null) },
            supportingContent = { Text(stringResource(R.string.setting_reset_guides_summary)) },
            modifier = Modifier.testTag("settings_reset_guides_row"),
        )
    }
}

@Composable
private fun SettingsSafetyColumn(
    onShowPanicConfirm: () -> Unit,
    onShowClearConfirm: () -> Unit,
    onShowDeleteCaConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(SegmentedGap),
    ) {
        SegmentedListItem(
            index = 0,
            count = 3,
            onClick = onShowPanicConfirm,
            headline = { Text(stringResource(R.string.panic_title)) },
            leadingContent = {
                Icon(
                    Icons.Outlined.Healing,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            supportingContent = {
                Text(stringResource(R.string.panic_summary))
            },
            modifier = Modifier.testTag("settings_panic_restore_row"),
        )

        SegmentedListItem(
            index = 1,
            count = 3,
            onClick = onShowClearConfirm,
            headline = { Text(stringResource(R.string.setting_clear_db)) },
            leadingContent = {
                Icon(
                    Icons.Outlined.DeleteSweep,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            supportingContent = { Text(stringResource(R.string.setting_clear_db_summary)) },
            modifier = Modifier.testTag("settings_clear_db_button"),
        )

        SegmentedListItem(
            index = 2,
            count = 3,
            onClick = onShowDeleteCaConfirm,
            headline = { Text(stringResource(R.string.ca_delete_key)) },
            leadingContent = {
                Icon(
                    Icons.Outlined.DeleteForever,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            supportingContent = { Text(stringResource(R.string.ca_delete_key_summary)) },
            modifier = Modifier.testTag("settings_delete_ca_button"),
        )
    }
}

@Composable
private fun SettingsAboutCard(
    modifier: Modifier = Modifier,
) {
    SegmentedListItem(
        index = 0,
        count = 1,
        headline = { Text(stringResource(R.string.about_title)) },
        leadingContent = { Icon(Icons.Outlined.Info, contentDescription = null) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.about_version, BuildConfig.VERSION_NAME),
                    style = MonoCodeStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(text = stringResource(R.string.about_summary))
            }
        },
        modifier = modifier.testTag("settings_about_card"),
    )
}
