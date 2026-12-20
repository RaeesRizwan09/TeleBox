package com.telebox.app.ui.player

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import com.telebox.app.data.TeleBoxRustBridgeImpl
import com.telebox.app.ui.components.FileSyncState
import com.telebox.app.ui.media.MediaTimelineItem
import com.telebox.app.ui.media.TelegramThumbnailKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Drives the Yuma Obsidian player with a Media3 [ExoPlayer] for video streams and a
 * full-bleed artwork surface for photos. Stream URLs are resolved lazily through the
 * Rust bridge (local streaming server or cached preview).
 */
class YumaPlaybackController(
    private val context: Context,
    private val bridge: TeleBoxRustBridgeImpl,
    private val item: MediaTimelineItem,
    private val scope: CoroutineScope,
    private val onDismiss: () -> Unit,
    private val onDownloadOffline: () -> Unit
) {

    private val isVideo = item.isVideo
    private var resolvedStreamUrl by mutableStateOf<String?>(null)

    val exoPlayer: ExoPlayer? = if (isVideo) {
        ExoPlayer.Builder(context).build()
    } else {
        null
    }

    var state by mutableStateOf(
        YumaPlayerUiState(
            title = item.title,
            subtitle = if (isVideo) "Telegram Vault • Video" else "Telegram Vault • Photo",
            mediaKind = if (isVideo) YumaMediaKind.VIDEO else YumaMediaKind.PHOTO,
            isPlaying = false,
            isBuffering = isVideo,
            positionMs = 0L,
            durationMs = 0L,
            playbackSpeed = 1.0f,
            isCachedOffline = item.syncState is FileSyncState.CachedOffline
        )
    )
        private set

    private var tickerJob: Job? = null
    private var released = false

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            state = state.copy(
                isBuffering = playbackState == Player.STATE_BUFFERING,
                isPlaying = exoPlayer?.isPlaying == true
            )
            if (playbackState == Player.STATE_READY) {
                val duration = exoPlayer?.duration ?: C.TIME_UNSET
                if (duration != C.TIME_UNSET && duration > 0L) {
                    state = state.copy(durationMs = duration)
                }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            state = state.copy(isPlaying = isPlaying)
        }
    }

    init {
        exoPlayer?.addListener(playerListener)
        if (exoPlayer != null) {
            scope.launch { loadStream() }
            tickerJob = scope.launch {
                while (isActive && !released) {
                    val player = exoPlayer ?: break
                    if (player.isPlaying || state.isBuffering) {
                        val position = player.currentPosition.coerceAtLeast(0L)
                        val duration = player.duration
                        state = state.copy(
                            positionMs = position,
                            durationMs = if (duration != C.TIME_UNSET && duration > 0L) duration else state.durationMs,
                            isBuffering = player.playbackState == Player.STATE_BUFFERING,
                            isPlaying = player.isPlaying
                        )
                    }
                    delay(250L)
                }
            }
        }
    }

    private suspend fun loadStream() {
        val player = exoPlayer ?: return
        val url = runCatching { bridge.resolveMediaPlaybackUrl(item.id) }.getOrNull()
        if (released) return
        if (url.isNullOrBlank()) {
            state = state.copy(isBuffering = false, isPlaying = false)
            return
        }
        resolvedStreamUrl = url
        player.setMediaItem(MediaItem.fromUri(url))
        player.prepare()
        player.playWhenReady = false
        state = state.copy(isBuffering = true)
    }

    val actions: YumaPlayerActions = YumaPlayerActions(
        onPlayPause = {
            exoPlayer?.let { player ->
                if (player.isPlaying) {
                    player.pause()
                } else {
                    player.play()
                }
                state = state.copy(isPlaying = player.isPlaying)
            }
        },
        onSeekTo = { targetMs ->
            exoPlayer?.let { player ->
                val max = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: Long.MAX_VALUE
                val clamped = targetMs.coerceIn(0L, max)
                player.seekTo(clamped)
                state = state.copy(positionMs = clamped)
            }
        },
        onSeekBy = { deltaMs ->
            exoPlayer?.let { player ->
                val max = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: Long.MAX_VALUE
                val target = (player.currentPosition + deltaMs).coerceIn(0L, max)
                player.seekTo(target)
                state = state.copy(positionMs = target)
            }
        },
        onDismiss = {
            onDismiss()
        },
        onDownloadOffline = {
            onDownloadOffline()
        },
        onCyclePlaybackSpeed = {
            exoPlayer?.let { player ->
                val speeds = listOf(1.0f, 1.25f, 1.5f, 2.0f, 0.5f)
                val currentIndex = speeds.indexOfFirst { it == state.playbackSpeed }.coerceAtLeast(0)
                val next = speeds[(currentIndex + 1) % speeds.size]
                player.setPlaybackSpeed(next)
                state = state.copy(playbackSpeed = next)
            }
        },
        onBrightnessDelta = { delta ->
            adjustBrightness(delta)
        },
        onVolumeDelta = { delta ->
            adjustVolume(delta)
        }
    )

    @Composable
    fun MediaSurface(modifier: Modifier = Modifier) {
        val player = exoPlayer
        if (player != null && resolvedStreamUrl != null) {
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            useController = false
                            this.player = player
                            layoutParams = FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                        }
                    },
                    update = { view -> view.player = player },
                    modifier = Modifier.fillMaxSize()
                )
            }
        } else {
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = TelegramThumbnailKey(
                        telegramFileId = item.id,
                        preferredSizePx = 1600,
                        isVideo = isVideo,
                        localFilePath = bridge.localCopyPathForNode(item.id)
                    ),
                    contentDescription = item.title,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }

    fun release() {
        released = true
        tickerJob?.cancel()
        tickerJob = null
        exoPlayer?.let { player ->
            runCatching { player.removeListener(playerListener) }
            runCatching { player.stop() }
            runCatching { player.release() }
        }
    }

    private fun adjustBrightness(delta: Float) {
        val activity = context as? Activity ?: return
        val window = activity.window ?: return
        val attrs = window.attributes
        val current = attrs.screenBrightness.takeIf { it in 0f..1f } ?: 0.5f
        val next = (current + delta).coerceIn(0.05f, 1f)
        attrs.screenBrightness = next
        window.attributes = attrs
    }

    private fun adjustVolume(delta: Float) {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val current = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val step = (delta * max).toInt().let { if (it == 0 && delta != 0f) if (delta > 0f) 1 else -1 else it }
        val next = (current + step).coerceIn(0, max)
        runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0) }
    }
}

/** Convenience composable wrapper used by the root graph. */
@Composable
fun BoxScope.YumaMediaSurface(controller: YumaPlaybackController) {
    controller.MediaSurface()
}
