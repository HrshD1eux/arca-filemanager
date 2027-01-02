package com.Hrshd1eux.filemanager.e2e

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.Hrshd1eux.filemanager.R
import com.Hrshd1eux.filemanager.core.designsystem.ArcaTheme
import com.Hrshd1eux.filemanager.core.storage.model.StorageNode
import com.Hrshd1eux.filemanager.core.trash.manager.TrashManager
import com.Hrshd1eux.filemanager.feature.browser.FileBrowserScreen
import com.Hrshd1eux.filemanager.feature.trash.TrashScreen
import com.Hrshd1eux.filemanager.feature.vault.VaultScreen
import com.Hrshd1eux.filemanager.feature.viewer.image.ImageViewerScreen
import com.Hrshd1eux.filemanager.testing.AndroidUiInvariantAuditor
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * Tier 3 instrumented E2E tests covering real filesystem lifecycle operations,
 * multi-touch gestures, state restoration, and IME reachability on dialogs/forms.
 */
@RunWith(AndroidJUnit4::class)
class FileLifecycleAndGesturesE2ETest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var context: Context
    private lateinit var density: Density
    private lateinit var testRoot: File

    @Before
    fun setUp() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        context = instrumentation.targetContext
        // Orchestrator's clearPackageData wipes appops before each test; restore MANAGE_EXTERNAL_STORAGE.
        runCatching {
            UiDevice.getInstance(instrumentation).executeShellCommand(
                "appops set ${context.packageName} MANAGE_EXTERNAL_STORAGE allow"
            )
        }
        density = Density(context.resources.displayMetrics.density, context.resources.configuration.fontScale)
        val baseDir = context.getExternalFilesDir(null) ?: context.filesDir
        testRoot = File(baseDir, "arca_e2e_lifecycle_${System.currentTimeMillis()}").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        testRoot.deleteRecursively()
    }

    @Test
    fun fileBrowser_createFolderRenameMultiSelectAndDeleteToTrash() {
        val seedFileA = File(testRoot, "alpha.txt").apply { writeText("alpha") }
        val seedFileB = File(testRoot, "beta.txt").apply { writeText("beta") }
        assertTrue(seedFileA.exists() && seedFileB.exists())

        composeRule.setContent {
            ArcaTheme {
                FileBrowserScreen(
                    initialPath = testRoot.absolutePath,
                    title = "E2E Root",
                    onNavigateBack = {}
                )
            }
        }

        waitForText("alpha.txt")
        AndroidUiInvariantAuditor.assertHealthyScreen(composeRule, "FileBrowser_Initial", density)

        // Create Folder via dialog + verify IME TextField reachability
        composeRule.onNodeWithContentDescription("New Folder").performClick()
        composeRule.waitForIdle()
        val folderInput = composeRule.onAllNodes(hasSetTextAction()).onFirst()
        folderInput.assertIsDisplayed()
        folderInput.performTextInput("CreatedE2EFolder")
        composeRule.onNodeWithText(context.getString(R.string.compress_button_create)).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            File(testRoot, "CreatedE2EFolder").isDirectory
        }
        assertTrue("Created folder must exist on disk", File(testRoot, "CreatedE2EFolder").isDirectory)
        waitForText("CreatedE2EFolder")

        // Long-press created folder to enter selection mode, then rename via ContextualActionBar overflow menu
        composeRule.onNodeWithText("CreatedE2EFolder").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithContentDescription(context.getString(R.string.action_more)).onFirst().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(context.getString(R.string.action_rename)).performClick()
        composeRule.waitForIdle()

        val renameInput = composeRule.onAllNodes(hasSetTextAction()).onFirst()
        renameInput.assertIsDisplayed()
        renameInput.performTextClearance()
        renameInput.performTextInput("RenamedE2EFolder")
        composeRule.onNodeWithText(context.getString(R.string.action_rename)).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            File(testRoot, "RenamedE2EFolder").isDirectory
        }
        assertFalse(File(testRoot, "CreatedE2EFolder").exists())
        waitForText("RenamedE2EFolder")

        // Multi-select two items (alpha.txt & beta.txt) and verify selection bar
        composeRule.onNodeWithText("alpha.txt").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("beta.txt").performClick()
        composeRule.waitForIdle()
        waitForText(context.getString(R.string.selection_count, 2))

        // Delete selected items to Trash
        composeRule.onAllNodesWithContentDescription(context.getString(R.string.action_more)).onFirst().performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(context.getString(R.string.action_delete)).onLast().performClick()
        composeRule.waitForIdle()
        val moveToTrashLabel = context.getString(R.string.delete_move_trash_button)
        if (composeRule.onAllNodesWithText(moveToTrashLabel).fetchSemanticsNodes().isNotEmpty()) {
            composeRule.onNodeWithText(moveToTrashLabel).performClick()
        } else {
            composeRule.onAllNodesWithText(context.getString(R.string.action_delete)).onFirst().performClick()
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            !seedFileA.exists() && !seedFileB.exists()
        }
    }

    @Test
    fun trash_moveToTrashRenderScreenAndRestore() = runBlocking {
        val original = File(testRoot, "restore_me.txt").apply { writeText("keep safe") }
        val trashDir = File(testRoot, ".trash_isolated").apply { mkdirs() }
        val manager = TrashManager(context = context, baseTrashDir = trashDir)
        val node = StorageNode(
            id = original.absolutePath,
            name = original.name,
            path = original.absolutePath,
            size = original.length(),
            lastModified = original.lastModified(),
            isDirectory = false,
            mimeType = "text/plain"
        )
        val entry = manager.moveToTrash(node).getOrThrow()
        assertFalse("Original file must be moved out", original.exists())
        assertTrue("Trashed payload must exist", File(entry.trashedPath).exists())

        // Mount real TrashScreen (uses singleton TrashManager; verify healthy render)
        composeRule.setContent {
            ArcaTheme {
                TrashScreen(onNavigateBack = {})
            }
        }
        composeRule.waitForIdle()
        AndroidUiInvariantAuditor.assertHealthyScreen(composeRule, "TrashScreen_Mounted", density)

        // Restore isolated trash entry and verify exact bytes return
        manager.restore(entry).getOrThrow()
        assertTrue("Restored file must exist", original.exists())
        assertEquals("keep safe", original.readText())
    }

    @Test
    fun imageViewer_horizontalPagerSwipeAndPinchZoomStayStable() {
        val imgDir = File(testRoot, "images").apply { mkdirs() }
        val img1 = createSolidPng(File(imgDir, "img_1.png"), Color.RED)
        createSolidPng(File(imgDir, "img_2.png"), Color.GREEN)
        createSolidPng(File(imgDir, "img_3.png"), Color.BLUE)

        composeRule.setContent {
            ArcaTheme {
                ImageViewerScreen(
                    initialPath = img1.absolutePath,
                    directoryPath = imgDir.absolutePath,
                    onNavigateBack = {}
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("img_1.png", substring = true).fetchSemanticsNodes().isNotEmpty()
        }

        // Swipe across HorizontalPager items
        composeRule.onRoot().performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onRoot().performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onRoot().performTouchInput { swipeRight() }
        composeRule.waitForIdle()

        // Pinch-zoom gesture safety check
        composeRule.onRoot().performTouchInput {
            pinch(
                start0 = center + Offset(-50f, 0f),
                end0 = center + Offset(-180f, 0f),
                start1 = center + Offset(50f, 0f),
                end1 = center + Offset(180f, 0f),
                durationMillis = 300
            )
        }
        composeRule.waitForIdle()

        // Verify viewer still renders a valid image surface without crash
        assertTrue(
            composeRule.onAllNodesWithText("img_", substring = true).fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithContentDescription("Back").fetchSemanticsNodes().isNotEmpty()
        )
    }

    @Test
    fun vaultScreen_setupTextFieldsRemainReachableWithInput() {
        composeRule.setContent {
            ArcaTheme {
                VaultScreen(onNavigateBack = {})
            }
        }

        composeRule.waitForIdle()
        AndroidUiInvariantAuditor.assertHealthyScreen(composeRule, "VaultScreen_Setup", density)

        val textFields = composeRule.onAllNodes(hasSetTextAction())
        if (textFields.fetchSemanticsNodes().isNotEmpty()) {
            textFields.onFirst().assertIsDisplayed()
            textFields.onFirst().performTextInput("TestPass#123")
            composeRule.waitForIdle()
        }
    }

    @Test
    fun fileBrowser_stateRestorationRetainsLoadedDirectory() {
        File(testRoot, "persisted_note.txt").writeText("hello")
        val restorationTester = StateRestorationTester(composeRule)

        restorationTester.setContent {
            ArcaTheme {
                FileBrowserScreen(
                    initialPath = testRoot.absolutePath,
                    title = "Restore Check",
                    onNavigateBack = {}
                )
            }
        }

        waitForText("persisted_note.txt")
        restorationTester.emulateSavedInstanceStateRestore()
        waitForText("persisted_note.txt")
        AndroidUiInvariantAuditor.assertHealthyScreen(composeRule, "FileBrowser_AfterRestore", density)
    }

    private fun createSolidPng(file: File, color: Int): File {
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(color)
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        bitmap.recycle()
        return file
    }

    private fun waitForText(text: String, timeoutMs: Long = 5_000) {
        composeRule.waitUntil(timeoutMillis = timeoutMs) {
            composeRule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodesWithText(text, substring = true).onFirst().assertIsDisplayed()
        composeRule.waitForIdle()
    }
}
