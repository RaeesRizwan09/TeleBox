package com.telebox.app.ui.state

import com.telebox.app.ui.components.FileSyncState
import com.telebox.app.ui.components.TransferPillState
import com.telebox.app.ui.components.VaultFileType
import com.telebox.app.ui.components.VaultFileUiModel
import com.telebox.app.ui.media.MediaDateSection
import com.telebox.app.ui.media.MediaTimelineItem
import com.telebox.app.ui.transfers.TransferDirection
import com.telebox.app.ui.transfers.TransferTaskStatus
import com.telebox.app.ui.transfers.TransferTaskUiModel
import com.telebox.app.ui.vault.FileInspectorUiModel
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow

// ============================================================================
// Adapter Models — Replace these with your exact UniFFI-generated Rust classes
// ============================================================================

data class RawRustVaultNode(
    val id: String,
    val name: String,
    val isFolder: Boolean,
    val mimeType: String,
    val sizeBytes: Long,
    val uploadedEpochSec: Long,
    val telegramFileId: String,
    val vaultPath: String,
    val sha256Hex: String?,
    val widthPx: Int?,
    val heightPx: Int?,
    val durationSec: Int?,
    val hasThumbnail: Boolean,
    val isCachedOffline: Boolean
)

data class RawRustTransferProgress(
    val taskId: String,
    val fileId: String,
    val fileName: String,
    val isUpload: Boolean,
    val stateCode: String,          // "connecting" | "running" | "paused" | "failed" | "completed"
    val transferredBytes: Long,
    val totalBytes: Long,
    val bytesPerSecond: Long,
    val completedChunks: Int,
    val totalChunks: Int,
    val errorMessage: String?
)

// ============================================================================
// Pure Mapping Functions (Run on Dispatchers.Default via .flowOn)
// ============================================================================

object TeleBoxStateMappers {

    private val shortDateFormatter = DateTimeFormatter.ofPattern("MMM d", Locale.US)
    private val inspectorDateFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy • HH:mm", Locale.US)
    private val monthYearFormatter = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)

    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "bmp", "avif")
    private val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "mov", "webm", "avi", "m4v", "3gp", "ts")

    private fun isImageNode(mimeType: String, fileName: String): Boolean {
        val mime = mimeType.lowercase(Locale.US).trim()
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        return mime.startsWith("image/") || ext in IMAGE_EXTENSIONS
    }

    private fun isVideoNode(mimeType: String, fileName: String): Boolean {
        val mime = mimeType.lowercase(Locale.US).trim()
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        if (mime.startsWith("image/") || ext in IMAGE_EXTENSIONS) return false
        return mime.startsWith("video/") || ext in VIDEO_EXTENSIONS
    }

    fun mapVaultFile(
        node: RawRustVaultNode,
        activeTransferByFileId: Map<String, RawRustTransferProgress>,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): VaultFileUiModel {
        val fileType = classifyVaultFileType(node.isFolder, node.mimeType, node.name)
        val syncState = resolveSyncState(
            isCachedOffline = node.isCachedOffline,
            activeTransfer = activeTransferByFileId[node.id]
        )

        return VaultFileUiModel(
            id = node.id,
            name = node.name,
            formattedSize = if (node.isFolder) "Folder" else formatByteSize(node.sizeBytes),
            formattedDate = formatShortDate(node.uploadedEpochSec, zoneId),
            type = fileType,
            syncState = syncState,
            hasThumbnail = node.hasThumbnail && !node.isFolder
        )
    }

    fun mapFileInspector(
        node: RawRustVaultNode,
        isOfflineToggleBusy: Boolean = false,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): FileInspectorUiModel {
        val exactBytes = "${NumberFormat.getIntegerInstance(Locale.US).format(node.sizeBytes)} bytes"
        return FileInspectorUiModel(
            id = node.id,
            name = node.name,
            type = classifyVaultFileType(node.isFolder, node.mimeType, node.name),
            mimeType = node.mimeType.ifBlank { "application/octet-stream" },
            formattedSize = formatByteSize(node.sizeBytes),
            exactBytesLabel = exactBytes,
            uploadedAtLabel = Instant.ofEpochSecond(node.uploadedEpochSec)
                .atZone(zoneId)
                .format(inspectorDateFormatter),
            vaultPath = node.vaultPath,
            telegramFileId = node.telegramFileId,
            sha256Hash = node.sha256Hex,
            isCachedOffline = node.isCachedOffline,
            isOfflineToggleBusy = isOfflineToggleBusy
        )
    }

    /**
     * Groups photo & video nodes into Today / Yesterday / Month-Year sections for MediaScreen.
     */
    fun mapMediaSections(
        nodes: List<RawRustVaultNode>,
        activeTransferByFileId: Map<String, RawRustTransferProgress>,
        zoneId: ZoneId = ZoneId.systemDefault(),
        today: LocalDate = LocalDate.now(zoneId)
    ): List<MediaDateSection> {
        val yesterday = today.minusDays(1)

        val mediaNodes = nodes
            .filter { !it.isFolder && (isImageNode(it.mimeType, it.name) || isVideoNode(it.mimeType, it.name)) }
            .sortedByDescending { it.uploadedEpochSec }

        val grouped = LinkedHashMap<String, Pair<String, MutableList<MediaTimelineItem>>>()

        mediaNodes.forEach { node ->
            val date = Instant.ofEpochSecond(node.uploadedEpochSec).atZone(zoneId).toLocalDate()
            val (sectionKey, sectionLabel) = when {
                date == today -> "today" to "Today"
                date == yesterday -> "yesterday" to "Yesterday"
                else -> "${date.year}-${date.monthValue}" to date.format(monthYearFormatter)
            }

            val ratio = if (node.widthPx != null && node.heightPx != null && node.heightPx > 0) {
                node.widthPx.toFloat() / node.heightPx.toFloat()
            } else {
                1f
            }

            val isVideo = isVideoNode(node.mimeType, node.name)
            val item = MediaTimelineItem(
                id = node.id,
                title = node.name,
                isVideo = isVideo,
                aspectRatio = ratio,
                durationLabel = if (isVideo) node.durationSec?.let(::formatDurationSeconds) else null,
                syncState = resolveSyncState(node.isCachedOffline, activeTransferByFileId[node.id])
            )

            grouped.getOrPut(sectionKey) { sectionLabel to mutableListOf() }.second.add(item)
        }

        return grouped.entries.map { (key, value) ->
            MediaDateSection(
                id = key,
                dateLabel = value.first,
                items = value.second.toList()
            )
        }
    }

    /**
     * Applies live transfer progress onto already-grouped media sections without
     * re-running date grouping. Returns the same list/items when nothing changed.
     */
    fun applyMediaTransferStates(
        sections: List<MediaDateSection>,
        activeTransferByFileId: Map<String, RawRustTransferProgress>
    ): List<MediaDateSection> {
        if (sections.isEmpty() || activeTransferByFileId.isEmpty()) return sections

        var anySectionChanged = false
        val updatedSections = sections.map { section ->
            var anyItemChanged = false
            val updatedItems = section.items.map { item ->
                val baseOffline = item.syncState is FileSyncState.CachedOffline
                val nextState = resolveSyncState(
                    isCachedOffline = baseOffline,
                    activeTransfer = activeTransferByFileId[item.id]
                )
                if (nextState != item.syncState) {
                    anyItemChanged = true
                    item.copy(syncState = nextState)
                } else {
                    item
                }
            }
            if (anyItemChanged) {
                anySectionChanged = true
                section.copy(items = updatedItems)
            } else {
                section
            }
        }
        return if (anySectionChanged) updatedSections else sections
    }

    fun mapTransferTask(raw: RawRustTransferProgress): TransferTaskUiModel {
        val status = when (raw.stateCode.lowercase(Locale.US)) {
            "connecting" -> TransferTaskStatus.CONNECTING
            "running" -> TransferTaskStatus.RUNNING
            "paused" -> TransferTaskStatus.PAUSED
            "failed" -> TransferTaskStatus.FAILED
            "completed" -> TransferTaskStatus.COMPLETED
            else -> TransferTaskStatus.CONNECTING
        }

        val progress = if (raw.totalBytes > 0L && status != TransferTaskStatus.CONNECTING) {
            (raw.transferredBytes.toFloat() / raw.totalBytes.toFloat()).coerceIn(0f, 1f)
        } else {
            null
        }

        val chunkLabel = if (raw.totalChunks > 0) {
            "Chunk ${raw.completedChunks}/${raw.totalChunks}"
        } else {
            ""
        }

        return TransferTaskUiModel(
            id = raw.taskId,
            fileName = raw.fileName,
            direction = if (raw.isUpload) TransferDirection.UPLOAD else TransferDirection.DOWNLOAD,
            status = status,
            progress = progress,
            transferredLabel = "${formatByteSize(raw.transferredBytes)} / ${formatByteSize(raw.totalBytes)}",
            speedLabel = if (raw.bytesPerSecond > 0L) formatTransferSpeed(raw.bytesPerSecond) else "",
            chunkLabel = chunkLabel,
            errorReason = raw.errorMessage
        )
    }

    /**
     * Aggregates active Rust transfer streams into the single docked ActiveTransferPill state.
     */
    fun deriveTransferPillState(tasks: List<RawRustTransferProgress>): TransferPillState {
        val live = tasks.filter {
            it.stateCode == "running" || it.stateCode == "connecting" || it.stateCode == "paused"
        }
        if (live.isEmpty()) return TransferPillState()

        val uploadCount = live.count { it.isUpload }
        val downloadCount = live.size - uploadCount
        val primaryLabel = when {
            uploadCount > 0 && downloadCount > 0 -> "${live.size} transfers"
            uploadCount == 1 -> "1 upload"
            uploadCount > 1 -> "$uploadCount uploads"
            downloadCount == 1 -> "1 download"
            else -> "$downloadCount downloads"
        }

        val allPaused = live.all { it.stateCode == "paused" }
        val totalSpeedBps = live.filter { it.stateCode == "running" }.sumOf { it.bytesPerSecond }
        val sumTotalBytes = live.sumOf { it.totalBytes }
        val sumTransferredBytes = live.sumOf { it.transferredBytes }

        val aggregateProgress = if (sumTotalBytes > 0L && live.any { it.stateCode != "connecting" }) {
            (sumTransferredBytes.toFloat() / sumTotalBytes.toFloat()).coerceIn(0f, 1f)
        } else {
            Float.NaN
        }

        return TransferPillState(
            activeCount = live.size,
            primaryLabel = primaryLabel,
            formattedSpeed = if (totalSpeedBps > 0L) formatTransferSpeed(totalSpeedBps) else "",
            aggregateProgress = aggregateProgress,
            isPaused = allPaused
        )
    }

    // ========================================================================
    // Classification & Formatting Helpers (Tabular-Friendly)
    // ========================================================================

    fun classifyVaultFileType(isFolder: Boolean, mimeType: String, fileName: String): VaultFileType {
        if (isFolder) return VaultFileType.FOLDER
        val mime = mimeType.lowercase(Locale.US)
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)

        return when {
            isImageNode(mimeType, fileName) -> VaultFileType.IMAGE
            isVideoNode(mimeType, fileName) -> VaultFileType.VIDEO
            mime.startsWith("audio/") -> VaultFileType.AUDIO
            mime == "application/vnd.android.package-archive" || ext == "apk" || ext == "apks" -> VaultFileType.APK
            ext in setOf("zip", "rar", "7z", "tar", "gz", "xz") || mime.contains("zip") || mime.contains("archive") -> {
                VaultFileType.ARCHIVE
            }
            mime.startsWith("text/") || mime == "application/pdf" || ext in setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "md", "txt") -> {
                VaultFileType.DOCUMENT
            }
            else -> VaultFileType.OTHER
        }
    }

    fun formatByteSize(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        val group = (log10(bytes.toDouble()) / log10(1024.0)).toInt().coerceIn(0, units.lastIndex)
        val value = bytes / 1024.0.pow(group.toDouble())
        return if (group == 0) {
            "$bytes B"
        } else {
            String.format(Locale.US, "%.1f %s", value, units[group])
        }
    }

    fun formatTransferSpeed(bytesPerSecond: Long): String = "${formatByteSize(bytesPerSecond)}/s"

    fun formatDurationSeconds(totalSec: Int): String {
        val safe = totalSec.coerceAtLeast(0)
        val hours = safe / 3600
        val minutes = (safe % 3600) / 60
        val seconds = safe % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    private fun formatShortDate(epochSec: Long, zoneId: ZoneId): String {
        return Instant.ofEpochSecond(epochSec).atZone(zoneId).format(shortDateFormatter)
    }

    private fun resolveSyncState(
        isCachedOffline: Boolean,
        activeTransfer: RawRustTransferProgress?
    ): FileSyncState {
        if (activeTransfer != null &&
            (activeTransfer.stateCode == "running" || activeTransfer.stateCode == "connecting")
        ) {
            val fraction = if (activeTransfer.totalBytes > 0L) {
                (activeTransfer.transferredBytes.toFloat() / activeTransfer.totalBytes.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
            return FileSyncState.Transferring(fraction)
        }
        return if (isCachedOffline) FileSyncState.CachedOffline else FileSyncState.CloudOnly
    }
}
