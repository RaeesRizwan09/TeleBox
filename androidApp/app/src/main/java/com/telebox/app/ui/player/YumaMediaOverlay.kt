package com.telebox.app.ui.player

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.telebox.app.ui.theme.TeleBoxNumericStyles
import com.telebox.app.ui.theme.TeleBoxTheme
import com.telebox.app.ui.theme.YumaObsidianTheme
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

enum class YumaMediaKind {
    PHOTO,
    VIDEO,
    AUDIO
}

@Immutable
data class YumaPlayerUiState(
    val title: String,
    val subtitle: String = "",
    val mediaKind: YumaMediaKind = YumaMediaKind.VIDEO,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val isCachedOffline: Boolean = false,
    val accentColor: Color = Color(0xFF6EC2FF)
) {
    val isPhoto: Boolean get() = mediaKind == YumaMediaKind.PHOTO
    val isAudioOnly: Boolean get() = mediaKind == YumaMediaKind.AUDIO
    val isPlayableMedia: Boolean get() = mediaKind != YumaMediaKind.PHOTO
}

@Immutable
data class YumaPlayerActions(
    val onPlayPause: () -> Unit = {},
    val onSeekTo: (Long) -> Unit = {},
    val onSeekBy: (Long) -> Unit = {},
    val onDismiss: () -> Unit,
    val onDownloadOffline: () -> Unit,
    val onCyclePlaybackSpeed: () -> Unit = {},
    val onBrightnessDelta: (Float) -> Unit = {},
    val onVolumeDelta: (Float) -> Unit = {}
)

private enum class VerticalGestureZone {
    BRIGHTNESS,
    DISMISS,
    VOLUME
}

private const val SEEK_STEP_MS = 10_000L
private const val AUTO_HIDE_DELAY_MS = 3_500L

/**
 * Full-screen Yuma Obsidian viewer & Media3 player overlay.
 *
 * - For [YumaMediaKind.PHOTO]: renders a clean lightbox with pinch/double-tap zoom and drag-to-dismiss.
 * - For [YumaMediaKind.VIDEO] / [YumaMediaKind.AUDIO]: renders Media3 transport, speed pill, and seekbar.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun YumaMediaOverlay(
    state: YumaPlayerUiState,
    actions: YumaPlayerActions,
    modifier: Modifier = Modifier,
    ambientArtwork: (@Composable BoxScope.() -> Unit)? = null,
    mediaContent: @Composable BoxScope.() -> Unit
) {
    YumaObsidianTheme {
        val haptics = LocalHapticFeedback.current
        val scope = rememberCoroutineScope()
        val density = LocalDensity.current
        val dismissThresholdPx = remember(density) { with(density) { 160.dp.toPx() } }

        var chromeVisible by remember { mutableStateOf(true) }
        var isScrubbing by remember { mutableStateOf(false) }
        var scrubPositionMs by remember { mutableFloatStateOf(state.positionMs.toFloat()) }
        var lastHapticBucket by remember { mutableIntStateOf(-1) }
        var seekHudLabel by remember { mutableStateOf<String?>(null) }

        val dragOffsetY = remember { Animatable(0f) }

        // Photo lightbox zoom & pan state
        val photoZoom = remember { Animatable(1f) }
        var photoPan by remember { mutableStateOf(Offset.Zero) }

        BackHandler(onBack = actions.onDismiss)

        // Reset zoom/pan cleanly if switching items
        LaunchedEffect(state.title, state.mediaKind) {
            photoZoom.snapTo(1f)
            photoPan = Offset.Zero
            dragOffsetY.snapTo(0f)
        }

        // Sync slider with ExoPlayer position when user is not actively scrubbing
        LaunchedEffect(state.positionMs, isScrubbing, state.isPlayableMedia) {
            if (state.isPlayableMedia && !isScrubbing) {
                scrubPositionMs = state.positionMs.toFloat()
            }
        }

        // Auto-hide controls cleanly during active video playback only
        LaunchedEffect(chromeVisible, state.isPlaying, isScrubbing, state.mediaKind) {
            if (state.mediaKind == YumaMediaKind.VIDEO && chromeVisible && state.isPlaying && !isScrubbing) {
                delay(AUTO_HIDE_DELAY_MS)
                chromeVisible = false
            }
        }

        // Auto-dismiss transient double-tap seek HUD ("-10s" / "+10s")
        LaunchedEffect(seekHudLabel) {
            if (seekHudLabel != null) {
                delay(750L)
                seekHudLabel = null
            }
        }

        val dismissProgress = (abs(dragOffsetY.value) / (dismissThresholdPx * 2f)).coerceIn(0f, 1f)
        val containerScale = 1f - (dismissProgress * 0.12f)
        val backdropAlpha = 1f - (dismissProgress * 0.65f)

        val spatialSpring = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()

        val gestureModifier = if (state.isPhoto) {
            // Photo Lightbox gestures: single tap = chrome, double tap = 1x/2.5x zoom,
            // 2-finger pinch = zoom, 1-finger drag = pan (when zoomed) or dismiss (at 1x)
            Modifier
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { chromeVisible = !chromeVisible },
                        onDoubleTap = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch {
                                if (photoZoom.value > 1.1f) {
                                    photoPan = Offset.Zero
                                    photoZoom.animateTo(1f, animationSpec = spatialSpring)
                                } else {
                                    photoZoom.animateTo(2.5f, animationSpec = spatialSpring)
                                }
                            }
                        }
                    )
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        val touchSlop = viewConfiguration.touchSlop
                        var totalDragY = 0f
                        var isDismissDragging = false
                        var event: PointerEvent

                        do {
                            event = awaitPointerEvent()
                            val pressedCount = event.changes.count { it.pressed }
                            if (pressedCount >= 2) {
                                val zoomDelta = event.calculateZoom()
                                val panDelta = event.calculatePan()
                                val nextZoom = (photoZoom.value * zoomDelta).coerceIn(1f, 4f)
                                scope.launch { photoZoom.snapTo(nextZoom) }
                                photoPan = if (nextZoom > 1.02f) {
                                    clampPhotoPan(photoPan + panDelta, nextZoom, size)
                                } else {
                                    Offset.Zero
                                }
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            } else if (pressedCount == 1) {
                                val panDelta = event.calculatePan()
                                if (photoZoom.value > 1.02f) {
                                    photoPan = clampPhotoPan(photoPan + panDelta, photoZoom.value, size)
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                } else {
                                    totalDragY += panDelta.y
                                    if (!isDismissDragging && totalDragY > touchSlop && abs(panDelta.y) > abs(panDelta.x)) {
                                        isDismissDragging = true
                                    }
                                    if (isDismissDragging) {
                                        scope.launch {
                                            val next = (dragOffsetY.value + panDelta.y).coerceAtLeast(0f)
                                            dragOffsetY.snapTo(next)
                                        }
                                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                                    }
                                }
                            }
                        } while (event.changes.any { it.pressed })

                        if (isDismissDragging) {
                            if (dragOffsetY.value > dismissThresholdPx) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                actions.onDismiss()
                            } else {
                                scope.launch { dragOffsetY.animateTo(0f, animationSpec = spatialSpring) }
                            }
                        } else if (photoZoom.value <= 1.02f && photoPan != Offset.Zero) {
                            photoPan = Offset.Zero
                        }
                    }
                }
        } else {
            // Video & Audio Player gestures: tap = chrome, double tap = -10s / play-pause / +10s,
            // vertical drag = brightness (left) / dismiss (center) / volume (right)
            Modifier
                .pointerInput(state.mediaKind) {
                    detectTapGestures(
                        onTap = { chromeVisible = !chromeVisible },
                        onDoubleTap = { tapOffset ->
                            val width = size.width.toFloat().coerceAtLeast(1f)
                            when {
                                tapOffset.x < width * 0.35f -> {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    actions.onSeekBy(-SEEK_STEP_MS)
                                    seekHudLabel = "-10s"
                                }
                                tapOffset.x > width * 0.65f -> {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    actions.onSeekBy(SEEK_STEP_MS)
                                    seekHudLabel = "+10s"
                                }
                                else -> {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    actions.onPlayPause()
                                }
                            }
                        }
                    )
                }
                .pointerInput(state.mediaKind) {
                    var activeZone: VerticalGestureZone? = null
                    detectVerticalDragGestures(
                        onDragStart = { startOffset ->
                            val ratioX = startOffset.x / size.width.toFloat().coerceAtLeast(1f)
                            activeZone = when {
                                ratioX < 0.25f -> VerticalGestureZone.BRIGHTNESS
                                ratioX > 0.75f -> VerticalGestureZone.VOLUME
                                else -> VerticalGestureZone.DISMISS
                            }
                        },
                        onVerticalDrag = { change, dragAmount ->
                            when (activeZone) {
                                VerticalGestureZone.BRIGHTNESS -> {
                                    change.consume()
                                    actions.onBrightnessDelta(-dragAmount / size.height.toFloat())
                                }
                                VerticalGestureZone.VOLUME -> {
                                    change.consume()
                                    actions.onVolumeDelta(-dragAmount / size.height.toFloat())
                                }
                                VerticalGestureZone.DISMISS -> {
                                    change.consume()
                                    scope.launch {
                                        val next = (dragOffsetY.value + dragAmount).coerceAtLeast(0f)
                                        dragOffsetY.snapTo(next)
                                    }
                                }
                                null -> Unit
                            }
                        },
                        onDragEnd = {
                            if (activeZone == VerticalGestureZone.DISMISS) {
                                if (dragOffsetY.value > dismissThresholdPx) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    actions.onDismiss()
                                } else {
                                    scope.launch { dragOffsetY.animateTo(0f, animationSpec = spatialSpring) }
                                }
                            }
                            activeZone = null
                        },
                        onDragCancel = {
                            scope.launch { dragOffsetY.animateTo(0f, animationSpec = spatialSpring) }
                            activeZone = null
                        }
                    )
                }
        }

        Box(
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background.copy(alpha = backdropAlpha))
        ) {
            // 1. Adaptive Yuma backdrop (RenderEffect blur on API 31+, dark tonal scrim on API 26-30)
            YumaAdaptiveBackdrop(
                accentColor = state.accentColor,
                alpha = backdropAlpha,
                ambientArtwork = ambientArtwork
            )

            // 2. Transformable media + gesture container
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationY = dragOffsetY.value
                        scaleX = containerScale
                        scaleY = containerScale
                    }
                    .then(gestureModifier)
            ) {
                // Media3 video surface OR zoomable photo lightbox content
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            if (state.isPhoto) {
                                scaleX = photoZoom.value
                                scaleY = photoZoom.value
                                translationX = photoPan.x
                                translationY = photoPan.y
                            }
                        }
                ) {
                    mediaContent()
                }

                // Double-tap seek feedback pill (video/audio only)
                if (state.isPlayableMedia) {
                    AnimatedVisibility(
                        visible = seekHudLabel != null,
                        modifier = Modifier.align(Alignment.Center),
                        enter = scaleIn(MaterialTheme.motionScheme.fastSpatialSpec()) + fadeIn(),
                        exit = scaleOut(MaterialTheme.motionScheme.fastSpatialSpec()) + fadeOut()
                    ) {
                        YumaGlassContainer(shape = CircleShape) {
                            Text(
                                text = seekHudLabel.orEmpty(),
                                style = TeleBoxNumericStyles.selectionCounter,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                            )
                        }
                    }
                }

                // 3. Zero-chrome collapsible HUD
                AnimatedVisibility(
                    visible = chromeVisible || state.isAudioOnly,
                    enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
                    exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0.0f to Color.Black.copy(alpha = 0.65f),
                                    0.25f to Color.Transparent,
                                    0.72f to Color.Transparent,
                                    1.0f to if (state.isPhoto) Color.Transparent else Color.Black.copy(alpha = 0.78f)
                                )
                            )
                    ) {
                        // Top bar (hides speed chip automatically for photos)
                        YumaTopBar(
                            state = state,
                            actions = actions,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .statusBarsPadding()
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        )

                        // Video & Audio ONLY: center transport + bottom seekbar
                        if (state.isPlayableMedia) {
                            YumaCenterTransport(
                                isPlaying = state.isPlaying,
                                isBuffering = state.isBuffering,
                                onPlayPause = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    actions.onPlayPause()
                                },
                                onSeekBackward = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    actions.onSeekBy(-SEEK_STEP_MS)
                                },
                                onSeekForward = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    actions.onSeekBy(SEEK_STEP_MS)
                                },
                                modifier = Modifier.align(Alignment.Center)
                            )

                            YumaBottomTimelineDock(
                                positionMs = if (isScrubbing) scrubPositionMs.toLong() else state.positionMs,
                                durationMs = state.durationMs,
                                onValueChange = { nextMs ->
                                    isScrubbing = true
                                    scrubPositionMs = nextMs
                                    if (state.durationMs > 0L) {
                                        val bucket = ((nextMs / state.durationMs) * 20f).toInt()
                                        if (bucket != lastHapticBucket) {
                                            lastHapticBucket = bucket
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                    }
                                },
                                onValueChangeFinished = {
                                    actions.onSeekTo(scrubPositionMs.toLong())
                                    isScrubbing = false
                                    lastHapticBucket = -1
                                },
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .navigationBarsPadding()
                                    .padding(horizontal = 16.dp, vertical = 16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun YumaAdaptiveBackdrop(
    accentColor: Color,
    alpha: Float,
    ambientArtwork: (@Composable BoxScope.() -> Unit)?
) {
    val extended = TeleBoxTheme.extendedColors
    val supportsRenderEffectBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { this.alpha = alpha }
    ) {
        if (supportsRenderEffectBlur && ambientArtwork != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .blur(radius = 48.dp, edgeTreatment = BlurredEdgeTreatment.Unbounded)
            ) {
                ambientArtwork()
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xA605070A))
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(extended.yumaLegacyScrimFallback)
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            accentColor.copy(alpha = if (supportsRenderEffectBlur) 0.22f else 0.16f),
                            Color.Transparent
                        )
                    )
                )
        )
    }
}

@Composable
private fun YumaGlassContainer(
    shape: Shape = RoundedCornerShape(20.dp),
    elevated: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val extended = TeleBoxTheme.extendedColors
    val supportsBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    val containerColor = when {
        !supportsBlur && elevated -> Color(0xD91A222C)
        !supportsBlur -> Color(0xCC121820)
        elevated -> extended.yumaGlassElevated
        else -> extended.yumaGlassSurface
    }

    Surface(
        shape = shape,
        color = containerColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier,
        content = content
    )
}

@Composable
private fun YumaTopBar(
    state: YumaPlayerUiState,
    actions: YumaPlayerActions,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        YumaGlassContainer(shape = CircleShape) {
            IconButton(onClick = actions.onDismiss) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Close viewer"
                )
            }
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = state.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (state.subtitle.isNotBlank()) {
                Text(
                    text = state.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Only show playback speed control for videos & audio
        if (state.isPlayableMedia) {
            YumaGlassContainer(shape = CircleShape) {
                Surface(
                    onClick = actions.onCyclePlaybackSpeed,
                    color = Color.Transparent,
                    shape = CircleShape
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Speed,
                            contentDescription = "Playback speed",
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "${trimTrailingZero(state.playbackSpeed)}x",
                            style = TeleBoxNumericStyles.transferThroughput,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        if (!state.isCachedOffline) {
            YumaGlassContainer(shape = CircleShape) {
                IconButton(onClick = actions.onDownloadOffline) {
                    Icon(
                        imageVector = Icons.Outlined.Download,
                        contentDescription = "Save offline"
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun YumaCenterTransport(
    isPlaying: Boolean,
    isBuffering: Boolean,
    onPlayPause: () -> Unit,
    onSeekBackward: () -> Unit,
    onSeekForward: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        modifier = modifier
    ) {
        YumaGlassContainer(shape = CircleShape) {
            IconButton(
                onClick = onSeekBackward,
                modifier = Modifier.size(52.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Replay10,
                    contentDescription = "Rewind 10 seconds",
                    modifier = Modifier.size(28.dp)
                )
            }
        }

        YumaGlassContainer(shape = CircleShape, elevated = true) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(72.dp)
            ) {
                if (isBuffering) {
                    LoadingIndicator(
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(36.dp)
                    )
                } else {
                    IconButton(
                        onClick = onPlayPause,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            modifier = Modifier.size(38.dp)
                        )
                    }
                }
            }
        }

        YumaGlassContainer(shape = CircleShape) {
            IconButton(
                onClick = onSeekForward,
                modifier = Modifier.size(52.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Forward10,
                    contentDescription = "Forward 10 seconds",
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }
}

@Composable
private fun YumaBottomTimelineDock(
    positionMs: Long,
    durationMs: Long,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val safeDuration = durationMs.coerceAtLeast(1L).toFloat()
    val clampedPos = positionMs.coerceIn(0L, durationMs.coerceAtLeast(0L)).toFloat()

    YumaGlassContainer(
        shape = RoundedCornerShape(24.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Slider(
                value = clampedPos,
                onValueChange = onValueChange,
                onValueChangeFinished = onValueChangeFinished,
                valueRange = 0f..safeDuration,
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                    inactiveTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f)
                ),
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(2.dp))

            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = formatDurationMs(positionMs),
                    style = TeleBoxNumericStyles.transferThroughput,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = formatDurationMs(durationMs),
                    style = TeleBoxNumericStyles.transferThroughput,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private fun clampPhotoPan(offset: Offset, zoom: Float, size: IntSize): Offset {
    if (zoom <= 1f) return Offset.Zero
    val maxX = (size.width * (zoom - 1f)) / 2f
    val maxY = (size.height * (zoom - 1f)) / 2f
    return Offset(
        x = offset.x.coerceIn(-maxX, maxX),
        y = offset.y.coerceIn(-maxY, maxY)
    )
}

private fun formatDurationMs(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

private fun trimTrailingZero(speed: Float): String {
    return if (speed % 1f == 0f) speed.toInt().toString() else speed.toString()
}
