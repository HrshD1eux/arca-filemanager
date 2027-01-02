package com.Hrshd1eux.filemanager.feature.trash

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.Hrshd1eux.filemanager.core.operations.model.OperationProgress
import com.Hrshd1eux.filemanager.core.trash.manager.TrashManager
import com.Hrshd1eux.filemanager.core.trash.model.TrashEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class TrashSortBy(val displayName: String) {
    DELETED_DATE_DESC("Newest Deleted"),
    DELETED_DATE_ASC("Oldest Deleted"),
    NAME_ASC("Name (A - Z)"),
    NAME_DESC("Name (Z - A)"),
    SIZE_DESC("Largest First"),
    SIZE_ASC("Smallest First")
}

enum class TrashViewMode {
    LIST,
    GRID
}

class TrashViewModel @JvmOverloads constructor(
    application: Application,
    private val trashManager: TrashManager = TrashManager.getInstance(application)
) : AndroidViewModel(application) {

    val entries: StateFlow<List<TrashEntry>> = trashManager.entries

    private val _sortBy = MutableStateFlow(TrashSortBy.DELETED_DATE_DESC)
    val sortBy: StateFlow<TrashSortBy> = _sortBy.asStateFlow()

    private val _viewMode = MutableStateFlow(TrashViewMode.LIST)
    val viewMode: StateFlow<TrashViewMode> = _viewMode.asStateFlow()

    private val _selectedIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedIds: StateFlow<Set<String>> = _selectedIds.asStateFlow()

    val sortedEntries: StateFlow<List<TrashEntry>> = combine(entries, _sortBy) { list, sort ->
        when (sort) {
            TrashSortBy.DELETED_DATE_DESC -> list.sortedByDescending { it.trashedTimestampMillis }
            TrashSortBy.DELETED_DATE_ASC -> list.sortedBy { it.trashedTimestampMillis }
            TrashSortBy.NAME_ASC -> list.sortedBy { it.originalName.lowercase() }
            TrashSortBy.NAME_DESC -> list.sortedByDescending { it.originalName.lowercase() }
            TrashSortBy.SIZE_DESC -> list.sortedByDescending { it.sizeBytes }
            TrashSortBy.SIZE_ASC -> list.sortedBy { it.sizeBytes }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _isOperating = MutableStateFlow(false)
    val isOperating: StateFlow<Boolean> = _isOperating.asStateFlow()

    private val _operationProgress = MutableStateFlow<OperationProgress?>(null)
    val operationProgress: StateFlow<OperationProgress?> = _operationProgress.asStateFlow()

    private val _userMessage = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val userMessage: SharedFlow<String> = _userMessage.asSharedFlow()

    private var activeOperationJob: Job? = null

    fun cancelActiveOperation() {
        activeOperationJob?.cancel()
    }

    fun updateSortBy(sort: TrashSortBy) {
        _sortBy.value = sort
    }

    fun toggleViewMode() {
        _viewMode.value = if (_viewMode.value == TrashViewMode.LIST) TrashViewMode.GRID else TrashViewMode.LIST
    }

    fun toggleSelection(id: String) {
        val current = _selectedIds.value.toMutableSet()
        if (current.contains(id)) {
            current.remove(id)
        } else {
            current.add(id)
        }
        _selectedIds.value = current
    }

    fun selectAll() {
        _selectedIds.value = entries.value.map { it.id }.toSet()
    }

    fun clearSelection() {
        _selectedIds.value = emptySet()
    }

    fun restore(entry: TrashEntry) {
        viewModelScope.launch {
            _isOperating.value = true
            trashManager.restore(entry).onSuccess {
                _selectedIds.value = _selectedIds.value - entry.id
                _userMessage.tryEmit("Restored \"${entry.originalName}\"")
            }.onFailure { err ->
                _userMessage.tryEmit("Failed to restore: ${err.localizedMessage ?: "Unknown error"}")
            }
            _isOperating.value = false
        }
    }

    fun restoreMultiple(entriesToRestore: List<TrashEntry>) {
        viewModelScope.launch {
            _isOperating.value = true
            val restoredIds = mutableSetOf<String>()
            var failCount = 0
            for (entry in entriesToRestore) {
                trashManager.restore(entry).onSuccess {
                    restoredIds += entry.id
                }.onFailure {
                    failCount++
                }
            }
            _selectedIds.value = _selectedIds.value - restoredIds
            val count = restoredIds.size
            val msg = if (failCount > 0) {
                "Restored $count ${if (count == 1) "file" else "files"} ($failCount failed)"
            } else {
                "Restored $count ${if (count == 1) "file" else "files"}"
            }
            _userMessage.tryEmit(msg)
            _isOperating.value = false
        }
    }

    fun shredPermanently(entry: TrashEntry) {
        activeOperationJob?.cancel()
        activeOperationJob = viewModelScope.launch {
            _isOperating.value = true
            _operationProgress.value = OperationProgress(
                bytesProcessed = 0L,
                totalBytes = entry.sizeBytes,
                filesProcessed = 0,
                totalFiles = 1,
                currentFileName = entry.originalName
            )
            var bytesDone = 0L
            try {
                trashManager.shred(entry) { chunk ->
                    bytesDone += chunk
                    _operationProgress.value = OperationProgress(
                        bytesProcessed = bytesDone.coerceAtMost(entry.sizeBytes),
                        totalBytes = entry.sizeBytes,
                        filesProcessed = 0,
                        totalFiles = 1,
                        currentFileName = entry.originalName
                    )
                }.onSuccess {
                    _selectedIds.value = _selectedIds.value - entry.id
                    _userMessage.tryEmit("Cryptographically shredded \"${entry.originalName}\"")
                }.onFailure { err ->
                    _userMessage.tryEmit("Failed to shred: ${err.localizedMessage ?: "Unknown error"}")
                }
            } catch (_: CancellationException) {
                _userMessage.tryEmit("Permanent delete cancelled")
            } finally {
                _operationProgress.value = null
                _isOperating.value = false
                activeOperationJob = null
            }
        }
    }

    fun shredMultiple(entriesToShred: List<TrashEntry>) {
        if (entriesToShred.isEmpty()) return
        activeOperationJob?.cancel()
        activeOperationJob = viewModelScope.launch {
            _isOperating.value = true
            val totalFiles = entriesToShred.size
            val totalBytes = entriesToShred.sumOf { it.sizeBytes }
            _operationProgress.value = OperationProgress(
                bytesProcessed = 0L,
                totalBytes = totalBytes,
                filesProcessed = 0,
                totalFiles = totalFiles,
                currentFileName = entriesToShred.first().originalName
            )

            var successCount = 0
            var failCount = 0
            var firstError: Throwable? = null
            var processedBytes = 0L
            val shreddedIds = mutableSetOf<String>()

            try {
                for (entry in entriesToShred) {
                    var entryBytes = 0L
                    trashManager.shred(entry) { chunk ->
                        entryBytes += chunk
                        _operationProgress.value = OperationProgress(
                            bytesProcessed = (processedBytes + entryBytes.coerceAtMost(entry.sizeBytes)),
                            totalBytes = totalBytes,
                            filesProcessed = successCount,
                            totalFiles = totalFiles,
                            currentFileName = entry.originalName
                        )
                    }.onSuccess {
                        successCount++
                        shreddedIds.add(entry.id)
                    }.onFailure { err ->
                        failCount++
                        if (firstError == null) firstError = err
                    }
                    processedBytes += entry.sizeBytes
                    _operationProgress.value = OperationProgress(
                        bytesProcessed = processedBytes,
                        totalBytes = totalBytes,
                        filesProcessed = successCount,
                        totalFiles = totalFiles,
                        currentFileName = entry.originalName
                    )
                }

                _selectedIds.value = _selectedIds.value - shreddedIds
                val msg = when {
                    failCount == 0 -> "Permanently shredded $successCount file(s)"
                    successCount > 0 -> "Shredded $successCount file(s); $failCount failed: ${firstError?.localizedMessage ?: "Unknown error"}"
                    else -> "Failed to shred selected items: ${firstError?.localizedMessage ?: "Unknown error"}"
                }
                _userMessage.tryEmit(msg)
            } catch (_: CancellationException) {
                _selectedIds.value = _selectedIds.value - shreddedIds
                _userMessage.tryEmit("Permanent delete cancelled ($successCount file(s) shredded)")
            } finally {
                _operationProgress.value = null
                _isOperating.value = false
                activeOperationJob = null
            }
        }
    }

    fun emptyTrash() {
        activeOperationJob?.cancel()
        activeOperationJob = viewModelScope.launch {
            _isOperating.value = true
            try {
                trashManager.emptyTrash { progress ->
                    _operationProgress.value = progress
                }.onSuccess { count ->
                    _selectedIds.value = emptySet()
                    _userMessage.tryEmit("Emptied trash ($count items shredded)")
                }.onFailure { err ->
                    _userMessage.tryEmit("Failed to empty trash: ${err.localizedMessage ?: "Unknown error"}")
                }
            } catch (_: CancellationException) {
                _userMessage.tryEmit("Empty trash cancelled")
            } finally {
                _operationProgress.value = null
                _isOperating.value = false
                activeOperationJob = null
            }
        }
    }
}
