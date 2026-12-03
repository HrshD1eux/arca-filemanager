package com.Hrshd1eux.filemanager.core.intent

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.Hrshd1eux.filemanager.core.storage.model.MimeTypeResolver
import com.Hrshd1eux.filemanager.core.storage.util.FileTypeResolver
import com.Hrshd1eux.filemanager.core.storage.util.PathJumpResolver
import com.Hrshd1eux.filemanager.core.trash.util.TrashFilter
import java.io.File

/**
 * Pure Kotlin + Android URI helpers shared by FilePickerActivity and ArcaDocumentsProvider.
 */
object FilePickerSupport {

    fun parseAcceptedMimeTypes(primaryType: String?, extraMimeTypes: Array<String>?): List<String> {
        val raw = mutableListOf<String>()
        if (extraMimeTypes != null) {
            for (item in extraMimeTypes) {
                val clean = item.trim().lowercase()
                if (clean.isNotEmpty() && clean !in raw) {
                    raw.add(clean)
                }
            }
        }
        val primaryClean = primaryType?.trim()?.lowercase()
        if (!primaryClean.isNullOrEmpty() && primaryClean !in raw) {
            if (raw.isEmpty() || primaryClean != "*/*") {
                raw.add(primaryClean)
            }
        }
        return if (raw.isEmpty()) listOf("*/*") else raw
    }

    fun matchesMimeFilter(
        fileName: String,
        resolvedMime: String?,
        acceptedTypes: List<String>
    ): Boolean {
        if (acceptedTypes.isEmpty()) return true
        if (acceptedTypes.any { it == "*/*" || it == "*" }) return true

        val ext = fileName.substringAfterLast('.', "").lowercase()
        val effectiveMime = resolvedMime
            ?.trim()
            ?.lowercase()
            ?.takeIf { it.isNotEmpty() && it != "*/*" && it != "application/octet-stream" }
            ?: MimeTypeResolver.getMimeType(ext).takeUnless { it == "application/octet-stream" }
            ?: FileTypeResolver.resolveMimeType(fileName).lowercase()

        for (pattern in acceptedTypes) {
            val cleanPattern = pattern.trim().lowercase()
            if (cleanPattern == effectiveMime) return true
            if (cleanPattern.endsWith("/*")) {
                val prefix = cleanPattern.removeSuffix("*")
                if (effectiveMime.startsWith(prefix)) return true
            }
            if (cleanPattern == "text/*" && ext in setOf("txt", "md", "log", "csv", "json", "xml", "html", "htm", "kt", "java", "py", "js", "ts")) {
                return true
            }
            if (cleanPattern == "application/vnd.android.package-archive" && ext in setOf("apk", "apks", "xapk", "apkm")) {
                return true
            }
        }
        return false
    }

    fun resolvePickedFileUri(context: Context, file: File): Uri? {
        if (!file.exists() || !file.isFile) return null
        val authority = "${context.packageName}.fileprovider"
        return runCatching { FileProvider.getUriForFile(context, authority, file) }.getOrNull()
    }

    fun buildPickerResultIntent(uris: List<Uri>, allowMultiple: Boolean): Intent? {
        if (uris.isEmpty()) return null
        val result = Intent().apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        if (uris.size == 1) {
            result.data = uris.first()
            if (allowMultiple) {
                result.clipData = ClipData.newRawUri(null, uris.first())
            }
        } else {
            val clip = ClipData.newRawUri(null, uris.first())
            for (i in 1 until uris.size) {
                clip.addItem(ClipData.Item(uris[i]))
            }
            result.clipData = clip
            result.data = uris.first()
        }
        return result
    }

    fun isPickerRestrictedPath(file: File): Boolean {
        val path = file.absolutePath
        if (PathJumpResolver.isProtectedVaultPath(path)) return true
        val normalized = path.replace('\\', '/')
        if (normalized.contains("/.arca_vault", ignoreCase = true) || file.name.equals(".arca_vault", ignoreCase = true)) {
            return true
        }
        if (TrashFilter.isTrashed(file)) return true
        return false
    }
}
