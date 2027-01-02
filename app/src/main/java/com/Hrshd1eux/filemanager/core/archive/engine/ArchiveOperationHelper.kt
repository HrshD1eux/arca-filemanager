package com.Hrshd1eux.filemanager.core.archive.engine

import com.Hrshd1eux.filemanager.core.archive.model.ArchiveIntegrityReport
import com.Hrshd1eux.filemanager.core.operations.model.ConflictResolution
import com.Hrshd1eux.filemanager.core.operations.model.OperationProgress
import com.Hrshd1eux.filemanager.core.storage.util.FileTypeResolver
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import java.io.File

/**
 * Shared dispatcher for checking archive encryption, extracting archives, and
 * verifying archive integrity across Browser, Category, and Search ViewModels.
 */
object ArchiveOperationHelper {

    fun isArchiveEncrypted(archiveFile: File, ioDispatcher: CoroutineDispatcher = Dispatchers.IO): Boolean {
        if (!archiveFile.exists() || !archiveFile.isFile) return false
        val lower = archiveFile.name.lowercase()
        return runCatching {
            when {
                lower.endsWith(".zip") -> ZipEngine(ioDispatcher).isEncrypted(archiveFile)
                lower.endsWith(".rar") -> {
                    com.github.junrar.Archive(archiveFile).use { arc ->
                        arc.isEncrypted || arc.fileHeaders.any { it.isEncrypted }
                    }
                }
                lower.endsWith(".7z") || FileTypeResolver.is7z(lower) -> {
                    SevenZEngine(ioDispatcher).isEncrypted(archiveFile)
                }
                else -> false
            }
        }.getOrDefault(false)
    }

    suspend fun extractArchive(
        archiveFile: File,
        destinationDir: File,
        conflictResolution: ConflictResolution = ConflictResolution.RENAME_AUTO,
        password: CharArray? = null,
        verifyIntegrity: Boolean = false,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        onProgress: (OperationProgress) -> Unit = {}
    ): Result<Int> {
        val lowerName = archiveFile.name.lowercase()
        return when {
            lowerName.endsWith(".iso") -> {
                IsoEngine(ioDispatcher).extractAll(
                    isoFile = archiveFile,
                    destinationDir = destinationDir,
                    conflictResolution = conflictResolution,
                    verifyIntegrity = verifyIntegrity,
                    onProgress = onProgress
                )
            }
            lowerName.endsWith(".rar") -> {
                RarEngine(ioDispatcher).extractAll(
                    rarFile = archiveFile,
                    destinationDir = destinationDir,
                    conflictResolution = conflictResolution,
                    password = password,
                    verifyIntegrity = verifyIntegrity,
                    onProgress = onProgress
                )
            }
            lowerName.endsWith(".7z") || FileTypeResolver.is7z(lowerName) -> {
                SevenZEngine(ioDispatcher).extractAll(
                    sevenZFile = archiveFile,
                    destinationDir = destinationDir,
                    conflictResolution = conflictResolution,
                    password = password,
                    verifyIntegrity = verifyIntegrity,
                    onProgress = onProgress
                )
            }
            lowerName.endsWith(".arj") || lowerName.endsWith(".cpio") || lowerName.endsWith(".deb") ||
                lowerName.endsWith(".ar") || lowerName.endsWith(".a") -> {
                ExtendedArchiveEngine(ioDispatcher).extractAll(
                    archiveFile = archiveFile,
                    destinationDir = destinationDir,
                    conflictResolution = conflictResolution,
                    verifyIntegrity = verifyIntegrity,
                    onProgress = onProgress
                )
            }
            lowerName.endsWith(".tar") || lowerName.endsWith(".tar.gz") || lowerName.endsWith(".tgz") ||
                lowerName.endsWith(".tar.xz") || lowerName.endsWith(".txz") ||
                lowerName.endsWith(".tar.bz2") || lowerName.endsWith(".tbz2") ||
                lowerName.endsWith(".tar.z") || lowerName.endsWith(".taz") -> {
                TarEngine(ioDispatcher).extractAll(
                    tarFile = archiveFile,
                    destinationDir = destinationDir,
                    conflictResolution = conflictResolution,
                    verifyIntegrity = verifyIntegrity,
                    onProgress = onProgress
                )
            }
            StandaloneCompressorEngine(ioDispatcher).let { engine -> engine.isSupported(archiveFile) } -> {
                StandaloneCompressorEngine(ioDispatcher).extractAll(
                    compressedFile = archiveFile,
                    destinationDir = destinationDir,
                    conflictResolution = conflictResolution,
                    onProgress = onProgress
                )
            }
            else -> {
                ZipEngine(ioDispatcher).extractAll(
                    zipFile = archiveFile,
                    destinationDir = destinationDir,
                    conflictResolution = conflictResolution,
                    password = password,
                    verifyIntegrity = verifyIntegrity,
                    onProgress = onProgress
                )
            }
        }
    }

    suspend fun testArchive(
        archiveFile: File,
        password: CharArray? = null,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        onProgress: (OperationProgress) -> Unit = {}
    ): Result<ArchiveIntegrityReport> {
        val lowerName = archiveFile.name.lowercase()
        val standaloneEngine = StandaloneCompressorEngine(ioDispatcher)
        return when {
            lowerName.endsWith(".iso") -> IsoEngine(ioDispatcher).testArchive(archiveFile, onProgress)
            lowerName.endsWith(".rar") -> RarEngine(ioDispatcher).testArchive(archiveFile, password, onProgress)
            lowerName.endsWith(".7z") || FileTypeResolver.is7z(lowerName) -> {
                SevenZEngine(ioDispatcher).testArchive(archiveFile, password, onProgress)
            }
            lowerName.endsWith(".arj") || lowerName.endsWith(".cpio") || lowerName.endsWith(".deb") ||
                lowerName.endsWith(".ar") || lowerName.endsWith(".a") -> {
                ExtendedArchiveEngine(ioDispatcher).testArchive(archiveFile, onProgress = onProgress)
            }
            lowerName.endsWith(".tar") || lowerName.endsWith(".tar.gz") || lowerName.endsWith(".tgz") ||
                lowerName.endsWith(".tar.xz") || lowerName.endsWith(".txz") ||
                lowerName.endsWith(".tar.bz2") || lowerName.endsWith(".tbz2") ||
                lowerName.endsWith(".tar.z") || lowerName.endsWith(".taz") -> {
                TarEngine(ioDispatcher).testArchive(archiveFile, onProgress)
            }
            standaloneEngine.isSupported(archiveFile) -> runCatching {
                standaloneEngine.testArchive(archiveFile, onProgress)
            }
            else -> ZipEngine(ioDispatcher).testArchive(archiveFile, password, onProgress)
        }
    }
}
