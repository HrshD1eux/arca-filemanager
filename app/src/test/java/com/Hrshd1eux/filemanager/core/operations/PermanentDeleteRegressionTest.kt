package com.Hrshd1eux.filemanager.core.operations

import com.Hrshd1eux.filemanager.core.network.bridge.NetworkStorageOperator
import com.Hrshd1eux.filemanager.core.operations.engine.FileOperationEngine
import com.Hrshd1eux.filemanager.core.operations.model.OperationProgress
import com.Hrshd1eux.filemanager.core.operations.model.OperationResult
import com.Hrshd1eux.filemanager.core.storage.model.StorageNode
import com.Hrshd1eux.filemanager.core.storage.provider.LocalFileSystemProvider
import com.Hrshd1eux.filemanager.core.trash.shredder.FileShredder
import com.Hrshd1eux.filemanager.feature.browser.FileBrowserViewModel
import com.Hrshd1eux.filemanager.feature.category.CategoryRepository
import com.Hrshd1eux.filemanager.feature.category.CategoryViewModel
import com.Hrshd1eux.filemanager.feature.viewer.unified.UnifiedPreviewViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class PermanentDeleteRegressionTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var rootDir: File
    private lateinit var engine: FileOperationEngine

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        rootDir = tempFolder.newFolder("perm_delete_root")
        engine = FileOperationEngine(ioDispatcher = testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun fileShredder_deletesReadOnlyFileInWritableDirectory() = runTest(testDispatcher) {
        val roFile = File(rootDir, "readonly_secret.bin").apply {
            writeBytes(ByteArray(8 * 1024) { 0x5A })
            setReadOnly()
        }

        val result = FileShredder.shred(roFile, testDispatcher)

        assertTrue("Expected read-only file shred to succeed", result.isSuccess)
        assertFalse("Read-only file should be permanently deleted", roFile.exists())
    }

    @Test
    fun fileShredder_cancelledCoroutineThrowsCancellationException() = runTest(testDispatcher) {
        val file = File(rootDir, "cancel_target.bin").apply {
            writeBytes(ByteArray(64 * 1024) { 1 })
        }
        val cancelledJob = Job().apply { cancel() }

        var caughtCancellation = false
        try {
            withContext(testDispatcher + cancelledJob) {
                FileShredder.shred(file, testDispatcher)
            }
        } catch (_: CancellationException) {
            caughtCancellation = true
        }

        assertTrue("CancellationException must propagate from FileShredder.shred", caughtCancellation)
    }

    @Test
    fun fileOperationEngine_deleteEmptyTargetsReturnsZeroSuccess() = runTest(testDispatcher) {
        val progressHistory = mutableListOf<OperationProgress>()
        val result = engine.delete(
            targets = emptyList(),
            onProgress = { progressHistory.add(it) }
        )

        val op = result.getOrNull()
        assertTrue(op is OperationResult.Success)
        assertEquals(0, (op as OperationResult.Success).filesProcessed)
        assertEquals(0L, op.bytesProcessed)
    }

    @Test
    fun fileOperationEngine_deleteStreamsInitialAndChunkProgressAndDeletesFile() = runTest(testDispatcher) {
        val payloadSize = 160 * 1024
        val largeFile = File(rootDir, "stream_progress.dat").apply {
            writeBytes(ByteArray(payloadSize) { (it % 251).toByte() })
        }
        val node = largeFile.toNode()
        val progressHistory = mutableListOf<OperationProgress>()

        val result = engine.delete(
            targets = listOf(node),
            onProgress = { progressHistory.add(it) }
        )

        val op = result.getOrNull()
        assertTrue("Expected Success result, got $op", op is OperationResult.Success)
        assertEquals(1, (op as OperationResult.Success).filesProcessed)
        assertFalse(largeFile.exists())
        assertTrue("Expected initial and chunked progress updates", progressHistory.size >= 2)
        assertEquals(1, progressHistory.first().totalFiles)
        assertEquals(payloadSize.toLong(), progressHistory.first().totalBytes)
        assertEquals(largeFile.name, progressHistory.first().currentFileName)
        assertTrue(
            "Expected intermediate positive byte progress",
            progressHistory.any { it.bytesProcessed > 0L }
        )
        assertEquals(1, progressHistory.last().filesProcessed)
    }

    @Test
    fun fileOperationEngine_deleteNestedDirectoryDeletesAllContents() = runTest(testDispatcher) {
        val parentDir = File(rootDir, "FolderToDelete").apply { mkdir() }
        val nestedDir = File(parentDir, "Nested").apply { mkdir() }
        File(parentDir, "a.txt").writeText("alpha")
        File(nestedDir, "b.txt").writeText("bravo")
        File(nestedDir, "c.txt").writeText("charlie")

        val result = engine.delete(targets = listOf(parentDir.toNode()))

        val op = result.getOrNull()
        assertTrue(op is OperationResult.Success)
        assertEquals(1, (op as OperationResult.Success).filesProcessed)
        assertFalse(parentDir.exists())
    }

    @Test
    fun fileOperationEngine_deleteRemoteMissingProviderReturnsFailure() = runTest(testDispatcher) {
        val remoteOperator = NetworkStorageOperator(providerResolver = { null })
        val remoteEngine = FileOperationEngine(
            ioDispatcher = testDispatcher,
            remoteOperator = remoteOperator
        )
        val remoteNode = StorageNode(
            id = "smb://missing-nas/confidential.pdf",
            name = "confidential.pdf",
            path = "/confidential.pdf",
            uriString = "smb://missing-nas/confidential.pdf",
            size = 4096L,
            isDirectory = false
        )

        val result = remoteEngine.delete(targets = listOf(remoteNode))
        val op = result.getOrNull()

        assertTrue(
            "Expected failure result or OperationResult.Failure for unregistered remote share",
            result.isFailure || op is OperationResult.Failure
        )
    }

    @Test
    fun fileBrowserViewModel_startDeletePermanentDeletesClearsSelectionAndEmitsMessage() = runTest(testDispatcher) {
        val f1 = File(rootDir, "doc1.txt").apply { writeText("first") }
        val f2 = File(rootDir, "doc2.txt").apply { writeText("second") }
        val n1 = f1.toNode()
        val n2 = f2.toNode()

        val provider = LocalFileSystemProvider(
            rootDirectory = rootDir,
            displayName = "Test Storage",
            ioDispatcher = testDispatcher
        )
        val viewModel = FileBrowserViewModel(
            storageProvider = provider,
            ioDispatcher = testDispatcher,
            operationEngine = engine
        )

        val messages = mutableListOf<String>()
        val msgJob = launch(start = CoroutineStart.UNDISPATCHED) { viewModel.userMessage.collect { messages.add(it) } }

        viewModel.loadDirectory(rootDir.absolutePath, hasPermission = true)
        advanceUntilIdle()
        viewModel.toggleSelection(n1.id)
        viewModel.toggleSelection(n2.id)
        assertEquals(2, viewModel.selectedNodeIds.value.size)

        viewModel.startDelete(targets = listOf(n1, n2), permanent = true, hasPermission = true)
        advanceUntilIdle()

        assertFalse(f1.exists())
        assertFalse(f2.exists())
        assertTrue("Selection must clear after successful delete", viewModel.selectedNodeIds.value.isEmpty())
        assertTrue("Expected permanent delete feedback message", messages.isNotEmpty())
        msgJob.cancel()
    }

    @Test
    fun fileBrowserViewModel_startDeleteEmptyTargetsEmitsFeedback() = runTest(testDispatcher) {
        val provider = LocalFileSystemProvider(
            rootDirectory = rootDir,
            displayName = "Test Storage",
            ioDispatcher = testDispatcher
        )
        val viewModel = FileBrowserViewModel(
            storageProvider = provider,
            ioDispatcher = testDispatcher,
            operationEngine = engine
        )

        val messages = mutableListOf<String>()
        val msgJob = launch(start = CoroutineStart.UNDISPATCHED) { viewModel.userMessage.collect { messages.add(it) } }

        viewModel.startDelete(targets = emptyList(), permanent = true, hasPermission = true)
        advanceUntilIdle()

        assertTrue("Expected feedback when deleting empty target list", messages.isNotEmpty())
        msgJob.cancel()
    }

    @Test
    fun categoryViewModel_deleteSelectedPermanentDeletesClearsSelectionAndEmitsMessage() = runTest(testDispatcher) {
        val img = File(rootDir, "sample.jpg").apply { writeBytes(ByteArray(4096) { 7 }) }
        val node = img.toNode()
        val repo = CategoryRepository(ioDispatcher = testDispatcher)
        val viewModel = CategoryViewModel(
            repository = repo,
            operationEngine = engine,
            ioDispatcher = testDispatcher
        )

        val messages = mutableListOf<String>()
        val msgJob = launch(start = CoroutineStart.UNDISPATCHED) { viewModel.userMessage.collect { messages.add(it) } }
        var callbackResult: Boolean? = null

        viewModel.toggleSelection(node)
        viewModel.deleteSelected(permanent = true) { callbackResult = it }
        advanceUntilIdle()

        assertEquals(true, callbackResult)
        assertFalse(img.exists())
        assertTrue(viewModel.selectedNodes.value.isEmpty())
        assertTrue(
            "Expected permanent delete confirmation message, got $messages",
            messages.any { it.contains("Permanently deleted") }
        )
        msgJob.cancel()
    }

    @Test
    fun categoryViewModel_deleteSelectedFailureKeepsSelectionAndEmitsError() = runTest(testDispatcher) {
        val failingOperator = NetworkStorageOperator(providerResolver = { null })
        val failingEngine = FileOperationEngine(
            ioDispatcher = testDispatcher,
            remoteOperator = failingOperator
        )
        val repo = CategoryRepository(ioDispatcher = testDispatcher)
        val viewModel = CategoryViewModel(
            repository = repo,
            operationEngine = failingEngine,
            ioDispatcher = testDispatcher
        )

        val remoteNode = StorageNode(
            id = "smb://missing-nas/photo.jpg",
            name = "photo.jpg",
            path = "/photo.jpg",
            uriString = "smb://missing-nas/photo.jpg",
            size = 1024L
        )
        val messages = mutableListOf<String>()
        val msgJob = launch(start = CoroutineStart.UNDISPATCHED) { viewModel.userMessage.collect { messages.add(it) } }
        var callbackResult: Boolean? = null

        viewModel.toggleSelection(remoteNode)
        viewModel.deleteSelected(permanent = true) { callbackResult = it }
        advanceUntilIdle()

        assertEquals(false, callbackResult)
        assertEquals(
            "Selection must stay intact when permanent delete fails",
            setOf(remoteNode),
            viewModel.selectedNodes.value
        )
        assertTrue("Expected error message on failure, got $messages", messages.isNotEmpty())
        msgJob.cancel()
    }

    @Test
    fun categoryViewModel_deleteSinglePermanentShredsReadOnlyFileAndEmitsMessage() = runTest(testDispatcher) {
        val roFile = File(rootDir, "ro_single.apk").apply {
            writeBytes(ByteArray(2048) { 3 })
            setReadOnly()
        }
        val repo = CategoryRepository(ioDispatcher = testDispatcher)
        val viewModel = CategoryViewModel(
            repository = repo,
            operationEngine = engine,
            ioDispatcher = testDispatcher
        )

        val messages = mutableListOf<String>()
        val msgJob = launch(start = CoroutineStart.UNDISPATCHED) { viewModel.userMessage.collect { messages.add(it) } }
        var callbackResult: Boolean? = null

        viewModel.deleteSingle(roFile.toNode(), permanent = true) { callbackResult = it }
        advanceUntilIdle()

        assertEquals(true, callbackResult)
        assertFalse(roFile.exists())
        assertTrue(messages.any { it.contains("Permanently deleted") })
        msgJob.cancel()
    }

    @Test
    fun unifiedPreviewViewModel_deleteCurrentPermanentShredsReadOnlyFile() = runTest(testDispatcher) {
        val roText = File(rootDir, "notes.txt").apply {
            writeText("confidential text")
            setReadOnly()
        }
        val viewModel = UnifiedPreviewViewModel(
            categoryRepository = CategoryRepository(ioDispatcher = testDispatcher),
            operationEngine = engine,
            ioDispatcher = testDispatcher
        )

        viewModel.initialize(
            initialPath = roText.absolutePath,
            directoryPath = rootDir.absolutePath
        )
        advanceUntilIdle()

        var dismissed = false
        viewModel.deleteCurrent(permanent = true) { dismissed = true }
        advanceUntilIdle()

        assertFalse("Read-only preview file should be permanently deleted", roText.exists())
        assertTrue("Viewer should dismiss when last file is deleted", dismissed)
    }

    private fun File.toNode(): StorageNode {
        return StorageNode(
            id = absolutePath,
            name = name,
            path = absolutePath,
            size = if (isDirectory) 0L else length(),
            lastModified = lastModified(),
            isDirectory = isDirectory
        )
    }
}
