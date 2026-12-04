package com.Hrshd1eux.filemanager.core.drop.server

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import com.Hrshd1eux.filemanager.core.drop.model.DropReceivingFileProgress
import com.Hrshd1eux.filemanager.core.drop.model.DropReceivingProgress
import com.Hrshd1eux.filemanager.core.drop.model.DropSessionOutcome
import com.Hrshd1eux.filemanager.core.drop.model.DropTransferItem
import com.Hrshd1eux.filemanager.core.drop.model.formatDropDurationMs
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import com.Hrshd1eux.filemanager.core.network.util.LocalLanNetworkUtil
import com.Hrshd1eux.filemanager.core.storage.util.FileFormatter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Zero-cloud embedded HTTP ServerSocket engine for ARCA Drop.
 * Streams files, uncompressed folder ZIP trees, HTTP 206 Byte-Range slices,
 * and parallel chunked browser uploads with 256 KB I/O buffers, 1 MB TCP socket windows,
 * HTTP/1.1 keep-alive, DNS-rebinding host validation, and 6-digit PIN auth.
 */
class ArcaDropServer(
    private val preferredPort: Int = DEFAULT_PORT,
    private val idleTimeoutMs: Long = IDLE_TIMEOUT_MS,
    private val pinOverride: String? = null,
    private val context: Context? = null,
    private val contentResolver: ContentResolver? = context?.contentResolver,
    private val receiveDirectoryProvider: () -> File,
    private val itemsProvider: () -> List<DropTransferItem>,
    private val sharedTextProvider: () -> String?,
    private val ipAddressProvider: () -> String? = { LocalLanNetworkUtil.getLocalIpAddress() },
    private val onIpChanged: (String?) -> Unit = {},
    private val onFileReceived: (name: String, savedPath: String, sizeBytes: Long) -> Unit = { _, _, _ -> },
    private val onFileTransferCompleted: (name: String, savedPath: String, sizeBytes: Long, durationMs: Long) -> Unit = { name, path, size, _ ->
        onFileReceived(name, path, size)
    },
    private val onTextReceived: (text: String) -> Unit = {},
    private val onTransferProgress: (sentDelta: Long, receivedDelta: Long) -> Unit = { _, _ -> },
    private val onReceivingProgress: (DropReceivingProgress?) -> Unit = {},
    private val onActiveConnectionsChanged: (Int) -> Unit = {},
    private val onLog: (message: String, isError: Boolean) -> Unit = { _, _ -> },
    private val onTransferEnded: (
        name: String,
        outcome: DropSessionOutcome,
        bytesTransferred: Long,
        totalBytes: Long,
        durationMs: Long,
        savedPath: String
    ) -> Unit = { _, _, _, _, _, _ -> },
    private val onIdleTimeout: () -> Unit = {}
) {
    companion object {
        const val DEFAULT_PORT = 8765
        const val IDLE_TIMEOUT_MS = 15 * 60 * 1000L
        const val DEFAULT_CHUNK_SIZE_BYTES = 4 * 1024 * 1024
        private const val BUFFER_SIZE = 262_144
        private const val SOCKET_BUFFER_BYTES = 1_048_576
        private const val SOCKET_TIMEOUT_MS = 60_000
        private const val KEEP_ALIVE_TIMEOUT_MS = 15_000
        private const val PROGRESS_THROTTLE_MS = 200L
        private const val MAX_HEADER_LINE_BYTES = 16_384
        private const val MAX_TEXT_BODY_BYTES = 262_144L
        private const val MAX_EVENT_BODY_BYTES = 8_192L
        private const val COOKIE_NAME = "arca_drop_pin"
        private val eventJson = Json { ignoreUnknownKeys = true }

        fun generatePin(): String {
            val random = SecureRandom()
            val num = random.nextInt(1_000_000)
            return num.toString().padStart(6, '0')
        }

        fun sanitizeUploadFilename(rawName: String?): String {
            val trimmed = rawName?.trim()?.replace('\\', '/') ?: ""
            val leaf = trimmed.substringAfterLast('/')
                .replace("..", "")
                .replace(Regex("[\\r\\n\\u0000/:*?\"<>|]"), "_")
                .trim(' ', '.')
            return leaf.ifEmpty { "upload_${System.currentTimeMillis()}" }
        }

        fun sanitizeZipEntryPath(rawPath: String, fallbackName: String): String {
            val parts = rawPath.replace('\\', '/')
                .split('/')
                .map { it.trim() }
                .filter { it.isNotEmpty() && it != "." && it != ".." }
            val joined = parts.joinToString("/")
            return joined.ifEmpty { sanitizeUploadFilename(fallbackName) }
        }
    }

    private class ChunkedUploadSession(
        val id: String,
        val cleanName: String,
        val targetDir: File,
        val tempFile: File,
        val totalSize: Long,
        val raf: RandomAccessFile,
        val channel: FileChannel,
        val startTimeMs: Long = System.currentTimeMillis()
    ) {
        val bytesReceived = AtomicLong(0L)
        val completedRanges = ConcurrentHashMap<Long, Long>()
        val pendingProgressDelta = AtomicLong(0L)
        val lastReportMs = AtomicLong(0L)
        val finalized = AtomicBoolean(false)
        val aborted = AtomicBoolean(false)
    }

    @Serializable
    private data class DropClientEventPayload(
        val name: String = "",
        val direction: String = "SENT",
        val status: String = "COMPLETED",
        val loaded: Long = 0L,
        val total: Long = 0L,
        val durationMs: Long = 0L,
        val uploadId: String? = null
    )

    private class LegacyUploadTracker(
        val id: String,
        val fileName: String,
        val totalSize: Long,
        val socket: Socket? = null,
        val startTimeMs: Long = System.currentTimeMillis()
    ) {
        val bytesReceived = AtomicLong(0L)
        val aborted = AtomicBoolean(false)
    }

    @Volatile
    var isRunning: Boolean = false
        private set

    @Volatile
    var effectivePort: Int = 0
        private set

    val sessionPin: String = pinOverride ?: generatePin()

    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private var workerPool: ExecutorService? = null
    private var monitorScope: CoroutineScope? = null
    private val activeConnections = AtomicInteger(0)
    private val lastActivityMs = AtomicLong(System.currentTimeMillis())
    private val chunkSessions = ConcurrentHashMap<String, ChunkedUploadSession>()
    private val activeLegacyUploads = ConcurrentHashMap<String, LegacyUploadTracker>()
    private val cancelledUploadIds = java.util.Collections.synchronizedSet(LinkedHashSet<String>())
    private val lastAggregatedProgressMs = AtomicLong(0L)
    private val destinationLock = Any()

    @Synchronized
    fun start() {
        if (isRunning) return

        val socket = try {
            ServerSocket().apply {
                reuseAddress = true
                runCatching { receiveBufferSize = SOCKET_BUFFER_BYTES }
                bind(java.net.InetSocketAddress(preferredPort))
            }
        } catch (_: IOException) {
            ServerSocket().apply {
                reuseAddress = true
                runCatching { receiveBufferSize = SOCKET_BUFFER_BYTES }
                bind(java.net.InetSocketAddress(0))
            }
        }

        serverSocket = socket
        effectivePort = socket.localPort
        isRunning = true
        lastActivityMs.set(System.currentTimeMillis())
        workerPool = Executors.newCachedThreadPool()

        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        monitorScope = scope
        startMonitorLoop(scope)

        val acceptLoop = Thread({
            onLog("ARCA Drop HTTP server listening on port $effectivePort", false)
            while (isRunning && !socket.isClosed) {
                try {
                    val client = socket.accept()
                    runCatching {
                        client.tcpNoDelay = true
                        client.sendBufferSize = SOCKET_BUFFER_BYTES
                        client.receiveBufferSize = SOCKET_BUFFER_BYTES
                    }
                    lastActivityMs.set(System.currentTimeMillis())
                    workerPool?.execute { handleClient(client) }
                } catch (_: SocketException) {
                    break
                } catch (e: Exception) {
                    if (isRunning) {
                        onLog("Accept error: ${e.message ?: "Socket error"}", true)
                    }
                }
            }
        }, "ArcaDropAcceptThread")
        acceptLoop.isDaemon = true
        acceptLoop.start()
        acceptThread = acceptLoop
    }

    @Synchronized
    fun stop() {
        if (!isRunning && serverSocket == null) return
        isRunning = false
        runCatching { serverSocket?.close() }
        serverSocket = null
        monitorScope?.cancel()
        monitorScope = null
        cleanupAllChunkSessions()
        workerPool?.shutdownNow()
        workerPool = null
        acceptThread?.interrupt()
        acceptThread = null
        effectivePort = 0
        activeConnections.set(0)
        onActiveConnectionsChanged(0)
        onLog("ARCA Drop server stopped", false)
    }

    private fun recordCancelledUploadId(uploadId: String): Boolean {
        return synchronized(cancelledUploadIds) {
            if (uploadId in cancelledUploadIds) {
                false
            } else {
                if (cancelledUploadIds.size >= 128) {
                    val first = cancelledUploadIds.firstOrNull()
                    if (first != null) cancelledUploadIds.remove(first)
                }
                cancelledUploadIds.add(uploadId)
                true
            }
        }
    }

    private fun logAndRecordCancellation(
        name: String,
        directionWord: String,
        bytesTransferred: Long,
        totalBytes: Long,
        durationMs: Long
    ) {
        val safeTotal = totalBytes.coerceAtLeast(bytesTransferred).coerceAtLeast(0L)
        val safeBytes = bytesTransferred.coerceIn(0L, safeTotal)
        val safeDur = durationMs.coerceAtLeast(0L)
        val pct = if (safeTotal > 0L) ((safeBytes * 100L) / safeTotal).toInt().coerceIn(0, 100) else 0
        onLog(
            "Cancelled $directionWord: $name (${FileFormatter.formatFileSize(safeBytes)} / ${FileFormatter.formatFileSize(safeTotal)} • $pct%) at ${formatDropDurationMs(safeDur)}",
            false
        )
        onTransferEnded(name, DropSessionOutcome.CANCELLED, safeBytes, safeTotal, safeDur, "")
    }

    fun cancelUpload(uploadId: String): Boolean {
        val chunkSession = chunkSessions.remove(uploadId)
        if (chunkSession != null) {
            recordCancelledUploadId(uploadId)
            chunkSession.aborted.set(true)
            val received = chunkSession.bytesReceived.get()
            val total = chunkSession.totalSize
            val durMs = (System.currentTimeMillis() - chunkSession.startTimeMs).coerceAtLeast(0L)
            runCatching { chunkSession.channel.close() }
            runCatching { chunkSession.raf.close() }
            runCatching { chunkSession.tempFile.delete() }
            logAndRecordCancellation(chunkSession.cleanName, "receive", received, total, durMs)
            emitAggregatedReceivingProgress(force = true)
            return true
        }
        val legacy = activeLegacyUploads.remove(uploadId)
        if (legacy != null) {
            recordCancelledUploadId(uploadId)
            legacy.aborted.set(true)
            val received = legacy.bytesReceived.get()
            val total = legacy.totalSize
            val durMs = (System.currentTimeMillis() - legacy.startTimeMs).coerceAtLeast(0L)
            runCatching { legacy.socket?.close() }
            logAndRecordCancellation(legacy.fileName, "receive", received, total, durMs)
            emitAggregatedReceivingProgress(force = true)
            return true
        }
        return false
    }

    fun cancelAllActiveUploads() {
        val chunkIds = chunkSessions.keys.toList()
        val legacyIds = activeLegacyUploads.keys.toList()
        for (id in chunkIds) {
            cancelUpload(id)
        }
        for (id in legacyIds) {
            cancelUpload(id)
        }
        emitAggregatedReceivingProgress(force = true)
    }

    private fun cleanupAllChunkSessions() {
        val sessions = chunkSessions.values.toList()
        chunkSessions.clear()
        val legacys = activeLegacyUploads.values.toList()
        activeLegacyUploads.clear()
        for (session in sessions) {
            session.aborted.set(true)
            runCatching { session.channel.close() }
            runCatching { session.raf.close() }
            runCatching { session.tempFile.delete() }
        }
        for (l in legacys) {
            l.aborted.set(true)
            runCatching { l.socket?.close() }
        }
        cancelledUploadIds.clear()
        onReceivingProgress(null)
    }

    private fun emitAggregatedReceivingProgress(force: Boolean = false) {
        val activeChunks = chunkSessions.values.filter { !it.finalized.get() && !it.aborted.get() }
        val activeLegacy = activeLegacyUploads.values.filter { !it.aborted.get() }
        val totalActive = activeChunks.size + activeLegacy.size
        if (totalActive == 0) {
            lastAggregatedProgressMs.set(0L)
            onReceivingProgress(null)
            return
        }

        val now = System.currentTimeMillis()
        if (!force) {
            val prev = lastAggregatedProgressMs.get()
            if (now - prev < PROGRESS_THROTTLE_MS || !lastAggregatedProgressMs.compareAndSet(prev, now)) {
                return
            }
        } else {
            lastAggregatedProgressMs.set(now)
        }

        var sumReceived = 0L
        var sumTotal = 0L
        var earliestStart = Long.MAX_VALUE
        var leadName: String? = null
        val fileRows = ArrayList<DropReceivingFileProgress>(totalActive)

        for (s in activeChunks) {
            if (leadName == null) leadName = s.cleanName
            val fTotal = s.totalSize.coerceAtLeast(0L)
            val fRec = s.bytesReceived.get().coerceIn(0L, fTotal)
            val fElapsed = (now - s.startTimeMs).coerceAtLeast(0L)
            val fSpeed = if (fElapsed >= 50L) (fRec * 1000.0 / fElapsed).toLong() else 0L
            val fEta = if (fSpeed > 0L && fTotal > fRec) ((fTotal - fRec) * 1000L) / fSpeed else null
            sumTotal += fTotal
            sumReceived += fRec
            if (s.startTimeMs < earliestStart) earliestStart = s.startTimeMs
            fileRows.add(
                DropReceivingFileProgress(
                    uploadId = s.id,
                    fileName = s.cleanName,
                    bytesReceived = fRec,
                    totalBytes = fTotal,
                    elapsedMs = fElapsed,
                    speedBytesPerSec = fSpeed,
                    etaMs = fEta,
                    canCancel = true
                )
            )
        }
        for (l in activeLegacy) {
            if (leadName == null) leadName = l.fileName
            val fTotal = l.totalSize.coerceAtLeast(0L)
            val fRec = l.bytesReceived.get().coerceIn(0L, fTotal)
            val fElapsed = (now - l.startTimeMs).coerceAtLeast(0L)
            val fSpeed = if (fElapsed >= 50L) (fRec * 1000.0 / fElapsed).toLong() else 0L
            val fEta = if (fSpeed > 0L && fTotal > fRec) ((fTotal - fRec) * 1000L) / fSpeed else null
            sumTotal += fTotal
            sumReceived += fRec
            if (l.startTimeMs < earliestStart) earliestStart = l.startTimeMs
            fileRows.add(
                DropReceivingFileProgress(
                    uploadId = l.id,
                    fileName = l.fileName,
                    bytesReceived = fRec,
                    totalBytes = fTotal,
                    elapsedMs = fElapsed,
                    speedBytesPerSec = fSpeed,
                    etaMs = fEta,
                    canCancel = true
                )
            )
        }

        val displayTitle = if (totalActive == 1) {
            leadName ?: "transfer"
        } else {
            "$totalActive files • ${leadName ?: "transfer"}"
        }
        val overallElapsed = if (earliestStart != Long.MAX_VALUE) (now - earliestStart).coerceAtLeast(0L) else 0L
        val speed = if (overallElapsed >= 50L) (sumReceived * 1000.0 / overallElapsed).toLong() else 0L
        val clampedReceived = sumReceived.coerceAtMost(sumTotal)
        val overallEta = if (speed > 0L && sumTotal > clampedReceived) ((sumTotal - clampedReceived) * 1000L) / speed else null

        onReceivingProgress(
            DropReceivingProgress(
                fileName = displayTitle,
                bytesReceived = clampedReceived,
                totalBytes = sumTotal,
                speedBytesPerSec = speed,
                elapsedMs = overallElapsed,
                etaMs = overallEta,
                activeFiles = fileRows
            )
        )
    }

    private fun startMonitorLoop(scope: CoroutineScope) {
        scope.launch {
            var lastKnownIp = ipAddressProvider()
            onIpChanged(lastKnownIp)
            while (isActive && isRunning) {
                delay(2_000L)
                if (!isRunning) break

                val currentIp = ipAddressProvider()
                if (currentIp != lastKnownIp) {
                    lastKnownIp = currentIp
                    onIpChanged(currentIp)
                    onLog(
                        if (currentIp != null) "Network interface updated: $currentIp"
                        else "No local Wi-Fi or Hotspot IP detected",
                        false
                    )
                }

                val idleFor = System.currentTimeMillis() - lastActivityMs.get()
                if (idleTimeoutMs > 0L && idleFor >= idleTimeoutMs && activeConnections.get() == 0) {
                    onLog("Auto-stopped after 15 minutes of inactivity", false)
                    stop()
                    onIdleTimeout()
                    break
                }
            }
        }
    }

    private fun handleClient(socket: Socket) {
        val count = activeConnections.incrementAndGet()
        onActiveConnectionsChanged(count)
        try {
            socket.soTimeout = SOCKET_TIMEOUT_MS
            val input = BufferedInputStream(socket.getInputStream(), BUFFER_SIZE)
            val output = BufferedOutputStream(socket.getOutputStream(), BUFFER_SIZE)

            var requestsHandled = 0
            while (isRunning && !socket.isClosed) {
                socket.soTimeout = if (requestsHandled == 0) SOCKET_TIMEOUT_MS else KEEP_ALIVE_TIMEOUT_MS
                val requestLine = readAsciiLine(input) ?: break
                if (requestLine.isBlank()) continue
                requestsHandled++

                socket.soTimeout = SOCKET_TIMEOUT_MS
                val parts = requestLine.split(' ')
                if (parts.size < 2) {
                    sendSimpleResponse(output, 400, "Bad Request", "Malformed HTTP request")
                    break
                }

                val method = parts[0].uppercase()
                val rawTarget = parts[1]
                val httpVersion = parts.getOrNull(2)?.uppercase() ?: "HTTP/1.1"
                val headers = LinkedHashMap<String, String>()
                while (true) {
                    val line = readAsciiLine(input) ?: break
                    if (line.isEmpty()) break
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        val key = line.substring(0, colon).trim().lowercase()
                        val value = line.substring(colon + 1).trim()
                        headers[key] = value
                    }
                }

                lastActivityMs.set(System.currentTimeMillis())

                val hostHeader = headers["host"]
                if (!isAllowedHostHeader(hostHeader)) {
                    sendSimpleResponse(output, 403, "Forbidden", "Host not permitted")
                    break
                }

                val qIdx = rawTarget.indexOf('?')
                val rawPath = if (qIdx >= 0) rawTarget.substring(0, qIdx) else rawTarget
                val path = if (rawPath.isEmpty()) "/" else rawPath
                val queryParams = if (qIdx >= 0) parseQueryParams(rawTarget.substring(qIdx + 1)) else emptyMap()

                val clientConnection = headers["connection"]?.lowercase()
                val keepAlive = httpVersion == "HTTP/1.1" && clientConnection != "close"

                if (method == "OPTIONS") {
                    handleCorsPreflight(headers["origin"], output, keepAlive)
                    if (!keepAlive) break
                    continue
                }

                if (method == "GET" && (path == "/arca-logo.png" || path == "/favicon.png" || path == "/favicon.ico" || path == "/favicon.svg")) {
                    val pngBytes = ArcaDropHtmlPortal.ARCA_LOGO_PNG_BYTES
                    if (path != "/favicon.svg" && pngBytes != null) {
                        sendBytes(
                            output = output,
                            statusCode = 200,
                            statusText = "OK",
                            contentType = "image/png",
                            body = pngBytes,
                            extraHeaders = listOf("Cache-Control: public, max-age=3600"),
                            keepAlive = keepAlive
                        )
                    } else {
                        sendBytes(
                            output = output,
                            statusCode = 200,
                            statusText = "OK",
                            contentType = "image/svg+xml; charset=utf-8",
                            body = ArcaDropHtmlPortal.ARCA_FAVICON_BYTES,
                            extraHeaders = listOf("Cache-Control: public, max-age=3600"),
                            keepAlive = keepAlive
                        )
                    }
                    if (!keepAlive) break
                    continue
                }

                val suppliedPin = extractPin(queryParams, headers)
                val isAuthenticated = suppliedPin != null && constantTimeEquals(suppliedPin, sessionPin)

                if (!isAuthenticated) {
                    if (method == "GET" && (path == "/" || path == "/index.html")) {
                        val wrongPinAttempted = queryParams.containsKey("pin")
                        val html = ArcaDropHtmlPortal.renderPinGateHtml(
                            errorMessage = if (wrongPinAttempted) "Incorrect PIN. Check the 6-digit code in ARCA." else null
                        )
                        sendBytes(
                            output = output,
                            statusCode = if (wrongPinAttempted) 401 else 200,
                            statusText = if (wrongPinAttempted) "Unauthorized" else "OK",
                            contentType = "text/html; charset=utf-8",
                            body = html.toByteArray(Charsets.UTF_8),
                            keepAlive = false
                        )
                    } else {
                        sendSimpleResponse(output, 401, "Unauthorized", "Valid 6-digit PIN required")
                    }
                    break
                }

                val setCookieHeader = if (queryParams["pin"] == sessionPin) {
                    listOf("Set-Cookie: $COOKIE_NAME=$sessionPin; HttpOnly; SameSite=Strict; Path=/")
                } else {
                    emptyList()
                }

                var canContinueSocket = keepAlive
                when {
                    method == "GET" && (path == "/" || path == "/index.html") -> {
                        val items = itemsProvider()
                        val folderName = receiveDirectoryProvider().name.ifEmpty { "ARCA Drop" }
                        val html = ArcaDropHtmlPortal.renderPortalHtml(
                            items = items,
                            sharedText = sharedTextProvider(),
                            receiveFolderName = folderName,
                            pinToken = sessionPin
                        )
                        sendBytes(
                            output = output,
                            statusCode = 200,
                            statusText = "OK",
                            contentType = "text/html; charset=utf-8",
                            body = html.toByteArray(Charsets.UTF_8),
                            extraHeaders = setCookieHeader,
                            keepAlive = keepAlive
                        )
                    }

                    method == "GET" && path == "/api/status" -> {
                        val items = itemsProvider()
                        val json = """{"running":true,"itemCount":${items.size}}"""
                        sendBytes(
                            output = output,
                            statusCode = 200,
                            statusText = "OK",
                            contentType = "application/json; charset=utf-8",
                            body = json.toByteArray(Charsets.UTF_8),
                            keepAlive = keepAlive
                        )
                    }

                    method == "GET" && path == "/api/items" -> {
                        val items = itemsProvider()
                        val totalSize = items.sumOf { it.size }
                        val sharedText = sharedTextProvider()
                        val json = buildString {
                            append("{\"items\":[")
                            items.forEachIndexed { idx, item ->
                                if (idx > 0) append(',')
                                append('{')
                                append("\"id\":\"").append(ArcaDropHtmlPortal.escapeJson(item.id)).append("\",")
                                append("\"name\":\"").append(ArcaDropHtmlPortal.escapeJson(item.name)).append("\",")
                                append("\"rel\":\"").append(ArcaDropHtmlPortal.escapeJson(item.relativePath)).append("\",")
                                append("\"mime\":\"").append(ArcaDropHtmlPortal.escapeJson(item.mimeType)).append("\",")
                                append("\"size\":").append(item.size).append(',')
                                append("\"sizeText\":\"").append(ArcaDropHtmlPortal.escapeJson(FileFormatter.formatFileSize(item.size))).append('"')
                                append('}')
                            }
                            append("],\"totalSizeBytes\":").append(totalSize)
                            append(",\"totalSizeText\":\"").append(ArcaDropHtmlPortal.escapeJson(FileFormatter.formatFileSize(totalSize))).append('"')
                            if (sharedText != null) {
                                append(",\"sharedText\":\"").append(ArcaDropHtmlPortal.escapeJson(sharedText)).append('"')
                            } else {
                                append(",\"sharedText\":null")
                            }
                            append('}')
                        }
                        sendBytes(
                            output = output,
                            statusCode = 200,
                            statusText = "OK",
                            contentType = "application/json; charset=utf-8",
                            body = json.toByteArray(Charsets.UTF_8),
                            keepAlive = keepAlive
                        )
                    }

                    method == "GET" && path.startsWith("/file/") -> {
                        val id = decodeUrlComponent(path.removePrefix("/file/"))
                        val inline = queryParams["inline"] == "1"
                        canContinueSocket = handleServeFile(id, inline, headers["range"], output, keepAlive)
                    }

                    method == "GET" && path.startsWith("/thumb/") -> {
                        val id = decodeUrlComponent(path.removePrefix("/thumb/"))
                        handleServeThumbnail(id, output, keepAlive)
                    }

                    method == "GET" && path == "/download-all" -> {
                        handleDownloadAllZip(queryParams["ids"], output)
                        canContinueSocket = false
                    }

                    method == "POST" && path == "/api/upload/init" -> {
                        val contentLength = headers["content-length"]?.toLongOrNull() ?: 0L
                        if (contentLength > 0L) {
                            skipFully(input, contentLength)
                        }
                        val filename = queryParams["filename"]
                        val fileSize = queryParams["size"]?.toLongOrNull()
                        if (fileSize == null || fileSize < 0L) {
                            sendSimpleResponse(output, 400, "Bad Request", "Valid file size required")
                            canContinueSocket = false
                        } else {
                            handleChunkedUploadInit(filename, fileSize, output, keepAlive)
                        }
                    }

                    method == "POST" && path == "/api/upload/chunk" -> {
                        val contentLength = headers["content-length"]?.toLongOrNull()
                        val uploadId = queryParams["id"]
                        val offset = queryParams["offset"]?.toLongOrNull()
                        if (contentLength == null || contentLength < 0L || uploadId.isNullOrBlank() || offset == null || offset < 0L) {
                            sendSimpleResponse(output, 400, "Bad Request", "Valid uploadId, offset, and Content-Length required")
                            canContinueSocket = false
                        } else {
                            canContinueSocket = handleChunkedUploadWrite(uploadId, offset, contentLength, input, output, keepAlive)
                        }
                    }

                    method == "POST" && path == "/api/upload/complete" -> {
                        val contentLength = headers["content-length"]?.toLongOrNull() ?: 0L
                        if (contentLength > 0L) {
                            skipFully(input, contentLength)
                        }
                        val uploadId = queryParams["id"]
                        if (uploadId.isNullOrBlank()) {
                            sendSimpleResponse(output, 400, "Bad Request", "Missing uploadId")
                            canContinueSocket = false
                        } else {
                            handleChunkedUploadComplete(uploadId, output, keepAlive)
                        }
                    }

                    method == "POST" && path == "/api/upload/abort" -> {
                        val contentLength = headers["content-length"]?.toLongOrNull() ?: 0L
                        if (contentLength > 0L) {
                            skipFully(input, contentLength)
                        }
                        val uploadId = queryParams["id"]
                        if (!uploadId.isNullOrBlank()) {
                            handleChunkedUploadAbort(
                                uploadId = uploadId,
                                clientName = queryParams["name"],
                                clientLoaded = queryParams["loaded"]?.toLongOrNull(),
                                clientTotal = queryParams["total"]?.toLongOrNull(),
                                clientDurationMs = queryParams["durationMs"]?.toLongOrNull(),
                                reason = queryParams["reason"],
                                silent = queryParams["silent"] == "1"
                            )
                        }
                        sendBytes(
                            output = output,
                            statusCode = 200,
                            statusText = "OK",
                            contentType = "application/json; charset=utf-8",
                            body = """{"aborted":true}""".toByteArray(Charsets.UTF_8),
                            keepAlive = keepAlive
                        )
                    }

                    method == "POST" && path == "/api/transfer/event" -> {
                        val contentLength = headers["content-length"]?.toLongOrNull()
                        if (contentLength == null || contentLength <= 0L || contentLength > MAX_EVENT_BODY_BYTES) {
                            sendSimpleResponse(output, 400, "Bad Request", "Invalid transfer event payload")
                            canContinueSocket = false
                        } else {
                            canContinueSocket = handleTransferEvent(contentLength, input, output, keepAlive)
                        }
                    }

                    method == "POST" && path == "/upload" -> {
                        val contentLength = headers["content-length"]?.toLongOrNull()
                        if (contentLength == null || contentLength < 0L) {
                            sendSimpleResponse(output, 411, "Length Required", "Valid Content-Length required")
                            canContinueSocket = false
                        } else {
                            val filename = queryParams["filename"]
                            val clientUploadId = queryParams["uploadId"]
                            canContinueSocket = handleUpload(filename, contentLength, input, output, keepAlive, socket, clientUploadId)
                        }
                    }

                    method == "POST" && path == "/api/text" -> {
                        val contentLength = headers["content-length"]?.toLongOrNull()
                        if (contentLength == null || contentLength < 0L || contentLength > MAX_TEXT_BODY_BYTES) {
                            sendSimpleResponse(output, 400, "Bad Request", "Invalid text payload length")
                            canContinueSocket = false
                        } else {
                            canContinueSocket = handleReceiveText(contentLength, input, output, keepAlive)
                        }
                    }

                    else -> {
                        sendSimpleResponse(output, 404, "Not Found", "Endpoint not found")
                        canContinueSocket = false
                    }
                }

                if (!canContinueSocket) break
            }
        } catch (_: Exception) {
            // Connection closed or socket timeout
        } finally {
            runCatching { socket.close() }
            val remaining = activeConnections.decrementAndGet().coerceAtLeast(0)
            onActiveConnectionsChanged(remaining)
        }
    }

    private fun handleServeFile(
        itemId: String,
        inlineRequested: Boolean,
        rangeHeader: String?,
        output: BufferedOutputStream,
        keepAlive: Boolean
    ): Boolean {
        val item = itemsProvider().firstOrNull { it.id == itemId }
        if (item == null) {
            sendSimpleResponse(output, 404, "Not Found", "File not found", keepAlive)
            return keepAlive
        }

        val file = item.file
        val uri = item.uri
        val resolver = contentResolver

        val totalSize: Long = when {
            file != null && file.exists() -> file.length()
            uri != null && resolver != null -> item.size
            else -> -1L
        }
        if (totalSize < 0L) {
            sendSimpleResponse(output, 404, "Not Found", "File unreadable", keepAlive)
            return keepAlive
        }

        var startByte = 0L
        var endByte = if (totalSize > 0L) totalSize - 1L else -1L
        var isPartial = false

        if (!rangeHeader.isNullOrBlank() && totalSize > 0L && rangeHeader.startsWith("bytes=", ignoreCase = true)) {
            val spec = rangeHeader.substring(6).trim()
            val dash = spec.indexOf('-')
            if (dash >= 0) {
                val sPart = spec.substring(0, dash).trim()
                val ePart = spec.substring(dash + 1).trim()
                val parsedStart = sPart.toLongOrNull()
                val parsedEnd = ePart.toLongOrNull()
                if (parsedStart != null) {
                    startByte = parsedStart.coerceIn(0L, totalSize - 1L)
                    endByte = (parsedEnd ?: (totalSize - 1L)).coerceIn(startByte, totalSize - 1L)
                    isPartial = true
                } else if (parsedEnd != null && parsedEnd > 0L) {
                    startByte = (totalSize - parsedEnd).coerceAtLeast(0L)
                    endByte = totalSize - 1L
                    isPartial = true
                }
            }
        }

        val lengthToSend = if (totalSize == 0L) 0L else (endByte - startByte + 1L)
        val safeDispositionName = item.name.replace("\"", "_").replace("\r", "").replace("\n", "")
        val lowerName = item.name.lowercase()
        val forceAttachment = lowerName.endsWith(".html") ||
            lowerName.endsWith(".htm") ||
            lowerName.endsWith(".svg") ||
            lowerName.endsWith(".apk") ||
            lowerName.endsWith(".exe") ||
            lowerName.endsWith(".sh") ||
            !inlineRequested

        val disposition = if (forceAttachment) {
            "attachment; filename=\"$safeDispositionName\""
        } else {
            "inline; filename=\"$safeDispositionName\""
        }

        val statusLine = if (isPartial) "HTTP/1.1 206 Partial Content" else "HTTP/1.1 200 OK"
        val connHeader = if (keepAlive) "keep-alive" else "close"
        val headersBuilder = StringBuilder()
            .append(statusLine).append("\r\n")
            .append("Content-Type: ").append(item.mimeType.ifBlank { "application/octet-stream" }).append("\r\n")
            .append("Content-Length: ").append(lengthToSend).append("\r\n")
            .append("Accept-Ranges: bytes\r\n")
            .append("Content-Disposition: ").append(disposition).append("\r\n")
            .append("X-Content-Type-Options: nosniff\r\n")
            .append("Connection: ").append(connHeader).append("\r\n")
        if (keepAlive) {
            headersBuilder.append("Keep-Alive: timeout=15, max=200\r\n")
        }
        if (isPartial) {
            headersBuilder.append("Content-Range: bytes ").append(startByte).append('-').append(endByte)
                .append('/').append(totalSize).append("\r\n")
        }
        headersBuilder.append("\r\n")

        output.write(headersBuilder.toString().toByteArray(Charsets.US_ASCII))

        if (file != null && file.exists()) {
            val sendStartMs = System.currentTimeMillis()
            var pendingDelta = 0L
            var lastProgressFlushMs = sendStartMs
            var copied = 0L
            RandomAccessFile(file, "r").use { raf ->
                val ch = raf.channel
                val rawBuf = ByteArray(BUFFER_SIZE)
                val bb = ByteBuffer.wrap(rawBuf)
                var pos = startByte
                var remaining = lengthToSend
                while (remaining > 0L) {
                    bb.clear()
                    if (remaining < BUFFER_SIZE) {
                        bb.limit(remaining.toInt())
                    }
                    val read = ch.read(bb, pos)
                    if (read <= 0) break
                    output.write(rawBuf, 0, read)
                    pos += read
                    remaining -= read
                    copied += read
                    pendingDelta += read
                    val now = System.currentTimeMillis()
                    lastActivityMs.set(now)
                    if (now - lastProgressFlushMs >= PROGRESS_THROTTLE_MS) {
                        lastProgressFlushMs = now
                        onTransferProgress(pendingDelta, 0L)
                        pendingDelta = 0L
                    }
                }
            }
            if (pendingDelta > 0L) {
                onTransferProgress(pendingDelta, 0L)
            }
            output.flush()
            if (copied > 0L && !isPartial && !inlineRequested) {
                val durMs = (System.currentTimeMillis() - sendStartMs).coerceAtLeast(1L)
                onTransferEnded(item.name, DropSessionOutcome.SENT, copied, totalSize, durMs, "")
                onLog("Sent ${item.name} (${FileFormatter.formatFileSize(copied)}) in ${formatDropDurationMs(durMs)}", false)
            }
            return keepAlive && copied == lengthToSend
        }

        val inputStream: InputStream? = if (uri != null && resolver != null) resolver.openInputStream(uri) else null
        if (inputStream == null) {
            output.flush()
            return false
        }

        val uriSendStartMs = System.currentTimeMillis()
        var pendingDelta = 0L
        var lastProgressFlushMs = uriSendStartMs
        var copied = 0L
        inputStream.use { rawIn ->
            skipFully(rawIn, startByte)
            copied = copyStreamWithLimit(rawIn, output, lengthToSend) { delta ->
                pendingDelta += delta
                val now = System.currentTimeMillis()
                lastActivityMs.set(now)
                if (now - lastProgressFlushMs >= PROGRESS_THROTTLE_MS) {
                    lastProgressFlushMs = now
                    onTransferProgress(pendingDelta, 0L)
                    pendingDelta = 0L
                }
            }
            if (pendingDelta > 0L) {
                onTransferProgress(pendingDelta, 0L)
            }
            output.flush()
            if (copied > 0L && !isPartial && !inlineRequested) {
                val durMs = (System.currentTimeMillis() - uriSendStartMs).coerceAtLeast(1L)
                onTransferEnded(item.name, DropSessionOutcome.SENT, copied, totalSize, durMs, "")
                onLog("Sent ${item.name} (${FileFormatter.formatFileSize(copied)}) in ${formatDropDurationMs(durMs)}", false)
            }
        }
        return keepAlive && copied == lengthToSend
    }

    private fun handleServeThumbnail(
        itemId: String,
        output: BufferedOutputStream,
        keepAlive: Boolean
    ) {
        val item = itemsProvider().firstOrNull { it.id == itemId }
        val file = item?.file
        if (item == null || file == null || !file.exists() || !item.mimeType.startsWith("image/", ignoreCase = true)) {
            sendSimpleResponse(output, 404, "Not Found", "Thumbnail unavailable", keepAlive)
            return
        }

        val jpegBytes = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sampleSize = 1
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            while (maxDim / sampleSize > 360) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val bitmap = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return@runCatching null
            try {
                val baos = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, 78, baos)
                baos.toByteArray()
            } finally {
                bitmap.recycle()
            }
        }.getOrNull()

        if (jpegBytes == null || jpegBytes.isEmpty()) {
            sendSimpleResponse(output, 404, "Not Found", "Thumbnail unavailable", keepAlive)
        } else {
            sendBytes(
                output = output,
                statusCode = 200,
                statusText = "OK",
                contentType = "image/jpeg",
                body = jpegBytes,
                extraHeaders = listOf("Cache-Control: private, max-age=300"),
                keepAlive = keepAlive
            )
        }
    }

    private fun handleDownloadAllZip(rawIds: String?, output: BufferedOutputStream) {
        val allItems = itemsProvider()
        val selectedIdSet = rawIds
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
        val items = if (selectedIdSet.isNullOrEmpty()) {
            allItems
        } else {
            allItems.filter { it.id in selectedIdSet }
        }
        if (items.isEmpty()) {
            sendSimpleResponse(output, 404, "Not Found", "No shared items")
            return
        }

        val headers = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: application/zip\r\n")
            append("Content-Disposition: attachment; filename=\"ARCA_Drop_Files.zip\"\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(headers.toByteArray(Charsets.US_ASCII))
        output.flush()

        val usedEntryNames = HashSet<String>()
        val buffer = ByteArray(BUFFER_SIZE)
        var pendingDelta = 0L
        var lastFlushMs = System.currentTimeMillis()
        ZipOutputStream(output).use { zos ->
            // Store uncompressed for maximum LAN Wi-Fi saturation without CPU bottleneck
            zos.setLevel(Deflater.NO_COMPRESSION)
            for (item in items) {
                val rawEntry = sanitizeZipEntryPath(item.relativePath, item.name)
                var uniqueEntry = rawEntry
                var counter = 1
                while (!usedEntryNames.add(uniqueEntry)) {
                    val dot = rawEntry.lastIndexOf('.')
                    uniqueEntry = if (dot > 0) {
                        "${rawEntry.substring(0, dot)}_$counter${rawEntry.substring(dot)}"
                    } else {
                        "${rawEntry}_$counter"
                    }
                    counter++
                }

                val stream: InputStream? = when {
                    item.file != null && item.file.exists() -> FileInputStream(item.file)
                    item.uri != null && contentResolver != null -> contentResolver.openInputStream(item.uri)
                    else -> null
                }

                if (stream != null) {
                    zos.putNextEntry(ZipEntry(uniqueEntry))
                    stream.use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            zos.write(buffer, 0, read)
                            pendingDelta += read
                            val now = System.currentTimeMillis()
                            lastActivityMs.set(now)
                            if (now - lastFlushMs >= PROGRESS_THROTTLE_MS) {
                                lastFlushMs = now
                                onTransferProgress(pendingDelta, 0L)
                                pendingDelta = 0L
                            }
                        }
                    }
                    zos.closeEntry()
                }
            }
            zos.finish()
        }
        if (pendingDelta > 0L) {
            onTransferProgress(pendingDelta, 0L)
        }
        output.flush()
        onLog("Streamed ${items.size} file(s) as ZIP", false)
    }

    private fun handleChunkedUploadInit(
        rawFilename: String?,
        totalSize: Long,
        output: BufferedOutputStream,
        keepAlive: Boolean
    ) {
        val targetDir = receiveDirectoryProvider()
        if (!targetDir.exists() && !targetDir.mkdirs()) {
            sendSimpleResponse(output, 500, "Internal Server Error", "Cannot create destination folder", keepAlive)
            return
        }

        val cleanName = sanitizeUploadFilename(rawFilename)
        val tempFile = File(targetDir, ".arca_drop_chunk_${UUID.randomUUID()}")
        var raf: RandomAccessFile? = null
        try {
            raf = RandomAccessFile(tempFile, "rw")
            if (totalSize > 0L) {
                raf.setLength(totalSize)
            }
            val sessionId = UUID.randomUUID().toString()
            val session = ChunkedUploadSession(
                id = sessionId,
                cleanName = cleanName,
                targetDir = targetDir,
                tempFile = tempFile,
                totalSize = totalSize,
                raf = raf,
                channel = raf.channel
            )
            chunkSessions[sessionId] = session
            emitAggregatedReceivingProgress(force = true)

            val json = """{"uploadId":"$sessionId","chunkSize":$DEFAULT_CHUNK_SIZE_BYTES,"fileName":"${ArcaDropHtmlPortal.escapeJson(cleanName)}"}"""
            sendBytes(
                output = output,
                statusCode = 200,
                statusText = "OK",
                contentType = "application/json; charset=utf-8",
                body = json.toByteArray(Charsets.UTF_8),
                keepAlive = keepAlive
            )
        } catch (e: Exception) {
            runCatching { raf?.close() }
            runCatching { tempFile.delete() }
            onLog("Failed to initialize chunked upload for $cleanName: ${e.message ?: "I/O error"}", true)
            sendSimpleResponse(output, 500, "Internal Server Error", "Insufficient storage or I/O error", keepAlive)
        }
    }

    private fun handleChunkedUploadWrite(
        uploadId: String,
        offset: Long,
        contentLength: Long,
        input: BufferedInputStream,
        output: BufferedOutputStream,
        keepAlive: Boolean
    ): Boolean {
        if (uploadId in cancelledUploadIds) {
            sendSimpleResponse(output, 410, "Gone", "Upload cancelled by receiver")
            return false
        }
        val session = chunkSessions[uploadId]
        if (session == null || session.finalized.get() || session.aborted.get()) {
            val isCancelled = uploadId in cancelledUploadIds || session?.aborted?.get() == true
            sendSimpleResponse(
                output,
                if (isCancelled) 410 else 404,
                if (isCancelled) "Gone" else "Not Found",
                if (isCancelled) "Upload cancelled by receiver" else "Upload session inactive"
            )
            return false
        }
        if (offset < 0L || contentLength < 0L || offset > session.totalSize || contentLength > (session.totalSize - offset)) {
            sendSimpleResponse(output, 400, "Bad Request", "Chunk offset or length out of bounds")
            return false
        }

        val buffer = ByteArray(BUFFER_SIZE)
        var remaining = contentLength
        var writePos = offset
        var chunkRead = 0L

        return try {
            while (remaining > 0L) {
                if (session.aborted.get()) {
                    sendSimpleResponse(output, 410, "Gone", "Upload cancelled by receiver")
                    return false
                }
                val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                val read = input.read(buffer, 0, toRead)
                if (read <= 0) break

                val bb = ByteBuffer.wrap(buffer, 0, read)
                while (bb.hasRemaining()) {
                    val wrote = session.channel.write(bb, writePos)
                    writePos += wrote
                }

                remaining -= read
                chunkRead += read
                session.bytesReceived.addAndGet(read.toLong())
                session.pendingProgressDelta.addAndGet(read.toLong())
                val now = System.currentTimeMillis()
                lastActivityMs.set(now)

                val prevReport = session.lastReportMs.get()
                if (now - prevReport >= PROGRESS_THROTTLE_MS && session.lastReportMs.compareAndSet(prevReport, now)) {
                    val flushed = session.pendingProgressDelta.getAndSet(0L)
                    if (flushed > 0L) {
                        onTransferProgress(0L, flushed)
                    }
                    emitAggregatedReceivingProgress(force = false)
                }
            }

            if (session.aborted.get()) {
                sendSimpleResponse(output, 410, "Gone", "Upload cancelled by receiver")
                false
            } else if (chunkRead != contentLength) {
                sendSimpleResponse(output, 400, "Bad Request", "Incomplete chunk stream")
                false
            } else {
                session.completedRanges[offset] = contentLength
                val flushedTail = session.pendingProgressDelta.getAndSet(0L)
                if (flushedTail > 0L) {
                    onTransferProgress(0L, flushedTail)
                }
                emitAggregatedReceivingProgress(force = false)
                sendBytes(
                    output = output,
                    statusCode = 200,
                    statusText = "OK",
                    contentType = "application/json; charset=utf-8",
                    body = """{"ok":true,"offset":$offset,"bytes":$chunkRead}""".toByteArray(Charsets.UTF_8),
                    keepAlive = keepAlive
                )
                keepAlive
            }
        } catch (e: Exception) {
            if (session.aborted.get() || uploadId in cancelledUploadIds) {
                runCatching { sendSimpleResponse(output, 410, "Gone", "Upload cancelled by receiver") }
                return false
            }
            if (!chunkSessions.containsKey(uploadId)) {
                return false
            }
            onLog("Chunk write error for ${session.cleanName}: ${e.message ?: "I/O error"}", true)
            onTransferEnded(
                session.cleanName,
                DropSessionOutcome.FAILED,
                session.bytesReceived.get(),
                session.totalSize,
                (System.currentTimeMillis() - session.startTimeMs).coerceAtLeast(0L),
                ""
            )
            sendSimpleResponse(output, 500, "Internal Server Error", "Chunk write failed")
            false
        }
    }

    private fun handleChunkedUploadComplete(
        uploadId: String,
        output: BufferedOutputStream,
        keepAlive: Boolean
    ) {
        if (uploadId in cancelledUploadIds) {
            sendSimpleResponse(output, 410, "Gone", "Upload cancelled by receiver", keepAlive)
            return
        }
        val session = chunkSessions[uploadId]
        if (session == null || session.aborted.get()) {
            val isCancelled = uploadId in cancelledUploadIds || session?.aborted?.get() == true
            sendSimpleResponse(
                output,
                if (isCancelled) 410 else 404,
                if (isCancelled) "Gone" else "Not Found",
                if (isCancelled) "Upload cancelled by receiver" else "Upload session not found",
                keepAlive
            )
            return
        }
        if (!session.finalized.compareAndSet(false, true)) {
            sendSimpleResponse(output, 409, "Conflict", "Upload already finalized", keepAlive)
            return
        }
        chunkSessions.remove(uploadId)

        try {
            val remainingDelta = session.pendingProgressDelta.getAndSet(0L)
            if (remainingDelta > 0L) {
                onTransferProgress(0L, remainingDelta)
            }

            if (!hasContiguousCoverage(session.completedRanges, session.totalSize)) {
                runCatching { session.channel.close() }
                runCatching { session.raf.close() }
                runCatching { session.tempFile.delete() }
                onLog("Chunked upload incomplete or missing ranges for ${session.cleanName}", true)
                onTransferEnded(
                    session.cleanName,
                    DropSessionOutcome.FAILED,
                    session.bytesReceived.get(),
                    session.totalSize,
                    (System.currentTimeMillis() - session.startTimeMs).coerceAtLeast(0L),
                    ""
                )
                sendSimpleResponse(output, 400, "Bad Request", "Incomplete file chunks", keepAlive)
                return
            }

            val totalWritten = session.totalSize

            session.channel.force(false)
            session.channel.close()
            session.raf.close()

            val finalFile = moveTempToUniqueDestination(session.tempFile, session.targetDir, session.cleanName)

            if (context != null) {
                runCatching {
                    MediaScannerConnection.scanFile(
                        context,
                        arrayOf(finalFile.absolutePath),
                        null,
                        null
                    )
                }
            }

            val durationMs = (System.currentTimeMillis() - session.startTimeMs).coerceAtLeast(1L)
            onFileTransferCompleted(finalFile.name, finalFile.absolutePath, totalWritten, durationMs)
            onLog("Received ${finalFile.name} (${FileFormatter.formatFileSize(totalWritten)}) in ${formatDropDurationMs(durationMs)}", false)
            sendBytes(
                output = output,
                statusCode = 200,
                statusText = "OK",
                contentType = "application/json; charset=utf-8",
                body = """{"saved":true,"name":"${ArcaDropHtmlPortal.escapeJson(finalFile.name)}","durationMs":$durationMs}""".toByteArray(Charsets.UTF_8),
                keepAlive = keepAlive
            )
        } catch (e: Exception) {
            runCatching { session.channel.close() }
            runCatching { session.raf.close() }
            runCatching { session.tempFile.delete() }
            onLog("Finalize error for ${session.cleanName}: ${e.message ?: "I/O error"}", true)
            onTransferEnded(
                session.cleanName,
                DropSessionOutcome.FAILED,
                session.bytesReceived.get(),
                session.totalSize,
                (System.currentTimeMillis() - session.startTimeMs).coerceAtLeast(0L),
                ""
            )
            sendSimpleResponse(output, 500, "Internal Server Error", "Failed to save file", keepAlive)
        } finally {
            emitAggregatedReceivingProgress(force = true)
        }
    }

    private fun hasContiguousCoverage(ranges: Map<Long, Long>, totalSize: Long): Boolean {
        if (totalSize == 0L) return true
        val sorted = ranges.entries.sortedBy { it.key }
        var coveredUntil = 0L
        for ((start, len) in sorted) {
            if (len <= 0L) continue
            if (start > coveredUntil) return false
            val end = start + len
            if (end > coveredUntil) {
                coveredUntil = end
            }
            if (coveredUntil >= totalSize) return true
        }
        return coveredUntil >= totalSize
    }

    private fun handleChunkedUploadAbort(
        uploadId: String,
        clientName: String? = null,
        clientLoaded: Long? = null,
        clientTotal: Long? = null,
        clientDurationMs: Long? = null,
        reason: String? = null,
        silent: Boolean = false
    ) {
        val isFailed = reason.equals("failed", ignoreCase = true)
        val session = chunkSessions.remove(uploadId)
        if (session != null) {
            recordCancelledUploadId(uploadId)
            session.aborted.set(true)
            runCatching { session.channel.close() }
            runCatching { session.raf.close() }
            runCatching { session.tempFile.delete() }
            val received = maxOf(session.bytesReceived.get(), clientLoaded ?: 0L).coerceIn(0L, session.totalSize.coerceAtLeast(0L))
            val total = maxOf(session.totalSize, clientTotal ?: 0L)
            val durMs = (clientDurationMs ?: (System.currentTimeMillis() - session.startTimeMs)).coerceAtLeast(0L)
            if (!silent) {
                if (isFailed) {
                    onLog(
                        "Receive failed: ${session.cleanName} (${FileFormatter.formatFileSize(received)} / ${FileFormatter.formatFileSize(total)})",
                        true
                    )
                    onTransferEnded(session.cleanName, DropSessionOutcome.FAILED, received, total, durMs, "")
                } else {
                    logAndRecordCancellation(session.cleanName, "receive", received, total, durMs)
                }
            }
            emitAggregatedReceivingProgress(force = true)
            return
        }

        val legacy = activeLegacyUploads.remove(uploadId)
        if (legacy != null) {
            recordCancelledUploadId(uploadId)
            legacy.aborted.set(true)
            val received = maxOf(legacy.bytesReceived.get(), clientLoaded ?: 0L).coerceIn(0L, legacy.totalSize.coerceAtLeast(0L))
            val total = maxOf(legacy.totalSize, clientTotal ?: 0L)
            val durMs = (clientDurationMs ?: (System.currentTimeMillis() - legacy.startTimeMs)).coerceAtLeast(0L)
            runCatching { legacy.socket?.close() }
            if (!silent) {
                if (isFailed) {
                    onLog(
                        "Receive failed: ${legacy.fileName} (${FileFormatter.formatFileSize(received)} / ${FileFormatter.formatFileSize(total)})",
                        true
                    )
                    onTransferEnded(legacy.fileName, DropSessionOutcome.FAILED, received, total, durMs, "")
                } else {
                    logAndRecordCancellation(legacy.fileName, "receive", received, total, durMs)
                }
            }
            emitAggregatedReceivingProgress(force = true)
            return
        }

        // Handle case where socket closed just before abort API landed
        if (!silent && recordCancelledUploadId(uploadId) && !clientName.isNullOrBlank()) {
            val clean = sanitizeUploadFilename(clientName)
            val total = (clientTotal ?: clientLoaded ?: 0L).coerceAtLeast(0L)
            val received = (clientLoaded ?: 0L).coerceIn(0L, total)
            val durMs = (clientDurationMs ?: 0L).coerceAtLeast(0L)
            if (isFailed) {
                onLog(
                    "Receive failed: $clean (${FileFormatter.formatFileSize(received)} / ${FileFormatter.formatFileSize(total)})",
                    true
                )
                onTransferEnded(clean, DropSessionOutcome.FAILED, received, total, durMs, "")
            } else {
                logAndRecordCancellation(clean, "receive", received, total, durMs)
            }
        }
    }

    private fun handleUpload(
        rawFilename: String?,
        contentLength: Long,
        input: BufferedInputStream,
        output: BufferedOutputStream,
        keepAlive: Boolean,
        clientSocket: Socket? = null,
        clientUploadId: String? = null
    ): Boolean {
        val targetDir = receiveDirectoryProvider()
        if (!targetDir.exists() && !targetDir.mkdirs()) {
            sendSimpleResponse(output, 500, "Internal Server Error", "Cannot create destination folder")
            return false
        }

        val cleanName = sanitizeUploadFilename(rawFilename)
        val tempFile = File(targetDir, ".arca_drop_tmp_${UUID.randomUUID()}")
        val uploadKey = clientUploadId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val tracker = LegacyUploadTracker(id = uploadKey, fileName = cleanName, totalSize = contentLength, socket = clientSocket)
        activeLegacyUploads[uploadKey] = tracker

        var receivedBytes = 0L
        var pendingProgressDelta = 0L
        var lastReportTime = 0L

        try {
            emitAggregatedReceivingProgress(force = true)
            FileOutputStream(tempFile).use { fos ->
                receivedBytes = copyStreamWithLimit(input, fos, contentLength) { delta ->
                    if (tracker.aborted.get()) throw IOException("Upload cancelled")
                    val currentTotal = tracker.bytesReceived.addAndGet(delta)
                    pendingProgressDelta += delta
                    val now = System.currentTimeMillis()
                    lastActivityMs.set(now)
                    if (now - lastReportTime >= PROGRESS_THROTTLE_MS || currentTotal == contentLength) {
                        lastReportTime = now
                        if (pendingProgressDelta > 0L) {
                            onTransferProgress(0L, pendingProgressDelta)
                            pendingProgressDelta = 0L
                        }
                        emitAggregatedReceivingProgress(force = false)
                    }
                }
                fos.fd.sync()
            }

            if (pendingProgressDelta > 0L) {
                onTransferProgress(0L, pendingProgressDelta)
            }

            val wasCancelled = tracker.aborted.get() || uploadKey in cancelledUploadIds
            if (wasCancelled || receivedBytes != contentLength) {
                tempFile.delete()
                if (!wasCancelled) {
                    val durMs = (System.currentTimeMillis() - tracker.startTimeMs).coerceAtLeast(0L)
                    onLog("Upload incomplete for $cleanName (${FileFormatter.formatFileSize(receivedBytes)} / ${FileFormatter.formatFileSize(contentLength)})", true)
                    onTransferEnded(cleanName, DropSessionOutcome.FAILED, receivedBytes, contentLength, durMs, "")
                    sendSimpleResponse(output, 400, "Bad Request", "Incomplete upload stream")
                }
                return false
            }

            val finalFile = moveTempToUniqueDestination(tempFile, targetDir, cleanName)

            if (context != null) {
                runCatching {
                    MediaScannerConnection.scanFile(
                        context,
                        arrayOf(finalFile.absolutePath),
                        null,
                        null
                    )
                }
            }

            val durationMs = (System.currentTimeMillis() - tracker.startTimeMs).coerceAtLeast(1L)
            onFileTransferCompleted(finalFile.name, finalFile.absolutePath, receivedBytes, durationMs)
            onLog("Received ${finalFile.name} (${FileFormatter.formatFileSize(receivedBytes)}) in ${formatDropDurationMs(durationMs)}", false)
            sendBytes(
                output = output,
                statusCode = 200,
                statusText = "OK",
                contentType = "application/json; charset=utf-8",
                body = """{"saved":true,"name":"${ArcaDropHtmlPortal.escapeJson(finalFile.name)}","durationMs":$durationMs}""".toByteArray(Charsets.UTF_8),
                keepAlive = keepAlive
            )
            return keepAlive
        } catch (e: Exception) {
            tempFile.delete()
            val wasCancelled = tracker.aborted.get() || uploadKey in cancelledUploadIds
            if (!wasCancelled) {
                val durMs = (System.currentTimeMillis() - tracker.startTimeMs).coerceAtLeast(0L)
                onLog("Upload error for $cleanName: ${e.message ?: "I/O error"}", true)
                onTransferEnded(cleanName, DropSessionOutcome.FAILED, receivedBytes, contentLength, durMs, "")
                runCatching { sendSimpleResponse(output, 500, "Internal Server Error", "Upload failed") }
            }
            return false
        } finally {
            activeLegacyUploads.remove(uploadKey)
            emitAggregatedReceivingProgress(force = true)
        }
    }

    private fun moveTempToUniqueDestination(tempFile: File, targetDir: File, filename: String): File {
        return synchronized(destinationLock) {
            val finalFile = resolveUniqueDestinationFile(targetDir, filename)
            if (!tempFile.renameTo(finalFile)) {
                tempFile.copyTo(finalFile, overwrite = true)
                tempFile.delete()
            }
            finalFile
        }
    }

    private fun handleReceiveText(
        contentLength: Long,
        input: BufferedInputStream,
        output: BufferedOutputStream,
        keepAlive: Boolean
    ): Boolean {
        val baos = ByteArrayOutputStream(contentLength.toInt().coerceAtMost(65_536))
        val read = copyStreamWithLimit(input, baos, contentLength) { delta ->
            lastActivityMs.set(System.currentTimeMillis())
            onTransferProgress(0L, delta)
        }
        if (read != contentLength) {
            sendSimpleResponse(output, 400, "Bad Request", "Incomplete text payload")
            return false
        }
        val text = baos.toString(Charsets.UTF_8.name()).trim()
        if (text.isNotEmpty()) {
            onTextReceived(text)
            onLog("Received text snippet (${text.length} chars)", false)
        }
        sendBytes(
            output = output,
            statusCode = 200,
            statusText = "OK",
            contentType = "application/json; charset=utf-8",
            body = """{"received":true}""".toByteArray(Charsets.UTF_8),
            keepAlive = keepAlive
        )
        return keepAlive
    }

    private fun handleTransferEvent(
        contentLength: Long,
        input: BufferedInputStream,
        output: BufferedOutputStream,
        keepAlive: Boolean
    ): Boolean {
        val baos = ByteArrayOutputStream(contentLength.toInt().coerceAtMost(8192))
        val read = copyStreamWithLimit(input, baos, contentLength) { _ ->
            lastActivityMs.set(System.currentTimeMillis())
        }
        if (read != contentLength) {
            sendSimpleResponse(output, 400, "Bad Request", "Incomplete event payload")
            return false
        }
        val payload = runCatching {
            eventJson.decodeFromString<DropClientEventPayload>(baos.toString(Charsets.UTF_8.name()))
        }.getOrNull()
        if (payload == null || payload.name.isBlank()) {
            sendSimpleResponse(output, 400, "Bad Request", "Malformed transfer event", keepAlive)
            return keepAlive
        }

        val cleanName = sanitizeUploadFilename(payload.name)
        val safeTotal = payload.total.coerceAtLeast(payload.loaded).coerceAtLeast(0L)
        val safeLoaded = payload.loaded.coerceIn(0L, safeTotal)
        val safeDur = payload.durationMs.coerceAtLeast(0L)
        val statusUpper = payload.status.uppercase()
        val directionWord = if (payload.direction.equals("RECEIVED", ignoreCase = true)) "receive" else "send"

        val uploadIdTag = payload.uploadId?.takeIf { it.isNotBlank() }
        val shouldSkipDuplicateCancel = statusUpper == "CANCELLED" && uploadIdTag != null && !recordCancelledUploadId(uploadIdTag)
        if (!shouldSkipDuplicateCancel) {
            when (statusUpper) {
                "CANCELLED" -> {
                    logAndRecordCancellation(cleanName, directionWord, safeLoaded, safeTotal, safeDur)
                }
                "FAILED" -> {
                    val label = if (directionWord == "receive") "Receive failed" else "Send failed"
                    onLog(
                        "$label: $cleanName (${FileFormatter.formatFileSize(safeLoaded)} / ${FileFormatter.formatFileSize(safeTotal)})",
                        true
                    )
                    onTransferEnded(cleanName, DropSessionOutcome.FAILED, safeLoaded, safeTotal, safeDur, "")
                }
                "COMPLETED" -> {
                    if (directionWord == "send") {
                        onLog(
                            "Saved in browser: $cleanName (${FileFormatter.formatFileSize(safeLoaded)}) in ${formatDropDurationMs(safeDur)}",
                            false
                        )
                        onTransferEnded(cleanName, DropSessionOutcome.SENT, safeLoaded, safeTotal, safeDur, "")
                    }
                }
            }
        }

        sendBytes(
            output = output,
            statusCode = 200,
            statusText = "OK",
            contentType = "application/json; charset=utf-8",
            body = """{"recorded":true}""".toByteArray(Charsets.UTF_8),
            keepAlive = keepAlive
        )
        return keepAlive
    }

    private fun handleCorsPreflight(
        originHeader: String?,
        output: BufferedOutputStream,
        keepAlive: Boolean
    ) {
        if (originHeader.isNullOrBlank()) {
            sendSimpleResponse(output, 204, "No Content", "", keepAlive)
            return
        }
        val originHost = extractHostFromUrl(originHeader)
        if (!isAllowedHostValue(originHost)) {
            sendSimpleResponse(output, 403, "Forbidden", "Cross-origin access denied", false)
            return
        }
        val connHeader = if (keepAlive) "keep-alive" else "close"
        val response = buildString {
            append("HTTP/1.1 204 No Content\r\n")
            append("Access-Control-Allow-Origin: ").append(originHeader.replace("\r", "").replace("\n", "")).append("\r\n")
            append("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n")
            append("Access-Control-Allow-Headers: Content-Type, Range, X-Arca-Drop-Pin\r\n")
            append("Vary: Origin\r\n")
            append("Connection: ").append(connHeader).append("\r\n\r\n")
        }
        output.write(response.toByteArray(Charsets.US_ASCII))
        output.flush()
    }

    internal fun isAllowedHostHeader(hostHeader: String?): Boolean {
        if (hostHeader.isNullOrBlank()) return false
        val cleanHost = stripPortFromHost(hostHeader)
        return isAllowedHostValue(cleanHost)
    }

    private fun isAllowedHostValue(host: String?): Boolean {
        if (host.isNullOrBlank()) return false
        val lower = host.lowercase()
        if (lower == "localhost" || lower == "127.0.0.1" || lower == "::1" || lower == "[::1]") {
            return true
        }
        val currentLan = ipAddressProvider()
        if (currentLan != null && lower == currentLan.lowercase()) {
            return true
        }
        return LocalLanNetworkUtil.isPrivateOrLocalAddress(host)
    }

    private fun stripPortFromHost(hostHeader: String): String {
        val trimmed = hostHeader.trim()
        if (trimmed.startsWith("[")) {
            val closeIdx = trimmed.indexOf(']')
            return if (closeIdx > 0) trimmed.substring(1, closeIdx) else trimmed
        }
        val colonIdx = trimmed.indexOf(':')
        return if (colonIdx > 0) trimmed.substring(0, colonIdx) else trimmed
    }

    private fun extractHostFromUrl(url: String): String? {
        val schemeSep = url.indexOf("://")
        val afterScheme = if (schemeSep >= 0) url.substring(schemeSep + 3) else url
        val slash = afterScheme.indexOf('/')
        val authority = if (slash >= 0) afterScheme.substring(0, slash) else afterScheme
        return stripPortFromHost(authority).takeIf { it.isNotBlank() }
    }

    private fun extractPin(queryParams: Map<String, String>, headers: Map<String, String>): String? {
        queryParams["pin"]?.takeIf { it.isNotBlank() }?.let { return it }
        headers["x-arca-drop-pin"]?.takeIf { it.isNotBlank() }?.let { return it }

        val cookieHeader = headers["cookie"] ?: return null
        for (pair in cookieHeader.split(';')) {
            val eq = pair.indexOf('=')
            if (eq > 0) {
                val name = pair.substring(0, eq).trim()
                if (name == COOKIE_NAME) {
                    return pair.substring(eq + 1).trim()
                }
            }
        }
        return null
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        return MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))
    }

    private fun resolveUniqueDestinationFile(dir: File, filename: String): File {
        var candidate = File(dir, filename)
        if (!candidate.exists()) return candidate

        val dotIdx = filename.lastIndexOf('.')
        val baseName = if (dotIdx > 0) filename.substring(0, dotIdx) else filename
        val extension = if (dotIdx > 0) filename.substring(dotIdx) else ""
        var counter = 1
        while (candidate.exists()) {
            candidate = File(dir, "${baseName}_$counter$extension")
            counter++
        }
        return candidate
    }

    private fun readAsciiLine(input: BufferedInputStream): String? {
        val baos = ByteArrayOutputStream(256)
        var prevWasCr = false
        while (baos.size() < MAX_HEADER_LINE_BYTES) {
            val b = input.read()
            if (b == -1) {
                return if (baos.size() == 0) null else baos.toString(Charsets.US_ASCII.name())
            }
            if (b == '\n'.code) {
                val bytes = baos.toByteArray()
                val len = if (prevWasCr && bytes.isNotEmpty()) bytes.size - 1 else bytes.size
                return String(bytes, 0, len, Charsets.US_ASCII)
            }
            prevWasCr = (b == '\r'.code)
            baos.write(b)
        }
        return baos.toString(Charsets.US_ASCII.name())
    }

    private fun parseQueryParams(rawQuery: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        for (pair in rawQuery.split('&')) {
            if (pair.isEmpty()) continue
            val eq = pair.indexOf('=')
            if (eq > 0) {
                val k = decodeUrlComponent(pair.substring(0, eq))
                val v = decodeUrlComponent(pair.substring(eq + 1))
                result[k] = v
            } else {
                result[decodeUrlComponent(pair)] = ""
            }
        }
        return result
    }

    private fun decodeUrlComponent(raw: String): String {
        return runCatching { java.net.URLDecoder.decode(raw, Charsets.UTF_8.name()) }.getOrDefault(raw)
    }

    private fun skipFully(input: InputStream, bytesToSkip: Long) {
        var remaining = bytesToSkip
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                val discarded = input.read()
                if (discarded == -1) break
                remaining--
            }
        }
    }

    private fun copyStreamWithLimit(
        input: InputStream,
        output: OutputStream,
        limitBytes: Long,
        onChunk: (Long) -> Unit = {}
    ): Long {
        if (limitBytes <= 0L) return 0L
        val buffer = ByteArray(BUFFER_SIZE)
        var remaining = limitBytes
        var total = 0L
        while (remaining > 0L) {
            val toRead = minOf(buffer.size.toLong(), remaining).toInt()
            val read = input.read(buffer, 0, toRead)
            if (read <= 0) break
            output.write(buffer, 0, read)
            remaining -= read
            total += read
            onChunk(read.toLong())
        }
        return total
    }

    private fun sendSimpleResponse(
        output: BufferedOutputStream,
        statusCode: Int,
        statusText: String,
        message: String,
        keepAlive: Boolean = false
    ) {
        sendBytes(
            output = output,
            statusCode = statusCode,
            statusText = statusText,
            contentType = "text/plain; charset=utf-8",
            body = message.toByteArray(Charsets.UTF_8),
            keepAlive = keepAlive
        )
    }

    private fun sendBytes(
        output: BufferedOutputStream,
        statusCode: Int,
        statusText: String,
        contentType: String,
        body: ByteArray,
        extraHeaders: List<String> = emptyList(),
        keepAlive: Boolean = false
    ) {
        val connHeader = if (keepAlive) "keep-alive" else "close"
        val header = buildString {
            append("HTTP/1.1 ").append(statusCode).append(' ').append(statusText).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Content-Length: ").append(body.size).append("\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            for (h in extraHeaders) {
                append(h).append("\r\n")
            }
            if (keepAlive) {
                append("Keep-Alive: timeout=15, max=200\r\n")
            }
            append("Connection: ").append(connHeader).append("\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.US_ASCII))
        if (body.isNotEmpty()) {
            output.write(body)
        }
        output.flush()
    }
}
