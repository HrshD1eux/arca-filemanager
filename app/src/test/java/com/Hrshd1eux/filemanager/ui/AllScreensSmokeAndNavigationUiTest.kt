package com.Hrshd1eux.filemanager.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.Hrshd1eux.filemanager.R
import com.Hrshd1eux.filemanager.core.network.repository.NetworkConnectionRepositoryImpl
import com.Hrshd1eux.filemanager.feature.about.AboutScreen
import com.Hrshd1eux.filemanager.feature.archive.ArchiveViewerScreen
import com.Hrshd1eux.filemanager.feature.backup.BackupScreen
import com.Hrshd1eux.filemanager.feature.browser.FileBrowserScreen
import com.Hrshd1eux.filemanager.feature.category.CategoryScreen
import com.Hrshd1eux.filemanager.feature.cleaner.apps.InstalledAppsScreen
import com.Hrshd1eux.filemanager.feature.cleaner.duplicates.DuplicateFinderScreen
import com.Hrshd1eux.filemanager.feature.cleaner.largefiles.LargeFilesScreen
import com.Hrshd1eux.filemanager.feature.cleaner.storage.StorageAnalyzerScreen
import com.Hrshd1eux.filemanager.feature.drop.ArcaDropScreen
import com.Hrshd1eux.filemanager.feature.ftp.FtpServerScreen
import com.Hrshd1eux.filemanager.feature.home.FavoritesScreen
import com.Hrshd1eux.filemanager.feature.home.HomeScreen
import com.Hrshd1eux.filemanager.feature.home.RecentScreen
import com.Hrshd1eux.filemanager.feature.network.NetworkStorageScreen
import com.Hrshd1eux.filemanager.feature.network.diagnostics.NetworkPrivacyDiagnosticsScreen
import com.Hrshd1eux.filemanager.feature.privacy.PrivacyStatementScreen
import com.Hrshd1eux.filemanager.feature.search.FileSearchScreen
import com.Hrshd1eux.filemanager.feature.security.SecurityCenterScreen
import com.Hrshd1eux.filemanager.feature.settings.SettingsScreen
import com.Hrshd1eux.filemanager.feature.trash.TrashScreen
import com.Hrshd1eux.filemanager.feature.vault.VaultScreen
import com.Hrshd1eux.filemanager.feature.viewer.audio.player.AudioPlaybackController
import com.Hrshd1eux.filemanager.feature.viewer.audio.player.AudioPlayerEngine
import com.Hrshd1eux.filemanager.feature.viewer.audio.ui.AudioMiniPlayer
import com.Hrshd1eux.filemanager.feature.viewer.audio.ui.AudioPlayerModalSheet
import com.Hrshd1eux.filemanager.feature.viewer.image.ImageViewerScreen
import com.Hrshd1eux.filemanager.feature.viewer.unified.UnifiedPreviewScreen
import com.Hrshd1eux.filemanager.feature.viewer.video.VideoViewerScreen
import com.Hrshd1eux.filemanager.testing.DeviceMatrix
import com.Hrshd1eux.filemanager.testing.TestPayloads
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = DeviceMatrix.MEDIUM_412x915)
class AllScreensSmokeAndNavigationUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeAudioEngine : AudioPlayerEngine {
        override var isPlaying: Boolean = false
        override var currentPositionMs: Long = 12_000L
        override var durationMs: Long = 180_000L
        private var onPrepared: (() -> Unit)? = null
        override fun setDataSource(path: String) = Unit
        override fun prepareAsync() {
            onPrepared?.invoke()
        }
        override fun start() { isPlaying = true }
        override fun pause() { isPlaying = false }
        override fun stop() { isPlaying = false }
        override fun seekTo(positionMs: Long) { currentPositionMs = positionMs }
        override fun reset() { isPlaying = false }
        override fun release() { isPlaying = false }
        override fun setVolume(volume: Float) = Unit
        override fun setOnPreparedListener(listener: () -> Unit) { onPrepared = listener }
        override fun setOnCompletionListener(listener: () -> Unit) = Unit
        override fun setOnErrorListener(listener: (what: Int, extra: Int) -> Boolean) = Unit
    }

    @Test
    fun homeScreen_rendersAndAudits() {
        var settingsClicked = false
        composeRule.setContent {
            ThemedTestContent {
                HomeScreen(
                    onNavigateToBrowser = { _, _ -> },
                    onNavigateToSearch = {},
                    onNavigateToSettings = { settingsClicked = true }
                )
            }
        }
        composeRule.onNodeWithText(str(R.string.home_title)).assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "HomeScreen", DeviceMatrix.MEDIUM_412x915)
        composeRule.onNodeWithContentDescription("More options").performClick()
        composeRule.onNodeWithText(str(R.string.settings_title)).performClick()
        assertTrue(settingsClicked)
    }

    @Test
    fun fileBrowserScreen_rendersTempDirectoryAndAudits() {
        val dir = tempFolder.newFolder("browserDir")
        tempFileWithContent(dir, "readme.txt", "hello")
        composeRule.setContent {
            ThemedTestContent {
                FileBrowserScreen(
                    initialPath = dir.absolutePath,
                    title = "BrowserTest",
                    onNavigateBack = {}
                )
            }
        }
        composeRule.onNodeWithText("BrowserTest").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "FileBrowserScreen", DeviceMatrix.MEDIUM_412x915)
    }

    @Test
    fun categoryScreen_rendersAndAudits() {
        composeRule.setContent {
            ThemedTestContent {
                CategoryScreen(
                    categoryName = "IMAGES",
                    rootPath = tempFolder.root.absolutePath,
                    onNavigateBack = {}
                )
            }
        }
        assertAllRootsPassAudit(composeRule, "CategoryScreen", DeviceMatrix.MEDIUM_412x915)
    }

    @Test
    fun fileSearchScreen_rendersAndAudits() {
        composeRule.setContent {
            ThemedTestContent {
                FileSearchScreen(
                    rootPath = tempFolder.root.absolutePath,
                    onNavigateBack = {},
                    onNavigateToDirectory = {}
                )
            }
        }
        assertAllRootsPassAudit(composeRule, "FileSearchScreen", DeviceMatrix.MEDIUM_412x915)
    }

    @Test
    fun favoritesScreen_rendersAndAudits() {
        composeRule.setContent {
            ThemedTestContent {
                FavoritesScreen(
                    onNavigateBack = {},
                    onNavigateToBrowser = { _, _ -> },
                    onNavigateToPreview = {}
                )
            }
        }
        assertAllRootsPassAudit(composeRule, "FavoritesScreen", DeviceMatrix.MEDIUM_412x915)
    }

    @Test
    fun recentScreen_rendersAndAudits() {
        composeRule.setContent {
            ThemedTestContent {
                RecentScreen(
                    onNavigateBack = {},
                    onNavigateToBrowser = { _, _ -> },
                    onNavigateToPreview = {}
                )
            }
        }
        assertAllRootsPassAudit(composeRule, "RecentScreen", DeviceMatrix.MEDIUM_412x915)
    }

    @Test
    fun trashScreen_rendersAndAudits() {
        composeRule.setContent {
            ThemedTestContent {
                TrashScreen(onNavigateBack = {})
            }
        }
        assertAllRootsPassAudit(composeRule, "TrashScreen", DeviceMatrix.MEDIUM_412x915)
    }

    @Test
    fun vaultScreen_rendersAndAudits() {
        composeRule.setContent {
            ThemedTestContent {
                VaultScreen(onNavigateBack = {})
            }
        }
        assertAllRootsPassAudit(composeRule, "VaultScreen", DeviceMatrix.MEDIUM_412x915)
    }

    @Test
    fun archiveViewerScreen_rendersZipAndAudits() {
        val zipFile = TestPayloads.createStandardZipArchive(File(tempFolder.root, "sample.zip"))
        composeRule.setContent {
            ThemedTestContent {
                ArchiveViewerScreen(
                    archivePath = zipFile.absolutePath,
                    title = "sample.zip",
                    onNavigateBack = {}
                )
            }
        }
        composeRule.onNodeWithText("sample.zip").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "ArchiveViewerScreen", DeviceMatrix.MEDIUM_412x915)
    }

    @Test
    fun storageAnalyzerScreen_rendersAndAudits() {
        composeRule.setContent {
            ThemedTestContent {
                StorageAnalyzerScreen(
                    onNavigateBack = {},
                    onNavigateToInstalledApps = {},
                    onNavigateToCategory = {},
                    onNavigateToLargeFiles = {},
                    onNavigateToDuplicateFinder = {}
                )
            }
        }
        assertAllRootsPassAudit(composeRule, "StorageAnalyzerScreen", DeviceMatrix.MEDIUM_412x915)
    }

    @Test
    fun duplicateFinderScreen_rendersAndAudits() {
        composeRule.setContent {
            ThemedTestContent {
                DuplicateFinderScreen(
                    rootPath = tempFolder.root.absolutePath,
                    onNavigateBack = {}
                )
            }
        }
        assertAllRootsPassAudit(composeRule, "DuplicateFinderScreen", DeviceMatrix.MEDIUM_412x915)
    }

    @Test
    fun largeFilesScreen_rendersAndAudits() {
        composeRule.setContent {
            ThemedTestContent {
                LargeFilesScreen(
                    rootPath = tempFolder.root.absolutePath,
                    onNavigateBack = {}
                )
            }
        }
        assertAllRootsPassAudit(composeRule, "LargeFilesScreen", DeviceMatrix.MEDIUM_412x915)
    }

    @Test
    fun installedAppsScreen_rendersAndAudits() {
        composeRule.setContent {
            ThemedTestContent {
                InstalledAppsScreen(onNavigateBack = {})
            }
        }
        assertAllRootsPassAudit(composeRule, "InstalledAppsScreen", DeviceMatrix.MEDIUM_412x915)
    }

    @Test
    fun backupScreen_rendersAndAudits() {
        composeRule.setContent {
            ThemedTestContent {
                BackupScreen(onNavigateBack = {})
            }
        }
        assertAllRootsPassAudit(composeRule, "BackupScreen", DeviceMatrix.MEDIUM_412x915)
    }

    @Test
    fun arcaDropScreen_rendersAndAudits() {
        composeRule.setContent {
            ThemedTestContent {
                ArcaDropScreen(
                    initialReceiveDirectory = tempFolder.root.absolutePath,
                    autoStart = false,
                    onNavigateBack = {}
                )
            }
        }
        assertAllRootsPassAudit(composeRule, "ArcaDropScreen", DeviceMatrix.MEDIUM_412x915)
    }

    @Test
    fun ftpServerScreen_rendersAndAudits() {
        composeRule.setContent {
            ThemedTestContent {
                FtpServerScreen(onNavigateBack = {})
            }
        }
        assertAllRootsPassAudit(composeRule, "FtpServerScreen", DeviceMatrix.MEDIUM_412x915)
    }

    @Test
    fun networkStorageScreen_rendersAndAudits() {
        composeRule.setContent {
            ThemedTestContent {
                NetworkStorageScreen(
                    onNavigateBack = {},
                    onConnectToRemote = {},
                    onNavigateToFtpServer = {},
                    onNavigateToDiagnostics = {},
                    repository = NetworkConnectionRepositoryImpl(context = null)
                )
            }
        }
        assertAllRootsPassAudit(composeRule, "NetworkStorageScreen", DeviceMatrix.MEDIUM_412x915)
    }

    @Test
    fun networkPrivacyDiagnosticsScreen_rendersAndAudits() {
        composeRule.setContent {
            ThemedTestContent {
                NetworkPrivacyDiagnosticsScreen(onNavigateBack = {})
            }
        }
        assertAllRootsPassAudit(composeRule, "NetworkPrivacyDiagnosticsScreen", DeviceMatrix.MEDIUM_412x915)
    }

    @Test
    fun securityCenterScreen_rendersAndAudits() {
        composeRule.setContent {
            ThemedTestContent {
                SecurityCenterScreen(onNavigateBack = {})
            }
        }
        assertAllRootsPassAudit(composeRule, "SecurityCenterScreen", DeviceMatrix.MEDIUM_412x915)
    }

    @Test
    fun settingsScreen_rendersAndNavigatesToPrivacy() {
        var privacyClicked = false
        composeRule.setContent {
            ThemedTestContent {
                SettingsScreen(
                    onNavigateBack = {},
                    onNavigateToPrivacy = { privacyClicked = true }
                )
            }
        }
        assertAllRootsPassAudit(composeRule, "SettingsScreen", DeviceMatrix.MEDIUM_412x915)
        val privacyLabel = str(R.string.settings_privacy)
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText(privacyLabel))
        composeRule.onNodeWithText(privacyLabel).performClick()
        assertTrue(privacyClicked)
    }

    @Test
    fun aboutScreen_rendersAndNavigatesToPrivacy() {
        var privacyClicked = false
        composeRule.setContent {
            ThemedTestContent {
                AboutScreen(
                    onNavigateBack = {},
                    onNavigateToPrivacy = { privacyClicked = true }
                )
            }
        }
        assertAllRootsPassAudit(composeRule, "AboutScreen", DeviceMatrix.MEDIUM_412x915)
        val readPrivacyLabel = str(R.string.about_read_privacy_button)
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText(readPrivacyLabel))
        composeRule.onNodeWithText(readPrivacyLabel).performClick()
        assertTrue(privacyClicked)
    }

    @Test
    fun privacyStatementScreen_rendersAndAudits() {
        composeRule.setContent {
            ThemedTestContent {
                PrivacyStatementScreen(onNavigateBack = {})
            }
        }
        assertAllRootsPassAudit(composeRule, "PrivacyStatementScreen", DeviceMatrix.MEDIUM_412x915)
    }

    @Test
    fun imageViewerScreen_rendersCorruptImageGracefullyAndAudits() {
        val fakeImg = tempFileWithContent(tempFolder.root, "broken.png", "not-a-png")
        composeRule.setContent {
            ThemedTestContent {
                ImageViewerScreen(
                    initialPath = fakeImg.absolutePath,
                    onNavigateBack = {}
                )
            }
        }
        assertAllRootsPassAudit(composeRule, "ImageViewerScreen", DeviceMatrix.MEDIUM_412x915)
    }

    @Test
    fun videoViewerScreen_rendersPlaceholderFileGracefullyAndAudits() {
        val fakeVid = tempFileWithContent(tempFolder.root, "clip.mp4", "not-a-video")
        composeRule.setContent {
            ThemedTestContent {
                VideoViewerScreen(
                    initialPath = fakeVid.absolutePath,
                    onNavigateBack = {}
                )
            }
        }
        assertAllRootsPassAudit(composeRule, "VideoViewerScreen", DeviceMatrix.MEDIUM_412x915)
    }

    @Test
    fun unifiedPreviewScreen_rendersTextFileAndAudits() {
        val textFile = tempFileWithContent(tempFolder.root, "notes.txt", "Hello ARCA Preview")
        composeRule.setContent {
            ThemedTestContent {
                UnifiedPreviewScreen(
                    initialPath = textFile.absolutePath,
                    onNavigateBack = {}
                )
            }
        }
        composeRule.waitUntil(5_000) {
            runCatching { composeRule.onNodeWithText("Hello ARCA Preview", substring = true).assertIsDisplayed() }.isSuccess
        }
        assertAllRootsPassAudit(composeRule, "UnifiedPreviewScreen", DeviceMatrix.MEDIUM_412x915)
    }

    @Test
    fun audioMiniPlayer_rendersActiveTrackAndAudits() {
        val audioFile = tempFileWithContent(tempFolder.root, "track.mp3", "fake-mp3")
        val track = sampleFileNode(audioFile.name, audioFile.absolutePath, audioFile.length(), mimeType = "audio/mpeg")
        val controller = AudioPlaybackController(context = null, engine = FakeAudioEngine())
        controller.playTrack(track, listOf(track))

        composeRule.setContent {
            ThemedTestContent {
                AudioMiniPlayer(controller = controller)
            }
        }
        composeRule.onNodeWithText("track").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "AudioMiniPlayer", DeviceMatrix.MEDIUM_412x915)
    }

    @Test
    fun audioPlayerModalSheet_rendersActiveTrackAndAudits() {
        val audioFile = tempFileWithContent(tempFolder.root, "track_sheet.mp3", "fake-mp3")
        val track = sampleFileNode(audioFile.name, audioFile.absolutePath, audioFile.length(), mimeType = "audio/mpeg")
        val controller = AudioPlaybackController(context = null, engine = FakeAudioEngine())
        controller.playTrack(track, listOf(track))

        var dismissed = false
        composeRule.setContent {
            ThemedTestContent {
                AudioPlayerModalSheet(
                    controller = controller,
                    onDismiss = { dismissed = true }
                )
            }
        }
        composeRule.onNodeWithText("track_sheet").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "AudioPlayerModalSheet", DeviceMatrix.MEDIUM_412x915)
        assertTrue(!dismissed)
    }
}
