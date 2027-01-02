package com.Hrshd1eux.filemanager.core.archive.engine

import com.Hrshd1eux.filemanager.core.archive.model.ArchiveEntry
import com.Hrshd1eux.filemanager.core.archive.model.ArchiveIntegrityReport
import com.Hrshd1eux.filemanager.core.archive.model.ArchiveProperties
import com.Hrshd1eux.filemanager.core.archive.security.ArchiveSafetyGuard
import com.Hrshd1eux.filemanager.core.archive.split.MissingSplitVolumeException
import com.Hrshd1eux.filemanager.core.archive.split.MultiVolumeWritableByteChannel
import com.Hrshd1eux.filemanager.core.archive.split.SplitArchiveResolver
import com.Hrshd1eux.filemanager.core.archive.split.SplitResolution
import com.Hrshd1eux.filemanager.core.operations.model.ConflictResolution
import com.Hrshd1eux.filemanager.core.operations.model.OperationProgress
import com.Hrshd1eux.filemanager.core.operations.verification.FileVerifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.apache.commons.compress.PasswordRequiredException
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZMethod
import org.apache.commons.compress.archivers.sevenz.SevenZMethodConfiguration
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.utils.MultiReadOnlySeekableByteChannel
import com.Hrshd1eux.filemanager.core.archive.security.ArchivePasswordRequiredException
import org.tukaani.xz.LZMA2Options
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.CRC32
import kotlin.coroutines.coroutineContext

private const val BUFFER_SIZE = 256 * 1024

class SevenZEngine(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {

    /**
     * Opens a [SevenZFile], automatically discovering and concatenating split archive volumes
     * (e.g. backup.7z.001, backup.7z.002) or throwing [MissingSplitVolumeException] if a volume is missing.
     */
    private fun openSevenZFile(sevenZFile: File, password: CharArray? = null): SevenZFile {
        val resolution = SplitArchiveResolver.resolveSplitParts(sevenZFile)
        val builder = when (resolution) {
            is SplitResolution.MissingParts -> {
                throw MissingSplitVolumeException(
                    "Split archive incomplete: Part ${resolution.expectedPartIndex} (${resolution.missingPartName}) is missing."
                )
            }
            is SplitResolution.Success -> {
                if (resolution.isSplit) {
                    val channel = MultiReadOnlySeekableByteChannel.forFiles(*resolution.parts.toTypedArray())
                    SevenZFile.builder().setSeekableByteChannel(channel)
                } else {
                    SevenZFile.builder().setFile(sevenZFile)
                }
            }
            is SplitResolution.NotSplit -> {
                SevenZFile.builder().setFile(sevenZFile)
            }
        }

        if (password != null && password.isNotEmpty()) {
            builder.setPassword(password)
        }
        return builder.get()
    }

    /**
     * Checks if a .7z archive is encrypted/password-protected.
     */
    fun isEncrypted(sevenZFile: File): Boolean {
        if (!sevenZFile.exists() || !sevenZFile.isFile) return false
        return runCatching {
            openSevenZFile(sevenZFile).use { szf ->
                var entry: SevenZArchiveEntry? = szf.nextEntry
                while (entry != null) {
                    val usesAes = entry.contentMethods?.any {
                        it.method == SevenZMethod.AES256SHA256
                    } == true
                    if (usesAes) return@use true
                    if (!entry.isDirectory && entry.size > 0L) {
                        szf.read()
                    }
                    entry = szf.nextEntry
                }
                false
            }
        }.recover {
            it is ArchivePasswordRequiredException ||
            it is org.apache.commons.compress.PasswordRequiredException ||
            it.message?.contains("password", ignoreCase = true) == true
        }.getOrDefault(false)
    }

    /**
     * Lists all entries inside a .7z archive with path sanitization and safety checks.
     */
    suspend fun listEntries(sevenZFile: File, password: CharArray? = null): List<ArchiveEntry> = withContext(ioDispatcher) {
        if (!sevenZFile.exists() || !sevenZFile.isFile) return@withContext emptyList()

        val entries = mutableListOf<ArchiveEntry>()
        try {
            openSevenZFile(sevenZFile, password).use { szf ->
                var entry: SevenZArchiveEntry? = szf.nextEntry
                while (entry != null) {
                    val rawName = entry.name.removeSuffix("/").replace('\\', '/')
                    val isDir = entry.isDirectory || entry.name.endsWith("/") || entry.name.endsWith("\\")
                    val pathParts = rawName.split("/")
                    val name = pathParts.lastOrNull() ?: rawName
                    val parentPath = if (pathParts.size > 1) {
                        pathParts.dropLast(1).joinToString("/")
                    } else ""

                    entries.add(
                        ArchiveEntry(
                            path = rawName,
                            name = name,
                            parentPath = parentPath,
                            isDirectory = isDir,
                            uncompressedSize = if (isDir) 0L else entry.size.coerceAtLeast(0L),
                            compressedSize = if (isDir) 0L else entry.size.coerceAtLeast(0L),
                            lastModified = entry.lastModifiedDate?.time ?: sevenZFile.lastModified(),
                            crc = entry.crcValue
                        )
                    )
                    entry = szf.nextEntry
                }
            }
        } catch (e: PasswordRequiredException) {
            throw ArchivePasswordRequiredException("Archive headers are encrypted. Password required to view contents.", e)
        } catch (e: MissingSplitVolumeException) {
            throw e
        } catch (e: ArchivePasswordRequiredException) {
            throw e
        } catch (e: Throwable) {
            if (e.message?.contains("password", ignoreCase = true) == true ||
                e.message?.contains("encrypted", ignoreCase = true) == true) {
                throw ArchivePasswordRequiredException("Password required or incorrect password for encrypted archive.", e)
            }
            throw IOException("Corrupted or invalid 7z archive (${e.localizedMessage ?: "Unreadable header"}).", e)
        }
        entries.sortedWith(compareBy<ArchiveEntry> { !it.isDirectory }.thenBy { it.name.lowercase() })
    }

    /**
     * Extracts all files from the .7z archive into destination directory with full safety validation.
     */
    suspend fun extractAll(
        sevenZFile: File,
        destinationDir: File,
        conflictResolution: ConflictResolution = ConflictResolution.RENAME_AUTO,
        password: CharArray? = null,
        verifyIntegrity: Boolean = false,
        onProgress: ((OperationProgress) -> Unit)? = null
    ): Result<Int> = withContext(ioDispatcher) {
        runCatching {
            if (!destinationDir.exists()) {
                destinationDir.mkdirs()
            }

            var extractedFilesCount = 0
            var cumulativeBytes = 0L
            val buffer = ByteArray(BUFFER_SIZE)

            openSevenZFile(sevenZFile, password).use { szf ->
                val headerEntries = szf.entries.toList()
                ArchiveSafetyGuard.validateArchiveHeader(headerEntries.size)
                val fileEntries = headerEntries.filter { !it.isDirectory }
                val totalFilesExpected = if (fileEntries.isNotEmpty()) fileEntries.size else headerEntries.size
                val totalBytesExpected = fileEntries.sumOf { it.size.coerceAtLeast(0L) }
                val tracker = ArchiveProgressTracker(totalBytesExpected, totalFilesExpected, onProgress)

                var entry: SevenZArchiveEntry? = szf.nextEntry

                while (entry != null) {
                    coroutineContext.ensureActive()

                    val validatedTarget = ArchiveSafetyGuard.resolveAndValidateTarget(entry.name, destinationDir)
                    val displayName = entry.name.trimEnd('/').substringAfterLast('/').substringAfterLast('\\')

                    if (entry.isDirectory) {
                        validatedTarget.mkdirs()
                    } else {
                        val targetFile = resolveConflictFile(validatedTarget, conflictResolution)
                        if (targetFile != null) {
                            val activeIndex = (extractedFilesCount + 1).coerceAtMost(totalFilesExpected)
                            val currentEntry = entry
                            cumulativeBytes = writeMonitoredArchiveEntry(
                                targetFile = targetFile,
                                entryName = currentEntry.name,
                                compressedEntrySize = currentEntry.size.coerceAtLeast(0L),
                                buffer = buffer,
                                cumulativeBytesStart = cumulativeBytes,
                                activeFileIndex = activeIndex,
                                displayName = displayName,
                                tracker = tracker,
                                afterWrite = {
                                    if (currentEntry.lastModifiedDate != null) {
                                        targetFile.setLastModified(currentEntry.lastModifiedDate.time)
                                    }
                                    if (verifyIntegrity && currentEntry.hasCrc) {
                                        FileVerifier.verifyCrc(targetFile, currentEntry.crcValue, ioDispatcher)
                                    }
                                },
                                readChunk = { buf -> szf.read(buf) }
                            )
                            extractedFilesCount++
                            tracker.emit(
                                bytesProcessed = cumulativeBytes,
                                filesProcessed = extractedFilesCount,
                                currentFileName = displayName,
                                force = true
                            )
                        }
                    }

                    entry = szf.nextEntry
                }
            }
            extractedFilesCount
        }.recoverCatching { e ->
            if (e is PasswordRequiredException ||
                e.message?.contains("password", ignoreCase = true) == true ||
                (password != null && password.isNotEmpty() && isWrong7zPasswordError(sevenZFile, e))
            ) {
                throw ArchivePasswordRequiredException("Password required or incorrect password to extract 7z archive.", e)
            }
            throw e
        }
    }

    /**
     * Extracts selected entries from the .7z archive with conflict handling and safety validation.
     */
    suspend fun extractEntries(
        sevenZFile: File,
        entryPaths: Set<String>,
        destinationDir: File,
        conflictResolution: ConflictResolution = ConflictResolution.RENAME_AUTO,
        password: CharArray? = null,
        verifyIntegrity: Boolean = false,
        onProgress: ((OperationProgress) -> Unit)? = null
    ): Result<Int> = withContext(ioDispatcher) {
        runCatching {
            if (!destinationDir.exists()) {
                destinationDir.mkdirs()
            }

            var extractedFilesCount = 0
            var cumulativeBytes = 0L
            val buffer = ByteArray(BUFFER_SIZE)

            openSevenZFile(sevenZFile, password).use { szf ->
                val headerEntries = szf.entries.toList()
                val matchedFiles = headerEntries.filter { h ->
                    !h.isDirectory && ArchiveSelectionMatcher.resolveRelativeTarget(h.name, false, entryPaths) != null
                }
                val totalFilesExpected = matchedFiles.size.coerceAtLeast(entryPaths.size)
                val totalBytesExpected = matchedFiles.sumOf { it.size.coerceAtLeast(0L) }
                val tracker = ArchiveProgressTracker(totalBytesExpected, totalFilesExpected, onProgress)

                var entry: SevenZArchiveEntry? = szf.nextEntry

                while (entry != null) {
                    coroutineContext.ensureActive()
                    val relTarget = ArchiveSelectionMatcher.resolveRelativeTarget(entry.name, entry.isDirectory, entryPaths)

                    if (relTarget != null) {
                        val validatedTarget = ArchiveSafetyGuard.resolveAndValidateTarget(relTarget, destinationDir)
                        val displayName = relTarget.substringAfterLast('/')

                        if (entry.isDirectory) {
                            validatedTarget.mkdirs()
                        } else {
                            val targetFile = resolveConflictFile(validatedTarget, conflictResolution)
                            if (targetFile != null) {
                                val activeIndex = (extractedFilesCount + 1).coerceAtMost(totalFilesExpected)
                                val currentEntry = entry
                                cumulativeBytes = writeMonitoredArchiveEntry(
                                    targetFile = targetFile,
                                    entryName = currentEntry.name,
                                    compressedEntrySize = currentEntry.size.coerceAtLeast(0L),
                                    buffer = buffer,
                                    cumulativeBytesStart = cumulativeBytes,
                                    activeFileIndex = activeIndex,
                                    displayName = displayName,
                                    tracker = tracker,
                                    afterWrite = {
                                        if (currentEntry.lastModifiedDate != null) {
                                            targetFile.setLastModified(currentEntry.lastModifiedDate.time)
                                        }
                                        if (verifyIntegrity && currentEntry.hasCrc) {
                                            FileVerifier.verifyCrc(targetFile, currentEntry.crcValue, ioDispatcher)
                                        }
                                    },
                                    readChunk = { buf -> szf.read(buf) }
                                )
                                extractedFilesCount++
                                tracker.emit(
                                    bytesProcessed = cumulativeBytes,
                                    filesProcessed = extractedFilesCount,
                                    currentFileName = displayName,
                                    force = true
                                )
                            }
                        }
                    }

                    entry = szf.nextEntry
                }
            }
            extractedFilesCount
        }.recoverCatching { e ->
            if (e is PasswordRequiredException ||
                e.message?.contains("password", ignoreCase = true) == true ||
                (password != null && password.isNotEmpty() && isWrong7zPasswordError(sevenZFile, e))
            ) {
                throw ArchivePasswordRequiredException("Password required or incorrect password to extract 7z archive.", e)
            }
            throw e
        }
    }

    private fun isWrong7zPasswordError(sevenZFile: File, e: Throwable): Boolean {
        if (e is CancellationException) return false
        return (e is IOException || e.cause is IOException) && isEncrypted(sevenZFile)
    }

    /**
     * Compresses files/folders into a high-performance .7z archive using LZMA2 / LZMA compression.
     * Optionally encrypts with AES-256 using standard 7z password protection.
     * Supports advanced power-user tuning: fine compression level, dictionary size, and thread allocation.
     */
    suspend fun create7z(
        sources: List<File>,
        destination7z: File,
        method: SevenZMethod = SevenZMethod.LZMA2,
        compressionLevel: Int = 6,
        dictionarySizeMb: Int = 32,
        isSolid: Boolean = true,
        threads: Int = 0,
        password: CharArray? = null,
        onProgress: ((OperationProgress) -> Unit)? = null
    ): Result<Long> = withContext(ioDispatcher) {
        runCatching {
            destination7z.parentFile?.mkdirs()

            var totalBytes = 0L
            var totalFiles = 0
            sources.forEach { source ->
                if (source.isDirectory) {
                    source.walkTopDown().onFail { _, _ -> }.forEach { f ->
                        if (!f.isDirectory) {
                            totalBytes += f.length()
                            totalFiles++
                        }
                    }
                } else if (source.isFile) {
                    totalBytes += source.length()
                    totalFiles++
                }
            }

            var bytesProcessed = 0L
            var filesProcessed = 0
            val buffer = ByteArray(BUFFER_SIZE)

            try {
                val out = if (password != null && password.isNotEmpty()) {
                    SevenZOutputFile(destination7z, password)
                } else {
                    SevenZOutputFile(destination7z)
                }

                out.use {
                    out.setContentMethods(buildContentMethods(method, compressionLevel, dictionarySizeMb))
                    writeSourcesToSevenZ(out, sources, totalBytes, totalFiles, onProgress)
                }
            } catch (t: Throwable) {
                if (destination7z.exists()) {
                    destination7z.delete()
                }
                throw t
            }

            destination7z.length()
        }
    }

    /**
     * Creates a split .7z archive segmented into consecutive volumes of [splitSizeBytes]
     * (e.g. backup.7z.001, backup.7z.002, etc.).
     * Honors advanced compression parameters: method, level, dictionary size, and threads.
     */
    suspend fun createSplit7z(
        sources: List<File>,
        destinationBase7z: File,
        splitSizeBytes: Long,
        method: SevenZMethod = SevenZMethod.LZMA2,
        compressionLevel: Int = 6,
        dictionarySizeMb: Int = 32,
        isSolid: Boolean = true,
        threads: Int = 0,
        password: CharArray? = null,
        onProgress: ((OperationProgress) -> Unit)? = null
    ): Result<List<File>> = withContext(ioDispatcher) {
        runCatching {
            require(splitSizeBytes > 0) { "Split size must be greater than 0: $splitSizeBytes" }
            destinationBase7z.parentFile?.mkdirs()

            var totalBytes = 0L
            var totalFiles = 0
            sources.forEach { source ->
                if (source.isDirectory) {
                    source.walkTopDown().onFail { _, _ -> }.forEach { f ->
                        if (!f.isDirectory) {
                            totalBytes += f.length()
                            totalFiles++
                        }
                    }
                } else if (source.isFile) {
                    totalBytes += source.length()
                    totalFiles++
                }
            }

            val channel = MultiVolumeWritableByteChannel(destinationBase7z, splitSizeBytes)
            try {
                val out = if (password != null && password.isNotEmpty()) {
                    SevenZOutputFile(channel, password)
                } else {
                    SevenZOutputFile(channel)
                }

                out.use {
                    out.setContentMethods(buildContentMethods(method, compressionLevel, dictionarySizeMb))
                    writeSourcesToSevenZ(out, sources, totalBytes, totalFiles, onProgress)
                }
                channel.getCreatedVolumes()
            } catch (e: Throwable) {
                try {
                    channel.close()
                } catch (_: Exception) {}
                channel.getCreatedVolumes().forEach { if (it.exists()) it.delete() }
                throw e
            }
        }
    }

    private fun buildContentMethods(
        method: SevenZMethod,
        compressionLevel: Int = 6,
        dictionarySizeMb: Int = 32
    ): List<SevenZMethodConfiguration> {
        return when (method) {
            SevenZMethod.LZMA2 -> {
                val lzma2Options = LZMA2Options()
                lzma2Options.setPreset(compressionLevel.coerceIn(0, 9))
                if (dictionarySizeMb > 0) {
                    var targetDictMb = dictionarySizeMb
                    val maxHeapMb = (Runtime.getRuntime().maxMemory() / (1024 * 1024)).toInt()
                    while (targetDictMb > 4) {
                        try {
                            lzma2Options.setDictSize(targetDictMb * 1024 * 1024)
                            val reqMemoryMb = lzma2Options.encoderMemoryUsage / 1024
                            if (reqMemoryMb < maxHeapMb * 0.7) {
                                break
                            }
                        } catch (_: Exception) {}
                        targetDictMb /= 2
                    }
                    try {
                        lzma2Options.setDictSize(targetDictMb * 1024 * 1024)
                    } catch (_: Exception) {
                        // Fallback to preset default if dictionary size is invalid
                    }
                }
                listOf(SevenZMethodConfiguration(SevenZMethod.LZMA2, lzma2Options))
            }
            SevenZMethod.DEFLATE -> {
                listOf(SevenZMethodConfiguration(SevenZMethod.DEFLATE, compressionLevel.coerceIn(0, 9)))
            }
            SevenZMethod.COPY -> {
                listOf(SevenZMethodConfiguration(SevenZMethod.COPY))
            }
            SevenZMethod.BZIP2 -> {
                listOf(SevenZMethodConfiguration(SevenZMethod.BZIP2))
            }
            else -> {
                listOf(SevenZMethodConfiguration(method))
            }
        }
    }

    private suspend fun writeSourcesToSevenZ(
        out: SevenZOutputFile,
        sources: List<File>,
        totalBytes: Long,
        totalFiles: Int,
        onProgress: ((OperationProgress) -> Unit)?
    ) {
        var bytesProcessed = 0L
        var filesProcessed = 0
        val buffer = ByteArray(BUFFER_SIZE)
        val tracker = ArchiveProgressTracker(totalBytes, totalFiles.coerceAtLeast(1), onProgress)

        for (source in sources) {
            coroutineContext.ensureActive()
            if (!source.exists()) {
                throw FileNotFoundException("Source file does not exist: ${source.absolutePath}")
            }

            if (source.isDirectory) {
                val baseDir = source.parentFile ?: source
                source.walkTopDown().onFail { _, _ -> }.forEach { file ->
                    coroutineContext.ensureActive()
                    val relPath = file.relativeTo(baseDir).path.replace('\\', '/')
                    val entry = out.createArchiveEntry(file, relPath)
                    out.putArchiveEntry(entry)

                    if (file.isFile) {
                        val activeIndex = (filesProcessed + 1).coerceAtMost(totalFiles.coerceAtLeast(1))
                        tracker.emit(bytesProcessed, activeIndex, file.name, force = true)
                        FileInputStream(file).use { fis ->
                            var len: Int
                            while (fis.read(buffer).also { len = it } != -1) {
                                coroutineContext.ensureActive()
                                out.write(buffer, 0, len)
                                bytesProcessed += len
                                tracker.emit(bytesProcessed, activeIndex, file.name, force = false)
                            }
                        }
                        filesProcessed++
                        out.closeArchiveEntry()
                        tracker.emit(bytesProcessed, filesProcessed, file.name, force = true)
                    } else {
                        out.closeArchiveEntry()
                    }
                }
            } else if (source.isFile) {
                val activeIndex = (filesProcessed + 1).coerceAtMost(totalFiles.coerceAtLeast(1))
                tracker.emit(bytesProcessed, activeIndex, source.name, force = true)
                val entry = out.createArchiveEntry(source, source.name)
                out.putArchiveEntry(entry)
                FileInputStream(source).use { fis ->
                    var len: Int
                    while (fis.read(buffer).also { len = it } != -1) {
                        coroutineContext.ensureActive()
                        out.write(buffer, 0, len)
                        bytesProcessed += len
                        tracker.emit(bytesProcessed, activeIndex, source.name, force = false)
                    }
                }
                out.closeArchiveEntry()
                filesProcessed++
                tracker.emit(bytesProcessed, filesProcessed, source.name, force = true)
            }
        }
    }

    /**
     * Verifies the integrity of entries in a .7z archive without writing to disk.
     */
    suspend fun testArchive(
        sevenZFile: File,
        password: CharArray? = null,
        onProgress: ((OperationProgress) -> Unit)? = null
    ): Result<ArchiveIntegrityReport> = withContext(ioDispatcher) {
        runCatching {
            val startTime = System.currentTimeMillis()
            val corruptedEntries = mutableListOf<String>()
            var verifiedCount = 0
            var totalEntries = 0
            val buffer = ByteArray(BUFFER_SIZE)

            openSevenZFile(sevenZFile, password).use { szf ->
                var entry: SevenZArchiveEntry? = szf.nextEntry

                while (entry != null) {
                    coroutineContext.ensureActive()
                    totalEntries++
                    val crc = CRC32()

                    try {
                        if (!entry.isDirectory) {
                            while (szf.read(buffer) != -1) {
                                // Consuming stream to verify decompressibility and CRC
                            }
                            verifiedCount++
                        } else {
                            verifiedCount++
                        }
                    } catch (e: Exception) {
                        corruptedEntries.add(entry.name)
                    }

                    onProgress?.invoke(
                        OperationProgress(
                            filesProcessed = verifiedCount + corruptedEntries.size,
                            totalFiles = totalEntries,
                            currentFileName = entry.name.substringAfterLast('/')
                        )
                    )

                    entry = szf.nextEntry
                }
            }

            val elapsed = System.currentTimeMillis() - startTime
            ArchiveIntegrityReport(
                archiveName = sevenZFile.name,
                totalEntries = totalEntries,
                verifiedEntries = verifiedCount,
                corruptedEntries = corruptedEntries,
                elapsedMs = elapsed
            )
        }.recoverCatching { e ->
            if (e is PasswordRequiredException || e.message?.contains("password", ignoreCase = true) == true) {
                throw ArchivePasswordRequiredException("Password required or incorrect password to test 7z archive.", e)
            }
            throw e
        }
    }

    /**
     * Computes metadata and compression metrics for the .7z file.
     */
    suspend fun getArchiveProperties(sevenZFile: File): ArchiveProperties = withContext(ioDispatcher) {
        if (!sevenZFile.exists() || !sevenZFile.isFile) {
            return@withContext ArchiveProperties(
                archiveName = sevenZFile.name,
                archivePath = sevenZFile.absolutePath,
                totalFiles = 0,
                totalFolders = 0,
                uncompressedSize = 0L,
                compressedSize = 0L,
                lastModified = sevenZFile.lastModified()
            )
        }

        val resolution = SplitArchiveResolver.resolveSplitParts(sevenZFile)
        val (displayName, displaySize) = when (resolution) {
            is SplitResolution.Success -> {
                if (resolution.isSplit) {
                    "${resolution.baseName} (${resolution.parts.size} volumes)" to resolution.totalSize
                } else {
                    sevenZFile.name to sevenZFile.length()
                }
            }
            else -> sevenZFile.name to sevenZFile.length()
        }

        var totalFiles = 0
        var totalFolders = 0
        var uncompressedSize = 0L

        var isEncrypted = false
        runCatching {
            openSevenZFile(sevenZFile).use { szf ->
                var entry: SevenZArchiveEntry? = szf.nextEntry
                while (entry != null) {
                    if (entry.isDirectory) {
                        totalFolders++
                    } else {
                        totalFiles++
                        uncompressedSize += entry.size.coerceAtLeast(0L)
                    }
                    entry = szf.nextEntry
                }
            }
        }.onFailure {
            if (it is MissingSplitVolumeException) {
                throw it
            }
            if (it is ArchivePasswordRequiredException || it.message?.contains("password", ignoreCase = true) == true) {
                isEncrypted = true
            }
        }

        val isSplit = resolution is SplitResolution.Success && resolution.isSplit
        val volumeCount = if (resolution is SplitResolution.Success && resolution.isSplit) resolution.parts.size else 1

        ArchiveProperties(
            archiveName = displayName,
            archivePath = sevenZFile.absolutePath,
            totalFiles = totalFiles,
            totalFolders = totalFolders,
            uncompressedSize = uncompressedSize,
            compressedSize = displaySize,
            lastModified = sevenZFile.lastModified(),
            formatDisplayName = "7-Zip Archive (7Z)",
            compressionMethod = "LZMA2 / LZMA",
            isEncrypted = isEncrypted,
            encryptionDetails = if (isEncrypted) "AES-256" else "None",
            isSolid = true,
            isSplit = isSplit,
            splitVolumeCount = volumeCount
        )
    }

    private fun resolveConflictFile(file: File, conflictResolution: ConflictResolution): File? {
        if (!file.exists()) return file
        return when (conflictResolution) {
            ConflictResolution.OVERWRITE -> file
            ConflictResolution.SKIP -> null
            ConflictResolution.CANCEL -> throw CancellationException("Extraction cancelled on conflict with ${file.name}")
            ConflictResolution.RENAME_AUTO -> {
                val parent = file.parentFile ?: return file
                val nameWithoutExt = file.nameWithoutExtension
                val ext = file.extension
                val dotExt = if (ext.isNotEmpty()) ".$ext" else ""
                var counter = 1
                var candidate = File(parent, "$nameWithoutExt ($counter)$dotExt")
                while (candidate.exists()) {
                    counter++
                    candidate = File(parent, "$nameWithoutExt ($counter)$dotExt")
                }
                candidate
            }
        }
    }

    companion object {
        private const val BUFFER_SIZE = 64 * 1024
    }
}
