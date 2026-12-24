package com.example.ui.common

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.prefs.FeatureGuideId

data class FeatureGuideStep(
    val title: String,
    val detail: String,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeatureGuideSheet(
    guideId: FeatureGuideId,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    confirmLabel: String? = null,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
    statusNote: String? = null,
    isWarningNote: Boolean = false,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val (icon, shapeKind, title, subtitle, steps, defaultConfirm) = when (guideId) {
        FeatureGuideId.DEEP_CAPTURE -> GuideSpec(
            icon = Icons.Outlined.LockOpen,
            shapeKind = ExpressiveShapeKind.GEM,
            title = stringResource(R.string.guide_deep_capture_title),
            subtitle = stringResource(R.string.guide_deep_capture_subtitle),
            steps = listOf(
                FeatureGuideStep(
                    stringResource(R.string.guide_deep_step1_title),
                    stringResource(R.string.guide_deep_step1_body),
                ),
                FeatureGuideStep(
                    stringResource(R.string.guide_deep_step2_title),
                    stringResource(R.string.guide_deep_step2_body),
                ),
                FeatureGuideStep(
                    stringResource(R.string.guide_deep_step3_title),
                    stringResource(R.string.guide_deep_step3_body),
                ),
            ),
            defaultConfirm = stringResource(R.string.guide_deep_confirm),
        )

        FeatureGuideId.GLOBAL_CAPTURE -> GuideSpec(
            icon = Icons.Outlined.Security,
            shapeKind = ExpressiveShapeKind.COOKIE_9,
            title = stringResource(R.string.guide_global_title),
            subtitle = stringResource(R.string.guide_global_subtitle),
            steps = listOf(
                FeatureGuideStep(
                    stringResource(R.string.guide_global_step1_title),
                    stringResource(R.string.guide_global_step1_body),
                ),
                FeatureGuideStep(
                    stringResource(R.string.guide_global_step2_title),
                    stringResource(R.string.guide_global_step2_body),
                ),
            ),
            defaultConfirm = stringResource(R.string.guide_global_confirm),
        )

        FeatureGuideId.LIVE_PCAP -> GuideSpec(
            icon = Icons.Outlined.Lan,
            shapeKind = ExpressiveShapeKind.CLOVER_4,
            title = stringResource(R.string.guide_pcap_title),
            subtitle = stringResource(R.string.guide_pcap_subtitle),
            steps = listOf(
                FeatureGuideStep(
                    stringResource(R.string.guide_pcap_step1_title),
                    stringResource(R.string.guide_pcap_step1_body),
                ),
                FeatureGuideStep(
                    stringResource(R.string.guide_pcap_step2_title),
                    stringResource(R.string.guide_pcap_step2_body),
                ),
                FeatureGuideStep(
                    stringResource(R.string.guide_pcap_step3_title),
                    stringResource(R.string.guide_pcap_step3_body),
                ),
            ),
            defaultConfirm = stringResource(R.string.guide_pcap_confirm),
        )

        FeatureGuideId.BOOT_PERSISTENCE -> GuideSpec(
            icon = Icons.Outlined.Shield,
            shapeKind = ExpressiveShapeKind.COOKIE_4,
            title = stringResource(R.string.guide_boot_title),
            subtitle = stringResource(R.string.guide_boot_subtitle),
            steps = listOf(
                FeatureGuideStep(
                    stringResource(R.string.guide_boot_step1_title),
                    stringResource(R.string.guide_boot_step1_body),
                ),
                FeatureGuideStep(
                    stringResource(R.string.guide_boot_step2_title),
                    stringResource(R.string.guide_boot_step2_body),
                ),
            ),
            defaultConfirm = stringResource(R.string.guide_boot_confirm),
        )

        FeatureGuideId.RULES_AND_BREAKPOINTS -> GuideSpec(
            icon = Icons.Outlined.Tune,
            shapeKind = ExpressiveShapeKind.CLOVER_4,
            title = stringResource(R.string.guide_rules_title),
            subtitle = stringResource(R.string.guide_rules_subtitle),
            steps = listOf(
                FeatureGuideStep(
                    stringResource(R.string.guide_rules_step1_title),
                    stringResource(R.string.guide_rules_step1_body),
                ),
                FeatureGuideStep(
                    stringResource(R.string.guide_rules_step2_title),
                    stringResource(R.string.guide_rules_step2_body),
                ),
                FeatureGuideStep(
                    stringResource(R.string.guide_rules_step3_title),
                    stringResource(R.string.guide_rules_step3_body),
                ),
            ),
            defaultConfirm = stringResource(R.string.guide_got_it),
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        FeatureGuideSheetBody(
            guideId = guideId,
            icon = icon,
            shapeKind = shapeKind,
            title = title,
            subtitle = subtitle,
            steps = steps,
            confirmLabel = confirmLabel ?: defaultConfirm,
            onConfirm = onConfirm,
            onDismiss = onDismiss,
            secondaryActionLabel = secondaryActionLabel,
            onSecondaryAction = onSecondaryAction,
            statusNote = statusNote,
            isWarningNote = isWarningNote,
        )
    }
}

@Composable
fun FeatureGuideSheetBody(
    guideId: FeatureGuideId,
    icon: ImageVector,
    shapeKind: ExpressiveShapeKind,
    title: String,
    subtitle: String,
    steps: List<FeatureGuideStep>,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
    statusNote: String? = null,
    isWarningNote: Boolean = false,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp)
            .navigationBarsPadding()
            .testTag("feature_guide_${guideId.name.lowercase()}"),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ShapedIcon(
                icon = icon,
                shapeKind = shapeKind,
                size = 52.dp,
                iconSize = 26.dp,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (!statusNote.isNullOrBlank()) {
            Surface(
                shape = AlertContainerShape,
                color = if (isWarningNote) MaterialTheme.colorScheme.tertiaryContainer
                else MaterialTheme.colorScheme.secondaryContainer,
                contentColor = if (isWarningNote) MaterialTheme.colorScheme.onTertiaryContainer
                else MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = if (isWarningNote) Icons.Outlined.WarningAmber else Icons.Outlined.Info,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = statusNote,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            steps.forEachIndexed { idx, step ->
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(26.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "${idx + 1}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = step.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = step.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        if (!secondaryActionLabel.isNullOrBlank() && onSecondaryAction != null) {
            FilledTonalButton(
                onClick = onSecondaryAction,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("guide_secondary_button"),
            ) {
                Text(secondaryActionLabel)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("guide_cancel_button"),
            ) {
                Text(stringResource(R.string.cancel))
            }
            Button(
                onClick = onConfirm,
                modifier = Modifier
                    .weight(1.4f)
                    .heightIn(min = 48.dp)
                    .testTag("guide_confirm_button"),
            ) {
                Text(confirmLabel)
            }
        }
        Spacer(Modifier.size(2.dp))
    }
}

private data class GuideSpec(
    val icon: ImageVector,
    val shapeKind: ExpressiveShapeKind,
    val title: String,
    val subtitle: String,
    val steps: List<FeatureGuideStep>,
    val defaultConfirm: String,
)

fun hasUsageAccessPermission(context: Context): Boolean {
    return runCatching {
        val appOps = context.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            @Suppress("DEPRECATION")
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        }
        mode == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)
}

fun openUsageAccessSettings(context: Context) {
    val targeted = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
        data = Uri.fromParts("package", context.packageName, null)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val fallback = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(targeted) }
        .onFailure { runCatching { context.startActivity(fallback) } }
}
