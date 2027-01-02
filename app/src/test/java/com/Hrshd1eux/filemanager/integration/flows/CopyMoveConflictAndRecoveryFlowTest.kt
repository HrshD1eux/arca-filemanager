package com.Hrshd1eux.filemanager.integration.flows

import com.Hrshd1eux.filemanager.core.operations.engine.FileOperationEngine
import com.Hrshd1eux.filemanager.core.operations.model.ConflictResolution
import com.Hrshd1eux.filemanager.core.operations.model.OperationResult
import com.Hrshd1eux.filemanager.core.operations.recovery.FileOperationJournalRepository
import com.Hrshd1eux.filemanager.core.operations.recovery.JournalItemRecord
import com.Hrshd1eux.filemanager.core.operations.recovery.JournalItemState
import com.Hrshd1eux.filemanager.core.operations.recovery.JournalOperationState
import com.Hrshd1eux.filemanager.core.operations.recovery.JournalOperationType
import com.Hrshd1eux.filemanager.core.operations.recovery.OperationJournalEntry
import com.Hrshd1eux.filemanager.core.operations.recovery.OperationRecoveryEngine
import com.Hrshd1eux.filemanager.core.operations.recovery.RecoveryRecommendation
import com.Hrshd1eux.filemanager.core.operations.verification.FileVerifier
import com.Hrshd1eux.filemanager.core.operations.verification.IntegrityVerificationException
import com.Hrshd1eux.filemanager.core.storage.model.StorageNode
import com.Hrshd1eux.filemanager.testing.MainDispatcherRule
import com.Hrshd1eux.filemanager.testing.TestPayloads
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Tier 1/2 interconnected torture flow:
 * Copy/Move conflict strategies (SKIP / OVERWRITE / RENAME_AUTO / CANCEL),
 * self-descendant move cycle trap safety check, partial failure inside batch,
 * mid-stream cancellation cleanup, OperationJournal + OperationRecoveryEngine crash recovery,
 * and FileVerifier SHA-256 / CRC-32 mismatch detection.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CopyMoveConflictAndRecoveryFlowTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var srcDir: File
    private lateinit var dstDir: File
    private lateinit var journalDir: File
    private lateinit var journalRepo: FileOperationJournalRepository
    private lateinit var engine: FileOperationEngine
    private lateinit var recoveryEngine: OperationRecoveryEngine

    @Before
    fun setUp() {
        srcDir = tempFolder.newFolder("src")
        dstDir = tempFolder.newFolder("dst")
        journalDir = tempFolder.newFolder("journal")
        journalRepo = FileOperationJournalRepository(journalDir, mainDispatcherRule.dispatcher)
        engine = FileOperationEngine(
            ioDispatcher = mainDispatcherRule.dispatcher,
            journalRepository = journalRepo
        )
        recoveryEngine = OperationRecoveryEngine(
            journalRepository = journalRepo,
            ioDispatcher = mainDispatcherRule.dispatcher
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
    fun copy_conflictStrategies_skipOverwriteRenameAutoAndCancel() = runTest(mainDispatcherRule.dispatcher) {
        val srcFile = File(srcDir, "doc.txt").apply { writeText("NEW_SOURCE_DATA") }
        val existingDst = File(dstDir, "doc.txt").apply { writeText("OLD_DEST_DATA") }

        // 1. SKIP keeps existing untouched
        val skipRes = engine.copy(
            sources = listOf(srcFile.toNode()),
            destinationDir = dstDir.toNode(),
            conflictResolution = ConflictResolution.SKIP
        ).getOrThrow()
        assertTrue(skipRes is OperationResult.Success)
        assertEquals("OLD_DEST_DATA", existingDst.readText())
        assertEquals(0, (skipRes as OperationResult.Success).filesProcessed)

        // 2. RENAME_AUTO ("Keep Both") creates "doc (1).txt"
        val renameRes = engine.copy(
            sources = listOf(srcFile.toNode()),
            destinationDir = dstDir.toNode(),
            conflictResolution = ConflictResolution.RENAME_AUTO
        ).getOrThrow()
        assertTrue(renameRes is OperationResult.Success)
        val keepBoth = File(dstDir, "doc (1).txt")
        assertTrue("Keep-both copy must exist", keepBoth.exists())
        assertEquals("OLD_DEST_DATA", existingDst.readText())
        assertEquals("NEW_SOURCE_DATA", keepBoth.readText())

        // 3. CANCEL aborts without altering destination
        val cancelRes = engine.copy(
            sources = listOf(srcFile.toNode()),
            destinationDir = dstDir.toNode(),
            conflictResolution = ConflictResolution.CANCEL
        ).getOrThrow()
        assertTrue(cancelRes is OperationResult.Cancelled)
        assertEquals("OLD_DEST_DATA", existingDst.readText())

        // 4. OVERWRITE atomically replaces destination and verifies integrity
        val overwriteRes = engine.copy(
            sources = listOf(srcFile.toNode()),
            destinationDir = dstDir.toNode(),
            conflictResolution = ConflictResolution.OVERWRITE,
            verifyIntegrity = true
        ).getOrThrow()
        assertTrue(overwriteRes is OperationResult.Success)
        assertEquals("NEW_SOURCE_DATA", existingDst.readText())
        assertTrue("Source must remain intact after copy", srcFile.exists())
    }

    @Test
    fun move_conflictStrategies_skipAndRenameAutoPreserveAllData() = runTest(mainDispatcherRule.dispatcher) {
        val srcA = File(srcDir, "alpha.txt").apply { writeText("SRC_ALPHA") }
        val dstA = File(dstDir, "alpha.txt").apply { writeText("DST_ALPHA") }

        // SKIP leaves both source and destination intact
        engine.move(
            sources = listOf(srcA.toNode()),
            destinationDir = dstDir.toNode(),
            conflictResolution = ConflictResolution.SKIP
        ).getOrThrow()
        assertTrue("Skipped move must preserve source", srcA.exists())
        assertEquals("DST_ALPHA", dstA.readText())

        // RENAME_AUTO moves source to "alpha (1).txt"
        val res = engine.move(
            sources = listOf(srcA.toNode()),
            destinationDir = dstDir.toNode(),
            conflictResolution = ConflictResolution.RENAME_AUTO
        ).getOrThrow()
        assertTrue(res is OperationResult.Success)
        assertFalse("Moved source should no longer exist at original path", srcA.exists())
        assertEquals("DST_ALPHA", dstA.readText())
        assertEquals("SRC_ALPHA", File(dstDir, "alpha (1).txt").readText())
    }

    @Test
    fun move_selfIntoDescendantSubfolder_mustFailSafelyWithoutDataLossOrInfiniteLoop() =
        runTest(mainDispatcherRule.dispatcher) {
            val parent = File(srcDir, "parent").apply { mkdirs() }
            val precious = File(parent, "precious.txt").apply { writeText("DO_NOT_LOSE") }
            val child = File(parent, "child").apply { mkdirs() }

            val result = withTimeout(5_000L) {
                engine.move(
                    sources = listOf(parent.toNode()),
                    destinationDir = child.toNode(),
                    conflictResolution = ConflictResolution.RENAME_AUTO
                )
            }

            assertTrue("Source precious file must never be lost during self-descendant move", precious.exists())
            assertEquals("DO_NOT_LOSE", precious.readText())
            assertTrue(
                "Self-descendant move MUST fail safely (actual: $result)",
                result.isFailure
            )
        }

    @Test
    fun copy_batchWithMissingSource_processesValidItemsWithoutCrashing() =
        runTest(mainDispatcherRule.dispatcher) {
            val valid1 = File(srcDir, "v1.bin").apply { writeBytes(TestPayloads.deterministicBytes(1024, 0x10)) }
            val missing = File(srcDir, "ghost.bin")
            val valid2 = File(srcDir, "v2.bin").apply { writeBytes(TestPayloads.deterministicBytes(2048, 0x20)) }

            val result = engine.copy(
                sources = listOf(valid1.toNode(), missing.toNode(), valid2.toNode()),
                destinationDir = dstDir.toNode(),
                conflictResolution = ConflictResolution.OVERWRITE,
                verifyIntegrity = true
            ).getOrThrow()

            assertTrue(result is OperationResult.Success)
            assertEquals(2, (result as OperationResult.Success).filesProcessed)
            assertArrayEquals(valid1.readBytes(), File(dstDir, "v1.bin").readBytes())
            assertArrayEquals(valid2.readBytes(), File(dstDir, "v2.bin").readBytes())
        }

    @Test
    fun copy_midStreamCancellation_leavesNoCorruptDestinationFileAndLogsInterruption() =
        runTest(mainDispatcherRule.dispatcher) {
            val largePayload = TestPayloads.deterministicBytes(TestPayloads.CHUNK_64K * 4, 0x55)
            val largeSrc = File(srcDir, "big_video.bin").apply { writeBytes(largePayload) }

            var cancelled = false
            try {
                engine.copy(
                    sources = listOf(largeSrc.toNode()),
                    destinationDir = dstDir.toNode(),
                    onProgress = { progress ->
                        if (progress.bytesProcessed >= TestPayloads.CHUNK_64K) {
                            throw CancellationException("Simulated mid-stream cancel")
                        }
                    }
                ).getOrThrow()
            } catch (_: CancellationException) {
                cancelled = true
            }

            assertTrue("Expected CancellationException to propagate", cancelled)
            assertFalse("Incomplete destination stub must be cleaned up on cancel", File(dstDir, "big_video.bin").exists())
            assertTrue("Source file must remain completely intact", largeSrc.exists())
            assertEquals(largePayload.size.toLong(), largeSrc.length())

            val interrupted = journalRepo.getInterruptedOperations()
            assertEquals("Journal must retain interrupted operation", 1, interrupted.size)
            assertEquals(JournalOperationState.INTERRUPTED, interrupted.first().state)
        }

    @Test
    fun journalAndRecovery_simulatedCrashMidCopyAndMove_assessesAndResumesSafely() =
        runTest(mainDispatcherRule.dispatcher) {
            val file1 = File(srcDir, "part1.bin").apply { writeBytes(TestPayloads.deterministicBytes(4096, 0x11)) }
            val file2 = File(srcDir, "part2.bin").apply { writeBytes(TestPayloads.deterministicBytes(8192, 0x22)) }
            val dst1 = File(dstDir, "part1.bin").apply { writeBytes(file1.readBytes()) }
            val dst2 = File(dstDir, "part2.bin") // not copied yet
            val orphanTmp = File(dstDir, ".part2.bin.tmp").apply { writeText("partial garbage") }

            val entry = OperationJournalEntry(
                id = "crash-copy-01",
                type = JournalOperationType.COPY,
                title = "Copying 2 files",
                sourceRoots = listOf(srcDir.absolutePath),
                destinationRoot = dstDir.absolutePath,
                state = JournalOperationState.IN_PROGRESS,
                totalFilesExpected = 2,
                totalBytesExpected = file1.length() + file2.length(),
                items = listOf(
                    JournalItemRecord("part1.bin", file1.absolutePath, dst1.absolutePath, file1.length(), file1.lastModified(), JournalItemState.COMPLETED),
                    JournalItemRecord("part2.bin", file2.absolutePath, dst2.absolutePath, file2.length(), file2.lastModified(), JournalItemState.IN_FLIGHT)
                )
            )
            journalRepo.recordOperationStarted(entry)

            // Assess detects interrupted op, verified part1, pending part2, and orphan temp
            val assessment = recoveryEngine.assessInterruptedOperation(entry)
            assertEquals(RecoveryRecommendation.RESUME, assessment.recommendation)
            assertTrue(assessment.canResumeSafely)
            assertEquals(1, assessment.verifiedCompletedFilesCount)
            assertEquals(1, assessment.pendingFilesCount)
            assertEquals(1, assessment.orphanedTempFilesFound.size)

            // Resume completes part2 and cleans up orphan temp
            val result = recoveryEngine.resumeOperation(entry.id).getOrThrow()
            assertTrue(result.success)
            assertFalse("Orphan temp file must be removed", orphanTmp.exists())
            assertArrayEquals(file1.readBytes(), dst1.readBytes())
            assertArrayEquals(file2.readBytes(), dst2.readBytes())
            assertEquals(JournalOperationState.COMPLETED, journalRepo.getEntry(entry.id)?.state)

            // Source-changed check forces RESTART_REQUIRED
            val changedSrc = File(srcDir, "changed.bin").apply { writeBytes(TestPayloads.deterministicBytes(200, 0x77)) }
            val changedEntry = OperationJournalEntry(
                id = "changed-01",
                type = JournalOperationType.MOVE,
                title = "Moving changed file",
                sourceRoots = listOf(srcDir.absolutePath),
                destinationRoot = dstDir.absolutePath,
                state = JournalOperationState.INTERRUPTED,
                totalFilesExpected = 1,
                totalBytesExpected = 100L, // mismatch with real 200L!
                items = listOf(
                    JournalItemRecord("changed.bin", changedSrc.absolutePath, File(dstDir, "changed.bin").absolutePath, 100L, changedSrc.lastModified(), JournalItemState.PENDING)
                )
            )
            journalRepo.recordOperationStarted(changedEntry)
            val changedAssessment = recoveryEngine.assessInterruptedOperation(changedEntry)
            assertEquals(RecoveryRecommendation.RESTART_REQUIRED, changedAssessment.recommendation)
            assertFalse(changedAssessment.canResumeSafely)
        }

    @Test
    fun fileVerifier_sha256AndCrc32_detectsSingleBitFlipAndSizeMismatch() =
        runTest(mainDispatcherRule.dispatcher) {
            val original = File(srcDir, "verify.bin").apply { writeBytes(TestPayloads.deterministicBytes(TestPayloads.CHUNK_64K + 7, 0x3A)) }
            val goodCopy = File(dstDir, "verify_ok.bin").apply { writeBytes(original.readBytes()) }
            val flippedCopy = File(dstDir, "verify_bad.bin").apply {
                val data = original.readBytes()
                data[data.size / 2] = (data[data.size / 2].toInt() xor 0x01).toByte()
                writeBytes(data)
            }
            val truncatedCopy = File(dstDir, "verify_short.bin").apply {
                writeBytes(original.readBytes().copyOf(original.length().toInt() - 1))
            }

            assertTrue(FileVerifier.verifyFilePair(original, goodCopy, mainDispatcherRule.dispatcher))

            val shaError = runCatching {
                FileVerifier.verifyFilePair(original, flippedCopy, mainDispatcherRule.dispatcher)
            }.exceptionOrNull()
            assertNotNull("1-bit flip must throw IntegrityVerificationException", shaError)
            assertTrue(shaError is IntegrityVerificationException)
            assertTrue(shaError!!.message!!.contains("SHA-256"))

            val sizeError = runCatching {
                FileVerifier.verifyFilePair(original, truncatedCopy, mainDispatcherRule.dispatcher)
            }.exceptionOrNull()
            assertTrue(sizeError is IntegrityVerificationException)
            assertTrue(sizeError!!.message!!.contains("Size mismatch"))

            val crcError = runCatching {
                FileVerifier.verifyCrc(original, expectedCrc = 0xDEADBEEFL, mainDispatcherRule.dispatcher)
            }.exceptionOrNull()
            assertTrue(crcError is IntegrityVerificationException)
        }
}
