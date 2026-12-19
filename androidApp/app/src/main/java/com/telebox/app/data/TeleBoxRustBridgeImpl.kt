package com.telebox.app.data

import android.content.Context
import android.util.Base64
import com.telebox.app.ui.settings.SettingsAccountUiModel
import com.telebox.app.ui.state.AuthSubmitOutcome
import com.telebox.app.ui.state.RawRustTransferProgress
import com.telebox.app.ui.state.RawRustVaultNode
import com.telebox.app.ui.state.TeleBoxRustBridge
import com.telebox.app.ui.state.TeleBoxStateMappers
import com.telebox.app.ui.transfers.LocalDeviceFileUiModel
import com.telebox.app.ui.transfers.LocalStorageSummary
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Production adapter between the Compose state layer ([TeleBoxRustBridge]) and the
 * existing Rust UniFFI engine (exposed through [TelegramRepository]).
 *
 * Owns no UI state beyond caches/derived flows. All heavy IO runs off the main thread.
 */
class TeleBoxRustBridgeImpl(
    context: Context,
    private val repository: TelegramRepository,
    private val preferencesStore: PreferencesStore,
    private val scope: CoroutineScope
) : TeleBoxRustBridge {

    private val appContext: Context = context.applicationContext

    private val sessionMeta = appContext.getSharedPreferences("telebox_session_meta", Context.MODE_PRIVATE)
    private val localCopyPrefs = appContext.getSharedPreferences("telebox_local_copies", Context.MODE_PRIVATE)

    // ─── Flows exposed to TeleBoxViewModel ───────────────────────────────────
    private val _isAuthenticated = MutableStateFlow(false)
    override val isAuthenticatedFlow: Flow<Boolean> = _isAuthenticated.asStateFlow()

    private val _account = MutableStateFlow(defaultAccount())
    override val accountFlow: Flow<SettingsAccountUiModel> = _account.asStateFlow()

    private val _allVaultNodes = MutableStateFlow<List<RawRustVaultNode>>(emptyList())
    override val allVaultNodesFlow: Flow<List<RawRustVaultNode>> = _allVaultNodes.asStateFlow()

    private val _activeTransfers = MutableStateFlow<List<RawRustTransferProgress>>(emptyList())
    override val activeTransfersFlow: Flow<List<RawRustTransferProgress>> = _activeTransfers.asStateFlow()

    private val _localDeviceFiles = MutableStateFlow<List<LocalDeviceFileUiModel>>(emptyList())
    override val localDeviceFilesFlow: Flow<List<LocalDeviceFileUiModel>> = _localDeviceFiles.asStateFlow()

    private val _localStorageSummary = MutableStateFlow(LocalStorageSummary())
    override val localStorageSummaryFlow: Flow<LocalStorageSummary> = _localStorageSummary.asStateFlow()

    // Exposed for the auth screen QR renderer.
    private val _qrPayload = MutableStateFlow<String?>(null)
    val qrPayload: StateFlow<String?> = _qrPayload.asStateFlow()

    // ─── Caches / internal state ─────────────────────────────────────────────
    private val stateLock = Any()
    private val knownNodes = LinkedHashMap<String, RawRustVaultNode>()
    private val folderSnapshots = LinkedHashMap<String, List<RawRustVaultNode>>()
    private val nodeFolderKey = HashMap<String, String>()
    private val fileFolderKey = HashMap<String, String>()

    @Volatile
    private var foldersCache: List<TelegramFolder> = emptyList()
    private val folderParentKeyOverride = ConcurrentHashMap<Long, String>()
    private val folderMutex = Mutex()

    @Volatile
    private var cachedNodeIds: Set<String> = emptySet()

    @Volatile
    private var cacheLimitBytes: Long = 2L * 1024L * 1024L * 1024L

    private var qrPollJob: Job? = null

    // ─── Transfer bookkeeping ────────────────────────────────────────────────
    private data class TransferMeta(
        val taskId: String,
        val nodeId: String?,
        val fileId: String,
        val fileName: String,
        val isUpload: Boolean,
        val uploadPath: String? = null,
        val messageId: Long? = null,
        val folderId: Long? = null,
        val destPath: String? = null,
        val totalBytes: Long = 0L
    )

    private val transferLock = Any()
    private val transferTasks = LinkedHashMap<String, RawRustTransferProgress>()
    private val transferMeta = ConcurrentHashMap<String, TransferMeta>()
    private val transferJobs = ConcurrentHashMap<String, Job>()
    private val pausedTaskIds = ConcurrentHashMap.newKeySet<String>()
    private val cancelledTaskIds = ConcurrentHashMap.newKeySet<String>()
    private var taskSequence = 0L

    init {
        scope.launch {
            repository.uploadProgress.collect { payload -> onTransferProgress(payload, isUpload = true) }
        }
        scope.launch {
            repository.downloadProgress.collect { payload -> onTransferProgress(payload, isUpload = false) }
        }
        scope.launch { refreshLocalStorageInternal() }
        scope.launch { restoreSession() }
        scope.launch {
            // Keep download/cache usage labels current while transfers settle.
            while (isActive) {
                delay(4_000L)
                runCatching { refreshLocalStorageInternal() }
            }
        }
    }

    // ========================================================================
    // Session + Account
    // ========================================================================
    private suspend fun restoreSession() {
        val apiId = preferencesStore.getApiId()?.trim()?.toIntOrNull()
        val apiHash = preferencesStore.getApiHash()?.trim()
        if (apiId != null && !apiHash.isNullOrBlank()) {
            val connected = runCatching {
                repository.connect(apiId)
                repository.checkConnection()
            }.getOrDefault(false)
            if (connected) {
                runCatching { onAuthenticated() }
            }
        }
        updateAccount()
    }

    private suspend fun requireCredentials(): Pair<Int, String> {
        val apiId = preferencesStore.getApiId()?.trim()?.toIntOrNull()
            ?: error("Telegram API ID is missing. Configure it in Telegram Drive first.")
        val apiHash = preferencesStore.getApiHash()?.trim()
        if (apiHash.isNullOrBlank()) {
            error("Telegram API hash is missing. Configure it in Telegram Drive first.")
        }
        repository.connect(apiId)
        return apiId to apiHash
    }

    private suspend fun onAuthenticated() {
        _isAuthenticated.value = true
        updateAccount()
        runCatching { refreshLocalStorageInternal() }
        runCatching { refreshAllNodesInternal() }
    }

    private suspend fun updateAccount() {
        val apiId = preferencesStore.getApiId().orEmpty().trim()
        val apiHash = preferencesStore.getApiHash().orEmpty().trim()
        val authed = _isAuthenticated.value
        val phone = sessionMeta.getString("phone", null)
        _account.value = SettingsAccountUiModel(
            displayName = "Telegram Vault",
            username = if (authed) "Telegram Drive" else "",
            maskedPhone = maskPhone(phone),
            dcLabel = if (authed) "DC 4 (Amsterdam) • grammers MTProto" else "Not connected",
            sessionKeyFingerprint = if (apiId.isNotBlank() && apiHash.isNotBlank()) {
                sessionFingerprint(apiId, apiHash)
            } else {
                ""
            }
        )
    }

    private fun defaultAccount() = SettingsAccountUiModel(
        displayName = "Telegram Vault",
        username = "",
        maskedPhone = "+•• ••• ••••",
        dcLabel = "Connecting...",
        sessionKeyFingerprint = ""
    )

    private fun maskPhone(phone: String?): String {
        val digits = phone.orEmpty().filter { it.isDigit() }
        if (digits.length < 4) return "+•• ••• ••••"
        val prefix = digits.take(2)
        val suffix = digits.takeLast(4)
        return "+$prefix ••• ••• $suffix"
    }

    private fun sessionFingerprint(apiId: String, apiHash: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$apiId:$apiHash".toByteArray())
        val hex = digest.joinToString("") { "%02X".format(it) }.take(20)
        return "SHA256: " + hex.chunked(4).joinToString(" ")
    }

    // ========================================================================
    // Auth operations
    // ========================================================================
    override suspend fun configureApiCredentials(apiId: Int, apiHash: String) {
        val cleanHash = apiHash.trim()
        if (cleanHash.isEmpty()) error("Telegram API hash is missing.")
        repository.connect(apiId)
        preferencesStore.saveCredentials(apiId.toString(), cleanHash)
        updateAccount()
    }

    override suspend fun refreshQrLogin() {
        qrPollJob?.cancel()
        val (apiId, apiHash) = requireCredentials()
        val url = repository.qrLogin(apiId, apiHash)
        if (url == "__authorized__") {
            _qrPayload.value = null
            onAuthenticated()
            return
        }
        if (url.isBlank()) error("Unable to generate a login QR code")
        _qrPayload.value = url
        qrPollJob = scope.launch {
            while (isActive) {
                delay(2_500L)
                val result = runCatching { repository.qrPoll() }.getOrNull() ?: continue
                if (result.success) {
                    _qrPayload.value = null
                    if (result.nextStep != "password") {
                        onAuthenticated()
                    }
                    break
                }
            }
        }
    }

    override suspend fun requestPhoneOtp(phoneNumber: String) {
        val phone = phoneNumber.trim()
        if (phone.isBlank()) error("Enter your phone number")
        val (apiId, apiHash) = requireCredentials()
        sessionMeta.edit().putString("phone", phone).apply()
        repository.requestAuthCode(phone, apiId, apiHash)
        updateAccount()
    }

    override suspend fun submitOtpCode(code: String): AuthSubmitOutcome {
        val result = repository.signIn(code.trim())
        return when {
            result.success -> {
                onAuthenticated()
                AuthSubmitOutcome.Authenticated
            }
            result.nextStep == "password" -> AuthSubmitOutcome.RequiresTwoFactor(
                hint = "Enter your Telegram two-step verification password",
                sessionFingerprint = _account.value.sessionKeyFingerprint
            )
            else -> error("Invalid verification code")
        }
    }

    override suspend fun submitTwoFactorPassword(password: String) {
        val result = repository.checkPassword(password)
        if (!result.success) error("Incorrect password")
        onAuthenticated()
    }

    override suspend fun signOut() {
        qrPollJob?.cancel()
        _qrPayload.value = null
        runCatching { repository.logout() }
        runCatching { repository.cleanCache() }
        cancelAllTransfersInternal()
        sessionMeta.edit().remove("2fa_pending").apply()
        _isAuthenticated.value = false
        clearVaultCaches()
        cachedNodeIds = emptySet()
        _localDeviceFiles.value = emptyList()
        _localStorageSummary.value = LocalStorageSummary()
        updateAccount()
    }

    // ========================================================================
    // Vault + folder operations
    // ========================================================================
    override suspend fun refreshFolder(folderId: String) {
        if (!_isAuthenticated.value) return
        val key = normalizeFolderKey(folderId)
        if (key == "root") {
            folderMutex.withLock { ensureFoldersLocked(force = true) }
        }
    }

    override suspend fun refreshAllNodes() {
        if (!_isAuthenticated.value) return
        refreshAllNodesInternal()
    }

    override suspend fun loadFolderNodes(folderId: String): List<RawRustVaultNode> {
        if (!_isAuthenticated.value) return emptyList()
        val key = normalizeFolderKey(folderId)
        val folders = folderMutex.withLock { ensureFoldersLocked(force = false) }
        val nodes = buildFolderSnapshot(key, parseFolderId(key), folders)
        applyFolderSnapshot(key, nodes)
        return nodes
    }

    override suspend fun createFolder(parentFolderId: String, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) error("Folder name cannot be empty")
        val created = repository.createFolder(trimmed)
        val parentKey = normalizeFolderKey(parentFolderId)
        folderParentKeyOverride[created.id] = parentKey
        foldersCache = foldersCache.filterNot { it.id == created.id } + created
    }

    override suspend fun moveItems(itemIds: Set<String>, destinationFolderId: String) {
        if (itemIds.isEmpty()) return
        val nodes = itemIds.map { id -> getNode(id) ?: error("Item is no longer available") }
        if (nodes.any { it.isFolder }) {
            error("Moving folders isn't supported by the current Rust engine")
        }
        val destinationFolderIdLong = parseFolderId(normalizeFolderKey(destinationFolderId))
        val sourceKey = nodes.first().let { folderKeyForNode(it.id) } ?: "root"
        val sourceFolderIdLong = parseFolderId(sourceKey)
        val messageIds = nodes.map { node ->
            node.telegramFileId.toLongOrNull() ?: error("Invalid Telegram file ID for ${node.name}")
        }
        repository.moveFiles(messageIds, sourceFolderIdLong, destinationFolderIdLong)
        runCatching { refreshAllNodesInternal() }
    }

    override suspend fun renameItem(itemId: String, newName: String) {
        error("Renaming Telegram files isn't supported by the current Rust engine")
    }

    override suspend fun deleteFromTelegramAndDevice(itemIds: Set<String>) {
        if (itemIds.isEmpty()) return
        val nodes = itemIds.mapNotNull { getNode(it) }
        for (node in nodes) {
            if (node.isFolder) {
                val folderId = parseFolderId(node.id) ?: continue
                repository.deleteFolder(folderId)
                folderParentKeyOverride.remove(folderId)
                foldersCache = foldersCache.filterNot { it.id == folderId }
            } else {
                val messageId = node.telegramFileId.toLongOrNull() ?: error("Invalid Telegram file ID")
                val folderKey = folderKeyForNode(node.id) ?: "root"
                repository.deleteFile(messageId, parseFolderId(folderKey))
            }
        }
        evictLocalCopiesInternal(itemIds)
        runCatching { refreshAllNodesInternal() }
    }

    override suspend fun evictLocalCopiesOnly(itemIds: Set<String>) {
        evictLocalCopiesInternal(itemIds)
        runCatching { refreshLocalStorageInternal() }
        applyLocalCachedFlags()
    }

    override suspend fun enqueueDownload(itemIds: Set<String>) {
        if (itemIds.isEmpty()) return
        if (!_isAuthenticated.value) error("Not signed in")
        for (itemId in itemIds) {
            val node = getNode(itemId) ?: error("File is no longer available")
            if (node.isFolder) continue
            if (node.id in cachedNodeIds) continue
            val folderKey = folderKeyForNode(node.id) ?: "root"
            val messageId = node.telegramFileId.toLongOrNull() ?: error("Invalid Telegram file ID")
            val dest = allocateDownloadDestination(node.name)
            val taskId = nextTaskId("download")
            val meta = TransferMeta(
                taskId = taskId,
                nodeId = node.id,
                fileId = node.id,
                fileName = node.name,
                isUpload = false,
                messageId = messageId,
                folderId = parseFolderId(folderKey),
                destPath = dest.absolutePath,
                totalBytes = node.sizeBytes
            )
            transferMeta[taskId] = meta
            publishTask(
                RawRustTransferProgress(
                    taskId = taskId,
                    fileId = node.id,
                    fileName = node.name,
                    isUpload = false,
                    stateCode = "connecting",
                    transferredBytes = 0L,
                    totalBytes = node.sizeBytes,
                    bytesPerSecond = 0L,
                    completedChunks = 0,
                    totalChunks = 100,
                    errorMessage = null
                )
            )
            launchTransfer(meta)
        }
    }

    override suspend fun enqueueLinkImport(url: String, targetFolderId: String) {
        error("Link import isn't supported by the current Rust engine")
    }

    override suspend fun enqueueUpload(paths: List<String>, targetFolderId: String) {
        if (paths.isEmpty()) return
        if (!_isAuthenticated.value) error("Not signed in")
        val folderKey = normalizeFolderKey(targetFolderId)
        val folderId = parseFolderId(folderKey)
        for (path in paths) {
            val file = File(path)
            if (!file.exists() || !file.isFile) continue
            val taskId = nextTaskId("upload")
            val fileName = file.name.ifBlank { "upload" }
            val meta = TransferMeta(
                taskId = taskId,
                nodeId = null,
                fileId = path,
                fileName = fileName,
                isUpload = true,
                uploadPath = file.absolutePath,
                folderId = folderId,
                totalBytes = file.length().coerceAtLeast(0L)
            )
            transferMeta[taskId] = meta
            publishTask(
                RawRustTransferProgress(
                    taskId = taskId,
                    fileId = path,
                    fileName = fileName,
                    isUpload = true,
                    stateCode = "connecting",
                    transferredBytes = 0L,
                    totalBytes = meta.totalBytes,
                    bytesPerSecond = 0L,
                    completedChunks = 0,
                    totalChunks = 100,
                    errorMessage = null
                )
            )
            launchTransfer(meta)
        }
    }

    // ─── Folder / node fetching helpers ──────────────────────────────────────
    private suspend fun ensureFoldersLocked(force: Boolean): List<TelegramFolder> {
        if (!force && foldersCache.isNotEmpty()) return foldersCache
        val scanned = repository.scanFolders()
        // Preserve locally created folders if the remote scan doesn't include them yet.
        val merged = LinkedHashMap<Long, TelegramFolder>()
        scanned.forEach { merged[it.id] = it }
        foldersCache.forEach { folder ->
            if (folder.id !in merged && folderParentKeyOverride.containsKey(folder.id)) {
                merged[folder.id] = folder
            }
        }
        val result = merged.values.toList()
        foldersCache = result
        result.forEach { folder ->
            if (folder.parentId != null) {
                folderParentKeyOverride.putIfAbsent(folder.id, encodeFolderId(folder.parentId))
            }
        }
        return result
    }

    private suspend fun refreshAllNodesInternal() {
        refreshLocalStorageInternal()
        val folders = folderMutex.withLock { ensureFoldersLocked(force = true) }
        synchronized(stateLock) { folderSnapshots.clear() }
        val rootNodes = buildFolderSnapshot("root", null, folders)
        applyFolderSnapshot("root", rootNodes)
        for (folder in folders) {
            val key = encodeFolderId(folder.id)
            val nodes = runCatching { buildFolderSnapshot(key, folder.id, folders) }
                .getOrElse { emptyList() }
            applyFolderSnapshot(key, nodes)
        }
        // Refresh local cache flags after snapshots are built.
        refreshLocalStorageInternal()
        applyLocalCachedFlags()
    }

    private suspend fun buildFolderSnapshot(
        folderKey: String,
        folderIdLong: Long?,
        folders: List<TelegramFolder>
    ): List<RawRustVaultNode> {
        val foldersForLevel = subfoldersFor(folderKey, folderIdLong, folders)
        val folderNodes = foldersForLevel.map { folderToNode(it) }
        val files = repository.getFiles(folderIdLong)
        val folderName = folders.find { it.id == folderIdLong }?.name ?: "Vault"
        val fileNodes = files.map { file -> fileToNode(file, folderKey, folderIdLong, folderName) }
        return folderNodes + fileNodes
    }

    private fun subfoldersFor(
        folderKey: String,
        folderIdLong: Long?,
        folders: List<TelegramFolder>
    ): List<TelegramFolder> {
        return folders.filter { folder ->
            val parentKey = folderParentKeyOverride[folder.id]
                ?: folder.parentId?.let { encodeFolderId(it) }
            when {
                folderKey == "root" -> parentKey == null || parentKey == "root"
                else -> parentKey == folderKey || (folderIdLong != null && folder.parentId == folderIdLong)
            }
        }
    }

    private fun folderToNode(folder: TelegramFolder): RawRustVaultNode = RawRustVaultNode(
        id = encodeFolderId(folder.id),
        name = folder.name,
        isFolder = true,
        mimeType = "",
        sizeBytes = 0L,
        uploadedEpochSec = 0L,
        telegramFileId = folder.id.toString(),
        vaultPath = "/Vault/${folder.name}",
        sha256Hex = null,
        widthPx = null,
        heightPx = null,
        durationSec = null,
        hasThumbnail = false,
        isCachedOffline = false
    )

    private fun fileToNode(
        file: TelegramFile,
        folderKey: String,
        folderIdLong: Long?,
        folderName: String
    ): RawRustVaultNode {
        val mime = file.mimeType?.takeIf { it.isNotBlank() }
            ?: inferMimeType(file.name, file.iconType)
        val nodeId = encodeFileNodeId(folderKey, file.id)
        val cached = nodeId in cachedNodeIds
        return RawRustVaultNode(
            id = nodeId,
            name = file.name,
            isFolder = false,
            mimeType = mime,
            sizeBytes = file.size,
            uploadedEpochSec = parseEpochSeconds(file.createdAt),
            telegramFileId = file.id.toString(),
            vaultPath = if (folderIdLong == null) {
                "/Vault/${file.name}"
            } else {
                "/Vault/$folderName/${file.name}"
            },
            sha256Hex = null,
            widthPx = null,
            heightPx = null,
            durationSec = null,
            hasThumbnail = mime.startsWith("image/"),
            isCachedOffline = cached
        )
    }

    private fun applyFolderSnapshot(folderKey: String, nodes: List<RawRustVaultNode>) {
        synchronized(stateLock) {
            folderSnapshots[folderKey] = nodes
            rebuildIndexesLocked()
        }
    }

    private fun rebuildIndexesLocked() {
        val rebuilt = LinkedHashMap<String, RawRustVaultNode>()
        val folderKeyByNode = HashMap<String, String>()
        val folderKeyByFile = HashMap<String, String>()
        folderSnapshots.forEach { (folderKey, list) ->
            list.forEach { node ->
                rebuilt[node.id] = node
                folderKeyByNode[node.id] = folderKey
                if (!node.isFolder) {
                    folderKeyByFile[node.id] = folderKey
                    folderKeyByFile[node.telegramFileId] = folderKey
                }
            }
        }
        knownNodes.clear()
        knownNodes.putAll(rebuilt)
        nodeFolderKey.clear()
        nodeFolderKey.putAll(folderKeyByNode)
        fileFolderKey.clear()
        fileFolderKey.putAll(folderKeyByFile)
        _allVaultNodes.value = rebuilt.values.toList()
    }

    private fun clearVaultCaches() {
        synchronized(stateLock) {
            knownNodes.clear()
            folderSnapshots.clear()
            nodeFolderKey.clear()
            fileFolderKey.clear()
            _allVaultNodes.value = emptyList()
        }
        foldersCache = emptyList()
        folderParentKeyOverride.clear()
    }

    private fun getNode(nodeId: String): RawRustVaultNode? = synchronized(stateLock) {
        knownNodes[nodeId]
    }

    private fun folderKeyForNode(nodeId: String): String? = synchronized(stateLock) {
        nodeFolderKey[nodeId]
    }

    private fun applyLocalCachedFlags() {
        synchronized(stateLock) {
            var changed = false
            val snapshotKeys = folderSnapshots.keys.toList()
            for (key in snapshotKeys) {
                val oldList = folderSnapshots[key].orEmpty()
                val newList = oldList.map { node ->
                    if (node.isFolder) {
                        node
                    } else {
                        val nowCached = node.id in cachedNodeIds
                        if (node.isCachedOffline != nowCached) {
                            changed = true
                            node.copy(isCachedOffline = nowCached)
                        } else {
                            node
                        }
                    }
                }
                if (newList !== oldList) folderSnapshots[key] = newList
            }
            if (changed) rebuildIndexesLocked()
        }
    }

    // ========================================================================
    // Transfer operations
    // ========================================================================
    private fun nextTaskId(prefix: String): String {
        val seq = synchronized(transferLock) {
            taskSequence += 1
            taskSequence
        }
        return "${prefix}_${System.currentTimeMillis()}_$seq"
    }

    private fun publishTask(task: RawRustTransferProgress) {
        synchronized(transferLock) {
            transferTasks[task.taskId] = task
            _activeTransfers.value = transferTasks.values.toList()
        }
    }

    private fun updateTask(
        taskId: String,
        transform: (RawRustTransferProgress) -> RawRustTransferProgress
    ) {
        synchronized(transferLock) {
            val existing = transferTasks[taskId] ?: return
            transferTasks[taskId] = transform(existing)
            _activeTransfers.value = transferTasks.values.toList()
        }
    }

    private fun removeTask(taskId: String) {
        synchronized(transferLock) {
            transferTasks.remove(taskId)
            _activeTransfers.value = transferTasks.values.toList()
        }
    }

    private fun launchTransfer(meta: TransferMeta) {
        pausedTaskIds.remove(meta.taskId)
        cancelledTaskIds.remove(meta.taskId)
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                if (meta.isUpload) {
                    val path = meta.uploadPath ?: error("Missing upload path")
                    repository.uploadFile(path, meta.folderId, meta.taskId)
                } else {
                    val messageId = meta.messageId ?: error("Missing message ID")
                    val destPath = meta.destPath ?: error("Missing destination path")
                    repository.downloadFile(messageId, destPath, meta.folderId, meta.taskId)
                }

                if (pausedTaskIds.contains(meta.taskId) || cancelledTaskIds.contains(meta.taskId)) {
                    return@launch
                }
                if (!meta.isUpload) registerLocalCopy(meta)
                updateTask(meta.taskId) { task ->
                    task.copy(
                        stateCode = "completed",
                        transferredBytes = task.totalBytes.coerceAtLeast(task.transferredBytes),
                        bytesPerSecond = 0L,
                        completedChunks = task.totalChunks.coerceAtLeast(100),
                        totalChunks = task.totalChunks.coerceAtLeast(100),
                        errorMessage = null
                    )
                }
                if (meta.isUpload) {
                    runCatching { refreshAllNodesInternal() }
                }
                runCatching { refreshLocalStorageInternal() }
                applyLocalCachedFlags()
            } catch (ce: CancellationException) {
                if (!pausedTaskIds.contains(meta.taskId) && !cancelledTaskIds.contains(meta.taskId)) {
                    updateTask(meta.taskId) { task ->
                        task.copy(stateCode = "failed", bytesPerSecond = 0L, errorMessage = "Cancelled")
                    }
                }
            } catch (t: Throwable) {
                if (pausedTaskIds.contains(meta.taskId) || cancelledTaskIds.contains(meta.taskId)) {
                    return@launch
                }
                if (!meta.isUpload) {
                    meta.destPath?.let { runCatching { File(it).delete() } }
                }
                updateTask(meta.taskId) { task ->
                    task.copy(
                        stateCode = "failed",
                        bytesPerSecond = 0L,
                        errorMessage = t.message ?: "Transfer failed"
                    )
                }
            } finally {
                transferJobs.remove(meta.taskId)
            }
        }
        transferJobs[meta.taskId] = job
        job.start()
    }

    private fun onTransferProgress(payload: ProgressPayload, isUpload: Boolean) {
        val taskId = payload.id
        val existing = synchronized(transferLock) { transferTasks[taskId] } ?: return
        if (existing.isUpload != isUpload) return
        if (pausedTaskIds.contains(taskId) || cancelledTaskIds.contains(taskId)) return
        val total = payload.totalBytes.takeIf { it > 0L } ?: existing.totalBytes
        val transferred = payload.uploadedBytes.coerceAtLeast(0L)
        val speed = payload.speedBytesPerSec.coerceAtLeast(0L)
        val percent = payload.percent.roundToInt().coerceIn(0, 100)
        updateTask(taskId) { task ->
            task.copy(
                stateCode = "running",
                transferredBytes = transferred,
                totalBytes = total.coerceAtLeast(transferred),
                bytesPerSecond = speed,
                completedChunks = percent,
                totalChunks = task.totalChunks.coerceAtLeast(100),
                errorMessage = null
            )
        }
    }

    override suspend fun pauseTask(taskId: String) {
        val meta = transferMeta[taskId] ?: return
        val state = synchronized(transferLock) { transferTasks[taskId] } ?: return
        if (state.stateCode == "completed" || state.stateCode == "failed") return
        pausedTaskIds.add(taskId)
        updateTask(taskId) { it.copy(stateCode = "paused", bytesPerSecond = 0L) }
        runCatching { repository.cancelTransfer(taskId) }
        transferJobs.remove(taskId)?.cancel()
        // meta is retained so resume can re-run the transfer.
        @Suppress("UNUSED_VARIABLE") val keep = meta
    }

    override suspend fun resumeTask(taskId: String) {
        val meta = transferMeta[taskId] ?: return
        if (!pausedTaskIds.remove(taskId)) return
        updateTask(taskId) { task ->
            task.copy(
                stateCode = "connecting",
                errorMessage = null,
                bytesPerSecond = 0L,
                completedChunks = 0
            )
        }
        if (!meta.isUpload) {
            meta.destPath?.let { runCatching { File(it).delete() } }
        }
        launchTransfer(meta)
    }

    override suspend fun retryTask(taskId: String) {
        val meta = transferMeta[taskId] ?: return
        val state = synchronized(transferLock) { transferTasks[taskId] } ?: return
        if (state.stateCode == "connecting" || state.stateCode == "running" || state.stateCode == "paused") {
            return
        }
        pausedTaskIds.remove(taskId)
        cancelledTaskIds.remove(taskId)
        if (!meta.isUpload) {
            meta.destPath?.let { runCatching { File(it).delete() } }
        }
        updateTask(taskId) { task ->
            task.copy(
                stateCode = "connecting",
                transferredBytes = 0L,
                bytesPerSecond = 0L,
                completedChunks = 0,
                errorMessage = null
            )
        }
        launchTransfer(meta)
    }

    override suspend fun cancelTask(taskId: String) {
        val meta = transferMeta.remove(taskId) ?: return
        cancelledTaskIds.add(taskId)
        pausedTaskIds.remove(taskId)
        runCatching { repository.cancelTransfer(taskId) }
        transferJobs.remove(taskId)?.cancel()
        removeTask(taskId)
        if (!meta.isUpload) {
            meta.destPath?.let { runCatching { File(it).delete() } }
        }
    }

    override suspend fun pauseAllTransfers() {
        val ids = synchronized(transferLock) {
            transferTasks.values
                .filter { it.stateCode == "connecting" || it.stateCode == "running" }
                .map { it.taskId }
        }
        ids.forEach { pauseTask(it) }
    }

    override suspend fun resumeAllTransfers() {
        val ids = synchronized(transferLock) {
            transferTasks.values
                .filter { it.stateCode == "paused" }
                .map { it.taskId }
        }
        ids.forEach { resumeTask(it) }
    }

    override suspend fun clearCompletedTransfers() {
        val completed = synchronized(transferLock) {
            transferTasks.values.filter { it.stateCode == "completed" }.map { it.taskId }
        }
        completed.forEach { taskId ->
            transferMeta.remove(taskId)
            transferMeta.remove(taskId)
            removeTask(taskId)
        }
    }

    override suspend fun clearOfflineCache() {
        runCatching { repository.cleanCache() }
        withContext(Dispatchers.IO) {
            downloadsDir().listFiles()?.forEach { it.deleteRecursively() }
            localCopyPrefs.edit().clear().apply()
            File(appContext.cacheDir, "telebox_thumb_cache").deleteRecursively()
            File(appContext.filesDir, "thumbnails").deleteRecursively()
            cachedNodeIds = emptySet()
        }
        refreshLocalStorageInternal()
        applyLocalCachedFlags()
    }

    override suspend fun applyCacheLimitBytes(maxBytes: Long) {
        cacheLimitBytes = maxBytes
        refreshLocalStorageInternal()
    }

    private suspend fun cancelAllTransfersInternal() {
        val ids = synchronized(transferLock) { transferTasks.keys.toList() }
        ids.forEach { taskId ->
            cancelledTaskIds.add(taskId)
            pausedTaskIds.remove(taskId)
            runCatching { repository.cancelTransfer(taskId) }
            transferJobs.remove(taskId)?.cancel()
        }
        transferMeta.clear()
        synchronized(transferLock) {
            transferTasks.clear()
            _activeTransfers.value = emptyList()
        }
    }

    // ========================================================================
    // Local device files / storage
    // ========================================================================
    private fun downloadsDir(): File {
        val dir = File(appContext.cacheDir, "downloads")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun allocateDownloadDestination(displayName: String): File {
        val dir = downloadsDir()
        val safe = displayName.ifBlank { "download" }
            .replace(Regex("[\\\\/:*?\"<>|]+"), "_")
            .ifBlank { "download" }
        var candidate = File(dir, safe)
        if (!candidate.exists()) return candidate
        val stem = safe.substringBeforeLast('.', safe)
        val ext = safe.substringAfterLast('.', "")
        var index = 1
        while (candidate.exists()) {
            val nextName = if (ext.isBlank()) "${stem}_$index" else "${stem}_$index.$ext"
            candidate = File(dir, nextName)
            index++
        }
        return candidate
    }

    private fun registerLocalCopy(meta: TransferMeta) {
        val path = meta.destPath ?: return
        val file = File(path)
        if (!file.exists()) return
        localCopyPrefs.edit().putString(file.name, meta.nodeId ?: meta.fileId).apply()
    }

    private fun evictLocalCopiesInternal(itemIds: Set<String>) {
        if (itemIds.isEmpty()) return
        val dir = downloadsDir()
        val prefs = localCopyPrefs.all
        for (itemId in itemIds) {
            val directFile = File(itemId)
            if (directFile.isAbsolute && directFile.parentFile?.absolutePath == dir.absolutePath) {
                runCatching { directFile.delete() }
                localCopyPrefs.edit().remove(directFile.name).apply()
                continue
            }
            prefs.entries.forEach { (fileName, value) ->
                if (value == itemId) {
                    runCatching { File(dir, fileName).delete() }
                    localCopyPrefs.edit().remove(fileName).apply()
                }
            }
        }
        val remaining = localCopyPrefs.all.values.filterIsInstance<String>().toSet()
        cachedNodeIds = remaining
    }

    private suspend fun refreshLocalStorageInternal() = withContext(Dispatchers.IO) {
        val dir = downloadsDir()
        val files = dir.listFiles()
            ?.filter { it.isFile }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()
        val mappings = localCopyPrefs.all.mapNotNull { (k, v) ->
            val nodeId = v as? String
            if (nodeId != null) k to nodeId else null
        }.toMap()
        val existingNames = files.map { it.name }.toSet()
        mappings.keys.filter { it !in existingNames }.forEach { name ->
            localCopyPrefs.edit().remove(name).apply()
        }
        val cached = mutableSetOf<String>()
        val localModels = files.map { file ->
            val nodeId = mappings[file.name]
            if (nodeId != null) cached += nodeId
            val mime = inferMimeType(file.name, null)
            LocalDeviceFileUiModel(
                id = file.absolutePath,
                name = file.name,
                type = TeleBoxStateMappers.classifyVaultFileType(false, mime, file.name),
                formattedSize = TeleBoxStateMappers.formatByteSize(file.length()),
                savedDateLabel = formatLocalDate(file.lastModified()),
                isExplicitDownload = true
            )
        }
        cachedNodeIds = cached
        _localDeviceFiles.value = localModels

        val downloadsBytes = files.sumOf { it.length() }
        val tempCacheBytes =
            directoryBytes(File(appContext.cacheDir, "previews")) +
                directoryBytes(File(appContext.cacheDir, "telebox_thumb_cache")) +
                directoryBytes(File(appContext.filesDir, "thumbnails"))
        val totalUsed = downloadsBytes + tempCacheBytes
        val quota = cacheLimitBytes.takeIf { it in 1L until Long.MAX_VALUE / 2L }
            ?: (2L * 1024L * 1024L * 1024L)
        _localStorageSummary.value = LocalStorageSummary(
            totalUsedLabel = TeleBoxStateMappers.formatByteSize(totalUsed),
            downloadsSizeLabel = TeleBoxStateMappers.formatByteSize(downloadsBytes),
            cacheSizeLabel = TeleBoxStateMappers.formatByteSize(tempCacheBytes),
            cacheBytes = tempCacheBytes,
            totalBytes = totalUsed,
            quotaBytes = quota.coerceAtLeast(totalUsed).coerceAtLeast(1L)
        )
    }

    private fun directoryBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        return runCatching {
            dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        }.getOrDefault(0L)
    }

    private fun formatLocalDate(epochMs: Long): String {
        val now = Calendar.getInstance()
        val then = Calendar.getInstance().apply { timeInMillis = epochMs }
        val sameDay = now.get(Calendar.YEAR) == then.get(Calendar.YEAR) &&
            now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)
        val pattern = if (sameDay) "'Today', HH:mm" else "MMM d, HH:mm"
        return SimpleDateFormat(pattern, Locale.US).format(Date(epochMs))
    }

    // ========================================================================
    // Thumbnail + playback bridges used by Coil 3 / the Yuma player
    // ========================================================================
    /**
     * Resolves a Coil 3 [TelegramThumbnailKey.telegramFileId] (either encoded node ID
     * or raw message ID) into decoded thumbnail bytes via the Rust engine.
     */
    suspend fun fetchThumbnailBytes(fileId: String): ByteArray? {
        val location = resolveFileLocation(fileId) ?: return null
        val raw = runCatching {
            repository.getThumbnail(location.second, location.third)
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: return null
        return decodeDataUrl(raw)
    }

    /** Returns the absolute path of a downloaded local copy for [nodeId], if present. */
    fun localCopyPathForNode(nodeId: String): String? {
        val dir = downloadsDir()
        localCopyPrefs.all.forEach { (fileName, value) ->
            if (value == nodeId) {
                val file = File(dir, fileName)
                if (file.exists()) return file.absolutePath
            }
        }
        return null
    }

    suspend fun resolveMediaPlaybackUrl(itemId: String): String? {
        val node = getNode(itemId) ?: return null
        if (node.isFolder) return null
        val location = resolveFileLocation(itemId) ?: return null
        val messageId = node.telegramFileId.toLongOrNull() ?: return null
        return runCatching {
            repository.prepareMediaPlayback(messageId, location.third, node.name)
        }.getOrNull()
    }

    private fun resolveFileLocation(fileId: String): Triple<String, Long, Long?>? {
        val parsed = parseFileNodeId(fileId)
        if (parsed != null) {
            val folderKey = parsed.first
            val messageId = parsed.second
            val folderId = runCatching { parseFolderId(folderKey) }.getOrNull()
            return Triple(folderKey, messageId, folderId)
        }
        val messageId = fileId.toLongOrNull() ?: return null
        val folderKey = synchronized(stateLock) { fileFolderKey[fileId] } ?: "root"
        val folderId = runCatching { parseFolderId(folderKey) }.getOrNull()
        return Triple(folderKey, messageId, folderId)
    }

    private fun decodeDataUrl(raw: String): ByteArray? {
        val payload = if (raw.startsWith("data:", ignoreCase = true)) {
            raw.substringAfter(",", "")
        } else {
            raw
        }
        if (payload.isBlank()) return null
        return runCatching { Base64.decode(payload, Base64.DEFAULT) }.getOrNull()
    }

    // ========================================================================
    // ID + MIME helpers
    // ========================================================================
    private fun normalizeFolderKey(folderId: String): String {
        val trimmed = folderId.trim()
        return when {
            trimmed.isEmpty() || trimmed == "root" || trimmed == "null" -> "root"
            trimmed.startsWith("folder:") -> trimmed
            trimmed.toLongOrNull() != null -> "folder:$trimmed"
            else -> trimmed
        }
    }

    private fun encodeFolderId(folderId: Long?): String =
        if (folderId == null) "root" else "folder:$folderId"

    private fun parseFolderId(folderKey: String): Long? {
        val key = normalizeFolderKey(folderKey)
        if (key == "root") return null
        return key.removePrefix("folder:").toLongOrNull()
            ?: error("Invalid folder identifier: $folderKey")
    }

    private fun encodeFileNodeId(folderKey: String, messageId: Long): String =
        "f:$folderKey:$messageId"

    private fun parseFileNodeId(nodeId: String): Pair<String, Long>? {
        if (!nodeId.startsWith("f:")) return null
        val rest = nodeId.removePrefix("f:")
        val separator = rest.lastIndexOf(':')
        if (separator <= 0) return null
        val folderKey = rest.substring(0, separator)
        val messageId = rest.substring(separator + 1).toLongOrNull() ?: return null
        return folderKey to messageId
    }

    private fun parseEpochSeconds(createdAt: String?): Long {
        val raw = createdAt?.trim().orEmpty()
        if (raw.isEmpty()) return 0L
        raw.toLongOrNull()?.let { value ->
            return if (value > 100_000_000_000L) value / 1000L else value
        }
        return runCatching { Instant.parse(raw).epochSecond }.getOrDefault(0L)
    }

    private fun inferMimeType(name: String, iconType: String?): String {
        if (iconType == "folder") return ""
        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
        return when (ext) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "bmp" -> "image/bmp"
            "heic", "heif" -> "image/heic"
            "svg" -> "image/svg+xml"
            "mp4", "m4v" -> "video/mp4"
            "webm" -> "video/webm"
            "mov" -> "video/quicktime"
            "mkv" -> "video/x-matroska"
            "avi" -> "video/x-msvideo"
            "3gp" -> "video/3gpp"
            "flv" -> "video/x-flv"
            "wmv" -> "video/x-ms-wmv"
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "aac" -> "audio/aac"
            "flac" -> "audio/flac"
            "m4a" -> "audio/mp4"
            "ogg", "opus" -> "audio/ogg"
            "pdf" -> "application/pdf"
            "zip" -> "application/zip"
            "rar" -> "application/vnd.rar"
            "7z" -> "application/x-7z-compressed"
            "tar" -> "application/x-tar"
            "gz" -> "application/gzip"
            "apk", "apks" -> "application/vnd.android.package-archive"
            "txt", "md", "log" -> "text/plain"
            "json" -> "application/json"
            "xml" -> "application/xml"
            "html", "htm" -> "text/html"
            "doc", "docx" -> "application/msword"
            "xls", "xlsx" -> "application/vnd.ms-excel"
            "ppt", "pptx" -> "application/vnd.ms-powerpoint"
            "kt", "kts", "rs", "java", "py", "js", "ts", "tsx", "jsx", "c", "cpp", "h", "go", "swift" -> "text/plain"
            else -> "application/octet-stream"
        }
    }
}
