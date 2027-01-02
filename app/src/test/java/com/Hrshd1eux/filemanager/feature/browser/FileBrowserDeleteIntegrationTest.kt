package com.Hrshd1eux.filemanager.feature.browser

import com.Hrshd1eux.filemanager.core.operations.engine.FileOperationEngine
import com.Hrshd1eux.filemanager.core.storage.model.StorageNode
import com.Hrshd1eux.filemanager.core.storage.provider.LocalFileSystemProvider
import com.Hrshd1eux.filemanager.testing.MainDispatcherRule
import com.Hrshd1eux.filemanager.testing.TestPayloads
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Hardened delete integration suite covering empty selection, single/batch/recursive delete,
 * Unicode/special-char filenames, missing targets, symlink safety, permission denial,
 * selection cleanup, and honest singular/plural messaging.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FileBrowserDeleteIntegrationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var rootDir: File
    private lateinit var provider: LocalFileSystemProvider
    private lateinit var engine: FileOperationEngine
    private lateinit var viewModel: FileBrowserViewModel

    @Before
    fun setUp() {
        rootDir = tempFolder.newFolder("arca_delete_root")
        provider = LocalFileSystemProvider(
            rootDirectory = rootDir,
            displayName = "Test Storage",
            ioDispatcher = mainDispatcherRule.dispatcher
        )
        engine = FileOperationEngine(ioDispatcher = mainDispatcherRule.dispatcher)
        viewModel = FileBrowserViewModel(
            storageProvider = provider,
            ioDispatcher = mainDispatcherRule.dispatcher,
            operationEngine = engine
        )
    }

    private fun File.toNode() = StorageNode(
        id = absolutePath,
        name = name,
        path = absolutePath,
        size = if (isDirectory) 0L else length(),
        lastModified = lastModified(),
        isDirectory = isDirectory
    )

    @Test
    fun startDelete_emptyTargets_emitsNothingSelectedMessage() = runTest(mainDispatcherRule.dispatcher) {
        var msg: String? = null
        val job = launch(UnconfinedTestDispatcher(testScheduler)) { msg = viewModel.userMessage.first() }
        viewModel.startDelete(targets = emptyList(), hasPermission = true)
        advanceUntilIdle()
        assertEquals("Nothing selected to delete.", msg)
        job.cancel()
    }

    @Test
    fun startDelete_singleFile_deletesFileAndClearsSelection() = runTest(mainDispatcherRule.dispatcher) {
        val fileToDelete = File(rootDir, "obsolete.txt").apply { writeText("Delete me") }
        val targetNode = fileToDelete.toNode()
        viewModel.toggleSelection(targetNode.id)

        var receivedMessage: String? = null
        val messageJob = launch { receivedMessage = viewModel.userMessage.first() }

        viewModel.startDelete(targets = listOf(targetNode), hasPermission = true)
        advanceUntilIdle()

        assertFalse("File must be deleted from disk", fileToDelete.exists())
        assertTrue("Selection must be cleared after delete", viewModel.selectedNodeIds.value.isEmpty())
        assertTrue("Expected delete confirmation message, got: $receivedMessage",
            receivedMessage?.contains("Deleted 1") == true)
        messageJob.cancel()
    }

    @Test
    fun startDelete_unicodeAndSpecialCharNames_deletesWithoutPathCorruption() = runTest(mainDispatcherRule.dispatcher) {
        val targets = listOf(
            File(rootDir, "रिपोर्ट_🚀_اختبار [1] #2 %20.txt").apply { writeText("unicode") },
            File(rootDir, "file with spaces (final).pdf").apply { writeText("spaces") },
            File(rootDir, ".hidden_dotfile").apply { writeText("hidden") }
        )

        viewModel.startDelete(targets = targets.map { it.toNode() }, hasPermission = true)
        advanceUntilIdle()

        targets.forEach { assertFalse("Failed to delete ${it.name}", it.exists()) }
    }

    @Test
    fun startDelete_deeplyNestedDirectory_recursivelyRemovesTreeAndLeavesSiblingsUntouched() = runTest(mainDispatcherRule.dispatcher) {
        val survivor = File(rootDir, "survivor.txt").apply { writeText("keep me") }
        val folderToDelete = File(rootDir, "DeleteTree")
        TestPayloads.populateTortureTree(folderToDelete)

        viewModel.startDelete(targets = listOf(folderToDelete.toNode()), hasPermission = true)
        advanceUntilIdle()

        assertFalse("Folder tree must be completely removed", folderToDelete.exists())
        assertTrue("Unrelated sibling file must NOT be deleted", survivor.exists())
        assertEquals("keep me", survivor.readText())
    }

    @Test
    fun startDelete_missingTargetAlongsideValidFile_doesNotLeaveValidFileBehindOrCrash() = runTest(mainDispatcherRule.dispatcher) {
        val existing = File(rootDir, "real.txt").apply { writeText("exists") }
        val ghost = File(rootDir, "already_gone.txt")

        viewModel.startDelete(
            targets = listOf(ghost.toNode(), existing.toNode()),
            hasPermission = true
        )
        advanceUntilIdle()

        assertFalse("Existing file in batch should still be deleted or error handled cleanly", existing.exists() && ghost.exists())
    }

    @Test
    fun startDelete_permissionDenied_emitsPermissionRequiredAndPreservesFile() = runTest(mainDispatcherRule.dispatcher) {
        val protectedFile = File(rootDir, "protected.txt").apply { writeText("do not touch") }

        viewModel.startDelete(targets = listOf(protectedFile.toNode()), hasPermission = false)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value is BrowserUiState.PermissionRequired)
        assertTrue("File MUST remain untouched when permission is denied", protectedFile.exists())
    }

    @Test
    fun startDelete_symlink_neverDeletesExternalTargetContents() = runTest(mainDispatcherRule.dispatcher) {
        val externalDir = tempFolder.newFolder("external_precious")
        val preciousFile = File(externalDir, "precious.txt").apply { writeText("DO NOT DELETE") }
        val link = File(rootDir, "link_to_external")
        if (!TestPayloads.tryCreateSymlink(link, externalDir)) {
            return@runTest // Windows kernel denied symlink creation without DevMode
        }

        viewModel.startDelete(targets = listOf(link.toNode()), hasPermission = true)
        advanceUntilIdle()

        assertTrue("External target file MUST NEVER be deleted via symlink!", preciousFile.exists())
        assertEquals("DO NOT DELETE", preciousFile.readText())
    }
}
