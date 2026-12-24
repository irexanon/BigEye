package com.example.ui.screens

import android.content.Intent
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Launch
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import com.example.root.RootStatus
import com.example.ui.common.BigEyeFlexibleTopBar
import com.example.ui.common.BigEyeLoadingIndicator
import com.example.ui.common.BigEyeMotion
import com.example.ui.common.ExpressiveShapeKind
import com.example.ui.common.FadeThrough
import com.example.ui.common.SectionHeader
import com.example.ui.common.SegmentedGap
import com.example.ui.common.SegmentedListItem
import com.example.ui.common.SegmentedSwitchRow
import com.example.ui.common.ShapedIcon
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.viewmodel.BigEyeViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupScreen(
    viewModel: BigEyeViewModel,
    onBack: () -> Unit,
) {
    val rootStatus by viewModel.rootStatus.collectAsStateWithLifecycle()
    val caStatus by viewModel.caStatus.collectAsStateWithLifecycle()
    val xposedStatus by viewModel.xposedStatus.collectAsStateWithLifecycle()
    val daemonState by viewModel.daemonState.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val diagnostics by viewModel.iptablesDiagnostics.collectAsStateWithLifecycle()

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val safeLsposedReady = xposedStatus.isServiceBound &&
        xposedStatus.caSyncedToLsposed &&
        xposedStatus.scopedPackages.isNotEmpty()
    val caReady = caStatus.isReadyForMitm || safeLsposedReady

    val readySteps = listOf(
        rootStatus == RootStatus.GRANTED,
        caReady,
        xposedStatus.isServiceBound,
        daemonState.running,
    ).count { it }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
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
                        onClick = { viewModel.refreshDiagnostics() },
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
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item(key = "readiness_hero") {
                SetupReadinessHero(
                    readySteps = readySteps,
                    totalSteps = 4,
                    daemonRunning = daemonState.running,
                    onToggleEngine = { viewModel.toggleRootEngine() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 720.dp)
                        .padding(bottom = 10.dp),
                )
            }

            item(key = "steps_header") {
                SectionHeader(
                    title = stringResource(R.string.setup_section_steps),
                    trailing = "$readySteps / 4",
                    modifier = Modifier.widthIn(max = 720.dp),
                )
            }

            item(key = "step_checklist") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 720.dp),
                    verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                ) {
                    SetupChecklistRow(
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
                        isReady = rootStatus == RootStatus.GRANTED,
                        isLoading = rootStatus == RootStatus.CHECKING,
                        testTag = "setup_step_root",
                        onClick = { viewModel.refreshDiagnostics() },
                    )

                    val caDiagSummary = when {
                        safeLsposedReady ->
                            "Safe LSPosed in-memory CA active (${xposedStatus.scopedPackages.size} scoped apps • ${caStatus.hashFilename})"
                        caStatus.lastError != null -> "Error: ${caStatus.lastError}"
                        caStatus.trustedInZygote && caStatus.installedInApex ->
                            "APEX + Zygote verified (${caStatus.hashFilename})"
                        caStatus.trustedInAppTrustStore ->
                            "Verified in TrustStore (${caStatus.hashFilename})"
                        caStatus.installedInApex || caStatus.installedInSystem ->
                            "Mounted (${caStatus.hashFilename}) — restart target app to trust"
                        xposedStatus.isServiceBound && xposedStatus.caSyncedToLsposed ->
                            "CA synced to LSPosed — select target apps in LSPosed Manager"
                        else -> stringResource(R.string.setup_step2_fail)
                    }

                    SetupChecklistRow(
                        index = 1,
                        count = 4,
                        icon = Icons.Outlined.VerifiedUser,
                        shapeKind = ExpressiveShapeKind.CLOVER_4,
                        title = stringResource(R.string.setup_step2_title),
                        summary = caDiagSummary,
                        isReady = caReady,
                        isLoading = false,
                        testTag = "setup_step_ca",
                        onClick = {
                            if (xposedStatus.isServiceBound) {
                                viewModel.syncCaToLsposed()
                            } else {
                                viewModel.installSystemCa(prefs.bootCaScriptEnabled)
                            }
                        },
                    )

                    SetupChecklistRow(
                        index = 2,
                        count = 4,
                        icon = Icons.Outlined.Extension,
                        shapeKind = ExpressiveShapeKind.GEM,
                        title = stringResource(R.string.setup_step3_title),
                        summary = if (xposedStatus.isServiceBound) {
                            stringResource(
                                R.string.setup_step3_ok,
                                xposedStatus.frameworkName.ifBlank { "LSPosed" },
                                xposedStatus.frameworkVersion.ifBlank { "API 102" },
                                xposedStatus.scopedPackages.size,
                            )
                        } else {
                            stringResource(R.string.setup_step3_fail)
                        },
                        isReady = xposedStatus.isServiceBound && xposedStatus.scopedPackages.isNotEmpty(),
                        isLoading = false,
                        testTag = "setup_step_lsposed",
                        onClick = { viewModel.openLSPosedManager() },
                    )

                    SetupChecklistRow(
                        index = 3,
                        count = 4,
                        icon = Icons.Outlined.Shield,
                        shapeKind = ExpressiveShapeKind.COOKIE_4,
                        title = stringResource(R.string.setup_step4_title),
                        summary = if (daemonState.running) {
                            stringResource(R.string.setup_step4_ok, daemonState.pid, prefs.proxyPort, prefs.dnsPort)
                        } else {
                            daemonState.lastError ?: stringResource(R.string.setup_step4_fail)
                        },
                        isReady = daemonState.running,
                        isLoading = false,
                        testTag = "setup_step_daemon",
                        onClick = { viewModel.toggleRootEngine() },
                    )
                }
            }

            item(key = "ca_tools_header") {
                SectionHeader(
                    title = stringResource(R.string.setup_section_ca_tools),
                    modifier = Modifier
                        .widthIn(max = 720.dp)
                        .padding(top = 12.dp),
                )
            }

            item(key = "ca_tools_group") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 720.dp),
                    verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                ) {
                    SegmentedSwitchRow(
                        title = stringResource(R.string.ca_boot_script),
                        summary = stringResource(R.string.ca_boot_script_summary),
                        checked = prefs.bootCaScriptEnabled,
                        onCheckedChange = { enabled -> viewModel.installSystemCa(enabled) },
                        leadingContent = { Icon(Icons.Outlined.Security, contentDescription = null) },
                        index = 0,
                        count = 6,
                        modifier = Modifier.testTag("setup_boot_ca_switch"),
                    )

                    SegmentedSwitchRow(
                        title = stringResource(R.string.setting_boot_firewall),
                        summary = stringResource(R.string.setting_boot_firewall_summary),
                        checked = prefs.bootDaemonEnabled,
                        onCheckedChange = viewModel::setBootDaemonEnabled,
                        leadingContent = { Icon(Icons.Outlined.Shield, contentDescription = null) },
                        index = 1,
                        count = 6,
                        modifier = Modifier.testTag("setup_boot_fw_switch"),
                    )

                    SegmentedListItem(
                        index = 2,
                        count = 6,
                        onClick = { viewModel.installSystemCa(prefs.bootCaScriptEnabled) },
                        leadingContent = { Icon(Icons.Outlined.VerifiedUser, contentDescription = null) },
                        supportingContent = {
                            Text(
                                text = "Hash ${caStatus.hashFilename.ifBlank { "pending" }} • API ${caStatus.androidApi} • Zygote ${if (caStatus.trustedInZygote) "OK" else "Pending"}",
                                style = MonoCodeStyle,
                            )
                        },
                        headline = { Text(stringResource(R.string.ca_install_apex)) },
                        modifier = Modifier.testTag("ca_install_button"),
                    )

                    SegmentedListItem(
                        index = 3,
                        count = 6,
                        onClick = {
                            scope.launch {
                                val pem = viewModel.getCaCertPem()
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "application/x-pem-file"
                                    putExtra(Intent.EXTRA_SUBJECT, "BigEye Root CA")
                                    putExtra(Intent.EXTRA_TEXT, pem)
                                }
                                context.startActivity(Intent.createChooser(intent, "Share BigEye Root CA"))
                            }
                        },
                        leadingContent = { Icon(Icons.Outlined.Share, contentDescription = null) },
                        headline = { Text(stringResource(R.string.setup_action_export_ca)) },
                        modifier = Modifier.testTag("ca_share_button"),
                    )

                    SegmentedListItem(
                        index = 4,
                        count = 6,
                        onClick = { viewModel.regenerateRootCa() },
                        leadingContent = { Icon(Icons.Outlined.Autorenew, contentDescription = null) },
                        headline = { Text(stringResource(R.string.ca_regenerate)) },
                        modifier = Modifier.testTag("ca_regenerate_button"),
                    )

                    SegmentedListItem(
                        index = 5,
                        count = 6,
                        onClick = { viewModel.removeSystemCa() },
                        leadingContent = {
                            Icon(
                                Icons.Outlined.DeleteOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                            )
                        },
                        headline = { Text(stringResource(R.string.ca_remove_apex)) },
                        modifier = Modifier.testTag("ca_remove_button"),
                    )
                }
            }

            item(key = "lsposed_header") {
                SectionHeader(
                    title = stringResource(R.string.section_lsposed_status),
                    trailing = "${xposedStatus.scopedPackages.size} scoped",
                    modifier = Modifier
                        .widthIn(max = 720.dp)
                        .padding(top = 12.dp),
                )
            }

            item(key = "lsposed_group") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 720.dp),
                    verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                ) {
                    SegmentedListItem(
                        index = 0,
                        count = 2,
                        onClick = { viewModel.openLSPosedManager() },
                        leadingContent = { Icon(Icons.AutoMirrored.Outlined.Launch, contentDescription = null) },
                        supportingContent = {
                            Text(
                                if (xposedStatus.isServiceBound) {
                                    "Connected to ${xposedStatus.frameworkName} ${xposedStatus.frameworkVersion}"
                                } else {
                                    "Open manager to enable BigEye and select target apps"
                                }
                            )
                        },
                        headline = { Text(stringResource(R.string.setup_action_open_lsposed)) },
                        modifier = Modifier.testTag("open_lsposed_button"),
                    )

                    SegmentedListItem(
                        index = 1,
                        count = 2,
                        leadingContent = { Icon(Icons.Outlined.Extension, contentDescription = null) },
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
                        headline = { Text(stringResource(R.string.lsposed_scope_title)) },
                    )
                }
            }

            item(key = "diag_header") {
                SectionHeader(
                    title = stringResource(R.string.setup_section_diagnostics),
                    modifier = Modifier
                        .widthIn(max = 720.dp)
                        .padding(top = 12.dp),
                )
            }

            item(key = "diag_row") {
                SegmentedListItem(
                    index = 0,
                    count = 1,
                    leadingContent = { Icon(Icons.Outlined.Terminal, contentDescription = null) },
                    supportingContent = {
                        Text(
                            text = diagnostics.ifBlank { "Tap Refresh to query live BIGEYE_NAT and BIGEYE_FILTER / BIGEYE_FILTER6 chains." },
                            style = MonoCodeStyle,
                        )
                    },
                    headline = { Text("Dual-Stack iptables Chains") },
                    modifier = Modifier.widthIn(max = 720.dp),
                )
            }
        }
    }
}

@Composable
private fun SetupReadinessHero(
    readySteps: Int,
    totalSteps: Int,
    daemonRunning: Boolean,
    onToggleEngine: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val allReady = readySteps == totalSteps
    val colors = MaterialTheme.colorScheme
    val spec = BigEyeMotion.effectsSpec<Color>()
    val container by animateColorAsState(
        if (allReady) colors.primaryContainer else colors.surfaceContainerHigh,
        spec,
        label = "setupHeroContainer",
    )
    val content by animateColorAsState(
        if (allReady) colors.onPrimaryContainer else colors.onSurface,
        spec,
        label = "setupHeroContent",
    )

    Card(
        modifier = modifier,
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = container, contentColor = content),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ShapedIcon(
                    icon = Icons.Outlined.Security,
                    shapeKind = ExpressiveShapeKind.COOKIE_9,
                    containerColor = if (allReady) colors.primary else colors.secondaryContainer,
                    contentColor = if (allReady) colors.onPrimary else colors.onSecondaryContainer,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (allReady) "Full Stack Ready" else if (daemonRunning) "Monitor Active" else "Environment Setup",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "$readySteps of $totalSteps components active",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            Button(
                onClick = onToggleEngine,
                colors = if (daemonRunning) {
                    ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError)
                } else {
                    ButtonDefaults.buttonColors()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("setup_engine_toggle_button"),
            ) {
                Icon(
                    imageVector = if (daemonRunning) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                    contentDescription = null,
                )
                Spacer(modifier = Modifier.padding(horizontal = 4.dp))
                Text(
                    if (daemonRunning) stringResource(R.string.action_stop_engine)
                    else stringResource(R.string.action_start_engine)
                )
            }
        }
    }
}

@Composable
private fun SetupChecklistRow(
    index: Int,
    count: Int,
    icon: ImageVector,
    shapeKind: ExpressiveShapeKind,
    title: String,
    summary: String,
    isReady: Boolean,
    isLoading: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    SegmentedListItem(
        index = index,
        count = count,
        onClick = onClick,
        leadingContent = {
            ShapedIcon(
                icon = icon,
                shapeKind = shapeKind,
                containerColor = if (isReady) colors.secondaryContainer else colors.surfaceContainerHighest,
                contentColor = if (isReady) colors.onSecondaryContainer else colors.onSurfaceVariant,
            )
        },
        supportingContent = {
            Text(summary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        },
        trailingContent = {
            FadeThrough(isLoading to isReady, kind = { it }) { (loading, ready) ->
                if (loading) {
                    BigEyeLoadingIndicator(Modifier.size(28.dp))
                } else if (ready) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = "Ready",
                        tint = colors.secondary,
                    )
                } else {
                    FilledTonalButton(onClick = onClick) {
                        Text("Configure")
                    }
                }
            }
        },
        headline = { Text(title) },
        modifier = Modifier.testTag(testTag),
    )
}
