package com.Hrshd1eux.filemanager.core.drop.server

import com.Hrshd1eux.filemanager.core.drop.model.DropSessionOutcome
import com.Hrshd1eux.filemanager.core.drop.model.DropTransferItem
import com.Hrshd1eux.filemanager.core.drop.model.formatDropDurationMs
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.Socket
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.zip.ZipInputStream

class ArcaDropServerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var receiveDir: File
    private lateinit var shareDir: File
    private var sharedItems: List<DropTransferItem> = emptyList()
    private var sharedText: String? = null
    private val receivedFiles = Collections.synchronizedList(mutableListOf<Triple<String, String, Long>>())
    private val receivedTexts = Collections.synchronizedList(mutableListOf<String>())
    private val receivingProgressEvents = Collections.synchronizedList(mutableListOf<com.Hrshd1eux.filemanager.core.drop.model.DropReceivingProgress?>())

    private lateinit var server: ArcaDropServer

    @Before
    fun setUp() {
        receiveDir = tempFolder.newFolder("receive")
        shareDir = tempFolder.newFolder("share")
        receivingProgressEvents.clear()
        server = ArcaDropServer(
            preferredPort = 0,
            pinOverride = "482910",
            receiveDirectoryProvider = { receiveDir },
            itemsProvider = { sharedItems },
            sharedTextProvider = { sharedText },
            ipAddressProvider = { "192.168.1.50" },
            onFileReceived = { name, path, size -> receivedFiles.add(Triple(name, path, size)) },
            onTextReceived = { text -> receivedTexts.add(text) },
            onReceivingProgress = { receivingProgressEvents.add(it) }
        )
        server.start()
    }

    @After
    fun tearDown() {
        server.stop()
    }

    @Test
    fun pinAuthenticationGate_andSessionCookieFlow() {
        // 1. Unauthenticated GET / shows PIN form and no portal payload
        val gateResp = sendRawHttp("GET / HTTP/1.1\r\nHost: 127.0.0.1:${server.effectivePort}\r\nConnection: close\r\n\r\n")
        assertEquals(200, gateResp.statusCode)
        val gateHtml = gateResp.body.toString(Charsets.UTF_8)
        assertTrue(gateHtml.contains("ARCA Drop"))
        assertTrue(gateHtml.contains("Enter the 6-digit PIN shown on your Android device"))

        // 2. Unauthenticated API call returns 401
        val apiUnauth = sendRawHttp("GET /api/status HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n")
        assertEquals(401, apiUnauth.statusCode)

        // 3. Authenticated GET /?pin=482910 sets HttpOnly; SameSite=Strict cookie & light-theme portal with vector SVG logo
        sharedText = "Hello <script>alert(1)</script> & friends"
        val authed = sendRawHttp("GET /?pin=482910 HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n")
        assertEquals(200, authed.statusCode)
        val setCookie = authed.headers["set-cookie"] ?: ""
        assertTrue(setCookie.contains("arca_drop_pin=482910"))
        assertTrue(setCookie.contains("HttpOnly"))
        assertTrue(setCookie.contains("SameSite=Strict"))

        val portalHtml = authed.body.toString(Charsets.UTF_8)
        assertTrue("Portal should use light theme background #F8FAFC", portalHtml.contains("#F8FAFC"))
        assertTrue("Portal should include parallel multi-file download", portalHtml.contains("downloadSelectedParallel"))
        assertTrue("Portal should include multi-file upload pool", portalHtml.contains("MAX_CONCURRENT_LARGE_UPLOADS"))
        assertTrue("Portal should render per-file upload list", portalHtml.contains("uploadFileList"))
        assertTrue("Portal should render per-file download list", portalHtml.contains("dlFileList"))
        assertTrue("Portal should expose upload cancellation", portalHtml.contains("cancelUploadTask"))
        assertTrue("Portal should expose download cancellation", portalHtml.contains("cancelDownloadTask"))
        assertTrue("Portal should format millisecond completion times", portalHtml.contains("formatDurationMs"))
        assertTrue("Portal should report transfer events to Android", portalHtml.contains("reportTransferEvent"))
        assertTrue("Shared text must be XSS-escaped", portalHtml.contains("&lt;script&gt;alert(1)&lt;/script&gt;"))
        assertFalse("Raw unescaped script tag must not appear", portalHtml.contains("<script>alert(1)</script>"))

        // 4. Subsequent request using Cookie alone succeeds
        val withCookie = sendRawHttp(
            "GET /api/status HTTP/1.1\r\nHost: localhost\r\nCookie: arca_drop_pin=482910\r\nConnection: close\r\n\r\n"
        )
        assertEquals(200, withCookie.statusCode)
        assertTrue(withCookie.body.toString(Charsets.UTF_8).contains("\"running\":true"))

        // 5. Open logo & favicon routes serve original ARCA PNG logo without auth
        val faviconPng = sendRawHttp("GET /favicon.png HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n")
        assertEquals(200, faviconPng.statusCode)
        assertEquals("image/png", faviconPng.headers["content-type"])
        assertTrue(faviconPng.body.size > 1000)
        assertEquals(0x89.toByte(), faviconPng.body[0])
        assertEquals('P'.code.toByte(), faviconPng.body[1])
        assertEquals('N'.code.toByte(), faviconPng.body[2])
        assertEquals('G'.code.toByte(), faviconPng.body[3])

        val faviconIco = sendRawHttp("GET /favicon.ico HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n")
        assertEquals(200, faviconIco.statusCode)
        assertEquals("image/png", faviconIco.headers["content-type"])

        val faviconSvg = sendRawHttp("GET /favicon.svg HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n")
        assertEquals(200, faviconSvg.statusCode)
        assertTrue(faviconSvg.body.toString(Charsets.UTF_8).contains("<svg"))
    }

    @Test
    fun dnsRebindingHostAndOriginProtection_blocksExternalHosts() {
        val evilHost = sendRawHttp(
            "GET /?pin=482910 HTTP/1.1\r\nHost: attacker.example.com:8765\r\nConnection: close\r\n\r\n"
        )
        assertEquals(403, evilHost.statusCode)

        val evilOptions = sendRawHttp(
            "OPTIONS /upload HTTP/1.1\r\nHost: 192.168.1.50:8765\r\nOrigin: https://evil.com\r\nConnection: close\r\n\r\n"
        )
        assertEquals(403, evilOptions.statusCode)

        val localOptions = sendRawHttp(
            "OPTIONS /upload HTTP/1.1\r\nHost: 192.168.1.50:8765\r\nOrigin: http://192.168.1.50:8765\r\nConnection: close\r\n\r\n"
        )
        assertEquals(204, localOptions.statusCode)
        assertFalse(localOptions.headers["access-control-allow-origin"] == "*")
    }

    @Test
    fun fileRangeDownload_andRecursiveFolderZipStreaming() {
        val subFolder = File(shareDir, "Project/nested").apply { mkdirs() }
        val file1 = File(shareDir, "notes.txt").apply { writeText("0123456789ABCDEF") }
        val file2 = File(subFolder, "readme.md").apply { writeText("Nested folder file") }

        sharedItems = listOf(
            DropTransferItem(
                id = "item-1",
                name = "notes.txt",
                relativePath = "notes.txt",
                mimeType = "text/plain",
                size = file1.length(),
                file = file1
            ),
            DropTransferItem(
                id = "item-2",
                name = "readme.md",
                relativePath = "Project/nested/readme.md",
                mimeType = "text/markdown",
                size = file2.length(),
                file = file2
            )
        )

        // Partial Range request (bytes=4-9 => "456789")
        val partial = sendRawHttp(
            "GET /file/item-1 HTTP/1.1\r\nHost: 127.0.0.1\r\nX-Arca-Drop-Pin: 482910\r\nRange: bytes=4-9\r\nConnection: close\r\n\r\n"
        )
        assertEquals(206, partial.statusCode)
        assertEquals("456789", partial.body.toString(Charsets.UTF_8))

        // Streaming ZIP /download-all preserves relative folder tree
        val zipResp = sendRawHttp(
            "GET /download-all HTTP/1.1\r\nHost: 127.0.0.1\r\nX-Arca-Drop-Pin: 482910\r\nConnection: close\r\n\r\n"
        )
        assertEquals(200, zipResp.statusCode)
        val entries = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(zipResp.body)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entries[entry.name] = zis.readBytes().toString(Charsets.UTF_8)
                entry = zis.nextEntry
            }
        }
        assertEquals("0123456789ABCDEF", entries["notes.txt"])
        assertEquals("Nested folder file", entries["Project/nested/readme.md"])

        // Selective ZIP /download-all?ids=item-2 excludes unselected files
        val selectedZipResp = sendRawHttp(
            "GET /download-all?ids=item-2 HTTP/1.1\r\nHost: 127.0.0.1\r\nX-Arca-Drop-Pin: 482910\r\nConnection: close\r\n\r\n"
        )
        assertEquals(200, selectedZipResp.statusCode)
        val selectedEntries = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(selectedZipResp.body)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                selectedEntries[entry.name] = zis.readBytes().toString(Charsets.UTF_8)
                entry = zis.nextEntry
            }
        }
        assertEquals(1, selectedEntries.size)
        assertEquals("Nested folder file", selectedEntries["Project/nested/readme.md"])
    }

    @Test
    fun concurrentMultiFileUploads_aggregateProgressAndPreserveAllFiles() {
        receivingProgressEvents.clear()
        val payloadA = ByteArray(240_000) { i -> ((i * 13 + 3) and 0xFF).toByte() }
        val payloadB = ByteArray(240_000) { i -> ((i * 29 + 11) and 0xFF).toByte() }
        val payloadC = ByteArray(48_000) { i -> ((i * 7 + 5) and 0xFF).toByte() }

        val initA = sendRawHttp(
            "POST /api/upload/init?filename=same.bin&size=${payloadA.size} HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
        )
        val initB = sendRawHttp(
            "POST /api/upload/init?filename=same.bin&size=${payloadB.size} HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
        )
        val idA = Regex("\"uploadId\":\"([^\"]+)\"").find(initA.body.toString(Charsets.UTF_8))!!.groupValues[1]
        val idB = Regex("\"uploadId\":\"([^\"]+)\"").find(initB.body.toString(Charsets.UTF_8))!!.groupValues[1]

        val pool = Executors.newFixedThreadPool(5)
        try {
            val midA1 = payloadA.copyOfRange(0, 120_000)
            val midA2 = payloadA.copyOfRange(120_000, payloadA.size)
            val midB1 = payloadB.copyOfRange(0, 120_000)
            val midB2 = payloadB.copyOfRange(120_000, payloadB.size)

            val futures = listOf(
                pool.submit(Callable {
                    sendRawHttp(
                        header = "POST /api/upload/chunk?id=$idA&offset=0 HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nContent-Length: ${midA1.size}\r\nConnection: close\r\n\r\n",
                        body = midA1
                    )
                }),
                pool.submit(Callable {
                    sendRawHttp(
                        header = "POST /api/upload/chunk?id=$idB&offset=120000 HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nContent-Length: ${midB2.size}\r\nConnection: close\r\n\r\n",
                        body = midB2
                    )
                }),
                pool.submit(Callable {
                    sendRawHttp(
                        header = "POST /upload?filename=small.bin HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nContent-Length: ${payloadC.size}\r\nConnection: close\r\n\r\n",
                        body = payloadC
                    )
                }),
                pool.submit(Callable {
                    sendRawHttp(
                        header = "POST /api/upload/chunk?id=$idA&offset=120000 HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nContent-Length: ${midA2.size}\r\nConnection: close\r\n\r\n",
                        body = midA2
                    )
                }),
                pool.submit(Callable {
                    sendRawHttp(
                        header = "POST /api/upload/chunk?id=$idB&offset=0 HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nContent-Length: ${midB1.size}\r\nConnection: close\r\n\r\n",
                        body = midB1
                    )
                })
            )
            for (f in futures) {
                assertEquals(200, f.get().statusCode)
            }
        } finally {
            pool.shutdownNow()
        }

        // Before completing B, completing A must keep progress non-null because B is still open
        val completeA = sendRawHttp(
            "POST /api/upload/complete?id=$idA HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
        )
        assertEquals(200, completeA.statusCode)
        assertTrue(receivingProgressEvents.lastOrNull() != null)

        val completeB = sendRawHttp(
            "POST /api/upload/complete?id=$idB HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
        )
        assertEquals(200, completeB.statusCode)
        assertEquals(null, receivingProgressEvents.lastOrNull())
        val snapshot = synchronized(receivingProgressEvents) { receivingProgressEvents.toList() }
        assertTrue(snapshot.filterNotNull().any { it.fileName.contains("2 files") || it.fileName.contains("3 files") })

        val saved1 = File(receiveDir, "same.bin")
        val saved2 = File(receiveDir, "same_1.bin")
        val saved3 = File(receiveDir, "small.bin")
        assertTrue(saved1.exists())
        assertTrue(saved2.exists())
        assertTrue(saved3.exists())
        assertArrayEquals(payloadC, saved3.readBytes())
        val digests = setOf(
            saved1.readBytes().contentHashCode(),
            saved2.readBytes().contentHashCode()
        )
        assertEquals(
            setOf(payloadA.contentHashCode(), payloadB.contentHashCode()),
            digests
        )
    }

    @Test
    fun uploadFileAtomicWithCollisionAndTraversalSanitization_andReceiveText() {
        val payload1 = "First file bytes".toByteArray(Charsets.UTF_8)
        val upload1 = sendRawHttp(
            header = "POST /upload?filename=../../report.txt HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nContent-Length: ${payload1.size}\r\nConnection: close\r\n\r\n",
            body = payload1
        )
        assertEquals(200, upload1.statusCode)

        val expectedFirst = File(receiveDir, "report.txt")
        assertTrue("Traversal must be stripped so file lands directly in receiveDir", expectedFirst.exists())
        assertArrayEquals(payload1, expectedFirst.readBytes())

        // Duplicate filename should save as report_1.txt without overwriting report.txt
        val payload2 = "Second file bytes".toByteArray(Charsets.UTF_8)
        val upload2 = sendRawHttp(
            header = "POST /upload?filename=report.txt HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nContent-Length: ${payload2.size}\r\nConnection: close\r\n\r\n",
            body = payload2
        )
        assertEquals(200, upload2.statusCode)
        val expectedSecond = File(receiveDir, "report_1.txt")
        assertTrue(expectedSecond.exists())
        assertArrayEquals(payload2, expectedSecond.readBytes())
        assertArrayEquals(payload1, expectedFirst.readBytes())
        assertEquals(2, receivedFiles.size)

        // Receive text snippet
        val textBody = "Clipboard snippet from browser".toByteArray(Charsets.UTF_8)
        val textResp = sendRawHttp(
            header = "POST /api/text HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nContent-Length: ${textBody.size}\r\nConnection: close\r\n\r\n",
            body = textBody
        )
        assertEquals(200, textResp.statusCode)
        assertEquals(listOf("Clipboard snippet from browser"), receivedTexts)
    }

    @Test
    fun apiItemsEndpoint_returnsRealtimeItemsAndSharedText() {
        val testFile = File(shareDir, "photo.jpg").apply { writeBytes(ByteArray(1024)) }
        sharedItems = listOf(
            DropTransferItem(
                id = "item-img",
                name = "photo.jpg",
                relativePath = "photo.jpg",
                mimeType = "image/jpeg",
                size = 1024L,
                file = testFile
            )
        )
        sharedText = "Dynamic text update"

        val resp = sendRawHttp("GET /api/items HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nConnection: close\r\n\r\n")
        assertEquals(200, resp.statusCode)
        val bodyStr = resp.body.toString(Charsets.UTF_8)
        assertTrue(bodyStr.contains("\"id\":\"item-img\""))
        assertTrue(bodyStr.contains("\"name\":\"photo.jpg\""))
        assertTrue(bodyStr.contains("\"totalSizeBytes\":1024"))
        assertTrue(bodyStr.contains("\"sharedText\":\"Dynamic text update\""))
    }

    @Test
    fun uploadFile_emitsReceivingProgressAndClearsOnCompletion() {
        receivingProgressEvents.clear()
        val data = ByteArray(65_536 * 2) { 0x42 }
        val resp = sendRawHttp(
            header = "POST /upload?filename=large_file.bin HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nContent-Length: ${data.size}\r\nConnection: close\r\n\r\n",
            body = data
        )
        assertEquals(200, resp.statusCode)
        assertTrue(receivingProgressEvents.isNotEmpty())
        val firstProgress = receivingProgressEvents.first()
        assertTrue(firstProgress != null)
        assertEquals("large_file.bin", firstProgress?.fileName)
        assertEquals(data.size.toLong(), firstProgress?.totalBytes)
        // Last event should be null to indicate idle
        val lastEvent = receivingProgressEvents.last()
        assertEquals(null, lastEvent)
    }

    @Test
    fun chunkedParallelUpload_assemblesOutOfOrderChunks_andCleansIncomplete() {
        val totalBytes = 600_000
        val payload = ByteArray(totalBytes) { i -> ((i * 31 + 7) and 0xFF).toByte() }
        val expectedDigest = MessageDigest.getInstance("SHA-256").digest(payload)

        // 1. Initialize chunked upload
        val initResp = sendRawHttp(
            "POST /api/upload/init?filename=../../parallel_movie.mp4&size=$totalBytes HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
        )
        assertEquals(200, initResp.statusCode)
        val initJson = initResp.body.toString(Charsets.UTF_8)
        val uploadId = Regex("\"uploadId\":\"([^\"]+)\"").find(initJson)?.groupValues?.get(1)
        assertTrue(!uploadId.isNullOrBlank())

        // 2. Upload 4 chunks concurrently out of order
        val chunkBounds = listOf(
            0 to 150_000,
            150_000 to 300_000,
            300_000 to 450_000,
            450_000 to totalBytes
        ).reversed()

        val pool = Executors.newFixedThreadPool(4)
        try {
            val futures = chunkBounds.map { (start, end) ->
                pool.submit(Callable {
                    val slice = payload.copyOfRange(start, end)
                    sendRawHttp(
                        header = "POST /api/upload/chunk?id=$uploadId&offset=$start HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nContent-Length: ${slice.size}\r\nConnection: close\r\n\r\n",
                        body = slice
                    )
                })
            }
            for (f in futures) {
                assertEquals(200, f.get().statusCode)
            }
        } finally {
            pool.shutdownNow()
        }

        // 3. Complete chunked upload
        val completeResp = sendRawHttp(
            "POST /api/upload/complete?id=$uploadId HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
        )
        assertEquals(200, completeResp.statusCode)

        val savedFile = File(receiveDir, "parallel_movie.mp4")
        assertTrue(savedFile.exists())
        assertEquals(totalBytes.toLong(), savedFile.length())
        val actualDigest = MessageDigest.getInstance("SHA-256").digest(savedFile.readBytes())
        assertArrayEquals(expectedDigest, actualDigest)

        // 4. Incomplete chunked upload (gap in middle) must fail complete with 400 and delete temp file
        val incompleteInit = sendRawHttp(
            "POST /api/upload/init?filename=broken.bin&size=1000 HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
        )
        val brokenId = Regex("\"uploadId\":\"([^\"]+)\"").find(incompleteInit.body.toString(Charsets.UTF_8))?.groupValues?.get(1)
        val firstHalf = ByteArray(400) { 1 }
        val chunkOne = sendRawHttp(
            header = "POST /api/upload/chunk?id=$brokenId&offset=0 HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nContent-Length: ${firstHalf.size}\r\nConnection: close\r\n\r\n",
            body = firstHalf
        )
        assertEquals(200, chunkOne.statusCode)
        val brokenComplete = sendRawHttp(
            "POST /api/upload/complete?id=$brokenId HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
        )
        assertEquals(400, brokenComplete.statusCode)
        assertFalse(File(receiveDir, "broken.bin").exists())
        val danglingTempFiles = receiveDir.listFiles()?.filter { it.name.startsWith(".arca_drop_chunk_") } ?: emptyList()
        assertTrue(danglingTempFiles.isEmpty())
    }

    @Test
    fun httpKeepAlive_reusesSingleSocketForMultipleRequests() {
        val f = File(shareDir, "ping.txt").apply { writeText("PONG!") }
        sharedItems = listOf(
            DropTransferItem("ping", "ping.txt", "ping.txt", "text/plain", f.length(), file = f)
        )

        Socket("127.0.0.1", server.effectivePort).use { socket ->
            socket.soTimeout = 5000
            val out = socket.getOutputStream()
            val input = socket.getInputStream().bufferedReader(Charsets.US_ASCII)

            // Request 1 (keep-alive)
            out.write("GET /api/status HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\n\r\n".toByteArray(Charsets.US_ASCII))
            out.flush()
            var status1 = input.readLine()
            assertTrue(status1.contains("200 OK"))
            var len1 = 0
            while (true) {
                val line = input.readLine()
                if (line.isNullOrEmpty()) break
                if (line.startsWith("Content-Length:", ignoreCase = true)) {
                    len1 = line.substringAfter(':').trim().toInt()
                }
            }
            val body1 = CharArray(len1)
            assertEquals(len1, input.read(body1, 0, len1))
            assertTrue(String(body1).contains("\"running\":true"))

            // Request 2 on SAME socket (Connection: close)
            out.write("GET /file/ping HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
            out.flush()
            var status2 = input.readLine()
            assertTrue(status2.contains("200 OK"))
            var len2 = 0
            while (true) {
                val line = input.readLine()
                if (line.isNullOrEmpty()) break
                if (line.startsWith("Content-Length:", ignoreCase = true)) {
                    len2 = line.substringAfter(':').trim().toInt()
                }
            }
            val body2 = CharArray(len2)
            assertEquals(len2, input.read(body2, 0, len2))
            assertEquals("PONG!", String(body2))
        }
    }

    @Test
    fun formatDropDurationMs_formatsSecondsAndMilliseconds() {
        assertEquals("0s 000ms", formatDropDurationMs(0L))
        assertEquals("0s 045ms", formatDropDurationMs(45L))
        assertEquals("3s 245ms", formatDropDurationMs(3245L))
        assertEquals("1m 5s 012ms", formatDropDurationMs(65_012L))
    }

    @Test
    fun cancelUpload_abortsActiveChunkSession_cleansTempFiles_returns410_andClearsProgress() {
        val totalBytes = 200_000
        val initResp = sendRawHttp(
            "POST /api/upload/init?filename=cancel_me.bin&size=$totalBytes HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
        )
        assertEquals(200, initResp.statusCode)
        val uploadId = Regex("\"uploadId\":\"([^\"]+)\"").find(initResp.body.toString(Charsets.UTF_8))?.groupValues?.get(1)
        assertTrue(!uploadId.isNullOrBlank())

        // Allow progress throttle window to pass so chunk byte update emits cleanly
        Thread.sleep(220L)

        val firstChunk = ByteArray(50_000) { 0x5A }
        val chunkResp = sendRawHttp(
            header = "POST /api/upload/chunk?id=$uploadId&offset=0 HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nContent-Length: ${firstChunk.size}\r\nConnection: close\r\n\r\n",
            body = firstChunk
        )
        assertEquals(200, chunkResp.statusCode)

        val latestProgress = receivingProgressEvents.filterNotNull().lastOrNull()
        assertTrue("Expected activeFiles entry for $uploadId", latestProgress?.activeFiles?.any {
            it.uploadId == uploadId && it.canCancel && it.bytesReceived == 50_000L
        } == true)

        val cancelled = server.cancelUpload(uploadId!!)
        assertTrue("Expected server.cancelUpload to return true", cancelled)
        assertEquals(null, receivingProgressEvents.lastOrNull())

        val danglingTempFiles = receiveDir.listFiles()?.filter { it.name.startsWith(".arca_drop_chunk_") } ?: emptyList()
        assertTrue("Expected temp files to be deleted on cancel", danglingTempFiles.isEmpty())

        val secondChunkResp = sendRawHttp(
            header = "POST /api/upload/chunk?id=$uploadId&offset=50000 HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nContent-Length: ${firstChunk.size}\r\nConnection: close\r\n\r\n",
            body = firstChunk
        )
        assertEquals(410, secondChunkResp.statusCode)

        val completeResp = sendRawHttp(
            "POST /api/upload/complete?id=$uploadId HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
        )
        assertEquals(410, completeResp.statusCode)
        assertFalse(File(receiveDir, "cancel_me.bin").exists())
    }

    @Test
    fun cancelAllActiveUploads_andOnFileTransferCompletedDurationTracking() {
        data class CompletedRecord(val name: String, val path: String, val size: Long, val durationMs: Long)
        val completedRecords = Collections.synchronizedList(mutableListOf<CompletedRecord>())
        val isolatedServer = ArcaDropServer(
            preferredPort = 0,
            pinOverride = "482910",
            receiveDirectoryProvider = { receiveDir },
            itemsProvider = { emptyList() },
            sharedTextProvider = { null },
            ipAddressProvider = { "192.168.1.50" },
            onFileReceived = { _, _, _ -> },
            onFileTransferCompleted = { name, path, size, durationMs ->
                completedRecords.add(CompletedRecord(name, path, size, durationMs))
            }
        )
        isolatedServer.start()
        try {
            fun sendToIsolated(header: String, body: ByteArray = ByteArray(0)): RawHttpResponse {
                Socket("127.0.0.1", isolatedServer.effectivePort).use { sock ->
                    sock.soTimeout = 5000
                    val out = sock.getOutputStream()
                    out.write(header.toByteArray(Charsets.US_ASCII))
                    if (body.isNotEmpty()) out.write(body)
                    out.flush()
                    val raw = sock.getInputStream().readBytes()
                    val sep = findHeaderSeparator(raw)
                    val hdrBytes = if (sep >= 0) raw.copyOfRange(0, sep) else raw
                    val bdyBytes = if (sep >= 0) raw.copyOfRange(sep + 4, raw.size) else ByteArray(0)
                    val hdrLines = hdrBytes.toString(Charsets.US_ASCII).split("\r\n")
                    val code = hdrLines.firstOrNull()?.split(' ')?.getOrNull(1)?.toIntOrNull() ?: 0
                    return RawHttpResponse(code, emptyMap(), bdyBytes)
                }
            }

            // Upload one complete file and verify durationMs is reported
            val doneInit = sendToIsolated(
                "POST /api/upload/init?filename=done_timed.bin&size=1000 HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
            )
            val doneId = Regex("\"uploadId\":\"([^\"]+)\"").find(doneInit.body.toString(Charsets.UTF_8))!!.groupValues[1]
            val payload = ByteArray(1000) { 7 }
            Thread.sleep(25L)
            assertEquals(
                200,
                sendToIsolated(
                    "POST /api/upload/chunk?id=$doneId&offset=0 HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nContent-Length: 1000\r\nConnection: close\r\n\r\n",
                    payload
                ).statusCode
            )
            assertEquals(
                200,
                sendToIsolated(
                    "POST /api/upload/complete?id=$doneId HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                ).statusCode
            )
            assertEquals(1, completedRecords.size)
            assertEquals("done_timed.bin", completedRecords[0].name)
            assertEquals(1000L, completedRecords[0].size)
            assertTrue("Expected positive transfer duration", completedRecords[0].durationMs >= 20L)

            // Start an active upload then cancel all
            val activeInit = sendToIsolated(
                "POST /api/upload/init?filename=aborted_all.bin&size=4000 HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
            )
            val activeId = Regex("\"uploadId\":\"([^\"]+)\"").find(activeInit.body.toString(Charsets.UTF_8))!!.groupValues[1]
            assertEquals(
                200,
                sendToIsolated(
                    "POST /api/upload/chunk?id=$activeId&offset=0 HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nContent-Length: 1000\r\nConnection: close\r\n\r\n",
                    payload
                ).statusCode
            )

            isolatedServer.cancelAllActiveUploads()

            val postCancelChunk = sendToIsolated(
                "POST /api/upload/chunk?id=$activeId&offset=1000 HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nContent-Length: 1000\r\nConnection: close\r\n\r\n",
                payload
            )
            assertEquals(410, postCancelChunk.statusCode)
            assertFalse(File(receiveDir, "aborted_all.bin").exists())
            val danglingTempFiles = receiveDir.listFiles()?.filter { it.name.startsWith(".arca_drop_chunk_") } ?: emptyList()
            assertTrue(danglingTempFiles.isEmpty())
        } finally {
            isolatedServer.stop()
        }
    }

    @Test
    fun browserAbortChunkedUpload_logsCancellationAndRecordsSessionOutcome() {
        data class EndedEvent(
            val name: String,
            val outcome: DropSessionOutcome,
            val bytesTransferred: Long,
            val totalBytes: Long,
            val durationMs: Long
        )
        val logs = Collections.synchronizedList(mutableListOf<Pair<String, Boolean>>())
        val endedEvents = Collections.synchronizedList(mutableListOf<EndedEvent>())
        val isolatedServer = ArcaDropServer(
            preferredPort = 0,
            pinOverride = "482910",
            receiveDirectoryProvider = { receiveDir },
            itemsProvider = { emptyList() },
            sharedTextProvider = { null },
            ipAddressProvider = { "192.168.1.50" },
            onLog = { msg, err -> logs.add(msg to err) },
            onTransferEnded = { name, outcome, bytes, total, dur, _ ->
                endedEvents.add(EndedEvent(name, outcome, bytes, total, dur))
            }
        )
        isolatedServer.start()
        try {
            val initResp = sendRawHttp(
                "POST /api/upload/init?filename=movie_cancel.mp4&size=100000 HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nContent-Length: 0\r\nConnection: close\r\n\r\n",
                port = isolatedServer.effectivePort
            )
            assertEquals(200, initResp.statusCode)
            val uploadId = Regex("\"uploadId\":\"([^\"]+)\"").find(initResp.body.toString(Charsets.UTF_8))!!.groupValues[1]

            val partial = ByteArray(25_000) { 0x33 }
            assertEquals(
                200,
                sendRawHttp(
                    "POST /api/upload/chunk?id=$uploadId&offset=0 HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nContent-Length: ${partial.size}\r\nConnection: close\r\n\r\n",
                    partial,
                    isolatedServer.effectivePort
                ).statusCode
            )

            val abortResp = sendRawHttp(
                "POST /api/upload/abort?id=$uploadId&name=movie_cancel.mp4&loaded=30000&total=100000&durationMs=4211 HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nContent-Length: 0\r\nConnection: close\r\n\r\n",
                port = isolatedServer.effectivePort
            )
            assertEquals(200, abortResp.statusCode)

            val danglingTempFiles = receiveDir.listFiles()?.filter { it.name.startsWith(".arca_drop_chunk_") } ?: emptyList()
            assertTrue(danglingTempFiles.isEmpty())
            assertTrue(
                "Expected cancellation log with movie_cancel.mp4 and 4s 211ms",
                logs.any { (msg, err) -> !err && msg.startsWith("Cancelled receive: movie_cancel.mp4") && msg.contains("4s 211ms") }
            )
            val event = endedEvents.singleOrNull()
            assertTrue(event != null)
            assertEquals(DropSessionOutcome.CANCELLED, event!!.outcome)
            assertEquals(30_000L, event.bytesTransferred)
            assertEquals(100_000L, event.totalBytes)
            assertEquals(4211L, event.durationMs)
        } finally {
            isolatedServer.stop()
        }
    }

    @Test
    fun browserTransferEventEndpoint_logsDownloadOutcomesAndDeduplicatesCancel() {
        data class EndedEvent(
            val name: String,
            val outcome: DropSessionOutcome,
            val bytesTransferred: Long,
            val totalBytes: Long,
            val durationMs: Long
        )
        val logs = Collections.synchronizedList(mutableListOf<Pair<String, Boolean>>())
        val endedEvents = Collections.synchronizedList(mutableListOf<EndedEvent>())
        val isolatedServer = ArcaDropServer(
            preferredPort = 0,
            pinOverride = "482910",
            receiveDirectoryProvider = { receiveDir },
            itemsProvider = { emptyList() },
            sharedTextProvider = { null },
            ipAddressProvider = { "192.168.1.50" },
            onLog = { msg, err -> logs.add(msg to err) },
            onTransferEnded = { name, outcome, bytes, total, dur, _ ->
                endedEvents.add(EndedEvent(name, outcome, bytes, total, dur))
            }
        )
        isolatedServer.start()
        try {
            fun postEvent(jsonBody: String): Int {
                val bytes = jsonBody.toByteArray(Charsets.UTF_8)
                return sendRawHttp(
                    "POST /api/transfer/event HTTP/1.1\r\nHost: localhost\r\nX-Arca-Drop-Pin: 482910\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n",
                    bytes,
                    isolatedServer.effectivePort
                ).statusCode
            }

            assertEquals(200, postEvent("""{"name":"archive.zip","direction":"SENT","status":"COMPLETED","loaded":50000,"total":50000,"durationMs":3245}"""))
            assertEquals(200, postEvent("""{"name":"video.mp4","direction":"SENT","status":"CANCELLED","loaded":20000,"total":80000,"durationMs":7051,"uploadId":"dl-1"}"""))
            // Duplicate cancel event with same uploadId must not duplicate log or session entry
            assertEquals(200, postEvent("""{"name":"video.mp4","direction":"SENT","status":"CANCELLED","loaded":20000,"total":80000,"durationMs":7051,"uploadId":"dl-1"}"""))
            assertEquals(200, postEvent("""{"name":"broken.zip","direction":"SENT","status":"FAILED","loaded":1000,"total":9000,"durationMs":500}"""))

            assertEquals(3, endedEvents.size)
            assertEquals(DropSessionOutcome.SENT, endedEvents[0].outcome)
            assertEquals(DropSessionOutcome.CANCELLED, endedEvents[1].outcome)
            assertEquals(DropSessionOutcome.FAILED, endedEvents[2].outcome)

            assertTrue(logs.any { (msg, err) -> !err && msg.contains("Saved in browser: archive.zip") && msg.contains("3s 245ms") })
            assertTrue(logs.any { (msg, err) -> !err && msg.startsWith("Cancelled send: video.mp4") && msg.contains("25%") && msg.contains("7s 051ms") })
            assertTrue(logs.any { (msg, err) -> err && msg.startsWith("Send failed: broken.zip") })
        } finally {
            isolatedServer.stop()
        }
    }

    private data class RawHttpResponse(
        val statusCode: Int,
        val headers: Map<String, String>,
        val body: ByteArray
    )

    private fun sendRawHttp(
        header: String,
        body: ByteArray = ByteArray(0),
        port: Int = server.effectivePort
    ): RawHttpResponse {
        Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = 5000
            val out = socket.getOutputStream()
            out.write(header.toByteArray(Charsets.US_ASCII))
            if (body.isNotEmpty()) out.write(body)
            out.flush()

            val raw = socket.getInputStream().readBytes()
            val sep = findHeaderSeparator(raw)
            val headerBytes = if (sep >= 0) raw.copyOfRange(0, sep) else raw
            val bodyBytes = if (sep >= 0) raw.copyOfRange(sep + 4, raw.size) else ByteArray(0)

            val headerLines = headerBytes.toString(Charsets.US_ASCII).split("\r\n")
            val statusCode = headerLines.firstOrNull()?.split(' ')?.getOrNull(1)?.toIntOrNull() ?: 0
            val headersMap = LinkedHashMap<String, String>()
            for (line in headerLines.drop(1)) {
                val colon = line.indexOf(':')
                if (colon > 0) {
                    val k = line.substring(0, colon).trim().lowercase()
                    val v = line.substring(colon + 1).trim()
                    headersMap[k] = if (headersMap.containsKey(k)) "${headersMap[k]}; $v" else v
                }
            }
            return RawHttpResponse(statusCode, headersMap, bodyBytes)
        }
    }

    private fun findHeaderSeparator(bytes: ByteArray): Int {
        for (i in 0..(bytes.size - 4)) {
            if (bytes[i] == '\r'.code.toByte() &&
                bytes[i + 1] == '\n'.code.toByte() &&
                bytes[i + 2] == '\r'.code.toByte() &&
                bytes[i + 3] == '\n'.code.toByte()
            ) {
                return i
            }
        }
        return -1
    }
}
