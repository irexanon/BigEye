package com.example.ui.common

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected as semanticsSelected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.capture.ExportFormat
import kotlin.math.PI
import kotlin.math.sin

@Composable
fun <T> ConnectedButtonGroup(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    testTagPrefix: String = "connected_btn",
) {
    val haptic = LocalHapticFeedback.current
    val animEnabled = rememberAnimationsEnabled()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEachIndexed { idx, (value, label) ->
            val isSelected = value == selected
            val interactionSource = remember { MutableInteractionSource() }
            val pressed by interactionSource.collectIsPressedAsState()

            val startCorner by animateDpAsState(
                targetValue = if (idx == 0 || isSelected) 24.dp else 4.dp,
                animationSpec = BigEyeMotion.spatialSpec(),
                label = "btnStartCorner_$idx",
            )
            val endCorner by animateDpAsState(
                targetValue = if (idx == options.lastIndex || isSelected) 24.dp else 4.dp,
                animationSpec = BigEyeMotion.spatialSpec(),
                label = "btnEndCorner_$idx",
            )
            val weight by animateFloatAsState(
                targetValue = if (isSelected && options.size > 1) 1.22f else 1f,
                animationSpec = BigEyeMotion.spatialSpec(),
                label = "btnWeight_$idx",
            )
            val pressScale by animateFloatAsState(
                targetValue = if (pressed && animEnabled) 0.96f else 1f,
                animationSpec = BigEyeMotion.fastSpatialSpec(),
                label = "btnScale_$idx",
            )
            val bgColor by animateColorAsState(
                targetValue = if (isSelected) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainerHigh,
                animationSpec = BigEyeMotion.effectsSpec(),
                label = "btnBg_$idx",
            )
            val fgColor by animateColorAsState(
                targetValue = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
                else MaterialTheme.colorScheme.onSurfaceVariant,
                animationSpec = BigEyeMotion.effectsSpec(),
                label = "btnFg_$idx",
            )

            val shape = RoundedCornerShape(
                topStart = startCorner,
                bottomStart = startCorner,
                topEnd = endCorner,
                bottomEnd = endCorner,
            )
            Surface(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onSelect(value)
                },
                interactionSource = interactionSource,
                shape = shape,
                color = bgColor,
                contentColor = fgColor,
                modifier = Modifier
                    .weight(weight)
                    .heightIn(min = 48.dp)
                    .graphicsLayer {
                        scaleX = pressScale
                        scaleY = pressScale
                    }
                    .semantics {
                        semanticsSelected = isSelected
                        role = Role.Tab
                    }
                    .testTag("${testTagPrefix}_$idx"),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
fun SplitExportButton(
    onSelectFormat: (ExportFormat) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    emphasized: Boolean = true,
    primaryLabel: String = stringResource(R.string.action_export_pcapng),
    testTag: String = "split_export_button",
) {
    var expanded by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val btnColors = if (emphasized && enabled) {
        ButtonDefaults.buttonColors(
            containerColor = colors.primary,
            contentColor = colors.onPrimary,
        )
    } else {
        ButtonDefaults.buttonColors(
            containerColor = colors.surfaceContainerHigh,
            contentColor = colors.onSurfaceVariant,
            disabledContainerColor = colors.surfaceContainer,
            disabledContentColor = colors.onSurfaceVariant.copy(alpha = 0.55f),
        )
    }
    Box(modifier = modifier) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = { onSelectFormat(ExportFormat.PCAPNG) },
                enabled = enabled,
                colors = btnColors,
                shape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp, topEnd = 4.dp, bottomEnd = 4.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag(testTag),
            ) {
                Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(primaryLabel, maxLines = 1, softWrap = false)
            }
            Button(
                onClick = { expanded = true },
                enabled = enabled,
                colors = btnColors,
                shape = RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp, topEnd = 24.dp, bottomEnd = 24.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .widthIn(min = 48.dp)
                    .testTag("${testTag}_menu"),
            ) {
                Icon(
                    Icons.Outlined.KeyboardArrowDown,
                    contentDescription = stringResource(R.string.cd_export_formats),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.export_format_pcapng)) },
                onClick = {
                    expanded = false
                    onSelectFormat(ExportFormat.PCAPNG)
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.export_format_har)) },
                onClick = {
                    expanded = false
                    onSelectFormat(ExportFormat.HAR)
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.export_format_csv)) },
                onClick = {
                    expanded = false
                    onSelectFormat(ExportFormat.CSV)
                },
            )
        }
    }
}

@Composable
fun WavyCaptureBar(
    sentBytes: Long,
    receivedBytes: Long,
    isCapturing: Boolean,
    modifier: Modifier = Modifier,
) {
    val animEnabled = rememberAnimationsEnabled()
    val phase = if (isCapturing && animEnabled) {
        val transition = rememberInfiniteTransition(label = "captureWave")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2400, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "wavePhase",
        ).value
    } else {
        0f
    }

    val total = (sentBytes + receivedBytes).coerceAtLeast(1L)
    val rawSentFraction = if (sentBytes + receivedBytes == 0L) 0.5f
    else (sentBytes.toFloat() / total.toFloat()).coerceIn(0.06f, 0.94f)
    val sentFraction by animateFloatAsState(
        targetValue = rawSentFraction,
        animationSpec = BigEyeMotion.spatialSpec(),
        label = "wavySplitFraction",
    )
    val sentColor = MaterialTheme.colorScheme.tertiary
    val recvColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val desc = stringResource(
        R.string.cd_sent_received_bar,
        formatBytes(sentBytes),
        formatBytes(receivedBytes),
    )

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(14.dp)
            .semantics { contentDescription = desc },
    ) {
        val midY = size.height / 2f
        val strokeW = 5.dp.toPx()
        val amp = if (isCapturing && animEnabled) 2.2.dp.toPx() else 0f
        val splitX = size.width * sentFraction

        if (sentBytes + receivedBytes == 0L && !isCapturing) {
            drawLine(
                color = trackColor,
                start = Offset(strokeW / 2f, midY),
                end = Offset(size.width - strokeW / 2f, midY),
                strokeWidth = strokeW,
                cap = StrokeCap.Round,
            )
            return@Canvas
        }

        fun buildWavePath(startX: Float, endX: Float): Path {
            val path = Path()
            val span = (endX - startX).coerceAtLeast(1f)
            val steps = (span / 6f).toInt().coerceIn(8, 80)
            for (i in 0..steps) {
                val x = startX + span * (i.toFloat() / steps.toFloat())
                val y = midY + amp * sin((x / 24f) + phase)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            return path
        }

        val gap = 6.dp.toPx()
        val leftEnd = (splitX - gap / 2f).coerceAtLeast(strokeW)
        val rightStart = (splitX + gap / 2f).coerceAtMost(size.width - strokeW)

        drawPath(
            path = buildWavePath(strokeW / 2f, leftEnd),
            color = sentColor,
            style = Stroke(width = strokeW, cap = StrokeCap.Round),
        )
        drawPath(
            path = buildWavePath(rightStart, size.width - strokeW / 2f),
            color = recvColor,
            style = Stroke(width = strokeW, cap = StrokeCap.Round),
        )
    }
}

@Composable
fun MorphingCaptureFab(
    isPausedOrStopped: Boolean,
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = if (isPausedOrStopped) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiaryContainer,
    contentColor: Color = if (isPausedOrStopped) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onTertiaryContainer,
) {
    val animEnabled = rememberAnimationsEnabled()
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val corner by animateDpAsState(
        targetValue = if (isPausedOrStopped) 28.dp else 16.dp,
        animationSpec = BigEyeMotion.spatialSpec(),
        label = "fabMorphCorner",
    )
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && animEnabled) 0.93f else 1f,
        animationSpec = BigEyeMotion.fastSpatialSpec(),
        label = "fabPressScale",
    )
    FloatingActionButton(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(corner),
        containerColor = containerColor,
        contentColor = contentColor,
        modifier = modifier
            .size(64.dp)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            },
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(28.dp),
        )
    }
}

@Composable
fun FloatingActionToolbar(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        tonalElevation = 3.dp,
        shadowElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

@Composable
fun PeriodChip(
    label: String,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    InputChip(
        selected = true,
        onClick = onClear,
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingIcon = {
            Icon(
                imageVector = Icons.Outlined.Clear,
                contentDescription = stringResource(R.string.cd_clear),
                modifier = Modifier.size(16.dp),
            )
        },
        modifier = modifier,
    )
}

@Composable
fun SensitiveExportWarningDialog(
    format: ExportFormat,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            ShapedIcon(
                icon = Icons.Outlined.WarningAmber,
                shapeKind = ExpressiveShapeKind.COOKIE_9,
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        },
        title = { Text(stringResource(R.string.export_warning_title, format.label)) },
        text = { Text(stringResource(R.string.export_warning_body)) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                modifier = Modifier.testTag("confirm_export_button"),
            ) {
                Text(stringResource(R.string.action_export_anyway))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
fun PinningBypassWarningDialog(
    appName: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            ShapedIcon(
                icon = Icons.Outlined.WarningAmber,
                shapeKind = ExpressiveShapeKind.COOKIE_9,
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            )
        },
        title = { Text(stringResource(R.string.pinning_warning_title)) },
        text = { Text(stringResource(R.string.pinning_warning_body, appName)) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
                modifier = Modifier.testTag("confirm_pinning_bypass"),
            ) {
                Text(stringResource(R.string.action_enable_bypass))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}
