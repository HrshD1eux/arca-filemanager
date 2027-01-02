package com.Hrshd1eux.filemanager.feature.home

import android.app.Application
import android.os.Environment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import com.Hrshd1eux.filemanager.core.designsystem.ArcaTheme
import com.Hrshd1eux.filemanager.core.search.engine.FileSearchEngine
import com.Hrshd1eux.filemanager.core.search.model.CategoryFilter
import com.Hrshd1eux.filemanager.core.search.model.SearchCriteria
import com.Hrshd1eux.filemanager.core.settings.model.ThemeMode
import com.Hrshd1eux.filemanager.core.storage.model.StorageBreakdown
import com.Hrshd1eux.filemanager.core.storage.util.FileFormatter
import com.Hrshd1eux.filemanager.testing.DeviceMatrix
import com.Hrshd1eux.filemanager.testing.UiInvariantAuditor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * REAL Robolectric + Compose UI test replacing the old Environment-null-masked and
 * .readText()-based HomeRedesignTest.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = DeviceMatrix.MEDIUM_412x915)
class HomeRedesignTest {

    @get:Rule
    val composeRule = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun searchEngine_filtersApkFamilyFilesCorrectly() = runTest {
        val rootDir = tempFolder.newFolder("apk_search_root")
        File(rootDir, "App_v1.0.apk").writeBytes(ByteArray(1024))
        File(rootDir, "Bundle.xapk").writeBytes(ByteArray(2048))
        File(rootDir, "Split.apks").writeBytes(ByteArray(1024))
        File(rootDir, "Archive.zip").writeBytes(ByteArray(512))
        File(rootDir, "Photo.jpg").writeBytes(ByteArray(512))

        val engine = FileSearchEngine(ioDispatcher = Dispatchers.Unconfined)
        val results = engine.search(SearchCriteria(rootPath = rootDir.absolutePath, category = CategoryFilter.APKS)).first()
        assertEquals(setOf("App_v1.0.apk", "Bundle.xapk", "Split.apks"), results.map { it.name }.toSet())
    }

    @Test
    fun storageBreakdown_formattingAndPercentage() {
        val total = 128L * 1024 * 1024 * 1024
        val used = (86.4 * 1024 * 1024 * 1024).toLong()
        val breakdown = StorageBreakdown(totalBytes = total, freeBytes = total - used, usedBytes = used)

        assertTrue(FileFormatter.formatFileSize(breakdown.usedBytes).contains("GB"))
        assertTrue(FileFormatter.formatFileSize(breakdown.totalBytes).contains("128"))
        assertTrue(breakdown.usedPercentage in 0.67f..0.68f)
    }

    @Test
    fun storageFolders_realRobolectricEnvironmentPathsAreNonNull() {
        // NO hardcoded ?: fallback masking nulls!
        val download = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val docs = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
        val pics = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
        val movies = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)

        assertNotNull("Downloads path returned null", download)
        assertNotNull("Documents path returned null", docs)
        assertNotNull("Pictures path returned null", pics)
        assertNotNull("Movies path returned null", movies)
        assertTrue(download.absolutePath.endsWith("Download"))
        assertTrue(docs.absolutePath.endsWith("Documents"))
        assertTrue(pics.absolutePath.endsWith("Pictures"))
        assertTrue(movies.absolutePath.endsWith("Movies"))
    }

    @Test
    fun homeScreen_rendersRealUiHierarchyAndPassesInvariants() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = HomeViewModel(app)
        lateinit var density: Density

        composeRule.setContent {
            density = LocalDensity.current
            ArcaTheme(themeMode = ThemeMode.LIGHT) {
                HomeScreen(
                    onNavigateToBrowser = { _, _ -> },
                    onNavigateToSearch = {},
                    onNavigateToSettings = {},
                    viewModel = vm
                )
            }
        }
        composeRule.waitForIdle()

        // Verify real rendered elements, not source strings
        composeRule.onAllNodesWithText("Recent", substring = true).onFirst().assertIsDisplayed()
        composeRule.onAllNodesWithText("Favorites", substring = true).onFirst().assertIsDisplayed()
        composeRule.onAllNodesWithText("Network", substring = true).onFirst().assertIsDisplayed()

        // Verify Categories section is reachable via scroll
        composeRule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Images", substring = true))
        composeRule.onNodeWithText("Images", substring = true).assertIsDisplayed()

        UiInvariantAuditor.assertNoViolations(
            rule = composeRule,
            screenName = "HomeScreen",
            profileName = "medium_412x915",
            density = density,
            config = UiInvariantAuditor.AuditConfig(checkTouchTargets = false)
        )
    }
}
