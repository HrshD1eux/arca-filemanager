package com.Hrshd1eux.filemanager.integration.flows

import com.Hrshd1eux.filemanager.core.drop.model.DropTransferItem
import com.Hrshd1eux.filemanager.core.drop.server.ArcaDropServer
import com.Hrshd1eux.filemanager.core.ftp.server.ArcaFtpServer
import com.Hrshd1eux.filemanager.core.ftp.server.FtpServerConfig
import com.Hrshd1eux.filemanager.testing.MainDispatcherRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * Tier 1/2 real loopback socket torture flow for:
 * 1) ArcaDropServer: busy-port auto-fallback, PIN gate, GET /, GET /api/items,
 *    valid download, traversal sanitization, raw body upload, stop releases port immediately.
 * 2) ArcaFtpServer: bad auth rejected, valid auth PWD/MKD/STOR/RETR/DELE/RNFR/RNTO,
 *    traversal CWD ../../ clamped to root, stop releases socket cleanly.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ArcaDropAndFtpRealSocketFlowTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var receiveDir: File
    private lateinit var sharedDir: File
    private lateinit var ftpRootDir: File

    @Before
    fun setUp() {
        receiveDir = tempFolder.newFolder("drop_receive")
        sharedDir = tempFolder.newFolder("drop_shared")
        ftpRootDir = tempFolder.newFolder("ftp_root")
    }

    private fun rawHttpRequest(
        port: Int,
        method: String,
        target: String,
        headers: Map<String, String> = emptyMap(),
        body: ByteArray = ByteArray(0)
    ): Pair<Int, String> {
        val (code, bytes) = rawHttpRequestBytes(port, method, target, headers, body)
        return code to String(bytes, Charsets.UTF_8)
    }

    private fun rawHttpRequestBytes(
        port: Int,
        method: String,
        target: String,
        headers: Map<String, String> = emptyMap(),
        body: ByteArray = ByteArray(0)
    ): Pair<Int, ByteArray> {
        Socket().use { socket ->
            socket.soTimeout = 5_000
            socket.connect(InetSocketAddress("127.0.0.1", port), 3_000)
            val out = socket.getOutputStream()
            val reqHeaders = buildString {
                append("$method $target HTTP/1.1\r\n")
                append("Host: 127.0.0.1:$port\r\n")
                append("Connection: close\r\n")
                if (body.isNotEmpty() || method == "POST") {
                    append("Content-Length: ${body.size}\r\n")
                }
                headers.forEach { (k, v) -> append("$k: $v\r\n") }
                append("\r\n")
            }
            out.write(reqHeaders.toByteArray(Charsets.US_ASCII))
            if (body.isNotEmpty()) {
                out.write(body)
            }
            out.flush()

            val baos = ByteArrayOutputStream()
            val input = socket.getInputStream()
            val buf = ByteArray(8192)
            var n: Int
            while (input.read(buf).also { n = it } != -1) {
                baos.write(buf, 0, n)
            }
            val raw = baos.toByteArray()
            val sep = findHeaderEnd(raw)
            val headerText = if (sep >= 0) String(raw, 0, sep, Charsets.US_ASCII) else String(raw, Charsets.US_ASCII)
            val statusCode = headerText.lineSequence().firstOrNull()
                ?.split(" ")?.getOrNull(1)?.toIntOrNull() ?: 0
            val respBody = if (sep >= 0) raw.copyOfRange(sep + 4, raw.size) else ByteArray(0)
            return statusCode to respBody
        }
    }

    private fun findHeaderEnd(bytes: ByteArray): Int {
        for (i in 0..bytes.size - 4) {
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

    private fun parsePasvPort(pasvReply: String): Int {
        val inside = pasvReply.substringAfter('(').substringBefore(')')
        val parts = inside.split(',').map { it.trim().toInt() }
        return (parts[4] shl 8) or parts[5]
    }

    @Test
    fun arcaDropServer_busyPortFallback_pinGate_apiDownloadUpload_traversalSanitized_stopReleasesPort() {
        val sharedFile = File(sharedDir, "hello_drop.txt").apply {
            writeText("ARCA_DROP_PAYLOAD_12345", Charsets.UTF_8)
        }
        val item = DropTransferItem(
            id = "item-1",
            name = sharedFile.name,
            relativePath = sharedFile.name,
            size = sharedFile.length(),
            mimeType = "text/plain",
            file = sharedFile
        )

        // Hold preferred port busy to verify automatic fallback
        val blocker = ServerSocket(0)
        val busyPort = blocker.localPort
        val pin = "424242"

        val receivedFiles = mutableListOf<String>()
        val server = ArcaDropServer(
            preferredPort = busyPort,
            pinOverride = pin,
            receiveDirectoryProvider = { receiveDir },
            itemsProvider = { listOf(item) },
            sharedTextProvider = { "hello clipboard" },
            ipAddressProvider = { "127.0.0.1" },
            onFileReceived = { name, _, _ -> synchronized(receivedFiles) { receivedFiles.add(name) } }
        )

        try {
            server.start()
            assertTrue("ArcaDropServer must be running", server.isRunning)
            assertNotEquals("Must fall back off busy port $busyPort", busyPort, server.effectivePort)
            val port = server.effectivePort

            // 1. Unauthenticated GET / shows PIN gate (200), wrong PIN -> 401
            val (gateCode, gateHtml) = rawHttpRequest(port, "GET", "/")
            assertEquals(200, gateCode)
            assertTrue("PIN gate HTML should be returned", gateHtml.contains("PIN", ignoreCase = true))

            val (wrongPinCode, _) = rawHttpRequest(port, "GET", "/?pin=000000")
            assertEquals(401, wrongPinCode)

            val (unauthApiCode, _) = rawHttpRequest(port, "GET", "/api/items")
            assertEquals(401, unauthApiCode)

            // 2. Authenticated GET / and GET /api/items
            val (okHomeCode, homeHtml) = rawHttpRequest(port, "GET", "/?pin=$pin")
            assertEquals(200, okHomeCode)
            assertTrue(homeHtml.contains("hello_drop.txt"))

            val (itemsCode, itemsJson) = rawHttpRequest(port, "GET", "/api/items?pin=$pin")
            assertEquals(200, itemsCode)
            assertTrue(itemsJson.contains("hello_drop.txt"))
            assertTrue(itemsJson.contains("hello clipboard"))

            // 3. Download valid file
            val (dlCode, dlBody) = rawHttpRequestBytes(port, "GET", "/file/item-1?pin=$pin")
            assertEquals(200, dlCode)
            assertArrayEquals(sharedFile.readBytes(), dlBody)

            // 4. Download traversal / unknown ID rejected with 404
            val (travCode, _) = rawHttpRequest(port, "GET", "/file/..%2F..%2Fetc%2Fpasswd?pin=$pin")
            assertEquals(404, travCode)

            // 5. Upload with traversal filename is sanitized inside receiveDir
            val uploadPayload = "UPLOADED_VIA_LOOPBACK_DROP".toByteArray(Charsets.UTF_8)
            val (upCode, _) = rawHttpRequest(
                port = port,
                method = "POST",
                target = "/upload?pin=$pin&filename=..%2F..%2Fevil_escape.txt",
                body = uploadPayload
            )
            assertEquals(200, upCode)
            assertFalse("Traversal escape must NEVER land outside receiveDir", File(receiveDir.parentFile, "evil_escape.txt").exists())
            val sanitizedName = ArcaDropServer.sanitizeUploadFilename("../../evil_escape.txt")
            val landedFile = File(receiveDir, sanitizedName)
            assertTrue("Sanitized upload must land strictly inside receiveDir", landedFile.exists())
            assertArrayEquals(uploadPayload, landedFile.readBytes())

            // 6. Stop releases port immediately
            server.stop()
            assertFalse(server.isRunning)
            ServerSocket().use { rebind ->
                rebind.reuseAddress = true
                rebind.bind(InetSocketAddress("127.0.0.1", port))
                assertEquals(port, rebind.localPort)
            }
        } finally {
            server.stop()
            runCatching { blocker.close() }
        }
    }

    @Test
    fun arcaFtpServer_authCrudTraversalClamp_andCleanSocketRelease() = runBlocking {
        // Reserve ephemeral port, release it immediately to pass to FtpServerConfig
        val ephemeralPort = ServerSocket(0).use { it.localPort }
        val outsideSecret = File(ftpRootDir.parentFile, "outside_secret.txt").apply {
            writeText("TOP_SECRET_OUTSIDE_ROOT")
        }

        val config = FtpServerConfig(
            port = ephemeralPort,
            username = "tester",
            password = "secret",
            isAnonymousAllowed = false,
            rootDirectoryPath = ftpRootDir.absolutePath,
            isReadOnly = false,
            shareApkEnabled = false
        )
        val ftpServer = ArcaFtpServer(config = config, dispatcher = Dispatchers.IO)

        try {
            ftpServer.start().getOrThrow()
            assertTrue(ftpServer.isRunning)
            val port = ftpServer.effectivePort

            Socket().use { control ->
                control.soTimeout = 5_000
                control.connect(InetSocketAddress("127.0.0.1", port), 3_000)
                val reader = BufferedReader(InputStreamReader(control.getInputStream(), Charsets.UTF_8))
                val writer = BufferedWriter(OutputStreamWriter(control.getOutputStream(), Charsets.UTF_8))

                fun readLine(): String = reader.readLine()
                fun send(cmd: String): String {
                    writer.write("$cmd\r\n")
                    writer.flush()
                    return readLine()
                }

                // Welcome banner
                assertTrue(readLine().startsWith("220"))

                // Unauthenticated command rejected
                assertTrue(send("PWD").startsWith("530"))

                // Bad credentials rejected
                assertTrue(send("USER tester").startsWith("331"))
                assertTrue(send("PASS wrong").startsWith("530"))

                // Valid auth succeeds
                assertTrue(send("USER tester").startsWith("331"))
                assertTrue(send("PASS secret").startsWith("230"))

                // PWD starts at root
                assertTrue(send("PWD").contains("\"/\""))

                // Traversal CWD ../../ must stay clamped at "/"
                val cwdReply = send("CWD ../../../etc")
                assertTrue("Expected clamped/rejected CWD reply, got $cwdReply", cwdReply.startsWith("250") || cwdReply.startsWith("550"))
                assertTrue("PWD must remain at root \"/\" after traversal attempt", send("PWD").contains("\"/\""))

                // MKD + STOR via PASV
                assertTrue(send("MKD docs").startsWith("257"))
                val pasvStor = send("PASV")
                assertTrue(pasvStor.startsWith("227"))
                val storDataPort = parsePasvPort(pasvStor)
                val filePayload = "FTP_LOOPBACK_TEST_BYTES".toByteArray(Charsets.UTF_8)
                Socket("127.0.0.1", storDataPort).use { dataSock ->
                    assertTrue(send("STOR /docs/note.txt").startsWith("150"))
                    dataSock.getOutputStream().write(filePayload)
                    dataSock.getOutputStream().flush()
                }
                assertTrue(readLine().startsWith("226"))
                assertArrayEquals(filePayload, File(ftpRootDir, "docs/note.txt").readBytes())

                // RETR verifies exact uploaded bytes
                val pasvRetr = send("PASV")
                assertTrue(pasvRetr.startsWith("227"))
                val retrDataPort = parsePasvPort(pasvRetr)
                val downloaded = ByteArrayOutputStream()
                Socket("127.0.0.1", retrDataPort).use { dataSock ->
                    assertTrue(send("RETR /docs/note.txt").startsWith("150"))
                    dataSock.getInputStream().copyTo(downloaded)
                }
                assertTrue(readLine().startsWith("226"))
                assertArrayEquals(filePayload, downloaded.toByteArray())

                // RNFR / RNTO
                assertTrue(send("RNFR /docs/note.txt").startsWith("350"))
                assertTrue(send("RNTO /docs/renamed.txt").startsWith("250"))
                assertTrue(File(ftpRootDir, "docs/renamed.txt").exists())

                // DELE
                assertTrue(send("DELE /docs/renamed.txt").startsWith("250"))
                assertFalse(File(ftpRootDir, "docs/renamed.txt").exists())

                // Outside root file untouched
                assertTrue(outsideSecret.exists())

                assertTrue(send("QUIT").startsWith("221"))
            }

            // Stop releases socket cleanly
            ftpServer.stop()
            assertFalse(ftpServer.isRunning)
            ServerSocket().use { rebind ->
                rebind.reuseAddress = true
                rebind.bind(InetSocketAddress("127.0.0.1", port))
                assertEquals(port, rebind.localPort)
            }
        } finally {
            ftpServer.stop()
        }
    }
}
