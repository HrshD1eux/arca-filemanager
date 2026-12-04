package com.Hrshd1eux.filemanager.core.drop.model

import android.net.Uri
import kotlinx.serialization.Serializable
import java.io.File

/**
 * Represents any file, folder-expanded entry, or staged URI shared over ARCA Drop.
 */
data class DropTransferItem(
    val id: String,
    val name: String,
    val relativePath: String,
    val mimeType: String,
    val size: Long,
    val file: File? = null,
    val uri: Uri? = null,
    val staged: Boolean = false
)

fun formatDropDurationMs(durationMs: Long): String {
    val safeMs = durationMs.coerceAtLeast(0L)
    val totalSeconds = safeMs / 1000L
    val msStr = (safeMs % 1000L).toString().padStart(3, '0')
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return if (minutes > 0L) {
        "${minutes}m ${seconds}s ${msStr}ms"
    } else {
        "${seconds}s ${msStr}ms"
    }
}

enum class DropSessionOutcome {
    RECEIVED,
    SENT,
    CANCELLED,
    FAILED
}

data class DropReceivedFile(
    val name: String,
    val savedPath: String,
    val sizeBytes: Long,
    val durationMs: Long = 0L,
    val avgSpeedBytesPerSec: Long = 0L,
    val timestampMs: Long = System.currentTimeMillis(),
    val outcome: DropSessionOutcome = DropSessionOutcome.RECEIVED,
    val bytesTransferred: Long = sizeBytes
)

data class DropReceivedText(
    val id: String,
    val text: String,
    val timestampMs: Long = System.currentTimeMillis()
)

data class DropReceivingFileProgress(
    val uploadId: String,
    val fileName: String,
    val bytesReceived: Long,
    val totalBytes: Long,
    val elapsedMs: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val etaMs: Long? = null,
    val canCancel: Boolean = true
) {
    val bytesRemaining: Long
        get() = (totalBytes - bytesReceived).coerceAtLeast(0L)
    val percentage: Int
        get() = if (totalBytes > 0L) ((bytesReceived * 100L) / totalBytes).toInt().coerceIn(0, 100) else 0
}

data class DropReceivingProgress(
    val fileName: String,
    val bytesReceived: Long,
    val totalBytes: Long,
    val bytesRemaining: Long = (totalBytes - bytesReceived).coerceAtLeast(0L),
    val percentage: Int = if (totalBytes > 0) ((bytesReceived * 100) / totalBytes).toInt().coerceIn(0, 100) else 0,
    val speedBytesPerSec: Long = 0L,
    val elapsedMs: Long = 0L,
    val etaMs: Long? = null,
    val activeFiles: List<DropReceivingFileProgress> = emptyList()
)

@Serializable
enum class DropHistoryRetention(val displayName: String, val durationDays: Int?) {
    ONE_MONTH("1 Month (Default)", 30),
    LIFETIME("Lifetime", null),
    STOP("Stop (Disabled)", 0)
}

@Serializable
data class DropLogEntry(
    val timestampMs: Long = System.currentTimeMillis(),
    val message: String,
    val isError: Boolean = false
)

data class ArcaDropState(
    val isRunning: Boolean = false,
    val ipAddress: String? = null,
    val port: Int = 0,
    val pin: String = "",
    val receiveDirectoryPath: String = "",
    val sharedItems: List<DropTransferItem> = emptyList(),
    val sharedText: String? = null,
    val receivedFiles: List<DropReceivedFile> = emptyList(),
    val receivedTexts: List<DropReceivedText> = emptyList(),
    val bytesSent: Long = 0L,
    val bytesReceived: Long = 0L,
    val activeConnections: Int = 0,
    val activeReceiving: DropReceivingProgress? = null,
    val logs: List<DropLogEntry> = emptyList(),
    val historyRetention: DropHistoryRetention = DropHistoryRetention.ONE_MONTH
) {
    val baseUrl: String?
        get() = if (isRunning && ipAddress != null && port > 0) {
            "http://$ipAddress:$port"
        } else {
            null
        }

    val qrUrl: String?
        get() = baseUrl?.let { url ->
            if (pin.isNotEmpty()) "$url/?pin=$pin" else "$url/"
        }
}
