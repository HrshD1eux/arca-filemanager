package com.Hrshd1eux.filemanager.core.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import com.Hrshd1eux.filemanager.core.network.repository.NetworkConnectionRepository
import com.Hrshd1eux.filemanager.feature.archive.ArchiveViewerViewModel
import com.Hrshd1eux.filemanager.feature.backup.BackupViewModel
import com.Hrshd1eux.filemanager.feature.browser.FileBrowserViewModel
import com.Hrshd1eux.filemanager.feature.category.CategoryViewModel
import com.Hrshd1eux.filemanager.feature.cleaner.apps.InstalledAppsViewModel
import com.Hrshd1eux.filemanager.feature.cleaner.duplicates.DuplicateFinderViewModel
import com.Hrshd1eux.filemanager.feature.cleaner.largefiles.LargeFilesViewModel
import com.Hrshd1eux.filemanager.feature.cleaner.storage.StorageAnalyzer2ViewModel
import com.Hrshd1eux.filemanager.feature.drop.ArcaDropViewModel
import com.Hrshd1eux.filemanager.feature.ftp.FtpServerViewModel
import com.Hrshd1eux.filemanager.feature.home.HomeViewModel
import com.Hrshd1eux.filemanager.feature.network.browser.NetworkFileBrowserViewModel
import com.Hrshd1eux.filemanager.feature.network.diagnostics.NetworkPrivacyDiagnosticsViewModel
import com.Hrshd1eux.filemanager.feature.search.FileSearchViewModel
import com.Hrshd1eux.filemanager.feature.security.SecurityCenterViewModel
import com.Hrshd1eux.filemanager.feature.settings.SettingsViewModel
import com.Hrshd1eux.filemanager.feature.trash.TrashViewModel
import com.Hrshd1eux.filemanager.feature.vault.VaultViewModel
import com.Hrshd1eux.filemanager.feature.viewer.image.ImageViewerViewModel
import com.Hrshd1eux.filemanager.feature.viewer.unified.UnifiedPreviewViewModel
import com.Hrshd1eux.filemanager.feature.viewer.video.VideoViewerViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Exhaustive ViewModel constructor audit covering ALL 21 ViewModels (previously missed
 * ArcaDropViewModel, FtpServerViewModel, and NetworkFileBrowserViewModel) AND guarding
 * against any future ViewModel being added without verification.
 */
class ViewModelReflectionInstantiationTest {

    private val androidViewModels = listOf(
        HomeViewModel::class.java,
        BackupViewModel::class.java,
        InstalledAppsViewModel::class.java,
        VaultViewModel::class.java,
        TrashViewModel::class.java,
        FtpServerViewModel::class.java
    )

    private val standardNoArgViewModels = listOf(
        FileBrowserViewModel::class.java,
        CategoryViewModel::class.java,
        ArchiveViewerViewModel::class.java,
        DuplicateFinderViewModel::class.java,
        LargeFilesViewModel::class.java,
        StorageAnalyzer2ViewModel::class.java,
        FileSearchViewModel::class.java,
        SecurityCenterViewModel::class.java,
        SettingsViewModel::class.java,
        NetworkPrivacyDiagnosticsViewModel::class.java,
        ImageViewerViewModel::class.java,
        UnifiedPreviewViewModel::class.java,
        VideoViewerViewModel::class.java,
        ArcaDropViewModel::class.java
    )

    private val customFactoryViewModels = listOf(
        NetworkFileBrowserViewModel::class.java
    )

    @Test
    fun allFeatureViewModelsOnDisk_areRegisteredInThisAudit() {
        val featureDir = listOf(
            File("app/src/main/java/com/Hrshd1eux/filemanager/feature"),
            File("src/main/java/com/Hrshd1eux/filemanager/feature")
        ).firstOrNull { it.exists() } ?: error("Cannot locate feature directory")

        val diskNames = featureDir.walkTopDown()
            .filter { it.isFile && it.name.endsWith("ViewModel.kt") }
            .map { it.nameWithoutExtension }
            .toSet()

        val registeredNames = (androidViewModels + standardNoArgViewModels + customFactoryViewModels)
            .map { it.simpleName }
            .toSet()

        assertEquals(
            "Mismatch between ViewModels on disk and registered ViewModels! " +
                "Missing=${diskNames - registeredNames}, Extra=${registeredNames - diskNames}",
            diskNames,
            registeredNames
        )
    }

    @Test
    fun androidViewModels_haveSingleApplicationConstructor() {
        for (clazz in androidViewModels) {
            assertTrue("${clazz.name} must extend AndroidViewModel", AndroidViewModel::class.java.isAssignableFrom(clazz))
            val ctor = runCatching { clazz.getConstructor(Application::class.java) }.getOrNull()
            assertNotNull("${clazz.name} MUST expose public (Application) constructor", ctor)
        }
    }

    @Test
    fun standardViewModels_haveNoArgConstructor() {
        for (clazz in standardNoArgViewModels) {
            assertTrue("${clazz.name} must extend ViewModel", ViewModel::class.java.isAssignableFrom(clazz))
            val ctor = runCatching { clazz.getConstructor() }.getOrNull()
            assertNotNull("${clazz.name} MUST expose public no-arg constructor", ctor)
        }
    }

    @Test
    fun customFactoryViewModels_exposeExplicitFactorySignature() {
        val ctor = NetworkFileBrowserViewModel::class.java.constructors.firstOrNull { c ->
            c.parameterTypes.size >= 2 &&
                c.parameterTypes[0] == String::class.java &&
                c.parameterTypes[1] == NetworkConnectionRepository::class.java
        }
        assertNotNull("NetworkFileBrowserViewModel must accept (connectionId: String, repository: NetworkConnectionRepository, ...)", ctor)
    }
}
