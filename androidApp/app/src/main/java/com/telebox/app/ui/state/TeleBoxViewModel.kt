package com.telebox.app.ui.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.telebox.app.data.preferences.TeleBoxPreferencesRepository
import com.telebox.app.data.preferences.TeleBoxUserPreferences
import com.telebox.app.ui.auth.AuthEntryMode
import com.telebox.app.ui.auth.TeleBoxAuthStep
import com.telebox.app.ui.auth.TeleBoxAuthUiState
import com.telebox.app.ui.components.FileSyncState
import com.telebox.app.ui.components.TransferPillState
import com.telebox.app.ui.components.VaultFileType
import com.telebox.app.ui.components.VaultFileUiModel
import com.telebox.app.ui.media.MediaDateSection
import com.telebox.app.ui.media.MediaScreenUiState
import com.telebox.app.ui.media.MediaTimelineFilter
import com.telebox.app.ui.media.MediaTimelineItem
import com.telebox.app.ui.settings.CacheLimitPreset
import com.telebox.app.ui.settings.SettingsAccountUiModel
import com.telebox.app.ui.settings.SettingsScreenUiState
import com.telebox.app.ui.theme.TeleBoxThemeMode
import com.telebox.app.ui.transfers.LocalDeviceFileUiModel
import com.telebox.app.ui.transfers.LocalStorageSummary
import com.telebox.app.ui.transfers.TransferTaskStatus
import com.telebox.app.ui.transfers.TransfersScreenUiState
import com.telebox.app.ui.transfers.TransfersTab
import com.telebox.app.ui.vault.MoveDestinationUiState
import com.telebox.app.ui.vault.MoveFolderEntry
import com.telebox.app.ui.vault.VaultBreadcrumb
import com.telebox.app.ui.vault.VaultLayoutMode
import com.telebox.app.ui.vault.VaultMimeFilter
import com.telebox.app.ui.vault.VaultModalState
import com.telebox.app.ui.vault.VaultScreenUiState
import com.telebox.app.ui.vault.VaultSortOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Implement this single adapter over your existing UniFFI Rust client (grammers + Tokio).
 * Keeps Compose screens 100% decoupled from generated UniFFI types.
 */
interface TeleBoxRustBridge {
    val isAuthenticatedFlow: Flow<Boolean>
    val accountFlow: Flow<SettingsAccountUiModel>
    val allVaultNodesFlow: Flow<List<RawRustVaultNode>>
    val activeTransfersFlow: Flow<List<RawRustTransferProgress>>
    val localDeviceFilesFlow: Flow<List<LocalDeviceFileUiModel>>
    val localStorageSummaryFlow: Flow<LocalStorageSummary>

    // Auth
    suspend fun configureApiCredentials(apiId: Int, apiHash: String)
    suspend fun refreshQrLogin()
    suspend fun requestPhoneOtp(phoneNumber: String)
    suspend fun submitOtpCode(code: String): AuthSubmitOutcome
    suspend fun submitTwoFactorPassword(password: String)
    suspend fun signOut()

    // Vault & Folder Ops
    suspend fun refreshFolder(folderId: String)
    suspend fun refreshAllNodes()
    suspend fun loadFolderNodes(folderId: String): List<RawRustVaultNode>
    suspend fun createFolder(parentFolderId: String, name: String)
    suspend fun moveItems(itemIds: Set<String>, destinationFolderId: String)
    suspend fun renameItem(itemId: String, newName: String)
    suspend fun deleteFromTelegramAndDevice(itemIds: Set<String>)
    suspend fun evictLocalCopiesOnly(itemIds: Set<String>)
    suspend fun enqueueDownload(itemIds: Set<String>)
    suspend fun enqueueLinkImport(url: String, targetFolderId: String)
    suspend fun enqueueUpload(paths: List<String>, targetFolderId: String)

    // Transfer & Cache Ops
    suspend fun pauseTask(taskId: String)
    suspend fun resumeTask(taskId: String)
    suspend fun retryTask(taskId: String)
    suspend fun cancelTask(taskId: String)
    suspend fun pauseAllTransfers()
    suspend fun resumeAllTransfers()
    suspend fun clearCompletedTransfers()
    suspend fun clearOfflineCache()
    suspend fun applyCacheLimitBytes(maxBytes: Long)
}

sealed interface AuthSubmitOutcome {
    data object Authenticated : AuthSubmitOutcome
    data class RequiresTwoFactor(val hint: String?, val sessionFingerprint: String) : AuthSubmitOutcome
}

private data class VaultControlsState(
    val breadcrumbs: List<VaultBreadcrumb> = listOf(VaultBreadcrumb("root", "Vault")),
    val currentNodes: List<RawRustVaultNode> = emptyList(),
    val selectedIds: Set<String> = emptySet(),
    val activeFilter: VaultMimeFilter = VaultMimeFilter.ALL,
    val searchQuery: String = "",
    val isRefreshing: Boolean = false
)

private data class MediaControlsState(
    val activeFilter: MediaTimelineFilter = MediaTimelineFilter.ALL,
    val selectedIds: Set<String> = emptySet(),
    val isRefreshing: Boolean = false
)

@OptIn(FlowPreview::class)
class TeleBoxViewModel(
    private val rustBridge: TeleBoxRustBridge,
    private val preferencesRepository: TeleBoxPreferencesRepository,
    private val isBiometricAvailable: Boolean
) : ViewModel() {

    private val _snackbarMessages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarMessages: SharedFlow<String> = _snackbarMessages.asSharedFlow()

    private val _authState = MutableStateFlow(
        TeleBoxAuthUiState(step = TeleBoxAuthStep.ApiCredentials())
    )
    val authState: StateFlow<TeleBoxAuthUiState> = _authState.asStateFlow()

    private val _vaultControls = MutableStateFlow(VaultControlsState())
    private val _mediaControls = MutableStateFlow(MediaControlsState())
    private val _transfersTab = MutableStateFlow(TransfersTab.ACTIVE_QUEUE)

    private val _modalState = MutableStateFlow<VaultModalState>(VaultModalState.None)
    val modalState: StateFlow<VaultModalState> = _modalState.asStateFlow()

    private val _activeMediaItem = MutableStateFlow<MediaTimelineItem?>(null)
    val activeMediaItem: StateFlow<MediaTimelineItem?> = _activeMediaItem.asStateFlow()

    // Track move-picker internal navigation cleanly
    private var moveSourceFolderId: String = "root"
    private var movePendingIds: Set<String> = emptySet()
    private var moveBreadcrumbs: List<VaultBreadcrumb> = listOf(VaultBreadcrumb("root", "Vault"))
    private var newFolderParentOverride: String? = null

    val isAuthenticated: StateFlow<Boolean> = rustBridge.isAuthenticatedFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), false)

    val userPreferences: StateFlow<TeleBoxUserPreferences> = preferencesRepository.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), TeleBoxUserPreferences())

    // Throttle high-frequency Tokio chunk ticks to ~8 updates/sec before mapping
    private val throttledTransfers: Flow<List<RawRustTransferProgress>> =
        rustBridge.activeTransfersFlow.sample(120L)

    // ========================================================================
    // 1. Vault Screen State
    // ========================================================================
    val vaultState: StateFlow<VaultScreenUiState> = combine(
        _vaultControls,
        throttledTransfers,
        userPreferences
    ) { controls, transfers, prefs ->
        val transferMap = transfers.associateBy { it.fileId }
        val query = controls.searchQuery.trim()

        val filteredNodes = controls.currentNodes
            .asSequence()
            .filter { node ->
                query.isEmpty() || node.name.contains(query, ignoreCase = true)
            }
            .filter { node ->
                matchesVaultFilter(node, controls.activeFilter)
            }
            .toList()

        val sortedNodes = sortVaultNodes(filteredNodes, prefs.vaultSortOrder)
        val uiItems = sortedNodes.map { node ->
            TeleBoxStateMappers.mapVaultFile(node, transferMap)
        }

        VaultScreenUiState(
            breadcrumbs = controls.breadcrumbs,
            items = uiItems,
            selectedIds = controls.selectedIds,
            activeFilter = controls.activeFilter,
            layoutMode = prefs.vaultLayoutMode,
            sortOrder = prefs.vaultSortOrder,
            searchQuery = controls.searchQuery,
            isRefreshing = controls.isRefreshing
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), VaultScreenUiState())

    // ========================================================================
    // 2. Media Timeline State
    // ========================================================================

    // Selection and refresh ticks stay isolated from grouping/transfer mapping.
    private val mediaFilterFlow: Flow<MediaTimelineFilter> = _mediaControls
        .map { it.activeFilter }
        .distinctUntilChanged()

    private val mediaSelectionFlow: Flow<Set<String>> = _mediaControls
        .map { it.selectedIds }
        .distinctUntilChanged()

    private val mediaRefreshingFlow: Flow<Boolean> = _mediaControls
        .map { it.isRefreshing }
        .distinctUntilChanged()

    // Group media nodes only when the vault node list actually changes.
    private val mediaBaseSections: Flow<List<MediaDateSection>> = rustBridge.allVaultNodesFlow
        .map { allNodes ->
            TeleBoxStateMappers.mapMediaSections(
                nodes = allNodes,
                activeTransferByFileId = emptyMap()
            )
        }
        .flowOn(Dispatchers.Default)

    // Overlay live transfer state and apply the active filter without regrouping.
    private val filteredMediaSections: Flow<Pair<MediaTimelineFilter, List<MediaDateSection>>> = combine(
        mediaBaseSections,
        throttledTransfers,
        mediaFilterFlow
    ) { baseSections, transfers, activeFilter ->
        val withTransfers = TeleBoxStateMappers.applyMediaTransferStates(
            sections = baseSections,
            activeTransferByFileId = transfers.associateBy { it.fileId }
        )
        val filtered = withTransfers.mapNotNull { section ->
            val matching = section.items.filter { item ->
                when (activeFilter) {
                    MediaTimelineFilter.ALL -> true
                    MediaTimelineFilter.PHOTOS -> !item.isVideo
                    MediaTimelineFilter.VIDEOS -> item.isVideo
                    MediaTimelineFilter.OFFLINE -> item.syncState is FileSyncState.CachedOffline
                }
            }
            if (matching.isEmpty()) null else section.copy(items = matching)
        }
        activeFilter to filtered
    }.flowOn(Dispatchers.Default)

    val mediaState: StateFlow<MediaScreenUiState> = combine(
        filteredMediaSections,
        mediaSelectionFlow,
        mediaRefreshingFlow
    ) { (activeFilter, sections), selectedIds, isRefreshing ->
        MediaScreenUiState(
            sections = sections,
            activeFilter = activeFilter,
            selectedIds = selectedIds,
            totalCount = sections.sumOf { it.items.size },
            isRefreshing = isRefreshing
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), MediaScreenUiState())

    // ========================================================================
    // 3. Transfers Screen & Docked Pill States
    // ========================================================================
    val transferPillState: StateFlow<TransferPillState> = throttledTransfers
        .map { TeleBoxStateMappers.deriveTransferPillState(it) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), TransferPillState())

    val transfersState: StateFlow<TransfersScreenUiState> = combine(
        _transfersTab,
        throttledTransfers,
        rustBridge.localDeviceFilesFlow,
        rustBridge.localStorageSummaryFlow
    ) { tab, rawTasks, localFiles, summary ->
        val mappedTasks = rawTasks.map { TeleBoxStateMappers.mapTransferTask(it) }
        val runningBps = rawTasks
            .filter { it.stateCode.equals("running", ignoreCase = true) }
            .sumOf { it.bytesPerSecond }

        val activeTasks = mappedTasks.filter {
            it.status == TransferTaskStatus.RUNNING ||
                it.status == TransferTaskStatus.CONNECTING ||
                it.status == TransferTaskStatus.PAUSED
        }

        TransfersScreenUiState(
            selectedTab = tab,
            aggregateSpeedLabel = if (runningBps > 0L) TeleBoxStateMappers.formatTransferSpeed(runningBps) else "",
            isAllPaused = activeTasks.isNotEmpty() && activeTasks.all { it.status == TransferTaskStatus.PAUSED },
            queueTasks = mappedTasks,
            localFiles = localFiles,
            storageSummary = summary
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), TransfersScreenUiState())

    // ========================================================================
    // 4. Settings Screen State
    // ========================================================================
    val settingsState: StateFlow<SettingsScreenUiState> = combine(
        rustBridge.accountFlow,
        userPreferences,
        rustBridge.localStorageSummaryFlow
    ) { account, prefs, storage ->
        SettingsScreenUiState(
            account = account,
            themeMode = prefs.themeMode,
            isBiometricLockEnabled = prefs.isBiometricLockEnabled,
            isBiometricAvailable = isBiometricAvailable,
            cacheLimit = prefs.cacheLimit,
            currentCacheSizeLabel = storage.cacheSizeLabel
        )
    }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000L),
            SettingsScreenUiState(
                account = SettingsAccountUiModel(
                    displayName = "Telegram Vault",
                    username = "",
                    maskedPhone = "",
                    dcLabel = "Connecting...",
                    sessionKeyFingerprint = ""
                )
            )
        )

    init {
        viewModelScope.launch {
            val prefs = preferencesRepository.preferencesFlow.first()
            val savedId = prefs.telegramApiId.toIntOrNull()
            if (savedId != null && prefs.telegramApiHash.isNotBlank()) {
                runCatching {
                    rustBridge.configureApiCredentials(savedId, prefs.telegramApiHash)
                }.onSuccess {
                    _authState.value = TeleBoxAuthUiState(
                        step = TeleBoxAuthStep.Entry(
                            configuredApiIdPreview = maskApiId(prefs.telegramApiId)
                        )
                    )
                }
            }
        }

        // Reload the root vault whenever authentication is established / restored.
        viewModelScope.launch {
            isAuthenticated.collectLatest { authed ->
                if (authed) {
                    _vaultControls.update {
                        it.copy(
                            breadcrumbs = listOf(VaultBreadcrumb("root", "Vault")),
                            selectedIds = emptySet(),
                            searchQuery = ""
                        )
                    }
                    loadCurrentVaultFolder("root")
                } else {
                    _vaultControls.value = VaultControlsState()
                    _mediaControls.value = MediaControlsState()
                    _activeMediaItem.value = null
                    _modalState.value = VaultModalState.None
                }
            }
        }
    }

    // ========================================================================
    // Auth Actions
    // ========================================================================
    fun updateApiId(apiId: String) {
        _authState.update { current ->
            val creds = current.step as? TeleBoxAuthStep.ApiCredentials ?: TeleBoxAuthStep.ApiCredentials()
            current.copy(step = creds.copy(apiId = apiId), errorMessage = null)
        }
    }

    fun updateApiHash(apiHash: String) {
        _authState.update { current ->
            val creds = current.step as? TeleBoxAuthStep.ApiCredentials ?: TeleBoxAuthStep.ApiCredentials()
            current.copy(step = creds.copy(apiHash = apiHash), errorMessage = null)
        }
    }

    fun saveApiCredentials() {
        val creds = _authState.value.step as? TeleBoxAuthStep.ApiCredentials ?: return
        val parsedId = creds.apiId.trim().toIntOrNull()
        val cleanHash = creds.apiHash.trim()
        if (parsedId == null || cleanHash.length < 16) {
            _authState.update { it.copy(errorMessage = "Enter a valid numeric API ID and API Hash.") }
            return
        }

        viewModelScope.launch {
            _authState.update { it.copy(isSubmitting = true, errorMessage = null) }
            runCatching {
                rustBridge.configureApiCredentials(parsedId, cleanHash)
                preferencesRepository.setTelegramApiCredentials(parsedId.toString(), cleanHash)
                rustBridge.refreshQrLogin()
            }.onSuccess {
                _authState.value = TeleBoxAuthUiState(
                    step = TeleBoxAuthStep.Entry(
                        configuredApiIdPreview = maskApiId(parsedId.toString())
                    )
                )
            }.onFailure { err ->
                _authState.update {
                    it.copy(
                        isSubmitting = false,
                        errorMessage = err.message ?: "Failed to initialize Telegram API credentials"
                    )
                }
            }
        }
    }

    fun openEditApiCredentials() {
        val prefs = userPreferences.value
        _authState.value = TeleBoxAuthUiState(
            step = TeleBoxAuthStep.ApiCredentials(
                apiId = prefs.telegramApiId,
                apiHash = prefs.telegramApiHash
            )
        )
    }

    private fun maskApiId(apiId: String): String {
        return if (apiId.length <= 4) apiId else "${apiId.take(4)}••••"
    }

    fun selectAuthMode(mode: AuthEntryMode) {
        _authState.update { current ->
            val entry = (current.step as? TeleBoxAuthStep.Entry) ?: TeleBoxAuthStep.Entry()
            current.copy(step = entry.copy(mode = mode), errorMessage = null)
        }
    }

    fun updateAuthPhone(phone: String) {
        _authState.update { current ->
            val entry = (current.step as? TeleBoxAuthStep.Entry) ?: TeleBoxAuthStep.Entry(mode = AuthEntryMode.PHONE)
            current.copy(step = entry.copy(phoneNumber = phone), errorMessage = null)
        }
    }

    fun refreshQrCode() = runSafe("Failed to refresh QR code") {
        rustBridge.refreshQrLogin()
    }

    fun submitPhoneForOtp() {
        val entry = _authState.value.step as? TeleBoxAuthStep.Entry ?: return
        viewModelScope.launch {
            _authState.update { it.copy(isSubmitting = true, errorMessage = null) }
            runCatching { rustBridge.requestPhoneOtp(entry.phoneNumber.trim()) }
                .onSuccess {
                    _authState.value = TeleBoxAuthUiState(
                        step = TeleBoxAuthStep.OtpChallenge(phoneNumber = entry.phoneNumber.trim())
                    )
                }
                .onFailure { err ->
                    _authState.update { it.copy(isSubmitting = false, errorMessage = err.message ?: "Could not send code") }
                }
        }
    }

    fun updateOtpCode(code: String) {
        _authState.update { current ->
            val otp = current.step as? TeleBoxAuthStep.OtpChallenge ?: return@update current
            current.copy(step = otp.copy(code = code), errorMessage = null)
        }
    }

    fun submitOtpCode() {
        val otp = _authState.value.step as? TeleBoxAuthStep.OtpChallenge ?: return
        viewModelScope.launch {
            _authState.update { it.copy(isSubmitting = true, errorMessage = null) }
            runCatching { rustBridge.submitOtpCode(otp.code) }
                .onSuccess { outcome ->
                    when (outcome) {
                        AuthSubmitOutcome.Authenticated -> _authState.value = TeleBoxAuthUiState()
                        is AuthSubmitOutcome.RequiresTwoFactor -> {
                            _authState.value = TeleBoxAuthUiState(
                                step = TeleBoxAuthStep.TwoFactorChallenge(
                                    passwordHint = outcome.hint,
                                    sessionFingerprint = outcome.sessionFingerprint
                                )
                            )
                        }
                    }
                }
                .onFailure { err ->
                    _authState.update { it.copy(isSubmitting = false, errorMessage = err.message ?: "Invalid code") }
                }
        }
    }

    fun updateTwoFactorPassword(password: String) {
        _authState.update { current ->
            val tfa = current.step as? TeleBoxAuthStep.TwoFactorChallenge ?: return@update current
            current.copy(step = tfa.copy(password = password), errorMessage = null)
        }
    }

    fun submitTwoFactorPassword() {
        val tfa = _authState.value.step as? TeleBoxAuthStep.TwoFactorChallenge ?: return
        viewModelScope.launch {
            _authState.update { it.copy(isSubmitting = true, errorMessage = null) }
            runCatching { rustBridge.submitTwoFactorPassword(tfa.password) }
                .onSuccess { _authState.value = TeleBoxAuthUiState() }
                .onFailure { err ->
                    _authState.update { it.copy(isSubmitting = false, errorMessage = err.message ?: "Incorrect password") }
                }
        }
    }

    fun backToAuthEntry() {
        _authState.value = TeleBoxAuthUiState(step = TeleBoxAuthStep.Entry())
    }

    // ========================================================================
    // Vault Browsing & Selection Actions
    // ========================================================================
    fun onVaultSearchChange(query: String) {
        _vaultControls.update { it.copy(searchQuery = query) }
    }

    fun onVaultFilterSelected(filter: VaultMimeFilter) {
        _vaultControls.update { it.copy(activeFilter = filter) }
    }

    fun toggleVaultLayoutMode() = viewModelScope.launch {
        val next = if (userPreferences.value.vaultLayoutMode == VaultLayoutMode.GRID) {
            VaultLayoutMode.LIST
        } else {
            VaultLayoutMode.GRID
        }
        preferencesRepository.setVaultLayoutMode(next)
    }

    fun onVaultSortSelected(order: VaultSortOrder) = viewModelScope.launch {
        preferencesRepository.setVaultSortOrder(order)
    }

    fun refreshVault() {
        val folderId = _vaultControls.value.breadcrumbs.lastOrNull()?.folderId ?: "root"
        viewModelScope.launch {
            _vaultControls.update { it.copy(isRefreshing = true) }
            runCatching {
                rustBridge.refreshFolder(folderId)
                rustBridge.loadFolderNodes(folderId)
            }.onSuccess { nodes ->
                _vaultControls.update { it.copy(currentNodes = nodes, isRefreshing = false) }
            }.onFailure { err ->
                _vaultControls.update { it.copy(isRefreshing = false) }
                notify(err.message ?: "Refresh failed")
            }
        }
    }

    fun refreshMedia() {
        viewModelScope.launch {
            _mediaControls.update { it.copy(isRefreshing = true) }
            runCatching { rustBridge.refreshAllNodes() }
                .onSuccess { _mediaControls.update { it.copy(isRefreshing = false) } }
                .onFailure { err ->
                    _mediaControls.update { it.copy(isRefreshing = false) }
                    notify(err.message ?: "Refresh failed")
                }
        }
    }

    fun onVaultItemClick(item: VaultFileUiModel) {
        val controls = _vaultControls.value
        if (controls.selectedIds.isNotEmpty()) {
            toggleVaultSelection(item.id)
            return
        }
        if (item.type == VaultFileType.FOLDER) {
            val nextCrumbs = controls.breadcrumbs + VaultBreadcrumb(item.id, item.name)
            _vaultControls.update { it.copy(breadcrumbs = nextCrumbs, searchQuery = "") }
            loadCurrentVaultFolder(item.id)
        } else if (item.type == VaultFileType.IMAGE || item.type == VaultFileType.VIDEO) {
            openMediaFromNodeId(item.id)
        } else {
            openInspectorForNode(item.id)
        }
    }

    fun onVaultItemLongClick(item: VaultFileUiModel) {
        toggleVaultSelection(item.id)
    }

    fun onVaultBreadcrumbClick(crumb: VaultBreadcrumb) {
        val crumbs = _vaultControls.value.breadcrumbs
        val idx = crumbs.indexOfFirst { it.folderId == crumb.folderId }
        if (idx == -1) return
        val trimmed = crumbs.take(idx + 1)
        _vaultControls.update { it.copy(breadcrumbs = trimmed, selectedIds = emptySet()) }
        loadCurrentVaultFolder(crumb.folderId)
    }

    fun selectAllVaultItems() {
        val allIds = vaultState.value.items.mapTo(mutableSetOf()) { it.id }
        _vaultControls.update { it.copy(selectedIds = allIds) }
    }

    fun clearVaultSelection() {
        _vaultControls.update { it.copy(selectedIds = emptySet()) }
    }

    // ========================================================================
    // Media Timeline & Player Actions
    // ========================================================================
    fun onMediaFilterSelected(filter: MediaTimelineFilter) {
        _mediaControls.update { it.copy(activeFilter = filter) }
    }

    fun onMediaItemClick(item: MediaTimelineItem) {
        if (_mediaControls.value.selectedIds.isNotEmpty()) {
            toggleMediaSelection(item.id)
        } else {
            _activeMediaItem.value = item
        }
    }

    fun onMediaItemLongClick(item: MediaTimelineItem) {
        toggleMediaSelection(item.id)
    }

    fun selectAllMediaItems() {
        val allIds = mediaState.value.sections.flatMap { it.items }.mapTo(mutableSetOf()) { it.id }
        _mediaControls.update { it.copy(selectedIds = allIds) }
    }

    fun clearMediaSelection() {
        _mediaControls.update { it.copy(selectedIds = emptySet()) }
    }

    fun closeYumaPlayer() {
        _activeMediaItem.value = null
    }

    // ========================================================================
    // Uploads
    // ========================================================================
    fun uploadFiles(paths: List<String>) {
        if (paths.isEmpty()) return
        val folderId = _vaultControls.value.breadcrumbs.lastOrNull()?.folderId ?: "root"
        runSafe("Upload failed to queue") {
            rustBridge.enqueueUpload(paths, folderId)
            notify("Queued ${paths.size} upload${if (paths.size == 1) "" else "s"}")
        }
    }

    // ========================================================================
    // Batch & Modal Workflows (Shared Across Vault & Media)
    // ========================================================================
    fun openNewFolderDialog() {
        newFolderParentOverride = null
        val parentName = _vaultControls.value.breadcrumbs.lastOrNull()?.label ?: "Vault"
        _modalState.value = VaultModalState.NewFolder(parentFolderName = parentName)
    }

    fun openNewFolderDialogInMovePicker() {
        newFolderParentOverride = moveBreadcrumbs.lastOrNull()?.folderId ?: "root"
        val parentName = moveBreadcrumbs.lastOrNull()?.label ?: "Vault"
        _modalState.value = VaultModalState.NewFolder(parentFolderName = parentName)
    }

    fun openImportLinkDialog() {
        _modalState.value = VaultModalState.ImportLink
    }

    fun openInspectorForSelected() {
        val singleId = activeSelectedIds().singleOrNull() ?: return
        openInspectorForNode(singleId)
    }

    fun openMovePickerForSelected() {
        val ids = activeSelectedIds()
        if (ids.isEmpty()) return
        movePendingIds = ids
        moveSourceFolderId = _vaultControls.value.breadcrumbs.lastOrNull()?.folderId ?: "root"
        moveBreadcrumbs = listOf(VaultBreadcrumb("root", "Vault"))
        loadMovePickerFolder("root")
    }

    fun navigateMovePickerInto(folderId: String) {
        val currentPicker = (_modalState.value as? VaultModalState.MovePicker)?.state ?: return
        val folderName = currentPicker.subfolders.firstOrNull { it.id == folderId }?.name ?: return
        moveBreadcrumbs = moveBreadcrumbs + VaultBreadcrumb(folderId, folderName)
        loadMovePickerFolder(folderId)
    }

    fun navigateMovePickerToCrumb(crumb: VaultBreadcrumb) {
        val idx = moveBreadcrumbs.indexOfFirst { it.folderId == crumb.folderId }
        if (idx == -1) return
        moveBreadcrumbs = moveBreadcrumbs.take(idx + 1)
        loadMovePickerFolder(crumb.folderId)
    }

    fun commitMoveSelectedItems(destinationFolderId: String) = runSafe("Failed to move items") {
        val ids = movePendingIds
        rustBridge.moveItems(ids, destinationFolderId)
        dismissModal()
        clearAllSelections()
        movePendingIds = emptySet()
        loadCurrentVaultFolder(moveSourceFolderId)
        notify("Moved ${ids.size} item${if (ids.size == 1) "" else "s"}")
    }

    fun openDeleteConfirmForSelected() {
        val ids = activeSelectedIds()
        if (ids.isEmpty()) return
        val matchingNodes = _vaultControls.value.currentNodes.filter { it.id in ids }
        val singleName = if (ids.size == 1) matchingNodes.firstOrNull()?.name else null
        val hasLocal = matchingNodes.any { it.isCachedOffline }

        _modalState.value = VaultModalState.DeleteConfirm(
            itemCount = ids.size,
            singleItemName = singleName,
            hasLocalCachedCopies = hasLocal
        )
    }

    fun deleteSelectedCloudAndLocal() = runSafe("Delete failed") {
        val ids = activeSelectedIds()
        rustBridge.deleteFromTelegramAndDevice(ids)
        dismissModal()
        clearAllSelections()
        refreshVault()
        notify("Deleted ${ids.size} item${if (ids.size == 1) "" else "s"}")
    }

    fun deleteSelectedLocalCopiesOnly() = runSafe("Could not remove local copy") {
        val ids = activeSelectedIds()
        rustBridge.evictLocalCopiesOnly(ids)
        dismissModal()
        clearAllSelections()
        refreshVault()
        notify("Freed local storage")
    }

    fun downloadItem(itemId: String) = runSafe("Download failed to queue") {
        rustBridge.enqueueDownload(setOf(itemId))
        notify("Queued download")
    }

    fun downloadSelectedItems() = runSafe("Download failed to queue") {
        val ids = activeSelectedIds()
        if (ids.isEmpty()) return@runSafe
        rustBridge.enqueueDownload(ids)
        clearAllSelections()
        notify("Queued ${ids.size} download${if (ids.size == 1) "" else "s"}")
    }

    fun renameItem(itemId: String, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) {
            notify("Name cannot be empty")
            return
        }
        runSafe("Rename failed") {
            rustBridge.renameItem(itemId, trimmed)
            notify("Renamed to \"$trimmed\"")
        }
    }

    fun createFolder(name: String) = runSafe("Could not create folder") {
        val fromMovePicker = newFolderParentOverride != null
        val parentId = newFolderParentOverride
            ?: _vaultControls.value.breadcrumbs.lastOrNull()?.folderId
            ?: "root"
        newFolderParentOverride = null
        rustBridge.createFolder(parentId, name)
        dismissModal()
        if (fromMovePicker) {
            loadMovePickerFolder(parentId)
        } else {
            loadCurrentVaultFolder(parentId)
        }
        notify("Created \"$name\"")
    }

    fun enqueueLinkImport(url: String) = runSafe("Could not import link") {
        val folderId = _vaultControls.value.breadcrumbs.lastOrNull()?.folderId ?: "root"
        rustBridge.enqueueLinkImport(url, folderId)
        dismissModal()
        notify("Link added to transfer queue")
    }

    fun setOfflineCacheState(fileId: String, keepOffline: Boolean) = runSafe("Offline sync update failed") {
        val currentInspector = (_modalState.value as? VaultModalState.FileInspector)?.file
        if (currentInspector != null && currentInspector.id == fileId) {
            _modalState.value = VaultModalState.FileInspector(currentInspector.copy(isOfflineToggleBusy = true))
        }
        if (keepOffline) {
            rustBridge.enqueueDownload(setOf(fileId))
            notify("Downloading for offline access")
        } else {
            rustBridge.evictLocalCopiesOnly(setOf(fileId))
            notify("Removed local copy")
        }
        if (currentInspector != null && currentInspector.id == fileId) {
            _modalState.value = VaultModalState.FileInspector(
                currentInspector.copy(isCachedOffline = keepOffline, isOfflineToggleBusy = false)
            )
        }
    }

    fun dismissModal() {
        _modalState.value = VaultModalState.None
    }

    // ========================================================================
    // Transfers & Settings Actions
    // ========================================================================
    fun selectTransfersTab(tab: TransfersTab) {
        _transfersTab.value = tab
    }

    fun togglePauseAllTransfers() = runSafe("Transfer queue update failed") {
        if (transfersState.value.isAllPaused) rustBridge.resumeAllTransfers()
        else rustBridge.pauseAllTransfers()
    }

    fun pauseTask(taskId: String) = runSafe("Pause failed") { rustBridge.pauseTask(taskId) }
    fun resumeTask(taskId: String) = runSafe("Resume failed") { rustBridge.resumeTask(taskId) }
    fun retryTask(taskId: String) = runSafe("Retry failed") { rustBridge.retryTask(taskId) }
    fun cancelTask(taskId: String) = runSafe("Cancel failed") { rustBridge.cancelTask(taskId) }
    fun clearCompletedTransfers() = runSafe("Clear failed") { rustBridge.clearCompletedTransfers() }

    fun deleteLocalDeviceCopy(file: LocalDeviceFileUiModel) = runSafe("Remove failed") {
        rustBridge.evictLocalCopiesOnly(setOf(file.id))
        notify("Removed local copy of ${file.name}")
    }

    fun clearOfflineCache() = runSafe("Could not clear cache") {
        rustBridge.clearOfflineCache()
        notify("Offline cache cleared")
    }

    fun setThemeMode(mode: TeleBoxThemeMode) = viewModelScope.launch {
        preferencesRepository.setThemeMode(mode)
    }

    fun setBiometricLock(enabled: Boolean) = viewModelScope.launch {
        preferencesRepository.setBiometricLockEnabled(enabled)
    }

    fun setCacheLimit(preset: CacheLimitPreset) = runSafe("Could not update cache limit") {
        preferencesRepository.setCacheLimit(preset)
        rustBridge.applyCacheLimitBytes(preset.bytes)
    }

    fun signOut() = runSafe("Sign out failed") {
        rustBridge.signOut()
        clearAllSelections()
        dismissModal()
        _activeMediaItem.value = null
        _authState.value = TeleBoxAuthUiState()
    }

    fun showMessage(message: String) {
        notify(message)
    }

    // ========================================================================
    // Internal Helpers
    // ========================================================================
    private fun loadCurrentVaultFolder(folderId: String) {
        viewModelScope.launch {
            runCatching { rustBridge.loadFolderNodes(folderId) }
                .onSuccess { nodes -> _vaultControls.update { it.copy(currentNodes = nodes) } }
                .onFailure { err -> notify(err.message ?: "Failed to load folder") }
        }
    }

    private fun loadMovePickerFolder(folderId: String) {
        viewModelScope.launch {
            runCatching { rustBridge.loadFolderNodes(folderId) }
                .onSuccess { nodes ->
                    val subfolders = nodes
                        .filter { it.isFolder && it.id !in movePendingIds }
                        .map { MoveFolderEntry(id = it.id, name = it.name, itemCount = 0) }

                    val blockedReason = when {
                        folderId == moveSourceFolderId -> "Already in this folder"
                        folderId in movePendingIds -> "Cannot move a folder into itself"
                        else -> null
                    }
                    val singleName = if (movePendingIds.size == 1) {
                        _vaultControls.value.currentNodes.firstOrNull { it.id in movePendingIds }?.name
                    } else {
                        null
                    }

                    _modalState.value = VaultModalState.MovePicker(
                        MoveDestinationUiState(
                            movingItemCount = movePendingIds.size,
                            movingSingleName = singleName,
                            breadcrumbs = moveBreadcrumbs,
                            subfolders = subfolders,
                            canMoveHere = blockedReason == null,
                            blockedReason = blockedReason
                        )
                    )
                }
                .onFailure { err -> notify(err.message ?: "Could not open folder") }
        }
    }

    private fun openInspectorForNode(nodeId: String) {
        val node = _vaultControls.value.currentNodes.firstOrNull { it.id == nodeId } ?: return
        _modalState.value = VaultModalState.FileInspector(
            TeleBoxStateMappers.mapFileInspector(node)
        )
    }

    private fun openMediaFromNodeId(nodeId: String) {
        val item = mediaState.value.sections
            .asSequence()
            .flatMap { it.items.asSequence() }
            .firstOrNull { it.id == nodeId }
            ?: return
        _activeMediaItem.value = item
    }

    private fun toggleVaultSelection(id: String) {
        _vaultControls.update { current ->
            val next = current.selectedIds.toMutableSet()
            if (!next.add(id)) next.remove(id)
            current.copy(selectedIds = next)
        }
    }

    private fun toggleMediaSelection(id: String) {
        _mediaControls.update { current ->
            val next = current.selectedIds.toMutableSet()
            if (!next.add(id)) next.remove(id)
            current.copy(selectedIds = next)
        }
    }

    private fun activeSelectedIds(): Set<String> {
        return _vaultControls.value.selectedIds.ifEmpty { _mediaControls.value.selectedIds }
    }

    private fun clearAllSelections() {
        _vaultControls.update { it.copy(selectedIds = emptySet()) }
        _mediaControls.update { it.copy(selectedIds = emptySet()) }
    }

    private fun notify(message: String) {
        _snackbarMessages.tryEmit(message)
    }

    private fun runSafe(fallbackError: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            runCatching { block() }.onFailure { err ->
                notify(err.message ?: fallbackError)
            }
        }
    }

    private fun matchesVaultFilter(node: RawRustVaultNode, filter: VaultMimeFilter): Boolean {
        if (filter == VaultMimeFilter.ALL) return true
        val type = TeleBoxStateMappers.classifyVaultFileType(node.isFolder, node.mimeType, node.name)
        return when (filter) {
            VaultMimeFilter.ALL -> true
            VaultMimeFilter.PHOTOS -> type == VaultFileType.IMAGE
            VaultMimeFilter.VIDEOS -> type == VaultFileType.VIDEO
            VaultMimeFilter.DOCS -> type == VaultFileType.DOCUMENT
            VaultMimeFilter.AUDIO -> type == VaultFileType.AUDIO
            VaultMimeFilter.ARCHIVES -> type == VaultFileType.ARCHIVE
            VaultMimeFilter.APKS -> type == VaultFileType.APK
        }
    }

    private fun sortVaultNodes(
        nodes: List<RawRustVaultNode>,
        order: VaultSortOrder
    ): List<RawRustVaultNode> {
        // Always keep folders grouped cleanly at the top
        val comparator = compareByDescending<RawRustVaultNode> { it.isFolder }.let { base ->
            when (order) {
                VaultSortOrder.DATE_DESC -> base.thenByDescending { it.uploadedEpochSec }
                VaultSortOrder.NAME_ASC -> base.thenBy { it.name.lowercase() }
                VaultSortOrder.SIZE_DESC -> base.thenByDescending { it.sizeBytes }
            }
        }
        return nodes.sortedWith(comparator)
    }
}

class TeleBoxViewModelFactory(
    private val rustBridge: TeleBoxRustBridge,
    private val preferencesRepository: TeleBoxPreferencesRepository,
    private val isBiometricAvailable: Boolean
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return TeleBoxViewModel(
            rustBridge = rustBridge,
            preferencesRepository = preferencesRepository,
            isBiometricAvailable = isBiometricAvailable
        ) as T
    }
}
