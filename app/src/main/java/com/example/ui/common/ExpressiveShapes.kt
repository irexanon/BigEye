package com.example.ui.common

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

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
    val loadingDesc = stringResource(R.string.cd_loading)
    Box(
        modifier = modifier.semantics { contentDescription = loadingDesc },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .rotate(angle)
                .clip(shape)
                .background(MaterialTheme.colorScheme.primaryContainer),
        )
    }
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
