package com.example.ui.common

import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.capture.ExportFormat
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

object BigEyeMotion {
    fun <T> spatialSpec(): FiniteAnimationSpec<T> = spring(
        dampingRatio = 0.72f,
        stiffness = Spring.StiffnessMediumLow,
    )

    fun <T> effectsSpec(): FiniteAnimationSpec<T> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMedium,
    )

    fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessHigh,
    )

    fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = spring(
        dampingRatio = 0.78f,
        stiffness = Spring.StiffnessMedium,
    )
}

@Composable
fun rememberAnimationsEnabled(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
        }.getOrDefault(true)
    }
}

enum class ExpressiveShapeKind {
    COOKIE_9,
    CLOVER_4,
    GEM,
    COOKIE_4,
    LEAF,
}

val SegmentedGap: Dp = 2.dp

val AlertContainerShape: Shape = RoundedCornerShape(
    topStart = 32.dp,
    topEnd = 12.dp,
    bottomEnd = 32.dp,
    bottomStart = 32.dp,
)

fun expressivePolygonShape(kind: ExpressiveShapeKind): Shape = when (kind) {
    ExpressiveShapeKind.LEAF -> RoundedCornerShape(
        topStart = 20.dp,
        topEnd = 6.dp,
        bottomEnd = 20.dp,
        bottomStart = 6.dp,
    )
    else -> GenericShape { size, _ ->
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h / 2f
        val r = minOf(w, h) / 2f
        when (kind) {
            ExpressiveShapeKind.COOKIE_9 -> buildScallopedPath(this, cx, cy, r, lobes = 9, depth = 0.13f)
            ExpressiveShapeKind.COOKIE_4 -> buildScallopedPath(this, cx, cy, r, lobes = 4, depth = 0.15f)
            ExpressiveShapeKind.CLOVER_4 -> buildScallopedPath(this, cx, cy, r, lobes = 4, depth = 0.24f)
            ExpressiveShapeKind.GEM -> buildScallopedPath(this, cx, cy, r, lobes = 6, depth = 0.08f)
            ExpressiveShapeKind.LEAF -> Unit
        }
    }
}

private fun buildScallopedPath(
    path: Path,
    cx: Float,
    cy: Float,
    radius: Float,
    lobes: Int,
    depth: Float,
) {
    val steps = lobes * 16
    for (i in 0..steps) {
        val angle = (2.0 * PI * i) / steps
        val wave = cos(lobes * angle).toFloat()
        val curR = radius * (1f - depth * (1f - wave) / 2f)
        val x = cx + curR * cos(angle).toFloat()
        val y = cy + curR * sin(angle).toFloat()
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
}

@Composable
fun ShapedIcon(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    shapeKind: ExpressiveShapeKind = ExpressiveShapeKind.COOKIE_9,
    size: Dp = 42.dp,
    iconSize: Dp = 20.dp,
    containerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
) {
    val shape = remember(shapeKind) { expressivePolygonShape(shapeKind) }
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(containerColor),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
fun BigEyeLoadingIndicator(modifier: Modifier = Modifier) {
    val animEnabled = rememberAnimationsEnabled()
    val angle = if (animEnabled) {
        val transition = rememberInfiniteTransition(label = "loadingSpin")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "spin",
        ).value
    } else {
        0f
    }
    val shape = remember { expressivePolygonShape(ExpressiveShapeKind.COOKIE_9) }
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .rotate(angle)
                .clip(shape)
                .background(MaterialTheme.colorScheme.primaryContainer),
        )
    }
}

/**
 * Expressive connected button group: unselected joints stay 4dp while the active option
 * springs wider and morphs into a 24dp pill with smooth color interpolation.
 */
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
        modifier = modifier.fillMaxWidth(),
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

/**
 * Split export button: primary action exports PCAPNG, trailing chevron opens HAR / CSV dropdown.
 * Both segments enforce >= 48dp touch targets.
 */
@Composable
fun SplitExportButton(
    onSelectFormat: (ExportFormat) -> Unit,
    modifier: Modifier = Modifier,
    primaryLabel: String = stringResource(R.string.action_export_pcapng),
    testTag: String = "split_export_button",
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = { onSelectFormat(ExportFormat.PCAPNG) },
                shape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp, topEnd = 4.dp, bottomEnd = 4.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag(testTag),
            ) {
                Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(primaryLabel, maxLines = 1)
            }
            Button(
                onClick = { expanded = true },
                shape = RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp, topEnd = 24.dp, bottomEnd = 24.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .widthIn(min = 48.dp)
                    .testTag("${testTag}_menu"),
            ) {
                Icon(
                    Icons.Outlined.KeyboardArrowDown,
                    contentDescription = stringResource(R.string.cd_export_formats),
                    modifier = Modifier.size(20.dp),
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

/**
 * Wavy progress bar showing Sent (tertiary amber) vs Received (primary emerald).
 * Animates gently ONLY while actively capturing and system animations are enabled.
 */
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

/**
 * Large morphing FAB whose corner radius transitions smoothly between circle (28dp) and squircle (16dp).
 */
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

/**
 * Floating bottom toolbar for primary contextual actions on App detail (Block, Deep capture).
 */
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
        shadowElevation = 4.dp,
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

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!trailing.isNullOrBlank()) {
            Text(
                text = trailing,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun BigEyeSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    TextField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Outlined.Clear, contentDescription = stringResource(R.string.cd_clear))
                }
            }
        },
        singleLine = true,
        shape = CircleShape,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag(testTag),
    )
}

@Composable
fun animatedSegmentShape(
    index: Int,
    count: Int,
    isExpanded: Boolean = false,
    isPressed: Boolean = false,
): Shape {
    val outer = if (isPressed) 18.dp else 24.dp
    val inner = if (isPressed) 14.dp else 4.dp
    val topRadius by animateDpAsState(
        targetValue = if (index == 0 || isExpanded) outer else inner,
        animationSpec = BigEyeMotion.fastSpatialSpec(),
        label = "topCorner",
    )
    val bottomRadius by animateDpAsState(
        targetValue = if (index == count - 1 || isExpanded) outer else inner,
        animationSpec = BigEyeMotion.fastSpatialSpec(),
        label = "bottomCorner",
    )
    return RoundedCornerShape(
        topStart = topRadius,
        topEnd = topRadius,
        bottomStart = bottomRadius,
        bottomEnd = bottomRadius,
    )
}

@Composable
fun SegmentedListItem(
    index: Int,
    count: Int,
    headline: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    isExpanded: Boolean = false,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    supportingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    val animEnabled = rememberAnimationsEnabled()
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && animEnabled && (onClick != null || onLongClick != null)) 0.985f else 1f,
        animationSpec = BigEyeMotion.fastSpatialSpec(),
        label = "segmentScale",
    )
    val shape = animatedSegmentShape(
        index = index,
        count = count,
        isExpanded = isExpanded,
        isPressed = pressed && animEnabled && (onClick != null || onLongClick != null),
    )
    val itemMod = modifier
        .fillMaxWidth()
        .graphicsLayer {
            scaleX = pressScale
            scaleY = pressScale
        }
        .clip(shape)
        .let {
            if (onClick != null || onLongClick != null) {
                it.combinedClickable(
                    interactionSource = interactionSource,
                    indication = androidx.compose.material3.ripple(),
                    onClick = { onClick?.invoke() },
                    onLongClick = onLongClick,
                )
            } else {
                it
            }
        }
    Surface(
        modifier = itemMod,
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        ListItem(
            headlineContent = headline,
            supportingContent = supportingContent,
            leadingContent = leadingContent,
            trailingContent = trailingContent,
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    }
}

@Composable
fun TouchPointMenuBox(
    menuContent: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    var isPressed by remember { mutableStateOf(false) }
    var tapOffset by remember { mutableStateOf(Offset.Zero) }
    var boxHeightPx by remember { mutableStateOf(0) }
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val animEnabled = rememberAnimationsEnabled()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed && animEnabled) 0.985f else 1f,
        animationSpec = BigEyeMotion.fastSpatialSpec(),
        label = "touchMenuScale",
    )

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .onSizeChanged { boxHeightPx = it.height }
            .pointerInput(onClick) {
                detectTapGestures(
                    onPress = {
                        isPressed = true
                        tryAwaitRelease()
                        isPressed = false
                    },
                    onTap = { onClick() },
                    onLongPress = { offset ->
                        tapOffset = offset
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        menuOpen = true
                    },
                )
            },
    ) {
        content()
        val dpOffset = with(density) {
            DpOffset(
                x = tapOffset.x.toDp(),
                y = (tapOffset.y - boxHeightPx).toDp(),
            )
        }
        DropdownMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
            offset = dpOffset,
        ) {
            menuContent { menuOpen = false }
        }
    }
}

@Composable
fun SegmentedSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    leadingContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    index: Int = 0,
    count: Int = 1,
    showThumbIcon: Boolean = true,
) {
    val haptic = LocalHapticFeedback.current
    val animEnabled = rememberAnimationsEnabled()
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && animEnabled) 0.985f else 1f,
        animationSpec = BigEyeMotion.fastSpatialSpec(),
        label = "switchRowScale",
    )
    val shape = animatedSegmentShape(index = index, count = count, isPressed = pressed && animEnabled)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(shape)
            .toggleable(
                value = checked,
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(),
                role = Role.Switch,
                onValueChange = { next ->
                    haptic.performHapticFeedback(
                        if (next) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff
                    )
                    onCheckedChange(next)
                },
            ),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        ListItem(
            headlineContent = { Text(title) },
            supportingContent = summary?.let { { Text(it) } },
            leadingContent = leadingContent,
            trailingContent = {
                Switch(
                    checked = checked,
                    onCheckedChange = null,
                    thumbContent = if (showThumbIcon) {
                        {
                            Icon(
                                imageVector = if (checked) Icons.Filled.Check else Icons.Filled.Close,
                                contentDescription = null,
                                modifier = Modifier.size(SwitchDefaults.IconSize),
                            )
                        }
                    } else {
                        null
                    },
                )
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    }
}

@Composable
fun BigEyeTopSearchHeader(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    testTag: String,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    settingsBadge: Boolean = false,
    extraActions: @Composable RowScope.() -> Unit = {},
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 720.dp)
                .heightIn(min = 52.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, end = 4.dp),
            ) {
                TextField(
                    value = query,
                    onValueChange = onQueryChange,
                    placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { onQueryChange("") }) {
                                Icon(Icons.Outlined.Clear, contentDescription = stringResource(R.string.cd_clear))
                            }
                        }
                    },
                    singleLine = true,
                    shape = CircleShape,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag(testTag),
                )
                extraActions()
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag("settings_button"),
                ) {
                    BadgedBox(
                        badge = {
                            if (settingsBadge) Badge()
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = stringResource(R.string.cd_settings),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BigEyeFlexibleTopBar(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    compact: Boolean = false,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    scrollBehavior: TopAppBarScrollBehavior? = null,
) {
    val barColors = TopAppBarDefaults.topAppBarColors(
        containerColor = MaterialTheme.colorScheme.background,
        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    )
    if (compact) {
        TopAppBar(
            modifier = modifier,
            title = {
                Column {
                    title()
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            },
            navigationIcon = navigationIcon,
            actions = actions,
            colors = barColors,
            scrollBehavior = scrollBehavior,
        )
    } else {
        MediumTopAppBar(
            modifier = modifier,
            title = {
                Column {
                    title()
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            },
            navigationIcon = navigationIcon,
            actions = actions,
            colors = barColors,
            scrollBehavior = scrollBehavior,
        )
    }
}

@Composable
fun <S> FadeThrough(
    state: S,
    kind: (S) -> Any?,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.TopStart,
    label: String = "fadeThrough",
    content: @Composable (S) -> Unit,
) {
    AnimatedContent(
        targetState = state,
        modifier = modifier,
        transitionSpec = {
            fadeIn(BigEyeMotion.effectsSpec()) togetherWith fadeOut(BigEyeMotion.fastEffectsSpec()) using
                SizeTransform(clip = false) { _, _ -> BigEyeMotion.spatialSpec<IntSize>() }
        },
        contentAlignment = contentAlignment,
        label = label,
        contentKey = kind,
    ) { shown ->
        content(shown)
    }
}

@Composable
fun Reveal(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable AnimatedVisibilityScope.() -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(BigEyeMotion.effectsSpec()) + expandVertically(BigEyeMotion.spatialSpec<IntSize>()),
        exit = fadeOut(BigEyeMotion.fastEffectsSpec()) + shrinkVertically(BigEyeMotion.fastSpatialSpec<IntSize>()),
        content = content,
    )
}

fun Modifier.animatedRow(scope: LazyItemScope): Modifier = with(scope) {
    animateItem(
        fadeInSpec = BigEyeMotion.effectsSpec(),
        placementSpec = BigEyeMotion.spatialSpec<IntOffset>(),
        fadeOutSpec = BigEyeMotion.fastEffectsSpec(),
    )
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
fun BadgedAppAvatar(
    packageName: String,
    appName: String,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    badgeIcon: ImageVector? = null,
    badgeWarning: Boolean = false,
) {
    Box(modifier = modifier) {
        AppIconAvatar(packageName = packageName, appName = appName, size = size)
        if (badgeIcon != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 4.dp, y = 4.dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(
                            if (badgeWarning) MaterialTheme.colorScheme.errorContainer
                            else MaterialTheme.colorScheme.secondaryContainer
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = badgeIcon,
                        contentDescription = null,
                        modifier = Modifier.size(12.dp),
                        tint = if (badgeWarning) MaterialTheme.colorScheme.onErrorContainer
                        else MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        }
    }
}

@Composable
fun OverlappingIconsRow(
    items: List<Pair<String, String>>,
    ringColor: Color,
    extraCount: Int,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Layout(
            content = {
                items.forEach { (pkg, name) ->
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .border(2.dp, ringColor, CircleShape),
                    ) {
                        AppIconAvatar(packageName = pkg, appName = name, size = 30.dp)
                    }
                }
            }
        ) { measurables, constraints ->
            val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0)) }
            if (placeables.isEmpty()) {
                return@Layout layout(0, 0) {}
            }
            val overlap = 8.dp.roundToPx()
            val width = (placeables.sumOf { it.width } - overlap * (placeables.size - 1)).coerceAtLeast(0)
            val height = placeables.maxOf { it.height }
            layout(width, height) {
                var x = 0
                placeables.forEachIndexed { idx, p ->
                    p.placeRelative(x, (height - p.height) / 2, zIndex = (placeables.size - idx).toFloat())
                    x += p.width - overlap
                }
            }
        }
        if (extraCount > 0) {
            Text(
                text = "+$extraCount",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}

data class ActivityBucketUi(
    val index: Int,
    val label: String,
    val sentBytes: Long,
    val receivedBytes: Long,
    val blockedCount: Int = 0,
    val startMs: Long = 0L,
    val endMs: Long = 0L,
)

@Composable
fun ExpressiveActivityChart(
    buckets: List<ActivityBucketUi>,
    selectedIndex: Int?,
    onSelectIndex: (Int?) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 96.dp,
) {
    val colors = MaterialTheme.colorScheme
    val rxColor = colors.primary
    val txColor = colors.tertiary
    val blockedColor = colors.error
    val bandColor = colors.secondaryContainer
    val axisColor = colors.outlineVariant
    val haptic = LocalHapticFeedback.current
    val animEnabled = rememberAnimationsEnabled()

    val entrance = remember { Animatable(if (animEnabled) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (animEnabled) {
            entrance.animateTo(1f, animationSpec = BigEyeMotion.spatialSpec())
        } else {
            entrance.snapTo(1f)
        }
    }

    val faded by animateFloatAsState(
        targetValue = if (selectedIndex != null) 0.28f else 1f,
        animationSpec = BigEyeMotion.effectsSpec(),
        label = "barFade",
    )

    val maxBytes = remember(buckets) {
        buckets.maxOfOrNull { it.sentBytes + it.receivedBytes }?.coerceAtLeast(1L) ?: 1L
    }
    val animProgress = List(buckets.size) { idx ->
        val rxTarget = buckets[idx].receivedBytes.toFloat() / maxBytes.toFloat()
        val txTarget = buckets[idx].sentBytes.toFloat() / maxBytes.toFloat()
        val rxFrac by animateFloatAsState(
            targetValue = rxTarget * entrance.value,
            animationSpec = BigEyeMotion.spatialSpec(),
            label = "chartRx_$idx",
        )
        val txFrac by animateFloatAsState(
            targetValue = txTarget * entrance.value,
            animationSpec = BigEyeMotion.spatialSpec(),
            label = "chartTx_$idx",
        )
        rxFrac to txFrac
    }
    val hasAnyBlocked = remember(buckets) { buckets.any { it.blockedCount > 0 } }
    val peakBucket = remember(buckets) {
        buckets.maxByOrNull { it.sentBytes + it.receivedBytes }
    }
    val totalSent = remember(buckets) { buckets.sumOf { it.sentBytes } }
    val totalRecv = remember(buckets) { buckets.sumOf { it.receivedBytes } }
    val chartSummary = if (peakBucket != null && (peakBucket.sentBytes + peakBucket.receivedBytes) > 0L) {
        stringResource(
            R.string.cd_chart_summary,
            formatBytes(totalSent),
            formatBytes(totalRecv),
            peakBucket.label,
            formatBytes(peakBucket.sentBytes + peakBucket.receivedBytes),
        )
    } else {
        stringResource(R.string.cd_chart_empty)
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .semantics { contentDescription = chartSummary }
                .pointerInput(buckets, selectedIndex) {
                    detectTapGestures { offset ->
                        if (buckets.isEmpty()) return@detectTapGestures
                        val idx = (offset.x / size.width * buckets.size).toInt().coerceIn(0, buckets.lastIndex)
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelectIndex(if (selectedIndex == idx) null else idx)
                    }
                },
        ) {
            drawStackedBars(
                buckets = buckets,
                animatedRatios = animProgress,
                selectedIndex = selectedIndex,
                fadedAlpha = faded,
                rxColor = rxColor,
                txColor = txColor,
                blockedColor = blockedColor,
                bandColor = bandColor,
                axisColor = axisColor,
            )
        }

        if (buckets.size >= 2) {
            val marks = remember(buckets.size) {
                listOf(0, buckets.size / 4, buckets.size / 2, buckets.size * 3 / 4, buckets.lastIndex).distinct()
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                marks.forEach { idx ->
                    Text(
                        text = buckets[idx].label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ChartLegendDot(color = txColor, label = stringResource(R.string.label_uploaded))
            ChartLegendDot(color = rxColor, label = stringResource(R.string.label_downloaded))
            if (hasAnyBlocked) {
                ChartLegendDot(color = blockedColor, label = stringResource(R.string.label_blocked))
            }
        }
    }
}

private fun DrawScope.drawStackedBars(
    buckets: List<ActivityBucketUi>,
    animatedRatios: List<Pair<Float, Float>>,
    selectedIndex: Int?,
    fadedAlpha: Float,
    rxColor: Color,
    txColor: Color,
    blockedColor: Color,
    bandColor: Color,
    axisColor: Color,
) {
    if (buckets.isEmpty()) return
    val gap = 4.dp.toPx()
    val barWidth = ((size.width - gap * (buckets.size - 1)) / buckets.size).coerceAtLeast(3f)
    val pillRadius = CornerRadius(barWidth / 2f)

    buckets.forEachIndexed { idx, bucket ->
        val x = idx * (barWidth + gap)
        val chosen = idx == selectedIndex
        if (chosen) {
            drawRoundRect(
                color = bandColor,
                topLeft = Offset(x - gap / 2f, 0f),
                size = Size(barWidth + gap, size.height),
                cornerRadius = CornerRadius(8.dp.toPx()),
            )
        }
        val alpha = if (selectedIndex == null || chosen) 1f else fadedAlpha
        val (rxRatio, txRatio) = animatedRatios.getOrElse(idx) { 0f to 0f }
        val usableH = (size.height - 8.dp.toPx()).coerceAtLeast(4f)
        val rxHeight = rxRatio * usableH
        val txHeight = txRatio * usableH

        var stackTop = size.height
        if (rxHeight > 0f && bucket.receivedBytes > 0L) {
            val h = rxHeight.coerceAtLeast(4.dp.toPx())
            stackTop -= h
            drawRoundRect(
                color = rxColor,
                topLeft = Offset(x, stackTop),
                size = Size(barWidth, h),
                cornerRadius = pillRadius,
                alpha = alpha,
            )
        }
        if (txHeight > 0f && bucket.sentBytes > 0L) {
            val h = txHeight.coerceAtLeast(4.dp.toPx())
            if (stackTop < size.height) stackTop -= 2.dp.toPx()
            stackTop = (stackTop - h).coerceAtLeast(0f)
            drawRoundRect(
                color = txColor,
                topLeft = Offset(x, stackTop),
                size = Size(barWidth, h),
                cornerRadius = pillRadius,
                alpha = alpha,
            )
        }
        if (bucket.blockedCount > 0) {
            val h = 4.dp.toPx()
            if (stackTop < size.height) stackTop -= 2.dp.toPx()
            stackTop = (stackTop - h).coerceAtLeast(0f)
            drawRoundRect(
                color = blockedColor,
                topLeft = Offset(x, stackTop),
                size = Size(barWidth, h),
                cornerRadius = pillRadius,
                alpha = alpha,
            )
        }
        if (rxHeight <= 0f && txHeight <= 0f && bucket.blockedCount <= 0) {
            drawRoundRect(
                color = axisColor.copy(alpha = 0.4f),
                topLeft = Offset(x, size.height - 2.dp.toPx()),
                size = Size(barWidth, 2.dp.toPx()),
                cornerRadius = pillRadius,
            )
        }
    }

    drawLine(
        color = axisColor,
        start = Offset(0f, size.height),
        end = Offset(size.width, size.height),
        strokeWidth = 1.dp.toPx(),
    )
}

@Composable
private fun ChartLegendDot(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
