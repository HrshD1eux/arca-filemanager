package com.Hrshd1eux.filemanager.feature.viewer.unified

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.Hrshd1eux.filemanager.core.display.model.SortDirection
import com.Hrshd1eux.filemanager.core.display.model.SortField
import com.Hrshd1eux.filemanager.core.display.model.SortOrder
import com.Hrshd1eux.filemanager.core.operations.engine.FileOperationEngine
import com.Hrshd1eux.filemanager.core.operations.model.ConflictResolution
import com.Hrshd1eux.filemanager.core.operations.model.OperationProgress
import com.Hrshd1eux.filemanager.feature.category.CategoryRepository
import com.Hrshd1eux.filemanager.core.search.model.CategoryFilter
import com.Hrshd1eux.filemanager.core.storage.model.StorageNode
import com.Hrshd1eux.filemanager.core.storage.util.toStorageNode
import com.Hrshd1eux.filemanager.core.trash.manager.TrashManager
import com.Hrshd1eux.filemanager.core.trash.shredder.FileShredder
import com.Hrshd1eux.filemanager.core.storage.util.FileFormatter
import com.Hrshd1eux.filemanager.core.storage.util.FileTypeResolver
import com.Hrshd1eux.filemanager.feature.viewer.audio.util.AudioMetadataExtractor
import com.Hrshd1eux.filemanager.feature.viewer.image.decoder.AndroidImageBitmapDecoder
import com.Hrshd1eux.filemanager.feature.viewer.image.decoder.ImageBitmapDecoder
import com.Hrshd1eux.filemanager.feature.viewer.unified.loader.PdfPageTextLayer
import com.Hrshd1eux.filemanager.feature.viewer.unified.loader.PdfPreviewRenderer
import com.Hrshd1eux.filemanager.feature.viewer.unified.loader.PdfSearchMatch
import com.Hrshd1eux.filemanager.feature.viewer.unified.loader.TextPreviewLoader
import com.Hrshd1eux.filemanager.feature.viewer.unified.model.PreviewState
import com.Hrshd1eux.filemanager.feature.viewer.unified.model.PreviewType
import com.Hrshd1eux.filemanager.feature.viewer.unified.model.PreviewTypeResolver
import com.Hrshd1eux.filemanager.feature.viewer.unified.model.TextSearchMatch
import com.Hrshd1eux.filemanager.feature.viewer.unified.model.TextSearchMatcher
import com.Hrshd1eux.filemanager.feature.viewer.video.util.VideoMetadataExtractor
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
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Single, unified ViewModel driving preview screens across images, video, audio, text, and documents.
 */
class UnifiedPreviewViewModel @JvmOverloads constructor(
    private val categoryRepository: CategoryRepository = CategoryRepository(),
    private val operationEngine: FileOperationEngine = FileOperationEngine(),
    private val bitmapDecoder: ImageBitmapDecoder = AndroidImageBitmapDecoder(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {

    private val _files = MutableStateFlow<List<StorageNode>>(emptyList())
    val files: StateFlow<List<StorageNode>> = _files.asStateFlow()

    private val _currentIndex = MutableStateFlow(0)
    val currentIndex: StateFlow<Int> = _currentIndex.asStateFlow()

    private val _previewType = MutableStateFlow(PreviewType.UNSUPPORTED)
    val previewType: StateFlow<PreviewType> = _previewType.asStateFlow()

    private val _previewState = MutableStateFlow<PreviewState>(PreviewState.Loading(File("")))
    val previewState: StateFlow<PreviewState> = _previewState.asStateFlow()

    // Text Viewer settings
    private val _showLineNumbers = MutableStateFlow(true)
    val showLineNumbers: StateFlow<Boolean> = _showLineNumbers.asStateFlow()

    private val _wordWrap = MutableStateFlow(true)
    val wordWrap: StateFlow<Boolean> = _wordWrap.asStateFlow()

    private val _isMonospace = MutableStateFlow(true)
    val isMonospace: StateFlow<Boolean> = _isMonospace.asStateFlow()

    // Text Search state
    private val _isTextSearchVisible = MutableStateFlow(false)
    val isTextSearchVisible: StateFlow<Boolean> = _isTextSearchVisible.asStateFlow()

    private val _textSearchQuery = MutableStateFlow("")
    val textSearchQuery: StateFlow<String> = _textSearchQuery.asStateFlow()

    private val _textSearchCaseSensitive = MutableStateFlow(false)
    val textSearchCaseSensitive: StateFlow<Boolean> = _textSearchCaseSensitive.asStateFlow()

    private val _textSearchMatches = MutableStateFlow<List<TextSearchMatch>>(emptyList())
    val textSearchMatches: StateFlow<List<TextSearchMatch>> = _textSearchMatches.asStateFlow()

    private val _activeTextMatchIndex = MutableStateFlow(-1)
    val activeTextMatchIndex: StateFlow<Int> = _activeTextMatchIndex.asStateFlow()

    private var textSearchJob: Job? = null

    // PDF active renderer
    private var activePdfRenderer: PdfPreviewRenderer? = null
    private val _pdfCurrentPage = MutableStateFlow(0)
    val pdfCurrentPage: StateFlow<Int> = _pdfCurrentPage.asStateFlow()

    private val _pdfTotalPages = MutableStateFlow(0)
    val pdfTotalPages: StateFlow<Int> = _pdfTotalPages.asStateFlow()

    private val _isPdfSearchVisible = MutableStateFlow(false)
    val isPdfSearchVisible: StateFlow<Boolean> = _isPdfSearchVisible.asStateFlow()

    private val _pdfSearchQuery = MutableStateFlow("")
    val pdfSearchQuery: StateFlow<String> = _pdfSearchQuery.asStateFlow()

    private val _pdfSearchCaseSensitive = MutableStateFlow(false)
    val pdfSearchCaseSensitive: StateFlow<Boolean> = _pdfSearchCaseSensitive.asStateFlow()

    private val _pdfSearchMatches = MutableStateFlow<List<PdfSearchMatch>>(emptyList())
    val pdfSearchMatches: StateFlow<List<PdfSearchMatch>> = _pdfSearchMatches.asStateFlow()

    private val _activePdfMatchIndex = MutableStateFlow(-1)
    val activePdfMatchIndex: StateFlow<Int> = _activePdfMatchIndex.asStateFlow()

    private var pdfSearchJob: Job? = null
    private val pdfRenderedMaxDims = mutableMapOf<Int, Int>()
    private val pdfRenderInFlight = mutableSetOf<Pair<Int, Int>>()
    private val pdfTextInFlight = mutableSetOf<Int>()

    // In-flight Operation State
    private val _operationProgress = MutableStateFlow<OperationProgress?>(null)
    val operationProgress: StateFlow<OperationProgress?> = _operationProgress.asStateFlow()

    private val _isOperating = MutableStateFlow(false)
    val isOperating: StateFlow<Boolean> = _isOperating.asStateFlow()

    private val _userMessage = MutableSharedFlow<String>(replay = 1, extraBufferCapacity = 1)
    val userMessage: SharedFlow<String> = _userMessage.asSharedFlow()

    private var isInitialized = false

    val currentFile: StorageNode?
        get() = _files.value.getOrNull(_currentIndex.value)

    val hasPrevious: Boolean
        get() = _currentIndex.value > 0

    val hasNext: Boolean
        get() = _currentIndex.value < (_files.value.size - 1)

    fun initialize(
        initialPath: String,
        categoryName: String? = null,
        directoryPath: String? = null
    ) {
        if (isInitialized) return
        isInitialized = true

        viewModelScope.launch(ioDispatcher) {
            val initialFile = File(initialPath)
            _previewState.value = PreviewState.Loading(initialFile)

            val discoveredFiles = mutableListOf<StorageNode>()

            if (!categoryName.isNullOrBlank()) {
                val cat = CategoryFilter.entries.firstOrNull {
                    it.name.equals(categoryName, ignoreCase = true) || it.displayName.equals(categoryName, ignoreCase = true)
                }
                if (cat != null) {
                    runCatching {
                        val catFiles = categoryRepository.getFilesForCategory(cat, rootPath = null)
                        val sorted = categoryRepository.sortItems(
                            catFiles,
                            SortOrder(field = SortField.NAME, direction = SortDirection.ASCENDING, foldersFirst = false)
                        )
                        discoveredFiles.addAll(sorted)
                    }
                }
            }

            if (discoveredFiles.isEmpty()) {
                val folder = directoryPath?.let { File(it) } ?: initialFile.parentFile
                if (folder != null && folder.exists() && folder.canRead()) {
                    val siblings = folder.listFiles()
                        ?.filter { it.isFile && !it.name.startsWith(".") }
                        ?.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
                        ?.map { it.toStorageNode() }
                    if (!siblings.isNullOrEmpty()) {
                        discoveredFiles.addAll(siblings)
                    }
                }
            }

            if (discoveredFiles.none { it.path == initialPath } && initialFile.exists()) {
                discoveredFiles.add(0, initialFile.toStorageNode())
            }

            _files.value = discoveredFiles
            val matchedIndex = discoveredFiles.indexOfFirst { it.path == initialPath }.coerceAtLeast(0)
            _currentIndex.value = matchedIndex

            loadPreviewForCurrentIndex()
        }
    }

    fun navigateNext() {
        if (hasNext) {
            _currentIndex.value += 1
            loadPreviewForCurrentIndex()
        }
    }

    fun navigatePrevious() {
        if (hasPrevious) {
            _currentIndex.value -= 1
            loadPreviewForCurrentIndex()
        }
    }

    fun navigateToIndex(index: Int) {
        if (index in _files.value.indices && index != _currentIndex.value) {
            _currentIndex.value = index
            loadPreviewForCurrentIndex()
        }
    }

    fun toggleLineNumbers() {
        _showLineNumbers.value = !_showLineNumbers.value
    }

    fun toggleWordWrap() {
        _wordWrap.value = !_wordWrap.value
    }

    fun toggleMonospace() {
        _isMonospace.value = !_isMonospace.value
    }

    fun openTextSearch() {
        if (_previewType.value != PreviewType.TEXT) return
        _isTextSearchVisible.value = true
        recomputeTextSearchMatches()
    }

    fun closeTextSearch() {
        textSearchJob?.cancel()
        textSearchJob = null
        _isTextSearchVisible.value = false
        _textSearchQuery.value = ""
        _textSearchMatches.value = emptyList()
        _activeTextMatchIndex.value = -1
    }

    fun updateTextSearchQuery(query: String) {
        _textSearchQuery.value = query
        recomputeTextSearchMatches()
    }

    fun toggleTextSearchCaseSensitive() {
        _textSearchCaseSensitive.value = !_textSearchCaseSensitive.value
        recomputeTextSearchMatches()
    }

    fun nextTextSearchMatch() {
        val matches = _textSearchMatches.value
        if (matches.isEmpty()) return
        val current = _activeTextMatchIndex.value
        _activeTextMatchIndex.value = if (current !in matches.indices) 0 else (current + 1) % matches.size
    }

    fun previousTextSearchMatch() {
        val matches = _textSearchMatches.value
        if (matches.isEmpty()) return
        val current = _activeTextMatchIndex.value
        _activeTextMatchIndex.value = if (current <= 0 || current !in matches.indices) matches.lastIndex else current - 1
    }

    private fun recomputeTextSearchMatches() {
        textSearchJob?.cancel()
        val query = _textSearchQuery.value
        val state = _previewState.value as? PreviewState.TextReady
        if (!_isTextSearchVisible.value || query.isEmpty() || state == null) {
            _textSearchMatches.value = emptyList()
            _activeTextMatchIndex.value = -1
            return
        }
        val caseSensitive = _textSearchCaseSensitive.value
        val lines = state.lines
        textSearchJob = viewModelScope.launch(ioDispatcher) {
            val found = TextSearchMatcher.findMatches(lines, query, caseSensitive)
            _textSearchMatches.value = found
            _activeTextMatchIndex.value = if (found.isNotEmpty()) 0 else -1
        }
    }

    fun goToPdfPage(pageIndex: Int) {
        val current = _previewState.value as? PreviewState.PdfReady ?: return
        if (pageIndex in 0 until current.pageCount) {
            _pdfCurrentPage.value = pageIndex
            _previewState.value = current.copy(
                currentPageIndex = pageIndex,
                currentPageBitmap = current.renderedPages[pageIndex] ?: current.currentPageBitmap
            )
            requestPdfPageRender(pageIndex, maxDimension = 2048)
            requestPdfPageText(pageIndex)
        }
    }

    fun updateVisiblePdfPage(pageIndex: Int) {
        val current = _previewState.value as? PreviewState.PdfReady ?: return
        if (pageIndex in 0 until current.pageCount && _pdfCurrentPage.value != pageIndex) {
            _pdfCurrentPage.value = pageIndex
            _previewState.value = current.copy(
                currentPageIndex = pageIndex,
                currentPageBitmap = current.renderedPages[pageIndex] ?: current.currentPageBitmap
            )
        }
    }

    fun requestPdfPageRender(pageIndex: Int, maxDimension: Int = 2048) {
        val renderer = activePdfRenderer ?: return
        val current = _previewState.value as? PreviewState.PdfReady ?: return
        if (pageIndex !in 0 until current.pageCount) return

        val clampedDim = maxDimension.coerceIn(1080, 3840)
        val existingDim = pdfRenderedMaxDims[pageIndex] ?: 0
        val existingBitmap = current.renderedPages[pageIndex]
        if (existingBitmap != null && !existingBitmap.isRecycled && existingDim >= clampedDim) {
            return
        }
        val requestKey = pageIndex to clampedDim
        synchronized(pdfRenderInFlight) {
            if (!pdfRenderInFlight.add(requestKey)) return
        }

        viewModelScope.launch(ioDispatcher) {
            try {
                renderer.renderPage(pageIndex, maxDimension = clampedDim).onSuccess { bitmap ->
                    if (activePdfRenderer !== renderer) return@onSuccess
                    val latest = _previewState.value as? PreviewState.PdfReady ?: return@onSuccess
                    pdfRenderedMaxDims[pageIndex] = clampedDim
                    val updatedMap = latest.renderedPages.toMutableMap().apply {
                        put(pageIndex, bitmap)
                    }
                    _previewState.value = latest.copy(
                        renderedPages = updatedMap,
                        currentPageBitmap = if (pageIndex == latest.currentPageIndex) bitmap else latest.currentPageBitmap
                    )
                }
            } finally {
                synchronized(pdfRenderInFlight) {
                    pdfRenderInFlight.remove(requestKey)
                }
            }
        }
    }

    fun requestPdfPageText(pageIndex: Int) {
        val renderer = activePdfRenderer ?: return
        val current = _previewState.value as? PreviewState.PdfReady ?: return
        if (pageIndex !in 0 until current.pageCount) return
        if (current.pageTextLayers.containsKey(pageIndex)) return

        synchronized(pdfTextInFlight) {
            if (!pdfTextInFlight.add(pageIndex)) return
        }

        viewModelScope.launch(ioDispatcher) {
            try {
                val layer = renderer.extractPageTextLayer(pageIndex)
                if (activePdfRenderer !== renderer) return@launch
                val latest = _previewState.value as? PreviewState.PdfReady ?: return@launch
                val updatedLayers = latest.pageTextLayers.toMutableMap().apply {
                    put(pageIndex, layer)
                }
                _previewState.value = latest.copy(pageTextLayers = updatedLayers)
            } finally {
                synchronized(pdfTextInFlight) {
                    pdfTextInFlight.remove(pageIndex)
                }
            }
        }
    }

    fun openPdfSearch() {
        if (_previewType.value != PreviewType.PDF) return
        _isPdfSearchVisible.value = true
        recomputePdfSearchMatches()
    }

    fun closePdfSearch() {
        pdfSearchJob?.cancel()
        pdfSearchJob = null
        _isPdfSearchVisible.value = false
        _pdfSearchQuery.value = ""
        _pdfSearchMatches.value = emptyList()
        _activePdfMatchIndex.value = -1
    }

    fun updatePdfSearchQuery(query: String) {
        _pdfSearchQuery.value = query
        recomputePdfSearchMatches()
    }

    fun togglePdfSearchCaseSensitive() {
        _pdfSearchCaseSensitive.value = !_pdfSearchCaseSensitive.value
        recomputePdfSearchMatches()
    }

    fun nextPdfSearchMatch() {
        val matches = _pdfSearchMatches.value
        if (matches.isEmpty()) return
        val current = _activePdfMatchIndex.value
        val next = if (current !in matches.indices) 0 else (current + 1) % matches.size
        _activePdfMatchIndex.value = next
        _pdfCurrentPage.value = matches[next].pageIndex
    }

    fun previousPdfSearchMatch() {
        val matches = _pdfSearchMatches.value
        if (matches.isEmpty()) return
        val current = _activePdfMatchIndex.value
        val prev = if (current <= 0 || current !in matches.indices) matches.lastIndex else current - 1
        _activePdfMatchIndex.value = prev
        _pdfCurrentPage.value = matches[prev].pageIndex
    }

    private fun recomputePdfSearchMatches() {
        pdfSearchJob?.cancel()
        val query = _pdfSearchQuery.value
        val renderer = activePdfRenderer
        if (!_isPdfSearchVisible.value || query.isBlank() || renderer == null) {
            _pdfSearchMatches.value = emptyList()
            _activePdfMatchIndex.value = -1
            return
        }
        val caseSensitive = _pdfSearchCaseSensitive.value
        pdfSearchJob = viewModelScope.launch(ioDispatcher) {
            val found = renderer.searchDocument(query, caseSensitive)
            _pdfSearchMatches.value = found
            val firstIdx = if (found.isNotEmpty()) 0 else -1
            _activePdfMatchIndex.value = firstIdx
            if (firstIdx >= 0) {
                _pdfCurrentPage.value = found[firstIdx].pageIndex
            }
        }
    }

    fun nextPdfPage() {
        goToPdfPage(_pdfCurrentPage.value + 1)
    }

    fun previousPdfPage() {
        goToPdfPage(_pdfCurrentPage.value - 1)
    }

    fun retry() {
        loadPreviewForCurrentIndex()
    }

    fun deleteCurrent(permanent: Boolean = true, onDismissAfterDelete: () -> Unit) {
        val node = currentFile ?: return
        viewModelScope.launch(ioDispatcher) {
            val success = if (!permanent) {
                TrashManager.getInstance().moveToTrash(node).isSuccess
            } else {
                val file = File(node.path)
                FileShredder.shred(file, ioDispatcher).isSuccess
            }

            if (success) {
                val remaining = _files.value.toMutableList().apply { removeAt(_currentIndex.value) }
                _files.value = remaining

                if (remaining.isEmpty()) {
                    onDismissAfterDelete()
                } else {
                    if (_currentIndex.value >= remaining.size) {
                        _currentIndex.value = remaining.size - 1
                    }
                    loadPreviewForCurrentIndex()
                }
            }
        }
    }

    fun copyCurrentFile(destinationDir: StorageNode, verifyIntegrity: Boolean) {
        val node = currentFile ?: return
        viewModelScope.launch(ioDispatcher) {
            _isOperating.value = true
            val result = operationEngine.copy(
                sources = listOf(node),
                destinationDir = destinationDir,
                conflictResolution = ConflictResolution.RENAME_AUTO,
                verifyIntegrity = verifyIntegrity,
                onProgress = { _operationProgress.value = it }
            )
            _isOperating.value = false
            _operationProgress.value = null

            result.onSuccess {
                _userMessage.tryEmit("Copied \"${node.name}\" to \"${destinationDir.name}\"")
            }.onFailure { err ->
                _userMessage.tryEmit("Copy failed: ${err.localizedMessage ?: "Unknown error"}")
            }
        }
    }

    fun moveCurrentFile(
        destinationDir: StorageNode,
        onDismissAfterMove: () -> Unit
    ) {
        val node = currentFile ?: return
        viewModelScope.launch(ioDispatcher) {
            _isOperating.value = true
            val result = operationEngine.move(
                sources = listOf(node),
                destinationDir = destinationDir,
                conflictResolution = ConflictResolution.RENAME_AUTO,
                onProgress = { _operationProgress.value = it }
            )
            _isOperating.value = false
            _operationProgress.value = null

            result.onSuccess {
                val remaining = _files.value.toMutableList().apply { removeAt(_currentIndex.value) }
                _files.value = remaining
                _userMessage.tryEmit("Moved \"${node.name}\" to \"${destinationDir.name}\"")

                if (remaining.isEmpty()) {
                    withContext(Dispatchers.Main) {
                        onDismissAfterMove()
                    }
                } else {
                    if (_currentIndex.value >= remaining.size) {
                        _currentIndex.value = remaining.size - 1
                    }
                    loadPreviewForCurrentIndex()
                }
            }.onFailure { err ->
                _userMessage.tryEmit("Move failed: ${err.localizedMessage ?: "Unknown error"}")
            }
        }
    }

    fun onFileMoved(destinationPath: String, onDismissAfterMove: () -> Unit) {
        val remaining = _files.value.toMutableList().apply { removeAt(_currentIndex.value) }
        _files.value = remaining

        if (remaining.isEmpty()) {
            onDismissAfterMove()
        } else {
            if (_currentIndex.value >= remaining.size) {
                _currentIndex.value = remaining.size - 1
            }
            loadPreviewForCurrentIndex()
        }
    }

    private fun loadPreviewForCurrentIndex() {
        viewModelScope.launch(ioDispatcher) {
            // Clean up existing PDF renderer
            activePdfRenderer?.close()
            activePdfRenderer = null

            val node = currentFile
            if (node == null) {
                _previewState.value = PreviewState.Error(File(""), "File not found")
                return@launch
            }

            val file = File(node.path)
            _previewState.value = PreviewState.Loading(file)

            if (!file.exists() || !file.canRead()) {
                _previewState.value = PreviewState.Error(file, "File does not exist or cannot be read: ${file.name}")
                return@launch
            }

            com.Hrshd1eux.filemanager.core.recents.repository.RecentsRepository.getInstance().recordAccess(node)

            val type = PreviewTypeResolver.resolve(node.name, node.mimeType)
            _previewType.value = type
            if (type != PreviewType.TEXT) {
                closeTextSearch()
            }
            if (type != PreviewType.PDF) {
                closePdfSearch()
            }
            pdfRenderedMaxDims.clear()
            synchronized(pdfRenderInFlight) { pdfRenderInFlight.clear() }
            synchronized(pdfTextInFlight) { pdfTextInFlight.clear() }

            when (type) {
                PreviewType.IMAGE -> {
                    val dimensions = bitmapDecoder.inspectDimensions(file.path)
                    val dimStr = if (dimensions != null) "${dimensions.width} × ${dimensions.height}" else ""
                    _previewState.value = PreviewState.ImageReady(file, dimStr, file.length())
                }

                PreviewType.VIDEO -> {
                    val meta = VideoMetadataExtractor.extractMetadata(file.path, ioDispatcher)
                    _previewState.value = PreviewState.VideoReady(file, meta)
                }

                PreviewType.AUDIO -> {
                    val extraction = AudioMetadataExtractor.extract(file.path)
                    _previewState.value = PreviewState.AudioReady(file, extraction.metadata)
                }

                PreviewType.TEXT -> {
                    val result = TextPreviewLoader.load(file, ioDispatcher)
                    result.onSuccess { textRes ->
                        // Automatically set monospace according to extension
                        val isCode = node.name.substringAfterLast('.', "").lowercase() in setOf(
                            "kt", "java", "py", "c", "cpp", "h", "cs", "js", "ts", "json", "xml", "yaml", "yml", "sql", "sh", "bat", "log"
                        )
                        _isMonospace.value = isCode
                        _previewState.value = PreviewState.TextReady(
                            file = file,
                            lines = textRes.lines,
                            isTruncated = textRes.isTruncated,
                            totalLines = textRes.totalLinesCount,
                            totalBytes = textRes.totalSizeBytes
                        )
                        if (_isTextSearchVisible.value && _textSearchQuery.value.isNotEmpty()) {
                            recomputeTextSearchMatches()
                        } else {
                            _textSearchMatches.value = emptyList()
                            _activeTextMatchIndex.value = -1
                        }
                    }.onFailure { err ->
                        _previewState.value = PreviewState.Error(file, "Failed to read text: ${err.localizedMessage ?: "Unknown error"}")
                    }
                }

                PreviewType.PDF -> {
                    val pdfRenderer = PdfPreviewRenderer(file)
                    activePdfRenderer = pdfRenderer
                    val openResult = pdfRenderer.open()
                    openResult.onSuccess { count ->
                        _pdfTotalPages.value = count
                        _pdfCurrentPage.value = 0
                        val metrics = pdfRenderer.getAllPageMetrics()
                        if (count == 0) {
                            _previewState.value = PreviewState.PdfReady(
                                file = file,
                                pageCount = 0,
                                currentPageIndex = 0,
                                currentPageBitmap = null,
                                pageMetrics = metrics
                            )
                        } else {
                            pdfRenderer.renderPage(0, maxDimension = 2048).onSuccess { bitmap ->
                                pdfRenderedMaxDims[0] = 2048
                                val firstText = pdfRenderer.extractPageTextLayer(0)
                                _previewState.value = PreviewState.PdfReady(
                                    file = file,
                                    pageCount = count,
                                    currentPageIndex = 0,
                                    currentPageBitmap = bitmap,
                                    pageMetrics = metrics,
                                    renderedPages = mapOf(0 to bitmap),
                                    pageTextLayers = mapOf(0 to firstText)
                                )
                            }.onFailure { err ->
                                _previewState.value = PreviewState.Error(file, "Failed to render PDF page: ${err.localizedMessage ?: "Unknown error"}")
                            }
                        }
                    }.onFailure { err ->
                        _previewState.value = PreviewState.Unsupported(file, "application/pdf", "Unable to open PDF: ${err.localizedMessage ?: "Invalid or damaged document"}")
                    }
                }

                PreviewType.UNSUPPORTED -> {
                    val mime = node.mimeType ?: FileTypeResolver.resolveMimeType(file.name)
                    val ext = file.extension.lowercase()
                    val reason = if (ext.startsWith("crypt") || ext.matches(Regex("crypt\\d+"))) {
                        "Encrypted Database (.${file.extension.uppercase()}): Encrypted using AES-256-GCM by the originating application. Plaintext contents cannot be previewed because the decryption key is securely isolated within the originating application's private app sandbox."
                    } else {
                        "No in-app preview available for .${file.extension.uppercase()} files."
                    }
                    _previewState.value = PreviewState.Unsupported(
                        file = file,
                        mimeType = mime,
                        reason = reason
                    )
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        activePdfRenderer?.close()
        activePdfRenderer = null
    }
}
