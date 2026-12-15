package com.Hrshd1eux.filemanager.core.archive.engine

import com.Hrshd1eux.filemanager.core.archive.security.ArchiveSafetyGuard
import com.Hrshd1eux.filemanager.core.operations.model.OperationProgress
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.coroutineContext

/**
 * Throttles streaming archive progress emissions and reports true archive byte/file totals
 * instead of clamping totalBytes to bytesProcessed.
 */
internal class ArchiveProgressTracker(
    private val totalBytesExpected: Long,
    private val totalFilesExpected: Int,
    private val onProgress: ((OperationProgress) -> Unit)?
) {
    private var lastEmitTimeMs: Long = 0L

    fun emit(
        bytesProcessed: Long,
        filesProcessed: Int,
        currentFileName: String,
        force: Boolean = false
    ) {
        val callback = onProgress ?: return
        val now = System.currentTimeMillis()
        if (!force && (now - lastEmitTimeMs) < EMIT_THROTTLE_MS) {
            return
        }
        lastEmitTimeMs = now

        val safeBytes = bytesProcessed.coerceAtLeast(0L)
        val effectiveTotalBytes = if (totalBytesExpected > 0L) {
            maxOf(totalBytesExpected, safeBytes)
        } else {
            0L
        }
        val effectiveTotalFiles = if (totalFilesExpected > 0) {
            maxOf(totalFilesExpected, filesProcessed)
        } else {
            0
        }

        callback.invoke(
            OperationProgress(
                bytesProcessed = safeBytes,
                totalBytes = effectiveTotalBytes,
                filesProcessed = filesProcessed.coerceAtLeast(0),
                totalFiles = effectiveTotalFiles,
                currentFileName = currentFileName
            )
        )
    }

    private companion object {
        private const val EMIT_THROTTLE_MS = 100L
    }
}

/**
 * Resolves archive entries matching selective extraction targets, supporting both
 * individual file selections and selected directory subtrees.
 */
internal object ArchiveSelectionMatcher {

    fun normalizePath(rawPath: String): String {
        return rawPath.replace('\\', '/').trimStart('/').removeSuffix("/")
    }

    /**
     * Returns the relative destination path within the extraction root if [entryPath]
     * matches any target in [selectedPaths], or null if it should be skipped.
     */
    fun resolveRelativeTarget(
        entryPath: String,
        isDirectory: Boolean,
        selectedPaths: Set<String>
    ): String? {
        val cleanEntry = normalizePath(entryPath)
        if (cleanEntry.isEmpty()) return null

        val normalizedTargets = selectedPaths.mapNotNull { raw ->
            normalizePath(raw).takeIf { it.isNotEmpty() }
        }
        if (normalizedTargets.isEmpty()) return null

        if (normalizedTargets.any { it == cleanEntry }) {
            return cleanEntry.substringAfterLast('/')
        }

        val matchingParent = normalizedTargets
            .filter { cleanEntry.startsWith("$it/") }
            .maxByOrNull { it.length }
            ?: return null

        val parentPrefix = matchingParent.substringBeforeLast('/', "")
        val relPath = if (parentPrefix.isEmpty()) {
            cleanEntry
        } else {
            cleanEntry.removePrefix("$parentPrefix/")
        }
        return if (isDirectory && relPath.isEmpty()) null else relPath
    }
}

/**
 * Streams an archive entry into [targetFile] with live throttled progress emission,
 * cancellation checks, decompression-bomb enforcement, and cleanup on failure.
 */
internal suspend fun writeMonitoredArchiveEntry(
    targetFile: File,
    entryName: String,
    compressedEntrySize: Long,
    buffer: ByteArray,
    cumulativeBytesStart: Long,
    activeFileIndex: Int,
    displayName: String,
    tracker: ArchiveProgressTracker,
    afterWrite: (suspend () -> Unit)? = null,
    readChunk: (ByteArray) -> Int
): Long {
    targetFile.parentFile?.mkdirs()
    var entryBytesRead = 0L
    var cumulativeBytes = cumulativeBytesStart

    tracker.emit(
        bytesProcessed = cumulativeBytes,
        filesProcessed = activeFileIndex,
        currentFileName = displayName,
        force = true
    )

    try {
        FileOutputStream(targetFile).use { output ->
            var len: Int
            while (readChunk(buffer).also { len = it } != -1) {
                coroutineContext.ensureActive()
                entryBytesRead += len
                cumulativeBytes += len

                ArchiveSafetyGuard.validateExpansionStream(
                    entryName = entryName,
                    uncompressedBytesRead = entryBytesRead,
                    compressedEntrySize = compressedEntrySize.coerceAtLeast(0L),
                    cumulativeUncompressedBytes = cumulativeBytes
                )

                output.write(buffer, 0, len)
                tracker.emit(
                    bytesProcessed = cumulativeBytes,
                    filesProcessed = activeFileIndex,
                    currentFileName = displayName,
                    force = false
                )
            }
        }
        afterWrite?.invoke()
        return cumulativeBytes
    } catch (e: Throwable) {
        if (targetFile.exists()) {
            targetFile.delete()
        }
        throw e
    }
}
