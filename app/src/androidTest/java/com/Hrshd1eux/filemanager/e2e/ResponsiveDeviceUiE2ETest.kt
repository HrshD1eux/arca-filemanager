package com.Hrshd1eux.filemanager.e2e

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.Hrshd1eux.filemanager.MainActivity
import com.Hrshd1eux.filemanager.R
import com.Hrshd1eux.filemanager.testing.AndroidUiInvariantAuditor
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Tier 3 responsive orientation & window-bounds E2E suite.
 * Uses [UiDevice] to rotate between natural portrait and landscape orientations
 * and verifies Home, Vault, Settings, About, and Trash stay healthy and reachable.
 */
@RunWith(AndroidJUnit4::class)
class ResponsiveDeviceUiE2ETest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private lateinit var context: Context
    private lateinit var device: UiDevice

    @Before
    fun setUp() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        context = instrumentation.targetContext
        device = UiDevice.getInstance(instrumentation)
        device.setOrientationNatural()
        composeRule.waitForIdle()
        dismissStorageRationaleIfShown()
    }

    @After
    fun tearDown() {
        runCatching {
            device.setOrientationNatural()
            device.unfreezeRotation()
        }
    }

    @Test
    fun primaryScreens_renderHealthyInPortraitAndLandscape() {
        // 1. Home
        assertHealthyAndWithinWindow("Home_Portrait")
        rotateLandscapeAndWait()
        assertHealthyAndWithinWindow("Home_Landscape")
        rotatePortraitAndWait()

        // 2. Vault
        scrollAndClickText(context.getString(R.string.vault_title))
        assertHealthyAndWithinWindow("Vault_Portrait")
        rotateLandscapeAndWait()
        assertHealthyAndWithinWindow("Vault_Landscape")
        rotatePortraitAndWait()
        navigateBack()
        waitForHome()

        // 3. Settings & About
        openMoreMenuAndClick(context.getString(R.string.settings_title))
        waitForText(context.getString(R.string.settings_title))
        assertHealthyAndWithinWindow("Settings_Portrait")
        rotateLandscapeAndWait()
        assertHealthyAndWithinWindow("Settings_Landscape")
        rotatePortraitAndWait()

        scrollAndClickText(context.getString(R.string.about_product_title))
        waitForText(context.getString(R.string.about_title))
        assertHealthyAndWithinWindow("About_Portrait")
        rotateLandscapeAndWait()
        assertHealthyAndWithinWindow("About_Landscape")
        rotatePortraitAndWait()
        navigateBack()
        navigateBack()
        waitForHome()

        // 4. Trash
        scrollAndClickText(context.getString(R.string.category_trash))
        composeRule.waitForIdle()
        assertHealthyAndWithinWindow("Trash_Portrait")
        rotateLandscapeAndWait()
        assertHealthyAndWithinWindow("Trash_Landscape")
        rotatePortraitAndWait()
        navigateBack()
        waitForHome()
    }

    private fun rotateLandscapeAndWait() {
        device.setOrientationLeft()
        device.waitForIdle(2_000)
        composeRule.waitForIdle()
    }

    private fun rotatePortraitAndWait() {
        device.setOrientationNatural()
        device.waitForIdle(2_000)
        composeRule.waitForIdle()
    }

    private fun assertHealthyAndWithinWindow(screenName: String) {
        composeRule.waitForIdle()
        val res = composeRule.activity.resources
        val density = Density(res.displayMetrics.density, res.configuration.fontScale)
        AndroidUiInvariantAuditor.assertHealthyScreen(
            rule = composeRule,
            screenName = screenName,
            density = density,
            checkTouchTargets = true
        )

        // Verify root bounds match a valid non-zero window and visible clickable nodes aren't completely clipped off-screen
        val roots = composeRule.onAllNodes(isRoot(), useUnmergedTree = false).fetchSemanticsNodes()
        assertTrue("[$screenName] must render at least one semantics root", roots.isNotEmpty())
        val clippedControls = mutableListOf<String>()
        for (root in roots) {
            val rootBounds = root.boundsInRoot
            assertTrue("[$screenName] root width must be > 0", rootBounds.width > 0f)
            assertTrue("[$screenName] root height must be > 0", rootBounds.height > 0f)

            fun checkBounds(node: SemanticsNode) {
                val b = node.boundsInRoot
                if (node.config.contains(SemanticsActions.OnClick) && b.width > 0f && b.height > 0f) {
                    val outside = b.right <= rootBounds.left || b.left >= rootBounds.right ||
                        b.bottom <= rootBounds.top || b.top >= rootBounds.bottom
                    if (outside) {
                        clippedControls += "id=${node.id} bounds=$b root=$rootBounds"
                    }
                }
                node.children.forEach(::checkBounds)
            }
            checkBounds(root)
        }
        assertTrue(
            "[$screenName] found clickable controls outside window bounds: ${clippedControls.joinToString()}",
            clippedControls.isEmpty()
        )
    }

    private fun dismissStorageRationaleIfShown() {
        val continueText = context.getString(R.string.first_run_storage_continue_limited)
        runCatching {
            composeRule.waitUntil(timeoutMillis = 3_000) {
                composeRule.onAllNodesWithText(continueText).fetchSemanticsNodes().isNotEmpty()
            }
        }
        if (composeRule.onAllNodesWithText(continueText).fetchSemanticsNodes().isNotEmpty()) {
            composeRule.onAllNodesWithText(continueText).onFirst().performClick()
            composeRule.waitForIdle()
        }
    }

    private fun openMoreMenuAndClick(menuLabel: String) {
        composeRule.onNodeWithContentDescription("More options").performClick()
        waitForText(menuLabel)
        composeRule.onNodeWithText(menuLabel).performClick()
        composeRule.waitForIdle()
    }

    private fun scrollAndClickText(text: String) {
        val matcher = hasText(text, substring = false)
        val scrollables = composeRule.onAllNodes(hasScrollToIndexAction()).fetchSemanticsNodes()
        if (scrollables.isNotEmpty()) {
            runCatching {
                composeRule.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToNode(matcher)
                composeRule.waitForIdle()
            }
        }
        composeRule.onAllNodesWithText(text).onFirst().performClick()
        composeRule.waitForIdle()
    }

    private fun navigateBack() {
        val backDesc = context.getString(R.string.action_back)
        if (composeRule.onAllNodesWithContentDescription(backDesc).fetchSemanticsNodes().isNotEmpty()) {
            composeRule.onAllNodesWithContentDescription(backDesc).onFirst().performClick()
        } else {
            device.pressBack()
        }
        composeRule.waitForIdle()
    }

    private fun waitForHome() {
        waitForText(context.getString(R.string.home_title))
    }

    private fun waitForText(text: String, timeoutMs: Long = 5_000) {
        composeRule.waitUntil(timeoutMillis = timeoutMs) {
            runCatching {
                composeRule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
            }.getOrDefault(false)
        }
        composeRule.waitForIdle()
    }
}
