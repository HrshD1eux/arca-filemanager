package com.Hrshd1eux.filemanager.feature.category

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.Hrshd1eux.filemanager.core.display.model.SortDirection
import com.Hrshd1eux.filemanager.core.display.model.SortField
import com.Hrshd1eux.filemanager.core.display.model.SortOrder
import com.Hrshd1eux.filemanager.core.display.model.ViewMode
import com.Hrshd1eux.filemanager.core.operations.engine.FileOperationEngine
import com.Hrshd1eux.filemanager.core.operations.model.ConflictResolution
import com.Hrshd1eux.filemanager.core.operations.model.OperationProgress
import com.Hrshd1eux.filemanager.core.search.model.CategoryFilter
import com.Hrshd1eux.filemanager.core.storage.model.StorageNode
import com.Hrshd1eux.filemanager.core.trash.manager.TrashManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class CategoryViewModel @JvmOverloads constructor(
    private val repository: CategoryRepository = CategoryRepository(),
    private val operationEngine: FileOperationEngine = FileOperationEngine(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {

    private val _uiState = MutableStateFlow<CategoryUiState>(CategoryUiState.Loading)
    val uiState: StateFlow<CategoryUiState> = _uiState.asStateFlow()

    private val _category = MutableStateFlow(CategoryFilter.ALL)
    val category: StateFlow<CategoryFilter> = _category.asStateFlow()

    private val _sortOrder = MutableStateFlow(
        SortOrder(field = SortField.DATE, direction = SortDirection.DESCENDING, foldersFirst = false)
    )
    val sortOrder: StateFlow<SortOrder> = _sortOrder.asStateFlow()

    private val _viewMode = MutableStateFlow(ViewMode.LIST)
    val viewMode: StateFlow<ViewMode> = _viewMode.asStateFlow()

    private val _groupByDate = MutableStateFlow(true)
    val groupByDate: StateFlow<Boolean> = _groupByDate.asStateFlow()

    // Multi-selection state
    private val _selectedNodes = MutableStateFlow<Set<StorageNode>>(emptySet())
    val selectedNodes: StateFlow<Set<StorageNode>> = _selectedNodes.asStateFlow()

    val isSelectionMode: Boolean
        get() = _selectedNodes.value.isNotEmpty()

    // Background operation progress state
    private val _operationProgress = MutableStateFlow<OperationProgress?>(null)
    val operationProgress: StateFlow<OperationProgress?> = _operationProgress.asStateFlow()

    private val _isOperating = MutableStateFlow(false)
    val isOperating: StateFlow<Boolean> = _isOperating.asStateFlow()

    private val _testReport = MutableStateFlow<com.Hrshd1eux.filemanager.core.archive.model.ArchiveIntegrityReport?>(null)
    val testReport: StateFlow<com.Hrshd1eux.filemanager.core.archive.model.ArchiveIntegrityReport?> = _testReport.asStateFlow()

    private val _userMessage = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val userMessage: SharedFlow<String> = _userMessage.asSharedFlow()

    private var activeDeleteJob: Job? = null

    fun cancelActiveOperation() {
        activeDeleteJob?.cancel()
    }

    // In-place search state
    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private var rawItems: List<StorageNode> = emptyList()
    private var currentRootPath: String? = null
    private var isInitialized = false

    fun loadCategory(categoryName: String, rootPath: String? = null) {
        val cat = CategoryFilter.entries.firstOrNull {
            it.name.equals(categoryName, ignoreCase = true) || it.displayName.equals(categoryName, ignoreCase = true)
        } ?: CategoryFilter.ALL

        if (isInitialized && _category.value == cat && currentRootPath == rootPath) {
            // Already initialized for this category, preserve state
            return
        }

        isInitialized = true
        _category.value = cat
        currentRootPath = rootPath
        _isSearching.value = false
        _searchQuery.value = ""
        clearSelection()

        // Default ViewMode: Grid for Images and Videos, List for documents/audio/archives
        if (cat == CategoryFilter.IMAGES || cat == CategoryFilter.VIDEOS) {
            _viewMode.value = ViewMode.GRID
        } else {
            _viewMode.value = ViewMode.LIST
        }

        refresh()
    }

    fun refresh() {
        viewModelScope.launch(ioDispatcher) {
            _uiState.value = CategoryUiState.Loading
            try {
                val files = repository.getFilesForCategory(_category.value, currentRootPath)
                rawItems = files
                if (files.isEmpty()) {
                    _uiState.value = CategoryUiState.Empty(
                        message = getCategoryEmptyMessage(_category.value)
                    )
                } else {
                    applySortingAndEmit()
                }
            } catch (e: Exception) {
                _uiState.value = CategoryUiState.Error(
                    message = e.localizedMessage ?: "Failed to scan files in storage location"
                )
            }
        }
    }

    // --- Multi-Selection ---

    fun startSelection(node: StorageNode) {
        _selectedNodes.value = setOf(node)
    }

    fun toggleSelection(node: StorageNode) {
        val current = _selectedNodes.value.toMutableSet()
        if (current.any { it.path == node.path }) {
            current.removeAll { it.path == node.path }
        } else {
            current.add(node)
        }
        _selectedNodes.value = current
    }

    fun selectAll() {
        val items = (uiState.value as? CategoryUiState.Success)?.items ?: rawItems
        _selectedNodes.value = items.toSet()
    }

    fun toggleSelectAll() {
        val items = (uiState.value as? CategoryUiState.Success)?.items ?: rawItems
        if (_selectedNodes.value.size >= items.size && items.isNotEmpty()) {
            _selectedNodes.value = emptySet()
        } else {
            _selectedNodes.value = items.toSet()
        }
    }

    fun clearSelection() {
        _selectedNodes.value = emptySet()
    }

    fun toggleGroupSelection(group: CategoryDateGroup) {
        val current = _selectedNodes.value.toMutableSet()
        val allSelected = group.items.isNotEmpty() && group.items.all { item ->
            current.any { it.path == item.path }
        }
        if (allSelected) {
            val groupPaths = group.items.map { it.path }.toSet()
            current.removeAll { it.path in groupPaths }
        } else {
            current.addAll(group.items)
        }
        _selectedNodes.value = current
    }

    // --- In-Place Search Controls ---

    fun toggleSearch() {
        if (_isSearching.value) {
            closeSearch()
        } else {
            _isSearching.value = true
        }
    }

    fun closeSearch() {
        val hadQuery = _searchQuery.value.isNotBlank()
        _isSearching.value = false
        _searchQuery.value = ""
        if (hadQuery && rawItems.isNotEmpty()) {
            applySortingAndEmit()
        } else if (rawItems.isEmpty() && _uiState.value !is CategoryUiState.Loading && _uiState.value !is CategoryUiState.Error) {
            _uiState.value = CategoryUiState.Empty(message = getCategoryEmptyMessage(_category.value))
        }
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
        if (rawItems.isNotEmpty()) {
            applySortingAndEmit()
        }
    }

    // --- Sorting Controls ---

    fun updateSortOrder(newOrder: SortOrder) {
        _sortOrder.value = newOrder
        if (rawItems.isNotEmpty()) {
            applySortingAndEmit()
        }
    }

    fun toggleSortDirection() {
        val current = _sortOrder.value
        val newDirection = if (current.direction == SortDirection.ASCENDING) {
            SortDirection.DESCENDING
        } else {
            SortDirection.ASCENDING
        }
        updateSortOrder(current.copy(direction = newDirection))
    }

    fun setSortField(field: SortField) {
        val current = _sortOrder.value
        if (current.field == field) {
            toggleSortDirection()
        } else {
            updateSortOrder(current.copy(field = field))
        }
    }

    // --- View Mode Controls ---

    fun toggleViewMode() {
        _viewMode.value = when (_viewMode.value) {
            ViewMode.LIST -> ViewMode.GRID
            ViewMode.GRID -> ViewMode.LIST
            ViewMode.COMPACT -> ViewMode.LIST
        }
    }

    fun setViewMode(mode: ViewMode) {
        _viewMode.value = mode
    }

    // --- Date Grouping Controls ---

    fun toggleGroupByDate() {
        _groupByDate.value = !_groupByDate.value
        if (rawItems.isNotEmpty()) {
            applySortingAndEmit()
        }
    }

    fun setGroupByDate(enabled: Boolean) {
        _groupByDate.value = enabled
        if (rawItems.isNotEmpty()) {
            applySortingAndEmit()
        }
    }

    private fun applySortingAndEmit() {
        val query = _searchQuery.value.trim()
        val filtered = if (query.isEmpty()) {
            rawItems
        } else {
            rawItems.filter { node ->
                node.name.contains(query, ignoreCase = true)
            }
        }

        if (filtered.isEmpty() && query.isNotEmpty()) {
            val categoryLabel = if (_category.value == CategoryFilter.APKS) {
                "Apps & APKs"
            } else {
                _category.value.displayName
            }
            _uiState.value = CategoryUiState.Empty(
                message = "No $categoryLabel match \"$query\".",
                isSearchFilterEmpty = true
            )
            return
        }

        val sorted = repository.sortItems(filtered, _sortOrder.value)
        val totalSize = sorted.sumOf { it.size }
        val dateGroups = if (_groupByDate.value) {
            CategoryDateGrouper.groupItems(
                items = sorted,
                sortDirection = _sortOrder.value.direction
            )
        } else {
            emptyList()
        }

        _uiState.value = CategoryUiState.Success(
            items = sorted,
            totalSizeBytes = totalSize,
            fileCount = sorted.size,
            dateGroups = dateGroups
        )
    }

    // --- File Actions ---

    fun copySelected(destination: StorageNode, verifyIntegrity: Boolean, onDone: (Boolean) -> Unit = {}) {
        val targets = _selectedNodes.value.toList()
        if (targets.isEmpty()) return

        viewModelScope.launch(ioDispatcher) {
            _isOperating.value = true
            val result = operationEngine.copy(
                sources = targets,
                destinationDir = destination,
                conflictResolution = ConflictResolution.RENAME_AUTO,
                verifyIntegrity = verifyIntegrity,
                onProgress = { _operationProgress.value = it }
            )
            _isOperating.value = false
            _operationProgress.value = null
            clearSelection()
            refresh()
            onDone(result.isSuccess)
        }
    }

    fun moveSelected(destination: StorageNode, verifyIntegrity: Boolean, onDone: (Boolean) -> Unit = {}) {
        val targets = _selectedNodes.value.toList()
        if (targets.isEmpty()) return

        viewModelScope.launch(ioDispatcher) {
            _isOperating.value = true
            val result = operationEngine.move(
                sources = targets,
                destinationDir = destination,
                conflictResolution = ConflictResolution.RENAME_AUTO,
                onProgress = { _operationProgress.value = it }
            )
            _isOperating.value = false
            _operationProgress.value = null
            clearSelection()
            refresh()
            onDone(result.isSuccess)
        }
    }

    fun deleteSelected(permanent: Boolean = true, onDone: (Boolean) -> Unit = {}) {
        val targets = _selectedNodes.value.toList()
        if (targets.isEmpty()) {
            _userMessage.tryEmit("No items selected")
            onDone(false)
            return
        }

        activeDeleteJob?.cancel()
        val initialBytes = targets.sumOf { if (it.isDirectory) 0L else it.size.coerceAtLeast(0L) }
        _isOperating.value = true
        _operationProgress.value = OperationProgress(
            totalFiles = targets.size,
            totalBytes = initialBytes,
            currentFileName = targets.firstOrNull()?.name.orEmpty()
        )

        activeDeleteJob = viewModelScope.launch(ioDispatcher) {
            var success = false
            try {
                if (!permanent) {
                    val res = TrashManager.getInstance().moveToTrash(targets)
                    if (res.isSuccess) {
                        success = true
                        clearSelection()
                        refresh()
                        _userMessage.tryEmit("Moved ${targets.size} item(s) to Trash")
                    } else {
                        _userMessage.tryEmit(res.exceptionOrNull()?.message ?: "Could not move selected items to Trash")
                    }
                } else {
                    val result = operationEngine.delete(
                        targets = targets,
                        onProgress = { _operationProgress.value = it }
                    )
                    when (val op = result.getOrNull()) {
                        is com.Hrshd1eux.filemanager.core.operations.model.OperationResult.Success -> {
                            success = true
                            val deletedCount = if (op.filesProcessed > 0) op.filesProcessed else targets.size
                            clearSelection()
                            refresh()
                            _userMessage.tryEmit("Permanently deleted $deletedCount item(s)")
                        }
                        is com.Hrshd1eux.filemanager.core.operations.model.OperationResult.Cancelled -> {
                            if (op.filesProcessed > 0) refresh()
                            _userMessage.tryEmit("Delete cancelled (${op.filesProcessed} item(s) deleted)")
                        }
                        is com.Hrshd1eux.filemanager.core.operations.model.OperationResult.Failure -> {
                            if (op.filesProcessed > 0) refresh()
                            _userMessage.tryEmit(op.error.message ?: "Permanent delete failed")
                        }
                        null -> {
                            _userMessage.tryEmit(result.exceptionOrNull()?.message ?: "Permanent delete failed")
                        }
                    }
                }
            } catch (e: CancellationException) {
                _userMessage.tryEmit("Delete cancelled")
                onDone(false)
                throw e
            } finally {
                _isOperating.value = false
                _operationProgress.value = null
                activeDeleteJob = null
            }
            onDone(success)
        }
    }

    fun deleteSingle(node: StorageNode, permanent: Boolean = true, onDone: (Boolean) -> Unit = {}) {
        activeDeleteJob?.cancel()
        _isOperating.value = true
        _operationProgress.value = OperationProgress(
            totalFiles = 1,
            totalBytes = if (node.isDirectory) 0L else node.size.coerceAtLeast(0L),
            currentFileName = node.name
        )

        activeDeleteJob = viewModelScope.launch(ioDispatcher) {
            var success = false
            var errorMessage: String? = null
            try {
                if (!permanent) {
                    val res = TrashManager.getInstance().moveToTrash(node)
                    success = res.isSuccess
                    errorMessage = res.exceptionOrNull()?.message
                } else {
                    val res = operationEngine.delete(
                        targets = listOf(node),
                        onProgress = { _operationProgress.value = it }
                    )
                    when (val op = res.getOrNull()) {
                        is com.Hrshd1eux.filemanager.core.operations.model.OperationResult.Success -> success = true
                        is com.Hrshd1eux.filemanager.core.operations.model.OperationResult.Failure -> {
                            errorMessage = op.error.message
                        }
                        is com.Hrshd1eux.filemanager.core.operations.model.OperationResult.Cancelled -> {
                            errorMessage = "Delete cancelled"
                        }
                        null -> {
                            errorMessage = res.exceptionOrNull()?.message
                        }
                    }
                }
                if (success) {
                    rawItems = rawItems.filter { it.path != node.path }
                    if (rawItems.isEmpty()) {
                        _uiState.value = CategoryUiState.Empty(getCategoryEmptyMessage(_category.value))
                    } else {
                        applySortingAndEmit()
                    }
                    _userMessage.tryEmit(
                        if (permanent) "Permanently deleted ${node.name}" else "Moved ${node.name} to Trash"
                    )
                } else {
                    _userMessage.tryEmit(
                        errorMessage ?: if (permanent) "Could not permanently delete ${node.name}" else "Could not move ${node.name} to Trash"
                    )
                }
            } catch (e: CancellationException) {
                _userMessage.tryEmit("Delete cancelled")
                onDone(false)
                throw e
            } finally {
                _isOperating.value = false
                _operationProgress.value = null
                activeDeleteJob = null
            }
            onDone(success)
        }
    }

    fun renameFile(node: StorageNode, newName: String, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch(ioDispatcher) {
            val res = repository.renameFile(node, newName)
            if (res.isSuccess) {
                val updatedNode = res.getOrThrow()
                rawItems = rawItems.map { if (it.path == node.path) updatedNode else it }
                applySortingAndEmit()
                onDone(true)
            } else {
                onDone(false)
            }
        }
    }

    fun compressSelected(
        archiveName: String,
        destinationDir: StorageNode,
        onDone: (Boolean) -> Unit = {}
    ) {
        val targets = _selectedNodes.value.toList()
        if (targets.isEmpty()) return

        viewModelScope.launch(ioDispatcher) {
            _isOperating.value = true
            val targetFiles = targets.map { java.io.File(it.path) }
            val cleanName = if (archiveName.endsWith(".zip", ignoreCase = true)) archiveName else "$archiveName.zip"
            val destZip = java.io.File(destinationDir.path, cleanName)
            val zipEngine = com.Hrshd1eux.filemanager.core.archive.engine.ZipEngine(ioDispatcher)
            val result = zipEngine.createZip(
                sources = targetFiles,
                destinationZip = destZip,
                onProgress = { _operationProgress.value = it }
            )
            _isOperating.value = false
            _operationProgress.value = null
            clearSelection()
            refresh()
            onDone(result.isSuccess)
        }
    }

    fun isArchiveEncrypted(archiveNode: StorageNode): Boolean {
        return com.Hrshd1eux.filemanager.core.archive.engine.ArchiveOperationHelper.isArchiveEncrypted(
            archiveFile = java.io.File(archiveNode.path),
            ioDispatcher = ioDispatcher
        )
    }

    fun extractArchive(
        archiveNode: StorageNode,
        destinationDir: java.io.File,
        conflictResolution: ConflictResolution = ConflictResolution.RENAME_AUTO,
        password: CharArray? = null,
        verifyIntegrity: Boolean = false
    ) {
        viewModelScope.launch(ioDispatcher) {
            _isOperating.value = true
            _operationProgress.value = OperationProgress(totalFiles = 1, currentFileName = archiveNode.name)
            try {
                val res = com.Hrshd1eux.filemanager.core.archive.engine.ArchiveOperationHelper.extractArchive(
                    archiveFile = java.io.File(archiveNode.path),
                    destinationDir = destinationDir,
                    conflictResolution = conflictResolution,
                    password = password,
                    verifyIntegrity = verifyIntegrity,
                    ioDispatcher = ioDispatcher,
                    onProgress = { _operationProgress.value = it }
                )
                val count = res.getOrThrow()
                clearSelection()
                refresh()
                val verifiedSuffix = if (verifyIntegrity) " (Verified ✓)" else ""
                _userMessage.tryEmit("Extracted $count items to ${destinationDir.name}$verifiedSuffix")
            } catch (e: CancellationException) {
                _userMessage.tryEmit("Extraction cancelled")
                throw e
            } catch (t: Throwable) {
                _userMessage.tryEmit("Extraction failed: ${t.localizedMessage ?: "Unknown error"}")
            } finally {
                if (password != null) java.util.Arrays.fill(password, '\u0000')
                _isOperating.value = false
                _operationProgress.value = null
            }
        }
    }

    fun testArchive(archiveNode: StorageNode, password: CharArray? = null) {
        viewModelScope.launch(ioDispatcher) {
            _isOperating.value = true
            _operationProgress.value = OperationProgress(totalFiles = 1, currentFileName = archiveNode.name)
            try {
                val res = com.Hrshd1eux.filemanager.core.archive.engine.ArchiveOperationHelper.testArchive(
                    archiveFile = java.io.File(archiveNode.path),
                    password = password,
                    ioDispatcher = ioDispatcher,
                    onProgress = { _operationProgress.value = it }
                )
                _testReport.value = res.getOrThrow()
            } catch (t: Throwable) {
                _userMessage.tryEmit("Integrity test failed: ${t.localizedMessage ?: "Unknown error"}")
            } finally {
                if (password != null) java.util.Arrays.fill(password, '\u0000')
                _isOperating.value = false
                _operationProgress.value = null
            }
        }
    }

    fun dismissTestReport() {
        _testReport.value = null
    }

    private fun getCategoryEmptyMessage(category: CategoryFilter): String {
        return when (category) {
            CategoryFilter.IMAGES -> "No image files found in internal storage. Photos and pictures will appear here."
            CategoryFilter.VIDEOS -> "No video files found in internal storage. Video recordings and movies will appear here."
            CategoryFilter.AUDIO -> "No audio files found in internal storage. Music tracks, podcasts, and recordings will appear here."
            CategoryFilter.DOCUMENTS -> "No document files found in internal storage. PDFs, Word docs, and text files will appear here."
            CategoryFilter.DOWNLOADS -> "No downloaded files found in the Downloads folder."
            CategoryFilter.ARCHIVES -> "No archive or compressed files found (ZIP, RAR, 7Z, TAR)."
            CategoryFilter.APKS -> "No Android APK installation packages found."
            CategoryFilter.OTHER -> "No miscellaneous files found in internal storage."
            CategoryFilter.ALL -> "No files found in this storage location."
        }
    }
}
