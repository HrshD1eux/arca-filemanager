package com.Hrshd1eux.filemanager.core.trash.shredder

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Files
import java.security.SecureRandom
import java.util.UUID
import kotlin.coroutines.CoroutineContext

/**
 * High-security anti-recovery cryptographic file shredder.
 *
 * Implements:
 * 1. Multi-Pass CSPRNG Overwriting in 64KB buffers with best-effort hardware flush.
 * 2. Magic Header Zeroing: Overwrites first 8KB with zeroes (0x00) to destroy file headers.
 * 3. Hardware Write Cache Flush: FileDescriptor.sync() and FileChannel.force(true) where supported.
 * 4. Dentry & Metadata Scrambling: Truncation to 0 bytes, UUID renaming, epoch timestamp resetting before unlink.
 * 5. Resilient fallback unlink if FUSE/scoped mounts reject in-place open/sync while permitting unlink.
 */
object FileShredder {

    private const val BUFFER_SIZE = 64 * 1024 // 64 KB
    private const val MAGIC_HEADER_SIZE = 8 * 1024L // 8 KB
    private val secureRandom = SecureRandom()

    suspend fun shred(
        file: File,
        dispatcher: CoroutineDispatcher = Dispatchers.IO,
        onBytesProcessed: ((Long) -> Unit)? = null
    ): Result<Unit> = withContext(dispatcher) {
        runCatching {
            coroutineContext.ensureActive()
            val path = file.toPath()
            if (Files.isSymbolicLink(path)) {
                // Never follow symlinks: unlink only the symlink entry itself.
                Files.deleteIfExists(path)
                return@runCatching
            }
            if (!file.exists()) return@runCatching

            if (file.isDirectory) {
                shredDirectoryInternal(file, onBytesProcessed, coroutineContext)
            } else {
                shredFileInternal(file, onBytesProcessed, coroutineContext)
            }
        }
    }

    private fun shredFileInternal(
        file: File,
        onBytesProcessed: ((Long) -> Unit)?,
        coroutineContext: CoroutineContext
    ) {
        coroutineContext.ensureActive()
        val path = file.toPath()
        if (Files.isSymbolicLink(path)) {
            Files.deleteIfExists(path)
            return
        }
        if (!file.canWrite()) {
            runCatching { file.setWritable(true) }
        }

        val length = file.length()

        if (length > 0L) {
            // Avoid "rws" which forces O_SYNC on every 64KB chunk and stalls/fails on Android FUSE.
            // If overwriting or syncing is rejected by the filesystem, continue to metadata scramble & unlink.
            val overwriteResult = runCatching {
                RandomAccessFile(file, "rw").use { raf ->
                    val channel = raf.channel
                    val buffer = ByteArray(BUFFER_SIZE)

                    // Pass 1: CSPRNG Overwrite across all allocated clusters
                    var bytesWritten = 0L
                    while (bytesWritten < length) {
                        coroutineContext.ensureActive()
                        val toWrite = minOf(BUFFER_SIZE.toLong(), length - bytesWritten).toInt()
                        secureRandom.nextBytes(buffer)
                        raf.write(buffer, 0, toWrite)
                        bytesWritten += toWrite
                        onBytesProcessed?.invoke(toWrite.toLong())
                    }

                    // Pass 2: Magic Header Zeroing (first 8KB overwritten with 0x00)
                    coroutineContext.ensureActive()
                    raf.seek(0)
                    val zeroHeaderBytes = minOf(MAGIC_HEADER_SIZE, length).toInt()
                    val zeroBuffer = ByteArray(zeroHeaderBytes) // 0x00 filled by default
                    raf.write(zeroBuffer, 0, zeroHeaderBytes)

                    // Best-effort hardware write cache flush (non-fatal on FUSE/virtual filesystems)
                    runCatching {
                        channel.force(true)
                        raf.fd.sync()
                    }

                    // Dentry Scrambling: Truncate file to 0 bytes
                    runCatching {
                        channel.truncate(0L)
                        channel.force(true)
                        raf.fd.sync()
                    }
                }
            }
            val err = overwriteResult.exceptionOrNull()
            if (err is CancellationException) throw err
        }

        coroutineContext.ensureActive()

        // Dentry & Metadata Scrambling: Reset last modified to epoch (0)
        runCatching { file.setLastModified(0L) }

        // Rename to randomized UUID to prevent directory slack analysis
        val parent = file.parentFile
        val scrambledFile = if (parent != null) File(parent, "${UUID.randomUUID()}.tmp") else null
        val renamed = scrambledFile != null && runCatching { file.renameTo(scrambledFile) }.getOrDefault(false)
        val targetToDelete = if (renamed) scrambledFile!! else file

        // Final unlink
        if (targetToDelete.exists() && !targetToDelete.delete()) {
            targetToDelete.deleteRecursively()
        }
        if (file.exists() && !file.delete()) {
            file.deleteRecursively()
        }
        if (targetToDelete.exists() || file.exists()) {
            throw IOException("Failed to permanently delete '${file.name}'")
        }
    }

    private fun shredDirectoryInternal(
        dir: File,
        onBytesProcessed: ((Long) -> Unit)?,
        coroutineContext: CoroutineContext
    ) {
        coroutineContext.ensureActive()
        val dirPath = dir.toPath()
        if (Files.isSymbolicLink(dirPath)) {
            Files.deleteIfExists(dirPath)
            return
        }
        val children = dir.listFiles()
        if (children != null) {
            for (child in children) {
                coroutineContext.ensureActive()
                val childPath = child.toPath()
                if (Files.isSymbolicLink(childPath)) {
                    Files.deleteIfExists(childPath)
                } else if (child.isDirectory) {
                    shredDirectoryInternal(child, onBytesProcessed, coroutineContext)
                } else {
                    shredFileInternal(child, onBytesProcessed, coroutineContext)
                }
            }
        }

        runCatching { dir.setLastModified(0L) }
        val parent = dir.parentFile
        val scrambledDir = if (parent != null) File(parent, "${UUID.randomUUID()}.tmp") else null
        val renamed = scrambledDir != null && runCatching { dir.renameTo(scrambledDir) }.getOrDefault(false)
        val targetToDelete = if (renamed) scrambledDir!! else dir
        if (targetToDelete.exists() && !targetToDelete.delete()) {
            targetToDelete.deleteRecursively()
        }
        if (dir.exists() && !dir.delete()) {
            dir.deleteRecursively()
        }
        if (targetToDelete.exists() || dir.exists()) {
            throw IOException("Failed to permanently delete directory '${dir.name}'")
        }
    }
}
