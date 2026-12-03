package com.Hrshd1eux.filemanager.feature.picker

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Deselect
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.Hrshd1eux.filemanager.R
import com.Hrshd1eux.filemanager.core.designsystem.ArcaTheme
import com.Hrshd1eux.filemanager.core.designsystem.FolderYellow
import com.Hrshd1eux.filemanager.core.display.preferences.DisplayPreferencesRepository
import com.Hrshd1eux.filemanager.core.intent.FilePickerSupport
import com.Hrshd1eux.filemanager.core.lock.manager.AppLockManager
import com.Hrshd1eux.filemanager.core.recents.repository.RecentsRepository
import com.Hrshd1eux.filemanager.core.search.model.CategoryFilter
import com.Hrshd1eux.filemanager.core.settings.locale.AppLocaleManager
import com.Hrshd1eux.filemanager.core.settings.preferences.AppSettingsRepository
import com.Hrshd1eux.filemanager.core.storage.model.StorageNode
import com.Hrshd1eux.filemanager.core.storage.provider.LocalFileSystemProvider
import com.Hrshd1eux.filemanager.core.storage.util.FileFormatter
import com.Hrshd1eux.filemanager.core.storage.util.toStorageNode
import com.Hrshd1eux.filemanager.core.storage.volume.PhysicalVolume
import com.Hrshd1eux.filemanager.core.storage.volume.StorageVolumeResolver
import com.Hrshd1eux.filemanager.core.thumbnail.FileThumbnailView
import com.Hrshd1eux.filemanager.feature.category.CategoryRepository
import com.Hrshd1eux.filemanager.feature.lock.ui.AppLockOverlay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private enum class PickerSourceTab {
    BROWSE,
    RECENT,
    IMAGES,
    DOWNLOADS,
    DOCUMENTS
}

/**
 * Handles system ACTION_GET_CONTENT file pick requests so ARCA appears directly
 * alongside "Files" in Android chooser sheets (e.g., Chrome file uploads).
 */
class FilePickerActivity : ComponentActivity() {

    companion object {
        const val EXTRA_INTERNAL_MULTI_PICK = "com.Hrshd1eux.filemanager.EXTRA_INTERNAL_MULTI_PICK"
        const val EXTRA_SELECTED_PATHS = "com.Hrshd1eux.filemanager.EXTRA_SELECTED_PATHS"

        fun createInternalMultiPickIntent(context: Context): Intent {
            return Intent(context, FilePickerActivity::class.java).apply {
                putExtra(EXTRA_INTERNAL_MULTI_PICK, true)
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            }
        }
    }

    override fun attachBaseContext(newBase: Context) {
        val lang = AppLocaleManager.getCurrentLanguageTag(newBase)
        val wrapped = AppLocaleManager.applyLocaleContext(newBase, lang)
        super.attachBaseContext(wrapped)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val isInternalMultiPick = callingActivity?.packageName == packageName &&
            intent?.getBooleanExtra(EXTRA_INTERNAL_MULTI_PICK, false) == true
        val allowMultiple = isInternalMultiPick ||
            intent?.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false) == true
        val acceptedMimeTypes = if (isInternalMultiPick) {
            listOf("*/*")
        } else {
            FilePickerSupport.parseAcceptedMimeTypes(
                primaryType = intent?.type,
                extraMimeTypes = intent?.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)
            )
        }

        setContent {
            val appSettings = remember { AppSettingsRepository.getInstance(applicationContext) }
            val displayPrefs = remember { DisplayPreferencesRepository(applicationContext) }
            val appLockManager = remember { AppLockManager.getInstance(applicationContext) }
            val themeMode by appSettings.themeMode.collectAsStateWithLifecycle()
            val showHiddenFiles by displayPrefs.showHiddenFiles.collectAsStateWithLifecycle()
            val isAppLocked by appLockManager.isAppLocked.collectAsStateWithLifecycle()
            val appLockSettings by appLockManager.settings.collectAsStateWithLifecycle()

            LaunchedEffect(Unit) {
                appLockManager.onAppForegrounded()
            }

            ArcaTheme(themeMode = themeMode) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    if (isAppLocked) {
                        AppLockOverlay(
                            appLockManager = appLockManager,
                            settings = appLockSettings
                        )
                    } else {
                        FilePickerScreen(
                            allowMultiple = allowMultiple,
                            allowFolderSelection = isInternalMultiPick,
                            acceptedMimeTypes = acceptedMimeTypes,
                            showHiddenFiles = showHiddenFiles,
                            onCancel = {
                                setResult(Activity.RESULT_CANCELED)
                                finish()
                            },
                            onConfirmSelection = { selectedFiles ->
                                if (isInternalMultiPick) {
                                    val paths = ArrayList(selectedFiles.map { it.path })
                                    if (paths.isNotEmpty()) {
                                        val resultIntent = Intent().putStringArrayListExtra(EXTRA_SELECTED_PATHS, paths)
                                        setResult(Activity.RESULT_OK, resultIntent)
                                    } else {
                                        setResult(Activity.RESULT_CANCELED)
                                    }
                                    finish()
                                } else {
                                    val uris = mutableListOf<Uri>()
                                    for (node in selectedFiles) {
                                        val uri = FilePickerSupport.resolvePickedFileUri(this@FilePickerActivity, File(node.path))
                                        if (uri != null) {
                                            uris.add(uri)
                                        }
                                    }
                                    val resultIntent = FilePickerSupport.buildPickerResultIntent(uris, allowMultiple)
                                    if (resultIntent != null) {
                                        setResult(Activity.RESULT_OK, resultIntent)
                                    } else {
                                        setResult(Activity.RESULT_CANCELED)
                                    }
                                    finish()
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilePickerScreen(
    allowMultiple: Boolean,
    allowFolderSelection: Boolean = false,
    acceptedMimeTypes: List<String>,
    showHiddenFiles: Boolean,
    onCancel: () -> Unit,
    onConfirmSelection: (List<StorageNode>) -> Unit
) {
    val context = LocalContext.current
    val categoryRepository = remember { CategoryRepository() }

    var activeTab by remember { mutableStateOf(PickerSourceTab.BROWSE) }
    var volumes by remember { mutableStateOf<List<PhysicalVolume>>(emptyList()) }
    var selectedVolume by remember { mutableStateOf<PhysicalVolume?>(null) }
    var currentPath by remember { mutableStateOf("") }
    var items by remember { mutableStateOf<List<StorageNode>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var searchVisible by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var ignoreMimeFilter by remember { mutableStateOf(false) }

    val selectedNodes = remember { mutableStateListOf<StorageNode>() }

    val hasRestrictiveFilter = remember(acceptedMimeTypes) {
        acceptedMimeTypes.isNotEmpty() && acceptedMimeTypes.none { it == "*/*" || it == "*" }
    }

    LaunchedEffect(Unit) {
        val resolved = StorageVolumeResolver.resolveVolumes(context).filter { it.isAvailable }
        volumes = resolved
        val primary = resolved.firstOrNull { it.isPrimary } ?: resolved.firstOrNull()
        selectedVolume = primary
        currentPath = primary?.path ?: "/storage/emulated/0"
    }

    LaunchedEffect(activeTab, currentPath, showHiddenFiles) {
        if (activeTab == PickerSourceTab.BROWSE && currentPath.isBlank()) return@LaunchedEffect
        isLoading = true
        items = withContext(Dispatchers.IO) {
            when (activeTab) {
                PickerSourceTab.BROWSE -> {
                    LocalFileSystemProvider(File(currentPath)).listChildren(currentPath)
                        .getOrDefault(emptyList())
                        .filter { node ->
                            val file = File(node.path)
                            !FilePickerSupport.isPickerRestrictedPath(file) &&
                                (showHiddenFiles || !node.isHidden)
                        }
                        .sortedWith(compareBy<StorageNode> { !it.isDirectory }.thenBy { it.name.lowercase() })
                }
                PickerSourceTab.RECENT -> {
                    val recents = RecentsRepository.getInstance(context).recents.value
                    val resolved = recents.mapNotNull { recent ->
                        val file = File(recent.path)
                        if (file.exists() && file.isFile && !FilePickerSupport.isPickerRestrictedPath(file)) {
                            file.toStorageNode()
                        } else null
                    }
                    if (resolved.isNotEmpty()) {
                        resolved
                    } else {
                        runCatching { categoryRepository.getFilesForCategory(CategoryFilter.DOWNLOADS) }
                            .getOrDefault(emptyList())
                            .sortedByDescending { it.lastModified }
                    }
                }
                PickerSourceTab.IMAGES -> {
                    runCatching { categoryRepository.getFilesForCategory(CategoryFilter.IMAGES) }
                        .getOrDefault(emptyList())
                        .filter { !FilePickerSupport.isPickerRestrictedPath(File(it.path)) }
                        .sortedByDescending { it.lastModified }
                }
                PickerSourceTab.DOWNLOADS -> {
                    runCatching { categoryRepository.getFilesForCategory(CategoryFilter.DOWNLOADS) }
                        .getOrDefault(emptyList())
                        .filter { !FilePickerSupport.isPickerRestrictedPath(File(it.path)) }
                        .sortedByDescending { it.lastModified }
                }
                PickerSourceTab.DOCUMENTS -> {
                    runCatching { categoryRepository.getFilesForCategory(CategoryFilter.DOCUMENTS) }
                        .getOrDefault(emptyList())
                        .filter { !FilePickerSupport.isPickerRestrictedPath(File(it.path)) }
                        .sortedByDescending { it.lastModified }
                }
            }
        }
        isLoading = false
    }

    val volumeRootPath = selectedVolume?.path ?: "/storage/emulated/0"
    BackHandler {
        if (searchVisible) {
            searchVisible = false
            searchQuery = ""
        } else if (activeTab != PickerSourceTab.BROWSE) {
            activeTab = PickerSourceTab.BROWSE
        } else if (currentPath != volumeRootPath) {
            val parent = File(currentPath).parentFile
            if (parent != null && parent.absolutePath.startsWith(volumeRootPath)) {
                currentPath = parent.absolutePath
            } else {
                currentPath = volumeRootPath
            }
        } else {
            onCancel()
        }
    }

    val visibleItems = remember(items, searchQuery, acceptedMimeTypes, ignoreMimeFilter) {
        val q = searchQuery.trim().lowercase()
        items.filter { node ->
            if (q.isNotEmpty() && !node.name.lowercase().contains(q)) return@filter false
            if (node.isDirectory) return@filter true
            if (ignoreMimeFilter) return@filter true
            FilePickerSupport.matchesMimeFilter(node.name, node.mimeType, acceptedMimeTypes)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = if (allowMultiple) {
                                stringResource(R.string.picker_title_multiple)
                            } else {
                                stringResource(R.string.picker_title_single)
                            },
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val filterLabel = when {
                            allowFolderSelection && (!hasRestrictiveFilter || ignoreMimeFilter) ->
                                stringResource(R.string.picker_subtitle_folders_hint)
                            !hasRestrictiveFilter || ignoreMimeFilter ->
                                stringResource(R.string.picker_filter_all)
                            else ->
                                acceptedMimeTypes.joinToString(", ")
                        }
                        Text(
                            text = filterLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.action_cancel)
                        )
                    }
                },
                actions = {
                    if (allowMultiple) {
                        val selectableVisible = visibleItems.filter { allowFolderSelection || !it.isDirectory }
                        val allVisibleSelected = selectableVisible.isNotEmpty() &&
                            selectableVisible.all { candidate -> selectedNodes.any { it.path == candidate.path } }
                        IconButton(
                            enabled = selectableVisible.isNotEmpty(),
                            onClick = {
                                if (allVisibleSelected) {
                                    val visiblePaths = selectableVisible.map { it.path }.toSet()
                                    selectedNodes.removeAll { it.path in visiblePaths }
                                } else {
                                    val existingPaths = selectedNodes.map { it.path }.toSet()
                                    selectableVisible.filter { it.path !in existingPaths }.forEach { selectedNodes.add(it) }
                                }
                            }
                        ) {
                            Icon(
                                imageVector = if (allVisibleSelected) Icons.Default.Deselect else Icons.Default.SelectAll,
                                contentDescription = if (allVisibleSelected) {
                                    stringResource(R.string.action_deselect_all)
                                } else {
                                    stringResource(R.string.action_select_all)
                                }
                            )
                        }
                    }
                    if (hasRestrictiveFilter) {
                        FilterChip(
                            selected = ignoreMimeFilter,
                            onClick = { ignoreMimeFilter = !ignoreMimeFilter },
                            label = {
                                Text(
                                    text = stringResource(R.string.picker_show_all_types),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        )
                    }
                    IconButton(onClick = {
                        searchVisible = !searchVisible
                        if (!searchVisible) searchQuery = ""
                    }) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = stringResource(R.string.action_search)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground
                )
            )
        },
        bottomBar = {
            if (allowMultiple && selectedNodes.isNotEmpty()) {
                Surface(
                    tonalElevation = 3.dp,
                    shadowElevation = 6.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.picker_action_select_count, selectedNodes.size),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Button(onClick = { onConfirmSelection(selectedNodes.toList()) }) {
                            Text(
                                text = stringResource(R.string.action_done),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (searchVisible) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.action_search)) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_clear))
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }

            // Quick source chips
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    FilterChip(
                        selected = activeTab == PickerSourceTab.BROWSE,
                        onClick = { activeTab = PickerSourceTab.BROWSE },
                        leadingIcon = { Icon(Icons.Default.Folder, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text(stringResource(R.string.picker_tab_browse), maxLines = 1, softWrap = false) }
                    )
                }
                item {
                    FilterChip(
                        selected = activeTab == PickerSourceTab.RECENT,
                        onClick = { activeTab = PickerSourceTab.RECENT },
                        leadingIcon = { Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text(stringResource(R.string.nav_recent), maxLines = 1, softWrap = false) }
                    )
                }
                item {
                    FilterChip(
                        selected = activeTab == PickerSourceTab.IMAGES,
                        onClick = { activeTab = PickerSourceTab.IMAGES },
                        leadingIcon = { Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text(stringResource(R.string.category_images), maxLines = 1, softWrap = false) }
                    )
                }
                item {
                    FilterChip(
                        selected = activeTab == PickerSourceTab.DOWNLOADS,
                        onClick = { activeTab = PickerSourceTab.DOWNLOADS },
                        label = { Text(stringResource(R.string.category_downloads), maxLines = 1, softWrap = false) }
                    )
                }
                item {
                    FilterChip(
                        selected = activeTab == PickerSourceTab.DOCUMENTS,
                        onClick = { activeTab = PickerSourceTab.DOCUMENTS },
                        label = { Text(stringResource(R.string.category_documents), maxLines = 1, softWrap = false) }
                    )
                }
            }

            if (activeTab == PickerSourceTab.BROWSE) {
                if (volumes.size > 1) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(volumes, key = { it.id }) { vol ->
                            val isSelected = selectedVolume?.id == vol.id
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    selectedVolume = vol
                                    currentPath = vol.path
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (vol.isPrimary) Icons.Default.Storage else Icons.Default.SdStorage,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = { Text(vol.name, maxLines = 1, softWrap = false) }
                            )
                        }
                    }
                }

                PickerBreadcrumbBar(
                    rootPath = volumeRootPath,
                    rootName = selectedVolume?.name ?: "Internal Storage",
                    currentPath = currentPath,
                    onPathClick = { currentPath = it }
                )
            }

            if (isLoading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else if (visibleItems.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.picker_empty_folder),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(visibleItems, key = { it.path }) { node ->
                        val isSelected = selectedNodes.any { it.path == node.path }
                        val toggleSelection = {
                            if (isSelected) {
                                selectedNodes.removeAll { it.path == node.path }
                            } else {
                                selectedNodes.add(node)
                            }
                            Unit
                        }
                        PickerNodeRow(
                            node = node,
                            allowMultiple = allowMultiple,
                            allowFolderSelection = allowFolderSelection,
                            isSelected = isSelected,
                            onToggleSelect = toggleSelection,
                            onClick = {
                                if (node.isDirectory) {
                                    activeTab = PickerSourceTab.BROWSE
                                    currentPath = node.path
                                } else if (allowMultiple) {
                                    toggleSelection()
                                } else {
                                    onConfirmSelection(listOf(node))
                                }
                            }
                        )
                    }
                    item {
                        Spacer(modifier = Modifier.navigationBarsPadding())
                    }
                }
            }
        }
    }
}

@Composable
private fun PickerBreadcrumbBar(
    rootPath: String,
    rootName: String,
    currentPath: String,
    onPathClick: (String) -> Unit
) {
    val rel = if (currentPath.startsWith(rootPath)) {
        currentPath.removePrefix(rootPath).trimStart('/')
    } else {
        ""
    }
    val segments = if (rel.isEmpty()) emptyList() else rel.split('/').filter { it.isNotEmpty() }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            onClick = { onPathClick(rootPath) },
            shape = RoundedCornerShape(6.dp),
            color = if (segments.isEmpty()) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
        ) {
            Text(
                text = rootName,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (segments.isEmpty()) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
            )
        }

        var accum = rootPath.trimEnd('/')
        segments.forEachIndexed { idx, segment ->
            accum = "$accum/$segment"
            val targetPath = accum
            val isLast = idx == segments.lastIndex
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Surface(
                onClick = { onPathClick(targetPath) },
                shape = RoundedCornerShape(6.dp),
                color = if (isLast) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
            ) {
                Text(
                    text = segment,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (isLast) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }
    }
}

@Composable
private fun PickerNodeRow(
    node: StorageNode,
    allowMultiple: Boolean,
    allowFolderSelection: Boolean,
    isSelected: Boolean,
    onToggleSelect: () -> Unit,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            }
        ),
        border = if (isSelected) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
        } else null
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (node.isDirectory) {
                Icon(
                    imageVector = Icons.Default.Folder,
                    contentDescription = null,
                    tint = FolderYellow,
                    modifier = Modifier.size(34.dp)
                )
            } else {
                FileThumbnailView(
                    node = node,
                    modifier = Modifier.size(36.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = node.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val subtitle = if (node.isDirectory) {
                    stringResource(R.string.type_folder)
                } else {
                    FileFormatter.formatFileSize(node.size)
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.alpha(0.85f)
                )
            }

            if (allowMultiple && (!node.isDirectory || allowFolderSelection)) {
                Spacer(modifier = Modifier.width(8.dp))
                IconButton(
                    onClick = onToggleSelect,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = if (isSelected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                        contentDescription = null,
                        tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            if (node.isDirectory) {
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
