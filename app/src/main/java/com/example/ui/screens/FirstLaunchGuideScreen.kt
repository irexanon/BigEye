package com.example.ui.screens

import androidx.activity.compose.PredictiveBackHandler
import kotlinx.coroutines.CancellationException
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.Launch
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.QueryStats
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.root.RootStatus
import com.example.ui.common.BigEyeFlexibleTopBar
import com.example.ui.common.BigEyeMotion
import com.example.ui.common.ExpressiveChecklistCard
import com.example.ui.common.ExpressiveShapeKind
import com.example.ui.common.Reveal
import com.example.ui.common.SectionHeader
import com.example.ui.common.SegmentedGap
import com.example.ui.common.SegmentedListItem
import com.example.ui.common.SegmentedSwitchRow
import com.example.ui.common.ShapedIcon
import com.example.ui.common.SmallBadge
import com.example.ui.common.hasUsageAccessPermission
import com.example.ui.common.openUsageAccessSettings
import com.example.ui.viewmodel.ShellViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FirstLaunchGuideScreen(
    viewModel: ShellViewModel,
) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    var showOptionalHttps by rememberSaveable { mutableStateOf(false) }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val rootStatus = state.rootStatus
    val caStatus = state.caStatus
    val xposedStatus = state.xposedStatus
    val prefs = state.preferences

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var usageAccessGranted by remember { mutableStateOf(hasUsageAccessPermission(context)) }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                usageAccessGranted = hasUsageAccessPermission(context)
                viewModel.refreshDiagnostics()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    PredictiveBackHandler(enabled = step > 0) { progress ->
        try {
            progress.collect { }
            step = (step - 1).coerceAtLeast(0)
        } catch (_: CancellationException) {
            // Back gesture cancelled — stay on current step
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            BigEyeFlexibleTopBar(
                title = { Text(stringResource(R.string.onboarding_title)) },
                subtitle = stringResource(R.string.onboarding_step_counter, step + 1, 3),
                compact = true,
                actions = {
                    TextButton(
                        onClick = { viewModel.completeOnboarding() },
                        modifier = Modifier.testTag("onboarding_skip_button"),
                    ) {
                        Text(stringResource(R.string.onboarding_skip))
                    }
                },
            )
        },
        bottomBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (step > 0) {
                    TextButton(
                        onClick = { step -= 1 },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("onboarding_back_button"),
                    ) {
                        Text(stringResource(R.string.cd_back))
                    }
                } else {
                    Spacer(Modifier.widthIn(min = 1.dp))
                }
                Button(
                    onClick = {
                        if (step < 2) {
                            step += 1
                        } else {
                            viewModel.completeOnboarding()
                        }
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("onboarding_next_button"),
                ) {
                    Text(
                        if (step < 2) stringResource(R.string.onboarding_continue)
                        else stringResource(R.string.onboarding_finish)
                    )
                    Spacer(Modifier.padding(horizontal = 4.dp))
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val animatedProgress by animateFloatAsState(
                targetValue = (step + 1) / 3f,
                animationSpec = BigEyeMotion.spatialSpec(),
                label = "onboardingProgress",
            )
            LinearProgressIndicator(
                progress = { animatedProgress },
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )

            AnimatedContent(
                targetState = step,
                transitionSpec = {
                    val forward = targetState >= initialState
                    val slideIn = slideInHorizontally(BigEyeMotion.spatialSpec<IntOffset>()) { w ->
                        if (forward) w / 3 else -w / 3
                    } + fadeIn(BigEyeMotion.effectsSpec())
                    val slideOut = slideOutHorizontally(BigEyeMotion.fastSpatialSpec<IntOffset>()) { w ->
                        if (forward) -w / 4 else w / 4
                    } + fadeOut(BigEyeMotion.fastEffectsSpec())
                    slideIn togetherWith slideOut using SizeTransform(clip = false) { _, _ ->
                        BigEyeMotion.spatialSpec<IntSize>()
                    }
                },
                label = "onboardingStep",
                modifier = Modifier.fillMaxSize(),
            ) { currentStep ->
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    when (currentStep) {
                        0 -> {
                            item {
                                OnboardingHeroCard(
                                    icon = Icons.Outlined.AdminPanelSettings,
                                    shapeKind = ExpressiveShapeKind.COOKIE_9,
                                    title = stringResource(R.string.onboarding_step1_title),
                                    body = stringResource(R.string.onboarding_step1_body),
                                )
                            }
                            item {
                                SectionHeader(
                                    title = stringResource(R.string.setup_step1_title),
                                    modifier = Modifier.widthIn(max = 720.dp),
                                )
                            }
                            item {
                                val colors = MaterialTheme.colorScheme
                                ExpressiveChecklistCard(
                                    index = 0,
                                    count = 1,
                                    icon = Icons.Outlined.AdminPanelSettings,
                                    shapeKind = ExpressiveShapeKind.COOKIE_9,
                                    iconContainerColor = if (rootStatus == RootStatus.GRANTED) {
                                        colors.primaryContainer
                                    } else {
                                        colors.surfaceContainerHighest
                                    },
                                    iconContentColor = if (rootStatus == RootStatus.GRANTED) {
                                        colors.onPrimaryContainer
                                    } else {
                                        colors.onSurfaceVariant
                                    },
                                    title = when (rootStatus) {
                                        RootStatus.GRANTED -> stringResource(R.string.status_root_granted)
                                        RootStatus.CHECKING -> stringResource(R.string.status_root_checking)
                                        RootStatus.DENIED -> stringResource(R.string.status_root_denied)
                                    },
                                    summary = when (rootStatus) {
                                        RootStatus.GRANTED -> stringResource(R.string.setup_step1_ok)
                                        RootStatus.CHECKING -> stringResource(R.string.status_root_checking_summary)
                                        RootStatus.DENIED -> stringResource(R.string.setup_step1_fail)
                                    },
                                    isBusy = rootStatus == RootStatus.CHECKING,
                                    badge = when (rootStatus) {
                                        RootStatus.GRANTED -> {
                                            {
                                                SmallBadge(
                                                    text = stringResource(R.string.status_chip_on),
                                                    containerColor = colors.primaryContainer,
                                                    contentColor = colors.onPrimaryContainer,
                                                    leadingIcon = Icons.Filled.CheckCircle,
                                                )
                                            }
                                        }
                                        RootStatus.DENIED -> {
                                            {
                                                SmallBadge(
                                                    text = stringResource(R.string.status_chip_failed),
                                                    containerColor = colors.errorContainer,
                                                    contentColor = colors.onErrorContainer,
                                                    leadingIcon = Icons.Outlined.ErrorOutline,
                                                )
                                            }
                                        }
                                        RootStatus.CHECKING -> null
                                    },
                                    actionLabel = if (rootStatus == RootStatus.DENIED) {
                                        stringResource(R.string.action_grant_root)
                                    } else {
                                        null
                                    },
                                    onAction = if (rootStatus == RootStatus.DENIED) {
                                        { viewModel.refreshDiagnostics() }
                                    } else {
                                        null
                                    },
                                    onClick = { viewModel.refreshDiagnostics() },
                                    modifier = Modifier
                                        .widthIn(max = 720.dp)
                                        .testTag("onboarding_root_row"),
                                )
                            }
                        }

                        1 -> {
                            item {
                                OnboardingHeroCard(
                                    icon = Icons.Outlined.Radar,
                                    shapeKind = ExpressiveShapeKind.CLOVER_4,
                                    title = stringResource(R.string.onboarding_step2_title),
                                    body = stringResource(R.string.onboarding_step2_body),
                                )
                            }
                            item {
                                SectionHeader(
                                    title = stringResource(R.string.onboarding_usage_access_header),
                                    modifier = Modifier.widthIn(max = 720.dp),
                                )
                            }
                            item {
                                val colors = MaterialTheme.colorScheme
                                ExpressiveChecklistCard(
                                    index = 0,
                                    count = 1,
                                    icon = Icons.Outlined.QueryStats,
                                    shapeKind = ExpressiveShapeKind.COOKIE_4,
                                    iconContainerColor = if (usageAccessGranted) {
                                        colors.primaryContainer
                                    } else {
                                        colors.surfaceContainerHighest
                                    },
                                    iconContentColor = if (usageAccessGranted) {
                                        colors.onPrimaryContainer
                                    } else {
                                        colors.onSurfaceVariant
                                    },
                                    title = stringResource(R.string.onboarding_usage_access_title),
                                    summary = if (usageAccessGranted) {
                                        stringResource(R.string.onboarding_usage_access_granted)
                                    } else {
                                        stringResource(R.string.onboarding_usage_access_needed)
                                    },
                                    badge = {
                                        SmallBadge(
                                            text = if (usageAccessGranted) {
                                                stringResource(R.string.status_chip_on)
                                            } else {
                                                stringResource(R.string.status_chip_unsupported)
                                            },
                                            containerColor = if (usageAccessGranted) {
                                                colors.primaryContainer
                                            } else {
                                                colors.surfaceContainerHighest
                                            },
                                            contentColor = if (usageAccessGranted) {
                                                colors.onPrimaryContainer
                                            } else {
                                                colors.onSurfaceVariant
                                            },
                                            leadingIcon = if (usageAccessGranted) {
                                                Icons.Filled.CheckCircle
                                            } else {
                                                Icons.Outlined.RadioButtonUnchecked
                                            },
                                        )
                                    },
                                    actionLabel = if (!usageAccessGranted) {
                                        stringResource(R.string.onboarding_usage_access_action)
                                    } else {
                                        null
                                    },
                                    onAction = if (!usageAccessGranted) {
                                        { openUsageAccessSettings(context) }
                                    } else {
                                        null
                                    },
                                    onClick = { openUsageAccessSettings(context) },
                                    modifier = Modifier
                                        .widthIn(max = 720.dp)
                                        .padding(bottom = 8.dp)
                                        .testTag("onboarding_usage_access_row"),
                                )
                            }
                            item {
                                SectionHeader(
                                    title = stringResource(R.string.onboarding_passive_options),
                                    modifier = Modifier.widthIn(max = 720.dp),
                                )
                            }
                            item {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .widthIn(max = 720.dp),
                                    verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                                ) {
                                    SegmentedSwitchRow(
                                        title = stringResource(R.string.setting_passive_dns),
                                        summary = stringResource(R.string.setting_passive_dns_summary),
                                        checked = prefs.passiveDnsMonitor,
                                        onCheckedChange = viewModel::setPassiveDnsMonitor,
                                        leadingContent = { Icon(Icons.Outlined.Dns, contentDescription = null) },
                                        index = 0,
                                        count = 2,
                                        modifier = Modifier.testTag("onboarding_dns_switch"),
                                    )
                                    SegmentedSwitchRow(
                                        title = stringResource(R.string.setting_boot_firewall),
                                        summary = stringResource(R.string.setting_boot_firewall_summary),
                                        checked = prefs.bootDaemonEnabled,
                                        onCheckedChange = viewModel::setBootDaemonEnabled,
                                        leadingContent = { Icon(Icons.Outlined.Shield, contentDescription = null) },
                                        index = 1,
                                        count = 2,
                                        modifier = Modifier.testTag("onboarding_boot_fw_switch"),
                                    )
                                }
                            }
                        }

                        else -> {
                            item {
                                OnboardingHeroCard(
                                    icon = Icons.Outlined.Security,
                                    shapeKind = ExpressiveShapeKind.GEM,
                                    title = stringResource(R.string.onboarding_step3_title),
                                    body = stringResource(R.string.onboarding_step3_body),
                                )
                            }
                            item {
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
                                        leadingContent = {
                                            ShapedIcon(
                                                icon = Icons.Outlined.Radar,
                                                shapeKind = ExpressiveShapeKind.COOKIE_9,
                                            )
                                        },
                                        headline = { Text(stringResource(R.string.onboarding_ready_card1_title)) },
                                        supportingContent = { Text(stringResource(R.string.onboarding_ready_card1_body)) },
                                    )
                                    SegmentedListItem(
                                        index = 1,
                                        count = 3,
                                        leadingContent = {
                                            ShapedIcon(
                                                icon = Icons.Outlined.Block,
                                                shapeKind = ExpressiveShapeKind.CLOVER_4,
                                            )
                                        },
                                        headline = { Text(stringResource(R.string.onboarding_ready_card2_title)) },
                                        supportingContent = { Text(stringResource(R.string.onboarding_ready_card2_body)) },
                                    )
                                    SegmentedListItem(
                                        index = 2,
                                        count = 3,
                                        leadingContent = {
                                            ShapedIcon(
                                                icon = Icons.Outlined.LockOpen,
                                                shapeKind = ExpressiveShapeKind.GEM,
                                            )
                                        },
                                        headline = { Text(stringResource(R.string.onboarding_ready_card3_title)) },
                                        supportingContent = { Text(stringResource(R.string.onboarding_ready_card3_body)) },
                                    )
                                }
                            }
                            item {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .widthIn(max = 720.dp),
                                    verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                                ) {
                                    SegmentedListItem(
                                        index = 0,
                                        count = if (showOptionalHttps) 3 else 1,
                                        onClick = { showOptionalHttps = !showOptionalHttps },
                                        headline = { Text(stringResource(R.string.onboarding_optional_mitm_expand)) },
                                        leadingContent = { Icon(Icons.Outlined.VerifiedUser, contentDescription = null) },
                                        trailingContent = {
                                            Icon(
                                                imageVector = if (showOptionalHttps) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                                contentDescription = stringResource(R.string.cd_expand),
                                            )
                                        },
                                        modifier = Modifier.testTag("onboarding_expand_https_row"),
                                    )
                                    Reveal(visible = showOptionalHttps) {
                                        Column(verticalArrangement = Arrangement.spacedBy(SegmentedGap)) {
                                            val caError = caStatus.lastError
                                            SegmentedListItem(
                                                index = 1,
                                                count = 3,
                                                onClick = { viewModel.installSystemCa(prefs.bootCaScriptEnabled) },
                                                headline = { Text(stringResource(R.string.ca_install_apex)) },
                                                supportingContent = {
                                                    Text(
                                                        when {
                                                            !caError.isNullOrBlank() -> caError
                                                            caStatus.isReadyForMitm -> stringResource(
                                                                R.string.setup_step2_ok,
                                                                caStatus.hashFilename,
                                                            )
                                                            else -> stringResource(R.string.setup_step2_fail)
                                                        }
                                                    )
                                                },
                                                leadingContent = {
                                                    Icon(Icons.Outlined.VerifiedUser, contentDescription = null)
                                                },
                                                trailingContent = {
                                                    if (caStatus.isReadyForMitm) {
                                                        Icon(
                                                            Icons.Filled.CheckCircle,
                                                            contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.primary,
                                                        )
                                                    }
                                                },
                                                modifier = Modifier.testTag("onboarding_mount_ca_row"),
                                            )
                                            SegmentedListItem(
                                                index = 2,
                                                count = 3,
                                                onClick = { viewModel.openLSPosedManager() },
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
                                                            stringResource(R.string.setup_step3_fail)
                                                        }
                                                    )
                                                },
                                                leadingContent = {
                                                    Icon(Icons.Outlined.Extension, contentDescription = null)
                                                },
                                                trailingContent = {
                                                    Icon(Icons.AutoMirrored.Outlined.Launch, contentDescription = null)
                                                },
                                                modifier = Modifier.testTag("onboarding_lsposed_row"),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingHeroCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    shapeKind: ExpressiveShapeKind,
    title: String,
    body: String,
) {
    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 720.dp)
            .padding(bottom = 8.dp),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ShapedIcon(
                icon = icon,
                shapeKind = shapeKind,
                size = 46.dp,
                iconSize = 24.dp,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}
