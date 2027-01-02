package com.Hrshd1eux.filemanager.feature.vault

import android.os.Environment
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Deselect
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import com.Hrshd1eux.filemanager.R
import com.Hrshd1eux.filemanager.core.designsystem.SelectionHaptics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.Hrshd1eux.filemanager.core.designsystem.AdaptiveButtonRow
import com.Hrshd1eux.filemanager.core.designsystem.FolderYellow
import com.Hrshd1eux.filemanager.core.designsystem.VaultEmerald
import com.Hrshd1eux.filemanager.core.storage.provider.LocalFileSystemProvider
import com.Hrshd1eux.filemanager.core.storage.util.FileFormatter
import com.Hrshd1eux.filemanager.core.vault.model.VaultFileEntry
import com.Hrshd1eux.filemanager.core.vault.model.VaultUiState
import com.Hrshd1eux.filemanager.feature.archive.components.ArchiveAddItemsDialog
import com.Hrshd1eux.filemanager.feature.browser.components.DestinationPickerDialog
import com.Hrshd1eux.filemanager.feature.browser.components.OperationProgressDialog
import com.Hrshd1eux.filemanager.feature.vault.components.CreateVaultSetup
import android.app.Activity
import androidx.compose.ui.platform.LocalContext
import com.Hrshd1eux.filemanager.core.lock.biometric.BiometricAuthCoordinator
import com.Hrshd1eux.filemanager.core.lock.model.BiometricCapabilityStatus
import com.Hrshd1eux.filemanager.feature.vault.components.ChangeVaultPasswordDialog
import com.Hrshd1eux.filemanager.feature.vault.components.DeleteVaultConfirmationDialog
import com.Hrshd1eux.filemanager.feature.vault.components.UnlockVaultView
import com.Hrshd1eux.filemanager.feature.vault.components.VaultLockSettingsDialog
import com.Hrshd1eux.filemanager.feature.vault.components.VaultMoveDialog
import com.Hrshd1eux.filemanager.feature.vault.components.VaultPreviewDialog
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultScreen(
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: VaultViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val lockSettings by viewModel.lockSettings.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val localProvider = remember { LocalFileSystemProvider() }

    val context = LocalContext.current
    val activity = context as? Activity
    val biometricCoordinator = remember { BiometricAuthCoordinator(context) }
    val isBiometricReady = remember { biometricCoordinator.checkBiometricCapability() == BiometricCapabilityStatus.READY }

    var showImportPicker by remember { mutableStateOf(false) }
    var showAddOptionsDialog by remember { mutableStateOf(false) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var showLockSettingsDialog by remember { mutableStateOf(false) }
    var showChangePasswordDialog by remember { mutableStateOf(false) }
    var showDeleteVaultDialog by remember { mutableStateOf(false) }
    var entryToRename by remember { mutableStateOf<VaultFileEntry?>(null) }
    var entryToMove by remember { mutableStateOf<VaultFileEntry?>(null) }
    var showBatchMoveDialog by remember { mutableStateOf(false) }
    var entryToDelete by remember { mutableStateOf<VaultFileEntry?>(null) }
    var showBatchDeleteDialog by remember { mutableStateOf(false) }
    var entryToExport by remember { mutableStateOf<VaultFileEntry?>(null) }
    var showBatchExportPicker by remember { mutableStateOf(false) }
    var previewEntry by remember { mutableStateOf<VaultFileEntry?>(null) }
    var showSelectionOverflowMenu by remember { mutableStateOf(false) }
    var showStandardOverflowMenu by remember { mutableStateOf(false) }
    var showBatchPropertiesDialog by remember { mutableStateOf(false) }

    val isUnlocked = uiState is VaultUiState.Unlocked
    val unlockedState = uiState as? VaultUiState.Unlocked
    val isSelectionMode = (unlockedState?.selectedIds?.size ?: 0) > 0

    val systemPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            viewModel.importUris(context, uris)
        }
    }

    BackHandler {
        if (isSelectionMode) {
            viewModel.clearSelection()
        } else if (unlockedState?.isSearching == true) {
            viewModel.toggleSearch(false)
        } else if (unlockedState != null && unlockedState.currentVirtualPath.isNotEmpty()) {
            viewModel.navigateUp()
        } else {
            onNavigateBack()
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.userMessage.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    // Security Enforcement: Wipe all transient UI entry references and dialogs on lock
    LaunchedEffect(isUnlocked) {
        if (!isUnlocked) {
            previewEntry = null
            entryToRename = null
            entryToMove = null
            entryToDelete = null
            entryToExport = null
            showImportPicker = false
            showAddOptionsDialog = false
            showCreateFolderDialog = false
            showLockSettingsDialog = false
            showBatchMoveDialog = false
            showBatchDeleteDialog = false
            showBatchExportPicker = false
            showSelectionOverflowMenu = false
            showBatchPropertiesDialog = false
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (isSelectionMode && unlockedState != null) {
                val visibleCount = if (unlockedState.isSearching && unlockedState.searchQuery.isNotBlank()) {
                    unlockedState.searchResults.size
                } else {
                    unlockedState.currentEntries.size
                }
                val allSelected = visibleCount > 0 && unlockedState.selectedIds.size >= visibleCount

                TopAppBar(
                    title = {
                        Text(
                            text = "${unlockedState.selectedIds.size} selected",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = { viewModel.clearSelection() }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear Selection")
                        }
                    },
                    actions = {
                        IconButton(onClick = { viewModel.selectAll() }) {
                            Icon(
                                imageVector = if (allSelected) Icons.Default.Deselect else Icons.Default.SelectAll,
                                contentDescription = if (allSelected) "Deselect All" else "Select All"
                            )
                        }
                        IconButton(onClick = { showBatchExportPicker = true }) {
                            Icon(Icons.Default.FileDownload, contentDescription = "Export Selected")
                        }
                        IconButton(onClick = { showBatchDeleteDialog = true }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete Selected", tint = MaterialTheme.colorScheme.error)
                        }
                        Box {
                            IconButton(onClick = { showSelectionOverflowMenu = !showSelectionOverflowMenu }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "More Options")
                            }
                            DropdownMenu(
                                expanded = showSelectionOverflowMenu,
                                onDismissRequest = { showSelectionOverflowMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Move Selected") },
                                    leadingIcon = {
                                        Icon(Icons.AutoMirrored.Filled.DriveFileMove, contentDescription = null, tint = VaultEmerald)
                                    },
                                    onClick = {
                                        showSelectionOverflowMenu = false
                                        showBatchMoveDialog = true
                                    }
                                )
                                if (unlockedState.selectedIds.size == 1) {
                                    val singleEntryId = unlockedState.selectedIds.first()
                                    val targetEntry = unlockedState.currentEntries.find { it.id == singleEntryId }
                                        ?: unlockedState.searchResults.find { it.id == singleEntryId }
                                    if (targetEntry != null) {
                                        DropdownMenuItem(
                                            text = { Text("Rename") },
                                            leadingIcon = {
                                                Icon(Icons.Default.Edit, contentDescription = null)
                                            },
                                            onClick = {
                                                showSelectionOverflowMenu = false
                                                entryToRename = targetEntry
                                            }
                                        )
                                    }
                                }
                                DropdownMenuItem(
                                    text = { Text("Properties") },
                                    leadingIcon = {
                                        Icon(Icons.Default.Info, contentDescription = null)
                                    },
                                    onClick = {
                                        showSelectionOverflowMenu = false
                                        showBatchPropertiesDialog = true
                                    }
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        titleContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            } else if (unlockedState?.isSearching == true) {
                TopAppBar(
                    title = {
                        OutlinedTextField(
                            value = unlockedState.searchQuery,
                            onValueChange = { viewModel.onSearchQueryChange(it) },
                            placeholder = {
                                Text(
                                    text = "Search vault files...",
                                    style = MaterialTheme.typography.bodyLarge
                                )
                            },
                            trailingIcon = {
                                if (unlockedState.searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { viewModel.clearSearch() }) {
                                        Icon(Icons.Default.Close, contentDescription = "Clear search")
                                    }
                                }
                            },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Color.Transparent,
                                unfocusedBorderColor = Color.Transparent,
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = { viewModel.toggleSearch(false) }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Exit Search"
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        titleContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            } else {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = VaultEmerald,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Private Vault",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = {
                            if (unlockedState != null && unlockedState.currentVirtualPath.isNotEmpty()) {
                                viewModel.navigateUp()
                            } else {
                                onNavigateBack()
                            }
                        }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.action_back)
                            )
                        }
                    },
                    actions = {
                        if (isUnlocked) {
                            val isWideScreen = LocalConfiguration.current.screenWidthDp >= 600
                            IconButton(onClick = { viewModel.toggleSearch(true) }) {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = "Search Vault",
                                    tint = VaultEmerald
                                )
                            }
                            if (isWideScreen) {
                                IconButton(onClick = { showCreateFolderDialog = true }) {
                                    Icon(
                                        imageVector = Icons.Default.CreateNewFolder,
                                        contentDescription = "New Folder",
                                        tint = VaultEmerald
                                    )
                                }
                                IconButton(onClick = { showLockSettingsDialog = true }) {
                                    Icon(
                                        imageVector = Icons.Default.Settings,
                                        contentDescription = "Vault Settings",
                                        tint = VaultEmerald
                                    )
                                }
                                IconButton(onClick = { viewModel.lockVault() }) {
                                    Icon(
                                        imageVector = Icons.Default.Lock,
                                        contentDescription = "Lock Vault",
                                        tint = VaultEmerald
                                    )
                                }
                            } else {
                                Box {
                                    IconButton(onClick = { showStandardOverflowMenu = true }) {
                                        Icon(
                                            imageVector = Icons.Default.MoreVert,
                                            contentDescription = "More Options",
                                            tint = VaultEmerald
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = showStandardOverflowMenu,
                                        onDismissRequest = { showStandardOverflowMenu = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("New Folder") },
                                            leadingIcon = {
                                                Icon(Icons.Default.CreateNewFolder, contentDescription = null, tint = VaultEmerald)
                                            },
                                            onClick = {
                                                showStandardOverflowMenu = false
                                                showCreateFolderDialog = true
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Vault Settings") },
                                            leadingIcon = {
                                                Icon(Icons.Default.Settings, contentDescription = null, tint = VaultEmerald)
                                            },
                                            onClick = {
                                                showStandardOverflowMenu = false
                                                showLockSettingsDialog = true
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Lock Vault") },
                                            leadingIcon = {
                                                Icon(Icons.Default.Lock, contentDescription = null, tint = VaultEmerald)
                                            },
                                            onClick = {
                                                showStandardOverflowMenu = false
                                                viewModel.lockVault()
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground
                    )
                )
            }
        },
        floatingActionButton = {
            if (isUnlocked && !isSelectionMode && unlockedState?.isSearching != true) {
                FloatingActionButton(
                    onClick = { showAddOptionsDialog = true },
                    containerColor = VaultEmerald,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    Icon(imageVector = Icons.Default.Add, contentDescription = "Add to Vault")
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (val state = uiState) {
                is VaultUiState.Loading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = VaultEmerald)
                    }
                }
                is VaultUiState.Unconfigured -> {
                    CreateVaultSetup(
                        onCreateVault = { password ->
                            viewModel.createVault(password)
                        }
                    )
                }
                is VaultUiState.Locked -> {
                    UnlockVaultView(
                        onUnlock = { password ->
                            viewModel.unlockVault(password)
                        },
                        onUnlockWithBiometrics = if (lockSettings.isBiometricEnabled && isBiometricReady && viewModel.vaultLockManager.hasBiometricPassword()) {
                            {
                                if (activity != null) {
                                    biometricCoordinator.authenticate(
                                        activity = activity,
                                        title = "Unlock Private Vault",
                                        subtitle = "Verify biometrics to access encrypted vault",
                                        onSuccess = { viewModel.unlockWithBiometrics() },
                                        onError = { /* fallback to password */ }
                                    )
                                } else {
                                    viewModel.unlockWithBiometrics()
                                }
                            }
                        } else null,
                        onDeleteVault = { showDeleteVaultDialog = true },
                        isBiometricAvailable = lockSettings.isBiometricEnabled && isBiometricReady && viewModel.vaultLockManager.hasBiometricPassword(),
                        errorMessage = state.error
                    )
                }
                is VaultUiState.Unlocked -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        if (state.isSearching && state.searchQuery.isNotBlank()) {
                            if (state.searchResults.isEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(32.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(
                                            imageVector = Icons.Default.SearchOff,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                                            modifier = Modifier.size(64.dp)
                                        )
                                        Spacer(modifier = Modifier.height(16.dp))
                                        Text(
                                            text = "No matching files in Vault",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = "No vault files match \"${state.searchQuery}\". Try searching by partial name, folder, or extension.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center
                                        )
                                        Spacer(modifier = Modifier.height(16.dp))
                                        Button(
                                            onClick = { viewModel.clearSearch() },
                                            colors = ButtonDefaults.buttonColors(containerColor = VaultEmerald)
                                        ) {
                                            Text("Clear Search")
                                        }
                                    }
                                }
                            } else {
                                LazyColumn(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    item {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = "${state.searchResults.size} results for \"${state.searchQuery}\"",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = VaultEmerald,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Spacer(modifier = Modifier.height(2.dp))
                                    }

                                    items(state.searchResults, key = { it.id }) { entry ->
                                        val isSelected = state.selectedIds.contains(entry.id)
                                        VaultEntryRow(
                                            entry = entry,
                                            isSelected = isSelected,
                                            isSelectionMode = isSelectionMode,
                                            showPath = true,
                                            onItemClick = {
                                                if (isSelectionMode) {
                                                    viewModel.toggleSelection(entry.id)
                                                } else if (entry.isDirectory) {
                                                    viewModel.navigateInto(entry)
                                                } else {
                                                    previewEntry = entry
                                                }
                                            },
                                            onItemLongClick = {
                                                viewModel.toggleSelection(entry.id)
                                            },
                                            onPreview = { previewEntry = entry },
                                            onExport = { entryToExport = entry },
                                            onMove = { entryToMove = entry },
                                            onRename = { entryToRename = entry },
                                            onDelete = { entryToDelete = entry }
                                        )
                                    }

                                    item {
                                        Spacer(modifier = Modifier.height(80.dp))
                                    }
                                }
                            }
                        } else {
                            // Virtual Breadcrumbs
                            VaultBreadcrumbsBar(
                                currentPath = state.currentVirtualPath,
                                onNavigateToRoot = { viewModel.navigateToBreadcrumb(-1) },
                                onNavigateToSegment = { index -> viewModel.navigateToBreadcrumb(index) }
                            )

                            if (state.currentEntries.isEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(32.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(
                                            imageVector = Icons.Default.FolderOpen,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                                            modifier = Modifier.size(64.dp)
                                        )
                                        Spacer(modifier = Modifier.height(16.dp))
                                        Text(
                                            text = if (state.currentVirtualPath.isEmpty()) "Private Vault is Empty" else "This folder is empty",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = "Add files directly to keep them encrypted and private.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center
                                        )
                                        Spacer(modifier = Modifier.height(20.dp))
                                        AdaptiveButtonRow(
                                            primaryButton = {
                                                Button(
                                                    onClick = { showAddOptionsDialog = true },
                                                    colors = ButtonDefaults.buttonColors(containerColor = VaultEmerald),
                                                    shape = RoundedCornerShape(8.dp),
                                                    modifier = Modifier.heightIn(min = 44.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.Add,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Text("Add Files", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                            },
                                            secondaryButton = {
                                                OutlinedButton(
                                                    onClick = { showCreateFolderDialog = true },
                                                    shape = RoundedCornerShape(8.dp),
                                                    modifier = Modifier.heightIn(min = 44.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.CreateNewFolder,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Text("New Folder", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                            }
                                        )
                                    }
                                }
                            } else {
                                LazyColumn(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    item {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = "${state.currentEntries.size} items in folder (${FileFormatter.formatFileSize(state.totalSize)} total in Vault)",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Spacer(modifier = Modifier.height(2.dp))
                                    }

                                    items(state.currentEntries, key = { it.id }) { entry ->
                                        val isSelected = state.selectedIds.contains(entry.id)
                                        VaultEntryRow(
                                            entry = entry,
                                            isSelected = isSelected,
                                            isSelectionMode = isSelectionMode,
                                            onItemClick = {
                                                if (isSelectionMode) {
                                                    viewModel.toggleSelection(entry.id)
                                                } else if (entry.isDirectory) {
                                                    viewModel.navigateInto(entry)
                                                } else {
                                                    previewEntry = entry
                                                }
                                            },
                                            onItemLongClick = {
                                                viewModel.toggleSelection(entry.id)
                                            },
                                            onPreview = { previewEntry = entry },
                                            onExport = { entryToExport = entry },
                                            onMove = { entryToMove = entry },
                                            onRename = { entryToRename = entry },
                                            onDelete = { entryToDelete = entry }
                                        )
                                    }

                                    item {
                                        Spacer(modifier = Modifier.height(80.dp))
                                    }
                                }
                            }
                        }
                    }

                    // Active Progress Dialog
                    state.activeProgress?.let { progress ->
                        OperationProgressDialog(
                            title = "Vault Operation",
                            progress = progress,
                            onCancel = {}
                        )
                    }
                }
            }
        }
    }

    // In-Memory Secure Preview Dialog
    previewEntry?.let { entry ->
        VaultPreviewDialog(
            entry = entry,
            vaultManager = viewModel.vaultManager,
            onExport = {
                val target = entry
                previewEntry = null
                entryToExport = target
            },
            onDismiss = { previewEntry = null }
        )
    }

    // Add to Private Vault Options Dialog
    if (showAddOptionsDialog) {
        AlertDialog(
            onDismissRequest = { showAddOptionsDialog = false },
            title = {
                Text(
                    text = "Add to Private Vault",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        onClick = {
                            showAddOptionsDialog = false
                            systemPickerLauncher.launch(arrayOf("*/*"))
                        },
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .background(VaultEmerald.copy(alpha = 0.12f), RoundedCornerShape(8.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.InsertDriveFile,
                                    contentDescription = null,
                                    tint = VaultEmerald,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Select Files (System Picker)",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Pick documents, photos, or downloads",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Surface(
                        onClick = {
                            showAddOptionsDialog = false
                            showImportPicker = true
                        },
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f), RoundedCornerShape(8.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Folder,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Browse Device Storage",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Browse folders and select multiple items",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Surface(
                        onClick = {
                            showAddOptionsDialog = false
                            showCreateFolderDialog = true
                        },
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .background(FolderYellow.copy(alpha = 0.2f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CreateNewFolder,
                                    contentDescription = null,
                                    tint = FolderYellow
                                )
                            }
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Create New Folder",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Organize files into encrypted folders",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showAddOptionsDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Import Items Source Picker Dialog
    if (showImportPicker) {
        ArchiveAddItemsDialog(
            storageProvider = localProvider,
            onItemsSelected = { sourceFiles ->
                showImportPicker = false
                viewModel.importFiles(sourceFiles)
            },
            onDismiss = { showImportPicker = false }
        )
    }

    // Create Virtual Folder Dialog
    if (showCreateFolderDialog) {
        var folderName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateFolderDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .widthIn(max = 560.dp),
            title = { Text("New Folder in Vault") },
            text = {
                OutlinedTextField(
                    value = folderName,
                    onValueChange = { folderName = it },
                    label = { Text("Folder Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val name = folderName.trim()
                        if (name.isNotEmpty()) {
                            showCreateFolderDialog = false
                            viewModel.createFolder(name)
                        }
                    }
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateFolderDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Rename Dialog
    entryToRename?.let { entry ->
        var newName by remember { mutableStateOf(entry.originalName) }
        AlertDialog(
            onDismissRequest = { entryToRename = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .widthIn(max = 560.dp),
            title = { Text("Rename in Vault") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val name = newName.trim()
                        if (name.isNotEmpty() && name != entry.originalName) {
                            entryToRename = null
                            viewModel.renameEntry(entry.id, name)
                        } else {
                            entryToRename = null
                        }
                    }
                ) {
                    Text("Rename")
                }
            },
            dismissButton = {
                TextButton(onClick = { entryToRename = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Move Single Entry Dialog
    entryToMove?.let { entry ->
        VaultMoveDialog(
            vaultManager = viewModel.vaultManager,
            count = 1,
            onConfirmMove = { targetPath ->
                entryToMove = null
                viewModel.moveEntry(entry.id, targetPath)
            },
            onDismiss = { entryToMove = null }
        )
    }

    // Batch Move Dialog
    if (showBatchMoveDialog && unlockedState != null) {
        VaultMoveDialog(
            vaultManager = viewModel.vaultManager,
            count = unlockedState.selectedIds.size,
            onConfirmMove = { targetPath ->
                showBatchMoveDialog = false
                viewModel.moveSelected(targetPath)
            },
            onDismiss = { showBatchMoveDialog = false }
        )
    }

    // Single Delete Confirmation Dialog
    entryToDelete?.let { entry ->
        AlertDialog(
            onDismissRequest = { entryToDelete = null },
            title = { Text("Delete permanently?") },
            text = {
                Text(
                    text = "Are you sure you want to permanently delete '${entry.originalName}'? The encrypted data will be wiped immediately."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        entryToDelete = null
                        viewModel.deleteEntry(entry)
                    }
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { entryToDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Batch Delete Confirmation Dialog
    if (showBatchDeleteDialog && unlockedState != null) {
        val count = unlockedState.selectedIds.size
        AlertDialog(
            onDismissRequest = { showBatchDeleteDialog = false },
            title = { Text("Delete $count items?") },
            text = {
                Text("Are you sure you want to permanently delete these $count items from the encrypted vault?")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showBatchDeleteDialog = false
                        viewModel.deleteSelected()
                    }
                ) {
                    Text("Delete All", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchDeleteDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Batch Properties Dialog
    if (showBatchPropertiesDialog && unlockedState != null) {
        val selectedEntries = (unlockedState.currentEntries + unlockedState.searchResults)
            .distinctBy { it.id }
            .filter { unlockedState.selectedIds.contains(it.id) }
        val totalSelectedSize = selectedEntries.sumOf { it.size }
        val folderCount = selectedEntries.count { it.isDirectory }
        val fileCount = selectedEntries.count { !it.isDirectory }

        AlertDialog(
            onDismissRequest = { showBatchPropertiesDialog = false },
            title = {
                Text(
                    if (selectedEntries.size == 1) "File Properties" else "Selected Items Properties",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (selectedEntries.size == 1) {
                        val entry = selectedEntries.first()
                        val path = if (entry.parentVirtualPath.isEmpty()) entry.originalName else "${entry.parentVirtualPath}/${entry.originalName}"
                        Text("Name: ${entry.originalName}", fontWeight = FontWeight.SemiBold)
                        Text("Type: ${if (entry.isDirectory) "Encrypted Folder" else "Encrypted File"}")
                        Text("Size: ${FileFormatter.formatFileSize(entry.size)}")
                        Text("Path: $path")
                    } else {
                        Text("Selected Items: ${selectedEntries.size}", fontWeight = FontWeight.SemiBold)
                        if (folderCount > 0) Text("Folders: $folderCount")
                        if (fileCount > 0) Text("Files: $fileCount")
                        Text("Total Size: ${FileFormatter.formatFileSize(totalSelectedSize)}")
                        Text("Location: Encrypted Vault")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showBatchPropertiesDialog = false }) {
                    Text("OK")
                }
            }
        )
    }

    // Export Single Entry Dialog
    entryToExport?.let { entry ->
        val defaultDownloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        DestinationPickerDialog(
            storageProvider = localProvider,
            title = "Export '${entry.originalName}' to...",
            confirmButtonText = "Export Here",
            onDestinationSelected = { destNode, _ ->
                entryToExport = null
                viewModel.exportSingle(entry, File(destNode.path))
            },
            onDismiss = { entryToExport = null }
        )
    }

    // Batch Export Dialog
    if (showBatchExportPicker && unlockedState != null) {
        val count = unlockedState.selectedIds.size
        DestinationPickerDialog(
            storageProvider = localProvider,
            title = "Export $count items to...",
            confirmButtonText = "Export Here",
            onDestinationSelected = { destNode, _ ->
                showBatchExportPicker = false
                viewModel.exportSelected(File(destNode.path))
            },
            onDismiss = { showBatchExportPicker = false }
        )
    }

    // Vault Lock Settings Dialog
    if (showLockSettingsDialog) {
        VaultLockSettingsDialog(
            currentSettings = lockSettings,
            isBiometricSupported = isBiometricReady,
            onSaveSettings = { newSettings ->
                viewModel.updateLockSettings(newSettings)
            },
            onManualLock = {
                viewModel.lockVault()
            },
            onChangePassword = {
                showChangePasswordDialog = true
            },
            onDeleteVault = {
                showDeleteVaultDialog = true
            },
            onDismiss = { showLockSettingsDialog = false }
        )
    }

    if (showChangePasswordDialog) {
        ChangeVaultPasswordDialog(
            onConfirm = { oldPassword, newPassword ->
                viewModel.changePassword(oldPassword, newPassword)
            },
            onDismiss = { showChangePasswordDialog = false }
        )
    }

    if (showDeleteVaultDialog) {
        DeleteVaultConfirmationDialog(
            onConfirmDelete = {
                viewModel.deleteVault()
            },
            onDismiss = { showDeleteVaultDialog = false }
        )
    }
}

@Composable
private fun VaultBreadcrumbsBar(
    currentPath: String,
    onNavigateToRoot: () -> Unit,
    onNavigateToSegment: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val segments = remember(currentPath) { currentPath.split("/").filter { it.isNotEmpty() } }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = if (segments.isEmpty()) VaultEmerald.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
            onClick = onNavigateToRoot
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = VaultEmerald,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Vault Root",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (segments.isEmpty()) FontWeight.Bold else FontWeight.Normal,
                    color = if (segments.isEmpty()) VaultEmerald else MaterialTheme.colorScheme.onSurface
                )
            }
        }

        segments.forEachIndexed { index, segment ->
            Text(
                text = " / ",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val isLast = index == segments.size - 1
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (isLast) VaultEmerald.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                onClick = { onNavigateToSegment(index) }
            ) {
                Text(
                    text = segment,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isLast) FontWeight.Bold else FontWeight.Normal,
                    color = if (isLast) VaultEmerald else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VaultEntryRow(
    entry: VaultFileEntry,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    showPath: Boolean = false,
    onItemClick: () -> Unit,
    onItemLongClick: () -> Unit,
    onPreview: () -> Unit,
    onExport: () -> Unit,
    onMove: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showMenu by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val view = LocalView.current

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        },
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = {
                        if (isSelectionMode) {
                            SelectionHaptics.playSelectionFeedback(context, view)
                        }
                        onItemClick()
                    },
                    onLongClick = {
                        SelectionHaptics.playLongPressFeedback(context, view)
                        onItemLongClick()
                    }
                )
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isSelectionMode) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = {
                        SelectionHaptics.playSelectionFeedback(context, view)
                        onItemClick()
                    }
                )
                Spacer(modifier = Modifier.width(6.dp))
            }

            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (entry.isDirectory) FolderYellow.copy(alpha = 0.15f) else VaultEmerald.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (entry.isDirectory) Icons.Default.Folder else Icons.AutoMirrored.Filled.InsertDriveFile,
                    contentDescription = null,
                    tint = if (entry.isDirectory) FolderYellow else VaultEmerald,
                    modifier = Modifier.size(24.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.originalName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (showPath && entry.parentVirtualPath.isNotEmpty()) {
                    Text(
                        text = "📁 /${entry.parentVirtualPath}",
                        style = MaterialTheme.typography.labelSmall,
                        color = VaultEmerald,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (entry.isDirectory) {
                        Text(
                            text = "Encrypted Folder",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Text(
                            text = FileFormatter.formatFileSize(entry.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Text(
                            text = " • AES-256",
                            style = MaterialTheme.typography.bodySmall,
                            color = VaultEmerald,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            Box {
                IconButton(onClick = { showMenu = true }) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "Options"
                    )
                }

                DropdownMenu(
                    expanded = showMenu,
                    onDismissRequest = { showMenu = false }
                ) {
                    if (!entry.isDirectory) {
                        DropdownMenuItem(
                            text = { Text("Preview in memory") },
                            leadingIcon = {
                                Icon(Icons.Default.Visibility, contentDescription = null, tint = VaultEmerald)
                            },
                            onClick = {
                                showMenu = false
                                onPreview()
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Export to Storage") },
                        leadingIcon = {
                            Icon(Icons.Default.FileDownload, contentDescription = null)
                        },
                        onClick = {
                            showMenu = false
                            onExport()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Move to...") },
                        leadingIcon = {
                            Icon(Icons.AutoMirrored.Filled.DriveFileMove, contentDescription = null)
                        },
                        onClick = {
                            showMenu = false
                            onMove()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Rename") },
                        leadingIcon = {
                            Icon(Icons.Default.Edit, contentDescription = null)
                        },
                        onClick = {
                            showMenu = false
                            onRename()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Delete permanently", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                        },
                        onClick = {
                            showMenu = false
                            onDelete()
                        }
                    )
                }
            }
        }
    }
}
