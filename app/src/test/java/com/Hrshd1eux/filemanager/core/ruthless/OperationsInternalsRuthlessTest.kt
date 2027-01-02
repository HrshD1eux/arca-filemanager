package com.Hrshd1eux.filemanager.core.ruthless

import com.Hrshd1eux.filemanager.core.operations.recovery.FileOperationJournalRepository
import com.Hrshd1eux.filemanager.core.operations.recovery.JournalItemRecord
import com.Hrshd1eux.filemanager.core.operations.recovery.JournalItemState
import com.Hrshd1eux.filemanager.core.operations.recovery.JournalOperationState
import com.Hrshd1eux.filemanager.core.operations.recovery.JournalOperationType
import com.Hrshd1eux.filemanager.core.operations.recovery.OperationJournalEntry
import com.Hrshd1eux.filemanager.core.operations.util.ConflictHelper
import com.Hrshd1eux.filemanager.core.operations.util.StreamCopier
import com.Hrshd1eux.filemanager.testing.TestPayloads
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterInputStream

class OperationsInternalsRuthlessTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // --- StreamCopier ---

    @Test
    fun streamCopier_exactBoundarySizesAndProgressSumsMatch() = runTest {
        for (size in TestPayloads.BOUNDARY_SIZES) {
            val payload = TestPayloads.deterministicBytes(size, (size and 0x7F).toByte())
            val out = ByteArrayOutputStream()
            val chunks = mutableListOf<Int>()

            val copied = StreamCopier.copyStream(
                source = ByteArrayInputStream(payload),
                destination = out,
                onBytesCopied = { chunks.add(it) }
            )

            assertEquals("Size $size: returned byte count mismatch", size.toLong(), copied)
            assertArrayEquals("Size $size: copied content mismatch", payload, out.toByteArray())
            assertEquals("Size $size: sum of progress callbacks mismatch", size.toLong(), chunks.sumOf { it.toLong() })
            if (size == 0) {
                assertTrue("0-byte copy must emit zero chunks", chunks.isEmpty())
            }
        }
    }

    @Test
    fun streamCopier_exact64KBoundaries() = runTest {
        listOf(
            StreamCopier.BUFFER_SIZE - 1,
            StreamCopier.BUFFER_SIZE,
            StreamCopier.BUFFER_SIZE + 1,
            StreamCopier.BUFFER_SIZE * 3 + 7
        ).forEach { size ->
            val src = TestPayloads.deterministicBytes(size, 0x3C)
            val dst = ByteArrayOutputStream()
            var callbackSum = 0L

            val copied = StreamCopier.copyStream(ByteArrayInputStream(src), dst) { callbackSum += it }
            assertEquals(size.toLong(), copied)
            assertEquals(size.toLong(), callbackSum)
            assertArrayEquals(src, dst.toByteArray())
        }
    }

    @Test
    fun streamCopier_midStreamCancellationStopsCleanly() = runTest {
        val size = StreamCopier.BUFFER_SIZE * 4
        val data = TestPayloads.deterministicBytes(size, 0x19)
        val dst = ByteArrayOutputStream()
        val job = Job()
        var chunkCount = 0

        val cancellingInput = object : FilterInputStream(ByteArrayInputStream(data)) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (chunkCount == 1) {
                    job.cancel(CancellationException("user cancelled mid-stream"))
                }
                return super.read(b, off, len)
            }
        }

        try {
            coroutineScope {
                val deferred = async(job) {
                    StreamCopier.copyStream(cancellingInput, dst) { chunkCount++ }
                }
                deferred.await()
            }
            fail("Expected CancellationException when job cancelled mid-stream")
        } catch (_: CancellationException) {
            assertTrue("Must stop before reading entire stream", dst.size() < size)
        }
    }

    // --- ConflictHelper ---

    @Test
    fun conflictHelper_noConflictReturnsOriginalPath() {
        val dir = tempFolder.newFolder("no_conflict")
        val result = ConflictHelper.getNonConflictingDestination(dir, "report.pdf")
        assertEquals("report.pdf", result.name)
        assertFalse(result.exists())
    }

    @Test
    fun conflictHelper_singleAndChained25Collisions() {
        val dir = tempFolder.newFolder("chained")
        File(dir, "photo.jpg").writeText("0")

        val first = ConflictHelper.getNonConflictingDestination(dir, "photo.jpg")
        assertEquals("photo (1).jpg", first.name)

        // Create 1..25 collisions
        for (i in 1..25) {
            File(dir, "photo ($i).jpg").writeText("$i")
        }
        val next = ConflictHelper.getNonConflictingDestination(dir, "photo.jpg")
        assertEquals("photo (26).jpg", next.name)

        // Gap in sequence should pick lowest available index
        File(dir, "photo (7).jpg").delete()
        val gap = ConflictHelper.getNonConflictingDestination(dir, "photo.jpg")
        assertEquals("photo (7).jpg", gap.name)
    }

    @Test
    fun conflictHelper_directoriesExtensionlessDotfilesAndMultiDot() {
        val dir = tempFolder.newFolder("special")

        // Directory with dot in name must NOT split extension
        File(dir, "backup.2026").mkdirs()
        assertEquals("backup.2026 (1)", ConflictHelper.getNonConflictingDestination(dir, "backup.2026").name)

        // Extensionless file
        File(dir, "README").writeText("hi")
        assertEquals("README (1)", ConflictHelper.getNonConflictingDestination(dir, "README").name)

        // Multi-dot archive (.tar.gz) - documents current substringBeforeLast behavior
        File(dir, "archive.tar.gz").writeText("gz")
        val multiDot = ConflictHelper.getNonConflictingDestination(dir, "archive.tar.gz")
        assertFalse(multiDot.exists())
        assertTrue("Multi-dot candidate must preserve .gz suffix", multiDot.name.endsWith(".gz"))
        assertEquals("archive.tar (1).gz", multiDot.name)

        // Dotfile (.hidden)
        File(dir, ".hidden").writeText("secret")
        val dotfile = ConflictHelper.getNonConflictingDestination(dir, ".hidden")
        assertFalse(dotfile.exists())
        assertTrue(dotfile.name.contains(" (1)"))
    }

    // --- FileOperationJournalRepository ---

    private fun sampleEntry(
        id: String = "op-1",
        type: JournalOperationType = JournalOperationType.COPY,
        isVault: Boolean = false,
        destRoot: String = "/storage/emulated/0/Download",
        items: List<JournalItemRecord> = listOf(
            JournalItemRecord("a.txt", "/src/a.txt", "/dst/a.txt", 100L, 1000L),
            JournalItemRecord("b.txt", "/src/b.txt", "/dst/b.txt", 250L, 2000L)
        ),
        metadata: Map<String, String> = emptyMap()
    ) = OperationJournalEntry(
        id = id,
        type = type,
        title = "Test Op $id",
        sourceRoots = listOf("/src"),
        destinationRoot = destRoot,
        totalFilesExpected = items.size,
        totalBytesExpected = items.sumOf { it.sizeBytes },
        items = items,
        metadata = metadata,
        isVaultOperation = isVault
    )

    @Test
    fun journal_fullLifecycleStartProgressDeleteSourceInterruptCompleteDiscard() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dir = tempFolder.newFolder("journal_lifecycle")
        val repo = FileOperationJournalRepository(dir, dispatcher)

        val op = sampleEntry(id = "life-1", type = JournalOperationType.MOVE)
        repo.recordOperationStarted(op)

        val started = repo.getEntry("life-1")
        assertNotNull(started)
        assertEquals(JournalOperationState.IN_PROGRESS, started!!.state)
        assertEquals(2, started.pendingItems.size)

        // Update item a -> COMPLETED
        repo.updateItemProgress("life-1", "a.txt", JournalItemState.COMPLETED, sha256 = "abc123")
        var current = repo.getEntry("life-1")!!
        assertEquals(1, current.completedFilesCount)
        assertEquals(100L, current.completedBytesCount)
        assertEquals(0L, current.verifiedBytesCount)
        assertEquals("abc123", current.items.first { it.relativePath == "a.txt" }.checksumSha256)

        // Mark source deleted
        repo.markItemSourceDeleted("life-1", "a.txt")
        current = repo.getEntry("life-1")!!
        assertTrue(current.items.first { it.relativePath == "a.txt" }.isSourceDeleted)
        assertFalse(current.items.first { it.relativePath == "b.txt" }.isSourceDeleted)

        // Update item b -> VERIFIED
        repo.updateItemProgress("life-1", "b.txt", JournalItemState.VERIFIED, sha256 = "def456")
        current = repo.getEntry("life-1")!!
        assertEquals(2, current.completedFilesCount)
        assertEquals(350L, current.completedBytesCount)
        assertEquals(250L, current.verifiedBytesCount)
        assertTrue(current.pendingItems.isEmpty())

        // Interrupt
        repo.recordOperationInterrupted("life-1", "Low battery")
        val interrupted = repo.getInterruptedOperations()
        assertEquals(1, interrupted.size)
        assertEquals("Low battery", interrupted[0].interruptionReason)
        assertEquals(JournalOperationState.INTERRUPTED, interrupted[0].state)

        // Complete moves from active -> history
        repo.recordOperationCompleted("life-1")
        assertTrue(repo.getActiveOperations().isEmpty())
        val completed = repo.getEntry("life-1")!!
        assertEquals(JournalOperationState.COMPLETED, completed.state)
        assertTrue(completed.isFinished)

        // Discard flow
        repo.recordOperationStarted(sampleEntry(id = "disc-1"))
        repo.recordOperationDiscarded("disc-1")
        assertTrue(repo.getActiveOperations().isEmpty())
        assertEquals(JournalOperationState.DISCARDED, repo.getEntry("disc-1")!!.state)

        // deleteEntry & clearHistory
        repo.deleteEntry("life-1")
        assertNull(repo.getEntry("life-1"))
        repo.clearHistory()
        assertNull(repo.getEntry("disc-1"))
    }

    @Test
    fun journal_missingOperationIdsAreSafeNoOps() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dir = tempFolder.newFolder("journal_missing")
        val repo = FileOperationJournalRepository(dir, dispatcher)

        repo.updateItemProgress("missing", "a.txt", JournalItemState.COMPLETED)
        repo.markItemSourceDeleted("missing", "a.txt")
        repo.recordOperationInterrupted("missing", "reason")
        repo.recordOperationCompleted("missing")
        repo.recordOperationDiscarded("missing")
        repo.deleteEntry("missing")
        assertNull(repo.getEntry("missing"))
        assertTrue(repo.getActiveOperations().isEmpty())
        assertTrue(repo.getInterruptedOperations().isEmpty())
    }

    @Test
    fun journal_corruptJsonFilesDoNotCrashReadsOrUpdates() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dir = tempFolder.newFolder("journal_corrupt")
        val repo = FileOperationJournalRepository(dir, dispatcher)

        File(dir, "active/corrupt1.json").writeText("{not valid json")
        File(dir, "active/corrupt2.json").writeText("")
        File(dir, "active/not_json.txt").writeText("ignored")
        File(dir, "history/bad.json").writeText("[[[")

        assertNull(repo.getEntry("corrupt1"))
        assertTrue(repo.getActiveOperations().isEmpty())
        assertTrue(repo.getInterruptedOperations().isEmpty())
        repo.updateItemProgress("corrupt1", "a.txt", JournalItemState.FAILED)
        repo.recordOperationCompleted("corrupt1")
    }

    @Test
    fun journal_sanitizesVaultOperationsAndStripsCredentials() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dir = tempFolder.newFolder("journal_vault_privacy")
        val repo = FileOperationJournalRepository(dir, dispatcher)

        val secretEntry = sampleEntry(
            id = "vault-op",
            isVault = false, // must auto-detect via path!
            destRoot = "/storage/emulated/0/.arca_vault/data",
            items = listOf(
                JournalItemRecord(
                    relativePath = "top_secret_tax_return_2026.pdf",
                    sourcePath = "/storage/emulated/0/Download/tax.pdf",
                    destinationPath = "/storage/emulated/0/.arca_vault/data/tax.enc",
                    sizeBytes = 512L,
                    lastModified = 1000L
                )
            ),
            metadata = mapOf(
                "password" to "hunter2",
                "vaultKey" to "deadbeef",
                "userPin" to "1234",
                "secretToken" to "xyz",
                "format" to "enc-v1"
            )
        )

        repo.recordOperationStarted(secretEntry)
        val rawOnDisk = File(dir, "active/vault-op.json").readText()

        assertFalse("Vault password must NEVER be persisted", rawOnDisk.contains("hunter2"))
        assertFalse("Vault key must NEVER be persisted", rawOnDisk.contains("deadbeef"))
        assertFalse("Vault PIN must NEVER be persisted", rawOnDisk.contains("1234"))
        assertFalse("Vault secret must NEVER be persisted", rawOnDisk.contains("xyz"))
        assertFalse("Vault filename must NEVER be persisted", rawOnDisk.contains("top_secret_tax_return_2026.pdf"))
        assertTrue(rawOnDisk.contains("vault_item_0.enc"))
        assertTrue(rawOnDisk.contains("enc-v1"))
    }

    @Test
    fun journal_concurrentUpdatesRemainConsistent() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dir = tempFolder.newFolder("journal_concurrent")
        val repo = FileOperationJournalRepository(dir, dispatcher)

        val items = (1..20).map { i ->
            JournalItemRecord("f$i.bin", "/src/f$i.bin", "/dst/f$i.bin", 10L * i, 1000L)
        }
        repo.recordOperationStarted(sampleEntry(id = "conc-1", items = items))

        coroutineScope {
            (1..20).map { i ->
                async {
                    repo.updateItemProgress("conc-1", "f$i.bin", JournalItemState.VERIFIED, "hash-$i")
                }
            }.awaitAll()
        }

        val finalEntry = repo.getEntry("conc-1")!!
        assertEquals(20, finalEntry.completedFilesCount)
        assertEquals(items.sumOf { it.sizeBytes }, finalEntry.completedBytesCount)
        assertEquals(items.sumOf { it.sizeBytes }, finalEntry.verifiedBytesCount)
        assertTrue(finalEntry.pendingItems.isEmpty())
    }
}
