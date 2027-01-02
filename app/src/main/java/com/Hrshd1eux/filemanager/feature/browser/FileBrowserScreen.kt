package com.Hrshd1eux.filemanager.feature.browser

import java.io.File
import android.content.Context
import com.Hrshd1eux.filemanager.feature.viewer.audio.model.AudioPlaybackState
import com.Hrshd1eux.filemanager.feature.viewer.audio.player.AudioPlaybackController
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.Hrshd1eux.filemanager.core.designsystem.FolderYellow
import com.Hrshd1eux.filemanager.core.designsystem.ZipOrange
import com.Hrshd1eux.filemanager.core.storage.model.StorageNode
import com.Hrshd1eux.filemanager.core.storage.permission.StoragePermissionManager
import com.Hrshd1eux.filemanager.feature.browser.model.BreadcrumbItem

import androidx.compose.material.icons.outlined.Info
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.Hrshd1eux.filemanager.R
import com.Hrshd1eux.filemanager.core.storage.util.FileFormatter
import com.Hrshd1eux.filemanager.feature.properties.FilePropertiesSheet

import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material.icons.filled.VerticalSplit
import androidx.compose.material.icons.filled.WifiTethering
import com.Hrshd1eux.filemanager.core.drop.server.ArcaDropManager
import com.Hrshd1eux.filemanager.feature.browser.components.BrowserTabBar
import com.Hrshd1eux.filemanager.feature.browser.components.DualPaneBrowserView
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import com.Hrshd1eux.filemanager.core.storage.util.FileIntentDispatcher
import com.Hrshd1eux.filemanager.core.storage.util.FileTypeResolver
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.TaskAlt
import com.Hrshd1eux.filemanager.core.operations.model.ConflictResolution
import com.Hrshd1eux.filemanager.feature.archive.components.ArchiveTestDialog
import com.Hrshd1eux.filemanager.feature.archive.components.CompressDialog
import com.Hrshd1eux.filemanager.feature.checksum.components.ChecksumDialog
import com.Hrshd1eux.filemanager.feature.archive.components.ExtractOptionsBottomSheet
import com.Hrshd1eux.filemanager.feature.archive.components.PasswordPromptDialog
import com.Hrshd1eux.filemanager.feature.operations.components.OperationsQueueSheet
import com.Hrshd1eux.filemanager.feature.browser.components.BulkDeleteConfirmationDialog
import com.Hrshd1eux.filemanager.feature.browser.components.ContextualActionBar
import com.Hrshd1eux.filemanager.feature.browser.components.CreateFolderDialog
import com.Hrshd1eux.filemanager.feature.browser.components.DeleteConfirmationDialog
import com.Hrshd1eux.filemanager.feature.browser.components.DestinationPickerDialog
import com.Hrshd1eux.filemanager.feature.browser.components.GoToPathDialog
import com.Hrshd1eux.filemanager.feature.browser.components.PaneSide
import com.Hrshd1eux.filemanager.feature.browser.components.OperationProgressDialog
import com.Hrshd1eux.filemanager.feature.browser.components.RenameDialog
import com.Hrshd1eux.filemanager.feature.browser.components.BatchRenameDialog
import com.Hrshd1eux.filemanager.core.actions.QuickActionType
import com.Hrshd1eux.filemanager.feature.archive.components.ArchiveAddItemsDialog
import com.Hrshd1eux.filemanager.feature.browser.components.EncryptChoiceDialog
import com.Hrshd1eux.filemanager.feature.browser.components.QuickActionBottomSheet
import com.Hrshd1eux.filemanager.feature.browser.components.FileComparisonDialog
import com.Hrshd1eux.filemanager.feature.browser.components.FolderComparisonDialog
import com.Hrshd1eux.filemanager.feature.browser.components.InterruptedOperationRecoveryDialog
import com.Hrshd1eux.filemanager.core.storage.util.FolderComparator
import com.Hrshd1eux.filemanager.feature.browser.components.SelectionBottomBar
import com.Hrshd1eux.filemanager.feature.browser.components.StagedMoveFloatingBar
import com.Hrshd1eux.filemanager.feature.browser.components.StagedTransferFloatingBar
import com.Hrshd1eux.filemanager.feature.properties.BulkPropertiesSheet
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.draganddrop.dragAndDropSource
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.DragAndDropTransferData
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import com.Hrshd1eux.filemanager.core.dragdrop.DragDropManager
import com.Hrshd1eux.filemanager.core.dragdrop.DragDropPayload

import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.DensityMedium
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Unarchive
import com.Hrshd1eux.filemanager.core.display.model.ViewMode
import com.Hrshd1eux.filemanager.feature.browser.components.SortBottomSheet
import com.Hrshd1eux.filemanager.feature.browser.components.StorageNodeCompactItem
import com.Hrshd1eux.filemanager.feature.browser.components.StorageNodeGridItem
import com.Hrshd1eux.filemanager.feature.browser.components.StorageNodeItem

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileBrowserScreen(
    initialPath: String?,
    title: String,
    onNavigateBack: () -> Unit,
    onNavigateToSearch: (rootPath: String?) -> Unit = {},
    onNavigateToArchiveViewer: (archivePath: String, title: String) -> Unit = { _, _ -> },
    onNavigateToImageViewer: (imagePath: String, categoryName: String?, directoryPath: String?) -> Unit = { _, _, _ -> },
    onNavigateToVideoViewer: (videoPath: String, categoryName: String?, directoryPath: String?) -> Unit = { _, _, _ -> },
    onNavigateToPreview: (filePath: String, categoryName: String?, directoryPath: String?) -> Unit = onNavigateToImageViewer,
    onNavigateToArcaDrop: (receiveDir: String?, autoStart: Boolean) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
    onNavigateToPrivacy: () -> Unit = {},
    viewModel: FileBrowserViewModel = viewModel()
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val activeProgress by viewModel.activeProgress.collectAsStateWithLifecycle()
    val activeOperation by viewModel.activeOperation.collectAsStateWithLifecycle()
    val waitingQueue by viewModel.waitingQueue.collectAsStateWithLifecycle()
    val completedHistory by viewModel.completedHistory.collectAsStateWithLifecycle()
    val testReport by viewModel.testReport.collectAsStateWithLifecycle()
    val isTestingArchive by viewModel.isTestingArchive.collectAsStateWithLifecycle()
    val testProgress by viewModel.testProgress.collectAsStateWithLifecycle()
    val testingArchiveName by viewModel.testingArchiveName.collectAsStateWithLifecycle()
    val selectedNodeIds by viewModel.selectedNodeIds.collectAsStateWithLifecycle()
    val sortOrder by viewModel.sortOrder.collectAsStateWithLifecycle()
    val viewMode by viewModel.viewMode.collectAsStateWithLifecycle()
    val showHiddenFiles by viewModel.showHiddenFiles.collectAsStateWithLifecycle()
    val isDualPaneMode by viewModel.isDualPaneMode.collectAsStateWithLifecycle()
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val screenWidthDp = configuration.screenWidthDp
    val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val isAdaptiveEligible = screenWidthDp >= 840 || (isLandscape && screenWidthDp >= 600)

    var userCollapsedDualPane by remember(isAdaptiveEligible) { mutableStateOf(false) }
    val effectiveDualPane = isAdaptiveEligible && !userCollapsedDualPane

    val rightViewModel: FileBrowserViewModel = viewModel(key = "right_pane_browser_vm")
    val rightUiState by rightViewModel.uiState.collectAsStateWithLifecycle()
    val rightSelectedNodeIds by rightViewModel.selectedNodeIds.collectAsStateWithLifecycle()
    val rightActiveProgress by rightViewModel.activeProgress.collectAsStateWithLifecycle()
    val rightActiveOperation by rightViewModel.activeOperation.collectAsStateWithLifecycle()
    var activePaneSide by remember { mutableStateOf(com.Hrshd1eux.filemanager.feature.browser.components.PaneSide.LEFT) }
    var actionSourceVm by remember { mutableStateOf<FileBrowserViewModel?>(null) }
    val isTabsMode by viewModel.isTabsMode.collectAsStateWithLifecycle()
    val tabs by viewModel.tabs.collectAsStateWithLifecycle()
    val activeTabId by viewModel.activeTabId.collectAsStateWithLifecycle()
    val stagedTransfer by viewModel.stagedTransfer.collectAsStateWithLifecycle()
    val stagedNodesToMove by viewModel.stagedNodesToMove.collectAsStateWithLifecycle()
    val lastMoveDestination by viewModel.lastDestinationRepository.lastMoveDestination.collectAsStateWithLifecycle()
    val enabledArchiveFormats by viewModel.archivePreferencesRepository.enabledFormats.collectAsStateWithLifecycle()
    val defaultArchiveFormat by viewModel.archivePreferencesRepository.defaultFormat.collectAsStateWithLifecycle()
    val defaultCompressionLevel by viewModel.archivePreferencesRepository.defaultLevel.collectAsStateWithLifecycle()
    val confirmDelete by viewModel.appSettingsRepository.confirmDelete.collectAsStateWithLifecycle()
    val audioController = remember { AudioPlaybackController.getInstance(context) }
    val audioPlaybackState by audioController.playbackState.collectAsStateWithLifecycle()
    val isAudioActive = audioPlaybackState !is AudioPlaybackState.Idle
    val snackbarHostState = remember { SnackbarHostState() }

    var showOperationsQueueSheet by remember { mutableStateOf(false) }

    var selectedNodeForProperties by remember { mutableStateOf<StorageNode?>(null) }
    var bulkNodesForProperties by remember { mutableStateOf<List<StorageNode>?>(null) }
    var nodeToCopy by remember { mutableStateOf<StorageNode?>(null) }
    var nodeToMove by remember { mutableStateOf<StorageNode?>(null) }
    var nodeToDelete by remember { mutableStateOf<StorageNode?>(null) }
    var nodeToRename by remember { mutableStateOf<StorageNode?>(null) }
    var nodesToBatchRename by remember { mutableStateOf<List<StorageNode>?>(null) }
    var nodeToCompress by remember { mutableStateOf<StorageNode?>(null) }
    var nodeToExtract by remember { mutableStateOf<StorageNode?>(null) }
    var nodeForCustomExtract by remember { mutableStateOf<StorageNode?>(null) }
    var customExtractResolution by remember { mutableStateOf(ConflictResolution.RENAME_AUTO) }
    var customExtractVerify by remember { mutableStateOf(false) }
    var showCustomExtractPicker by remember { mutableStateOf(false) }
    var pendingPasswordExtraction by remember {
        mutableStateOf<Triple<StorageNode, File, Pair<ConflictResolution, Boolean>>?>(null)
    }
    var nodeForChecksums by remember { mutableStateOf<StorageNode?>(null) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var showGoToPathDialog by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showSortBottomSheet by remember { mutableStateOf(false) }

    var quickActionNode by remember { mutableStateOf<StorageNode?>(null) }
    var apkToInstall by remember { mutableStateOf<File?>(null) }
    var nodeToEncrypt by remember { mutableStateOf<StorageNode?>(null) }
    var archiveToAddItems by remember { mutableStateOf<StorageNode?>(null) }

    var bulkNodesToCopy by remember { mutableStateOf<List<StorageNode>?>(null) }
    var bulkNodesToMove by remember { mutableStateOf<List<StorageNode>?>(null) }
    var bulkNodesToDelete by remember { mutableStateOf<List<StorageNode>?>(null) }
    var bulkNodesToCompress by remember { mutableStateOf<List<StorageNode>?>(null) }
    var bulkNodesToEncrypt by remember { mutableStateOf<List<StorageNode>?>(null) }
    var nodesToCompare by remember { mutableStateOf<List<StorageNode>?>(null) }

    var activeOperationTitle by remember { mutableStateOf("Processing Files") }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
        viewModel.refresh(hasPermission)
    }

    val legacyPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
        viewModel.refresh(hasPermission)
    }

    val openDocumentTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            StoragePermissionManager.takePersistableUriPermission(context, uri)
            val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
            viewModel.refresh(hasPermission = hasPermission || StoragePermissionManager.getPersistedTreeUris(context).isNotEmpty())
        }
    }

    val requestStoragePermission: () -> Unit = {
        if (StoragePermissionManager.isAllFilesAccessSupported()) {
            permissionLauncher.launch(StoragePermissionManager.createManageAllFilesIntent(context))
        } else {
            val legacy = StoragePermissionManager.getRequiredLegacyPermissions()
            if (legacy.isNotEmpty()) {
                legacyPermissionLauncher.launch(legacy)
            } else {
                permissionLauncher.launch(StoragePermissionManager.createManageAllFilesIntent(context))
            }
        }
    }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
                if (hasPermission && uiState is BrowserUiState.PermissionRequired) {
                    viewModel.refresh(hasPermission = true)
                } else if (!hasPermission && uiState is BrowserUiState.Success) {
                    viewModel.refresh(hasPermission = false)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(initialPath) {
        val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
        viewModel.initialize(initialPath, hasPermission, context)
    }

    val hasDeletePermission: (List<StorageNode>) -> Boolean = { targets ->
        StoragePermissionManager.hasAllFilesAccess(context) ||
            (targets.isNotEmpty() && targets.all { (it.uriString ?: it.path).startsWith("content://", ignoreCase = true) })
    }

    LaunchedEffect(Unit) {
        viewModel.userMessage.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    LaunchedEffect(Unit) {
        rightViewModel.userMessage.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    BackHandler {
        if (selectedNodeIds.isNotEmpty()) {
            viewModel.clearSelection()
        } else if (effectiveDualPane) {
            val activeVm = if (activePaneSide == com.Hrshd1eux.filemanager.feature.browser.components.PaneSide.LEFT) viewModel else rightViewModel
            val otherVm = if (activePaneSide == com.Hrshd1eux.filemanager.feature.browser.components.PaneSide.LEFT) rightViewModel else viewModel
            val activeSelected = activeVm.selectedNodeIds.value

            if (activeSelected.isNotEmpty()) {
                activeVm.clearSelection()
            } else {
                val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
                val handled = activeVm.navigateUp(hasPermission)
                if (!handled) {
                    val otherHandled = otherVm.navigateUp(hasPermission)
                    if (!otherHandled) {
                        onNavigateBack()
                    }
                }
            }
        } else {
            val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
            val handled = viewModel.navigateUp(hasPermission)
            if (!handled) {
                if (stagedNodesToMove != null) {
                    viewModel.clearStagedMove()
                } else if (isTabsMode && tabs.size > 1) {
                    val activeTab = tabs.find { it.id == activeTabId }
                    if (activeTab != null && activeTab.isClosable) {
                        viewModel.closeTab(activeTab.id, hasPermission)
                    } else {
                        onNavigateBack()
                    }
                } else {
                    onNavigateBack()
                }
            }
        }
    }

    val currentTitle = when (val state = uiState) {
        is BrowserUiState.Success -> state.currentTitle
        else -> title
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        floatingActionButton = {
            if (!effectiveDualPane && uiState is BrowserUiState.Success && selectedNodeIds.isEmpty()) {
                FloatingActionButton(
                    onClick = { showCreateFolderDialog = true },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    Icon(
                        imageVector = Icons.Default.CreateNewFolder,
                        contentDescription = "New Folder"
                    )
                }
            }
        },
        bottomBar = {
            if (!effectiveDualPane && selectedNodeIds.isNotEmpty() && uiState is BrowserUiState.Success) {
                val allItems = (uiState as? BrowserUiState.Success)?.items ?: emptyList()
                val selectedItems = allItems.filter { selectedNodeIds.contains(it.id) }

                AnimatedVisibility(
                    visible = true,
                    enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                    exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
                ) {
                    SelectionBottomBar(
                        selectedCount = selectedNodeIds.size,
                        lastMoveDestination = lastMoveDestination?.takeIf { dest ->
                            selectedItems.none { it.path == dest.path }
                        },
                        onMoveToRecent = { target ->
                            val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
                            viewModel.startMove(
                                sources = selectedItems,
                                destination = target,
                                hasPermission = hasPermission
                            )
                        },
                        onMove = { bulkNodesToMove = selectedItems },
                        onCopy = { bulkNodesToCopy = selectedItems },
                        onCompress = { bulkNodesToCompress = selectedItems },
                        onDelete = {
                            if (selectedItems.isNotEmpty()) {
                                actionSourceVm = viewModel
                                if (confirmDelete) {
                                    bulkNodesToDelete = selectedItems
                                } else {
                                    val hasPermission = hasDeletePermission(selectedItems)
                                    activeOperationTitle = "Deleting ${selectedItems.size} Items"
                                    viewModel.startDelete(
                                        targets = selectedItems,
                                        hasPermission = hasPermission
                                    )
                                }
                            }
                        },
                        onEncrypt = {
                            if (selectedItems.size == 1) {
                                nodeToEncrypt = selectedItems.first()
                            } else {
                                bulkNodesToEncrypt = selectedItems
                            }
                        },
                        onShare = { FileIntentDispatcher.shareMultiple(context, selectedItems) },
                        onRename = {
                            if (selectedItems.size == 1) {
                                nodeToRename = selectedItems.first()
                            } else if (selectedItems.size > 1) {
                                nodesToBatchRename = selectedItems
                            }
                        },
                        onOpenWith = {
                            selectedItems.firstOrNull()?.let {
                                FileIntentDispatcher.openWith(context, it)
                            }
                        },
                        onCut = {
                            viewModel.stageNodesForMove(selectedItems)
                        },
                        onStageCopy = {
                            viewModel.stageNodesForCopy(selectedItems)
                        },
                        onPlay = {
                            val mediaItem = selectedItems.firstOrNull { FileTypeResolver.isAudio(it.name) || FileTypeResolver.isVideo(it.name) }
                                ?: selectedItems.firstOrNull()
                            if (mediaItem != null) {
                                if (FileTypeResolver.isAudio(mediaItem.name)) {
                                    onNavigateToPreview(mediaItem.path, null, File(mediaItem.path).parent)
                                } else {
                                    FileIntentDispatcher.view(context, mediaItem)
                                }
                            }
                        },
                        onProperties = {
                            if (selectedItems.size == 1) {
                                selectedNodeForProperties = selectedItems.first()
                            } else {
                                bulkNodesForProperties = selectedItems
                            }
                        },
                        onCompare = { nodesToCompare = selectedItems },
                        onSendViaArcaDrop = {
                            val currentDir = (uiState as? BrowserUiState.Success)?.currentPath
                            ArcaDropManager.getInstance().addStorageNodes(selectedItems)
                            viewModel.clearSelection()
                            onNavigateToArcaDrop(currentDir, true)
                        }
                    )
                }
            } else if (stagedTransfer != null) {
                val pasteVm = if (effectiveDualPane && activePaneSide == PaneSide.RIGHT) {
                    rightViewModel
                } else {
                    viewModel
                }
                val pasteSuccessState = if (effectiveDualPane && activePaneSide == PaneSide.RIGHT) {
                    rightUiState as? BrowserUiState.Success
                } else {
                    uiState as? BrowserUiState.Success
                }
                if (pasteSuccessState != null) {
                    val currentFolder = StorageNode(
                        id = pasteSuccessState.currentPath,
                        name = pasteSuccessState.currentTitle,
                        path = pasteSuccessState.currentPath,
                        isDirectory = true
                    )
                    AnimatedVisibility(
                        visible = true,
                        enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                        exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
                    ) {
                        StagedTransferFloatingBar(
                            transfer = stagedTransfer!!,
                            currentFolder = currentFolder,
                            onCommitTransfer = {
                                val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
                                pasteVm.commitStagedTransfer(
                                    destination = currentFolder,
                                    hasPermission = hasPermission
                                )
                            },
                            onCancel = {
                                pasteVm.clearStagedTransfer()
                            }
                        )
                    }
                }
            }
        },
        topBar = {
            val useRightSelection = effectiveDualPane && rightSelectedNodeIds.isNotEmpty() &&
                (activePaneSide == PaneSide.RIGHT || selectedNodeIds.isEmpty())
            val activeSelectionVm = if (useRightSelection) rightViewModel else viewModel
            val activeSelectionIds = if (useRightSelection) rightSelectedNodeIds else selectedNodeIds
            val activeSelectionUiState = if (useRightSelection) rightUiState else uiState

            if (activeSelectionIds.isNotEmpty() && activeSelectionUiState is BrowserUiState.Success) {
                val allItems = activeSelectionUiState.items
                val selectedItems = allItems.filter { activeSelectionIds.contains(it.id) }

                ContextualActionBar(
                    selectedCount = activeSelectionIds.size,
                    totalCount = allItems.size,
                    onCloseSelection = { activeSelectionVm.clearSelection() },
                    onSelectAllToggle = { activeSelectionVm.selectAll(allItems) },
                    onBulkCopy = {
                        actionSourceVm = activeSelectionVm
                        bulkNodesToCopy = selectedItems
                    },
                    onBulkMove = {
                        actionSourceVm = activeSelectionVm
                        bulkNodesToMove = selectedItems
                    },
                    onBulkCompress = {
                        actionSourceVm = activeSelectionVm
                        bulkNodesToCompress = selectedItems
                    },
                    onBulkDelete = {
                        if (selectedItems.isNotEmpty()) {
                            actionSourceVm = activeSelectionVm
                            if (confirmDelete) {
                                bulkNodesToDelete = selectedItems
                            } else {
                                val hasPermission = hasDeletePermission(selectedItems)
                                activeOperationTitle = "Deleting ${selectedItems.size} Items"
                                activeSelectionVm.startDelete(
                                    targets = selectedItems,
                                    hasPermission = hasPermission
                                )
                            }
                        }
                    },
                    onShare = { FileIntentDispatcher.shareMultiple(context, selectedItems) },
                    onRename = {
                        actionSourceVm = activeSelectionVm
                        if (selectedItems.size == 1) {
                            nodeToRename = selectedItems.first()
                        } else if (selectedItems.size > 1) {
                            nodesToBatchRename = selectedItems
                        }
                    },
                    onProperties = {
                        if (selectedItems.size == 1) {
                            selectedNodeForProperties = selectedItems.first()
                        } else {
                            bulkNodesForProperties = selectedItems
                        }
                    }
                )
            } else {
                TopAppBar(
                    title = {
                        val displayTitle = if (currentTitle == "0" || currentTitle.isEmpty()) "Internal Storage" else currentTitle
                        Text(
                            text = displayTitle,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = {
                            val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
                            val handled = viewModel.navigateUp(hasPermission)
                            if (!handled) {
                                onNavigateBack()
                            }
                        }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back"
                            )
                        }
                    },
                    actions = {
                        val isWideScreen = configuration.screenWidthDp >= 600

                        val pendingCount = (if (activeOperation != null) 1 else 0) + waitingQueue.size
                        if (pendingCount > 0) {
                            IconButton(onClick = { showOperationsQueueSheet = true }) {
                                BadgedBox(
                                    badge = {
                                        Badge { Text("$pendingCount") }
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Sync,
                                        contentDescription = "Active Operations ($pendingCount)",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }

                        IconButton(onClick = {
                            val currentPath = (uiState as? BrowserUiState.Success)?.breadcrumbs?.lastOrNull()?.path ?: initialPath
                            onNavigateToSearch(currentPath)
                        }) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = "Search"
                            )
                        }

                        if (isWideScreen) {
                            val isCurrentFavorite = (uiState as? BrowserUiState.Success)?.let { viewModel.isFavorite(it.currentPath) } ?: false
                            IconButton(onClick = { viewModel.toggleCurrentFolderFavorite() }) {
                                Icon(
                                    imageVector = if (isCurrentFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                                    contentDescription = if (isCurrentFavorite) "Remove Bookmark" else "Bookmark Folder",
                                    tint = if (isCurrentFavorite) Color(0xFFFFB300) else MaterialTheme.colorScheme.onBackground
                                )
                            }
                            if (isAdaptiveEligible) {
                                IconButton(onClick = { userCollapsedDualPane = !userCollapsedDualPane }) {
                                    Icon(
                                        imageVector = if (effectiveDualPane) Icons.AutoMirrored.Filled.ViewList else Icons.Default.VerticalSplit,
                                        contentDescription = if (effectiveDualPane) "Collapse to Single Pane" else "Split into Dual-Pane",
                                        tint = if (effectiveDualPane) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground
                                    )
                                }
                            }
                            IconButton(onClick = { viewModel.toggleTabsMode(context) }) {
                                Icon(
                                    imageVector = Icons.Default.Tab,
                                    contentDescription = if (isTabsMode) "Exit Tabs mode" else "Tabs mode",
                                    tint = if (isTabsMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground
                                )
                            }
                            IconButton(onClick = { showSortBottomSheet = true }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Sort,
                                    contentDescription = "Sort"
                                )
                            }
                            IconButton(onClick = { viewModel.cycleViewMode() }) {
                                val icon = when (viewMode) {
                                    ViewMode.LIST -> Icons.AutoMirrored.Filled.ViewList
                                    ViewMode.COMPACT -> Icons.Default.DensityMedium
                                    ViewMode.GRID -> Icons.Default.GridView
                                }
                                Icon(
                                    imageVector = icon,
                                    contentDescription = "View mode: ${viewMode.displayName}"
                                )
                            }
                            IconButton(onClick = {
                                val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
                                viewModel.refresh(hasPermission)
                            }) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Refresh"
                                )
                            }
                        }

                        Box {
                            IconButton(onClick = { showOverflowMenu = true }) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = "More options"
                                )
                            }
                            DropdownMenu(
                                expanded = showOverflowMenu,
                                onDismissRequest = { showOverflowMenu = false }
                            ) {
                                if (!isWideScreen) {
                                    val isCurrentFavorite = (uiState as? BrowserUiState.Success)?.let { viewModel.isFavorite(it.currentPath) } ?: false
                                    DropdownMenuItem(
                                        text = { Text(if (isCurrentFavorite) "Remove Bookmark" else "Bookmark Folder") },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = if (isCurrentFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                                                contentDescription = null,
                                                tint = if (isCurrentFavorite) Color(0xFFFFB300) else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        },
                                        onClick = {
                                            showOverflowMenu = false
                                            viewModel.toggleCurrentFolderFavorite()
                                        }
                                    )
                                    val currentViewModeIcon = when (viewMode) {
                                        ViewMode.LIST -> Icons.AutoMirrored.Filled.ViewList
                                        ViewMode.COMPACT -> Icons.Default.DensityMedium
                                        ViewMode.GRID -> Icons.Default.GridView
                                    }
                                    DropdownMenuItem(
                                        text = { Text("View: ${viewMode.displayName}") },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = currentViewModeIcon,
                                                contentDescription = null
                                            )
                                        },
                                        onClick = {
                                            showOverflowMenu = false
                                            viewModel.cycleViewMode()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.action_sort)) },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.Sort,
                                                contentDescription = null
                                            )
                                        },
                                        onClick = {
                                            showOverflowMenu = false
                                            showSortBottomSheet = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.action_refresh)) },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Default.Refresh,
                                                contentDescription = null
                                            )
                                        },
                                        onClick = {
                                            showOverflowMenu = false
                                            val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
                                            viewModel.refresh(hasPermission)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(if (isTabsMode) "Exit Tabs Mode" else "Tabs Mode") },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Default.Tab,
                                                contentDescription = null,
                                                tint = if (isTabsMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        },
                                        onClick = {
                                            showOverflowMenu = false
                                            viewModel.toggleTabsMode(context)
                                        }
                                    )
                                    if (isAdaptiveEligible) {
                                        DropdownMenuItem(
                                            text = { Text(if (effectiveDualPane) "Single Pane" else "Dual-Pane View") },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = if (effectiveDualPane) Icons.AutoMirrored.Filled.ViewList else Icons.Default.VerticalSplit,
                                                    contentDescription = null
                                                )
                                            },
                                            onClick = {
                                                showOverflowMenu = false
                                                userCollapsedDualPane = !userCollapsedDualPane
                                            }
                                        )
                                    }
                                }

                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.browser_go_to_path)) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.FolderOpen,
                                            contentDescription = null
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        showGoToPathDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.browser_arca_drop_share)) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.WifiTethering,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        val currentDir = (uiState as? BrowserUiState.Success)?.currentPath ?: initialPath
                                        onNavigateToArcaDrop(currentDir, false)
                                    }
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground
                    )
                )
            }
        }
    ) { innerPadding ->
        if (effectiveDualPane) {
            DualPaneBrowserView(
                leftViewModel = viewModel,
                rightViewModel = rightViewModel,
                onNavigateToArchiveViewer = onNavigateToArchiveViewer,
                activePane = activePaneSide,
                onActivePaneChange = { activePaneSide = it },
                onCopyClick = { paneVm, node ->
                    actionSourceVm = paneVm
                    nodeToCopy = node
                },
                onMoveClick = { paneVm, node ->
                    actionSourceVm = paneVm
                    nodeToMove = node
                },
                onCutClick = { paneVm, node ->
                    paneVm.stageNodesForMove(listOf(node))
                },
                onStageCopyClick = { paneVm, node ->
                    paneVm.stageNodesForCopy(listOf(node))
                },
                onCompressClick = { paneVm, node ->
                    actionSourceVm = paneVm
                    nodeToCompress = node
                },
                onExtractClick = { paneVm, node ->
                    actionSourceVm = paneVm
                    nodeToExtract = node
                },
                onTestArchiveClick = { paneVm, node ->
                    paneVm.testArchive(node)
                },
                onRenameClick = { paneVm, node ->
                    actionSourceVm = paneVm
                    nodeToRename = node
                },
                onDeleteClick = { paneVm, node ->
                    actionSourceVm = paneVm
                    if (confirmDelete) {
                        nodeToDelete = node
                    } else {
                        val hasPermission = hasDeletePermission(listOf(node))
                        activeOperationTitle = "Deleting ${node.name}"
                        paneVm.startDelete(targets = listOf(node), hasPermission = hasPermission)
                    }
                },
                onShareClick = { node -> FileIntentDispatcher.share(context, node) },
                onInfoClick = { node -> selectedNodeForProperties = node },
                onChecksumClick = { node -> nodeForChecksums = node },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isTabsMode && tabs.isNotEmpty()) {
                    BrowserTabBar(
                        tabs = tabs,
                        activeTabId = activeTabId,
                        onTabSelected = { tab ->
                            val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
                            viewModel.selectTab(tab.id, hasPermission)
                        },
                        onTabClosed = { tab ->
                            val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
                            viewModel.closeTab(tab.id, hasPermission)
                        },
                        onAddTab = {
                            val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
                            val currentPath = (uiState as? BrowserUiState.Success)?.currentPath ?: viewModel.storageProvider.getRootNode().path
                            val currentName = (uiState as? BrowserUiState.Success)?.currentTitle ?: "Tab"
                            viewModel.addTab(currentPath, currentName, hasPermission = hasPermission)
                        }
                    )
                }

                when (val state = uiState) {
                is BrowserUiState.Loading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                is BrowserUiState.PermissionRequired -> {
                    PermissionDeniedView(
                        reason = state.reason,
                        onGrantPermission = requestStoragePermission,
                        onSelectScopedFolder = { openDocumentTreeLauncher.launch(null) },
                        onReadPrivacyStatement = onNavigateToPrivacy
                    )
                }

                is BrowserUiState.Error -> {
                    ErrorView(
                        message = state.message,
                        onRetry = {
                            val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
                            viewModel.refresh(hasPermission)
                        }
                    )
                }

                is BrowserUiState.Success -> {
                    BreadcrumbBar(
                        breadcrumbs = state.breadcrumbs,
                        onBreadcrumbClick = { item ->
                            val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
                            viewModel.navigateToBreadcrumb(item, hasPermission)
                        }
                    )

                    if (state.items.isEmpty()) {
                        EmptyFolderView()
                    } else {
                        val allItems = state.items
                        val selectedItems = allItems.filter { selectedNodeIds.contains(it.id) }
                        val onDropIntoFolder: (StorageNode, DragDropPayload) -> Unit = { targetFolder, payload ->
                            val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
                            viewModel.handleDroppedPayload(
                                payload = payload,
                                destinationFolder = targetFolder,
                                hasPermission = hasPermission,
                                context = context
                            )
                        }

                        when (viewMode) {
                            ViewMode.GRID -> {
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(3),
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(state.items, key = { it.id }) { node ->
                                        StorageNodeGridItem(
                                            node = node,
                                            isSelected = selectedNodeIds.contains(node.id),
                                            isSelectionMode = selectedNodeIds.isNotEmpty(),
                                            allSelectedNodes = selectedItems,
                                            onDropIntoFolder = onDropIntoFolder,
                                            onClick = {
                                                if (node.isDirectory) {
                                                    val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
                                                    viewModel.navigateInto(node, hasPermission)
                                                } else if (FileTypeResolver.canPreviewArchive(node.name)) {
                                                    onNavigateToArchiveViewer(node.path, node.name)
                                                } else if (node.name.endsWith(".apk", ignoreCase = true) || FileTypeResolver.isPackage(node.name)) {
                                                    apkToInstall = File(node.path)
                                                } else {
                                                    onNavigateToPreview(node.path, null, File(node.path).parent)
                                                }
                                            },
                                            onToggleSelection = {
                                                viewModel.toggleSelection(node.id)
                                            },
                                            onQuickActionClick = {
                                                quickActionNode = node
                                            }
                                        )
                                    }
                                }
                            }

                            ViewMode.COMPACT -> {
                                LazyColumn(
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    items(state.items, key = { it.id }) { node ->
                                        StorageNodeCompactItem(
                                            node = node,
                                            isSelected = selectedNodeIds.contains(node.id),
                                            isSelectionMode = selectedNodeIds.isNotEmpty(),
                                            isFavorite = viewModel.isFavorite(node.path),
                                            allSelectedNodes = selectedItems,
                                            onDropIntoFolder = onDropIntoFolder,
                                            onClick = {
                                                if (node.isDirectory) {
                                                    val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
                                                    viewModel.navigateInto(node, hasPermission)
                                                } else if (FileTypeResolver.canPreviewArchive(node.name)) {
                                                    onNavigateToArchiveViewer(node.path, node.name)
                                                } else if (node.name.endsWith(".apk", ignoreCase = true) || FileTypeResolver.isPackage(node.name)) {
                                                    apkToInstall = File(node.path)
                                                } else {
                                                    onNavigateToPreview(node.path, null, File(node.path).parent)
                                                }
                                            },
                                            onToggleSelection = {
                                                viewModel.toggleSelection(node.id)
                                            },
                                            onToggleFavorite = {
                                                viewModel.toggleFavorite(node)
                                            },
                                            onCopyClick = {
                                                nodeToCopy = node
                                            },
                                            onMoveClick = {
                                                nodeToMove = node
                                            },
                                            onCompressClick = {
                                                nodeToCompress = node
                                            },
                                            onExtractClick = {
                                                nodeToExtract = node
                                            },
                                            onTestArchiveClick = {
                                                viewModel.testArchive(node)
                                            },
                                            onRenameClick = {
                                                nodeToRename = node
                                            },
                                            onDeleteClick = {
                                                actionSourceVm = viewModel
                                                if (confirmDelete) {
                                                    nodeToDelete = node
                                                } else {
                                                    val hasPermission = hasDeletePermission(listOf(node))
                                                    activeOperationTitle = "Deleting ${node.name}"
                                                    viewModel.startDelete(targets = listOf(node), hasPermission = hasPermission)
                                                }
                                            },
                                            onShareClick = {
                                                FileIntentDispatcher.share(context, node)
                                            },
                                            onOpenWithClick = {
                                                FileIntentDispatcher.openWith(context, node)
                                            },
                                            onSendToClick = {
                                                FileIntentDispatcher.sendTo(context, node)
                                            },
                                            onChecksumClick = {
                                                nodeForChecksums = node
                                            },
                                            onInfoClick = {
                                                selectedNodeForProperties = node
                                            },
                                            onQuickActionClick = {
                                                quickActionNode = node
                                            }
                                        )
                                    }
                                }
                            }

                            ViewMode.LIST -> {
                                LazyColumn(
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(state.items, key = { it.id }) { node ->
                                        StorageNodeItem(
                                            node = node,
                                            isSelected = selectedNodeIds.contains(node.id),
                                            isSelectionMode = selectedNodeIds.isNotEmpty(),
                                            isFavorite = viewModel.isFavorite(node.path),
                                            allSelectedNodes = selectedItems,
                                            onDropIntoFolder = onDropIntoFolder,
                                            onClick = {
                                                if (node.isDirectory) {
                                                    val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
                                                    viewModel.navigateInto(node, hasPermission)
                                                } else if (FileTypeResolver.canPreviewArchive(node.name)) {
                                                    onNavigateToArchiveViewer(node.path, node.name)
                                                } else if (node.name.endsWith(".apk", ignoreCase = true) || FileTypeResolver.isPackage(node.name)) {
                                                    apkToInstall = File(node.path)
                                                } else {
                                                    onNavigateToPreview(node.path, null, File(node.path).parent)
                                                }
                                            },
                                            onToggleSelection = {
                                                viewModel.toggleSelection(node.id)
                                            },
                                            onToggleFavorite = {
                                                viewModel.toggleFavorite(node)
                                            },
                                            onCopyClick = {
                                                nodeToCopy = node
                                            },
                                            onMoveClick = {
                                                nodeToMove = node
                                            },
                                            onCompressClick = {
                                                nodeToCompress = node
                                            },
                                            onExtractClick = {
                                                nodeToExtract = node
                                            },
                                            onTestArchiveClick = {
                                                viewModel.testArchive(node)
                                            },
                                            onRenameClick = {
                                                nodeToRename = node
                                            },
                                            onDeleteClick = {
                                                actionSourceVm = viewModel
                                                if (confirmDelete) {
                                                    nodeToDelete = node
                                                } else {
                                                    val hasPermission = hasDeletePermission(listOf(node))
                                                    activeOperationTitle = "Deleting ${node.name}"
                                                    viewModel.startDelete(targets = listOf(node), hasPermission = hasPermission)
                                                }
                                            },
                                            onShareClick = {
                                                FileIntentDispatcher.share(context, node)
                                            },
                                            onOpenWithClick = {
                                                FileIntentDispatcher.openWith(context, node)
                                            },
                                            onSendToClick = {
                                                FileIntentDispatcher.sendTo(context, node)
                                            },
                                            onChecksumClick = {
                                                nodeForChecksums = node
                                            },
                                            onInfoClick = {
                                                selectedNodeForProperties = node
                                            },
                                            onQuickActionClick = {
                                                quickActionNode = node
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (isAudioActive) {
                Spacer(modifier = Modifier.height(72.dp))
            }
        }
    }
}

    // Single Copy Destination Picker
    val targetToCopy = nodeToCopy
    if (targetToCopy != null) {
        val targetVm = actionSourceVm ?: viewModel
        DestinationPickerDialog(
            storageProvider = targetVm.storageProvider,
            title = stringResource(R.string.action_copy_to_ellipsis),
            confirmButtonText = stringResource(R.string.action_copy_here),
            excludedPaths = if (targetToCopy.isDirectory) setOf(targetToCopy.path) else emptySet(),
            favoritesRepository = targetVm.favoritesRepository,
            recentsRepository = targetVm.recentsRepository,
            destinationHistoryRepository = targetVm.lastDestinationRepository,
            onStageForMove = {
                val toStage = listOf(targetToCopy)
                nodeToCopy = null
                actionSourceVm = null
                targetVm.stageNodesForCopy(toStage)
            },
            onDestinationSelected = { destination, verifyIntegrity ->
                nodeToCopy = null
                actionSourceVm = null
                activeOperationTitle = "Copying Files"
                val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
                targetVm.startCopy(
                    sources = listOf(targetToCopy),
                    destination = destination,
                    verifyIntegrity = verifyIntegrity,
                    hasPermission = hasPermission
                )
            },
            onDismiss = {
                nodeToCopy = null
                actionSourceVm = null
            }
        )
    }

    // Bulk Copy Destination Picker
    val targetBulkCopy = bulkNodesToCopy
    if (targetBulkCopy != null) {
        val targetVm = actionSourceVm ?: viewModel
        DestinationPickerDialog(
            storageProvider = targetVm.storageProvider,
            title = stringResource(R.string.browser_copy_n_items_to, targetBulkCopy.size),
            confirmButtonText = stringResource(R.string.action_copy_here),
            excludedPaths = targetBulkCopy.filter { it.isDirectory }.map { it.path }.toSet(),
            favoritesRepository = targetVm.favoritesRepository,
            recentsRepository = targetVm.recentsRepository,
            destinationHistoryRepository = targetVm.lastDestinationRepository,
            onStageForMove = {
                val toStage = targetBulkCopy
                bulkNodesToCopy = null
                actionSourceVm = null
                targetVm.stageNodesForCopy(toStage)
            },
            onDestinationSelected = { destination, verifyIntegrity ->
                bulkNodesToCopy = null
                actionSourceVm = null
                activeOperationTitle = "Copying ${targetBulkCopy.size} Items"
                val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
                targetVm.startCopy(
                    sources = targetBulkCopy,
                    destination = destination,
                    verifyIntegrity = verifyIntegrity,
                    hasPermission = hasPermission
                )
            },
            onDismiss = {
                bulkNodesToCopy = null
                actionSourceVm = null
            }
        )
    }

    // Single Move Destination Picker
    val targetToMove = nodeToMove
    if (targetToMove != null) {
        val targetVm = actionSourceVm ?: viewModel
        DestinationPickerDialog(
            storageProvider = targetVm.storageProvider,
            title = stringResource(R.string.action_move_to_ellipsis),
            confirmButtonText = stringResource(R.string.action_move_here),
            excludedPaths = if (targetToMove.isDirectory) setOf(targetToMove.path) else emptySet(),
            sourceParentPaths = setOfNotNull(File(targetToMove.path).parent),
            favoritesRepository = targetVm.favoritesRepository,
            recentsRepository = targetVm.recentsRepository,
            lastMoveDestination = lastMoveDestination?.takeIf { it.path != targetToMove.path },
            destinationHistoryRepository = targetVm.lastDestinationRepository,
            onStageForMove = {
                val toStage = listOf(targetToMove)
                nodeToMove = null
                actionSourceVm = null
                targetVm.stageNodesForMove(toStage)
            },
            onDestinationSelected = { destination, _ ->
                nodeToMove = null
                actionSourceVm = null
                activeOperationTitle = "Moving Files"
                val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
                targetVm.startMove(
                    sources = listOf(targetToMove),
                    destination = destination,
                    hasPermission = hasPermission
                )
            },
            onDismiss = {
                nodeToMove = null
                actionSourceVm = null
            }
        )
    }

    // Bulk Move Destination Picker
    val targetBulkMove = bulkNodesToMove
    if (targetBulkMove != null) {
        val targetVm = actionSourceVm ?: viewModel
        DestinationPickerDialog(
            storageProvider = targetVm.storageProvider,
            title = stringResource(R.string.browser_move_n_items_to, targetBulkMove.size),
            confirmButtonText = stringResource(R.string.action_move_here),
            excludedPaths = targetBulkMove.filter { it.isDirectory }.map { it.path }.toSet(),
            sourceParentPaths = targetBulkMove.mapNotNull { File(it.path).parent }.toSet(),
            favoritesRepository = targetVm.favoritesRepository,
            recentsRepository = targetVm.recentsRepository,
            lastMoveDestination = lastMoveDestination?.takeIf { dest ->
                targetBulkMove.none { it.path == dest.path }
            },
            destinationHistoryRepository = targetVm.lastDestinationRepository,
            onStageForMove = {
                val toStage = targetBulkMove
                bulkNodesToMove = null
                actionSourceVm = null
                targetVm.stageNodesForMove(toStage)
            },
            onDestinationSelected = { destination, _ ->
                bulkNodesToMove = null
                actionSourceVm = null
                activeOperationTitle = "Moving ${targetBulkMove.size} Items"
                val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
                targetVm.startMove(
                    sources = targetBulkMove,
                    destination = destination,
                    hasPermission = hasPermission
                )
            },
            onDismiss = {
                bulkNodesToMove = null
                actionSourceVm = null
            }
        )
    }

    // Rename Dialog
    val targetToRename = nodeToRename
    if (targetToRename != null) {
        val targetVm = actionSourceVm ?: viewModel
        RenameDialog(
            node = targetToRename,
            onConfirmRename = { newName ->
                nodeToRename = null
                actionSourceVm = null
                val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
                targetVm.rename(
                    target = targetToRename,
                    newName = newName,
                    hasPermission = hasPermission
                )
            },
            onDismiss = {
                nodeToRename = null
                actionSourceVm = null
            }
        )
    }

    // Batch Rename Dialog
    val batchTargets = nodesToBatchRename
    if (batchTargets != null) {
        val targetVm = actionSourceVm ?: viewModel
        BatchRenameDialog(
            nodes = batchTargets,
            onConfirmBatchRename = { pairs ->
                nodesToBatchRename = null
                actionSourceVm = null
                val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
                targetVm.batchRename(pairs, hasPermission)
            },
            onDismiss = {
                nodesToBatchRename = null
                actionSourceVm = null
            }
        )
    }

    // Create Folder Dialog
    if (showCreateFolderDialog) {
        val currentPath = (uiState as? BrowserUiState.Success)?.breadcrumbs?.lastOrNull()?.path
            ?: initialPath
            ?: viewModel.storageProvider.getRootNode().path

        CreateFolderDialog(
            onConfirmCreate = { folderName ->
                showCreateFolderDialog = false
                val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
                viewModel.createDirectory(
                    parentPath = currentPath,
                    dirName = folderName,
                    hasPermission = hasPermission
                )
            },
            onDismiss = { showCreateFolderDialog = false }
        )
    }

    // Go to Path Dialog
    if (showGoToPathDialog) {
        val targetViewModel = if (effectiveDualPane && activePaneSide == PaneSide.RIGHT) {
            rightViewModel
        } else {
            viewModel
        }
        val activeUiState = if (effectiveDualPane && activePaneSide == PaneSide.RIGHT) {
            rightViewModel.uiState.value
        } else {
            uiState
        }
        val currentPath = (activeUiState as? BrowserUiState.Success)?.currentPath
            ?: initialPath
            ?: viewModel.storageProvider.getRootNode().path

        GoToPathDialog(
            currentPath = currentPath,
            onNavigateToDirectory = { targetPath ->
                showGoToPathDialog = false
                val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
                targetViewModel.loadDirectory(targetPath, hasPermission)
            },
            onOpenFile = { docFile ->
                showGoToPathDialog = false
                when {
                    FileTypeResolver.canPreviewArchive(docFile.fileName) ->
                        onNavigateToArchiveViewer(docFile.filePath, docFile.fileName)
                    docFile.fileName.endsWith(".apk", ignoreCase = true) || FileTypeResolver.isPackage(docFile.fileName) ->
                        apkToInstall = File(docFile.filePath)
                    else ->
                        onNavigateToPreview(docFile.filePath, null, docFile.parentPath)
                }
            },
            onDismiss = { showGoToPathDialog = false }
        )
    }

    // Single Delete Confirmation Dialog
    val targetToDelete = nodeToDelete
    if (targetToDelete != null) {
        val targetVm = actionSourceVm ?: viewModel
        DeleteConfirmationDialog(
            node = targetToDelete,
            onConfirmDelete = { permanent ->
                nodeToDelete = null
                actionSourceVm = null
                activeOperationTitle = if (permanent) "Deleting Files" else "Moving to Trash"
                val hasPermission = hasDeletePermission(listOf(targetToDelete))
                targetVm.startDelete(
                    targets = listOf(targetToDelete),
                    hasPermission = hasPermission,
                    permanent = permanent
                )
            },
            onDismiss = {
                nodeToDelete = null
                actionSourceVm = null
            }
        )
    }

    // Bulk Delete Confirmation Dialog
    val targetBulkDelete = bulkNodesToDelete
    if (targetBulkDelete != null) {
        val targetVm = actionSourceVm ?: viewModel
        BulkDeleteConfirmationDialog(
            selectedNodes = targetBulkDelete,
            onConfirmDelete = { permanent ->
                bulkNodesToDelete = null
                actionSourceVm = null
                activeOperationTitle = if (permanent) "Deleting ${targetBulkDelete.size} Items" else "Moving to Trash"
                val hasPermission = hasDeletePermission(targetBulkDelete)
                targetVm.startDelete(
                    targets = targetBulkDelete,
                    hasPermission = hasPermission,
                    permanent = permanent
                )
            },
            onDismiss = {
                bulkNodesToDelete = null
                actionSourceVm = null
            }
        )
    }

    // Single Compress Dialog
    val targetToCompress = nodeToCompress
    val currentDirectoryPath = (uiState as? BrowserUiState.Success)?.currentPath
    if (targetToCompress != null) {
        CompressDialog(
            sources = listOf(targetToCompress),
            defaultName = "${targetToCompress.name}${defaultArchiveFormat.defaultExtension}",
            destinationDirectory = currentDirectoryPath,
            enabledFormats = enabledArchiveFormats,
            defaultFormat = defaultArchiveFormat,
            defaultLevel = defaultCompressionLevel,
            onConfirmCreate = { profile, archiveName, password ->
                nodeToCompress = null
                activeOperationTitle = "Compressing to $archiveName"
                val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
                viewModel.compressFiles(
                    sources = listOf(targetToCompress),
                    profile = profile,
                    archiveName = archiveName,
                    password = password,
                    hasPermission = hasPermission
                )
            },
            onDismiss = { nodeToCompress = null }
        )
    }

    // Bulk Compress Dialog
    val targetBulkCompress = bulkNodesToCompress
    if (targetBulkCompress != null) {
        val defaultExt = defaultArchiveFormat.defaultExtension
        val defaultZipName = if (targetBulkCompress.size == 1) {
            "${targetBulkCompress.first().name}$defaultExt"
        } else {
            "archive$defaultExt"
        }
        CompressDialog(
            sources = targetBulkCompress,
            defaultName = defaultZipName,
            destinationDirectory = currentDirectoryPath,
            enabledFormats = enabledArchiveFormats,
            defaultFormat = defaultArchiveFormat,
            defaultLevel = defaultCompressionLevel,
            onConfirmCreate = { profile, archiveName, password ->
                bulkNodesToCompress = null
                activeOperationTitle = "Compressing ${targetBulkCompress.size} Items"
                val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
                viewModel.compressFiles(
                    sources = targetBulkCompress,
                    profile = profile,
                    archiveName = archiveName,
                    password = password,
                    hasPermission = hasPermission
                )
            },
            onDismiss = { bulkNodesToCompress = null }
        )
    }

    // Extract Options Bottom Sheet
    val targetToExtract = nodeToExtract
    if (targetToExtract != null) {
        val targetVm = actionSourceVm ?: viewModel
        ExtractOptionsBottomSheet(
            archiveName = targetToExtract.name,
            isSelective = false,
            onExtractToSubfolder = { resolution, verifyIntegrity ->
                nodeToExtract = null
                actionSourceVm = null
                activeOperationTitle = "Extracting Archive"
                val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
                val parentDir = File(targetToExtract.path).parentFile ?: File("/storage/emulated/0")
                val targetDir = File(parentDir, FileTypeResolver.stripArchiveExtension(targetToExtract.name))
                if (targetVm.isArchiveEncrypted(targetToExtract)) {
                    pendingPasswordExtraction = Triple(targetToExtract, targetDir, resolution to verifyIntegrity)
                } else {
                    targetVm.extractArchive(
                        archiveNode = targetToExtract,
                        destinationDir = targetDir,
                        conflictResolution = resolution,
                        verifyIntegrity = verifyIntegrity,
                        hasPermission = hasPermission
                    )
                }
            },
            onExtractHere = { resolution, verifyIntegrity ->
                nodeToExtract = null
                actionSourceVm = null
                activeOperationTitle = "Extracting Archive"
                val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
                val parentDir = File(targetToExtract.path).parentFile ?: File("/storage/emulated/0")
                if (targetVm.isArchiveEncrypted(targetToExtract)) {
                    pendingPasswordExtraction = Triple(targetToExtract, parentDir, resolution to verifyIntegrity)
                } else {
                    targetVm.extractArchive(
                        archiveNode = targetToExtract,
                        destinationDir = parentDir,
                        conflictResolution = resolution,
                        verifyIntegrity = verifyIntegrity,
                        hasPermission = hasPermission
                    )
                }
            },
            onExtractToCustom = { resolution, verifyIntegrity ->
                val node = targetToExtract
                nodeToExtract = null
                nodeForCustomExtract = node
                customExtractResolution = resolution
                customExtractVerify = verifyIntegrity
                showCustomExtractPicker = true
            },
            onDismiss = {
                nodeToExtract = null
                actionSourceVm = null
            }
        )
    }

    // Custom Extract Destination Picker Dialog
    if (showCustomExtractPicker && nodeForCustomExtract != null) {
        val currentExtractTarget = nodeForCustomExtract!!
        val targetVm = actionSourceVm ?: viewModel
        DestinationPickerDialog(
            storageProvider = targetVm.storageProvider,
            title = stringResource(R.string.action_extract_to_ellipsis),
            confirmButtonText = stringResource(R.string.action_extract_here),
            favoritesRepository = targetVm.favoritesRepository,
            recentsRepository = targetVm.recentsRepository,
            destinationHistoryRepository = targetVm.lastDestinationRepository,
            onDestinationSelected = { dest, verifyFromPicker ->
                showCustomExtractPicker = false
                actionSourceVm = null
                activeOperationTitle = "Extracting Archive"
                val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
                val verifyFinal = customExtractVerify || verifyFromPicker
                val targetDir = File(dest.path, FileTypeResolver.stripArchiveExtension(currentExtractTarget.name))
                if (targetVm.isArchiveEncrypted(currentExtractTarget)) {
                    pendingPasswordExtraction = Triple(currentExtractTarget, targetDir, customExtractResolution to verifyFinal)
                } else {
                    targetVm.extractArchive(
                        archiveNode = currentExtractTarget,
                        destinationDir = targetDir,
                        conflictResolution = customExtractResolution,
                        verifyIntegrity = verifyFinal,
                        hasPermission = hasPermission
                    )
                }
                nodeForCustomExtract = null
            },
            onDismiss = {
                showCustomExtractPicker = false
                nodeForCustomExtract = null
                actionSourceVm = null
            }
        )
    }

    // Password Prompt Dialog for Encrypted Archive Extraction
    pendingPasswordExtraction?.let { pending ->
        PasswordPromptDialog(
            archiveName = pending.first.name,
            onUnlock = { password ->
                val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
                viewModel.extractArchive(
                    archiveNode = pending.first,
                    destinationDir = pending.second,
                    conflictResolution = pending.third.first,
                    password = password,
                    verifyIntegrity = pending.third.second,
                    hasPermission = hasPermission
                )
                pendingPasswordExtraction = null
            },
            onDismiss = {
                pendingPasswordExtraction = null
            }
        )
    }

    // Operations Queue Bottom Sheet
    if (showOperationsQueueSheet) {
        OperationsQueueSheet(
            activeOperation = activeOperation,
            waitingQueue = waitingQueue,
            completedHistory = completedHistory,
            onCancelOperation = { id -> viewModel.cancelOperation(id) },
            onCancelAll = { viewModel.cancelAllOperations() },
            onClearCompleted = { viewModel.clearCompletedOperations() },
            onDismiss = { showOperationsQueueSheet = false }
        )
    }

    // Archive Integrity Test Dialog
    if (isTestingArchive || testReport != null) {
        ArchiveTestDialog(
            archiveName = testingArchiveName,
            isTesting = isTestingArchive,
            progress = testProgress,
            report = testReport,
            onCancel = { viewModel.cancelArchiveTest() },
            onDismiss = { viewModel.dismissArchiveTest() }
        )
    }

    // Checksum Dialog
    val checksumTargetNode = nodeForChecksums
    if (checksumTargetNode != null) {
        ChecksumDialog(
            node = checksumTargetNode,
            onDismiss = { nodeForChecksums = null }
        )
    }

    // File / Folder Comparison Dialog (Triggered from multi-select 2 items)
    val compareTargets = nodesToCompare
    if (compareTargets != null && compareTargets.size == 2) {
        val first = compareTargets[0]
        val second = compareTargets[1]
        if (first.isDirectory && second.isDirectory) {
            val report = remember(first.path, second.path) {
                FolderComparator.compareDirectories(File(first.path), File(second.path), recursive = false)
            }
            FolderComparisonDialog(
                leftFolderName = first.name,
                rightFolderName = second.name,
                report = report,
                onDismiss = { nodesToCompare = null }
            )
        } else {
            FileComparisonDialog(
                file1 = first,
                file2 = second,
                onDismiss = { nodesToCompare = null }
            )
        }
    }

    // Active Operation Progress Dialog (Fallback popup if queue sheet closed)
    val currentProgress = activeProgress ?: rightActiveProgress
    val currentOperation = activeOperation ?: rightActiveOperation
    if (currentProgress != null && !showOperationsQueueSheet) {
        OperationProgressDialog(
            progress = currentProgress,
            title = currentOperation?.title ?: activeOperationTitle,
            onCancel = {
                if (activeProgress != null) {
                    viewModel.cancelActiveOperation()
                } else {
                    rightViewModel.cancelActiveOperation()
                }
            }
        )
    }

    // Interrupted Operation Recovery Dialog (Milestone 1.4.36)
    val interruptedRecoveryReport by viewModel.interruptedRecoveryReport.collectAsStateWithLifecycle()
    interruptedRecoveryReport?.let { report ->
        InterruptedOperationRecoveryDialog(
            report = report,
            onResume = { viewModel.resumeInterruptedOperation(report.operationId) },
            onRestart = { viewModel.restartInterruptedOperation(report.operationId) },
            onDiscard = { viewModel.discardInterruptedOperation(report.operationId) }
        )
    }

    // Properties Bottom Sheet (Single Node)
    val inspectedNode = selectedNodeForProperties
    if (inspectedNode != null) {
        FilePropertiesSheet(
            node = inspectedNode,
            onDismiss = { selectedNodeForProperties = null }
        )
    }

    // Bulk Properties Bottom Sheet (Multiple Nodes)
    val bulkInspectedNodes = bulkNodesForProperties
    if (bulkInspectedNodes != null) {
        BulkPropertiesSheet(
            nodes = bulkInspectedNodes,
            onDismiss = { bulkNodesForProperties = null }
        )
    }

    // Sort Bottom Sheet
    if (showSortBottomSheet) {
        SortBottomSheet(
            currentOrder = sortOrder,
            onSortOrderChange = { newOrder ->
                val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
                viewModel.setSortOrder(newOrder, hasPermission)
            },
            showHiddenFiles = showHiddenFiles,
            onShowHiddenFilesChange = {
                val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
                viewModel.toggleShowHiddenFiles(hasPermission)
            },
            onDismiss = { showSortBottomSheet = false }
        )
    }

    // Quick Action System Bottom Sheet
    quickActionNode?.let { node ->
        QuickActionBottomSheet(
            node = node,
            onActionClick = { action ->
                quickActionNode = null
                when (action) {
                    QuickActionType.OPEN, QuickActionType.OPEN_FOLDER -> {
                        if (node.isDirectory) {
                            val hasPermission = StoragePermissionManager.hasAllFilesAccess(context)
                            viewModel.navigateInto(node, hasPermission)
                        } else if (node.name.endsWith(".apk", ignoreCase = true) || FileTypeResolver.isPackage(node.name)) {
                            apkToInstall = File(node.path)
                        } else {
                            FileIntentDispatcher.view(context, node)
                        }
                    }
                    QuickActionType.INSTALL -> {
                        apkToInstall = File(node.path)
                    }
                    QuickActionType.OPEN_ARCHIVE -> {
                        onNavigateToArchiveViewer(node.path, node.name)
                    }
                    QuickActionType.MOVE -> nodeToMove = node
                    QuickActionType.COPY -> nodeToCopy = node
                    QuickActionType.COMPRESS -> nodeToCompress = node
                    QuickActionType.ENCRYPT -> nodeToEncrypt = node
                    QuickActionType.SHARE -> FileIntentDispatcher.share(context, node)
                    QuickActionType.PROPERTIES -> selectedNodeForProperties = node
                    QuickActionType.EXTRACT -> nodeToExtract = node
                    QuickActionType.TEST -> viewModel.testArchive(node)
                    QuickActionType.ADD -> archiveToAddItems = node
                }
            },
            onDismiss = { quickActionNode = null }
        )
    }

    apkToInstall?.let { file ->
        com.Hrshd1eux.filemanager.feature.apk.components.ApkInstallBottomSheet(
            apkFile = file,
            onDismiss = { apkToInstall = null }
        )
    }

    // Encrypt Choice Dialog
    nodeToEncrypt?.let { node ->
        EncryptChoiceDialog(
            node = node,
            onEncryptToVault = {
                nodeToEncrypt = null
                viewModel.encryptIntoVault(context, File(node.path))
            },
            onEncryptToArchive = {
                nodeToEncrypt = null
                nodeToCompress = node
            },
            onDismiss = { nodeToEncrypt = null }
        )
    }

    // Bulk Encrypt Choice Dialog
    bulkNodesToEncrypt?.let { nodes ->
        EncryptChoiceDialog(
            title = stringResource(R.string.browser_encrypt_n_items, nodes.size),
            onEncryptToVault = {
                val files = nodes.map { File(it.path) }
                bulkNodesToEncrypt = null
                viewModel.clearSelection()
                viewModel.encryptIntoVault(context, files)
            },
            onEncryptToArchive = {
                bulkNodesToEncrypt = null
                bulkNodesToCompress = nodes
            },
            onDismiss = { bulkNodesToEncrypt = null }
        )
    }

    // Archive Add Items Dialog
    archiveToAddItems?.let { archiveNode ->
        ArchiveAddItemsDialog(
            storageProvider = viewModel.storageProvider,
            onItemsSelected = { files ->
                archiveToAddItems = null
                viewModel.addFilesToArchive(File(archiveNode.path), files)
            },
            onDismiss = { archiveToAddItems = null }
        )
    }
}

@Composable
private fun BreadcrumbBar(
    breadcrumbs: List<BreadcrumbItem>,
    onBreadcrumbClick: (BreadcrumbItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()

    LaunchedEffect(breadcrumbs.size) {
        scrollState.animateScrollTo(scrollState.maxValue)
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            breadcrumbs.forEachIndexed { index, item ->
                if (index > 0) {
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.size(16.dp)
                    )
                }

                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (item.isCurrent) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent,
                    modifier = Modifier
                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(enabled = !item.isCurrent) { onBreadcrumbClick(item) }
                ) {
                    val displayName = if (item.name == "0" || item.name.isEmpty()) "Internal Storage" else item.name
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    ) {
                        Text(
                            text = displayName,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (item.isCurrent) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            fontWeight = if (item.isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyFolderView(
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.FolderOpen,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(32.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.browser_empty_folder),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.browser_empty_subtext),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PermissionDeniedView(
    reason: String,
    onGrantPermission: () -> Unit,
    modifier: Modifier = Modifier,
    onSelectScopedFolder: () -> Unit = {},
    onReadPrivacyStatement: () -> Unit = {}
) {
    val context = LocalContext.current
    val accessState = remember(context) { StoragePermissionManager.getStorageAccessState(context) }
    val titleText = if (accessState.isRevoked) "Storage Access Revoked" else "Storage Permission Required"
    val explanationText = if (accessState.isRevoked) {
        "Storage access was previously granted, but has been revoked by the system or in Settings. Re-grant access to resume browsing your files."
    } else {
        reason
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface
            ),
            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Security,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(26.dp)
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = titleText,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = explanationText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    ),
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Security,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Platform Security Note",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = StoragePermissionManager.ANDROID_STORAGE_LIMITATION_DISCLAIMER,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = onGrantPermission,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        if (StoragePermissionManager.isAllFilesAccessSupported()) {
                            "Grant All Files Access"
                        } else {
                            "Grant Storage Access"
                        }
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onSelectScopedFolder,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.Folder,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.browser_choose_scoped_folder))
                }
                Spacer(modifier = Modifier.height(8.dp))
                TextButton(
                    onClick = onReadPrivacyStatement,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.Shield,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.first_run_storage_read_privacy), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun ErrorView(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(48.dp)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.browser_error_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = onRetry,
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(stringResource(R.string.action_retry))
            }
        }
    }
}
