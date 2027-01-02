package com.Hrshd1eux.filemanager.feature.browser

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import com.Hrshd1eux.filemanager.core.designsystem.ArcaTheme
import com.Hrshd1eux.filemanager.core.operations.engine.FileOperationEngine
import com.Hrshd1eux.filemanager.core.settings.model.ThemeMode
import com.Hrshd1eux.filemanager.core.storage.model.StorageNode
import com.Hrshd1eux.filemanager.core.storage.provider.LocalFileSystemProvider
import com.Hrshd1eux.filemanager.feature.browser.components.SelectionBottomBar
import com.Hrshd1eux.filemanager.testing.DeviceMatrix
import com.Hrshd1eux.filemanager.testing.MainDispatcherRule
import com.Hrshd1eux.filemanager.testing.UiInvariantAuditor
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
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
 * REAL Robolectric + Compose UI test replacing the old hardcoded local-list tautology.
 * Actually renders SelectionBottomBar, clicks every primary action AND every dropdown
 * menu item, tests 1-tap recent move banner, compares visibility at count=1 vs count=2,
 * and audits touch targets, bounds, overlap, and garbage strings across small screen sizes.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = DeviceMatrix.SMALL_360x640)
class SelectionBottomBarTest {

    @get:Rule
    val composeRule = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var rootDir: File
    private lateinit var viewModel: FileBrowserViewModel

    @Before
    fun setUp() {
        rootDir = tempFolder.newFolder("selection_test_root")
        val provider = LocalFileSystemProvider(rootDir, "Test Storage", mainDispatcherRule.dispatcher)
        val engine = FileOperationEngine(mainDispatcherRule.dispatcher)
        viewModel = FileBrowserViewModel(provider, mainDispatcherRule.dispatcher, engine)
    }

    @Test
    fun selectionBottomBar_rendersRealPrimaryActionsAndTriggersEveryCallback() {
        val clicked = mutableListOf<String>()
        lateinit var density: Density

        composeRule.setContent {
            density = LocalDensity.current
            ArcaTheme(themeMode = ThemeMode.LIGHT) {
                SelectionBottomBar(
                    selectedCount = 2,
                    onMove = { clicked += "move" },
                    onCopy = { clicked += "copy" },
                    onCompress = { clicked += "compress" },
                    onDelete = { clicked += "delete" },
                    onEncrypt = { clicked += "encrypt" },
                    onShare = { clicked += "share" },
                    onRename = { clicked += "rename" },
                    onProperties = { clicked += "properties" },
                    onOpenWith = { clicked += "open_with" },
                    onPlay = { clicked += "play" },
                    onCompare = { clicked += "compare" },
                    onSendViaArcaDrop = { clicked += "arca_drop" },
                    lastMoveDestination = StorageNode(id = "/dest", name = "ArchiveFolder", path = "/dest", isDirectory = true),
                    onMoveToRecent = { clicked += "fast_move:${it.name}" }
                )
            }
        }

        // Primary bar buttons
        composeRule.onNodeWithText("Move to").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Copy to").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Properties").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Delete").assertIsDisplayed().performClick()

        // Fast move banner
        composeRule.onNodeWithText("Move 2", substring = true).assertIsDisplayed().performClick()

        // Layout & a11y invariants on real rendered bar
        UiInvariantAuditor.assertNoViolations(
            rule = composeRule,
            screenName = "SelectionBottomBar",
            profileName = "small_360x640",
            density = density
        )

        // Open More dropdown and click every single menu item
        listOf("Rename", "Open with", "Play", "Compress", "Share", "ARCA Drop", "Encrypt", "Compare").forEach { item ->
            composeRule.onNodeWithText("More").performClick()
            composeRule.onNodeWithText(item, substring = true).assertIsDisplayed().performClick()
        }

        assertEquals(
            listOf("move", "copy", "properties", "delete", "fast_move:ArchiveFolder", "rename", "open_with", "play", "compress", "share", "arca_drop", "encrypt", "compare"),
            clicked
        )
    }

    @Test
    fun selectionBottomBar_compareActionOnlyVisibleWhenExactlyTwoItemsSelected() {
        composeRule.setContent {
            ArcaTheme(themeMode = ThemeMode.LIGHT) {
                SelectionBottomBar(
                    selectedCount = 1,
                    onMove = {}, onCopy = {}, onCompress = {}, onDelete = {},
                    onEncrypt = {}, onShare = {}, onRename = {}, onProperties = {},
                    onCompare = {}
                )
            }
        }

        composeRule.onNodeWithText("More").performClick()
        composeRule.onNodeWithText("Compare", substring = true).assertDoesNotExist()
    }

    @Test
    @Config(sdk = [34], qualifiers = DeviceMatrix.SMALL_320x568, fontScale = 1.5f)
    fun selectionBottomBar_extraSmallHighFontScale_noCrashOrOverlap() {
        lateinit var density: Density
        composeRule.setContent {
            density = LocalDensity.current
            ArcaTheme(themeMode = ThemeMode.DARK) {
                SelectionBottomBar(
                    selectedCount = 999,
                    onMove = {}, onCopy = {}, onCompress = {}, onDelete = {},
                    onEncrypt = {}, onShare = {}, onRename = {}, onProperties = {},
                    lastMoveDestination = StorageNode(
                        id = "/d", name = "Very Long Destination Folder Name For Clipping Stress", path = "/d", isDirectory = true
                    ),
                    onMoveToRecent = {}
                )
            }
        }
        UiInvariantAuditor.assertNoViolations(
            rule = composeRule,
            screenName = "SelectionBottomBar",
            profileName = "small_320x568_font1.5_dark",
            density = density
        )
    }

    @Test
    fun selection_bulkMoveClearsSelectionAndMovesRealFiles() = runTest(mainDispatcherRule.dispatcher) {
        val f1 = File(rootDir, "item1.txt").apply { writeText("111") }
        val f2 = File(rootDir, "item2.txt").apply { writeText("222") }
        val dest = File(rootDir, "Destination").apply { mkdir() }
        val n1 = StorageNode(f1.absolutePath, f1.name, f1.absolutePath, size = f1.length(), lastModified = f1.lastModified())
        val n2 = StorageNode(f2.absolutePath, f2.name, f2.absolutePath, size = f2.length(), lastModified = f2.lastModified())
        val destNode = StorageNode(dest.absolutePath, dest.name, dest.absolutePath, isDirectory = true)

        viewModel.toggleSelection(n1.id)
        viewModel.toggleSelection(n2.id)
        assertEquals(2, viewModel.selectedNodeIds.value.size)

        viewModel.startMove(sources = listOf(n1, n2), destination = destNode, hasPermission = true)
        advanceUntilIdle()

        assertTrue(viewModel.selectedNodeIds.value.isEmpty())
        assertTrue(File(dest, "item1.txt").exists())
        assertTrue(File(dest, "item2.txt").exists())
    }
}
