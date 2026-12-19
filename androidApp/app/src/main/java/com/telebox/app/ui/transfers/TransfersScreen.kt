package com.telebox.app.ui.transfers

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.SdStorage
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.telebox.app.ui.components.VaultFileType
import com.telebox.app.ui.theme.TeleBoxNumericStyles
import com.telebox.app.ui.theme.TeleBoxTheme

enum class TransfersTab(val label: String) {
    ACTIVE_QUEUE("Active Queue"),
    ON_DEVICE("On Device")
}

enum class TransferDirection { UPLOAD, DOWNLOAD }

enum class TransferTaskStatus {
    CONNECTING,
    RUNNING,
    PAUSED,
    FAILED,
    COMPLETED
}

@Immutable
data class TransferTaskUiModel(
    val id: String,
    val fileName: String,
    val direction: TransferDirection,
    val status: TransferTaskStatus,
    val progress: Float?,                 // null while connecting; 0f..1f once chunks flow
    val transferredLabel: String,         // e.g., "42.8 MB / 120 MB"
    val speedLabel: String = "",          // e.g., "8.4 MB/s"
    val chunkLabel: String = "",          // e.g., "Chunk 85/240"
    val errorReason: String? = null
)

@Immutable
data class LocalDeviceFileUiModel(
    val id: String,
    val name: String,
    val type: VaultFileType,
    val formattedSize: String,            // e.g., "142 MB"
    val savedDateLabel: String,           // e.g., "Today, 11:20"
    val isExplicitDownload: Boolean       // true = Saved Download, false = Auto-Cached
)

@Immutable
data class LocalStorageSummary(
    val totalUsedLabel: String = "0 MB",
    val downloadsSizeLabel: String = "0 MB",
    val cacheSizeLabel: String = "0 MB",
    val cacheBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val quotaBytes: Long = 2L * 1024L * 1024L * 1024L // 2 GB visual reference
)

@Immutable
data class TransfersScreenUiState(
    val selectedTab: TransfersTab = TransfersTab.ACTIVE_QUEUE,
    val aggregateSpeedLabel: String = "",
    val isAllPaused: Boolean = false,
    val queueTasks: List<TransferTaskUiModel> = emptyList(),
    val localFiles: List<LocalDeviceFileUiModel> = emptyList(),
    val storageSummary: LocalStorageSummary = LocalStorageSummary()
) {
    val activeRunningCount: Int
        get() = queueTasks.count {
            it.status == TransferTaskStatus.RUNNING ||
                it.status == TransferTaskStatus.CONNECTING ||
                it.status == TransferTaskStatus.PAUSED
        }

    val hasCompletedTasks: Boolean
        get() = queueTasks.any { it.status == TransferTaskStatus.COMPLETED }
}

@Immutable
data class TransfersScreenActions(
    val onSelectTab: (TransfersTab) -> Unit,
    val onTogglePauseAll: () -> Unit,
    val onClearCompleted: () -> Unit,
    val onPauseTask: (String) -> Unit,
    val onResumeTask: (String) -> Unit,
    val onRetryTask: (String) -> Unit,
    val onCancelTask: (String) -> Unit,
    val onOpenLocalFile: (LocalDeviceFileUiModel) -> Unit,
    val onShareLocalFile: (LocalDeviceFileUiModel) -> Unit,
    val onDeleteLocalCopy: (LocalDeviceFileUiModel) -> Unit,
    val onClearOfflineCache: () -> Unit
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TransfersScreen(
    state: TransfersScreenUiState,
    actions: TransfersScreenActions,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    var showClearCacheDialog by rememberSaveable { mutableStateOf(false) }

    // Hoisted out of AnimatedContent's non-composable transitionSpec lambda
    val tabEffectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()

    if (showClearCacheDialog) {
        AlertDialog(
            onDismissRequest = { showClearCacheDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Outlined.CleaningServices,
                    contentDescription = null
                )
            },
            title = { Text("Clear offline cache?") },
            text = {
                Text(
                    "This removes ${state.storageSummary.cacheSizeLabel} of temporary media and " +
                        "thumbnail cache from this device. Your files remain safely stored in Telegram."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearCacheDialog = false
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        actions.onClearOfflineCache()
                    }
                ) {
                    Text("Clear cache")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearCacheDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        // Header
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            Text(
                text = "Transfers",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )

            AnimatedVisibility(
                visible = state.selectedTab == TransfersTab.ACTIVE_QUEUE && state.hasCompletedTasks
            ) {
                TextButton(onClick = actions.onClearCompleted) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteSweep,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Clear done")
                }
            }
        }

        // Segmented tab switcher
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            TransfersTab.entries.forEachIndexed { index, tab ->
                val countSuffix = when (tab) {
                    TransfersTab.ACTIVE_QUEUE -> if (state.activeRunningCount > 0) " (${state.activeRunningCount})" else ""
                    TransfersTab.ON_DEVICE -> if (state.localFiles.isNotEmpty()) " (${state.localFiles.size})" else ""
                }
                SegmentedButton(
                    selected = state.selectedTab == tab,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        actions.onSelectTab(tab)
                    },
                    shape = SegmentedButtonDefaults.itemShape(
                        index = index,
                        count = TransfersTab.entries.size
                    ),
                    label = {
                        Text(
                            text = "${tab.label}$countSuffix",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Tab content
        AnimatedContent(
            targetState = state.selectedTab,
            transitionSpec = {
                fadeIn(tabEffectsSpec) togetherWith
                    fadeOut(tabEffectsSpec)
            },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            label = "transfers_tab_switch"
        ) { tab ->
            when (tab) {
                TransfersTab.ACTIVE_QUEUE -> ActiveQueueList(
                    state = state,
                    actions = actions
                )

                TransfersTab.ON_DEVICE -> OnDeviceFilesList(
                    summary = state.storageSummary,
                    localFiles = state.localFiles,
                    onRequestClearCache = { showClearCacheDialog = true },
                    actions = actions
                )
            }
        }
    }
}

@Composable
private fun ActiveQueueList(
    state: TransfersScreenUiState,
    actions: TransfersScreenActions
) {
    if (state.queueTasks.isEmpty()) {
        TransfersEmptyState(
            title = "No active transfers",
            subtitle = "Uploads and offline downloads streamed via the local Rust MTProto engine appear here."
        )
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        if (state.activeRunningCount > 0) {
            item(key = "aggregate_throughput_banner") {
                AggregateThroughputCard(
                    activeCount = state.activeRunningCount,
                    aggregateSpeedLabel = state.aggregateSpeedLabel,
                    isAllPaused = state.isAllPaused,
                    onTogglePauseAll = actions.onTogglePauseAll
                )
            }
        }

        items(
            items = state.queueTasks,
            key = { it.id }
        ) { task ->
            TransferTaskCard(
                task = task,
                onPause = { actions.onPauseTask(task.id) },
                onResume = { actions.onResumeTask(task.id) },
                onRetry = { actions.onRetryTask(task.id) },
                onCancel = { actions.onCancelTask(task.id) }
            )
        }
    }
}

@Composable
private fun AggregateThroughputCard(
    activeCount: Int,
    aggregateSpeedLabel: String,
    isAllPaused: Boolean,
    onTogglePauseAll: () -> Unit
) {
    val haptics = LocalHapticFeedback.current

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isAllPaused) "Queue paused" else "MTProto live throughput",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (isAllPaused || aggregateSpeedLabel.isBlank()) "0.0 MB/s" else aggregateSpeedLabel,
                        style = TeleBoxNumericStyles.selectionCounter,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "• $activeCount active",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            FilledTonalButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onTogglePauseAll()
                },
                shape = CircleShape
            ) {
                Icon(
                    imageVector = if (isAllPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (isAllPaused) "Resume all" else "Pause all")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TransferTaskCard(
    task: TransferTaskUiModel,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val extended = TeleBoxTheme.extendedColors

    val directionIcon = if (task.direction == TransferDirection.UPLOAD) {
        Icons.Rounded.CloudUpload
    } else {
        Icons.Rounded.CloudDownload
    }

    val badgeContainer = when (task.status) {
        TransferTaskStatus.FAILED -> MaterialTheme.colorScheme.errorContainer
        TransferTaskStatus.COMPLETED -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.primaryContainer
    }
    val badgeTint = when (task.status) {
        TransferTaskStatus.FAILED -> MaterialTheme.colorScheme.onErrorContainer
        TransferTaskStatus.COMPLETED -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onPrimaryContainer
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                // Direction / status glyph
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = badgeContainer,
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = when (task.status) {
                                TransferTaskStatus.COMPLETED -> Icons.Rounded.CheckCircle
                                TransferTaskStatus.FAILED -> Icons.Rounded.ErrorOutline
                                else -> directionIcon
                            },
                            contentDescription = null,
                            tint = badgeTint,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = task.fileName,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))

                    val telemetryLine = buildString {
                        append(task.transferredLabel)
                        if (task.status == TransferTaskStatus.RUNNING && task.speedLabel.isNotBlank()) {
                            append(" • ")
                            append(task.speedLabel)
                        } else if (task.status == TransferTaskStatus.PAUSED) {
                            append(" • Paused")
                        } else if (task.status == TransferTaskStatus.CONNECTING) {
                            append(" • Connecting...")
                        } else if (task.status == TransferTaskStatus.COMPLETED) {
                            append(" • Verified")
                        }
                    }

                    Text(
                        text = telemetryLine,
                        style = TeleBoxNumericStyles.transferThroughput,
                        color = when (task.status) {
                            TransferTaskStatus.FAILED -> MaterialTheme.colorScheme.error
                            TransferTaskStatus.COMPLETED -> extended.cachedOfflineBadge
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (task.chunkLabel.isNotBlank() && task.status != TransferTaskStatus.COMPLETED) {
                        Text(
                            text = task.errorReason ?: task.chunkLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (task.status == TransferTaskStatus.FAILED) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.outline
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Task-level controls
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    when (task.status) {
                        TransferTaskStatus.RUNNING, TransferTaskStatus.CONNECTING -> {
                            FilledTonalIconButton(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onPause()
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Pause,
                                    contentDescription = "Pause transfer",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        TransferTaskStatus.PAUSED -> {
                            FilledTonalIconButton(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onResume()
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = "Resume transfer",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        TransferTaskStatus.FAILED -> {
                            FilledTonalIconButton(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onRetry()
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = "Retry transfer",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        TransferTaskStatus.COMPLETED -> Unit
                    }

                    if (task.status != TransferTaskStatus.COMPLETED) {
                        IconButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onCancel()
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Cancel transfer",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            // Progress rail (wavy when actively streaming, flat when paused/failed)
            if (task.status != TransferTaskStatus.COMPLETED) {
                Spacer(modifier = Modifier.height(10.dp))
                when (task.status) {
                    TransferTaskStatus.CONNECTING -> {
                        LinearWavyProgressIndicator(
                            color = extended.transferActiveRing,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                        )
                    }

                    TransferTaskStatus.RUNNING -> {
                        val safeProgress = task.progress?.coerceIn(0f, 1f)
                        if (safeProgress == null) {
                            LinearWavyProgressIndicator(
                                color = extended.transferActiveRing,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                            )
                        } else {
                            LinearWavyProgressIndicator(
                                progress = { safeProgress },
                                color = extended.transferActiveRing,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                            )
                        }
                    }

                    TransferTaskStatus.PAUSED, TransferTaskStatus.FAILED -> {
                        LinearProgressIndicator(
                            progress = { (task.progress ?: 0f).coerceIn(0f, 1f) },
                            color = if (task.status == TransferTaskStatus.FAILED) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.outline
                            },
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            strokeCap = StrokeCap.Round,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(CircleShape)
                        )
                    }

                    TransferTaskStatus.COMPLETED -> Unit
                }
            }
        }
    }
}

@Composable
private fun OnDeviceFilesList(
    summary: LocalStorageSummary,
    localFiles: List<LocalDeviceFileUiModel>,
    onRequestClearCache: () -> Unit,
    actions: TransfersScreenActions
) {
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item(key = "local_storage_summary") {
            LocalStorageFootprintCard(
                summary = summary,
                onRequestClearCache = onRequestClearCache
            )
        }

        if (localFiles.isEmpty()) {
            item(key = "empty_on_device") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 48.dp)
                ) {
                    TransfersEmptyState(
                        title = "No offline files yet",
                        subtitle = "Downloaded files and cached media ready for zero-latency playback show up here."
                    )
                }
            }
        } else {
            items(
                items = localFiles,
                key = { it.id }
            ) { file ->
                LocalDeviceFileRow(
                    file = file,
                    onOpen = { actions.onOpenLocalFile(file) },
                    onShare = { actions.onShareLocalFile(file) },
                    onDeleteLocalCopy = { actions.onDeleteLocalCopy(file) }
                )
            }
        }
    }
}

@Composable
private fun LocalStorageFootprintCard(
    summary: LocalStorageSummary,
    onRequestClearCache: () -> Unit
) {
    val usageFraction = if (summary.quotaBytes > 0L) {
        (summary.totalBytes.toFloat() / summary.quotaBytes.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.SdStorage,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = "Device Storage",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${summary.totalUsedLabel} used on phone",
                            style = TeleBoxNumericStyles.transferThroughput,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                FilledTonalButton(
                    onClick = onRequestClearCache,
                    enabled = summary.cacheBytes > 0L,
                    shape = CircleShape,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                ) {
                    Text("Clear cache")
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            LinearProgressIndicator(
                progress = { usageFraction },
                color = TeleBoxTheme.extendedColors.cachedOfflineBadge,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                strokeCap = StrokeCap.Round,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(CircleShape)
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Downloads: ${summary.downloadsSizeLabel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Temp Cache: ${summary.cacheSizeLabel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun LocalDeviceFileRow(
    file: LocalDeviceFileUiModel,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onDeleteLocalCopy: () -> Unit
) {
    val extended = TeleBoxTheme.extendedColors
    val (bg, tint, icon) = when (file.type) {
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

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onOpen)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(bg)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(22.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = file.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .background(extended.cachedOfflineBadge, CircleShape)
                    )
                    Text(
                        text = "${file.formattedSize} • ${if (file.isExplicitDownload) "Saved" else "Cached"} • ${file.savedDateLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            IconButton(
                onClick = onShare,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Share,
                    contentDescription = "Share file",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }

            IconButton(
                onClick = onDeleteLocalCopy,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = "Remove local copy",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun TransfersEmptyState(
    title: String,
    subtitle: String
) {
    Column(
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
