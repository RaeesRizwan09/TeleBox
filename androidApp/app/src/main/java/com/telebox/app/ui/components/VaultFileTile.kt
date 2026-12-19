package com.telebox.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.telebox.app.ui.theme.TeleBoxTheme

enum class VaultFileType {
    FOLDER,
    IMAGE,
    VIDEO,
    DOCUMENT,
    ARCHIVE,
    AUDIO,
    APK,
    OTHER
}

@Immutable
sealed interface FileSyncState {
    data object CloudOnly : FileSyncState
    data object CachedOffline : FileSyncState
    data class Transferring(val progress: Float) : FileSyncState
}

@Immutable
data class VaultFileUiModel(
    val id: String,
    val name: String,
    val formattedSize: String,    // e.g., "142 MB"
    val formattedDate: String,    // e.g., "Dec 18"
    val type: VaultFileType,
    val syncState: FileSyncState = FileSyncState.CloudOnly,
    val hasThumbnail: Boolean = false
)

/**
 * Selectable Vault file grid tile with M3 Expressive corner morphing,
 * MIME-coded containers, live transfer ring, and Vault Mint offline-cached dot.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VaultFileTile(
    item: VaultFileUiModel,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    thumbnailContent: (@Composable () -> Unit)? = null
) {
    val haptics = LocalHapticFeedback.current
    val extended = TeleBoxTheme.extendedColors

    // Expressive spatial springs for selection morph
    val cornerRadius by animateDpAsState(
        targetValue = if (isSelected) 24.dp else 16.dp,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "tile_corner_morph"
    )
    val contentInset by animateDpAsState(
        targetValue = if (isSelected) 6.dp else 0.dp,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "tile_inset_morph"
    )
    val containerColor by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "tile_container_color"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.primary
        } else {
            Color.Transparent
        },
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "tile_border_color"
    )

    val tileShape = RoundedCornerShape(cornerRadius)

    Surface(
        shape = tileShape,
        color = containerColor,
        border = if (isSelected) BorderStroke(1.5.dp, borderColor) else null,
        modifier = modifier
            .clip(tileShape)
            .combinedClickable(
                onClick = {
                    if (isSelectionMode) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    onClick()
                },
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClick()
                }
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp)
        ) {
            // Top visual frame (thumbnail or MIME-coded icon block)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.15f)
                    .padding(contentInset)
                    .clip(RoundedCornerShape(if (isSelected) 16.dp else 12.dp))
            ) {
                if (item.hasThumbnail && thumbnailContent != null) {
                    thumbnailContent()
                } else {
                    MimePlaceholderSurface(
                        type = item.type,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Selection check badge (top-start)
                androidx.compose.animation.AnimatedVisibility(
                    visible = isSelected,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp),
                    enter = scaleIn(MaterialTheme.motionScheme.fastSpatialSpec()) + fadeIn(),
                    exit = scaleOut(MaterialTheme.motionScheme.fastSpatialSpec()) + fadeOut()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Selected",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .size(22.dp)
                            .background(MaterialTheme.colorScheme.surface, CircleShape)
                    )
                }

                // Sync / offline badge (bottom-end)
                when (val sync = item.syncState) {
                    FileSyncState.CloudOnly -> Unit

                    FileSyncState.CachedOffline -> {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(6.dp)
                                .size(11.dp)
                                .background(extended.cachedOfflineBadge, CircleShape)
                                .border(1.5.dp, MaterialTheme.colorScheme.surfaceContainerLow, CircleShape)
                        )
                    }

                    is FileSyncState.Transferring -> {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(6.dp)
                                .size(24.dp)
                                .background(
                                    MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                                    CircleShape
                                )
                        ) {
                            CircularProgressIndicator(
                                progress = { sync.progress.coerceIn(0f, 1f) },
                                strokeWidth = 2.5.dp,
                                color = extended.transferActiveRing,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = item.name,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(2.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.formattedSize,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                Text(
                    text = "•",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
                Text(
                    text = item.formattedDate,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun MimePlaceholderSurface(
    type: VaultFileType,
    modifier: Modifier = Modifier
) {
    val extended = TeleBoxTheme.extendedColors
    val (bg, tint, icon) = when (type) {
        VaultFileType.FOLDER -> Triple(
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
            Icons.Outlined.Folder
        )
        VaultFileType.DOCUMENT -> Triple(
            extended.mimeDocContainer,
            extended.mimeDocGlyph,
            Icons.Outlined.Description
        )
        VaultFileType.ARCHIVE -> Triple(
            extended.mimeArchiveContainer,
            extended.mimeArchiveGlyph,
            Icons.Outlined.FolderZip
        )
        VaultFileType.AUDIO -> Triple(
            extended.mimeAudioContainer,
            extended.mimeAudioGlyph,
            Icons.Outlined.AudioFile
        )
        VaultFileType.APK -> Triple(
            extended.mimeApkContainer,
            extended.mimeApkGlyph,
            Icons.Outlined.Android
        )
        VaultFileType.VIDEO -> Triple(
            extended.mimeVideoContainer,
            extended.mimeVideoGlyph,
            Icons.Outlined.Videocam
        )
        VaultFileType.IMAGE -> Triple(
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.onSurfaceVariant,
            Icons.Outlined.Image
        )
        VaultFileType.OTHER -> Triple(
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.onSurfaceVariant,
            Icons.Outlined.InsertDriveFile
        )
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.background(bg)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(34.dp)
        )
    }
}
