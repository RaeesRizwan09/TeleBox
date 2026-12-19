package com.telebox.app.ui.vault

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.OfflinePin
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.telebox.app.ui.components.VaultFileType
import com.telebox.app.ui.theme.TeleBoxNumericStyles
import com.telebox.app.ui.theme.TeleBoxTheme

// ============================================================================
// Modal UI Models
// ============================================================================

@Immutable
data class FileInspectorUiModel(
    val id: String,
    val name: String,
    val type: VaultFileType,
    val mimeType: String,                  // e.g., "video/mp4" or "application/pdf"
    val formattedSize: String,             // e.g., "142.8 MB"
    val exactBytesLabel: String,           // e.g., "149,736,243 bytes"
    val uploadedAtLabel: String,           // e.g., "Dec 18, 2026 • 14:22"
    val vaultPath: String,                 // e.g., "/Vault/Robotics/TARS"
    val telegramFileId: String,            // Persistent Telegram document/message reference
    val sha256Hash: String?,               // Optional SHA-256 checksum
    val isCachedOffline: Boolean,
    val isOfflineToggleBusy: Boolean = false
)

@Immutable
data class MoveFolderEntry(
    val id: String,
    val name: String,
    val itemCount: Int
)

@Immutable
data class MoveDestinationUiState(
    val movingItemCount: Int,
    val movingSingleName: String? = null,
    val breadcrumbs: List<VaultBreadcrumb>,
    val subfolders: List<MoveFolderEntry>,
    val canMoveHere: Boolean,
    val blockedReason: String? = null      // e.g., "Already in this folder"
)

@Immutable
sealed interface VaultModalState {
    data object None : VaultModalState

    data class FileInspector(val file: FileInspectorUiModel) : VaultModalState

    data class MovePicker(val state: MoveDestinationUiState) : VaultModalState

    data class NewFolder(val parentFolderName: String) : VaultModalState

    data object ImportLink : VaultModalState

    data class DeleteConfirm(
        val itemCount: Int,
        val singleItemName: String? = null,
        val hasLocalCachedCopies: Boolean = false
    ) : VaultModalState
}

@Immutable
data class VaultModalActions(
    val onDismiss: () -> Unit,
    val onToggleOfflineCache: (fileId: String, keepOffline: Boolean) -> Unit,
    val onShareFile: (fileId: String) -> Unit,
    val onRenameFile: (fileId: String) -> Unit,
    val onOpenMoveFolder: (folderId: String) -> Unit,
    val onMoveBreadcrumbClick: (VaultBreadcrumb) -> Unit,
    val onCreateFolderInMovePicker: () -> Unit,
    val onConfirmMoveHere: (destinationFolderId: String) -> Unit,
    val onCreateFolder: (folderName: String) -> Unit,
    val onImportLink: (url: String) -> Unit,
    val onDeleteCloudAndLocal: () -> Unit,
    val onDeleteLocalCopiesOnly: () -> Unit,
    val onCopiedToClipboard: (label: String) -> Unit = {}
)

/**
 * Single modal host for VaultScreen / MediaScreen.
 * Prevents multiple sheets or dialogs from overlapping.
 */
@Composable
fun VaultModalsHost(
    modalState: VaultModalState,
    actions: VaultModalActions
) {
    when (modalState) {
        VaultModalState.None -> Unit

        is VaultModalState.FileInspector -> FileInspectorBottomSheet(
            file = modalState.file,
            onDismiss = actions.onDismiss,
            onToggleOffline = { keep -> actions.onToggleOfflineCache(modalState.file.id, keep) },
            onShare = { actions.onShareFile(modalState.file.id) },
            onRename = { actions.onRenameFile(modalState.file.id) },
            onCopied = actions.onCopiedToClipboard
        )

        is VaultModalState.MovePicker -> MoveToFolderBottomSheet(
            state = modalState.state,
            onDismiss = actions.onDismiss,
            onBreadcrumbClick = actions.onMoveBreadcrumbClick,
            onOpenFolder = actions.onOpenMoveFolder,
            onNewFolderClick = actions.onCreateFolderInMovePicker,
            onConfirmMoveHere = actions.onConfirmMoveHere
        )

        is VaultModalState.NewFolder -> NewFolderDialog(
            parentFolderName = modalState.parentFolderName,
            onDismiss = actions.onDismiss,
            onConfirm = actions.onCreateFolder
        )

        VaultModalState.ImportLink -> ImportLinkDialog(
            onDismiss = actions.onDismiss,
            onConfirm = actions.onImportLink
        )

        is VaultModalState.DeleteConfirm -> DeleteVaultItemsDialog(
            itemCount = modalState.itemCount,
            singleItemName = modalState.singleItemName,
            hasLocalCachedCopies = modalState.hasLocalCachedCopies,
            onDismiss = actions.onDismiss,
            onConfirmDeleteCloud = actions.onDeleteCloudAndLocal,
            onConfirmDeleteLocalOnly = actions.onDeleteLocalCopiesOnly
        )
    }
}

// ============================================================================
// 1. File Inspector Bottom Sheet
// ============================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileInspectorBottomSheet(
    file: FileInspectorUiModel,
    onDismiss: () -> Unit,
    onToggleOffline: (Boolean) -> Unit,
    onShare: () -> Unit,
    onRename: () -> Unit,
    onCopied: (String) -> Unit = {}
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val extended = TeleBoxTheme.extendedColors

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            // Header: MIME glyph + filename + quick actions
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                InspectorMimeBadge(type = file.type)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = file.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${file.formattedSize} • ${file.mimeType}",
                        style = TeleBoxNumericStyles.transferThroughput,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Quick Share & Rename row
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                FilledTonalButton(
                    onClick = onShare,
                    shape = CircleShape,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Share,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Share")
                }

                FilledTonalButton(
                    onClick = onRename,
                    shape = CircleShape,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DriveFileRenameOutline,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Rename")
                }
            }

            // Offline Cache Toggle Card
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.OfflinePin,
                        contentDescription = null,
                        tint = if (file.isCachedOffline) {
                            extended.cachedOfflineBadge
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(22.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Available Offline",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (file.isCachedOffline) {
                                "Cached on device for instant access"
                            } else {
                                "Download a local copy for zero-latency viewing"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = file.isCachedOffline,
                        enabled = !file.isOfflineToggleBusy,
                        onCheckedChange = { checked ->
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleOffline(checked)
                        }
                    )
                }
            }

            // Core Metadata Group (tonal containment, no dividers)
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    InspectorKeyValueRow(label = "MIME Type", value = file.mimeType, isMono = true)
                    InspectorKeyValueRow(
                        label = "Exact Size",
                        value = "${file.formattedSize} (${file.exactBytesLabel})",
                        isMono = true
                    )
                    InspectorKeyValueRow(label = "Uploaded", value = file.uploadedAtLabel, isMono = false)
                    InspectorKeyValueRow(label = "Vault Path", value = file.vaultPath, isMono = false)
                }
            }

            // Technical Identifiers Group (Copyable Telegram ID & SHA-256)
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    InspectorCopyableRow(
                        label = "Telegram File ID",
                        value = file.telegramFileId,
                        onCopy = {
                            copyPlainText(context, "Telegram File ID", file.telegramFileId)
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onCopied("Telegram File ID")
                        }
                    )

                    if (!file.sha256Hash.isNullOrBlank()) {
                        InspectorCopyableRow(
                            label = "SHA-256 Checksum",
                            value = file.sha256Hash,
                            onCopy = {
                                copyPlainText(context, "SHA-256", file.sha256Hash)
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onCopied("SHA-256 Checksum")
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InspectorKeyValueRow(
    label: String,
    value: String,
    isMono: Boolean
) {
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = if (isMono) TeleBoxNumericStyles.transferThroughput else MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun InspectorCopyableRow(
    label: String,
    value: String,
    onCopy: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = TeleBoxNumericStyles.transferThroughput,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis
            )
        }
        IconButton(
            onClick = onCopy,
            modifier = Modifier.size(36.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.ContentCopy,
                contentDescription = "Copy $label",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun InspectorMimeBadge(type: VaultFileType) {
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
            .size(48.dp)
            .clip(RoundedCornerShape(14.dp))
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

// ============================================================================
// 2. Move-to-Folder Picker Bottom Sheet
// ============================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoveToFolderBottomSheet(
    state: MoveDestinationUiState,
    onDismiss: () -> Unit,
    onBreadcrumbClick: (VaultBreadcrumb) -> Unit,
    onOpenFolder: (String) -> Unit,
    onNewFolderClick: () -> Unit,
    onConfirmMoveHere: (String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val haptics = LocalHapticFeedback.current
    val currentFolder = state.breadcrumbs.lastOrNull()

    val headerTitle = if (state.movingItemCount == 1 && !state.movingSingleName.isNullOrBlank()) {
        "Move \"${state.movingSingleName}\""
    } else {
        "Move ${state.movingItemCount} items"
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
        ) {
            // Sheet Header + inline New Folder button
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DriveFileMove,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = headerTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(onClick = onNewFolderClick) {
                    Icon(
                        imageVector = Icons.Outlined.CreateNewFolder,
                        contentDescription = "New folder here",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Destination breadcrumbs
            LazyRow(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                itemsIndexed(
                    items = state.breadcrumbs,
                    key = { index, crumb -> "${crumb.folderId}_$index" }
                ) { index, crumb ->
                    val isCurrent = index == state.breadcrumbs.lastIndex
                    Surface(
                        onClick = { if (!isCurrent) onBreadcrumbClick(crumb) },
                        shape = CircleShape,
                        color = if (isCurrent) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            if (index == 0) {
                                Icon(
                                    imageVector = Icons.Rounded.Home,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                            Text(
                                text = crumb.label,
                                style = MaterialTheme.typography.labelMedium,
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

            Spacer(modifier = Modifier.height(12.dp))

            // Subfolder list
            if (state.subfolders.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No subfolders inside ${currentFolder?.label ?: "this folder"}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 22.dp)
                    )
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 2.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp)
                ) {
                    items(
                        items = state.subfolders,
                        key = { it.id }
                    ) { folder ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .clickable {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onOpenFolder(folder.id)
                                }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Outlined.Folder,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = folder.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${folder.itemCount} items",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                Icon(
                                    imageVector = Icons.Rounded.ChevronRight,
                                    contentDescription = "Open folder",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(visible = !state.canMoveHere && !state.blockedReason.isNullOrBlank()) {
                Text(
                    text = state.blockedReason.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 10.dp)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Action buttons
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = CircleShape,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Cancel")
                }

                Button(
                    onClick = {
                        currentFolder?.let { target ->
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onConfirmMoveHere(target.folderId)
                        }
                    },
                    enabled = state.canMoveHere && currentFolder != null,
                    shape = CircleShape,
                    modifier = Modifier.weight(1.4f)
                ) {
                    Text("Move here")
                }
            }
        }
    }
}

// ============================================================================
// 3. New Folder & Import Link Dialogs
// ============================================================================

@Composable
fun NewFolderDialog(
    parentFolderName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var folderName by rememberSaveable { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    val trimmed = folderName.trim()
    val hasInvalidChars = trimmed.contains('/') || trimmed.contains('\\')
    val isValid = trimmed.isNotEmpty() && !hasInvalidChars

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        icon = {
            Icon(
                imageVector = Icons.Outlined.CreateNewFolder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = { Text("New folder") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Create inside $parentFolderName",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = folderName,
                    onValueChange = { folderName = it.take(64) },
                    label = { Text("Folder name") },
                    placeholder = { Text("e.g., Robotics Backups") },
                    singleLine = true,
                    isError = hasInvalidChars,
                    supportingText = if (hasInvalidChars) {
                        { Text("Folder names cannot contain / or \\") }
                    } else {
                        null
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (isValid) onConfirm(trimmed) }),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(trimmed) },
                enabled = isValid,
                shape = CircleShape
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun ImportLinkDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var rawUrl by rememberSaveable { mutableStateOf("") }

    val trimmed = rawUrl.trim()
    val looksLikeValidLink = trimmed.startsWith("https://", ignoreCase = true) ||
        trimmed.startsWith("http://", ignoreCase = true) ||
        trimmed.startsWith("t.me/", ignoreCase = true) ||
        trimmed.startsWith("tg://", ignoreCase = true)

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        icon = {
            Icon(
                imageVector = Icons.Outlined.Link,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = { Text("Import from link") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Paste a Telegram message link (t.me/...) or direct file URL to queue it in TeleBox.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = rawUrl,
                    onValueChange = { rawUrl = it },
                    label = { Text("Link URL") },
                    placeholder = { Text("https://t.me/...") },
                    singleLine = true,
                    isError = trimmed.isNotEmpty() && !looksLikeValidLink,
                    supportingText = if (trimmed.isNotEmpty() && !looksLikeValidLink) {
                        { Text("Enter an https://, http://, or t.me/ link") }
                    } else {
                        null
                    },
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                val pasted = readClipboardText(context)
                                if (!pasted.isNullOrBlank()) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    rawUrl = pasted.trim()
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ContentPaste,
                                contentDescription = "Paste from clipboard"
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { if (looksLikeValidLink) onConfirm(trimmed) }
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(trimmed) },
                enabled = looksLikeValidLink,
                shape = CircleShape
            ) {
                Text("Import")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

// ============================================================================
// 4. Delete Confirmation Dialog (Cloud vs. Local Copy Safeguard)
// ============================================================================

@Composable
fun DeleteVaultItemsDialog(
    itemCount: Int,
    singleItemName: String?,
    hasLocalCachedCopies: Boolean,
    onDismiss: () -> Unit,
    onConfirmDeleteCloud: () -> Unit,
    onConfirmDeleteLocalOnly: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val titleText = if (itemCount == 1 && !singleItemName.isNullOrBlank()) {
        "Delete \"$singleItemName\"?"
    } else {
        "Delete $itemCount items?"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        icon = {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error
            )
        },
        title = {
            Text(
                text = titleText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Deleting removes the file permanently from your Telegram vault channel and any cached copy on this device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (hasLocalCachedCopies) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = "Just want to free phone space?",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onConfirmDeleteLocalOnly()
                                }
                            ) {
                                Text("Local only")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onConfirmDeleteCloud()
                },
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                )
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Delete")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

// ============================================================================
// Clipboard Helpers (Zero Compose deprecation warnings across API 26+)
// ============================================================================

private fun copyPlainText(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}

private fun readClipboardText(context: Context): String? {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
    val clip = clipboard.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).coerceToText(context)?.toString()
}
