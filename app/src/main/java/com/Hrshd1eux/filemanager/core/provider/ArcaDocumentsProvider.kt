package com.Hrshd1eux.filemanager.core.provider

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Point
import android.os.Build
import android.os.CancellationSignal
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import androidx.core.content.ContextCompat
import com.Hrshd1eux.filemanager.R
import com.Hrshd1eux.filemanager.core.intent.FilePickerSupport
import com.Hrshd1eux.filemanager.core.recents.repository.RecentsRepository
import com.Hrshd1eux.filemanager.core.storage.model.MimeTypeResolver
import com.Hrshd1eux.filemanager.core.storage.util.FileTypeResolver
import com.Hrshd1eux.filemanager.core.storage.util.SafeFileWalker
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException

/**
 * Android Storage Access Framework (SAF) DocumentsProvider exposing ARCA's local
 * and external volumes inside the system "Files" drawer for ACTION_OPEN_DOCUMENT callers.
 */
class ArcaDocumentsProvider : DocumentsProvider() {

    companion object {
        private val DEFAULT_ROOT_PROJECTION = arrayOf(
            Root.COLUMN_ROOT_ID,
            Root.COLUMN_MIME_TYPES,
            Root.COLUMN_FLAGS,
            Root.COLUMN_ICON,
            Root.COLUMN_TITLE,
            Root.COLUMN_SUMMARY,
            Root.COLUMN_DOCUMENT_ID,
            Root.COLUMN_AVAILABLE_BYTES
        )

        private val DEFAULT_DOCUMENT_PROJECTION = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_LAST_MODIFIED,
            Document.COLUMN_FLAGS,
            Document.COLUMN_SIZE
        )

        private const val PRIMARY_ROOT_ID = "arca_primary"
        private const val MAX_SEARCH_RESULTS = 60
    }

    private data class VolumeRoot(
        val rootId: String,
        val title: String,
        val rootDir: File
    )

    override fun onCreate(): Boolean = true

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val result = MatrixCursor(projection ?: DEFAULT_ROOT_PROJECTION)
        val ctx = context ?: return result
        val roots = discoverRoots(ctx)

        for (root in roots) {
            val available = runCatching { StatFs(root.rootDir.absolutePath).availableBytes }.getOrDefault(0L)
            result.newRow().apply {
                add(Root.COLUMN_ROOT_ID, root.rootId)
                add(Root.COLUMN_DOCUMENT_ID, encodeDocId(root.rootId, root.rootDir, root.rootDir))
                add(Root.COLUMN_TITLE, "${ctx.getString(R.string.picker_app_label)} • ${root.title}")
                add(Root.COLUMN_SUMMARY, root.rootDir.absolutePath)
                add(Root.COLUMN_FLAGS, Root.FLAG_LOCAL_ONLY or Root.FLAG_SUPPORTS_RECENTS or Root.FLAG_SUPPORTS_SEARCH or Root.FLAG_SUPPORTS_IS_CHILD)
                add(Root.COLUMN_MIME_TYPES, "*/*")
                add(Root.COLUMN_AVAILABLE_BYTES, available)
                add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
            }
        }
        return result
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val result = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        val (root, file) = resolveDocument(documentId)
        includeFile(result, root, file)
        return result
    }

    override fun queryChildDocuments(
        parentDocumentId: String,
        projection: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        val result = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        val (root, parentDir) = resolveDocument(parentDocumentId)
        val children = parentDir.listFiles() ?: return result

        val visibleChildren = children
            .filter { !FilePickerSupport.isPickerRestrictedPath(it) && it.canRead() }
            .sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() })

        for (child in visibleChildren) {
            includeFile(result, root, child)
        }
        return result
    }

    override fun queryRecentDocuments(rootId: String, projection: Array<out String>?): Cursor {
        val result = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        val ctx = context ?: return result
        val root = discoverRoots(ctx).firstOrNull { it.rootId == rootId } ?: return result
        val rootCanonical = root.rootDir.canonicalPath

        val recentFiles = RecentsRepository.getInstance(ctx).recents.value
            .asSequence()
            .filter { !it.isDirectory }
            .map { File(it.path) }
            .filter { file ->
                file.exists() &&
                    file.isFile &&
                    !FilePickerSupport.isPickerRestrictedPath(file) &&
                    runCatching { file.canonicalPath.startsWith(rootCanonical) }.getOrDefault(false)
            }
            .take(40)
            .toList()

        for (file in recentFiles) {
            includeFile(result, root, file)
        }
        return result
    }

    override fun querySearchDocuments(
        rootId: String,
        query: String,
        projection: Array<out String>?
    ): Cursor {
        val result = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        val ctx = context ?: return result
        val root = discoverRoots(ctx).firstOrNull { it.rootId == rootId } ?: return result
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return result

        var matched = 0
        SafeFileWalker.walkSafe(root.rootDir, includeHidden = false, maxDepth = 6).forEach { file ->
            if (matched >= MAX_SEARCH_RESULTS) return result
            if (!FilePickerSupport.isPickerRestrictedPath(file) && file.name.lowercase().contains(needle)) {
                includeFile(result, root, file)
                matched++
            }
        }
        return result
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean {
        val (parentRoot, parentFile) = runCatching { resolveDocument(parentDocumentId) }.getOrNull() ?: return false
        val (childRoot, childFile) = runCatching { resolveDocument(documentId) }.getOrNull() ?: return false
        if (parentRoot.rootId != childRoot.rootId) return false
        val pPath = runCatching { parentFile.canonicalPath }.getOrNull() ?: return false
        val cPath = runCatching { childFile.canonicalPath }.getOrNull() ?: return false
        return cPath == pPath || cPath.startsWith("$pPath/")
    }

    override fun openDocument(
        documentId: String,
        mode: String,
        signal: CancellationSignal?
    ): ParcelFileDescriptor {
        if (mode != "r") {
            throw SecurityException("ARCA DocumentsProvider supports read-only access")
        }
        val (_, file) = resolveDocument(documentId)
        if (!file.exists() || !file.isFile) {
            throw FileNotFoundException("Document does not exist: $documentId")
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun openDocumentThumbnail(
        documentId: String,
        sizeHint: Point?,
        signal: CancellationSignal?
    ): AssetFileDescriptor {
        val (_, file) = resolveDocument(documentId)
        val targetWidth = (sizeHint?.x ?: 256).coerceIn(64, 512)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return AssetFileDescriptor(openDocument(documentId, "r", signal), 0, AssetFileDescriptor.UNKNOWN_LENGTH)
        }

        var sampleSize = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sampleSize > targetWidth * 2) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val bitmap = BitmapFactory.decodeFile(file.absolutePath, opts)
            ?: return AssetFileDescriptor(openDocument(documentId, "r", signal), 0, AssetFileDescriptor.UNKNOWN_LENGTH)

        val baos = ByteArrayOutputStream()
        try {
            bitmap.compress(Bitmap.CompressFormat.JPEG, 82, baos)
        } finally {
            bitmap.recycle()
        }
        val jpegBytes = baos.toByteArray()
        val pipe = ParcelFileDescriptor.createReliablePipe()
        Thread {
            runCatching {
                ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]).use { out ->
                    out.write(jpegBytes)
                }
            }
        }.start()
        return AssetFileDescriptor(pipe[0], 0, jpegBytes.size.toLong())
    }

    private fun discoverRoots(ctx: Context): List<VolumeRoot> {
        val roots = mutableListOf<VolumeRoot>()
        val seen = mutableSetOf<String>()

        val primary = Environment.getExternalStorageDirectory()
        if (primary != null && primary.exists() && primary.canRead()) {
            val canonical = primary.canonicalPath
            seen.add(canonical)
            roots.add(VolumeRoot(PRIMARY_ROOT_ID, "Internal Storage", primary))
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val sm = ctx.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
            sm?.storageVolumes?.forEach { vol ->
                if (vol.isPrimary) return@forEach
                val dir = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    vol.directory
                } else {
                    val uuid = vol.uuid
                    if (uuid != null) File("/storage/$uuid") else null
                }
                if (dir != null && dir.exists() && dir.canRead()) {
                    val canonical = dir.canonicalPath
                    if (seen.add(canonical)) {
                        val title = runCatching { vol.getDescription(ctx) }.getOrNull()
                            ?.takeIf { it.isNotBlank() } ?: "SD Card"
                        val id = "arca_${(vol.uuid ?: dir.name).replace(Regex("[^A-Za-z0-9_-]"), "_")}"
                        roots.add(VolumeRoot(id, title, dir))
                    }
                }
            }
        }

        ContextCompat.getExternalFilesDirs(ctx, null).forEach { appDir ->
            val abs = appDir?.absolutePath ?: return@forEach
            if (abs.contains("/Android/data/")) {
                val rootFile = File(abs.substringBefore("/Android/data/"))
                if (rootFile.exists() && rootFile.canRead()) {
                    val canonical = rootFile.canonicalPath
                    if (seen.add(canonical)) {
                        roots.add(VolumeRoot("arca_${rootFile.name.replace(Regex("[^A-Za-z0-9_-]"), "_")}", "SD Card", rootFile))
                    }
                }
            }
        }
        return roots
    }

    private fun encodeDocId(rootId: String, rootDir: File, file: File): String {
        val rootPath = rootDir.canonicalPath
        val filePath = file.canonicalPath
        val rel = if (filePath == rootPath) "" else filePath.removePrefix(rootPath).trimStart('/')
        return if (rel.isEmpty()) rootId else "$rootId:$rel"
    }

    private fun resolveDocument(documentId: String): Pair<VolumeRoot, File> {
        val ctx = context ?: throw FileNotFoundException("Provider context unavailable")
        val sep = documentId.indexOf(':')
        val rootId = if (sep >= 0) documentId.substring(0, sep) else documentId
        val relPath = if (sep >= 0) documentId.substring(sep + 1) else ""

        val root = discoverRoots(ctx).firstOrNull { it.rootId == rootId }
            ?: throw FileNotFoundException("Unknown storage root: $rootId")

        val resolved = if (relPath.isEmpty()) root.rootDir else File(root.rootDir, relPath)
        val rootCanonical = root.rootDir.canonicalPath
        val targetCanonical = resolved.canonicalPath
        if (targetCanonical != rootCanonical && !targetCanonical.startsWith("$rootCanonical/")) {
            throw SecurityException("Path traversal denied")
        }
        if (!resolved.exists() || FilePickerSupport.isPickerRestrictedPath(resolved)) {
            throw FileNotFoundException("File not found: $documentId")
        }
        return root to resolved
    }

    private fun includeFile(result: MatrixCursor, root: VolumeRoot, file: File) {
        val isDir = file.isDirectory
        val mime = if (isDir) {
            Document.MIME_TYPE_DIR
        } else {
            val ext = file.extension.lowercase()
            MimeTypeResolver.getMimeType(ext).takeUnless { it == "application/octet-stream" }
                ?: FileTypeResolver.resolveMimeType(file.name)
        }
        var flags = 0
        if (!isDir && mime.startsWith("image/")) {
            flags = flags or Document.FLAG_SUPPORTS_THUMBNAIL
        }

        val docId = encodeDocId(root.rootId, root.rootDir, file)
        val displayName = if (file.canonicalPath == root.rootDir.canonicalPath) root.title else file.name
        result.newRow().apply {
            add(Document.COLUMN_DOCUMENT_ID, docId)
            add(Document.COLUMN_DISPLAY_NAME, displayName)
            add(Document.COLUMN_SIZE, if (isDir) null else file.length())
            add(Document.COLUMN_MIME_TYPE, mime)
            add(Document.COLUMN_LAST_MODIFIED, file.lastModified())
            add(Document.COLUMN_FLAGS, flags)
        }
    }
}
