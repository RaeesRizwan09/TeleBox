package com.telebox.app.ui.media

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.telebox.app.ui.components.FileSyncState
import com.telebox.app.ui.components.VaultBatchActions
import com.telebox.app.ui.components.VaultSelectionFloatingToolbar
import com.telebox.app.ui.player.YumaMediaOverlay
import com.telebox.app.ui.player.YumaPlayerActions
import com.telebox.app.ui.player.YumaPlayerUiState
import com.telebox.app.ui.theme.TeleBoxNumericStyles
import com.telebox.app.ui.theme.TeleBoxTheme

enum class MediaTimelineFilter(val label: String) {
    ALL("All"),
    PHOTOS("Photos"),
    VIDEOS("Videos"),
    OFFLINE("On Device")
}

@Immutable
data class MediaTimelineItem(
    val id: String,
    val title: String,
    val isVideo: Boolean,
    val aspectRatio: Float = 1f,          // width / height (clamped cleanly in layout)
    val durationLabel: String? = null,    // e.g., "04:18" for videos
    val syncState: FileSyncState = FileSyncState.CloudOnly
)

@Immutable
data class MediaDateSection(
    val id: String,                       // e.g., "2026-12-18"
    val dateLabel: String,                // e.g., "Today", "Yesterday", "Dec 2026"
    val items: List<MediaTimelineItem>
)

@Immutable
data class MediaScreenUiState(
    val sections: List<MediaDateSection> = emptyList(),
    val activeFilter: MediaTimelineFilter = MediaTimelineFilter.ALL,
    val selectedIds: Set<String> = emptySet(),
    val totalCount: Int = 0,
    val isRefreshing: Boolean = false
) {
    val isSelectionMode: Boolean get() = selectedIds.isNotEmpty()
    val selectedCount: Int get() = selectedIds.size
}

@Immutable
data class MediaScreenActions(
    val onFilterSelected: (MediaTimelineFilter) -> Unit,
    val onRefresh: () -> Unit,
    val onMediaClick: (MediaTimelineItem) -> Unit,
    val onMediaLongClick: (MediaTimelineItem) -> Unit,
    val onSelectAll: () -> Unit,
    val onClearSelection: () -> Unit,
    val batchActions: VaultBatchActions
)

/**
 * Top-level host combining MediaScreen and YumaMediaOverlay inside a single
 * SharedTransitionLayout so tapping any thumbnail morphs seamlessly into the obsidian player.
 */
@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MediaGalleryWithYumaHost(
    mediaState: MediaScreenUiState,
    mediaActions: MediaScreenActions,
    activeMediaItem: MediaTimelineItem?,
    playerState: YumaPlayerUiState?,
    playerActions: YumaPlayerActions,
    modifier: Modifier = Modifier,
    thumbnailContent: @Composable (MediaTimelineItem) -> Unit,
    ambientArtwork: (@Composable BoxScope.(MediaTimelineItem) -> Unit)? = null,
    playerMediaContent: @Composable BoxScope.(MediaTimelineItem) -> Unit
) {
    // Hoisted out of AnimatedContent's non-composable transitionSpec lambda
    val mediaEffectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()

    SharedTransitionLayout(modifier = modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = activeMediaItem,
            transitionSpec = {
                fadeIn(mediaEffectsSpec) togetherWith
                    fadeOut(mediaEffectsSpec)
            },
            contentKey = { item -> item?.id ?: "media_timeline_grid" },
            label = "media_to_yuma_shared_transition"
        ) { openedItem ->
            if (openedItem == null || playerState == null) {
                MediaScreen(
                    state = mediaState,
                    actions = mediaActions,
                    sharedTransitionScope = this@SharedTransitionLayout,
                    animatedVisibilityScope = this@AnimatedContent,
                    thumbnailContent = thumbnailContent
                )
            } else {
                YumaMediaOverlay(
                    state = playerState,
                    actions = playerActions,
                    ambientArtwork = ambientArtwork?.let { provider ->
                        { provider(openedItem) }
                    },
                    mediaContent = {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .sharedElement(
                                    rememberSharedContentState(key = mediaSharedKey(openedItem.id)),
                                    animatedVisibilityScope = this@AnimatedContent
                                )
                        ) {
                            playerMediaContent(openedItem)
                        }
                    }
                )
            }
        }
    }
}

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalSharedTransitionApi::class
)
@Composable
fun MediaScreen(
    state: MediaScreenUiState,
    actions: MediaScreenActions,
    modifier: Modifier = Modifier,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    thumbnailContent: @Composable (MediaTimelineItem) -> Unit
) {
    val gridState = rememberLazyStaggeredGridState()

    BackHandler(enabled = state.isSelectionMode) {
        actions.onClearSelection()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            // 1. Header / Selection bar
            MediaTopHeader(
                state = state,
                onSelectAll = actions.onSelectAll,
                onClearSelection = actions.onClearSelection,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            )

            // 2. Quick media filter chips
            MediaFilterRow(
                activeFilter = state.activeFilter,
                onFilterSelected = actions.onFilterSelected
            )

            Spacer(modifier = Modifier.height(6.dp))

            // 3. Date-grouped aspect-preserving staggered grid
            PullToRefreshBox(
                isRefreshing = state.isRefreshing,
                onRefresh = actions.onRefresh,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                if (state.sections.isEmpty()) {
                    MediaEmptyState(
                        isFiltered = state.activeFilter != MediaTimelineFilter.ALL,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    LazyVerticalStaggeredGrid(
                        state = gridState,
                        columns = StaggeredGridCells.Adaptive(minSize = 116.dp),
                        contentPadding = PaddingValues(
                            start = 12.dp,
                            end = 12.dp,
                            top = 4.dp,
                            bottom = 112.dp
                        ),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalItemSpacing = 6.dp,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        state.sections.forEach { section ->
                            item(
                                key = "header_${section.id}",
                                span = StaggeredGridItemSpan.FullLine,
                                contentType = "date_header"
                            ) {
                                MediaDateHeader(
                                    dateLabel = section.dateLabel,
                                    itemCount = section.items.size
                                )
                            }

                            items(
                                items = section.items,
                                key = { it.id },
                                contentType = { if (it.isVideo) "video_tile" else "photo_tile" }
                            ) { item ->
                                val isSelected = item.id in state.selectedIds
                                val sharedModifier = if (
                                    sharedTransitionScope != null && animatedVisibilityScope != null
                                ) {
                                    with(sharedTransitionScope) {
                                        Modifier.sharedElement(
                                            rememberSharedContentState(key = mediaSharedKey(item.id)),
                                            animatedVisibilityScope = animatedVisibilityScope
                                        )
                                    }
                                } else {
                                    Modifier
                                }

                                MediaTimelineTile(
                                    item = item,
                                    isSelected = isSelected,
                                    isSelectionMode = state.isSelectionMode,
                                    onClick = { actions.onMediaClick(item) },
                                    onLongClick = { actions.onMediaLongClick(item) },
                                    sharedModifier = sharedModifier,
                                    thumbnailContent = { thumbnailContent(item) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Reuse the M3 Expressive multi-select floating toolbar from VaultActionControls.kt
        VaultSelectionFloatingToolbar(
            selectedCount = state.selectedCount,
            actions = actions.batchActions
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MediaTopHeader(
    state: MediaScreenUiState,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current

    // Hoisted out of AnimatedContent's non-composable transitionSpec lambda
    val headerEffectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()

    AnimatedContent(
        targetState = state.isSelectionMode,
        transitionSpec = {
            fadeIn(headerEffectsSpec) togetherWith
                fadeOut(headerEffectsSpec)
        },
        modifier = modifier.fillMaxWidth(),
        label = "media_top_header_mode"
    ) { selecting ->
        if (selecting) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 6.dp)
                ) {
                    IconButton(onClick = onClearSelection) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear selection",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Text(
                        text = "${state.selectedCount} selected",
                        style = TeleBoxNumericStyles.selectionCounter,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 4.dp)
                    )
                    IconButton(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectAll()
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SelectAll,
                            contentDescription = "Select all",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
            ) {
                Text(
                    text = "Media",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )

                if (state.totalCount > 0) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainer
                    ) {
                        Text(
                            text = "${state.totalCount} items",
                            style = TeleBoxNumericStyles.transferThroughput,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaFilterRow(
    activeFilter: MediaTimelineFilter,
    onFilterSelected: (MediaTimelineFilter) -> Unit
) {
    val haptics = LocalHapticFeedback.current

    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        items(
            items = MediaTimelineFilter.entries,
            key = { it.name }
        ) { filter ->
            val selected = filter == activeFilter
            FilterChip(
                selected = selected,
                onClick = {
                    if (!selected) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onFilterSelected(filter)
                    }
                },
                label = {
                    Text(
                        text = filter.label,
                        style = MaterialTheme.typography.labelMedium
                    )
                },
                shape = CircleShape,
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    selectedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    selectedLabelColor = MaterialTheme.colorScheme.primary
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = selected,
                    borderColor = Color.Transparent,
                    selectedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                )
            )
        }
    }
}

@Composable
private fun MediaDateHeader(
    dateLabel: String,
    itemCount: Int
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 6.dp, end = 6.dp, top = 14.dp, bottom = 6.dp)
    ) {
        Text(
            text = dateLabel,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = itemCount.toString(),
            style = TeleBoxNumericStyles.transferThroughput,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MediaTimelineTile(
    item: MediaTimelineItem,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    sharedModifier: Modifier,
    thumbnailContent: @Composable () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val extended = TeleBoxTheme.extendedColors

    val clampedRatio = item.aspectRatio.coerceIn(0.65f, 1.85f)

    val cornerRadius by animateDpAsState(
        targetValue = if (isSelected) 22.dp else 12.dp,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "media_tile_corner"
    )
    val contentInset by animateDpAsState(
        targetValue = if (isSelected) 6.dp else 0.dp,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "media_tile_inset"
    )

    val outerShape = RoundedCornerShape(cornerRadius)
    val innerShape = RoundedCornerShape(if (isSelected) 16.dp else 12.dp)

    Surface(
        shape = outerShape,
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = if (isSelected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = Modifier
            .fillMaxWidth()
            .clip(outerShape)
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
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(clampedRatio)
                .padding(contentInset)
                .clip(innerShape)
        ) {
            // Video-cover fallback surface: stays visible while artwork loads or when no thumb exists.
            if (item.isVideo) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    MaterialTheme.colorScheme.surfaceContainerHighest,
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                )
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f),
                        modifier = Modifier.size(36.dp)
                    )
                }
            }

            // Thumbnail bound to SharedTransitionLayout
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(sharedModifier)
            ) {
                thumbnailContent()
            }

            // Subtle bottom gradient scrim for legible badges on bright photos
            if (item.isVideo || item.syncState != FileSyncState.CloudOnly) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.58f))
                            )
                        )
                )
            }

            // Video duration glass pill (bottom-start)
            if (item.isVideo) {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.62f),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 4.dp, end = 7.dp, top = 2.dp, bottom = 2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Video",
                            tint = Color.White,
                            modifier = Modifier.size(13.dp)
                        )
                        if (!item.durationLabel.isNullOrBlank()) {
                            Text(
                                text = item.durationLabel,
                                style = TeleBoxNumericStyles.transferThroughput,
                                color = Color.White
                            )
                        }
                    }
                }
            }

            // Offline-cached Vault Mint dot or live transfer ring (bottom-end)
            when (val sync = item.syncState) {
                FileSyncState.CloudOnly -> Unit

                FileSyncState.CachedOffline -> {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(7.dp)
                            .size(10.dp)
                            .background(extended.cachedOfflineBadge, CircleShape)
                            .border(1.5.dp, Color.Black.copy(alpha = 0.45f), CircleShape)
                    )
                }

                is FileSyncState.Transferring -> {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp)
                            .size(22.dp)
                            .background(Color.Black.copy(alpha = 0.68f), CircleShape)
                    ) {
                        CircularProgressIndicator(
                            progress = { sync.progress.coerceIn(0f, 1f) },
                            strokeWidth = 2.dp,
                            color = extended.transferActiveRing,
                            trackColor = Color.White.copy(alpha = 0.25f),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            // Multi-select check badge (top-start)
            AnimatedVisibility(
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
        }
    }
}

@Composable
private fun MediaEmptyState(
    isFiltered: Boolean,
    modifier: Modifier = Modifier
) {
    Column(
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.padding(32.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.size(72.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.PhotoLibrary,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(34.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = if (isFiltered) "No media matches this filter" else "Your media timeline is empty",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = if (isFiltered) {
                "Switch back to All to see your full Telegram media vault."
            } else {
                "Photos and videos uploaded to TeleBox will appear here grouped by date."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

internal fun mediaSharedKey(id: String): String = "telebox_media_$id"
