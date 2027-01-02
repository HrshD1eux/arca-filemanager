package com.Hrshd1eux.filemanager.integration.flows

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.Hrshd1eux.filemanager.core.archive.model.ArchiveFormatOption
import com.Hrshd1eux.filemanager.core.archive.model.CompressionLevelPreset
import com.Hrshd1eux.filemanager.core.archive.preferences.ArchivePreferencesRepository
import com.Hrshd1eux.filemanager.core.backup.engine.BackupEngine
import com.Hrshd1eux.filemanager.core.backup.model.BackupMode
import com.Hrshd1eux.filemanager.core.backup.model.BackupProfile
import com.Hrshd1eux.filemanager.core.backup.model.BackupStatus
import com.Hrshd1eux.filemanager.core.backup.model.MirrorDeletionNotConfirmedException
import com.Hrshd1eux.filemanager.core.backup.repository.BackupProfileRepository
import com.Hrshd1eux.filemanager.core.display.model.SortDirection
import com.Hrshd1eux.filemanager.core.display.model.SortField
import com.Hrshd1eux.filemanager.core.display.model.SortOrder
import com.Hrshd1eux.filemanager.core.display.model.ViewMode
import com.Hrshd1eux.filemanager.core.display.preferences.DisplayPreferencesRepository
import com.Hrshd1eux.filemanager.core.favorites.repository.FavoritesRepository
import com.Hrshd1eux.filemanager.core.recents.repository.RecentsRepository
import com.Hrshd1eux.filemanager.core.settings.model.ThemeMode
import com.Hrshd1eux.filemanager.core.settings.preferences.AppSettingsRepository
import com.Hrshd1eux.filemanager.core.storage.model.StorageNode
import com.Hrshd1eux.filemanager.core.storage.preferences.StorageShortcutsRepository
import com.Hrshd1eux.filemanager.testing.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Tier 1/2 interconnected persistence & backup flow:
 * Round-trip persistence across fresh repository instances on Robolectric,
 * corrupt prefs JSON/enum recovery, archive-format invariants,
 * recents LRU cap enforcement, and BackupEngine incremental & mirror preview/execute.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsLocaleRecentsAndBackupFlowTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        listOf(
            "arca_app_settings",
            "arca_display_prefs",
            "arca_archive_prefs",
            "arca_favorites_prefs",
            "arca_recents_prefs",
            "arca_storage_shortcuts_prefs",
            "arca_backup_profiles_prefs"
        ).forEach { name ->
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    @Test
    fun allRepositories_roundTripPersistenceAcrossFreshInstances() {
        // AppSettingsRepository
        val settings1 = AppSettingsRepository(context)
        settings1.updateThemeMode(ThemeMode.DARK)
        settings1.updateDynamicColor(false)
        settings1.updateConfirmDelete(false)
        settings1.updateHapticFeedback(false)
        settings1.updateSoundFeedback(false)
        settings1.updateAppLanguage("hi")
        settings1.setFirstRunExplanationCompleted(true)
        settings1.setLastPromptedUpdateVersion("2.0.0")

        val settings2 = AppSettingsRepository(context)
        assertEquals(ThemeMode.DARK, settings2.themeMode.value)
        assertFalse(settings2.dynamicColor.value)
        assertFalse(settings2.confirmDelete.value)
        assertFalse(settings2.hapticFeedback.value)
        assertFalse(settings2.soundFeedback.value)
        assertEquals("hi", settings2.appLanguage.value)
        assertTrue(settings2.firstRunExplanationCompleted.value)
        assertEquals("2.0.0", settings2.getLastPromptedUpdateVersion())

        // DisplayPreferencesRepository
        val display1 = DisplayPreferencesRepository(context)
        display1.updateSortOrder(SortOrder(SortField.SIZE, SortDirection.DESCENDING, foldersFirst = false))
        display1.updateViewMode(ViewMode.GRID)
        display1.updateShowHiddenFiles(true)
        display1.updateDualPaneMode(true)
        display1.updateTabsMode(true)

        val display2 = DisplayPreferencesRepository(context)
        assertEquals(SortField.SIZE, display2.sortOrder.value.field)
        assertEquals(SortDirection.DESCENDING, display2.sortOrder.value.direction)
        assertFalse(display2.sortOrder.value.foldersFirst)
        assertEquals(ViewMode.GRID, display2.viewMode.value)
        assertTrue(display2.showHiddenFiles.value)
        assertTrue(display2.isDualPaneMode.value)
        assertTrue(display2.isTabsMode.value)

        // ArchivePreferencesRepository + invariant checks
        val archive1 = ArchivePreferencesRepository(context)
        assertTrue(archive1.setDefaultFormat(ArchiveFormatOption.SEVEN_Z).isSuccess)
        archive1.setDefaultLevel(CompressionLevelPreset.MAXIMUM)
        // Disable SEVEN_Z -> default auto-falls back to another enabled format
        assertTrue(archive1.toggleFormatEnabled(ArchiveFormatOption.SEVEN_Z, false).isSuccess)
        assertFalse(archive1.isFormatEnabled(ArchiveFormatOption.SEVEN_Z))
        assertTrue(archive1.setDefaultFormat(ArchiveFormatOption.SEVEN_Z).isFailure)
        // Cannot disable the very last remaining format
        val remaining = archive1.enabledFormats.value.toList()
        remaining.dropLast(1).forEach { fmt ->
            assertTrue(archive1.toggleFormatEnabled(fmt, false).isSuccess)
        }
        val last = archive1.enabledFormats.value.single()
        assertTrue("Disabling last archive format MUST fail", archive1.toggleFormatEnabled(last, false).isFailure)

        val archive2 = ArchivePreferencesRepository(context)
        assertEquals(setOf(last), archive2.enabledFormats.value)
        assertEquals(last, archive2.defaultFormat.value)
        assertEquals(CompressionLevelPreset.MAXIMUM, archive2.defaultLevel.value)

        // FavoritesRepository
        val fav1 = FavoritesRepository(context)
        val favNode = StorageNode(id = "/tmp/docs", name = "Docs", path = "/tmp/docs", isDirectory = true)
        fav1.addFavorite(favNode)
        fav1.addFavorite(favNode) // duplicate ignored
        assertEquals(1, FavoritesRepository(context).favorites.value.size)

        // RecentsRepository LRU cap (MAX_RECENTS = 50)
        val recents1 = RecentsRepository(context)
        for (i in 1..60) {
            recents1.recordAccess(StorageNode(id = "/tmp/f$i", name = "f$i.txt", path = "/tmp/f$i", size = i.toLong()))
        }
        val recents2 = RecentsRepository(context)
        assertEquals(RecentsRepository.MAX_RECENTS, recents2.recents.value.size)
        assertEquals("/tmp/f60", recents2.recents.value.first().path)

        // StorageShortcutsRepository
        val shortcuts1 = StorageShortcutsRepository(context)
        shortcuts1.addShortcut("Work", "/storage/emulated/0/Work/")
        val shortcuts2 = StorageShortcutsRepository(context)
        assertTrue(shortcuts2.shortcuts.value.any { it.name == "Work" && it.path == "/storage/emulated/0/Work" })
    }

    @Test
    fun corruptSharedPreferencesJsonAndEnums_recoverToSafeDefaultsWithoutCrashing() {
        context.getSharedPreferences("arca_app_settings", Context.MODE_PRIVATE).edit()
            .putString("app_theme_mode", "GARBAGE_ENUM").commit()
        context.getSharedPreferences("arca_display_prefs", Context.MODE_PRIVATE).edit()
            .putString("sort_field", "INVALID").putString("view_mode", "BROKEN").commit()
        context.getSharedPreferences("arca_favorites_prefs", Context.MODE_PRIVATE).edit()
            .putString("favorites_list_json", "{not-valid-json").commit()
        context.getSharedPreferences("arca_recents_prefs", Context.MODE_PRIVATE).edit()
            .putString("recents_history_json", "[broken").commit()
        context.getSharedPreferences("arca_storage_shortcuts_prefs", Context.MODE_PRIVATE).edit()
            .putString("storage_shortcuts_json", "corrupt!").commit()
        context.getSharedPreferences("arca_backup_profiles_prefs", Context.MODE_PRIVATE).edit()
            .putString("key_backup_profiles_json", "<<<corrupt>>>").commit()

        assertEquals(ThemeMode.SYSTEM, AppSettingsRepository(context).themeMode.value)
        assertEquals(SortField.NAME, DisplayPreferencesRepository(context).sortOrder.value.field)
        assertEquals(ViewMode.LIST, DisplayPreferencesRepository(context).viewMode.value)
        assertTrue(FavoritesRepository(context).favorites.value.isEmpty())
        assertTrue(RecentsRepository(context).recents.value.isEmpty())
        assertTrue(StorageShortcutsRepository(context).shortcuts.value.isNotEmpty())
        assertTrue(BackupProfileRepository(context).getProfiles().isNotEmpty())
    }

    @Test
    fun backupEngine_incrementalAndMirrorPreviewGuardAndExecute_workEndToEnd() =
        runTest(mainDispatcherRule.dispatcher) {
            val srcDir = tempFolder.newFolder("backup_src")
            val dstDir = tempFolder.newFolder("backup_dst")

            val doc1 = File(srcDir, "keep.txt").apply { writeText("KEEP_V1") }
            val excluded = File(srcDir, "scratch.tmp").apply { writeText("IGNORED") }
            val staleDest = File(dstDir, "obsolete_dest.txt").apply { writeText("DELETE_IN_MIRROR") }

            val profileRepo = BackupProfileRepository(context)
            val engine = BackupEngine(
                ioDispatcher = mainDispatcherRule.dispatcher,
                repository = profileRepo
            )

            val incrementalProfile = BackupProfile(
                id = "prof-inc",
                name = "Test Incremental",
                sourcePaths = listOf(srcDir.absolutePath),
                destinationPath = dstDir.absolutePath,
                mode = BackupMode.INCREMENTAL,
                exclusionPatterns = listOf("*.tmp"),
                verifyIntegrity = true
            )
            profileRepo.saveProfile(incrementalProfile)

            // Preview sees doc1 to copy, ignores excluded *.tmp
            val incPreview = engine.previewBackup(incrementalProfile)
            assertEquals(1, incPreview.filesToCopy.size)
            assertEquals("keep.txt", incPreview.filesToCopy.first().relativePath)
            assertFalse(incPreview.requiresMirrorConfirmation)

            val incReport1 = engine.executeBackup(incrementalProfile)
            assertEquals(BackupStatus.SUCCESS, incReport1.status)
            assertEquals(1, incReport1.filesCopied)
            assertEquals(1, incReport1.verifiedCount)
            assertFalse("Excluded *.tmp must not be copied", File(dstDir, excluded.name).exists())
            assertTrue("Incremental must not delete stale destination files", staleDest.exists())

            // Re-run incremental with unchanged file -> 0 copied, 1 skipped
            val incReport2 = engine.executeBackup(incrementalProfile)
            assertEquals(0, incReport2.filesCopied)
            assertEquals(1, incReport2.filesSkipped)

            // Mirror mode without confirmation MUST throw MirrorDeletionNotConfirmedException
            val mirrorProfile = incrementalProfile.copy(id = "prof-mirror", mode = BackupMode.MIRROR)
            val mirrorPreview = engine.previewBackup(mirrorProfile)
            assertTrue(mirrorPreview.requiresMirrorConfirmation)
            assertEquals(1, mirrorPreview.filesToDeleteInMirror.size)

            val unconfirmed = runCatching { engine.executeBackup(mirrorProfile, confirmedMirrorDeletion = false) }
            assertTrue(
                "Expected MirrorDeletionNotConfirmedException",
                unconfirmed.exceptionOrNull() is MirrorDeletionNotConfirmedException
            )
            assertTrue("Unconfirmed mirror must leave staleDest untouched", staleDest.exists())

            // Mirror mode WITH confirmation prunes staleDest and keeps source intact
            val mirrorReport = engine.executeBackup(mirrorProfile, confirmedMirrorDeletion = true)
            assertEquals(BackupStatus.SUCCESS, mirrorReport.status)
            assertEquals(1, mirrorReport.deletedInMirrorCount)
            assertFalse("Confirmed mirror must delete staleDest", staleDest.exists())
            assertTrue("Source file must NEVER be deleted by mirror", doc1.exists())
            assertTrue(File(dstDir, "keep.txt").exists())

            // Profile repository recorded last run status
            assertEquals(BackupStatus.SUCCESS, profileRepo.getProfileById("prof-inc")?.lastRunStatus)
        }
}
