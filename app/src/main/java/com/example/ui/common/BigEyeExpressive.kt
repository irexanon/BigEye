package com.example.ui.common

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SizeTransform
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.R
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

enum class ExpressiveShapeKind {
    COOKIE_9,
    CLOVER_4,
    GEM,
    COOKIE_4,
}

val SegmentedGap: Dp = 2.dp

fun expressivePolygonShape(kind: ExpressiveShapeKind): Shape = GenericShape { size, _ ->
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
    val transition = rememberInfiniteTransition(label = "loadingSpin")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "spin",
    )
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
fun animatedSegmentShape(index: Int, count: Int, isExpanded: Boolean = false): Shape {
    val outer = 18.dp
    val inner = 4.dp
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
    val shape = animatedSegmentShape(index, count, isExpanded)
    val itemMod = modifier
        .fillMaxWidth()
        .clip(shape)
        .let {
            if (onClick != null || onLongClick != null) {
                it.combinedClickable(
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
        color = MaterialTheme.colorScheme.surfaceBright,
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

/**
 * Anchors a DropdownMenu near the user's finger position (Blocker-style TouchPointHolder).
 */
@Composable
fun TouchPointMenuBox(
    menuContent: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    var tapOffset by remember { mutableStateOf(Offset.Zero) }
    var boxHeightPx by remember { mutableStateOf(0) }
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current

    Box(
        modifier = modifier
            .onSizeChanged { boxHeightPx = it.height }
            .pointerInput(onClick) {
                detectTapGestures(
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
    val shape = animatedSegmentShape(index, count)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = { next ->
                    haptic.performHapticFeedback(
                        if (next) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff
                    )
                    onCheckedChange(next)
                },
            ),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceBright,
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

/**
 * BigBrother-style single compact top search bar with status bar inset, live search field,
 * optional contextual actions, and Settings icon with status badge.
 */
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
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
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
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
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
    height: Dp = 92.dp,
) {
    val colors = MaterialTheme.colorScheme
    val rxColor = colors.primary
    val txColor = colors.tertiary
    val blockedColor = colors.error
    val bandColor = colors.secondaryContainer
    val axisColor = colors.outlineVariant
    val haptic = LocalHapticFeedback.current

    val faded by animateFloatAsState(
        targetValue = if (selectedIndex != null) 0.28f else 1f,
        animationSpec = BigEyeMotion.effectsSpec(),
        label = "barFade",
    )

    val maxBytes = remember(buckets) {
        buckets.maxOfOrNull { it.sentBytes + it.receivedBytes }?.coerceAtLeast(1L) ?: 1L
    }
    val hasAnyBlocked = remember(buckets) { buckets.any { it.blockedCount > 0 } }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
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
                selectedIndex = selectedIndex,
                fadedAlpha = faded,
                maxBytes = maxBytes,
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
            ChartLegendDot(color = rxColor, label = stringResource(R.string.label_downloaded))
            ChartLegendDot(color = txColor, label = stringResource(R.string.label_uploaded))
            if (hasAnyBlocked) {
                ChartLegendDot(color = blockedColor, label = stringResource(R.string.label_blocked))
            }
        }
    }
}

private fun DrawScope.drawStackedBars(
    buckets: List<ActivityBucketUi>,
    selectedIndex: Int?,
    fadedAlpha: Float,
    maxBytes: Long,
    rxColor: Color,
    txColor: Color,
    blockedColor: Color,
    bandColor: Color,
    axisColor: Color,
) {
    if (buckets.isEmpty()) return
    val gap = 4.dp.toPx()
    val barWidth = ((size.width - gap * (buckets.size - 1)) / buckets.size).coerceAtLeast(2f)
    val radius = CornerRadius(minOf(4.dp.toPx(), barWidth / 2f))

    buckets.forEachIndexed { idx, bucket ->
        val x = idx * (barWidth + gap)
        val chosen = idx == selectedIndex
        if (chosen) {
            drawRoundRect(
                color = bandColor,
                topLeft = Offset(x - gap / 2f, 0f),
                size = Size(barWidth + gap, size.height),
                cornerRadius = CornerRadius(6.dp.toPx()),
            )
        }
        val alpha = if (selectedIndex == null || chosen) 1f else fadedAlpha
        val rxHeight = (bucket.receivedBytes.toFloat() / maxBytes.toFloat()) * (size.height - 8.dp.toPx())
        val txHeight = (bucket.sentBytes.toFloat() / maxBytes.toFloat()) * (size.height - 8.dp.toPx())

        var stackTop = size.height
        if (rxHeight > 0f) {
            val h = rxHeight.coerceAtLeast(3.dp.toPx())
            stackTop -= h
            drawRoundRect(
                color = rxColor,
                topLeft = Offset(x, stackTop),
                size = Size(barWidth, h),
                cornerRadius = radius,
                alpha = alpha,
            )
        }
        if (txHeight > 0f) {
            val h = txHeight.coerceAtLeast(3.dp.toPx())
            if (stackTop < size.height) stackTop -= 1.5.dp.toPx()
            stackTop = (stackTop - h).coerceAtLeast(0f)
            drawRoundRect(
                color = txColor,
                topLeft = Offset(x, stackTop),
                size = Size(barWidth, h),
                cornerRadius = radius,
                alpha = alpha,
            )
        }
        if (bucket.blockedCount > 0) {
            val h = 4.dp.toPx()
            if (stackTop < size.height) stackTop -= 1.5.dp.toPx()
            stackTop = (stackTop - h).coerceAtLeast(0f)
            drawRoundRect(
                color = blockedColor,
                topLeft = Offset(x, stackTop),
                size = Size(barWidth, h),
                cornerRadius = radius,
                alpha = alpha,
            )
        }
        if (rxHeight <= 0f && txHeight <= 0f && bucket.blockedCount <= 0) {
            drawRoundRect(
                color = axisColor.copy(alpha = 0.35f),
                topLeft = Offset(x, size.height - 2.dp.toPx()),
                size = Size(barWidth, 2.dp.toPx()),
                cornerRadius = radius,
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
                .clip(RoundedCornerShape(3.dp))
                .background(color),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
