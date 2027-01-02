package com.Hrshd1eux.filemanager.integration.flows

import com.Hrshd1eux.filemanager.core.archive.engine.SevenZEngine
import com.Hrshd1eux.filemanager.core.archive.engine.TarCompressionType
import com.Hrshd1eux.filemanager.core.archive.engine.TarEngine
import com.Hrshd1eux.filemanager.core.archive.engine.ZipEngine
import com.Hrshd1eux.filemanager.core.archive.security.ArchivePasswordRequiredException
import com.Hrshd1eux.filemanager.core.archive.security.ArchiveSafetyGuard
import com.Hrshd1eux.filemanager.core.archive.security.PathTraversalException
import com.Hrshd1eux.filemanager.core.archive.security.SuspiciousPathException
import com.Hrshd1eux.filemanager.core.archive.security.ZipBombException
import com.Hrshd1eux.filemanager.core.archive.split.MissingSplitVolumeException
import com.Hrshd1eux.filemanager.core.archive.split.SplitArchiveResolver
import com.Hrshd1eux.filemanager.core.archive.split.SplitResolution
import com.Hrshd1eux.filemanager.core.operations.model.ConflictResolution
import com.Hrshd1eux.filemanager.core.operations.verification.FileVerifier
import com.Hrshd1eux.filemanager.testing.MainDispatcherRule
import com.Hrshd1eux.filemanager.testing.TestPayloads
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.EncryptionMethod
import org.apache.commons.compress.archivers.sevenz.SevenZMethod
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Tier 1/2 interconnected torture flow:
 * Multi-file compress (ZIP, 7Z, TAR.GZ, encrypted ZIP/7Z) -> inspect entries -> test integrity
 * -> wrong password fails clearly -> right password extracts exact SHA-256 match
 * -> ZipSlip archive rejected -> ZipBomb ratio rejected -> split volume missing chunk rejected cleanly.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ArchiveFullLifecycleFlowTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var sourceDir: File
    private lateinit var archiveDir: File
    private lateinit var extractDir: File
    private lateinit var zipEngine: ZipEngine
    private lateinit var sevenZEngine: SevenZEngine
    private lateinit var tarEngine: TarEngine

    private lateinit var fileA: File
    private lateinit var fileB: File
    private lateinit var nestedFile: File

    @Before
    fun setUp() {
        sourceDir = tempFolder.newFolder("sources")
        archiveDir = tempFolder.newFolder("archives")
        extractDir = tempFolder.newFolder("extracted")
        zipEngine = ZipEngine(mainDispatcherRule.dispatcher)
        sevenZEngine = SevenZEngine(mainDispatcherRule.dispatcher)
        tarEngine = TarEngine(mainDispatcherRule.dispatcher)

        fileA = File(sourceDir, "alpha.txt").apply {
            writeText("Hello ARCA archive torture test! नमस्ते 🚀", Charsets.UTF_8)
        }
        fileB = File(sourceDir, "binary_64k_plus_1.bin").apply {
            writeBytes(TestPayloads.deterministicBytes(TestPayloads.CHUNK_64K + 1, 0x42))
        }
        val nestedDir = File(sourceDir, "sub/folder").apply { mkdirs() }
        nestedFile = File(nestedDir, "nested.dat").apply {
            writeBytes(TestPayloads.deterministicBytes(2048, 0x77))
        }
    }

    @Test
    fun zip_compressInspectTestAndExtract_matchesSha256Exactly() = runTest(mainDispatcherRule.dispatcher) {
        val zipFile = File(archiveDir, "bundle.zip")
        val size = zipEngine.createZip(
            sources = listOf(fileA, fileB, File(sourceDir, "sub")),
            destinationZip = zipFile
        ).getOrThrow()
        assertTrue("Created ZIP must be non-empty", size > 0L)
        assertFalse(zipEngine.isEncrypted(zipFile))

        val entries = zipEngine.listEntries(zipFile)
        assertTrue(entries.any { it.name == "alpha.txt" })
        assertTrue(entries.any { it.name == "binary_64k_plus_1.bin" })
        assertTrue(entries.any { it.name == "nested.dat" })

        val report = zipEngine.testArchive(zipFile).getOrThrow()
        assertTrue("Archive integrity report must show 0 corrupted entries", report.corruptedEntries.isEmpty())
        assertEquals(report.totalEntries, report.verifiedEntries)

        val count = zipEngine.extractAll(
            zipFile = zipFile,
            destinationDir = extractDir,
            conflictResolution = ConflictResolution.OVERWRITE,
            verifyIntegrity = true
        ).getOrThrow()
        assertEquals(3, count)

        assertTrue(FileVerifier.verifyFilePair(fileA, File(extractDir, "alpha.txt"), mainDispatcherRule.dispatcher))
        assertTrue(FileVerifier.verifyFilePair(fileB, File(extractDir, "binary_64k_plus_1.bin"), mainDispatcherRule.dispatcher))
        assertTrue(FileVerifier.verifyFilePair(nestedFile, File(extractDir, "sub/folder/nested.dat"), mainDispatcherRule.dispatcher))
    }

    @Test
    fun encryptedZip_missingAndWrongPasswordRejected_rightPasswordExtractsExactBytes() =
        runTest(mainDispatcherRule.dispatcher) {
            val encZip = File(archiveDir, "secret.zip")
            val secretPassword = "Arca!Strong#2026".toCharArray()
            val params = ZipParameters().apply {
                isEncryptFiles = true
                encryptionMethod = EncryptionMethod.AES
            }
            ZipFile(encZip, secretPassword).use { zf ->
                zf.addFile(fileA, params)
                zf.addFile(fileB, params)
            }

            assertTrue("ZIP must be detected as encrypted", zipEngine.isEncrypted(encZip))

            // Missing password rejected
            val noPwdResult = runCatching { zipEngine.listEntries(encZip, password = null) }
            assertTrue(noPwdResult.exceptionOrNull() is ArchivePasswordRequiredException)

            // Wrong password rejected during extractAll
            val wrongExtract = zipEngine.extractAll(
                zipFile = encZip,
                destinationDir = extractDir,
                password = "wrong-password".toCharArray()
            )
            assertTrue("Wrong password must fail extraction", wrongExtract.isFailure)
            assertTrue(
                "Expected ArchivePasswordRequiredException, got ${wrongExtract.exceptionOrNull()}",
                wrongExtract.exceptionOrNull() is ArchivePasswordRequiredException
            )
            assertTrue(
                "No partial decrypted files should remain after wrong password",
                extractDir.listFiles().isNullOrEmpty()
            )

            // Right password extracts exact SHA-256 match
            val okCount = zipEngine.extractAll(
                zipFile = encZip,
                destinationDir = extractDir,
                password = secretPassword,
                verifyIntegrity = true
            ).getOrThrow()
            assertEquals(2, okCount)
            assertTrue(FileVerifier.verifyFilePair(fileA, File(extractDir, "alpha.txt"), mainDispatcherRule.dispatcher))
            assertTrue(FileVerifier.verifyFilePair(fileB, File(extractDir, "binary_64k_plus_1.bin"), mainDispatcherRule.dispatcher))
        }

    @Test
    fun sevenZ_encryptedAndPlain_compressInspectWrongPasswordAndExtract() =
        runTest(mainDispatcherRule.dispatcher) {
            val sevenZ = File(archiveDir, "vault_data.7z")
            val pwd = "SevenZ\$Password!9".toCharArray()
            val createdSize = sevenZEngine.create7z(
                sources = listOf(fileA, fileB),
                destination7z = sevenZ,
                method = SevenZMethod.LZMA2,
                compressionLevel = 1,
                dictionarySizeMb = 4,
                password = pwd
            ).getOrThrow()
            assertTrue(createdSize > 0L)
            assertTrue("7z must be detected as encrypted", sevenZEngine.isEncrypted(sevenZ))

            // 7z encrypts file streams (headers remain browsable); extraction without password must fail
            val listed = sevenZEngine.listEntries(sevenZ, password = null)
            assertEquals(2, listed.size)
            val missingPwdExtract = sevenZEngine.extractAll(
                sevenZFile = sevenZ,
                destinationDir = extractDir,
                password = null
            )
            assertTrue(missingPwdExtract.isFailure)
            assertTrue(missingPwdExtract.exceptionOrNull() is ArchivePasswordRequiredException)

            // Wrong password rejected
            val wrongRes = sevenZEngine.extractAll(
                sevenZFile = sevenZ,
                destinationDir = extractDir,
                password = "BadPassword".toCharArray()
            )
            assertTrue(wrongRes.isFailure)
            assertTrue(wrongRes.exceptionOrNull() is ArchivePasswordRequiredException)

            // Right password passes integrity test & extracts exact SHA-256
            val report = sevenZEngine.testArchive(sevenZ, password = pwd).getOrThrow()
            assertTrue(report.corruptedEntries.isEmpty())

            val extracted = sevenZEngine.extractAll(
                sevenZFile = sevenZ,
                destinationDir = extractDir,
                password = pwd,
                verifyIntegrity = true
            ).getOrThrow()
            assertEquals(2, extracted)
            assertTrue(FileVerifier.verifyFilePair(fileA, File(extractDir, "alpha.txt"), mainDispatcherRule.dispatcher))
            assertTrue(FileVerifier.verifyFilePair(fileB, File(extractDir, "binary_64k_plus_1.bin"), mainDispatcherRule.dispatcher))
        }

    @Test
    fun tarGz_compressInspectTestAndExtract_matchesExactBytes() = runTest(mainDispatcherRule.dispatcher) {
        val tarGz = File(archiveDir, "backup.tar.gz")
        val size = tarEngine.createTar(
            sources = listOf(fileA, fileB, File(sourceDir, "sub")),
            destinationTar = tarGz,
            compressionType = TarCompressionType.GZIP
        ).getOrThrow()
        assertTrue(size > 0L)

        val entries = tarEngine.listEntries(tarGz)
        assertTrue(entries.any { it.name == "alpha.txt" })
        assertTrue(entries.any { it.name == "nested.dat" })

        val report = tarEngine.testArchive(tarGz).getOrThrow()
        assertTrue(report.corruptedEntries.isEmpty())

        val count = tarEngine.extractAll(tarGz, extractDir, ConflictResolution.OVERWRITE).getOrThrow()
        assertEquals(3, count)
        assertArrayEquals(fileA.readBytes(), File(extractDir, "alpha.txt").readBytes())
        assertArrayEquals(fileB.readBytes(), File(extractDir, "binary_64k_plus_1.bin").readBytes())
        assertArrayEquals(nestedFile.readBytes(), File(extractDir, "sub/folder/nested.dat").readBytes())
    }

    @Test
    fun zipSlip_andMaliciousEntryNames_areStrictlyRejectedWithoutEscaping() =
        runTest(mainDispatcherRule.dispatcher) {
            val zipSlip = TestPayloads.createZipSlipArchive(File(archiveDir, "evil.zip"), "../evil_escape.txt")
            val escapedFile = File(extractDir.parentFile, "evil_escape.txt")
            if (escapedFile.exists()) escapedFile.delete()

            val res = zipEngine.extractAll(zipSlip, extractDir)
            assertTrue("ZipSlip archive MUST be rejected", res.isFailure)
            assertTrue(
                "Expected PathTraversalException, got ${res.exceptionOrNull()}",
                res.exceptionOrNull() is PathTraversalException
            )
            assertFalse("Escaped file must NEVER be written outside destination", escapedFile.exists())

            // Direct guard checks on NUL byte, control chars, Windows device names, absolute paths
            val nulErr = runCatching { ArchiveSafetyGuard.sanitizeAndValidateEntryName("safe.jpg\u0000.sh") }.exceptionOrNull()
            assertTrue(nulErr is SuspiciousPathException)

            val winErr = runCatching { ArchiveSafetyGuard.sanitizeAndValidateEntryName("CON.txt") }.exceptionOrNull()
            assertTrue(winErr is SuspiciousPathException)

            val absErr = runCatching { ArchiveSafetyGuard.resolveAndValidateTarget("/etc/passwd", extractDir) }.exceptionOrNull()
            assertTrue(absErr is PathTraversalException)
        }

    @Test
    fun zipBomb_expansionRatioExceeded_isRejectedBySafetyGuard() {
        val bombErr = runCatching {
            ArchiveSafetyGuard.validateExpansionStream(
                entryName = "bomb.bin",
                uncompressedBytesRead = 11L * 1024 * 1024, // 11 MB > 10 MB threshold
                compressedEntrySize = 1024L,                // 1 KB -> ratio > 11,000x
                cumulativeUncompressedBytes = 11L * 1024 * 1024
            )
        }.exceptionOrNull()
        assertTrue("Expected ZipBombException for extreme expansion ratio", bombErr is ZipBombException)

        // Safe ratio passes cleanly
        ArchiveSafetyGuard.validateExpansionStream(
            entryName = "normal.bin",
            uncompressedBytesRead = 12L * 1024 * 1024,
            compressedEntrySize = 6L * 1024 * 1024, // 2x ratio
            cumulativeUncompressedBytes = 12L * 1024 * 1024
        )
    }

    @Test
    fun splitVolume_missingIntermediateChunk_isRejectedCleanly() = runTest(mainDispatcherRule.dispatcher) {
        val part1 = File(archiveDir, "big.7z.001").apply { writeBytes(ByteArray(128)) }
        val part3 = File(archiveDir, "big.7z.003").apply { writeBytes(ByteArray(128)) }
        // Intentionally omit big.7z.002

        val resolution = SplitArchiveResolver.resolveSplitParts(part1)
        assertTrue("Missing chunk must produce SplitResolution.MissingParts", resolution is SplitResolution.MissingParts)
        val missing = resolution as SplitResolution.MissingParts
        assertEquals(2, missing.expectedPartIndex)
        assertEquals("big.7z.002", missing.missingPartName)

        // SevenZEngine must throw MissingSplitVolumeException cleanly
        val extractRes = sevenZEngine.extractAll(part1, extractDir)
        assertTrue(extractRes.isFailure)
        assertTrue(
            "Expected MissingSplitVolumeException, got ${extractRes.exceptionOrNull()}",
            extractRes.exceptionOrNull() is MissingSplitVolumeException
        )

        // Cleanup sanity check reference
        assertTrue(part3.exists())
    }
}
