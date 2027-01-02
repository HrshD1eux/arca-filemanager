package com.Hrshd1eux.filemanager.core.ruthless

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.Hrshd1eux.filemanager.core.checksum.ChecksumAlgorithm
import com.Hrshd1eux.filemanager.core.checksum.ChecksumEngine
import com.Hrshd1eux.filemanager.core.comparison.DetailedFileComparison
import com.Hrshd1eux.filemanager.core.comparison.FileComparisonEngine
import com.Hrshd1eux.filemanager.core.display.model.SortDirection
import com.Hrshd1eux.filemanager.core.display.model.SortField
import com.Hrshd1eux.filemanager.core.display.model.SortOrder
import com.Hrshd1eux.filemanager.core.display.util.NodeSorter
import com.Hrshd1eux.filemanager.core.favorites.repository.FavoritesRepository
import com.Hrshd1eux.filemanager.core.recents.repository.RecentsRepository
import com.Hrshd1eux.filemanager.core.storage.model.StorageNode
import com.Hrshd1eux.filemanager.core.storage.util.ComparisonStatus
import com.Hrshd1eux.filemanager.core.storage.util.DestinationCategory
import com.Hrshd1eux.filemanager.core.storage.util.FileFormatter
import com.Hrshd1eux.filemanager.core.storage.util.FolderComparator
import com.Hrshd1eux.filemanager.core.storage.util.PathJumpResolver
import com.Hrshd1eux.filemanager.core.storage.util.PathJumpTarget
import com.Hrshd1eux.filemanager.core.storage.util.PathResolutionResult
import com.Hrshd1eux.filemanager.core.storage.util.SmartDestinationResolver
import com.Hrshd1eux.filemanager.testing.TestPayloads
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SearchFormatterAndComparatorRuthlessTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("arca_favorites_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("arca_recents_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    // --- FileFormatter ---

    @Test
    fun fileFormatter_boundarySizesAndNegativeAndMaxLong() {
        assertEquals("0 B", FileFormatter.formatFileSize(0L))
        assertEquals("0 B", FileFormatter.formatFileSize(-1L))
        assertEquals("0 B", FileFormatter.formatFileSize(Long.MIN_VALUE))
        assertEquals("1 B", FileFormatter.formatFileSize(1L))
        assertEquals("1023 B", FileFormatter.formatFileSize(1023L))
        assertEquals("1.0 KB", FileFormatter.formatFileSize(1024L))
        assertEquals("1.0 MB", FileFormatter.formatFileSize(1024L * 1024L))
        assertEquals("1.0 GB", FileFormatter.formatFileSize(1024L * 1024L * 1024L))
        assertEquals("1.0 TB", FileFormatter.formatFileSize(1024L * 1024L * 1024L * 1024L))
        val maxFormatted = FileFormatter.formatFileSize(Long.MAX_VALUE)
        assertTrue("Long.MAX_VALUE must format in TB without overflow", maxFormatted.endsWith(" TB"))

        assertEquals("0 bytes", FileFormatter.formatExactBytes(0L))
        assertEquals("0 bytes", FileFormatter.formatExactBytes(-10L))
        assertEquals("1,024 bytes", FileFormatter.formatExactBytes(1024L))
        assertEquals("Unknown", FileFormatter.formatDateTime(0L))
        assertEquals("Unknown", FileFormatter.formatDateTime(-5L))
        assertEquals("Unknown", FileFormatter.formatDateShort(0L))
        assertTrue(FileFormatter.formatDateTime(1_700_000_000_000L).isNotBlank())
        assertTrue(FileFormatter.formatDateShort(1_700_000_000_000L).isNotBlank())

        assertEquals("Folder", FileFormatter.getCategoryDescription(null, isDirectory = true))
        assertEquals("Binary File", FileFormatter.getCategoryDescription(null, isDirectory = false))
        assertEquals("Image (png)", FileFormatter.getCategoryDescription("image/png", false))
        assertEquals("Video (mp4)", FileFormatter.getCategoryDescription("video/mp4", false))
        assertEquals("Audio (mpeg)", FileFormatter.getCategoryDescription("audio/mpeg", false))
        assertEquals("PDF Document", FileFormatter.getCategoryDescription("application/pdf", false))
        assertEquals("Text Document", FileFormatter.getCategoryDescription("text/plain", false))
        assertEquals("Compressed Archive", FileFormatter.getCategoryDescription("application/zip", false))
        assertEquals(
            "Android App Package (APK)",
            FileFormatter.getCategoryDescription("application/vnd.android.package-archive", false)
        )
    }

    // --- NodeSorter ---

    @Test
    fun nodeSorter_allFieldsDirectionsAndFoldersFirst() {
        val nodes = listOf(
            StorageNode("1", "zebra.txt", "/zebra.txt", size = 500, lastModified = 1000, isDirectory = false),
            StorageNode("2", "Alpha.jpg", "/Alpha.jpg", size = 100, lastModified = 3000, isDirectory = false),
            StorageNode("3", "beta", "/beta", size = 0, lastModified = 2000, isDirectory = true),
            StorageNode("4", "dotfile", "/dotfile", size = 100, lastModified = 500, isDirectory = false),
            StorageNode("5", "Docs", "/Docs", size = 0, lastModified = 4000, isDirectory = true)
        )

        // NAME ASC, foldersFirst = true
        assertEquals(
            listOf("beta", "Docs", "Alpha.jpg", "dotfile", "zebra.txt"),
            NodeSorter.sort(nodes, SortOrder(SortField.NAME, SortDirection.ASCENDING, foldersFirst = true)).map { it.name }
        )
        // NAME DESC, foldersFirst = false
        assertEquals(
            listOf("zebra.txt", "dotfile", "Docs", "beta", "Alpha.jpg"),
            NodeSorter.sort(nodes, SortOrder(SortField.NAME, SortDirection.DESCENDING, foldersFirst = false)).map { it.name }
        )
        // SIZE ASC, foldersFirst = false (tie-break case-insensitive name: Alpha.jpg < dotfile)
        assertEquals(
            listOf("beta", "Docs", "Alpha.jpg", "dotfile", "zebra.txt"),
            NodeSorter.sort(nodes, SortOrder(SortField.SIZE, SortDirection.ASCENDING, foldersFirst = false)).map { it.name }
        )
        // DATE DESC, foldersFirst = false
        assertEquals(
            listOf("Docs", "Alpha.jpg", "beta", "zebra.txt", "dotfile"),
            NodeSorter.sort(nodes, SortOrder(SortField.DATE, SortDirection.DESCENDING, foldersFirst = false)).map { it.name }
        )
        // TYPE ASC, foldersFirst = true
        assertEquals(
            listOf("beta", "Docs", "dotfile", "Alpha.jpg", "zebra.txt"),
            NodeSorter.sort(nodes, SortOrder(SortField.TYPE, SortDirection.ASCENDING, foldersFirst = true)).map { it.name }
        )
    }

    @Test
    fun nodeSorter_naturalNumericOrderingFile2BeforeFile10() {
        val nodes = listOf(
            StorageNode("1", "file10.txt", "/file10.txt"),
            StorageNode("2", "file2.txt", "/file2.txt"),
            StorageNode("3", "file1.txt", "/file1.txt")
        )
        val sorted = NodeSorter.sort(nodes, SortOrder(SortField.NAME, SortDirection.ASCENDING, foldersFirst = true))
        assertEquals(
            "Expected natural numeric order (file1 < file2 < file10)",
            listOf("file1.txt", "file2.txt", "file10.txt"),
            sorted.map { it.name }
        )
    }

    // --- FolderComparator ---

    @Test
    fun folderComparator_handlesIdenticalModifiedAddedRemovedAndSameSizeDiffBytes() {
        val dirA = tempFolder.newFolder("cmp_a")
        val dirB = tempFolder.newFolder("cmp_b")

        val sharedTime = 1_700_000_000_000L
        File(dirA, "same.txt").apply { writeText("identical"); setLastModified(sharedTime) }
        File(dirB, "same.txt").apply { writeText("identical"); setLastModified(sharedTime) }

        // Same size, SAME timestamp, DIFFERENT bytes!
        File(dirA, "sneaky.bin").apply { writeBytes(TestPayloads.deterministicBytes(256, 0x11)); setLastModified(sharedTime) }
        File(dirB, "sneaky.bin").apply { writeBytes(TestPayloads.deterministicBytes(256, 0x22)); setLastModified(sharedTime) }

        File(dirA, "only_a.txt").writeText("left")
        File(dirB, "only_b.txt").writeText("right")

        val subA = File(dirA, "sub").apply { mkdirs() }
        val subB = File(dirB, "sub").apply { mkdirs() }
        File(subA, "nested.txt").writeText("1234")
        File(subB, "nested.txt").writeText("123456")

        // Recursive hash-verified comparison MUST catch sneaky.bin AND nested.txt
        val hashed = FolderComparator.compareDirectories(dirA, dirB, recursive = true, compareHashes = true)
        assertFalse(hashed.isIdentical)
        assertEquals(ComparisonStatus.IDENTICAL, hashed.items.first { it.name == "same.txt" }.status)
        assertEquals(ComparisonStatus.MODIFIED, hashed.items.first { it.name == "sneaky.bin" }.status)
        assertEquals(ComparisonStatus.UNIQUE_LEFT, hashed.items.first { it.name == "only_a.txt" }.status)
        assertEquals(ComparisonStatus.UNIQUE_RIGHT, hashed.items.first { it.name == "only_b.txt" }.status)
        assertEquals(ComparisonStatus.MODIFIED, hashed.items.first { it.relativePath == "sub/nested.txt" }.status)

        // Structured comparison without hashes marks matching-metadata files as REQUIRES_COMPARISON
        val structured = FolderComparator.compareDirectoriesStructured(dirA, dirB, verifyHashes = false, recursive = false)
        assertEquals(ComparisonStatus.REQUIRES_COMPARISON, structured.items.first { it.name == "same.txt" }.status)
        assertEquals(ComparisonStatus.REQUIRES_COMPARISON, structured.items.first { it.name == "sneaky.bin" }.status)

        // Invalid dir throws
        val missing = File(tempFolder.root, "missing_dir")
        try {
            FolderComparator.compareDirectories(missing, dirB)
            fail("Expected IllegalArgumentException for missing dirA")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    // --- FileComparisonEngine ---

    @Test
    fun fileComparisonEngine_detectsSameSizeDiffBytesOnlyWithHashVerification() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val engine = FileComparisonEngine(dispatcher)
        val ts = 1_700_000_000_000L

        val f1 = tempFolder.newFile("a.bin").apply {
            writeBytes(TestPayloads.deterministicBytes(1024, 0x01))
            setLastModified(ts)
        }
        val f2 = tempFolder.newFile("b.bin").apply {
            writeBytes(TestPayloads.deterministicBytes(1024, 0x02))
            setLastModified(ts)
        }

        val metadataOnly = engine.compareFiles(f1, f2, calculateHash = false).getOrThrow()
        assertFalse(metadataOnly.isContentVerified)
        assertEquals(DetailedFileComparison.METADATA_MATCH_DISCLAIMER, metadataOnly.metadataMatchDisclaimer)

        val hashed = engine.compareFiles(f1, f2, calculateHash = true, algorithm = ChecksumAlgorithm.SHA_256).getOrThrow()
        assertTrue(hashed.isContentVerified)
        assertEquals(false, hashed.isHashMatch)
        assertFalse(hashed.isIdentical)

        // Missing/directory rejected
        assertTrue(engine.compareFiles(File(tempFolder.root, "missing"), f2).isFailure)
        assertTrue(engine.compareFiles(tempFolder.newFolder("a_dir"), f2).isFailure)
    }

    // --- ChecksumEngine ---

    @Test
    fun checksumEngine_matchesKnownRfcVectorsAnd64KPlusOne() = runTest {
        val engine = ChecksumEngine(StandardTestDispatcher(testScheduler))

        val emptyFile = tempFolder.newFile("empty.bin").apply { writeBytes(ByteArray(0)) }
        assertEquals("d41d8cd98f00b204e9800998ecf8427e", engine.calculateAlgorithm(emptyFile, ChecksumAlgorithm.MD5).getOrThrow().hashHex)
        assertEquals("da39a3ee5e6b4b0d3255bfef95601890afd80709", engine.calculateAlgorithm(emptyFile, ChecksumAlgorithm.SHA_1).getOrThrow().hashHex)
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", engine.calculateAlgorithm(emptyFile, ChecksumAlgorithm.SHA_256).getOrThrow().hashHex)
        assertEquals("cf83e1357eefb8bdf1542850d66d8007d620e4050b5715dc83f4a921d36ce9ce47d0d13c5d85f2b0ff8318d2877eec2f63b931bd47417a81a538327af927da3e", engine.calculateAlgorithm(emptyFile, ChecksumAlgorithm.SHA_512).getOrThrow().hashHex)
        assertEquals("00000000", engine.calculateAlgorithm(emptyFile, ChecksumAlgorithm.CRC32).getOrThrow().hashHex)

        val abc = tempFolder.newFile("abc.txt").apply { writeText("abc") }
        assertEquals("900150983cd24fb0d6963f7d28e17f72", engine.calculateAlgorithm(abc, ChecksumAlgorithm.MD5).getOrThrow().hashHex)
        assertEquals("a9993e364706816aba3e25717850c26c9cd0d89d", engine.calculateAlgorithm(abc, ChecksumAlgorithm.SHA_1).getOrThrow().hashHex)
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", engine.calculateAlgorithm(abc, ChecksumAlgorithm.SHA_256).getOrThrow().hashHex)
        assertEquals("ddaf35a193617abacc417349ae20413112e6fa4e89a97ea20a9eeee64b55d39a2192992a274fc1a836ba3c23a3feebbd454d4423643ce80e2a9ac94fa54ca49f", engine.calculateAlgorithm(abc, ChecksumAlgorithm.SHA_512).getOrThrow().hashHex)

        // 64KB+1 multi-chunk consistency vs JDK MessageDigest
        val bigPayload = TestPayloads.deterministicBytes(TestPayloads.CHUNK_64K + 1, 0x7E)
        val bigFile = tempFolder.newFile("big.bin").apply { writeBytes(bigPayload) }
        val expectedSha256 = MessageDigest.getInstance("SHA-256").digest(bigPayload).joinToString("") { "%02x".format(it) }
        assertEquals(expectedSha256, engine.calculateAlgorithm(bigFile, ChecksumAlgorithm.SHA_256).getOrThrow().hashHex)

        // calculateAll matches individual SHA-256
        val all = engine.calculateAll(bigFile).getOrThrow()
        assertEquals(4, all.size)
        assertEquals(expectedSha256, all.first { it.algorithm == ChecksumAlgorithm.SHA_256 }.hashHex)

        // matchExpected handles BSD & GNU styles
        assertEquals(ChecksumAlgorithm.SHA_256, engine.matchExpected("SHA256 (big.bin) = ${expectedSha256.uppercase()}", all))
        assertEquals(ChecksumAlgorithm.SHA_256, engine.matchExpected("$expectedSha256  big.bin", all))
        assertNull(engine.matchExpected("00000000", all))

        // Directory and missing file rejected
        assertTrue(engine.calculateAll(tempFolder.newFolder("dir_hash")).isFailure)
        assertTrue(engine.calculateAlgorithm(File(tempFolder.root, "missing"), ChecksumAlgorithm.MD5).isFailure)
    }

    @Test
    fun checksumEngine_parseChecksumContentHandlesGnuAndBsd() {
        val engine = ChecksumEngine()
        val content = """
            # comment line
            d41d8cd98f00b204e9800998ecf8427e  empty.bin
            e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855 *binary.bin
            SHA256 (archive.zip) = BA7816BF8F01CFEA414140DE5DAE2223B00361A396177A9CB410FF61F20015AD
        """.trimIndent()
        val records = engine.parseChecksumContent(content)
        assertEquals(3, records.size)
        assertEquals(ChecksumAlgorithm.MD5, records[0].algorithm)
        assertEquals("empty.bin", records[0].fileName)
        assertEquals(ChecksumAlgorithm.SHA_256, records[1].algorithm)
        assertEquals("binary.bin", records[1].fileName)
        assertEquals(ChecksumAlgorithm.SHA_256, records[2].algorithm)
        assertEquals("archive.zip", records[2].fileName)
    }

    // --- PathJumpResolver ---

    @Test
    fun pathJumpResolver_normalizesValidatesAndBlocksVault() {
        assertEquals("/storage/emulated/0/Download", PathJumpResolver.normalizeRawPath("""  "/sdcard/Download/"  """, "/storage/emulated/0"))
        assertEquals("/storage/emulated/0/DCIM", PathJumpResolver.normalizeRawPath("file://localhost/storage/emulated/0/DCIM/", "/storage/emulated/0"))
        assertEquals("/storage/emulated/0", PathJumpResolver.normalizeRawPath("/sdcard", "/storage/emulated/0"))

        assertTrue(PathJumpResolver.looksLikeExplicitPath("/tmp/a"))
        assertTrue(PathJumpResolver.looksLikeExplicitPath("file:///tmp/a"))
        assertTrue(PathJumpResolver.looksLikeExplicitPath("""C:\Users\test"""))
        assertFalse(PathJumpResolver.looksLikeExplicitPath("plain search query"))

        assertTrue(PathJumpResolver.isProtectedVaultPath("/storage/emulated/0/vault/secret.jpg"))
        assertTrue(PathJumpResolver.isProtectedVaultPath("/storage/emulated/0/.vault"))
        assertTrue(PathJumpResolver.isProtectedVaultPath("""\storage\emulated\0\VAULT\a"""))
        assertFalse(PathJumpResolver.isProtectedVaultPath("/storage/emulated/0/Download/report.pdf"))

        // Empty / relative / missing
        assertTrue(PathJumpResolver.resolve("   ") is PathResolutionResult.Invalid)
        assertTrue(PathJumpResolver.resolve("Download/file.txt") is PathResolutionResult.Invalid)
        assertTrue(PathJumpResolver.resolve("/definitely/missing/path/xyz") is PathResolutionResult.Invalid)

        // Real directory & file
        val realDir = tempFolder.newFolder("jump_dir")
        val dirRes = PathJumpResolver.resolve(realDir.absolutePath)
        assertTrue(dirRes is PathResolutionResult.Valid)
        assertTrue((dirRes as PathResolutionResult.Valid).target is PathJumpTarget.Directory)

        val realFile = tempFolder.newFile("jump.pdf").apply { writeText("pdf") }
        val fileRes = PathJumpResolver.resolve(realFile.absolutePath)
        assertTrue(fileRes is PathResolutionResult.Valid)
        val docTarget = (fileRes as PathResolutionResult.Valid).target as PathJumpTarget.DocumentFile
        assertEquals("jump.pdf", docTarget.toStorageNode().name)
        assertEquals("application/pdf", docTarget.toStorageNode().mimeType)
    }

    // --- SmartDestinationResolver ---

    @Test
    fun smartDestinationResolver_resolvesStandardFavoritesRecentsAndStorage() {
        val favRepo = FavoritesRepository(context)
        val recRepo = RecentsRepository(context)
        val favDir = tempFolder.newFolder("fav_projects")
        val recDir = tempFolder.newFolder("recent_exports")
        val recFile = tempFolder.newFile("ignore_file.txt")

        favRepo.addFavorite(StorageNode(favDir.absolutePath, "Projects", favDir.absolutePath, isDirectory = true))
        recRepo.recordAccess(StorageNode(recDir.absolutePath, "Exports", recDir.absolutePath, isDirectory = true))
        recRepo.recordAccess(StorageNode(recFile.absolutePath, "ignore_file.txt", recFile.absolutePath, isDirectory = false))

        val favorites = SmartDestinationResolver.getFavoriteDestinations(favRepo)
        assertEquals(1, favorites.size)
        assertTrue(favorites[0].name.startsWith("★"))
        assertEquals("Projects", favorites[0].toStorageNode().name)
        assertEquals(DestinationCategory.FAVORITE, favorites[0].category)

        val recents = SmartDestinationResolver.getRecentDestinations(context, recRepo)
        assertTrue(recents.any { it.name == "Download" })
        assertTrue(recents.any { it.name == "Exports" })
        assertFalse("Files must not appear as folder destinations", recents.any { it.name == "ignore_file.txt" })

        val storages = SmartDestinationResolver.getStorageDestinations(context)
        assertTrue(storages.any { it.name == "Internal" && it.isAvailable })
        assertTrue(storages.any { it.name == "SD Card" })
        assertTrue(storages.any { it.name == "USB" })
        assertNotNull(SmartDestinationResolver.getFavoriteDestinations(null))
    }
}
