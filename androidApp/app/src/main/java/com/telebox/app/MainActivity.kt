package com.telebox.app

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.telebox.app.data.preferences.TeleBoxPreferencesRepository
import com.telebox.app.ui.auth.AuthEntryMode
import com.telebox.app.ui.auth.TeleBoxAuthActions
import com.telebox.app.ui.auth.TeleBoxAuthScreen
import com.telebox.app.ui.auth.TeleBoxAuthStep
import com.telebox.app.ui.auth.TeleBoxAuthUiState
import com.telebox.app.ui.auth.TeleBoxQrCode
import com.telebox.app.ui.components.TransferPillState
import com.telebox.app.ui.components.VaultBatchActions
import com.telebox.app.ui.components.VaultCreateActions
import com.telebox.app.ui.components.VaultFileUiModel
import com.telebox.app.ui.media.MediaScreen
import com.telebox.app.ui.media.MediaScreenActions
import com.telebox.app.ui.media.MediaScreenUiState
import com.telebox.app.ui.media.MediaTimelineItem
import com.telebox.app.ui.media.TeleBoxAmbientArtwork
import com.telebox.app.ui.media.TeleBoxMediaThumbnail
import com.telebox.app.ui.media.TeleBoxVaultThumbnail
import com.telebox.app.ui.media.TelegramThumbnailKey
import com.telebox.app.ui.media.mediaSharedKey
import com.telebox.app.ui.navigation.TeleBoxAppShell
import com.telebox.app.ui.navigation.TeleBoxDestination
import com.telebox.app.ui.player.YumaMediaOverlay
import com.telebox.app.ui.player.YumaPlaybackController
import com.telebox.app.ui.player.YumaPlayerActions
import com.telebox.app.ui.player.YumaPlayerUiState
import com.telebox.app.ui.player.rememberYumaAccentColor
import com.telebox.app.ui.settings.SettingsScreen
import com.telebox.app.ui.settings.SettingsScreenActions
import com.telebox.app.ui.settings.SettingsScreenUiState
import com.telebox.app.ui.state.TeleBoxViewModel
import com.telebox.app.ui.state.TeleBoxViewModelFactory
import com.telebox.app.ui.theme.TeleBoxTheme
import com.telebox.app.ui.theme.TeleBoxThemeMode
import com.telebox.app.ui.transfers.LocalDeviceFileUiModel
import com.telebox.app.ui.transfers.TransfersScreen
import com.telebox.app.ui.transfers.TransfersScreenActions
import com.telebox.app.ui.transfers.TransfersScreenUiState
import com.telebox.app.ui.vault.VaultModalActions
import com.telebox.app.ui.vault.VaultModalState
import com.telebox.app.ui.vault.VaultModalsHost
import com.telebox.app.ui.vault.VaultScreen
import com.telebox.app.ui.vault.VaultScreenActions
import com.telebox.app.ui.vault.VaultScreenUiState
import com.telebox.app.util.copyPickedUriToCache
import com.telebox.app.util.mimeTypeForFile
import java.io.File

class MainActivity : ComponentActivity() {

    private val preferencesRepository by lazy {
        TeleBoxPreferencesRepository(applicationContext)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Initial edge-to-edge setup before first frame
        enableEdgeToEdge()

        val app = application as TeleBoxApplication
        val packageManager = applicationContext.packageManager
        val isBiometricAvailable =
            packageManager.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT) ||
                packageManager.hasSystemFeature(PackageManager.FEATURE_FACE) ||
                packageManager.hasSystemFeature(PackageManager.FEATURE_IRIS)

        setContent {
            val viewModel: TeleBoxViewModel = viewModel(
                factory = TeleBoxViewModelFactory(
                    rustBridge = app.rustBridge,
                    preferencesRepository = preferencesRepository,
                    isBiometricAvailable = isBiometricAvailable
                )
            )

            val userPrefs by viewModel.userPreferences.collectAsStateWithLifecycle()
            val isAuthenticated by viewModel.isAuthenticated.collectAsStateWithLifecycle()
            val authState by viewModel.authState.collectAsStateWithLifecycle()
            val vaultState by viewModel.vaultState.collectAsStateWithLifecycle()
            val mediaState by viewModel.mediaState.collectAsStateWithLifecycle()
            val transfersState by viewModel.transfersState.collectAsStateWithLifecycle()
            val settingsState by viewModel.settingsState.collectAsStateWithLifecycle()
            val transferPillState by viewModel.transferPillState.collectAsStateWithLifecycle()
            val modalState by viewModel.modalState.collectAsStateWithLifecycle()
            val activeMediaItem by viewModel.activeMediaItem.collectAsStateWithLifecycle()
            val qrPayload by app.rustBridge.qrPayload.collectAsStateWithLifecycle()

            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            val snackbarHostState = remember { SnackbarHostState() }

            // Global snackbar feedback from the ViewModel.
            LaunchedEffect(viewModel) {
                viewModel.snackbarMessages.collect { message ->
                    snackbarHostState.showSnackbar(message)
                }
            }

            // Kick off QR login once the entry screen is shown in QR mode.
            val entryMode = (authState.step as? TeleBoxAuthStep.Entry)?.mode
            LaunchedEffect(isAuthenticated, entryMode) {
                if (!isAuthenticated && entryMode == AuthEntryMode.QR) {
                    viewModel.refreshQrCode()
                }
            }

            // Upload pickers.
            val uploadFilesLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenMultipleDocuments()
            ) { uris ->
                val paths = uris.mapNotNull { uri -> copyPickedUriToCache(context, uri) }
                viewModel.uploadFiles(paths)
            }
            val uploadMediaLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenMultipleDocuments()
            ) { uris ->
                val paths = uris.mapNotNull { uri -> copyPickedUriToCache(context, uri) }
                viewModel.uploadFiles(paths)
            }

            // Rename dialog state (engine currently rejects renames, surfaced as a snackbar).
            var renameTargetId by remember { mutableStateOf<String?>(null) }
            var renameInitialName by remember { mutableStateOf("") }

            // Local file intents.
            fun fileProviderUri(file: File): Uri =
                FileProvider.getUriForFile(this@MainActivity, "$packageName.fileprovider", file)

            fun openLocalFile(model: LocalDeviceFileUiModel) {
                val file = File(model.id)
                if (!file.exists()) {
                    viewModel.showMessage("File is no longer available on this device")
                    return
                }
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(fileProviderUri(file), mimeTypeForFile(file.name))
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                runCatching { startActivity(Intent.createChooser(intent, "Open ${file.name}")) }
                    .onFailure { viewModel.showMessage("No app can open this file") }
            }

            fun shareLocalFile(model: LocalDeviceFileUiModel) {
                val file = File(model.id)
                if (!file.exists()) {
                    viewModel.showMessage("File is no longer available on this device")
                    return
                }
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = mimeTypeForFile(file.name)
                    putExtra(Intent.EXTRA_STREAM, fileProviderUri(file))
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                runCatching { startActivity(Intent.createChooser(intent, "Share ${file.name}")) }
                    .onFailure { viewModel.showMessage("Unable to share this file") }
            }

            fun shareNodeById(nodeId: String) {
                val localPath = app.rustBridge.localCopyPathForNode(nodeId)
                if (localPath == null) {
                    viewModel.showMessage("Download this file first to share it")
                    return
                }
                val file = File(localPath)
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = mimeTypeForFile(file.name)
                    putExtra(Intent.EXTRA_STREAM, fileProviderUri(file))
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                runCatching { startActivity(Intent.createChooser(intent, "Share ${file.name}")) }
                    .onFailure { viewModel.showMessage("Unable to share this file") }
            }

            fun shareSelection(ids: Set<String>) {
                val single = ids.singleOrNull()
                if (single == null) {
                    viewModel.showMessage("Select a single file to share")
                } else {
                    shareNodeById(single)
                }
            }

            val vaultBatchActions = VaultBatchActions(
                onDownload = viewModel::downloadSelectedItems,
                onMove = viewModel::openMovePickerForSelected,
                onShare = { shareSelection(vaultState.selectedIds) },
                onInfo = viewModel::openInspectorForSelected,
                onDelete = viewModel::openDeleteConfirmForSelected,
                onClearSelection = viewModel::clearVaultSelection
            )

            val mediaBatchActions = VaultBatchActions(
                onDownload = viewModel::downloadSelectedItems,
                onMove = viewModel::openMovePickerForSelected,
                onShare = { shareSelection(mediaState.selectedIds) },
                onInfo = viewModel::openInspectorForSelected,
                onDelete = viewModel::openDeleteConfirmForSelected,
                onClearSelection = viewModel::clearMediaSelection
            )

            val authActions = TeleBoxAuthActions(
                onApiIdChange = viewModel::updateApiId,
                onApiHashChange = viewModel::updateApiHash,
                onSaveApiCredentials = viewModel::saveApiCredentials,
                onEditApiCredentials = viewModel::openEditApiCredentials,
                onSelectMode = viewModel::selectAuthMode,
                onPhoneChange = viewModel::updateAuthPhone,
                onSubmitPhone = viewModel::submitPhoneForOtp,
                onRefreshQr = viewModel::refreshQrCode,
                onOtpChange = viewModel::updateOtpCode,
                onSubmitOtp = viewModel::submitOtpCode,
                onPasswordChange = viewModel::updateTwoFactorPassword,
                onSubmitPassword = viewModel::submitTwoFactorPassword,
                onBackToEntry = viewModel::backToAuthEntry
            )

            val vaultActions = VaultScreenActions(
                onSearchQueryChange = viewModel::onVaultSearchChange,
                onBreadcrumbClick = viewModel::onVaultBreadcrumbClick,
                onFilterSelected = viewModel::onVaultFilterSelected,
                onToggleLayoutMode = { viewModel.toggleVaultLayoutMode() },
                onSortOrderSelected = { viewModel.onVaultSortSelected(it) },
                onRefresh = viewModel::refreshVault,
                onItemClick = viewModel::onVaultItemClick,
                onItemLongClick = viewModel::onVaultItemLongClick,
                onSelectAll = viewModel::selectAllVaultItems,
                onClearSelection = viewModel::clearVaultSelection,
                createActions = VaultCreateActions(
                    onUploadFiles = { uploadFilesLauncher.launch(arrayOf("*/*")) },
                    onUploadMedia = { uploadMediaLauncher.launch(arrayOf("image/*", "video/*")) },
                    onNewFolder = viewModel::openNewFolderDialog,
                    onImportFromLink = viewModel::openImportLinkDialog
                ),
                batchActions = vaultBatchActions
            )

            val mediaActions = MediaScreenActions(
                onFilterSelected = viewModel::onMediaFilterSelected,
                onRefresh = viewModel::refreshMedia,
                onMediaClick = viewModel::onMediaItemClick,
                onMediaLongClick = viewModel::onMediaItemLongClick,
                onSelectAll = viewModel::selectAllMediaItems,
                onClearSelection = viewModel::clearMediaSelection,
                batchActions = mediaBatchActions
            )

            val transfersActions = TransfersScreenActions(
                onSelectTab = viewModel::selectTransfersTab,
                onTogglePauseAll = viewModel::togglePauseAllTransfers,
                onClearCompleted = viewModel::clearCompletedTransfers,
                onPauseTask = viewModel::pauseTask,
                onResumeTask = viewModel::resumeTask,
                onRetryTask = viewModel::retryTask,
                onCancelTask = viewModel::cancelTask,
                onOpenLocalFile = { openLocalFile(it) },
                onShareLocalFile = { shareLocalFile(it) },
                onDeleteLocalCopy = viewModel::deleteLocalDeviceCopy,
                onClearOfflineCache = viewModel::clearOfflineCache
            )

            val settingsActions = SettingsScreenActions(
                onSelectThemeMode = { viewModel.setThemeMode(it) },
                onToggleBiometricLock = { viewModel.setBiometricLock(it) },
                onSelectCacheLimit = { viewModel.setCacheLimit(it) },
                onClearCache = viewModel::clearOfflineCache,
                onSignOut = viewModel::signOut
            )

            val modalActions = VaultModalActions(
                onDismiss = viewModel::dismissModal,
                onToggleOfflineCache = { fileId, keep -> viewModel.setOfflineCacheState(fileId, keep) },
                onShareFile = { fileId -> shareNodeById(fileId) },
                onRenameFile = { fileId ->
                    renameTargetId = fileId
                    renameInitialName = vaultState.items.firstOrNull { it.id == fileId }?.name
                        ?: mediaState.sections.asSequence()
                            .flatMap { it.items.asSequence() }
                            .firstOrNull { it.id == fileId }?.title
                        ?: ""
                },
                onOpenMoveFolder = viewModel::navigateMovePickerInto,
                onMoveBreadcrumbClick = viewModel::navigateMovePickerToCrumb,
                onCreateFolderInMovePicker = viewModel::openNewFolderDialogInMovePicker,
                onConfirmMoveHere = viewModel::commitMoveSelectedItems,
                onCreateFolder = viewModel::createFolder,
                onImportLink = viewModel::enqueueLinkImport,
                onDeleteCloudAndLocal = viewModel::deleteSelectedCloudAndLocal,
                onDeleteLocalCopiesOnly = viewModel::deleteSelectedLocalCopiesOnly,
                onCopiedToClipboard = { label -> viewModel.showMessage("$label copied to clipboard") }
            )

            // Yuma player controller (Media3 ExoPlayer for video, artwork for photos).
            val playerController = remember(activeMediaItem?.id) {
                activeMediaItem?.let { item ->
                    YumaPlaybackController(
                        context = context,
                        bridge = app.rustBridge,
                        item = item,
                        scope = scope,
                        onDismiss = { viewModel.closeYumaPlayer() },
                        onDownloadOffline = { viewModel.downloadItem(item.id) }
                    )
                }
            }
            DisposableEffect(playerController) {
                onDispose { playerController?.release() }
            }

            val playerState = playerController?.state
            val fallbackPlayerActions = remember {
                YumaPlayerActions(
                    onPlayPause = {},
                    onSeekTo = {},
                    onSeekBy = {},
                    onDismiss = { viewModel.closeYumaPlayer() },
                    onDownloadOffline = {},
                    onCyclePlaybackSpeed = {}
                )
            }
            val playerActions = playerController?.actions ?: fallbackPlayerActions

            val systemDark = isSystemInDarkTheme()
            val isYumaPlayerOpen = activeMediaItem != null
            val useDarkSystemBars = when {
                isYumaPlayerOpen -> true // Yuma Obsidian player is always dark
                userPrefs.themeMode == TeleBoxThemeMode.VAULT_AIR -> false
                userPrefs.themeMode == TeleBoxThemeMode.VAULT_SLATE -> true
                else -> systemDark
            }

            // Reactively flip status & nav bar icon contrast on theme switch or player open
            DisposableEffect(useDarkSystemBars) {
                val barStyle = if (useDarkSystemBars) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                }
                enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle
                )
                onDispose {}
            }

            TeleBoxTheme(themeMode = userPrefs.themeMode) {
                TeleBoxRoot(
                    isAuthenticated = isAuthenticated,
                    authState = authState,
                    authActions = authActions,
                    vaultState = vaultState,
                    vaultActions = vaultActions,
                    mediaState = mediaState,
                    mediaActions = mediaActions,
                    transfersState = transfersState,
                    transfersActions = transfersActions,
                    settingsState = settingsState,
                    settingsActions = settingsActions,
                    transferPillState = transferPillState,
                    modalState = modalState,
                    modalActions = modalActions,
                    activeMediaItem = activeMediaItem,
                    playerState = playerState,
                    playerActions = playerActions,
                    snackbarHostState = snackbarHostState,
                    qrCodeContent = { TeleBoxQrCode(content = qrPayload) },
                    vaultThumbnailContent = { item -> TeleBoxVaultThumbnail(item = item) },
                    mediaThumbnailContent = { item ->
                        TeleBoxMediaThumbnail(
                            item = item,
                            isVideo = item.isVideo,
                            localFilePath = app.rustBridge.localCopyPathForNode(item.id)
                        )
                    },
                    playerAmbientArtwork = { item ->
                        TeleBoxAmbientArtwork(
                            item = item,
                            localFilePath = app.rustBridge.localCopyPathForNode(item.id)
                        )
                    },
                    playerMediaContent = { item ->
                        if (item.isVideo) {
                            val controller = playerController
                            if (controller != null) {
                                controller.MediaSurface()
                            } else {
                                TeleBoxMediaThumbnail(
                                    item = item,
                                    isVideo = item.isVideo,
                                    localFilePath = app.rustBridge.localCopyPathForNode(item.id)
                                )
                            }
                        } else {
                            // Photos open in the zero-playback Yuma Obsidian Lightbox via Coil;
                            // ExoPlayer is never mounted for still images.
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black),
                                contentAlignment = Alignment.Center
                            ) {
                                AsyncImage(
                                    model = TelegramThumbnailKey(
                                        telegramFileId = item.id,
                                        preferredSizePx = 1600
                                    ),
                                    contentDescription = item.title,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                )

                val target = renameTargetId
                if (target != null) {
                    RenameFileDialog(
                        initialName = renameInitialName,
                        onDismiss = { renameTargetId = null },
                        onConfirm = { newName ->
                            viewModel.renameItem(target, newName)
                            renameTargetId = null
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun RenameFileDialog(
    initialName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember(initialName) { mutableStateOf(initialName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename file") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text("File name") }
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name) },
                enabled = name.isNotBlank()
            ) {
                Text("Rename")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

/**
 * Root composition graph:
 * Auth Gate -> SharedTransitionLayout(TeleBoxAppShell <-> Full-Screen YumaMediaOverlay)
 *           + Global VaultModalsHost + SnackbarHost.
 */
@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TeleBoxRoot(
    isAuthenticated: Boolean,
    authState: TeleBoxAuthUiState,
    authActions: TeleBoxAuthActions,
    vaultState: VaultScreenUiState,
    vaultActions: VaultScreenActions,
    mediaState: MediaScreenUiState,
    mediaActions: MediaScreenActions,
    transfersState: TransfersScreenUiState,
    transfersActions: TransfersScreenActions,
    settingsState: SettingsScreenUiState,
    settingsActions: SettingsScreenActions,
    transferPillState: TransferPillState,
    modalState: VaultModalState,
    modalActions: VaultModalActions,
    activeMediaItem: MediaTimelineItem?,
    playerState: YumaPlayerUiState?,
    playerActions: YumaPlayerActions,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    qrCodeContent: @Composable () -> Unit,
    vaultThumbnailContent: @Composable (VaultFileUiModel) -> Unit,
    mediaThumbnailContent: @Composable (MediaTimelineItem) -> Unit,
    playerAmbientArtwork: (@Composable BoxScope.(MediaTimelineItem) -> Unit)? = null,
    playerMediaContent: @Composable BoxScope.(MediaTimelineItem) -> Unit
) {
    val appContext = LocalContext.current.applicationContext as TeleBoxApplication
    var currentDestination by rememberSaveable { mutableStateOf(TeleBoxDestination.VAULT) }

    // Hoisted out of AnimatedContent's non-composable transitionSpec lambda
    val rootEffectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()

    Box(modifier = Modifier.fillMaxSize()) {
        if (!isAuthenticated) {
            TeleBoxAuthScreen(
                state = authState,
                actions = authActions,
                qrCodeContent = qrCodeContent
            )
        } else {
            SharedTransitionLayout(modifier = Modifier.fillMaxSize()) {
                AnimatedContent(
                    targetState = activeMediaItem,
                    transitionSpec = {
                        fadeIn(rootEffectsSpec) togetherWith
                            fadeOut(rootEffectsSpec)
                    },
                    contentKey = { opened -> opened?.id ?: "telebox_main_shell" },
                    label = "root_shell_to_yuma_player"
                ) { openedItem ->
                    if (openedItem == null || playerState == null) {
                        val isSelectionActive =
                            (currentDestination == TeleBoxDestination.VAULT && vaultState.isSelectionMode) ||
                                (currentDestination == TeleBoxDestination.MEDIA && mediaState.isSelectionMode)

                        TeleBoxAppShell(
                            currentDestination = currentDestination,
                            onDestinationSelected = { currentDestination = it },
                            transferPillState = transferPillState,
                            isSelectionActive = isSelectionActive,
                            onTogglePauseAllTransfers = transfersActions.onTogglePauseAll
                        ) { destination ->
                            when (destination) {
                                TeleBoxDestination.VAULT -> VaultScreen(
                                    state = vaultState,
                                    actions = vaultActions,
                                    thumbnailContent = vaultThumbnailContent
                                )

                                TeleBoxDestination.MEDIA -> MediaScreen(
                                    state = mediaState,
                                    actions = mediaActions,
                                    sharedTransitionScope = this@SharedTransitionLayout,
                                    animatedVisibilityScope = this@AnimatedContent,
                                    thumbnailContent = mediaThumbnailContent
                                )

                                TeleBoxDestination.TRANSFERS -> TransfersScreen(
                                    state = transfersState,
                                    actions = transfersActions
                                )

                                TeleBoxDestination.SETTINGS -> SettingsScreen(
                                    state = settingsState,
                                    actions = settingsActions
                                )
                            }
                        }
                    } else {
                        val yumaAccent = rememberYumaAccentColor(
                            thumbnailKey = TelegramThumbnailKey(
                                telegramFileId = openedItem.id,
                                preferredSizePx = 320,
                                isVideo = openedItem.isVideo,
                                localFilePath = appContext.rustBridge.localCopyPathForNode(openedItem.id)
                            )
                        )
                        // Renders full-screen above NavigationBar / NavigationRail
                        YumaMediaOverlay(
                            state = playerState.copy(accentColor = yumaAccent),
                            actions = playerActions,
                            ambientArtwork = playerAmbientArtwork?.let { provider ->
                                { provider(openedItem) }
                            },
                            mediaContent = {
                                Box(
                                    modifier = with(this@SharedTransitionLayout) {
                                        Modifier
                                            .fillMaxSize()
                                            .sharedElement(
                                                rememberSharedContentState(key = mediaSharedKey(openedItem.id)),
                                                animatedVisibilityScope = this@AnimatedContent
                                            )
                                    }
                                ) {
                                    playerMediaContent(openedItem)
                                }
                            }
                        )
                    }
                }
            }

            // Global sheets & dialogs (shared across Vault & Media tabs)
            VaultModalsHost(
                modalState = modalState,
                actions = modalActions
            )
        }

        // Global snackbar feedback (e.g., "SHA-256 copied", "Moved 3 items")
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 84.dp)
        )
    }
}
