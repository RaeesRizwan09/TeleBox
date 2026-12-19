package com.telebox.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.PermMedia
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.FloatingToolbarScrollBehavior
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.ToggleFloatingActionButtonDefaults.animateIcon
import androidx.compose.material3.animateFloatingActionButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

@Immutable
data class VaultBatchActions(
    val onDownload: () -> Unit,
    val onMove: () -> Unit,
    val onShare: () -> Unit,
    val onInfo: () -> Unit,
    val onDelete: () -> Unit,
    val onClearSelection: () -> Unit
)

@Immutable
data class VaultCreateActions(
    val onUploadFiles: () -> Unit,
    val onUploadMedia: () -> Unit,
    val onNewFolder: () -> Unit,
    val onImportFromLink: () -> Unit
)

private data class FabMenuActionItem(
    val label: String,
    val icon: ImageVector,
    val onClick: () -> Unit
)

/**
 * Idle Vault FAB Menu anchored at BottomEnd.
 * Uses M3 Expressive ToggleFloatingActionButton + spring-staggered FloatingActionButtonMenuItem pills.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BoxScope.TeleBoxFabMenu(
    visible: Boolean,
    actions: VaultCreateActions,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    var expanded by rememberSaveable { mutableStateOf(false) }

    // Collapse cleanly when the menu becomes unavailable (e.g. selection starts or search opens)
    LaunchedEffect(visible) {
        if (!visible) expanded = false
    }

    // Collapse cleanly on system Back gesture
    BackHandler(enabled = expanded) { expanded = false }

    val menuItems = remember(actions) {
        listOf(
            FabMenuActionItem("Upload files", Icons.Outlined.UploadFile, actions.onUploadFiles),
            FabMenuActionItem("Photos & videos", Icons.Outlined.PermMedia, actions.onUploadMedia),
            FabMenuActionItem("New folder", Icons.Outlined.CreateNewFolder, actions.onNewFolder),
            FabMenuActionItem("Import link", Icons.Outlined.Link, actions.onImportFromLink)
        )
    }

    FloatingActionButtonMenu(
        expanded = expanded && visible,
        modifier = modifier
            .align(Alignment.BottomEnd)
            .navigationBarsPadding()
            .zIndex(2f),
        button = {
            ToggleFloatingActionButton(
                checked = expanded && visible,
                onCheckedChange = { next ->
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    expanded = next
                },
                modifier = Modifier
                    .animateFloatingActionButton(
                        visible = visible || expanded,
                        alignment = Alignment.BottomEnd
                    )
                    .semantics {
                        contentDescription = if (expanded) "Close upload menu" else "Open upload menu"
                    }
            ) {
                Icon(
                    painter = rememberVectorPainter(
                        if (checkedProgress > 0.5f) Icons.Rounded.Close else Icons.Rounded.Add
                    ),
                    contentDescription = null,
                    modifier = Modifier.animateIcon({ checkedProgress })
                )
            }
        }
    ) {
        menuItems.forEach { item ->
            FloatingActionButtonMenuItem(
                onClick = {
                    expanded = false
                    item.onClick()
                },
                icon = {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = null
                    )
                },
                text = { Text(text = item.label) }
            )
        }
    }
}

/**
 * Multi-select HorizontalFloatingToolbar docked above the bottom edge.
 * Highlights "Download" as the wide primary pill action and groups Move, Share, Info, and Delete.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BoxScope.VaultSelectionFloatingToolbar(
    selectedCount: Int,
    actions: VaultBatchActions,
    modifier: Modifier = Modifier,
    scrollBehavior: FloatingToolbarScrollBehavior? = null
) {
    val isSelectionActive = selectedCount > 0
    val haptics = LocalHapticFeedback.current

    BackHandler(enabled = isSelectionActive) {
        actions.onClearSelection()
    }

    AnimatedVisibility(
        visible = isSelectionActive,
        modifier = modifier
            .align(Alignment.BottomCenter)
            .navigationBarsPadding()
            .offset(y = -FloatingToolbarDefaults.ScreenOffset)
            .zIndex(3f),
        enter = slideInVertically(
            animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
            initialOffsetY = { fullHeight -> fullHeight * 2 }
        ) + fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
        exit = slideOutVertically(
            animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
            targetOffsetY = { fullHeight -> fullHeight * 2 }
        ) + fadeOut(MaterialTheme.motionScheme.fastEffectsSpec())
    ) {
        HorizontalFloatingToolbar(
            expanded = true,
            scrollBehavior = scrollBehavior,
            colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors(),
            leadingContent = {
                IconButton(onClick = actions.onMove) {
                    Icon(
                        imageVector = Icons.Outlined.DriveFileMove,
                        contentDescription = "Move selected"
                    )
                }
                IconButton(onClick = actions.onShare) {
                    Icon(
                        imageVector = Icons.Outlined.Share,
                        contentDescription = "Share selected"
                    )
                }
            },
            content = {
                // Primary batch action (wide pill button inside the floating toolbar)
                FilledIconButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        actions.onDownload()
                    },
                    modifier = Modifier.width(64.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Download,
                        contentDescription = "Download $selectedCount items"
                    )
                }
            },
            trailingContent = {
                IconButton(
                    onClick = actions.onInfo,
                    enabled = selectedCount == 1
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = "File details"
                    )
                }
                IconButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        actions.onDelete()
                    }
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "Delete selected",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        )
    }
}

/**
 * Drop-in overlay for your Vault screen Box: automatically hides the upload FAB Menu
 * whenever multi-select is active so both floating surfaces never collide.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VaultBottomActionOverlay(
    selectedCount: Int,
    isListAtTopOrScrollingUp: Boolean,
    createActions: VaultCreateActions,
    batchActions: VaultBatchActions,
    modifier: Modifier = Modifier,
    toolbarScrollBehavior: FloatingToolbarScrollBehavior? = null
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 8.dp)
    ) {
        TeleBoxFabMenu(
            visible = selectedCount == 0 && isListAtTopOrScrollingUp,
            actions = createActions
        )

        VaultSelectionFloatingToolbar(
            selectedCount = selectedCount,
            actions = batchActions,
            scrollBehavior = toolbarScrollBehavior
        )
    }
}
