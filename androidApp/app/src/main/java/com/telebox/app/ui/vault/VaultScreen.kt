package com.telebox.app.ui.vault

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.FloatingToolbarExitDirection
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.telebox.app.ui.components.FileSyncState
import com.telebox.app.ui.components.VaultBatchActions
import com.telebox.app.ui.components.VaultBottomActionOverlay
import com.telebox.app.ui.components.VaultCreateActions
import com.telebox.app.ui.components.VaultFileTile
import com.telebox.app.ui.components.VaultFileType
import com.telebox.app.ui.components.VaultFileUiModel
import com.telebox.app.ui.theme.TeleBoxNumericStyles
import com.telebox.app.ui.theme.TeleBoxTheme

@Immutable
data class VaultBreadcrumb(
    val folderId: String,
    val label: String
)

enum class VaultMimeFilter(val label: String) {
    ALL("All"),
    PHOTOS("Photos"),
    VIDEOS("Videos"),
    DOCS("Docs"),
    AUDIO("Audio"),
    ARCHIVES("Archives"),
    APKS("APKs")
}

enum class VaultLayoutMode { GRID, LIST }

enum class VaultSortOrder(val label: String) {
    DATE_DESC("Newest first"),
    NAME_ASC("Name (A–Z)"),
    SIZE_DESC("Largest first")
}

@Immutable
data class VaultScreenUiState(
    val breadcrumbs: List<VaultBreadcrumb> = listOf(VaultBreadcrumb("root", "Vault")),
    val items: List<VaultFileUiModel> = emptyList(),
    val selectedIds: Set<String> = emptySet(),
    val activeFilter: VaultMimeFilter = VaultMimeFilter.ALL,
    val layoutMode: VaultLayoutMode = VaultLayoutMode.GRID,
    val sortOrder: VaultSortOrder = VaultSortOrder.DATE_DESC,
    val searchQuery: String = "",
    val isRefreshing: Boolean = false
) {
    val isSelectionMode: Boolean get() = selectedIds.isNotEmpty()
    val selectedCount: Int get() = selectedIds.size
}

@Immutable
data class VaultScreenActions(
    val onSearchQueryChange: (String) -> Unit,
    val onBreadcrumbClick: (VaultBreadcrumb) -> Unit,
    val onFilterSelected: (VaultMimeFilter) -> Unit,
    val onToggleLayoutMode: () -> Unit,
    val onSortOrderSelected: (VaultSortOrder) -> Unit,
    val onRefresh: () -> Unit,
    val onItemClick: (VaultFileUiModel) -> Unit,
    val onItemLongClick: (VaultFileUiModel) -> Unit,
    val onSelectAll: () -> Unit,
    val onClearSelection: () -> Unit,
    val createActions: VaultCreateActions,
    val batchActions: VaultBatchActions
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VaultScreen(
    state: VaultScreenUiState,
    actions: VaultScreenActions,
    modifier: Modifier = Modifier,
    thumbnailContent: @Composable (VaultFileUiModel) -> Unit
) {
    val gridState = rememberLazyGridState()
    val listState = rememberLazyListState()

    // Hoisted out of AnimatedContent's non-composable transitionSpec lambda
    val layoutEffectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()

    val toolbarScrollBehavior = FloatingToolbarDefaults.exitAlwaysScrollBehavior(
        exitDirection = FloatingToolbarExitDirection.Bottom
    )

    // Hide the upload FAB menu when scrolling downward so content stays unobstructed
    val isGridScrollingUp = gridState.isScrollingUpOrAtTop()
    val isListScrollingUp = listState.isScrollingUpOrAtTop()
    val showFab = if (state.layoutMode == VaultLayoutMode.GRID) isGridScrollingUp else isListScrollingUp

    // Step up one folder on system Back when nested inside a subfolder (and not selecting)
    BackHandler(enabled = !state.isSelectionMode && state.breadcrumbs.size > 1) {
        val parent = state.breadcrumbs[state.breadcrumbs.lastIndex - 1]
        actions.onBreadcrumbClick(parent)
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
            // 1. Selection-aware top search / action bar
            VaultTopHeader(
                state = state,
                actions = actions,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            )

            // 2. Persistent folder breadcrumb pills
            VaultBreadcrumbBar(
                breadcrumbs = state.breadcrumbs,
                onBreadcrumbClick = actions.onBreadcrumbClick
            )

            // 3. Horizontal MIME filter chips
            VaultMimeFilterRow(
                activeFilter = state.activeFilter,
                onFilterSelected = actions.onFilterSelected
            )

            Spacer(modifier = Modifier.height(4.dp))

            // 4. Main Vault grid / list surface with Pull-to-Refresh
            PullToRefreshBox(
                isRefreshing = state.isRefreshing,
                onRefresh = actions.onRefresh,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                if (state.items.isEmpty()) {
                    VaultEmptyState(
                        hasActiveFilter = state.activeFilter != VaultMimeFilter.ALL || state.searchQuery.isNotBlank(),
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    AnimatedContent(
                        targetState = state.layoutMode,
                        transitionSpec = {
                            fadeIn(layoutEffectsSpec) togetherWith
                                fadeOut(layoutEffectsSpec)
                        },
                        label = "vault_layout_mode"
                    ) { mode ->
                        when (mode) {
                            VaultLayoutMode.GRID -> {
                                LazyVerticalGrid(
                                    state = gridState,
                                    columns = GridCells.Adaptive(minSize = 156.dp),
                                    contentPadding = PaddingValues(
                                        start = 16.dp,
                                        end = 16.dp,
                                        top = 8.dp,
                                        bottom = 112.dp // Clears FAB menu, floating toolbar & transfer pill
                                    ),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .nestedScroll(toolbarScrollBehavior)
                                ) {
                                    items(
                                        items = state.items,
                                        key = { it.id },
                                        contentType = { it.type }
                                    ) { item ->
                                        val isSelected = item.id in state.selectedIds
                                        VaultFileTile(
                                            item = item,
                                            isSelected = isSelected,
                                            isSelectionMode = state.isSelectionMode,
                                            onClick = { actions.onItemClick(item) },
                                            onLongClick = { actions.onItemLongClick(item) },
                                            thumbnailContent = if (item.hasThumbnail) {
                                                { thumbnailContent(item) }
                                            } else {
                                                null
                                            }
                                        )
                                    }
                                }
                            }

                            VaultLayoutMode.LIST -> {
                                LazyColumn(
                                    state = listState,
                                    contentPadding = PaddingValues(
                                        start = 16.dp,
                                        end = 16.dp,
                                        top = 8.dp,
                                        bottom = 112.dp
                                    ),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .nestedScroll(toolbarScrollBehavior)
                                ) {
                                    items(
                                        items = state.items,
                                        key = { it.id },
                                        contentType = { it.type }
                                    ) { item ->
                                        val isSelected = item.id in state.selectedIds
                                        VaultFileListRow(
                                            item = item,
                                            isSelected = isSelected,
                                            isSelectionMode = state.isSelectionMode,
                                            onClick = { actions.onItemClick(item) },
                                            onLongClick = { actions.onItemLongClick(item) },
                                            thumbnailContent = if (item.hasThumbnail) {
                                                { thumbnailContent(item) }
                                            } else {
                                                null
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 5. Floating thumb-zone overlay (Upload FAB Menu <-> Multi-Select HorizontalFloatingToolbar)
        VaultBottomActionOverlay(
            selectedCount = state.selectedCount,
            isListAtTopOrScrollingUp = showFab,
            createActions = actions.createActions,
            batchActions = actions.batchActions,
            toolbarScrollBehavior = toolbarScrollBehavior
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun VaultTopHeader(
    state: VaultScreenUiState,
    actions: VaultScreenActions,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    var sortMenuExpanded by remember { mutableStateOf(false) }

    // Hoisted out of AnimatedContent's non-composable transitionSpec lambda
    val headerEffectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()

    AnimatedContent(
        targetState = state.isSelectionMode,
        transitionSpec = {
            fadeIn(headerEffectsSpec) togetherWith
                fadeOut(headerEffectsSpec)
        },
        modifier = modifier.fillMaxWidth(),
        label = "vault_top_header_mode"
    ) { selecting ->
        if (selecting) {
            // Calm selection top bar (batch actions live at the bottom thumb zone)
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
                    IconButton(onClick = actions.onClearSelection) {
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
                            actions.onSelectAll()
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
            // Search pill + Sort + Grid/List toggle
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Box(modifier = Modifier.weight(1f)) {
                            if (state.searchQuery.isEmpty()) {
                                Text(
                                    text = "Search vault...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = state.searchQuery,
                                onValueChange = actions.onSearchQueryChange,
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    color = MaterialTheme.colorScheme.onSurface
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        AnimatedVisibility(visible = state.searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { actions.onSearchQueryChange("") },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Clear search",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                // Sort menu trigger
                Box {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.size(48.dp)
                    ) {
                        IconButton(onClick = { sortMenuExpanded = true }) {
                            Icon(
                                imageVector = Icons.Rounded.Sort,
                                contentDescription = "Sort files",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = sortMenuExpanded,
                        onDismissRequest = { sortMenuExpanded = false }
                    ) {
                        VaultSortOrder.entries.forEach { order ->
                            val active = order == state.sortOrder
                            DropdownMenuItem(
                                text = { Text(order.label) },
                                trailingIcon = if (active) {
                                    {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                } else {
                                    null
                                },
                                onClick = {
                                    sortMenuExpanded = false
                                    actions.onSortOrderSelected(order)
                                }
                            )
                        }
                    }
                }

                // Grid / List toggle
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.size(48.dp)
                ) {
                    IconButton(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            actions.onToggleLayoutMode()
                        }
                    ) {
                        Icon(
                            imageVector = if (state.layoutMode == VaultLayoutMode.GRID) {
                                Icons.Outlined.ViewAgenda
                            } else {
                                Icons.Outlined.GridView
                            },
                            contentDescription = if (state.layoutMode == VaultLayoutMode.GRID) {
                                "Switch to list view"
                            } else {
                                "Switch to grid view"
                            },
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VaultBreadcrumbBar(
    breadcrumbs: List<VaultBreadcrumb>,
    onBreadcrumbClick: (VaultBreadcrumb) -> Unit,
    modifier: Modifier = Modifier
) {
    val rowState = rememberLazyListState()

    // Keep the deepest active folder pill scrolled into view
    LaunchedEffect(breadcrumbs.size) {
        if (breadcrumbs.isNotEmpty()) {
            rowState.animateScrollToItem(breadcrumbs.lastIndex)
        }
    }

    LazyRow(
        state = rowState,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        itemsIndexed(
            items = breadcrumbs,
            key = { index, crumb -> "${crumb.folderId}_$index" }
        ) { index, crumb ->
            val isCurrent = index == breadcrumbs.lastIndex
            val isRoot = index == 0

            Surface(
                onClick = { if (!isCurrent) onBreadcrumbClick(crumb) },
                shape = CircleShape,
                color = if (isCurrent) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    if (isRoot) {
                        Icon(
                            imageVector = Icons.Rounded.Home,
                            contentDescription = null,
                            tint = if (isCurrent) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    Text(
                        text = crumb.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isCurrent) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1
                    )
                }
            }

            if (!isCurrent) {
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun VaultMimeFilterRow(
    activeFilter: VaultMimeFilter,
    onFilterSelected: (VaultMimeFilter) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current

    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        items(
            items = VaultMimeFilter.entries,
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

/**
 * List-mode counterpart to VaultFileTile: preserves MIME tinting, Vault Mint offline dot,
 * live chunk transfer ring, and expressive selection morphing.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun VaultFileListRow(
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

    val cornerRadius by animateDpAsState(
        targetValue = if (isSelected) 22.dp else 16.dp,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "list_row_corner"
    )
    val containerColor by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "list_row_color"
    )

    val rowShape = RoundedCornerShape(cornerRadius)

    Surface(
        shape = rowShape,
        color = containerColor,
        border = if (isSelected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = modifier
            .fillMaxWidth()
            .clip(rowShape)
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
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            // Leading 48dp preview / MIME badge
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
            ) {
                if (item.hasThumbnail && thumbnailContent != null) {
                    thumbnailContent()
                } else {
                    ListMimeGlyph(type = item.type)
                }

                if (item.syncState is FileSyncState.CachedOffline) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(3.dp)
                            .size(9.dp)
                            .background(extended.cachedOfflineBadge, CircleShape)
                            .border(1.5.dp, MaterialTheme.colorScheme.surfaceContainerLow, CircleShape)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${item.formattedSize} • ${item.formattedDate}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Trailing selection check or live transfer ring
            when {
                isSelected -> {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Selected",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }

                item.syncState is FileSyncState.Transferring -> {
                    CircularProgressIndicator(
                        progress = { item.syncState.progress.coerceIn(0f, 1f) },
                        strokeWidth = 2.5.dp,
                        color = extended.transferActiveRing,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ListMimeGlyph(type: VaultFileType) {
    val extended = TeleBoxTheme.extendedColors
    val (bg, tint, icon) = when (type) {
        VaultFileType.FOLDER -> Triple(
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
            Icons.Outlined.Folder
        )
        VaultFileType.DOCUMENT -> Triple(extended.mimeDocContainer, extended.mimeDocGlyph, Icons.Outlined.Description)
        VaultFileType.ARCHIVE -> Triple(extended.mimeArchiveContainer, extended.mimeArchiveGlyph, Icons.Outlined.FolderZip)
        VaultFileType.AUDIO -> Triple(extended.mimeAudioContainer, extended.mimeAudioGlyph, Icons.Outlined.AudioFile)
        VaultFileType.APK -> Triple(extended.mimeApkContainer, extended.mimeApkGlyph, Icons.Outlined.Android)
        VaultFileType.VIDEO -> Triple(extended.mimeVideoContainer, extended.mimeVideoGlyph, Icons.Outlined.Videocam)
        VaultFileType.IMAGE -> Triple(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurfaceVariant, Icons.Outlined.Image)
        VaultFileType.OTHER -> Triple(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurfaceVariant, Icons.Outlined.InsertDriveFile)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(bg)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(24.dp)
        )
    }
}

@Composable
private fun VaultEmptyState(
    hasActiveFilter: Boolean,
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
                    imageVector = Icons.Outlined.FolderOpen,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(34.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = if (hasActiveFilter) "No matching files" else "This folder is empty",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = if (hasActiveFilter) {
                "Try clearing your search or switching back to All."
            } else {
                "Tap + to upload files or create a new folder."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun LazyGridState.isScrollingUpOrAtTop(): Boolean {
    var previousIndex by remember(this) { mutableIntStateOf(firstVisibleItemIndex) }
    var previousOffset by remember(this) { mutableIntStateOf(firstVisibleItemScrollOffset) }
    return remember(this) {
        derivedStateOf {
            val result = when {
                firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0 -> true
                previousIndex != firstVisibleItemIndex -> previousIndex > firstVisibleItemIndex
                else -> previousOffset >= firstVisibleItemScrollOffset
            }
            previousIndex = firstVisibleItemIndex
            previousOffset = firstVisibleItemScrollOffset
            result
        }
    }.value
}

@Composable
private fun LazyListState.isScrollingUpOrAtTop(): Boolean {
    var previousIndex by remember(this) { mutableIntStateOf(firstVisibleItemIndex) }
    var previousOffset by remember(this) { mutableIntStateOf(firstVisibleItemScrollOffset) }
    return remember(this) {
        derivedStateOf {
            val result = when {
                firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0 -> true
                previousIndex != firstVisibleItemIndex -> previousIndex > firstVisibleItemIndex
                else -> previousOffset >= firstVisibleItemScrollOffset
            }
            previousIndex = firstVisibleItemIndex
            previousOffset = firstVisibleItemScrollOffset
            result
        }
    }.value
}
