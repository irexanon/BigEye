package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.prefs.ThemeMode
import com.example.ui.common.BigEyeFlexibleTopBar
import com.example.ui.common.SectionHeader
import com.example.ui.common.SegmentedGap
import com.example.ui.common.SegmentedListItem
import com.example.ui.common.SegmentedSwitchRow
import com.example.ui.viewmodel.BigEyeViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: BigEyeViewModel,
    onBack: () -> Unit,
    onOpenSetup: () -> Unit,
) {
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val caStatus by viewModel.caStatus.collectAsStateWithLifecycle()
    val xposedStatus by viewModel.xposedStatus.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    var showThemeDialog by remember { mutableStateOf(false) }
    var showPortsDialog by remember { mutableStateOf(false) }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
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
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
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
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 720.dp)
                        .padding(bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                ) {
                    SegmentedListItem(
                        index = 0,
                        count = 6,
                        onClick = onOpenSetup,
                        headline = { Text(stringResource(R.string.setup_title)) },
                        leadingContent = { Icon(Icons.Outlined.Security, contentDescription = null) },
                        supportingContent = {
                            val safeReady = xposedStatus.isServiceBound &&
                                xposedStatus.caSyncedToLsposed &&
                                xposedStatus.scopedPackages.isNotEmpty()
                            Text(
                                when {
                                    safeReady -> "Safe LSPosed CA active (${xposedStatus.scopedPackages.size} scoped apps)"
                                    caStatus.isReadyForMitm -> "Conscrypt APEX CA verified (${caStatus.hashFilename})"
                                    else -> "Configure Root, Safe LSPosed CA & Conscrypt fallback"
                                }
                            )
                        },
                        modifier = Modifier.testTag("settings_open_setup_row"),
                    )

                    SegmentedSwitchRow(
                        title = stringResource(R.string.setting_passive_dns),
                        summary = stringResource(R.string.setting_passive_dns_summary),
                        checked = prefs.passiveDnsMonitor,
                        onCheckedChange = viewModel::setPassiveDnsMonitor,
                        leadingContent = { Icon(Icons.Outlined.Dns, contentDescription = null) },
                        index = 1,
                        count = 6,
                        modifier = Modifier.testTag("passive_dns_switch"),
                    )

                    SegmentedSwitchRow(
                        title = stringResource(R.string.setting_boot_firewall),
                        summary = stringResource(R.string.setting_boot_firewall_summary),
                        checked = prefs.bootDaemonEnabled,
                        onCheckedChange = viewModel::setBootDaemonEnabled,
                        leadingContent = { Icon(Icons.Outlined.Shield, contentDescription = null) },
                        index = 2,
                        count = 6,
                        modifier = Modifier.testTag("boot_firewall_switch"),
                    )

                    SegmentedSwitchRow(
                        title = stringResource(R.string.setting_auto_ca),
                        summary = stringResource(R.string.setting_auto_ca_summary),
                        checked = prefs.autoInstallCa,
                        onCheckedChange = viewModel::setAutoInstallCa,
                        leadingContent = { Icon(Icons.Outlined.VerifiedUser, contentDescription = null) },
                        index = 3,
                        count = 6,
                        modifier = Modifier.testTag("auto_ca_switch"),
                    )

                    SegmentedListItem(
                        index = 4,
                        count = 6,
                        onClick = { showPortsDialog = true },
                        headline = { Text(stringResource(R.string.section_network_ports)) },
                        leadingContent = { Icon(Icons.Outlined.Lan, contentDescription = null) },
                        supportingContent = { Text("Proxy :${prefs.proxyPort} • DNS :${prefs.dnsPort}") },
                        modifier = Modifier.testTag("settings_ports_row"),
                    )

                    SegmentedListItem(
                        index = 5,
                        count = 6,
                        onClick = { viewModel.reopenOnboarding() },
                        headline = { Text(stringResource(R.string.setting_reopen_onboarding)) },
                        leadingContent = { Icon(Icons.Outlined.Radar, contentDescription = null) },
                        supportingContent = { Text(stringResource(R.string.setting_reopen_onboarding_summary)) },
                        modifier = Modifier.testTag("settings_onboarding_row"),
                    )
                }
            }

            item(key = "display_header") {
                SectionHeader(
                    title = stringResource(R.string.section_display),
                    modifier = Modifier.widthIn(max = 720.dp),
                )
            }

            item(key = "display_group") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 720.dp)
                        .padding(bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                ) {
                    SegmentedListItem(
                        index = 0,
                        count = 3,
                        onClick = { showThemeDialog = true },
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
                        title = stringResource(R.string.setting_show_system_apps),
                        summary = stringResource(R.string.setting_show_system_apps_summary),
                        checked = prefs.showSystemApps,
                        onCheckedChange = viewModel::setShowSystemApps,
                        leadingContent = { Icon(Icons.Outlined.VisibilityOff, contentDescription = null) },
                        index = 1,
                        count = 3,
                        modifier = Modifier.testTag("show_system_apps_switch"),
                    )

                    SegmentedSwitchRow(
                        title = stringResource(R.string.setting_dynamic_color),
                        summary = stringResource(R.string.setting_dynamic_color_summary),
                        checked = prefs.useDynamicColor,
                        onCheckedChange = viewModel::setUseDynamicColor,
                        leadingContent = { Icon(Icons.Outlined.Palette, contentDescription = null) },
                        index = 2,
                        count = 3,
                        modifier = Modifier.testTag("dynamic_color_switch"),
                    )
                }
            }

            item(key = "data_header") {
                SectionHeader(
                    title = stringResource(R.string.section_data),
                    modifier = Modifier.widthIn(max = 720.dp),
                )
            }

            item(key = "clear_db_row") {
                SegmentedListItem(
                    index = 0,
                    count = 1,
                    onClick = { viewModel.clearCapturedData() },
                    headline = { Text(stringResource(R.string.setting_clear_db)) },
                    leadingContent = {
                        Icon(
                            Icons.Outlined.DeleteSweep,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                        )
                    },
                    supportingContent = { Text(stringResource(R.string.setting_clear_db_summary)) },
                    modifier = Modifier
                        .widthIn(max = 720.dp)
                        .testTag("settings_clear_db_button"),
                )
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
                                        viewModel.setThemeMode(mode)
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
                        proxyText.toIntOrNull()?.let { viewModel.setProxyPort(it) }
                        dnsText.toIntOrNull()?.let { viewModel.setDnsPort(it) }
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
}
