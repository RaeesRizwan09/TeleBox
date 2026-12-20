package com.telebox.app.ui.media

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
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
 * Media timeline tile artwork (photos + video posters). Videos can supply a
 * local downloaded path so a cover frame is extracted offline via MediaMetadataRetriever.
 */
@Composable
fun TeleBoxMediaThumbnail(
    item: MediaTimelineItem,
    isVideo: Boolean = item.isVideo,
    localFilePath: String? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val request = remember(item.id, item.title, isVideo, localFilePath, context) {
        ImageRequest.Builder(context)
            .data(
                TelegramThumbnailKey(
                    telegramFileId = item.id,
                    preferredSizePx = 320,
                    isVideo = isVideo,
                    localFilePath = localFilePath
                )
            )
            .size(320)
            .build()
    }
    Box(
        modifier = modifier
            .fillMaxSize()
            .then(
                // Videos leave the backdrop transparent so the MediaScreen cover
                // fallback surface remains visible until artwork loads (or forever
                // when no cover exists). Photos get a neutral loading placeholder.
                if (isVideo) Modifier else Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)
            )
    ) {
        AsyncImage(
            model = request,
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
    item: MediaTimelineItem,
    localFilePath: String? = null,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AsyncImage(
            model = TelegramThumbnailKey(
                telegramFileId = item.id,
                preferredSizePx = 720,
                isVideo = item.isVideo,
                localFilePath = localFilePath
            ),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .alpha(0.55f)
        )
    }
}
