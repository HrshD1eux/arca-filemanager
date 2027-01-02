package com.Hrshd1eux.filemanager.core.ruthless

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import com.Hrshd1eux.filemanager.core.actions.QuickActionContext
import com.Hrshd1eux.filemanager.core.actions.QuickActionType
import com.Hrshd1eux.filemanager.core.operations.worker.DeferredArchiveWorker
import com.Hrshd1eux.filemanager.core.storage.model.StorageNode
import com.Hrshd1eux.filemanager.core.storage.util.toStorageNode
import com.Hrshd1eux.filemanager.core.storage.volume.StorageVolumeResolver
import com.Hrshd1eux.filemanager.core.trash.manager.TrashManager
import com.Hrshd1eux.filemanager.core.trash.model.TrashEntry
import com.Hrshd1eux.filemanager.core.trash.shredder.FileShredder
import com.Hrshd1eux.filemanager.core.trash.worker.TrashAutoPurgeWorker
import com.Hrshd1eux.filemanager.testing.TestPayloads
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StorageTrashAndQuickActionRuthlessTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        resetTrashManagerSingleton(null)
    }

    @After
    fun tearDown() {
        resetTrashManagerSingleton(null)
    }

    private fun resetTrashManagerSingleton(replacement: TrashManager?) {
        val field = TrashManager::class.java.getDeclaredField("instance")
        field.isAccessible = true
        field.set(null, replacement)
    }

    // --- StorageNodeMapper ---

    @Test
    fun storageNodeMapper_mapsFileDirectoryHiddenAndNonExistent() {
        val dir = tempFolder.newFolder("my_folder.v2")
        val dirNode = dir.toStorageNode()
        assertTrue(dirNode.isDirectory)
        assertEquals(0L, dirNode.size)
        assertEquals(dir.absolutePath, dirNode.id)
        assertEquals(dir.name, dirNode.name)
        assertFalse(dirNode.isHidden)
        assertEquals(null, dirNode.mimeType)

        val file = tempFolder.newFile("photo.JPG").apply { writeBytes(TestPayloads.deterministicBytes(1234)) }
        val fileNode = file.toStorageNode()
        assertFalse(fileNode.isDirectory)
        assertEquals(1234L, fileNode.size)
        assertFalse(fileNode.isHidden)
        assertEquals("image/jpeg", fileNode.mimeType)

        val hidden = tempFolder.newFile(".env").apply { writeText("SECRET=1") }
        val hiddenNode = hidden.toStorageNode()
        assertTrue(hiddenNode.isHidden)
        assertEquals(8L, hiddenNode.size)

        val missing = File(tempFolder.root, "ghost.txt")
        val missingNode = missing.toStorageNode()
        assertFalse(missingNode.isDirectory)
        assertEquals(0L, missingNode.size)
        assertEquals("ghost.txt", missingNode.name)
    }

    // --- QuickAction ---

    @Test
    fun quickAction_coversEveryContextAndFileTypeAndNullNode() {
        val folderNode = StorageNode("1", "Docs", "/Docs", isDirectory = true)
        val plainNode = StorageNode("2", "notes.txt", "/notes.txt", isDirectory = false)
        val mediaNode = StorageNode("3", "song.mp3", "/song.mp3", isDirectory = false)
        val apkNode = StorageNode("4", "app.APK", "/app.APK", isDirectory = false)
        val zipNode = StorageNode("5", "bundle.zip", "/bundle.zip", isDirectory = false)
        val sevenZNode = StorageNode("6", "backup.7z", "/backup.7z", isDirectory = false)
        val rarNode = StorageNode("7", "old.rar", "/old.rar", isDirectory = false)
        val isoNode = StorageNode("8", "disc.iso", "/disc.iso", isDirectory = false)
        val tarGzNode = StorageNode("9", "src.tar.gz", "/src.tar.gz", isDirectory = false)

        // fromNode resolution
        assertEquals(QuickActionContext.FOLDER, QuickActionContext.fromNode(folderNode))
        assertEquals(QuickActionContext.FILE, QuickActionContext.fromNode(plainNode))
        assertEquals(QuickActionContext.FILE, QuickActionContext.fromNode(mediaNode))
        assertEquals(QuickActionContext.ARCHIVE, QuickActionContext.fromNode(zipNode))
        assertEquals(QuickActionContext.ARCHIVE, QuickActionContext.fromNode(sevenZNode))
        assertEquals(QuickActionContext.ARCHIVE, QuickActionContext.fromNode(rarNode))
        assertEquals(QuickActionContext.ARCHIVE, QuickActionContext.fromNode(isoNode))
        assertEquals(QuickActionContext.ARCHIVE, QuickActionContext.fromNode(tarGzNode))

        // Null node fallback for every context
        for (ctx in QuickActionContext.entries) {
            val actions = ctx.getActions(null)
            assertTrue("Context $ctx must return non-empty actions for null node", actions.isNotEmpty())
        }

        // FOLDER
        assertEquals(
            listOf(
                QuickActionType.OPEN_FOLDER,
                QuickActionType.MOVE,
                QuickActionType.COPY,
                QuickActionType.COMPRESS,
                QuickActionType.ENCRYPT,
                QuickActionType.SHARE
            ),
            QuickActionContext.FOLDER.getActions(folderNode)
        )

        // APK has INSTALL first
        val apkActions = QuickActionContext.FILE.getActions(apkNode)
        assertEquals(QuickActionType.INSTALL, apkActions.first())
        assertTrue(apkActions.contains(QuickActionType.PROPERTIES))

        // Plain & media files omit INSTALL
        assertFalse(QuickActionContext.FILE.getActions(plainNode).contains(QuickActionType.INSTALL))
        assertFalse(QuickActionContext.FILE.getActions(mediaNode).contains(QuickActionType.INSTALL))

        // Writable ZIP includes ADD; read-only archives omit ADD
        assertTrue(QuickActionContext.ARCHIVE.getActions(zipNode).contains(QuickActionType.ADD))
        listOf(sevenZNode, rarNode, isoNode, tarGzNode).forEach { roArchive ->
            val roActions = QuickActionContext.ARCHIVE.getActions(roArchive)
            assertFalse("${roArchive.name} must not offer ADD", roActions.contains(QuickActionType.ADD))
            assertTrue(roActions.contains(QuickActionType.EXTRACT))
            assertTrue(roActions.contains(QuickActionType.TEST))
        }
    }

    // --- TrashAutoPurgeWorker ---

    @Test
    fun trashAutoPurgeWorker_purgesExpiredEntriesAndPreservesFreshEntries() = runTest {
        val trashDir = tempFolder.newFolder("trash_purge_test")
        val now = System.currentTimeMillis()
        val expiredFile = File(trashDir, "expired.bin").apply { writeBytes(TestPayloads.deterministicBytes(512)) }
        val freshFile = File(trashDir, "fresh.bin").apply { writeBytes(TestPayloads.deterministicBytes(256, 0x33)) }
        val freshBytes = freshFile.readBytes()

        val entries = listOf(
            TrashEntry(
                id = "old-1",
                originalPath = "/storage/emulated/0/Download/expired.bin",
                originalName = "expired.bin",
                trashedPath = expiredFile.absolutePath,
                sizeBytes = expiredFile.length(),
                trashedTimestampMillis = now - (40L * 86_400_000L)
            ),
            TrashEntry(
                id = "fresh-1",
                originalPath = "/storage/emulated/0/Download/fresh.bin",
                originalName = "fresh.bin",
                trashedPath = freshFile.absolutePath,
                sizeBytes = freshFile.length(),
                trashedTimestampMillis = now - (2L * 86_400_000L)
            )
        )
        File(trashDir, "trash_index.json").writeText(Json.encodeToString(entries))

        val manager = TrashManager(
            context = context,
            ioDispatcher = StandardTestDispatcher(testScheduler),
            baseTrashDir = trashDir
        )
        resetTrashManagerSingleton(manager)

        val worker = TestListenableWorkerBuilder<TrashAutoPurgeWorker>(context).build()
        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        assertFalse("Expired trashed file must be purged", expiredFile.exists())
        assertTrue("Fresh trashed file must be retained", freshFile.exists())
        assertArrayEquals(freshBytes, freshFile.readBytes())
        assertEquals(1, manager.entries.value.size)
        assertEquals("fresh-1", manager.entries.value.single().id)
    }

    // --- DeferredArchiveWorker ---

    @Test
    fun deferredArchiveWorker_failsSafelyOnMissingOrInvalidInputs() = runTest {
        val noInputWorker = TestListenableWorkerBuilder<DeferredArchiveWorker>(context).build()
        assertEquals(ListenableWorker.Result.failure(), noInputWorker.doWork())

        val missingDestWorker = TestListenableWorkerBuilder<DeferredArchiveWorker>(context)
            .setInputData(workDataOf(DeferredArchiveWorker.KEY_SOURCE_PATHS to arrayOf("/does/not/exist")))
            .build()
        assertEquals(ListenableWorker.Result.failure(), missingDestWorker.doWork())

        val missingSourcesWorker = TestListenableWorkerBuilder<DeferredArchiveWorker>(context)
            .setInputData(
                workDataOf(
                    DeferredArchiveWorker.KEY_SOURCE_PATHS to arrayOf("/no/such/file1", "/no/such/file2"),
                    DeferredArchiveWorker.KEY_DEST_PATH to File(tempFolder.root, "out.zip").absolutePath
                )
            )
            .build()
        assertEquals(ListenableWorker.Result.failure(), missingSourcesWorker.doWork())
    }

    @Test
    fun deferredArchiveWorker_createsZipAndEnqueueWorks() = runTest {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        val src = tempFolder.newFile("payload.txt").apply { writeText("archive me 🚀") }
        val dst = File(tempFolder.root, "result.zip")

        val worker = TestListenableWorkerBuilder<DeferredArchiveWorker>(context)
            .setInputData(
                workDataOf(
                    DeferredArchiveWorker.KEY_SOURCE_PATHS to arrayOf(src.absolutePath),
                    DeferredArchiveWorker.KEY_DEST_PATH to dst.absolutePath
                )
            )
            .build()

        val result = worker.doWork()
        assertTrue(result is ListenableWorker.Result.Success)
        assertTrue(dst.exists())
        assertTrue(dst.length() > 0L)
        ZipFile(dst).use { zf ->
            assertNotNull(zf.getEntry("payload.txt"))
        }

        // Verify enqueueArchiveWork submits a request to WorkManager cleanly
        DeferredArchiveWorker.enqueueArchiveWork(
            context = context,
            sourcePaths = listOf(src.absolutePath),
            destinationPath = File(tempFolder.root, "queued.zip").absolutePath
        )
        assertNotNull(WorkManager.getInstance(context))
    }

    // --- FileShredder ---

    @Test
    fun fileShredder_overwritesFullLengthAndRemovesFileWithoutTempLeftovers() = runTest {
        val dir = tempFolder.newFolder("shred_dir")
        val target = File(dir, "secret.bin").apply {
            writeBytes(TestPayloads.deterministicBytes(TestPayloads.CHUNK_64K + 1234))
        }
        val expectedLength = target.length()
        var processedBytes = 0L

        val result = FileShredder.shred(target, StandardTestDispatcher(testScheduler)) { chunk ->
            processedBytes += chunk
        }

        assertTrue(result.isSuccess)
        assertEquals("Pass 1 must overwrite every single byte before unlink", expectedLength, processedBytes)
        assertFalse(target.exists())
        assertTrue("No scrambled .tmp leftovers should remain", dir.listFiles().isNullOrEmpty())
    }

    @Test
    fun fileShredder_handlesZeroByteMissingReadOnlyAndDirectories() = runTest {
        val dir = tempFolder.newFolder("shred_edge")

        // Missing file
        val missing = File(dir, "missing.txt")
        assertTrue(FileShredder.shred(missing, StandardTestDispatcher(testScheduler)).isSuccess)

        // Zero-byte file
        val zero = File(dir, "zero.bin").apply { writeBytes(ByteArray(0)) }
        assertTrue(FileShredder.shred(zero, StandardTestDispatcher(testScheduler)).isSuccess)
        assertFalse(zero.exists())

        // Read-only file
        val ro = File(dir, "readonly.txt").apply {
            writeText("locked secret")
            setWritable(false)
        }
        assertTrue(FileShredder.shred(ro, StandardTestDispatcher(testScheduler)).isSuccess)
        assertFalse(ro.exists())

        // Nested directory tree
        val tree = File(dir, "nested_tree").apply { mkdirs() }
        File(tree, "sub/a.txt").apply {
            parentFile?.mkdirs()
            writeText("aaa")
        }
        File(tree, "b.bin").apply { writeBytes(TestPayloads.deterministicBytes(4096)) }
        assertTrue(FileShredder.shred(tree, StandardTestDispatcher(testScheduler)).isSuccess)
        assertFalse(tree.exists())
    }

    @Test
    fun fileShredder_symlinkNeverShredsExternalTarget() = runTest {
        val externalDir = tempFolder.newFolder("external_precious")
        val externalTarget = File(externalDir, "precious.txt")
        val sentinel = "DO_NOT_DESTROY_EXTERNAL_TARGET_12345".toByteArray()
        externalTarget.writeBytes(sentinel)

        val linkDir = tempFolder.newFolder("link_zone")
        val link = File(linkDir, "evil_link.txt")
        val created = TestPayloads.tryCreateSymlink(link, externalTarget)
        assumeTrue("OS denied symlink creation without elevated privilege", created)

        FileShredder.shred(link, StandardTestDispatcher(testScheduler))

        assertTrue("CRITICAL: Symlink shred must NEVER destroy external target!", externalTarget.exists())
        assertArrayEquals(
            "CRITICAL: Symlink shred must NEVER overwrite external target bytes!",
            sentinel,
            externalTarget.readBytes()
        )
    }

    // --- StorageVolumeResolver ---

    @Test
    fun storageVolumeResolver_returnsValidPrimaryWithoutDuplicatesOrNegativeStats() = runTest {
        val volumes = StorageVolumeResolver.resolveVolumes(context, StandardTestDispatcher(testScheduler))
        assertTrue("Must always include primary internal storage", volumes.isNotEmpty())
        val primary = volumes.first()
        assertTrue(primary.isPrimary)
        assertFalse(primary.isRemovable)
        assertEquals(volumes.map { it.path }.distinct().size, volumes.size)
        volumes.forEach { vol ->
            assertTrue("totalBytes must be >= 0", vol.totalBytes >= 0L)
            assertTrue("freeBytes must be >= 0", vol.freeBytes >= 0L)
            assertTrue("usedBytes must be >= 0", vol.usedBytes >= 0L)
        }
    }
}
