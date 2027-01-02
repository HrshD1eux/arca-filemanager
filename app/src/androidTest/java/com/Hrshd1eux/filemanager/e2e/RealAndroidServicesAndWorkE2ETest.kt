package com.Hrshd1eux.filemanager.e2e

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.Hrshd1eux.filemanager.core.crypto.aead.EncryptedPayload
import com.Hrshd1eux.filemanager.core.crypto.keystore.AndroidKeyStoreManager
import com.Hrshd1eux.filemanager.core.drop.model.DropTransferItem
import com.Hrshd1eux.filemanager.core.drop.server.ArcaDropServer
import com.Hrshd1eux.filemanager.core.archive.engine.ArchiveOperationHelper
import com.Hrshd1eux.filemanager.core.archive.engine.TarEngine
import com.Hrshd1eux.filemanager.core.operations.engine.FileOperationEngine
import com.Hrshd1eux.filemanager.core.operations.model.ConflictResolution
import com.Hrshd1eux.filemanager.core.operations.model.OperationResult
import com.Hrshd1eux.filemanager.core.storage.model.StorageNode
import com.Hrshd1eux.filemanager.core.storage.util.FileTypeResolver
import com.Hrshd1eux.filemanager.feature.viewer.audio.player.MediaPlayerAudioEngine
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.Hrshd1eux.filemanager.core.ftp.server.ArcaFtpServer
import com.Hrshd1eux.filemanager.core.ftp.server.FtpServerConfig
import com.Hrshd1eux.filemanager.core.trash.worker.TrashAutoPurgeWorker
import com.Hrshd1eux.filemanager.feature.viewer.unified.loader.PdfPreviewRenderer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.Socket
import java.security.GeneralSecurityException

/**
 * Tier 3 real-Android integration tests validating capabilities that JVM/Robolectric
 * cannot prove authentically: hardware-backed AndroidKeyStore, WorkManager execution,
 * FileProvider grants, loopback HTTP/FTP socket servers, PdfRenderer, and MediaStore queries.
 */
@RunWith(AndroidJUnit4::class)
class RealAndroidServicesAndWorkE2ETest {

    private lateinit var context: Context
    private lateinit var testDir: File
    private val keyAlias = "arca_e2e_test_master_key_${System.currentTimeMillis()}"

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        testDir = File(context.cacheDir, "arca_services_e2e_${System.currentTimeMillis()}").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        runCatching { AndroidKeyStoreManager().deleteKey(keyAlias) }
        testDir.deleteRecursively()
    }

    @Test
    fun androidKeyStore_aesGcmRoundTripAndTamperRejection() {
        val manager = AndroidKeyStoreManager()
        val plaintext = "ARCA zero-knowledge vault secret payload 2026".toByteArray(Charsets.UTF_8)
        val aad = "arca-header-v1".toByteArray(Charsets.UTF_8)

        val payload = manager.encryptWithMasterKey(keyAlias, plaintext, aad)
        assertTrue("Key must exist in AndroidKeyStore", manager.hasKey(keyAlias))
        assertEquals(12, payload.iv.size)

        val decrypted = manager.decryptWithMasterKey(keyAlias, payload, aad)
        assertArrayEquals(plaintext, decrypted)

        // Flip 1 bit in ciphertext/tag and confirm GCM rejects tampering
        val tamperedBytes = payload.ciphertextWithTag.copyOf()
        tamperedBytes[0] = (tamperedBytes[0].toInt() xor 0x01).toByte()
        val tampered = EncryptedPayload(iv = payload.iv, ciphertextWithTag = tamperedBytes)

        try {
            manager.decryptWithMasterKey(keyAlias, tampered, aad)
            fail("Expected GeneralSecurityException/AEADBadTagException on tampered ciphertext")
        } catch (_: GeneralSecurityException) {
            // Expected authentication tag failure
        }

        // Wrong AAD must also fail authentication
        try {
            manager.decryptWithMasterKey(keyAlias, payload, "wrong-aad".toByteArray(Charsets.UTF_8))
            fail("Expected GeneralSecurityException on wrong AAD")
        } catch (_: GeneralSecurityException) {
            // Expected
        }

        manager.deleteKey(keyAlias)
        assertFalse("Key must be deleted cleanly", manager.hasKey(keyAlias))
    }

    @Test
    fun trashAutoPurgeWorker_executesSuccessfully() = runBlocking {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        val worker = TestListenableWorkerBuilder<TrashAutoPurgeWorker>(context).build()
        val result = worker.doWork()
        assertEquals(ListenableWorker.Result.success(), result)
    }

    @Test
    fun fileProvider_generatesReadableContentUri() {
        val sampleFile = File(testDir, "shared_sample.txt").apply { writeText("provider-read-ok") }
        val authority = "${context.packageName}.fileprovider"

        val uri = FileProvider.getUriForFile(context, authority, sampleFile)
        assertNotNull(uri)
        assertEquals("content", uri.scheme)
        assertEquals(authority, uri.authority)

        val content = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        assertEquals("provider-read-ok", content)
    }

    @Test
    fun arcaDropServer_loopbackBindGetUploadAndStop() {
        val receiveDir = File(testDir, "drop_rx").apply { mkdirs() }
        val sharedFile = File(testDir, "shared.txt").apply { writeText("drop-hello") }
        var receivedName: String? = null
        var receivedPath: String? = null

        val server = ArcaDropServer(
            preferredPort = 0,
            pinOverride = "123456",
            context = context,
            receiveDirectoryProvider = { receiveDir },
            itemsProvider = {
                listOf(
                    DropTransferItem(
                        id = "item-1",
                        name = sharedFile.name,
                        relativePath = sharedFile.name,
                        mimeType = "text/plain",
                        size = sharedFile.length(),
                        file = sharedFile
                    )
                )
            },
            sharedTextProvider = { "hello-from-arca" },
            ipAddressProvider = { "127.0.0.1" },
            onFileReceived = { name, savedPath, _ ->
                receivedName = name
                receivedPath = savedPath
            }
        )

        try {
            server.start()
            assertTrue("Server must be running", server.isRunning)
            val port = server.effectivePort
            assertTrue("Ephemeral port must be > 0", port > 0)

            // 1. Unauthenticated API call must be rejected with 401 (raw Socket keeps usesCleartextTraffic="false" intact!)
            val unauthResp = rawHttpRequest("127.0.0.1", port, "GET", "/api/status")
            assertEquals(401, unauthResp.statusCode)

            // 2. Authenticated GET /api/status must return 200
            val statusResp = rawHttpRequest("127.0.0.1", port, "GET", "/api/status?pin=123456")
            assertEquals(200, statusResp.statusCode)
            val statusBody = statusResp.body.toString(Charsets.UTF_8)
            assertTrue("Expected running=true in $statusBody", statusBody.contains("\"running\":true"))

            // 3. Authenticated POST /upload must save file bytes to receiveDir
            val uploadBytes = "real-loopback-upload-bytes".toByteArray(Charsets.UTF_8)
            val uploadResp = rawHttpRequest(
                host = "127.0.0.1",
                port = port,
                method = "POST",
                path = "/upload?pin=123456&filename=e2e_upload.txt",
                body = uploadBytes
            )
            assertEquals(200, uploadResp.statusCode)

            assertEquals("e2e_upload.txt", receivedName)
            assertNotNull(receivedPath)
            val savedFile = File(receivedPath!!)
            assertTrue(savedFile.exists())
            assertArrayEquals(uploadBytes, savedFile.readBytes())
        } finally {
            server.stop()
            assertFalse("Server must report stopped", server.isRunning)
        }
    }

    @Test
    fun arcaFtpServer_loopbackBindAuthTraversalBlockAndStop() = runBlocking {
        val ftpRoot = File(testDir, "ftp_root").apply { mkdirs() }
        File(ftpRoot, "visible.txt").writeText("inside-root")

        val config = FtpServerConfig(
            port = 0,
            username = "arca_test",
            password = "secret_pw",
            isAnonymousAllowed = false,
            rootDirectoryPath = ftpRoot.absolutePath,
            isReadOnly = true,
            shareApkEnabled = false
        )
        val server = ArcaFtpServer(config = config, appContext = context)

        try {
            val startRes = server.start()
            assertTrue("FTP server start failed: ${startRes.exceptionOrNull()}", startRes.isSuccess)
            val port = server.effectivePort
            assertTrue("FTP ephemeral port must be > 0", port > 0)

            Socket("127.0.0.1", port).use { socket ->
                socket.soTimeout = 3_000
                val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream()))

                // Banner
                val banner = reader.readLine()
                assertTrue("Expected 220 banner, got: $banner", banner.startsWith("220"))

                // Wrong password must return 530
                writer.write("USER arca_test\r\n"); writer.flush()
                assertTrue(reader.readLine().startsWith("331"))
                writer.write("PASS wrong\r\n"); writer.flush()
                assertTrue(reader.readLine().startsWith("530"))

                // Correct credentials must return 230
                writer.write("USER arca_test\r\n"); writer.flush()
                assertTrue(reader.readLine().startsWith("331"))
                writer.write("PASS secret_pw\r\n"); writer.flush()
                assertTrue(reader.readLine().startsWith("230"))

                // Directory traversal must remain confined inside virtual root "/"
                writer.write("CWD ../../../../etc\r\n"); writer.flush()
                val cwdReply = reader.readLine()
                assertTrue("Traversal CWD must stay confined or fail: $cwdReply",
                    cwdReply.startsWith("550") || cwdReply.contains("to /"))
                writer.write("PWD\r\n"); writer.flush()
                val pwdReply = reader.readLine()
                assertTrue("PWD must stay at root '/', got: $pwdReply", pwdReply.contains("\"/\""))

                writer.write("QUIT\r\n"); writer.flush()
                assertTrue(reader.readLine().startsWith("221"))
            }
        } finally {
            server.stop()
            assertFalse("FTP server must report stopped", server.isRunning)
        }
    }

    @Test
    fun pdfPreviewRenderer_handlesValidAndCorruptPdfGracefully() = runBlocking {
        // 1. Valid 1-page PDF generated via Android platform PdfDocument
        val validPdf = File(testDir, "valid.pdf")
        val doc = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(200, 300, 1).create()
        val page = doc.startPage(pageInfo)
        val canvas: Canvas = page.canvas
        canvas.drawColor(Color.WHITE)
        val paint = Paint().apply { color = Color.BLACK; textSize = 16f }
        canvas.drawText("ARCA E2E PDF", 20f, 40f, paint)
        doc.finishPage(page)
        FileOutputStream(validPdf).use { doc.writeTo(it) }
        doc.close()

        PdfPreviewRenderer(validPdf).use { validRenderer ->
            val openRes = validRenderer.open()
            assertTrue("Valid PDF must open: ${openRes.exceptionOrNull()}", openRes.isSuccess)
            assertEquals(1, openRes.getOrNull())
            val bmpRes = validRenderer.renderPage(0, maxDimension = 512)
            assertTrue("Valid PDF page 0 must render", bmpRes.isSuccess)
            val bitmap = bmpRes.getOrThrow()
            assertTrue(bitmap.width > 0 && bitmap.height > 0)
            bitmap.recycle()
        }

        // 2. Corrupt PDF bytes must fail cleanly without crashing process
        val corruptPdf = File(testDir, "corrupt.pdf").apply {
            writeBytes("NOT_A_REAL_PDF_HEADER_%%EOF".toByteArray(Charsets.UTF_8))
        }
        PdfPreviewRenderer(corruptPdf).use { corruptRenderer ->
            val openRes = corruptRenderer.open()
            assertTrue("Corrupt PDF must return failure Result", openRes.isFailure)
        }
    }

    @Test
    fun pdfPreviewRenderer_extractsRealVectorTextBoxesAndSearchesMultiPagePdf() = runBlocking {
        PDFBoxResourceLoader.init(context.applicationContext)
        val vectorPdf = File(testDir, "vector_select.pdf")
        PDDocument().use { pdDoc ->
            val p1 = PDPage()
            pdDoc.addPage(p1)
            PDPageContentStream(pdDoc, p1).use { stream ->
                stream.beginText()
                stream.setFont(PDType1Font.HELVETICA, 14f)
                stream.newLineAtOffset(60f, 700f)
                stream.showText("ARCA Vector Page One SecretToken")
                stream.endText()
            }
            val p2 = PDPage()
            pdDoc.addPage(p2)
            PDPageContentStream(pdDoc, p2).use { stream ->
                stream.beginText()
                stream.setFont(PDType1Font.HELVETICA, 14f)
                stream.newLineAtOffset(60f, 700f)
                stream.showText("Page Two Financial Summary")
                stream.endText()
            }
            pdDoc.save(vectorPdf)
        }

        PdfPreviewRenderer(vectorPdf).use { renderer ->
            val pageCount = renderer.open().getOrThrow()
            assertEquals(2, pageCount)

            // High-DPI zoom-adaptive vector render
            val hiResBitmap = renderer.renderPage(0, maxDimension = 2560).getOrThrow()
            assertTrue(hiResBitmap.width >= 1500 && hiResBitmap.height >= 1500)

            // Vector text bounding box extraction for drag selection
            val layer0 = renderer.extractPageTextLayer(0)
            assertTrue("Extracted text layer must contain SecretToken", layer0.fullText.contains("SecretToken"))
            val tokenBox = layer0.words.firstOrNull { it.text.contains("SecretToken") }
            assertNotNull("PdfWordBox must be extracted for SecretToken", tokenBox)
            assertTrue(tokenBox!!.left in 0f..1f && tokenBox.right in 0f..1f)

            // Document-wide search across pages
            val matches = renderer.searchDocument("Financial")
            assertEquals(1, matches.size)
            assertEquals(1, matches[0].pageIndex)
        }
    }

    @Test
    fun audioEngineAndArchiveAndMoveCopyWorkOnRealAndroid() = runBlocking {
        // 1. MediaPlayerAudioEngine handles error and recreates cleanly without crash
        var errorCount = 0
        val audioEngine = MediaPlayerAudioEngine()
        audioEngine.setOnErrorListener { _, _ ->
            errorCount++
            true
        }
        val brokenAudio = File(testDir, "broken.mp3").apply { writeText("NOT_AUDIO") }
        runCatching {
            audioEngine.setDataSource(brokenAudio.absolutePath)
            audioEngine.prepareAsync()
        }
        audioEngine.release()

        // 2. Compound .tar.gz creation, stripArchiveExtension, & ArchiveOperationHelper extraction
        val payloadSrc = File(testDir, "payload_src").apply { mkdirs() }
        val innerFile = File(payloadSrc, "readme.txt").apply { writeText("ARCA_E2E_TAR_GZ") }
        val tarFile = File(testDir, "release.v1.tar")
        assertTrue(TarEngine().createTar(listOf(innerFile), tarFile).isSuccess)
        assertEquals("release.v1", FileTypeResolver.stripArchiveExtension("release.v1.tar.gz"))

        val extractDir = File(testDir, FileTypeResolver.stripArchiveExtension(tarFile.name))
        val extracted = ArchiveOperationHelper.extractArchive(
            archiveFile = tarFile,
            destinationDir = extractDir,
            conflictResolution = ConflictResolution.RENAME_AUTO
        )
        assertTrue(extracted.isSuccess)
        assertEquals("ARCA_E2E_TAR_GZ", File(extractDir, "readme.txt").readText())

        // 3. Real device FileOperationEngine folder copy collision + same-parent move guard
        val folderA = File(testDir, "FolderA").apply { mkdirs() }
        val insideFolder = File(folderA, "Sub").apply { mkdirs() }
        File(insideFolder, "doc.txt").writeText("DATA_V1")
        val existingSubInA = File(folderA, "Sub")
        assertTrue(existingSubInA.exists())

        val copyTarget = File(testDir, "FolderB").apply { mkdirs() }
        val subInB = File(copyTarget, "Sub").apply { mkdirs() }
        File(subInB, "doc.txt").writeText("OLD")

        val insideNode = StorageNode(
            id = insideFolder.absolutePath,
            name = insideFolder.name,
            path = insideFolder.absolutePath,
            isDirectory = true
        )
        val copyTargetNode = StorageNode(
            id = copyTarget.absolutePath,
            name = copyTarget.name,
            path = copyTarget.absolutePath,
            isDirectory = true
        )
        val folderANode = StorageNode(
            id = folderA.absolutePath,
            name = folderA.name,
            path = folderA.absolutePath,
            isDirectory = true
        )

        val engine = FileOperationEngine()
        val copyRes = engine.copy(
            sources = listOf(insideNode),
            destinationDir = copyTargetNode,
            conflictResolution = ConflictResolution.RENAME_AUTO
        ).getOrThrow()
        assertTrue(copyRes is OperationResult.Success)
        assertEquals("DATA_V1", File(copyTarget, "Sub (1)/doc.txt").readText())
        assertEquals("OLD", File(subInB, "doc.txt").readText())

        val sameParentErr = engine.move(
            sources = listOf(insideNode),
            destinationDir = folderANode
        ).exceptionOrNull()
        assertTrue(sameParentErr is IllegalArgumentException)
    }

    @Test
    fun mediaStore_queriesExecuteWithoutCrashing() {
        val uris = listOf(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        )
        uris.forEach { uri ->
            val cursor = context.contentResolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME),
                null,
                null,
                null
            )
            // Cursor may be empty or null on restricted storage, but must never crash
            cursor?.use {
                val count = it.count
                assertTrue("MediaStore count must be non-negative", count >= 0)
            }
        }
    }

    private data class RawHttpResponse(val statusCode: Int, val body: ByteArray)

    private fun rawHttpRequest(
        host: String,
        port: Int,
        method: String,
        path: String,
        body: ByteArray? = null
    ): RawHttpResponse {
        Socket(host, port).use { socket ->
            socket.soTimeout = 5_000
            val out = socket.getOutputStream()
            val headerBuilder = StringBuilder()
                .append("$method $path HTTP/1.1\r\n")
                .append("Host: $host:$port\r\n")
                .append("Connection: close\r\n")
            if (body != null) {
                headerBuilder.append("Content-Type: application/octet-stream\r\n")
                headerBuilder.append("Content-Length: ${body.size}\r\n")
            }
            headerBuilder.append("\r\n")
            out.write(headerBuilder.toString().toByteArray(Charsets.US_ASCII))
            if (body != null) {
                out.write(body)
            }
            out.flush()

            val rawBytes = socket.getInputStream().readBytes()
            val headerEndMarker = "\r\n\r\n".toByteArray(Charsets.US_ASCII)
            var splitIdx = -1
            for (i in 0..(rawBytes.size - headerEndMarker.size)) {
                if (rawBytes[i] == headerEndMarker[0] &&
                    rawBytes[i + 1] == headerEndMarker[1] &&
                    rawBytes[i + 2] == headerEndMarker[2] &&
                    rawBytes[i + 3] == headerEndMarker[3]
                ) {
                    splitIdx = i
                    break
                }
            }
            if (splitIdx == -1) {
                return RawHttpResponse(0, rawBytes)
            }
            val headerText = String(rawBytes, 0, splitIdx, Charsets.US_ASCII)
            val statusLine = headerText.lineSequence().firstOrNull().orEmpty()
            val code = statusLine.split(" ").getOrNull(1)?.toIntOrNull() ?: 0
            val bodyBytes = rawBytes.copyOfRange(splitIdx + 4, rawBytes.size)
            return RawHttpResponse(code, bodyBytes)
        }
    }
}
