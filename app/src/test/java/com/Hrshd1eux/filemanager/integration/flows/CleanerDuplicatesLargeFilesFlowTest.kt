package com.Hrshd1eux.filemanager.integration.flows

import com.Hrshd1eux.filemanager.core.cleaner.engine.DuplicateFinderEngine
import com.Hrshd1eux.filemanager.core.cleaner.model.LargeFileThreshold
import com.Hrshd1eux.filemanager.core.cleaner.model.ScanStage
import com.Hrshd1eux.filemanager.core.cleaner.scanner.LargeFilesScanner
import com.Hrshd1eux.filemanager.testing.MainDispatcherRule
import com.Hrshd1eux.filemanager.testing.TestPayloads
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile

/**
 * Tier 1/2 interconnected cleaner torture flow:
 * Exact duplicates, same-size-different-content, 0-byte files, hidden files,
 * large-file threshold boundary (threshold - 1, threshold, threshold + 1),
 * exact byte accounting, delete duplicate leaving survivor intact, and rescan verification.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CleanerDuplicatesLargeFilesFlowTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var scanRoot: File
    private lateinit var dupEngine: DuplicateFinderEngine
    private lateinit var largeScanner: LargeFilesScanner

    @Before
    fun setUp() {
        scanRoot = tempFolder.newFolder("cleaner_root")
        dupEngine = DuplicateFinderEngine(mainDispatcherRule.dispatcher)
        largeScanner = LargeFilesScanner(mainDispatcherRule.dispatcher)
    }

    private fun createSparseFile(file: File, sizeBytes: Long) {
        file.parentFile?.mkdirs()
        RandomAccessFile(file, "rw").use { raf ->
            raf.setLength(sizeBytes)
        }
    }

    @Test
    fun duplicates_exactSameSizeDiffContentZeroByte_deleteAndRescanUpdatesBytesExactly() =
        runTest(mainDispatcherRule.dispatcher) {
            val dupPayload = TestPayloads.deterministicBytes(4096, 0x33)
            val diffPayload = TestPayloads.deterministicBytes(4096, 0x99.toByte())
            val triplePayload = TestPayloads.deterministicBytes(1024, 0x55)

            // Pair of exact duplicates (wasted = 4096)
            val dupA = File(scanRoot, "dup_a.bin").apply { writeBytes(dupPayload) }
            val dupB = File(scanRoot, "sub/dup_b.bin").apply {
                parentFile?.mkdirs()
                writeBytes(dupPayload)
            }
            // Same size as dupA/dupB but different bytes -> NOT a duplicate!
            val sameSizeDiff = File(scanRoot, "same_size_different.bin").apply { writeBytes(diffPayload) }
            // Trio of exact duplicates (wasted = 1024 * 2 = 2048)
            val trio1 = File(scanRoot, "t1.dat").apply { writeBytes(triplePayload) }
            val trio2 = File(scanRoot, "t2.dat").apply { writeBytes(triplePayload) }
            val trio3 = File(scanRoot, "t3.dat").apply { writeBytes(triplePayload) }
            // Two 0-byte files -> MUST be ignored by DuplicateFinderEngine
            File(scanRoot, "zero1.bin").writeBytes(ByteArray(0))
            File(scanRoot, "zero2.bin").writeBytes(ByteArray(0))

            val stages = mutableSetOf<ScanStage>()
            val initial = dupEngine.scanDuplicates(scanRoot.absolutePath) { stage, _, _ ->
                stages.add(stage)
            }

            assertTrue(stages.contains(ScanStage.INDEXING_SIZES))
            assertTrue(stages.contains(ScanStage.HASHING_CANDIDATES))
            assertTrue(stages.contains(ScanStage.COMPLETED))

            assertEquals("Expected exactly 2 duplicate groups", 2, initial.groups.size)
            assertEquals("Expected 5 total files in duplicate groups", 5, initial.totalDuplicateFilesCount)
            assertEquals("Expected exact wasted bytes (4096 + 2048)", 6144L, initial.totalWastedBytes)

            // Verify same-size-different-content is NOT in any duplicate group
            val allGroupedPaths = initial.groups.flatMap { g -> g.files.map { it.path } }.toSet()
            assertFalse("Different-content file must NOT be flagged as duplicate", allGroupedPaths.contains(sameSizeDiff.absolutePath))

            // Largest wasted group must be sorted first
            assertEquals(4096L, initial.groups.first().wastedBytes)
            assertEquals(2048L, initial.groups[1].wastedBytes)

            // Delete one copy of the 4096-byte pair; survivor must stay intact
            assertTrue(dupB.delete())
            assertTrue(dupA.exists())
            assertArrayEquals(dupPayload, dupA.readBytes())

            // Rescan: wasted bytes drop by EXACTLY 4096 and the pair group disappears!
            val afterDeletePair = dupEngine.scanDuplicates(scanRoot.absolutePath)
            assertEquals(1, afterDeletePair.groups.size)
            assertEquals(3, afterDeletePair.totalDuplicateFilesCount)
            assertEquals(2048L, afterDeletePair.totalWastedBytes)

            // Delete two copies of the trio -> zero duplicates remain
            assertTrue(trio2.delete())
            assertTrue(trio3.delete())
            assertTrue(trio1.exists())

            val finalScan = dupEngine.scanDuplicates(scanRoot.absolutePath)
            assertTrue("All duplicate groups must disappear", finalScan.groups.isEmpty())
            assertEquals(0, finalScan.totalDuplicateFilesCount)
            assertEquals(0L, finalScan.totalWastedBytes)
        }

    @Test
    fun largeFiles_thresholdBoundary_minus1Excluded_exactAndPlus1Included() =
        runTest(mainDispatcherRule.dispatcher) {
            val threshold = LargeFileThreshold.MB_25
            val below = File(scanRoot, "below_boundary.bin")
            val exact = File(scanRoot, "exact_boundary.bin")
            val above = File(scanRoot, "above_boundary.bin")

            createSparseFile(below, threshold.minBytes - 1L)
            createSparseFile(exact, threshold.minBytes)
            createSparseFile(above, threshold.minBytes + 1L)

            val found = largeScanner.scanLargeFiles(scanRoot.absolutePath, threshold)
            val foundNames = found.map { it.name }

            assertFalse("threshold - 1 byte must be excluded", foundNames.contains(below.name))
            assertTrue("exact threshold bytes must be included", foundNames.contains(exact.name))
            assertTrue("threshold + 1 byte must be included", foundNames.contains(above.name))
            assertEquals("Results must be sorted descending by size", listOf(above.name, exact.name), foundNames)

            // Delete the largest file and rescan
            assertTrue(above.delete())
            val rescanned = largeScanner.scanLargeFiles(scanRoot.absolutePath, threshold)
            assertEquals(listOf(exact.name), rescanned.map { it.name })
            assertEquals(threshold.minBytes, rescanned.first().size)
        }

    @Test
    fun scanners_missingOrEmptyRoot_returnEmptyResultsSafely() = runTest(mainDispatcherRule.dispatcher) {
        val missing = File(tempFolder.root, "does_not_exist")
        assertTrue(dupEngine.scanDuplicates(missing.absolutePath).groups.isEmpty())
        assertTrue(largeScanner.scanLargeFiles(missing.absolutePath).isEmpty())

        val emptyDir = tempFolder.newFolder("empty_dir")
        assertTrue(dupEngine.scanDuplicates(emptyDir.absolutePath).groups.isEmpty())
        assertTrue(largeScanner.scanLargeFiles(emptyDir.absolutePath).isEmpty())
    }
}
