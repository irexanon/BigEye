package com.example.ui.common

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize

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

val LocalAnimationsEnabled = compositionLocalOf { true }

@Composable
fun ProvideAnimationsEnabled(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val resolver = context.contentResolver
    fun readScale(): Boolean = runCatching {
        Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    }.getOrDefault(true)

    var enabled by remember(resolver) { mutableStateOf(readScale()) }

    DisposableEffect(resolver) {
        val uri = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                enabled = readScale()
            }
        }
        runCatching {
            if (uri != null) {
                resolver.registerContentObserver(uri, false, observer)
            }
        }
        onDispose {
            runCatching { resolver.unregisterContentObserver(observer) }
        }
    }

    CompositionLocalProvider(LocalAnimationsEnabled provides enabled, content = content)
}

@Composable
fun rememberAnimationsEnabled(): Boolean = LocalAnimationsEnabled.current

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
