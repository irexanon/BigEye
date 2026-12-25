package com.example.ui.theme

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import com.example.data.prefs.ThemeMode

val BigEyeShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun BigEyeTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    useDynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val context = LocalContext.current
    val targetScheme = remember(context, useDynamicColor, darkTheme) {
        when {
            useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            }
            darkTheme -> BigEyeDarkColorScheme
            else -> BigEyeLightColorScheme
        }
    }

    val spec = remember { spring<Color>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow) }
    val animatedScheme = targetScheme.copy(
        primary = animateColorAsState(targetScheme.primary, spec, label = "themePrimary").value,
        onPrimary = animateColorAsState(targetScheme.onPrimary, spec, label = "themeOnPrimary").value,
        primaryContainer = animateColorAsState(targetScheme.primaryContainer, spec, label = "themePrimaryContainer").value,
        onPrimaryContainer = animateColorAsState(targetScheme.onPrimaryContainer, spec, label = "themeOnPrimaryContainer").value,
        secondary = animateColorAsState(targetScheme.secondary, spec, label = "themeSecondary").value,
        onSecondary = animateColorAsState(targetScheme.onSecondary, spec, label = "themeOnSecondary").value,
        secondaryContainer = animateColorAsState(targetScheme.secondaryContainer, spec, label = "themeSecondaryContainer").value,
        onSecondaryContainer = animateColorAsState(targetScheme.onSecondaryContainer, spec, label = "themeOnSecondaryContainer").value,
        tertiary = animateColorAsState(targetScheme.tertiary, spec, label = "themeTertiary").value,
        onTertiary = animateColorAsState(targetScheme.onTertiary, spec, label = "themeOnTertiary").value,
        tertiaryContainer = animateColorAsState(targetScheme.tertiaryContainer, spec, label = "themeTertiaryContainer").value,
        onTertiaryContainer = animateColorAsState(targetScheme.onTertiaryContainer, spec, label = "themeOnTertiaryContainer").value,
        background = animateColorAsState(targetScheme.background, spec, label = "themeBg").value,
        onBackground = animateColorAsState(targetScheme.onBackground, spec, label = "themeOnBg").value,
        surface = animateColorAsState(targetScheme.surface, spec, label = "themeSurface").value,
        onSurface = animateColorAsState(targetScheme.onSurface, spec, label = "themeOnSurface").value,
        onSurfaceVariant = animateColorAsState(targetScheme.onSurfaceVariant, spec, label = "themeOnSurfaceVariant").value,
        outline = animateColorAsState(targetScheme.outline, spec, label = "themeOutline").value,
        outlineVariant = animateColorAsState(targetScheme.outlineVariant, spec, label = "themeOutlineVariant").value,
        surfaceContainerLowest = animateColorAsState(targetScheme.surfaceContainerLowest, spec, label = "themeLowest").value,
        surfaceContainerLow = animateColorAsState(targetScheme.surfaceContainerLow, spec, label = "themeLow").value,
        surfaceContainer = animateColorAsState(targetScheme.surfaceContainer, spec, label = "themeContainer").value,
        surfaceContainerHigh = animateColorAsState(targetScheme.surfaceContainerHigh, spec, label = "themeHigh").value,
        surfaceContainerHighest = animateColorAsState(targetScheme.surfaceContainerHighest, spec, label = "themeHighest").value,
    )

    com.example.ui.common.ProvideAnimationsEnabled {
        MaterialTheme(
            colorScheme = animatedScheme,
            typography = BigEyeTypography,
            shapes = BigEyeShapes,
            content = content,
        )
    }
}

fun extractAppSeedColor(drawable: Drawable?): Color? {
    if (drawable == null) return null
    return runCatching {
        val safeDrawable = drawable.constantState?.newDrawable()?.mutate() ?: drawable.mutate()
        val bmp = if (safeDrawable is BitmapDrawable && safeDrawable.bitmap != null && !safeDrawable.bitmap.isRecycled) {
            val src = safeDrawable.bitmap
            val softwareSrc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && src.config == Bitmap.Config.HARDWARE) {
                src.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                src
            }
            if (softwareSrc == null) {
                null
            } else {
                val scaled = Bitmap.createScaledBitmap(softwareSrc, 24, 24, true)
                if (softwareSrc !== src && softwareSrc !== scaled) {
                    softwareSrc.recycle()
                }
                scaled
            }
        } else {
            val created = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(created)
            safeDrawable.setBounds(0, 0, canvas.width, canvas.height)
            safeDrawable.draw(canvas)
            created
        } ?: return@runCatching null

        try {
            var rSum = 0L
            var gSum = 0L
            var bSum = 0L
            var weightSum = 0L
            val hsl = FloatArray(3)

            for (y in 0 until bmp.height) {
                for (x in 0 until bmp.width) {
                    val px = bmp.getPixel(x, y)
                    val alpha = (px ushr 24) and 0xFF
                    if (alpha < 128) continue
                    ColorUtils.colorToHSL(px, hsl)
                    val sat = hsl[1]
                    val lum = hsl[2]
                    if (sat < 0.18f || lum < 0.12f || lum > 0.90f) continue
                    val weight = ((sat * 100f).toLong()).coerceAtLeast(1L)
                    rSum += ((px ushr 16) and 0xFF) * weight
                    gSum += ((px ushr 8) and 0xFF) * weight
                    bSum += (px and 0xFF) * weight
                    weightSum += weight
                }
            }
            if (weightSum == 0L) {
                null
            } else {
                val argb = (0xFF shl 24) or
                    (((rSum / weightSum).toInt().coerceIn(0, 255)) shl 16) or
                    (((gSum / weightSum).toInt().coerceIn(0, 255)) shl 8) or
                    ((bSum / weightSum).toInt().coerceIn(0, 255))
                Color(argb)
            }
        } finally {
            if (!bmp.isRecycled && (safeDrawable !is BitmapDrawable || bmp !== safeDrawable.bitmap)) {
                bmp.recycle()
            }
        }
    }.getOrNull()
}

@Composable
fun BigEyeSeededTheme(
    seedColor: Color?,
    content: @Composable () -> Unit,
) {
    val base = MaterialTheme.colorScheme
    val isDark = base.surface.luminance() < 0.4f

    val seededColors = remember(seedColor, isDark, base) {
        if (seedColor == null) {
            null
        } else {
            val hsl = FloatArray(3).also { ColorUtils.colorToHSL(seedColor.toArgb(), it) }
            val primary = Color(
                ColorUtils.HSLToColor(
                    hsl.copyOf().apply {
                        this[1] = this[1].coerceIn(0.38f, 0.72f)
                        this[2] = if (isDark) 0.74f else 0.34f
                    }
                )
            )
            val darkInk = Color(ColorUtils.blendARGB(primary.toArgb(), android.graphics.Color.BLACK, 0.86f))
            val lightInk = Color.White
            val onPrimary = if (
                ColorUtils.calculateContrast(darkInk.toArgb(), primary.toArgb()) >=
                ColorUtils.calculateContrast(lightInk.toArgb(), primary.toArgb())
            ) darkInk else lightInk

            val primaryContainer = Color(
                ColorUtils.HSLToColor(
                    hsl.copyOf().apply {
                        this[1] = this[1].coerceIn(0.30f, 0.58f)
                        this[2] = if (isDark) 0.22f else 0.88f
                    }
                )
            )
            val candidateOnContainer = Color(
                ColorUtils.HSLToColor(
                    hsl.copyOf().apply {
                        this[1] = this[1].coerceIn(0.35f, 0.70f)
                        this[2] = if (isDark) 0.90f else 0.14f
                    }
                )
            )
            val onPrimaryContainer = if (
                ColorUtils.calculateContrast(candidateOnContainer.toArgb(), primaryContainer.toArgb()) >= 4.5
            ) {
                candidateOnContainer
            } else if (isDark) {
                Color.White
            } else {
                Color(ColorUtils.blendARGB(primaryContainer.toArgb(), android.graphics.Color.BLACK, 0.88f))
            }

            val secondary = Color(
                ColorUtils.HSLToColor(
                    hsl.copyOf().apply {
                        this[0] = (this[0] + 32f) % 360f
                        this[1] = this[1].coerceIn(0.28f, 0.58f)
                        this[2] = if (isDark) 0.70f else 0.38f
                    }
                )
            )
            arrayOf(primary, onPrimary, primaryContainer, onPrimaryContainer, secondary)
        }
    }

    val spec = remember {
        spring<Color>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
    }
    val animatedScheme: ColorScheme = base.copy(
        primary = animateColorAsState(seededColors?.get(0) ?: base.primary, spec, label = "seedPrimary").value,
        onPrimary = animateColorAsState(seededColors?.get(1) ?: base.onPrimary, spec, label = "seedOnPrimary").value,
        primaryContainer = animateColorAsState(seededColors?.get(2) ?: base.primaryContainer, spec, label = "seedContainer").value,
        onPrimaryContainer = animateColorAsState(seededColors?.get(3) ?: base.onPrimaryContainer, spec, label = "seedOnContainer").value,
        secondary = animateColorAsState(seededColors?.get(4) ?: base.secondary, spec, label = "seedSecondary").value,
    )

    MaterialTheme(
        colorScheme = animatedScheme,
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes,
        content = content,
    )
}
