package com.example.ui.common

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R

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

    val prevLabel = stringResource(R.string.cd_select_previous_bar)
    val nextLabel = stringResource(R.string.cd_select_next_bar)
    val clearLabel = stringResource(R.string.cd_clear_bar_selection)

    val stepSelection: (Int) -> Boolean = { delta ->
        if (buckets.isEmpty()) {
            false
        } else {
            val base = selectedIndex ?: if (delta > 0) -1 else buckets.size
            val next = (base + delta).coerceIn(0, buckets.lastIndex)
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onSelectIndex(next)
            true
        }
    }

    val chartA11yActions = buildList {
        if (buckets.isNotEmpty()) {
            add(CustomAccessibilityAction(prevLabel) { stepSelection(-1) })
            add(CustomAccessibilityAction(nextLabel) { stepSelection(1) })
            if (selectedIndex != null) {
                add(
                    CustomAccessibilityAction(clearLabel) {
                        onSelectIndex(null)
                        true
                    }
                )
            }
        }
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .focusable()
                .onKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when (event.key) {
                        Key.DirectionLeft -> stepSelection(-1)
                        Key.DirectionRight -> stepSelection(1)
                        Key.Escape -> {
                            if (selectedIndex != null) {
                                onSelectIndex(null)
                                true
                            } else false
                        }
                        else -> false
                    }
                }
                .semantics {
                    contentDescription = chartSummary
                    customActions = chartA11yActions
                }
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
