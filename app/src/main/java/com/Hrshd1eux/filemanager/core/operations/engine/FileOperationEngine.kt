package com.Hrshd1eux.filemanager.core.operations.engine

import android.media.MediaScannerConnection
import android.net.Uri
import android.provider.DocumentsContract
import com.Hrshd1eux.filemanager.ArcaApplication
import com.Hrshd1eux.filemanager.core.operations.model.ConflictResolution
import com.Hrshd1eux.filemanager.core.operations.model.OperationProgress
import com.Hrshd1eux.filemanager.core.operations.model.OperationResult
import com.Hrshd1eux.filemanager.core.operations.recovery.JournalItemRecord
import com.Hrshd1eux.filemanager.core.operations.recovery.JournalItemState
import com.Hrshd1eux.filemanager.core.operations.recovery.OperationJournalEntry
import com.Hrshd1eux.filemanager.core.operations.recovery.JournalOperationType
import com.Hrshd1eux.filemanager.core.operations.recovery.OperationJournalRepository
import com.Hrshd1eux.filemanager.core.operations.util.ConflictHelper
import com.Hrshd1eux.filemanager.core.operations.util.StreamCopier
import com.Hrshd1eux.filemanager.core.operations.verification.FileVerifier
import com.Hrshd1eux.filemanager.core.storage.model.MimeTypeResolver
import com.Hrshd1eux.filemanager.core.storage.model.StorageNode
import com.Hrshd1eux.filemanager.core.storage.util.FileFormatter
import com.Hrshd1eux.filemanager.core.storage.util.toStorageNode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.util.UUID
import kotlin.coroutines.coroutineContext

/**
 * Universal file operations engine supporting both local POSIX storage and remote network shares:
 * - Phone → NAS
 * - NAS → Phone
 * - Phone → Server
 * - Server → Phone
 * - Local → Local
 * - Remote → Remote
 *
 * ARCHITECTURAL ISOLATION:
 * The operations engine remains 100% quarantined from network protocol/socket implementations.
 * All remote storage interactions are performed via the abstract RemoteStorageOperator interface.
 *
 * All operations execute asynchronously with streamed chunking, live progress callbacks,
 * automatic conflict resolution, deterministic cancellation, and crash-resilient operation journals.
 */
class FileOperationEngine(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val remoteOperator: RemoteStorageOperator? = null,
    private val journalRepository: OperationJournalRepository? = null
) {

    companion object {
        private val REMOTE_SCHEMES = setOf("sftp", "ftp", "ftps", "smb", "webdav")
    }

    private fun getOperator(): RemoteStorageOperator? = remoteOperator ?: RemoteStorageOperatorRegistry.getOperator()

    private sealed class ResolvedNode {
        data class Local(val file: File, val node: StorageNode) : ResolvedNode()
        data class Remote(
            val operator: RemoteStorageOperator,
            val node: StorageNode
        ) : ResolvedNode()
    }

    /**
     * Copies a list of files or directories into the target destination directory.
     * Works seamlessly across local and network boundaries.
     */
    suspend fun copy(
        sources: List<StorageNode>,
        destinationDir: StorageNode,
        conflictResolution: ConflictResolution = ConflictResolution.RENAME_AUTO,
        verifyIntegrity: Boolean = false,
        onProgress: ((OperationProgress) -> Unit)? = null
    ): Result<OperationResult> = withContext(ioDispatcher) {
        var journalEntry: OperationJournalEntry? = null
        runCatching {
            val resolvedDest = resolveNode(destinationDir)
            validateDestinationDirectory(resolvedDest)

            // Calculate total items and bytes for progress estimation
            var totalFiles = 0
            var totalBytes = 0L

            for (source in sources) {
                coroutineContext.ensureActive()
                if (extractSafUri(source) != null) {
                    totalFiles++
                    totalBytes += source.size.coerceAtLeast(0L)
                    continue
                }
                val resolvedSrc = resolveNode(source)
                when (resolvedSrc) {
                    is ResolvedNode.Local -> {
                        val file = resolvedSrc.file
                        if (resolvedDest is ResolvedNode.Local && file.isDirectory &&
                            isSameOrDescendant(file, resolvedDest.file)
                        ) {
                            throw IllegalArgumentException(
                                "Cannot copy '${file.name}' into itself or one of its subfolders."
                            )
                        }
                        if (file.exists()) {
                            if (file.isDirectory && !Files.isSymbolicLink(file.toPath())) {
                                file.walkTopDown()
                                    .onEnter { dir -> !Files.isSymbolicLink(dir.toPath()) }
                                    .onFail { _, _ -> }
                                    .forEach { f ->
                                        if (!f.isDirectory && !Files.isSymbolicLink(f.toPath())) {
                                            totalFiles++
                                            totalBytes += f.length()
                                        }
                                    }
                            } else if (!Files.isSymbolicLink(file.toPath())) {
                                totalFiles++
                                totalBytes += file.length()
                            }
                        }
                    }
                    is ResolvedNode.Remote -> {
                        if (source.isDirectory) {
                            val tree = resolvedSrc.operator.listTree(source).getOrDefault(emptyList())
                            for (entry in tree) {
                                if (!entry.node.isDirectory) {
                                    totalFiles++
                                    totalBytes += entry.node.size
                                }
                            }
                        } else {
                            totalFiles++
                            totalBytes += source.size
                        }
                    }
                }
            }

            // Check available storage space for local destinations
            if (resolvedDest is ResolvedNode.Local && totalBytes > 0) {
                val usableSpace = resolvedDest.file.usableSpace
                if (usableSpace in 1 until totalBytes) {
                    throw IOException(
                        "Insufficient storage space: ${FileFormatter.formatFileSize(totalBytes)} required, but only ${FileFormatter.formatFileSize(usableSpace)} available."
                    )
                }
            }

            // Milestone 1.4.31: Initialize persistent crash-recovery journal entry
            if (journalRepository != null && resolvedDest is ResolvedNode.Local) {
                val journalItems = mutableListOf<JournalItemRecord>()
                for (source in sources) {
                    val resolvedSrc = resolveNode(source)
                    if (resolvedSrc is ResolvedNode.Local) {
                        val file = resolvedSrc.file
                        if (file.exists()) {
                            if (file.isDirectory) {
                                file.walkTopDown().onFail { _, _ -> }.forEach { child ->
                                    if (!child.isDirectory) {
                                        val relPath = file.name + "/" + child.relativeTo(file).path.replace('\\', '/')
                                        val destFile = File(resolvedDest.file, relPath)
                                        journalItems.add(
                                            JournalItemRecord(
                                                relativePath = relPath,
                                                sourcePath = child.absolutePath,
                                                destinationPath = destFile.absolutePath,
                                                sizeBytes = child.length(),
                                                lastModified = child.lastModified()
                                            )
                                        )
                                    }
                                }
                            } else {
                                val destFile = File(resolvedDest.file, file.name)
                                journalItems.add(
                                    JournalItemRecord(
                                        relativePath = file.name,
                                        sourcePath = file.absolutePath,
                                        destinationPath = destFile.absolutePath,
                                        sizeBytes = file.length(),
                                        lastModified = file.lastModified()
                                    )
                                )
                            }
                        }
                    }
                }

                val title = if (sources.size == 1) "Copying ${sources.first().name}" else "Copying ${sources.size} items"
                val entry = OperationJournalEntry(
                    type = JournalOperationType.COPY,
                    title = title,
                    sourceRoots = sources.map { it.path },
                    destinationRoot = destinationDir.path,
                    totalFilesExpected = totalFiles,
                    totalBytesExpected = totalBytes,
                    items = journalItems,
                    isVaultOperation = destinationDir.path.contains(".arca_vault") || sources.any { it.path.contains(".arca_vault") }
                )
                journalRepository.recordOperationStarted(entry)
                journalEntry = entry
            }

            var filesProcessed = 0
            var bytesProcessed = 0L

            for (source in sources) {
                coroutineContext.ensureActive()
                val safSourceUri = extractSafUri(source)
                if (safSourceUri != null && resolvedDest is ResolvedNode.Local) {
                    if (source.isDirectory) {
                        throw IOException("Copying SAF folders directly is unsupported. Open the folder to copy files.")
                    }
                    val targetFile = resolveLocalTargetFile(resolvedDest.file, source.name, conflictResolution)
                    if (targetFile == null) {
                        if (conflictResolution == ConflictResolution.CANCEL) {
                            return@runCatching OperationResult.Cancelled(filesProcessed, bytesProcessed)
                        }
                        continue
                    }
                    val resolver = ArcaApplication.instance?.contentResolver
                        ?: throw IOException("ContentResolver unavailable for SAF copy: ${source.name}")
                    val inStream = resolver.openInputStream(Uri.parse(safSourceUri))
                        ?: throw IOException("Cannot open input stream for SAF document: ${source.name}")
                    inStream.use { input ->
                        FileOutputStream(targetFile).use { output ->
                            StreamCopier.copyStream(
                                source = input,
                                destination = output,
                                onBytesCopied = { chunk ->
                                    bytesProcessed += chunk
                                    emitProgress(onProgress, bytesProcessed, totalBytes, filesProcessed, totalFiles, source.name)
                                }
                            )
                        }
                    }
                    notifyMediaScanner(targetFile.absolutePath)
                    filesProcessed++
                    continue
                }

                val resolvedSrc = resolveNode(source)

                when {
                    // 1. Local -> Local (Phone -> Phone)
                    resolvedSrc is ResolvedNode.Local && resolvedDest is ResolvedNode.Local -> {
                        val srcFile = resolvedSrc.file
                        if (!srcFile.exists() || Files.isSymbolicLink(srcFile.toPath())) continue

                        if (srcFile.isDirectory) {
                            if (isSameOrDescendant(srcFile, resolvedDest.file)) {
                                throw IllegalArgumentException(
                                    "Cannot copy '${srcFile.name}' into itself or one of its subfolders."
                                )
                            }
                            val targetSubDir = resolveLocalTargetDirectory(resolvedDest.file, srcFile.name, conflictResolution)
                            if (targetSubDir == null) {
                                if (conflictResolution == ConflictResolution.CANCEL) {
                                    return@runCatching OperationResult.Cancelled(filesProcessed, bytesProcessed)
                                }
                                continue
                            }
                            if (!targetSubDir.exists()) targetSubDir.mkdirs()

                            val children = srcFile.walkTopDown()
                                .onEnter { dir -> !Files.isSymbolicLink(dir.toPath()) }
                                .onFail { _, _ -> }
                                .toList()
                            for (child in children) {
                                coroutineContext.ensureActive()
                                if (Files.isSymbolicLink(child.toPath())) continue
                                val relativePath = child.relativeTo(srcFile).path
                                val targetChild = File(targetSubDir, relativePath)

                                if (child.isDirectory) {
                                    if (!targetChild.exists()) targetChild.mkdirs()
                                } else {
                                    val resolvedChildTarget = resolveLocalTargetFile(
                                        parentDir = targetChild.parentFile ?: targetSubDir,
                                        desiredName = child.name,
                                        conflictResolution = conflictResolution
                                    )
                                    if (resolvedChildTarget == null) {
                                        if (conflictResolution == ConflictResolution.CANCEL) {
                                            return@runCatching OperationResult.Cancelled(filesProcessed, bytesProcessed)
                                        }
                                        continue
                                    }
                                    copyLocalSingleFile(
                                        source = child,
                                        destination = resolvedChildTarget,
                                        conflictResolution = conflictResolution,
                                        verifyIntegrity = verifyIntegrity,
                                        onChunkCopied = { chunk ->
                                            bytesProcessed += chunk
                                            emitProgress(onProgress, bytesProcessed, totalBytes, filesProcessed, totalFiles, child.name)
                                        }
                                    )
                                    filesProcessed++
                                    val relKey = targetSubDir.name + "/" + relativePath.replace('\\', '/')
                                    journalEntry?.let { entry ->
                                        journalRepository?.updateItemProgress(entry.id, relKey, JournalItemState.COMPLETED)
                                    }
                                }
                            }
                        } else {
                            val targetFile = resolveLocalTargetFile(resolvedDest.file, srcFile.name, conflictResolution)
                            if (targetFile == null) {
                                if (conflictResolution == ConflictResolution.CANCEL) {
                                    return@runCatching OperationResult.Cancelled(filesProcessed, bytesProcessed)
                                }
                                continue
                            }

                            copyLocalSingleFile(
                                source = srcFile,
                                destination = targetFile,
                                conflictResolution = conflictResolution,
                                verifyIntegrity = verifyIntegrity,
                                onChunkCopied = { chunk ->
                                    bytesProcessed += chunk
                                    emitProgress(onProgress, bytesProcessed, totalBytes, filesProcessed, totalFiles, srcFile.name)
                                }
                            )
                            filesProcessed++
                            journalEntry?.let { entry ->
                                journalRepository?.updateItemProgress(entry.id, srcFile.name, JournalItemState.COMPLETED)
                            }
                        }
                    }

                    // 2. Local -> Remote (Phone -> NAS / Server)
                    resolvedSrc is ResolvedNode.Local && resolvedDest is ResolvedNode.Remote -> {
                        val srcFile = resolvedSrc.file
                        if (!srcFile.exists()) continue

                        if (srcFile.isDirectory) {
                            val targetRemoteSubDir = resolvedDest.operator.resolveChild(resolvedDest.node, srcFile.name, isDirectory = true)
                            resolvedDest.operator.createDirectory(resolvedDest.node, srcFile.name)

                            srcFile.walkTopDown().onFail { _, _ -> }.forEach { child ->
                                coroutineContext.ensureActive()
                                val relPath = child.relativeTo(srcFile).path.replace('\\', '/')
                                val targetChildRemote = resolvedDest.operator.resolveChild(targetRemoteSubDir, relPath, child.isDirectory)

                                if (child.isDirectory) {
                                    resolvedDest.operator.createDirectory(targetRemoteSubDir, relPath)
                                } else {
                                    copyLocalToRemoteSingleFile(
                                        srcFile = child,
                                        destOperator = resolvedDest.operator,
                                        destNode = targetChildRemote,
                                        onChunkCopied = { chunk ->
                                            bytesProcessed += chunk
                                            emitProgress(onProgress, bytesProcessed, totalBytes, filesProcessed, totalFiles, child.name)
                                        }
                                    )
                                    filesProcessed++
                                }
                            }
                        } else {
                            val targetNode = resolveRemoteTargetNode(
                                operator = resolvedDest.operator,
                                parentDir = resolvedDest.node,
                                desiredName = srcFile.name,
                                conflictResolution = conflictResolution
                            )
                            if (targetNode == null) {
                                if (conflictResolution == ConflictResolution.CANCEL) {
                                    return@runCatching OperationResult.Cancelled(filesProcessed, bytesProcessed)
                                }
                                continue
                            }

                            copyLocalToRemoteSingleFile(
                                srcFile = srcFile,
                                destOperator = resolvedDest.operator,
                                destNode = targetNode,
                                onChunkCopied = { chunk ->
                                    bytesProcessed += chunk
                                    emitProgress(onProgress, bytesProcessed, totalBytes, filesProcessed, totalFiles, srcFile.name)
                                }
                            )
                            filesProcessed++
                        }
                    }

                    // 3. Remote -> Local (NAS / Server -> Phone)
                    resolvedSrc is ResolvedNode.Remote && resolvedDest is ResolvedNode.Local -> {
                        if (source.isDirectory) {
                            val targetLocalSubDir = resolveLocalTargetDirectory(resolvedDest.file, source.name, conflictResolution)
                            if (targetLocalSubDir == null) {
                                if (conflictResolution == ConflictResolution.CANCEL) {
                                    return@runCatching OperationResult.Cancelled(filesProcessed, bytesProcessed)
                                }
                                continue
                            }
                            if (!targetLocalSubDir.exists()) targetLocalSubDir.mkdirs()

                            val tree = resolvedSrc.operator.listTree(source).getOrDefault(emptyList())
                            for (entry in tree) {
                                coroutineContext.ensureActive()
                                val targetLocalChild = File(targetLocalSubDir, entry.relativeSubPath.replace('/', File.separatorChar))

                                if (entry.node.isDirectory) {
                                    if (!targetLocalChild.exists()) targetLocalChild.mkdirs()
                                } else {
                                    targetLocalChild.parentFile?.mkdirs()
                                    copyRemoteToLocalSingleFile(
                                        srcOperator = resolvedSrc.operator,
                                        srcNode = entry.node,
                                        destFile = targetLocalChild,
                                        onChunkCopied = { chunk ->
                                            bytesProcessed += chunk
                                            emitProgress(onProgress, bytesProcessed, totalBytes, filesProcessed, totalFiles, targetLocalChild.name)
                                        }
                                    )
                                    filesProcessed++
                                }
                            }
                        } else {
                            val targetFile = resolveLocalTargetFile(resolvedDest.file, source.name, conflictResolution)
                            if (targetFile == null) {
                                if (conflictResolution == ConflictResolution.CANCEL) {
                                    return@runCatching OperationResult.Cancelled(filesProcessed, bytesProcessed)
                                }
                                continue
                            }

                            copyRemoteToLocalSingleFile(
                                srcOperator = resolvedSrc.operator,
                                srcNode = source,
                                destFile = targetFile,
                                onChunkCopied = { chunk ->
                                    bytesProcessed += chunk
                                    emitProgress(onProgress, bytesProcessed, totalBytes, filesProcessed, totalFiles, source.name)
                                }
                            )
                            filesProcessed++
                        }
                    }

                    // 4. Remote -> Remote (NAS -> Server / NAS -> NAS)
                    resolvedSrc is ResolvedNode.Remote && resolvedDest is ResolvedNode.Remote -> {
                        if (source.isDirectory) {
                            val targetRemoteSubDir = resolvedDest.operator.resolveChild(resolvedDest.node, source.name, isDirectory = true)
                            resolvedDest.operator.createDirectory(resolvedDest.node, source.name)

                            val tree = resolvedSrc.operator.listTree(source).getOrDefault(emptyList())
                            for (entry in tree) {
                                coroutineContext.ensureActive()
                                val targetChildRemote = resolvedDest.operator.resolveChild(targetRemoteSubDir, entry.relativeSubPath, entry.node.isDirectory)

                                if (entry.node.isDirectory) {
                                    resolvedDest.operator.createDirectory(targetRemoteSubDir, entry.relativeSubPath)
                                } else {
                                    copyRemoteToRemoteSingleFile(
                                        srcOperator = resolvedSrc.operator,
                                        srcNode = entry.node,
                                        destOperator = resolvedDest.operator,
                                        destNode = targetChildRemote,
                                        onChunkCopied = { chunk ->
                                            bytesProcessed += chunk
                                            emitProgress(onProgress, bytesProcessed, totalBytes, filesProcessed, totalFiles, entry.node.name)
                                        }
                                    )
                                    filesProcessed++
                                }
                            }
                        } else {
                            val targetNode = resolveRemoteTargetNode(
                                operator = resolvedDest.operator,
                                parentDir = resolvedDest.node,
                                desiredName = source.name,
                                conflictResolution = conflictResolution
                            )
                            if (targetNode == null) {
                                if (conflictResolution == ConflictResolution.CANCEL) {
                                    return@runCatching OperationResult.Cancelled(filesProcessed, bytesProcessed)
                                }
                                continue
                            }

                            copyRemoteToRemoteSingleFile(
                                srcOperator = resolvedSrc.operator,
                                srcNode = source,
                                destOperator = resolvedDest.operator,
                                destNode = targetNode,
                                onChunkCopied = { chunk ->
                                    bytesProcessed += chunk
                                    emitProgress(onProgress, bytesProcessed, totalBytes, filesProcessed, totalFiles, source.name)
                                }
                            )
                            filesProcessed++
                        }
                    }
                }
            }

            journalEntry?.let { entry ->
                journalRepository?.recordOperationCompleted(entry.id)
            }

            OperationResult.Success(
                filesProcessed = filesProcessed,
                bytesProcessed = bytesProcessed
            )
        }.recoverCatching { error ->
            journalEntry?.let { entry ->
                journalRepository?.recordOperationInterrupted(entry.id, error.localizedMessage ?: "Operation interrupted")
            }
            if (error is CancellationException) throw error
            throw error
        }
    }

    /**
     * Moves a list of files or directories into the target destination directory.
     * Uses fast rename when moving within the same local or remote filesystem,
     * falling back to streamed cross-boundary copy and safe source cleanup.
     */
    suspend fun move(
        sources: List<StorageNode>,
        destinationDir: StorageNode,
        conflictResolution: ConflictResolution = ConflictResolution.RENAME_AUTO,
        onProgress: ((OperationProgress) -> Unit)? = null
    ): Result<OperationResult> = withContext(ioDispatcher) {
        runCatching {
            val resolvedDest = resolveNode(destinationDir)
            validateDestinationDirectory(resolvedDest)

            var filesProcessed = 0
            var bytesProcessed = 0L

            for (source in sources) {
                coroutineContext.ensureActive()
                val safSourceUri = extractSafUri(source)
                if (safSourceUri != null && resolvedDest is ResolvedNode.Local) {
                    val copyResult = copy(
                        sources = listOf(source),
                        destinationDir = destinationDir,
                        conflictResolution = conflictResolution,
                        onProgress = onProgress
                    ).getOrThrow()
                    if (copyResult is OperationResult.Success) {
                        val resolver = ArcaApplication.instance?.contentResolver
                            ?: throw IOException("ContentResolver unavailable for SAF move cleanup: ${source.name}")
                        DocumentsContract.deleteDocument(resolver, Uri.parse(safSourceUri))
                        filesProcessed += copyResult.filesProcessed
                        bytesProcessed += copyResult.bytesProcessed
                    } else if (copyResult is OperationResult.Cancelled) {
                        return@runCatching copyResult
                    }
                    continue
                }

                val resolvedSrc = resolveNode(source)

                // Check for fast POSIX or remote rename within the same provider
                if (resolvedSrc is ResolvedNode.Local && resolvedDest is ResolvedNode.Local) {
                    val srcFile = resolvedSrc.file
                    if (!srcFile.exists()) continue
                    if (srcFile.isDirectory && isSameOrDescendant(srcFile, resolvedDest.file)) {
                        throw IllegalArgumentException(
                            "Cannot move '${srcFile.name}' into itself or one of its subfolders."
                        )
                    }
                    val srcParentCanon = runCatching { srcFile.parentFile?.canonicalFile }.getOrNull()
                    val destCanon = runCatching { resolvedDest.file.canonicalFile }.getOrNull()
                    if (srcParentCanon != null && srcParentCanon == destCanon) {
                        throw IllegalArgumentException(
                            "'${srcFile.name}' is already in this folder."
                        )
                    }

                    val targetFile = resolveLocalTargetFile(resolvedDest.file, srcFile.name, conflictResolution)
                    if (targetFile == null) {
                        if (conflictResolution == ConflictResolution.CANCEL) {
                            return@runCatching OperationResult.Cancelled(filesProcessed, bytesProcessed)
                        }
                        continue
                    }

                    val renamed = srcFile.renameTo(targetFile)
                    if (renamed) {
                        filesProcessed++
                        val size = if (targetFile.isDirectory) 0L else targetFile.length()
                        bytesProcessed += size
                        emitProgress(onProgress, bytesProcessed, bytesProcessed, filesProcessed, sources.size, srcFile.name)
                        continue
                    }
                } else if (resolvedSrc is ResolvedNode.Remote && resolvedDest is ResolvedNode.Remote &&
                    resolvedSrc.operator.isSameServer(resolvedSrc.node, resolvedDest.node)) {
                    // Intra-server remote rename / move
                    val targetChild = resolvedDest.operator.resolveChild(resolvedDest.node, source.name, source.isDirectory)
                    val renameResult = resolvedSrc.operator.rename(resolvedSrc.node, targetChild.name)
                    if (renameResult.isSuccess) {
                        filesProcessed++
                        bytesProcessed += source.size
                        emitProgress(onProgress, bytesProcessed, bytesProcessed, filesProcessed, sources.size, source.name)
                        continue
                    }
                }

                // Cross-boundary move: Copy first -> verify -> delete source
                val copyResult = copy(
                    sources = listOf(source),
                    destinationDir = destinationDir,
                    conflictResolution = conflictResolution,
                    onProgress = onProgress
                ).getOrThrow()

                if (copyResult is OperationResult.Success) {
                    // Delete source
                    when (resolvedSrc) {
                        is ResolvedNode.Local -> {
                            if (resolvedSrc.file.isDirectory) {
                                resolvedSrc.file.deleteRecursively()
                            } else {
                                resolvedSrc.file.delete()
                            }
                        }
                        is ResolvedNode.Remote -> {
                            if (source.isDirectory) {
                                resolvedSrc.operator.deleteRecursive(source)
                            } else {
                                resolvedSrc.operator.delete(source)
                            }
                        }
                    }
                    filesProcessed += copyResult.filesProcessed
                    bytesProcessed += copyResult.bytesProcessed
                } else if (copyResult is OperationResult.Cancelled) {
                    return@runCatching copyResult
                }
            }

            OperationResult.Success(
                filesProcessed = filesProcessed,
                bytesProcessed = bytesProcessed
            )
        }
    }

    /**
     * Recursively deletes a list of files or directories (local, SAF content URI, or remote).
     */
    suspend fun delete(
        targets: List<StorageNode>,
        onProgress: ((OperationProgress) -> Unit)? = null
    ): Result<OperationResult> = withContext(ioDispatcher) {
        runCatching {
            if (targets.isEmpty()) {
                return@runCatching OperationResult.Success(filesProcessed = 0, bytesProcessed = 0L)
            }

            val totalFiles = targets.size
            var totalBytes = 0L
            for (target in targets) {
                coroutineContext.ensureActive()
                val safUri = extractSafUri(target)
                if (safUri != null) {
                    totalBytes += target.size
                } else {
                    when (val resolved = resolveNode(target)) {
                        is ResolvedNode.Local -> {
                            val file = resolved.file
                            if (file.exists()) {
                                totalBytes += calculateLocalTargetSize(file)
                            }
                        }
                        is ResolvedNode.Remote -> {
                            totalBytes += target.size
                        }
                    }
                }
            }

            emitProgress(
                onProgress = onProgress,
                bytesProcessed = 0L,
                totalBytes = totalBytes,
                filesProcessed = 0,
                totalFiles = totalFiles,
                currentFileName = targets.first().name
            )

            var filesProcessed = 0
            var bytesProcessed = 0L

            for (target in targets) {
                coroutineContext.ensureActive()
                val safUri = extractSafUri(target)
                if (safUri != null) {
                    val resolver = ArcaApplication.instance?.contentResolver
                        ?: throw IOException("ContentResolver unavailable for SAF deletion: ${target.name}")
                    val deleted = DocumentsContract.deleteDocument(resolver, Uri.parse(safUri))
                    if (!deleted) {
                        throw IOException("Failed to delete SAF document: ${target.name}")
                    }
                    filesProcessed++
                    bytesProcessed += target.size
                    emitProgress(onProgress, bytesProcessed, totalBytes, filesProcessed, totalFiles, target.name)
                    continue
                }

                when (val resolved = resolveNode(target)) {
                    is ResolvedNode.Local -> {
                        val file = resolved.file
                        if (!file.exists()) continue
                        val targetSize = calculateLocalTargetSize(file)
                        var targetBytes = 0L
                        com.Hrshd1eux.filemanager.core.trash.shredder.FileShredder.shred(
                            file = file,
                            dispatcher = ioDispatcher,
                            onBytesProcessed = { chunk ->
                                targetBytes += chunk
                                val currentTotal = bytesProcessed + targetBytes.coerceAtMost(targetSize)
                                emitProgress(onProgress, currentTotal, totalBytes, filesProcessed, totalFiles, target.name)
                            }
                        ).getOrThrow()
                        notifyMediaScanner(file.absolutePath)
                        filesProcessed++
                        bytesProcessed += targetSize
                    }
                    is ResolvedNode.Remote -> {
                        val remoteRes = if (target.isDirectory) {
                            resolved.operator.deleteRecursive(target)
                        } else {
                            resolved.operator.delete(target)
                        }
                        if (remoteRes.isFailure) {
                            throw remoteRes.exceptionOrNull() ?: IOException("Failed to delete remote item: ${target.path}")
                        }
                        filesProcessed++
                        bytesProcessed += target.size
                    }
                }

                emitProgress(onProgress, bytesProcessed, totalBytes, filesProcessed, totalFiles, target.name)
            }

            OperationResult.Success(
                filesProcessed = filesProcessed,
                bytesProcessed = bytesProcessed
            )
        }
    }

    private fun extractSafUri(node: StorageNode): String? {
        val candidate = node.uriString ?: node.path
        return candidate.takeIf { it.startsWith("content://", ignoreCase = true) }
    }

    private fun isSameOrDescendant(sourceDir: File, destinationDir: File): Boolean {
        val srcCanon = runCatching { sourceDir.canonicalPath }.getOrDefault(sourceDir.absolutePath)
        val destCanon = runCatching { destinationDir.canonicalPath }.getOrDefault(destinationDir.absolutePath)
        return destCanon == srcCanon || destCanon.startsWith(srcCanon + File.separator)
    }

    private fun calculateLocalTargetSize(file: File): Long {
        if (Files.isSymbolicLink(file.toPath())) return 0L
        return if (file.isDirectory) {
            file.walkTopDown()
                .onEnter { dir -> !Files.isSymbolicLink(dir.toPath()) }
                .onFail { _, _ -> }
                .sumOf { if (it.isFile && !Files.isSymbolicLink(it.toPath())) it.length() else 0L }
        } else {
            file.length()
        }
    }

    private fun notifyMediaScanner(path: String) {
        runCatching {
            ArcaApplication.instance?.let { ctx ->
                MediaScannerConnection.scanFile(ctx, arrayOf(path), null, null)
            }
        }
    }

    /**
     * Renames a file or directory within its parent directory.
     */
    suspend fun rename(
        target: StorageNode,
        newName: String
    ): Result<StorageNode> = withContext(ioDispatcher) {
        runCatching {
            val sanitized = newName.trim()
            if (sanitized.isEmpty() || sanitized.contains("/") || sanitized.contains("\\")) {
                throw IllegalArgumentException("Invalid file name: $newName")
            }

            val resolved = resolveNode(target)
            when (resolved) {
                is ResolvedNode.Local -> {
                    val targetFile = resolved.file
                    if (!targetFile.exists()) {
                        throw IOException("Target file does not exist: ${target.path}")
                    }
                    val destinationFile = File(targetFile.parentFile, sanitized)
                    if (destinationFile.exists()) {
                        throw IOException("A file or directory with name '$sanitized' already exists.")
                    }
                    val renamed = targetFile.renameTo(destinationFile)
                    if (!renamed) {
                        throw IOException("Failed to rename '${target.name}' to '$sanitized'")
                    }
                    destinationFile.toStorageNode()
                }
                is ResolvedNode.Remote -> {
                    resolved.operator.rename(target, sanitized).getOrThrow()
                }
            }
        }
    }

    /**
     * Creates a new directory inside the parent directory.
     */
    suspend fun createDirectory(
        parentDir: StorageNode,
        dirName: String
    ): Result<StorageNode> = withContext(ioDispatcher) {
        runCatching {
            val sanitized = dirName.trim()
            if (sanitized.isEmpty() || sanitized.contains("/") || sanitized.contains("\\")) {
                throw IllegalArgumentException("Invalid directory name: $dirName")
            }

            val resolved = resolveNode(parentDir)
            when (resolved) {
                is ResolvedNode.Local -> {
                    val parentFile = resolved.file
                    if (!parentFile.exists() || !parentFile.isDirectory) {
                        throw IOException("Parent is not a valid directory: ${parentDir.path}")
                    }
                    val newDir = File(parentFile, sanitized)
                    if (newDir.exists()) {
                        throw IOException("Directory '$sanitized' already exists.")
                    }
                    val created = newDir.mkdir()
                    if (!created) {
                        throw IOException("Failed to create directory: $sanitized")
                    }
                    newDir.toStorageNode()
                }
                is ResolvedNode.Remote -> {
                    resolved.operator.createDirectory(parentDir, sanitized).getOrThrow()
                }
            }
        }
    }

    /**
     * Creates a new empty file inside the parent directory.
     */
    suspend fun createFile(
        parentDir: StorageNode,
        fileName: String
    ): Result<StorageNode> = withContext(ioDispatcher) {
        runCatching {
            val sanitized = fileName.trim()
            if (sanitized.isEmpty() || sanitized.contains("/") || sanitized.contains("\\")) {
                throw IllegalArgumentException("Invalid file name: $fileName")
            }

            val resolved = resolveNode(parentDir)
            when (resolved) {
                is ResolvedNode.Local -> {
                    val parentFile = resolved.file
                    if (!parentFile.exists() || !parentFile.isDirectory) {
                        throw IOException("Parent is not a valid directory: ${parentDir.path}")
                    }
                    val newFile = File(parentFile, sanitized)
                    if (newFile.exists()) {
                        throw IOException("File '$sanitized' already exists.")
                    }
                    val created = newFile.createNewFile()
                    if (!created) {
                        throw IOException("Failed to create file: $sanitized")
                    }
                    newFile.toStorageNode()
                }
                is ResolvedNode.Remote -> {
                    resolved.operator.createFile(parentDir, sanitized).getOrThrow()
                }
            }
        }
    }

    // --- Private Helper Functions ---

    private fun resolveNode(node: StorageNode): ResolvedNode {
        val op = getOperator()
        if (op != null && op.canHandle(node)) {
            return ResolvedNode.Remote(op, node)
        }
        val uri = node.uriString ?: node.id
        val scheme = uri.substringBefore("://", "").lowercase()
        if (scheme in REMOTE_SCHEMES) {
            val validOp = op ?: throw IOException("Remote storage operation requested for '$uri' but no RemoteStorageOperator is registered.")
            return ResolvedNode.Remote(validOp, node)
        }
        return ResolvedNode.Local(File(node.path), node)
    }

    private suspend fun validateDestinationDirectory(destination: ResolvedNode) {
        when (destination) {
            is ResolvedNode.Local -> {
                if (!destination.file.exists() || !destination.file.isDirectory) {
                    throw IOException("Destination is not a valid directory: ${destination.file.absolutePath}")
                }
            }
            is ResolvedNode.Remote -> {
                val exists = destination.operator.exists(destination.node)
                if (!exists) {
                    throw IOException("Remote destination directory does not exist: ${destination.node.path}")
                }
            }
        }
    }

    private suspend fun copyLocalSingleFile(
        source: File,
        destination: File,
        conflictResolution: ConflictResolution,
        verifyIntegrity: Boolean = false,
        onChunkCopied: (chunk: Int) -> Unit
    ) {
        val destExists = destination.exists()
        val targetFile = if (destExists && conflictResolution == ConflictResolution.OVERWRITE) {
            val parent = destination.parentFile ?: File(".")
            File(parent, ".${destination.name}.arca_tmp_${UUID.randomUUID()}")
        } else {
            destination
        }

        try {
            FileInputStream(source).use { inStream ->
                FileOutputStream(targetFile).use { outStream ->
                    StreamCopier.copyStream(
                        source = inStream,
                        destination = outStream,
                        onBytesCopied = onChunkCopied
                    )
                }
            }

            if (verifyIntegrity) {
                FileVerifier.verifyFilePair(source, targetFile, ioDispatcher)
            }

            if (targetFile != destination) {
                // Atomic replace: rename temp to destination
                if (!targetFile.renameTo(destination)) {
                    destination.delete()
                    if (!targetFile.renameTo(destination)) {
                        throw IOException("Failed to replace destination file: ${destination.absolutePath}")
                    }
                }
            }
        } catch (t: Throwable) {
            if (targetFile != destination && targetFile.exists()) {
                targetFile.delete()
            } else if (targetFile == destination && !destExists && destination.exists()) {
                // If it was a new file that failed halfway, clean up incomplete stub
                destination.delete()
            }
            throw t
        }
    }

    private suspend fun copyLocalToRemoteSingleFile(
        srcFile: File,
        destOperator: RemoteStorageOperator,
        destNode: StorageNode,
        onChunkCopied: (chunk: Int) -> Unit
    ) {
        FileInputStream(srcFile).use { inStream ->
            val outStreamResult = destOperator.openOutputStream(destNode, append = false)
            val outStream = outStreamResult.getOrThrow()
            try {
                outStream.use { out ->
                    StreamCopier.copyStream(
                        source = inStream,
                        destination = out,
                        onBytesCopied = onChunkCopied
                    )
                }
            } catch (t: Throwable) {
                try {
                    destOperator.delete(destNode)
                } catch (_: Exception) {}
                throw t
            }
        }
    }

    private suspend fun copyRemoteToLocalSingleFile(
        srcOperator: RemoteStorageOperator,
        srcNode: StorageNode,
        destFile: File,
        onChunkCopied: (chunk: Int) -> Unit
    ) {
        val destExists = destFile.exists()
        val targetFile = if (destExists) {
            val parent = destFile.parentFile ?: File(".")
            File(parent, ".${destFile.name}.arca_tmp_${UUID.randomUUID()}")
        } else {
            destFile
        }

        try {
            val inStreamResult = srcOperator.openInputStream(srcNode)
            val inStream = inStreamResult.getOrThrow()
            inStream.use { input ->
                FileOutputStream(targetFile).use { output ->
                    StreamCopier.copyStream(
                        source = input,
                        destination = output,
                        onBytesCopied = onChunkCopied
                    )
                }
            }

            if (targetFile != destFile) {
                if (!targetFile.renameTo(destFile)) {
                    destFile.delete()
                    if (!targetFile.renameTo(destFile)) {
                        throw IOException("Failed to replace destination file: ${destFile.absolutePath}")
                    }
                }
            }
        } catch (t: Throwable) {
            if (targetFile != destFile && targetFile.exists()) {
                targetFile.delete()
            } else if (targetFile == destFile && !destExists && destFile.exists()) {
                destFile.delete()
            }
            throw t
        }
    }

    private suspend fun copyRemoteToRemoteSingleFile(
        srcOperator: RemoteStorageOperator,
        srcNode: StorageNode,
        destOperator: RemoteStorageOperator,
        destNode: StorageNode,
        onChunkCopied: (chunk: Int) -> Unit
    ) {
        val inStream = srcOperator.openInputStream(srcNode).getOrThrow()
        inStream.use { input ->
            val outStream = destOperator.openOutputStream(destNode, append = false).getOrThrow()
            try {
                outStream.use { output ->
                    StreamCopier.copyStream(
                        source = input,
                        destination = output,
                        onBytesCopied = onChunkCopied
                    )
                }
            } catch (t: Throwable) {
                try {
                    destOperator.delete(destNode)
                } catch (_: Exception) {}
                throw t
            }
        }
    }

    private fun resolveLocalTargetFile(
        parentDir: File,
        desiredName: String,
        conflictResolution: ConflictResolution
    ): File? {
        val initialFile = File(parentDir, desiredName)
        if (!initialFile.exists()) return initialFile

        return when (conflictResolution) {
            ConflictResolution.SKIP -> null
            ConflictResolution.CANCEL -> null
            ConflictResolution.OVERWRITE -> initialFile
            ConflictResolution.RENAME_AUTO -> ConflictHelper.getNonConflictingDestination(parentDir, desiredName)
        }
    }

    private fun resolveLocalTargetDirectory(
        parentDir: File,
        desiredName: String,
        conflictResolution: ConflictResolution
    ): File? {
        val initialDir = File(parentDir, desiredName)
        if (!initialDir.exists()) return initialDir

        return when (conflictResolution) {
            ConflictResolution.SKIP -> null
            ConflictResolution.CANCEL -> null
            ConflictResolution.OVERWRITE -> initialDir
            ConflictResolution.RENAME_AUTO -> ConflictHelper.getNonConflictingDestination(parentDir, desiredName)
        }
    }

    private suspend fun resolveRemoteTargetNode(
        operator: RemoteStorageOperator,
        parentDir: StorageNode,
        desiredName: String,
        conflictResolution: ConflictResolution
    ): StorageNode? {
        val initialNode = operator.resolveChild(parentDir, desiredName)
        val exists = operator.exists(initialNode)
        if (!exists) {
            return initialNode
        }

        return when (conflictResolution) {
            ConflictResolution.SKIP -> null
            ConflictResolution.CANCEL -> null
            ConflictResolution.OVERWRITE -> initialNode
            ConflictResolution.RENAME_AUTO -> {
                val baseName = if (desiredName.contains('.')) desiredName.substringBeforeLast('.') else desiredName
                val ext = if (desiredName.contains('.')) ".${desiredName.substringAfterLast('.')}" else ""
                var counter = 1
                var candidate = initialNode
                while (operator.exists(candidate)) {
                    val candidateName = "$baseName ($counter)$ext"
                    candidate = operator.resolveChild(parentDir, candidateName)
                    counter++
                }
                candidate
            }
        }
    }

    private fun emitProgress(
        onProgress: ((OperationProgress) -> Unit)?,
        bytesProcessed: Long,
        totalBytes: Long,
        filesProcessed: Int,
        totalFiles: Int,
        currentFileName: String
    ) {
        onProgress?.invoke(
            OperationProgress(
                bytesProcessed = bytesProcessed,
                totalBytes = totalBytes,
                filesProcessed = filesProcessed,
                totalFiles = totalFiles,
                currentFileName = currentFileName
            )
        )
    }
}
