package com.telebox.app.ui.player

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Size
import coil3.toBitmap
import com.telebox.app.ui.media.TelegramThumbnailKey
import com.telebox.app.ui.theme.Cerulean80
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object YumaAccentExtractor {

    private val accentCache = LruCache<String, Int>(200)

    fun peekCachedAccent(cacheKey: String): Color? {
        return accentCache.get(cacheKey)?.let { Color(it) }
    }

    /**
     * Loads a tiny 96x96 software bitmap via Coil 3's cache and extracts a high-contrast
     * obsidian glow accent on Dispatchers.Default.
     */
    suspend fun extractAccentColor(
        context: Context,
        thumbnailKey: TelegramThumbnailKey,
        fallback: Color = Cerulean80
    ): Color {
        accentCache.get(thumbnailKey.cacheKey)?.let { return Color(it) }

        val imageLoader = SingletonImageLoader.get(context)
        val request = ImageRequest.Builder(context)
            .data(thumbnailKey)
            .size(Size(96, 96))
            .allowHardware(false) // Required for AndroidX Palette pixel inspection
            .build()

        val result = imageLoader.execute(request) as? SuccessResult ?: return fallback
        val extracted = extractFromBitmap(
            bitmap = result.image.toBitmap(),
            fallback = fallback
        )

        accentCache.put(thumbnailKey.cacheKey, extracted.toArgb())
        return extracted
    }

    /**
     * Direct bitmap overload (safely copies HARDWARE bitmaps if called outside Coil).
     */
    suspend fun extractFromBitmap(
        bitmap: Bitmap,
        fallback: Color = Cerulean80
    ): Color = withContext(Dispatchers.Default) {
        val softwareBitmap = if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            bitmap.config == Bitmap.Config.HARDWARE
        ) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            bitmap
        } ?: return@withContext fallback

        try {
            val palette = Palette.from(softwareBitmap)
                .maximumColorCount(12)
                .generate()

            val rawRgb = palette.lightVibrantSwatch?.rgb
                ?: palette.vibrantSwatch?.rgb
                ?: palette.lightMutedSwatch?.rgb
                ?: palette.dominantSwatch?.rgb
                ?: return@withContext fallback

            Color(tuneForObsidianBackdrop(rawRgb))
        } finally {
            if (softwareBitmap !== bitmap) {
                softwareBitmap.recycle()
            }
        }
    }

    /**
     * Ensures extracted swatches glow cleanly against #05070A without washing out
     * or disappearing into pitch black.
     */
    private fun tuneForObsidianBackdrop(argb: Int): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(argb, hsl)
        hsl[1] = hsl[1].coerceIn(0.32f, 0.82f) // Controlled saturation
        hsl[2] = hsl[2].coerceIn(0.58f, 0.76f) // Guaranteed luminous bloom on dark canvas
        return ColorUtils.HSLToColor(hsl)
    }

    fun clearCache() {
        accentCache.evictAll()
    }
}

/**
 * Drop-in Compose helper for PlayerScreen: resolves and smoothly animates the
 * adaptive Yuma Obsidian backdrop color whenever the active media item changes.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun rememberYumaAccentColor(
    thumbnailKey: TelegramThumbnailKey?,
    fallback: Color = Cerulean80
): Color {
    val context = LocalContext.current
    var targetColor by remember(thumbnailKey?.cacheKey) {
        mutableStateOf(
            thumbnailKey?.let { YumaAccentExtractor.peekCachedAccent(it.cacheKey) } ?: fallback
        )
    }

    LaunchedEffect(thumbnailKey?.cacheKey) {
        if (thumbnailKey != null) {
            targetColor = YumaAccentExtractor.extractAccentColor(
                context = context,
                thumbnailKey = thumbnailKey,
                fallback = fallback
            )
        } else {
            targetColor = fallback
        }
    }

    val animatedAccent by animateColorAsState(
        targetValue = targetColor,
        animationSpec = MaterialTheme.motionScheme.slowEffectsSpec(),
        label = "yuma_obsidian_accent_color"
    )
    return animatedAccent
}
