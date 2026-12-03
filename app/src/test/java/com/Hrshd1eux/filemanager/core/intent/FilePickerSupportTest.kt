package com.Hrshd1eux.filemanager.core.intent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FilePickerSupportTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun parseAcceptedMimeTypes_combinesPrimaryAndExtraTypes() {
        assertEquals(listOf("*/*"), FilePickerSupport.parseAcceptedMimeTypes(null, null))
        assertEquals(
            listOf("image/*", "application/pdf"),
            FilePickerSupport.parseAcceptedMimeTypes("*/*", arrayOf("IMAGE/*", " application/pdf "))
        )
        assertEquals(
            listOf("video/mp4"),
            FilePickerSupport.parseAcceptedMimeTypes("video/mp4", null)
        )
    }

    @Test
    fun matchesMimeFilter_handlesExactWildcardAndExtensionMappings() {
        assertTrue(FilePickerSupport.matchesMimeFilter("notes.txt", null, listOf("*/*")))
        assertTrue(FilePickerSupport.matchesMimeFilter("photo.jpg", null, listOf("image/*")))
        assertFalse(FilePickerSupport.matchesMimeFilter("song.mp3", null, listOf("image/*")))
        assertTrue(FilePickerSupport.matchesMimeFilter("report.pdf", null, listOf("image/*", "application/pdf")))
        assertTrue(FilePickerSupport.matchesMimeFilter("readme.md", null, listOf("text/*")))
        assertTrue(FilePickerSupport.matchesMimeFilter("app.apk", null, listOf("application/vnd.android.package-archive")))
    }

    @Test
    fun isPickerRestrictedPath_blocksVaultAndTrashDirectories() {
        val vaultDir = tempFolder.newFolder("Vault")
        val vaultFile = File(vaultDir, "secret.enc").apply { writeText("x") }
        assertTrue(FilePickerSupport.isPickerRestrictedPath(vaultFile))

        val arcaVaultDir = tempFolder.newFolder(".arca_vault")
        val arcaVaultFile = File(arcaVaultDir, "hidden.dat").apply { writeText("x") }
        assertTrue(FilePickerSupport.isPickerRestrictedPath(arcaVaultFile))

        val trashDir = tempFolder.newFolder(".arca_trash")
        val trashedFile = File(trashDir, "deleted.jpg").apply { writeText("x") }
        assertTrue(FilePickerSupport.isPickerRestrictedPath(trashedFile))

        val downloadsDir = tempFolder.newFolder("Download")
        val normalFile = File(downloadsDir, "invoice.pdf").apply { writeText("x") }
        assertFalse(FilePickerSupport.isPickerRestrictedPath(normalFile))
    }
}
