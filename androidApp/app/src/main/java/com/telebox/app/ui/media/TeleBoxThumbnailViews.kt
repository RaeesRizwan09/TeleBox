package com.telebox.app.ui.media

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import com.telebox.app.ui.components.VaultFileUiModel

/**
 * Vault grid/list tile artwork. Fed by the Rust MTProto thumbnail pipeline
 * through [TelegramThumbnailKey]; falls back to a neutral container while loading.
 */
@Composable
fun TeleBoxVaultThumbnail(
    item: VaultFileUiModel,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        AsyncImage(
            model = TelegramThumbnailKey(telegramFileId = item.id),
            contentDescription = item.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
    }
}

/**
 * Media timeline tile artwork (photos + video posters).
 */
@Composable
fun TeleBoxMediaThumbnail(
    item: com.telebox.app.ui.media.MediaTimelineItem,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        AsyncImage(
            model = TelegramThumbnailKey(telegramFileId = item.id),
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
    }
}

/**
 * Full-bleed ambient artwork behind the Yuma Obsidian player chrome.
 */
@Composable
fun TeleBoxAmbientArtwork(
    item: com.telebox.app.ui.media.MediaTimelineItem,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AsyncImage(
            model = TelegramThumbnailKey(telegramFileId = item.id, preferredSizePx = 720),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .alpha(0.55f)
        )
    }
}
