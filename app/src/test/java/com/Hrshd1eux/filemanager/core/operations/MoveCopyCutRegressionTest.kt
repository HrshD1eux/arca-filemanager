package com.Hrshd1eux.filemanager.core.operations

import com.Hrshd1eux.filemanager.core.operations.clipboard.OperationClipboard
import com.Hrshd1eux.filemanager.core.operations.clipboard.StagedTransferType
import com.Hrshd1eux.filemanager.core.operations.engine.FileOperationEngine
import com.Hrshd1eux.filemanager.core.operations.model.ConflictResolution
import com.Hrshd1eux.filemanager.core.operations.model.OperationResult
import com.Hrshd1eux.filemanager.core.storage.model.StorageNode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class MoveCopyCutRegressionTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var engine: FileOperationEngine
    private lateinit var rootDir: File

    @Before
    fun setUp() {
        rootDir = tempFolder.newFolder("storage")
        engine = FileOperationEngine(ioDispatcher = testDispatcher)
        OperationClipboard.clear()
    }

    @After
    fun tearDown() {
        OperationClipboard.clear()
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
    fun `directory copy respects RENAME_AUTO SKIP CANCEL and OVERWRITE conflicts`() = runTest(testDispatcher) {
        val srcParent = File(rootDir, "src").apply { mkdirs() }
        val dstParent = File(rootDir, "dst").apply { mkdirs() }
        val srcFolder = File(srcParent, "Docs").apply { mkdirs() }
        File(srcFolder, "notes.txt").writeText("NEW_VERSION")

        val existingDstFolder = File(dstParent, "Docs").apply { mkdirs() }
        File(existingDstFolder, "notes.txt").writeText("OLD_VERSION")

        // 1. SKIP leaves existing folder & file untouched
        val skipRes = engine.copy(
            sources = listOf(srcFolder.toNode()),
            destinationDir = dstParent.toNode(),
            conflictResolution = ConflictResolution.SKIP
        ).getOrThrow()
        assertTrue(skipRes is OperationResult.Success)
        assertEquals("OLD_VERSION", File(existingDstFolder, "notes.txt").readText())
        assertFalse(File(dstParent, "Docs (1)").exists())

        // 2. CANCEL returns Cancelled cleanly
        val cancelRes = engine.copy(
            sources = listOf(srcFolder.toNode()),
            destinationDir = dstParent.toNode(),
            conflictResolution = ConflictResolution.CANCEL
        ).getOrThrow()
        assertTrue(cancelRes is OperationResult.Cancelled)
        assertEquals("OLD_VERSION", File(existingDstFolder, "notes.txt").readText())

        // 3. RENAME_AUTO creates "Docs (1)" cleanly
        val renameRes = engine.copy(
            sources = listOf(srcFolder.toNode()),
            destinationDir = dstParent.toNode(),
            conflictResolution = ConflictResolution.RENAME_AUTO
        ).getOrThrow()
        assertTrue(renameRes is OperationResult.Success)
        val renamedCopy = File(dstParent, "Docs (1)")
        assertTrue("RENAME_AUTO folder copy must create 'Docs (1)'", renamedCopy.exists() && renamedCopy.isDirectory)
        assertEquals("NEW_VERSION", File(renamedCopy, "notes.txt").readText())
        assertEquals("OLD_VERSION", File(existingDstFolder, "notes.txt").readText())

        // 4. OVERWRITE merges & overwrites inside existing folder
        val overwriteRes = engine.copy(
            sources = listOf(srcFolder.toNode()),
            destinationDir = dstParent.toNode(),
            conflictResolution = ConflictResolution.OVERWRITE
        ).getOrThrow()
        assertTrue(overwriteRes is OperationResult.Success)
        assertEquals("NEW_VERSION", File(existingDstFolder, "notes.txt").readText())
    }

    @Test
    fun `move rejects moving item into same parent folder without deleting or duplicating`() = runTest(testDispatcher) {
        val folder = File(rootDir, "Downloads").apply { mkdirs() }
        val file = File(folder, "report.pdf").apply { writeText("PDF_BYTES") }
        val subFolder = File(folder, "Nested").apply { mkdirs() }

        val fileErr = engine.move(
            sources = listOf(file.toNode()),
            destinationDir = folder.toNode()
        ).exceptionOrNull()
        assertNotNull("Moving file to its current parent must fail cleanly", fileErr)
        assertTrue(fileErr is IllegalArgumentException)
        assertTrue(fileErr!!.message!!.contains("already in this folder"))
        assertTrue("Original file must remain intact", file.exists())
        assertFalse("Duplicate must not be created", File(folder, "report (1).pdf").exists())

        val dirErr = engine.move(
            sources = listOf(subFolder.toNode()),
            destinationDir = folder.toNode()
        ).exceptionOrNull()
        assertNotNull(dirErr)
        assertTrue(subFolder.exists())
    }

    @Test
    fun `cut and copy clipboard operations stage and execute cleanly`() = runTest(testDispatcher) {
        val dirA = File(rootDir, "A").apply { mkdirs() }
        val dirB = File(rootDir, "B").apply { mkdirs() }
        val file = File(dirA, "clip.txt").apply { writeText("CLIP_DATA") }

        // Stage COPY
        OperationClipboard.stage(listOf(file.toNode()), StagedTransferType.COPY, "A")
        val copyStaged = OperationClipboard.stagedTransfer.value
        assertNotNull(copyStaged)
        assertEquals(StagedTransferType.COPY, copyStaged!!.type)

        val copyResult = engine.copy(copyStaged.sources, dirB.toNode()).getOrThrow()
        assertTrue(copyResult is OperationResult.Success)
        OperationClipboard.clear()
        assertNull(OperationClipboard.stagedTransfer.value)
        assertTrue(file.exists())
        assertEquals("CLIP_DATA", File(dirB, "clip.txt").readText())

        // Stage CUT (MOVE)
        val cutFile = File(dirA, "cut_me.txt").apply { writeText("CUT_DATA") }
        OperationClipboard.stage(listOf(cutFile.toNode()), StagedTransferType.MOVE, "A")
        val moveStaged = OperationClipboard.stagedTransfer.value!!
        assertEquals(StagedTransferType.MOVE, moveStaged.type)

        val moveResult = engine.move(moveStaged.sources, dirB.toNode()).getOrThrow()
        assertTrue(moveResult is OperationResult.Success)
        OperationClipboard.clear()
        assertFalse("Cut source file must be removed after paste", cutFile.exists())
        assertEquals("CUT_DATA", File(dirB, "cut_me.txt").readText())
    }
}
