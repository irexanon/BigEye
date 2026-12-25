package com.example.ui.common

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object AppIconCache {
    private val cache = LruCache<String, ImageBitmap>(200)
    private val missing = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    fun get(packageName: String): ImageBitmap? = synchronized(cache) { cache.get(packageName) }

    fun isKnownMissing(packageName: String): Boolean = missing.contains(packageName)

    fun put(packageName: String, bitmap: ImageBitmap) {
        missing.remove(packageName)
        synchronized(cache) { cache.put(packageName, bitmap) }
    }

    fun markMissing(packageName: String) {
        missing.add(packageName)
    }

    fun clear() {
        missing.clear()
        synchronized(cache) { cache.evictAll() }
    }
}

@Composable
fun AppIconAvatar(
    packageName: String,
    appName: String,
    modifier: Modifier = Modifier,
    size: Dp = 42.dp,
) {
    val context = LocalContext.current
    val initialCached = AppIconCache.get(packageName)
    val imageBitmap by produceState(initialValue = initialCached, key1 = packageName) {
        if (value != null || packageName.isBlank() || AppIconCache.isKnownMissing(packageName)) {
            return@produceState
        }
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                context.packageManager.getApplicationIcon(packageName).toSafeBitmap().asImageBitmap()
            }.getOrNull()
        }
        if (loaded != null) {
            AppIconCache.put(packageName, loaded)
            value = loaded
        } else {
            AppIconCache.markMissing(packageName)
        }
    }

    val icon = imageBitmap
    if (icon != null) {
        Image(
            bitmap = icon,
            contentDescription = stringResource(R.string.cd_app_icon),
            modifier = modifier
                .size(size)
                .clip(RoundedCornerShape(12.dp)),
        )
    } else {
        Surface(
            modifier = modifier.size(size),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = appName.firstOrNull()?.uppercase() ?: "?",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

private fun Drawable.toSafeBitmap(): Bitmap {
    val maxDim = 96
    val safeDrawable = constantState?.newDrawable()?.mutate() ?: mutate()
    if (safeDrawable is BitmapDrawable && safeDrawable.bitmap != null && !safeDrawable.bitmap.isRecycled) {
        val src = safeDrawable.bitmap
        val softwareSrc = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O && src.config == Bitmap.Config.HARDWARE) {
            src.copy(Bitmap.Config.ARGB_8888, false) ?: src
        } else {
            src
        }
        if (softwareSrc.width <= maxDim && softwareSrc.height <= maxDim) return softwareSrc
        val scaled = Bitmap.createScaledBitmap(softwareSrc, maxDim, maxDim, true)
        if (softwareSrc !== src && softwareSrc !== scaled) {
            softwareSrc.recycle()
        }
        return scaled
    }
    val w = safeDrawable.intrinsicWidth.takeIf { it > 0 }?.coerceAtMost(maxDim) ?: maxDim
    val h = safeDrawable.intrinsicHeight.takeIf { it > 0 }?.coerceAtMost(maxDim) ?: maxDim
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    safeDrawable.setBounds(0, 0, canvas.width, canvas.height)
    safeDrawable.draw(canvas)
    return bmp
}

@Composable
fun InlineEmptyMessage(
    title: String,
    body: String,
    icon: ImageVector = Icons.Outlined.Info,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                horizontal = 24.dp,
                vertical = if (compact) 16.dp else 36.dp,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp),
    ) {
        ShapedIcon(
            icon = icon,
            shapeKind = ExpressiveShapeKind.COOKIE_9,
            size = if (compact) 44.dp else 56.dp,
            iconSize = if (compact) 22.dp else 26.dp,
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        Text(
            text = title,
            style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        if (body.isNotBlank()) {
            Text(
                text = body,
                style = if (compact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        if (actionLabel != null && onAction != null) {
            Button(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
fun SmallBadge(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
) {
    Surface(
        modifier = modifier,
        shape = androidx.compose.foundation.shape.CircleShape,
        color = containerColor,
    ) {
        androidx.compose.foundation.layout.Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        ) {
            if (leadingIcon != null) {
                androidx.compose.material3.Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(12.dp),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedElementIfAvailable(
    key: String,
    sharedTransitionScope: androidx.compose.animation.SharedTransitionScope?,
    animatedVisibilityScope: androidx.compose.animation.AnimatedVisibilityScope?,
): Modifier {
    if (sharedTransitionScope == null || animatedVisibilityScope == null) return this
    return this.then(
        with(sharedTransitionScope) {
            Modifier.sharedBounds(
                rememberSharedContentState(key = key),
                animatedVisibilityScope = animatedVisibilityScope,
            )
        }
    )
}

