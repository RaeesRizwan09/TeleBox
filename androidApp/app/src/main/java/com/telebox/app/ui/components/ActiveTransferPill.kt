package com.telebox.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.telebox.app.ui.theme.TeleBoxNumericStyles
import com.telebox.app.ui.theme.TeleBoxTheme

@Immutable
data class TransferPillState(
    val activeCount: Int = 0,
    val primaryLabel: String = "",            // e.g., "2 uploads" or "1 download"
    val formattedSpeed: String = "",          // e.g., "8.4 MB/s"
    val aggregateProgress: Float = Float.NaN, // 0f..1f, or Float.NaN while connecting
    val isPaused: Boolean = false
) {
    val isVisible: Boolean get() = activeCount > 0
}

/**
 * Floating live transfer pill for ongoing Rust MTProto uploads/downloads.
 * Uses M3 Expressive LoadingIndicator + LinearWavyProgressIndicator. Since Material 3
 * 1.5.0 stable does not auto-switch on Float.NaN, indeterminate and determinate
 * overloads are branched explicitly.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ActiveTransferPill(
    state: TransferPillState,
    onOpenTransfers: () -> Unit,
    onTogglePauseAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = state.isVisible,
        modifier = modifier,
        enter = slideInVertically(
            animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
            initialOffsetY = { it }
        ) + fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
        exit = slideOutVertically(
            animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
            targetOffsetY = { it }
        ) + fadeOut(MaterialTheme.motionScheme.fastEffectsSpec())
    ) {
        Surface(
            onClick = onOpenTransfers,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 4.dp,
            shadowElevation = 4.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (state.isPaused) {
                        Icon(
                            imageVector = Icons.Rounded.Pause,
                            contentDescription = "Transfers paused",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(24.dp)
                        )
                    } else {
                        LoadingIndicator(
                            color = TeleBoxTheme.extendedColors.transferActiveRing,
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (state.isPaused) "${state.primaryLabel} • Paused" else state.primaryLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!state.isPaused && state.formattedSpeed.isNotBlank()) {
                            Text(
                                text = state.formattedSpeed,
                                style = TeleBoxNumericStyles.transferThroughput,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1
                            )
                        }
                    }

                    // Compact percent readout when determinate
                    if (!state.aggregateProgress.isNaN()) {
                        val percent = (state.aggregateProgress.coerceIn(0f, 1f) * 100).toInt()
                        Text(
                            text = "$percent%",
                            style = TeleBoxNumericStyles.transferThroughput,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    IconButton(
                        onClick = onTogglePauseAll,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = if (state.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            contentDescription = if (state.isPaused) "Resume transfers" else "Pause transfers"
                        )
                    }

                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = "View transfer queue",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                // Smoothly transitions from indeterminate wave (Float.NaN) to determinate progress.
                // Material 3 1.5.0 does not auto-switch on Float.NaN, so branch explicitly.
                if (state.aggregateProgress.isNaN()) {
                    LinearWavyProgressIndicator(
                        color = TeleBoxTheme.extendedColors.transferActiveRing,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                    )
                } else {
                    LinearWavyProgressIndicator(
                        progress = { state.aggregateProgress.coerceIn(0f, 1f) },
                        color = TeleBoxTheme.extendedColors.transferActiveRing,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                    )
                }
            }
        }
    }
}
