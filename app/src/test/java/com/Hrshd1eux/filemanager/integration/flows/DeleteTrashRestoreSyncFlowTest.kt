package com.Hrshd1eux.filemanager.integration.flows

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.Hrshd1eux.filemanager.core.favorites.repository.FavoritesRepository
import com.Hrshd1eux.filemanager.core.operations.clipboard.OperationClipboard
import com.Hrshd1eux.filemanager.core.operations.clipboard.StagedTransferType
import com.Hrshd1eux.filemanager.core.recents.repository.RecentsRepository
import com.Hrshd1eux.filemanager.core.storage.model.StorageNode
import com.Hrshd1eux.filemanager.core.trash.manager.TrashManager
import com.Hrshd1eux.filemanager.core.trash.model.TrashEntry
import com.Hrshd1eux.filemanager.core.trash.shredder.FileShredder
import com.Hrshd1eux.filemanager.core.trash.util.TrashFilter
import com.Hrshd1eux.filemanager.testing.MainDispatcherRule
import com.Hrshd1eux.filemanager.testing.TestPayloads
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Tier 1/2 interconnected torture flow:
 * Files/dirs -> Favorites & Recents & OperationClipboard -> TrashManager.moveToTrash
 * -> Restore (normal, deleted-parent recreation, conflict collision suffix)
 * -> Permanent shred / FileShredder -> Retention boundary (expired vs fresh vs never).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DeleteTrashRestoreSyncFlowTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var context: Context
    private lateinit var workDir: File
    private lateinit var trashDir: File
    private lateinit var trashManager: TrashManager
    private lateinit var favoritesRepo: FavoritesRepository
    private lateinit var recentsRepo: RecentsRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("arca_favorites_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("arca_recents_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        OperationClipboard.clear()

        workDir = tempFolder.newFolder("work")
        trashDir = File(tempFolder.root, ".arca_trash")
        trashManager = TrashManager(
            context = context,
            ioDispatcher = mainDispatcherRule.dispatcher,
            baseTrashDir = trashDir
        )
        favoritesRepo = FavoritesRepository(context)
        recentsRepo = RecentsRepository(context)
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
        isDirectory = isDirectory,
        mimeType = if (isDirectory) null else "application/octet-stream"
    )

    @Test
    fun fullLifecycle_favoriteRecentClipboard_trash_createsNoMediaAndHandlesStaleRefs() =
        runTest(mainDispatcherRule.dispatcher) {
            val payload = TestPayloads.deterministicBytes(TestPayloads.CHUNK_64K + 13, 0x33)
            val file = File(workDir, "report_रिपोर्ट.bin").apply { writeBytes(payload) }
            val dir = File(workDir, "project_dir").apply { mkdirs() }
            val nestedFile = File(dir, "notes.txt").apply { writeText("nested notes") }

            val fileNode = file.toNode()
            val dirNode = dir.toNode()

            favoritesRepo.addFavorite(fileNode)
            favoritesRepo.addFavorite(dirNode)
            recentsRepo.recordAccess(fileNode)
            recentsRepo.recordAccess(nestedFile.toNode())
            OperationClipboard.stage(listOf(fileNode, dirNode), StagedTransferType.COPY, "Work")

            assertTrue(favoritesRepo.isFavorite(file.absolutePath))
            assertTrue(OperationClipboard.hasStagedItems())

            val fileEntry = trashManager.moveToTrash(fileNode).getOrThrow()
            val dirEntry = trashManager.moveToTrash(dirNode).getOrThrow()

            // Verify trash directory & .nomedia isolation
            assertTrue("Trash dir must exist", trashDir.exists())
            assertTrue(".nomedia must exist inside .arca_trash", File(trashDir, ".nomedia").exists())
            assertTrue("trash_index.json must be persisted", File(trashDir, "trash_index.json").exists())

            // Verify originals are gone and trashed copies exist
            assertFalse("Original file must be moved out", file.exists())
            assertFalse("Original directory must be moved out", dir.exists())
            assertTrue("Trashed file must exist", File(fileEntry.trashedPath).exists())
            assertTrue("Trashed dir must exist", File(dirEntry.trashedPath).exists())
            assertTrue("TrashFilter must recognize trashed file", TrashFilter.isTrashed(File(fileEntry.trashedPath)))

            // Stale Favorites / Recents / Clipboard remain queryable without throwing
            assertTrue(favoritesRepo.isFavorite(file.absolutePath))
            assertEquals(2, recentsRepo.recents.value.size)
            assertEquals(2, OperationClipboard.stagedTransfer.value?.sources?.size)

            // Restore both items and verify byte-for-byte identity
            trashManager.restore(fileEntry).getOrThrow()
            trashManager.restore(dirEntry).getOrThrow()

            assertTrue(file.exists())
            assertArrayEquals(payload, file.readBytes())
            assertTrue(nestedFile.exists())
            assertEquals("nested notes", nestedFile.readText())
            assertTrue("Trash entries list must be empty after restore", trashManager.entries.value.isEmpty())
        }

    @Test
    fun restore_deletedParentDirectory_recreatesHierarchyAndRestoresExactBytes() =
        runTest(mainDispatcherRule.dispatcher) {
            val parent = File(workDir, "ephemeral/sub/nested").apply { mkdirs() }
            val original = File(parent, "secret.dat").apply {
                writeBytes(TestPayloads.deterministicBytes(4096, 0x44))
            }
            val expectedBytes = original.readBytes()

            val entry = trashManager.moveToTrash(original.toNode()).getOrThrow()
            assertFalse(original.exists())

            // Wipe the entire parent chain before restoring
            File(workDir, "ephemeral").deleteRecursively()
            assertFalse(parent.exists())

            trashManager.restore(entry).getOrThrow()

            assertTrue("Parent directory chain must be recreated on restore", parent.exists())
            assertTrue("Restored file must exist", original.exists())
            assertArrayEquals(expectedBytes, original.readBytes())
        }

    @Test
    fun restore_conflictAtOriginalPath_appendsRestoredSuffixAndPreservesBothFiles() =
        runTest(mainDispatcherRule.dispatcher) {
            val original = File(workDir, "notes.txt").apply { writeText("OLD_TRASHED_CONTENT") }
            val entry = trashManager.moveToTrash(original.toNode()).getOrThrow()

            // Create conflicting file at exact original path
            original.writeText("NEW_CURRENT_CONTENT")

            trashManager.restore(entry).getOrThrow()

            assertEquals("Existing file at original path must remain untouched", "NEW_CURRENT_CONTENT", original.readText())
            val restored = File(workDir, "notes (Restored 1).txt")
            assertTrue("Restored collision copy must exist as '${restored.name}'", restored.exists())
            assertEquals("OLD_TRASHED_CONTENT", restored.readText())

            // Second conflict at same name must increment to (Restored 2)
            val second = File(workDir, "notes.txt")
            val tempSource = File(workDir, "temp_holder.txt").apply { writeText("THIRD_CONTENT") }
            val secondEntry = trashManager.moveToTrash(tempSource.toNode()).getOrThrow()
                .copy(originalPath = second.absolutePath, originalName = second.name)
            trashManager.restore(secondEntry).getOrThrow()

            val restored2 = File(workDir, "notes (Restored 2).txt")
            assertTrue("Second collision copy must increment to (Restored 2)", restored2.exists())
            assertEquals("THIRD_CONTENT", restored2.readText())
        }

    @Test
    fun permanentShred_andEmptyTrash_destroyBytesAndTrackProgress() =
        runTest(mainDispatcherRule.dispatcher) {
            val f1 = File(workDir, "shred1.bin").apply { writeBytes(TestPayloads.deterministicBytes(10_000, 0x01)) }
            val f2 = File(workDir, "shred2.bin").apply { writeBytes(TestPayloads.deterministicBytes(20_000, 0x02)) }
            val emptyFile = File(workDir, "zero.bin").apply { writeBytes(ByteArray(0)) }

            val e1 = trashManager.moveToTrash(f1.toNode()).getOrThrow()
            trashManager.moveToTrash(f2.toNode()).getOrThrow()
            trashManager.moveToTrash(emptyFile.toNode()).getOrThrow()

            var bytesReported = 0L
            trashManager.shred(e1) { chunk -> bytesReported += chunk }.getOrThrow()
            assertFalse("Shredded entry file must not exist", File(e1.trashedPath).exists())
            assertTrue("Shredder must report overwritten bytes", bytesReported >= 10_000L)
            assertEquals(2, trashManager.entries.value.size)

            val progressEvents = mutableListOf<Int>()
            val emptiedCount = trashManager.emptyTrash { progress ->
                progressEvents.add(progress.filesProcessed)
            }.getOrThrow()

            assertEquals(2, emptiedCount)
            assertTrue(trashManager.entries.value.isEmpty())
            assertTrue("Progress callbacks should reach 2 files processed", progressEvents.contains(2))
        }

    @Test
    fun fileShredder_directDirectoryAndMissingFile_isSafeAndThorough() =
        runTest(mainDispatcherRule.dispatcher) {
            val dir = File(workDir, "shred_dir")
            TestPayloads.populateTortureTree(dir)
            val sibling = File(workDir, "keep_sibling.txt").apply { writeText("intact") }

            FileShredder.shred(dir, mainDispatcherRule.dispatcher).getOrThrow()
            assertFalse("Shredded directory must be gone", dir.exists())
            assertTrue("Sibling must be untouched", sibling.exists())
            assertEquals("intact", sibling.readText())

            // Missing file shred should succeed cleanly as no-op
            val missing = File(workDir, "does_not_exist.bin")
            assertTrue(FileShredder.shred(missing, mainDispatcherRule.dispatcher).isSuccess)
        }

    @Test
    fun retentionBoundary_expiredVsFreshVsNever_purgesOnlyExpiredEntries() =
        runTest(mainDispatcherRule.dispatcher) {
            val now = System.currentTimeMillis()
            val dayMs = 86_400_000L

            val expiredFile = File(trashDir, "expired-id.trash").apply {
                parentFile?.mkdirs()
                writeText("expired")
            }
            val boundaryFreshFile = File(trashDir, "fresh-id.trash").apply {
                writeText("fresh")
            }
            val brandNewFile = File(trashDir, "new-id.trash").apply {
                writeText("brand new")
            }

            val seededEntries = listOf(
                TrashEntry(
                    id = "expired-id",
                    originalPath = File(workDir, "expired.txt").absolutePath,
                    originalName = "expired.txt",
                    trashedPath = expiredFile.absolutePath,
                    sizeBytes = expiredFile.length(),
                    trashedTimestampMillis = now - (30 * dayMs + 60_000L) // 30d + 1m old -> EXPIRED
                ),
                TrashEntry(
                    id = "fresh-id",
                    originalPath = File(workDir, "fresh.txt").absolutePath,
                    originalName = "fresh.txt",
                    trashedPath = boundaryFreshFile.absolutePath,
                    sizeBytes = boundaryFreshFile.length(),
                    trashedTimestampMillis = now - (30 * dayMs - 60_000L) // 30d - 1m old -> FRESH
                ),
                TrashEntry(
                    id = "new-id",
                    originalPath = File(workDir, "new.txt").absolutePath,
                    originalName = "new.txt",
                    trashedPath = brandNewFile.absolutePath,
                    sizeBytes = brandNewFile.length(),
                    trashedTimestampMillis = now
                )
            )
            File(trashDir, "trash_index.json").writeText(Json { prettyPrint = true }.encodeToString(seededEntries))

            val reloaded = TrashManager(
                context = context,
                ioDispatcher = mainDispatcherRule.dispatcher,
                baseTrashDir = trashDir
            )
            assertEquals(3, reloaded.entries.value.size)

            // "Never" sentinel (large retention window) purges 0 entries
            val neverPurged = reloaded.purgeExpired(retentionDays = 365_000).getOrThrow()
            assertEquals(0, neverPurged)
            assertEquals(3, reloaded.entries.value.size)

            // 30-day retention purges ONLY the expired entry
            val purged = reloaded.purgeExpired(retentionDays = 30).getOrThrow()
            assertEquals(1, purged)
            assertFalse("Expired trashed file must be shredded", expiredFile.exists())
            assertTrue("Fresh boundary trashed file must survive", boundaryFreshFile.exists())
            assertTrue("Brand new trashed file must survive", brandNewFile.exists())
            assertEquals(2, reloaded.entries.value.size)
        }

    @Test
    fun moveToTrash_missingSource_failsCleanlyWithoutCorruptingIndex() =
        runTest(mainDispatcherRule.dispatcher) {
            val realFile = File(workDir, "real.txt").apply { writeText("ok") }
            trashManager.moveToTrash(realFile.toNode()).getOrThrow()

            val ghost = File(workDir, "ghost_missing.txt")
            val result = trashManager.moveToTrash(ghost.toNode())
            assertTrue("Missing source must fail", result.isFailure)
            assertEquals("Existing valid entry must remain intact", 1, trashManager.entries.value.size)
        }
}
