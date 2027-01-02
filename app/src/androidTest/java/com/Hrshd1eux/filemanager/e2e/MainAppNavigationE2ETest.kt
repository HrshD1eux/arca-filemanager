package com.Hrshd1eux.filemanager.e2e

import android.content.Context
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.Hrshd1eux.filemanager.MainActivity
import com.Hrshd1eux.filemanager.R
import com.Hrshd1eux.filemanager.testing.AndroidUiInvariantAuditor
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Tier 3 real-device E2E navigation sweep across all primary ARCA routes.
 * Launches the real [MainActivity], dismisses first-run storage rationale gracefully if shown,
 * visits every core destination, navigates back, and audits each screen via [AndroidUiInvariantAuditor].
 */
@RunWith(AndroidJUnit4::class)
class MainAppNavigationE2ETest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private lateinit var context: Context
    private lateinit var density: Density
    private lateinit var device: UiDevice

    @Before
    fun setUp() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        context = instrumentation.targetContext
        density = Density(context.resources.displayMetrics.density, context.resources.configuration.fontScale)
        device = UiDevice.getInstance(instrumentation)
        dismissStorageRationaleIfShown()
        composeRule.waitForIdle()
    }

    @Test
    fun mainNavigationSweep_allPrimaryRoutesRenderHealthyAndNavigateBack() {
        // 1. HomeScreen
        assertHealthy("HomeScreen")

        // 2. Settings -> Security Center -> Back -> Backup -> Back -> About -> Privacy Statement -> Back -> Back -> Back
        openMoreMenuAndClick(context.getString(R.string.settings_title))
        waitForText(context.getString(R.string.settings_title))
        assertHealthy("SettingsScreen")

        scrollAndClickText(context.getString(R.string.settings_security_center))
        waitForText(context.getString(R.string.settings_security_center))
        assertHealthy("SecurityCenterScreen")
        navigateBack()
        waitForText(context.getString(R.string.settings_title))

        scrollAndClickText(context.getString(R.string.backup_title))
        waitForText(context.getString(R.string.backup_title))
        assertHealthy("BackupScreen")
        navigateBack()
        waitForText(context.getString(R.string.settings_title))

        scrollAndClickText(context.getString(R.string.about_product_title))
        waitForText(context.getString(R.string.about_title))
        assertHealthy("AboutScreen")

        scrollAndClickText(context.getString(R.string.about_read_privacy_button))
        waitForText(context.getString(R.string.privacy_screen_title))
        assertHealthy("PrivacyStatementScreen")
        navigateBack()
        waitForText(context.getString(R.string.about_title))
        navigateBack()
        waitForText(context.getString(R.string.settings_title))
        navigateBack()
        waitForHome()

        // 3. Search -> Back
        composeRule.onNodeWithContentDescription("Search").performClick()
        composeRule.waitForIdle()
        assertHealthy("FileSearchScreen")
        navigateBack()
        waitForHome()

        // 4. Trash -> Back
        scrollAndClickText(context.getString(R.string.category_trash))
        composeRule.waitForIdle()
        assertHealthy("TrashScreen")
        navigateBack()
        waitForHome()

        // 5. Vault -> Back
        scrollAndClickText(context.getString(R.string.vault_title))
        composeRule.waitForIdle()
        assertHealthy("VaultScreen")
        navigateBack()
        waitForHome()

        // 6. ARCA Drop -> Back
        openMoreMenuAndClick(context.getString(R.string.menu_arca_drop))
        waitForText(context.getString(R.string.drop_title))
        assertHealthy("ArcaDropScreen")
        navigateBack()
        waitForHome()

        // 7. FTP Server -> Back
        openMoreMenuAndClick(context.getString(R.string.menu_transfer_pc))
        waitForText(context.getString(R.string.ftp_title))
        assertHealthy("FtpServerScreen")
        navigateBack()
        waitForHome()

        // 8. Network -> Back
        scrollAndClickText(context.getString(R.string.nav_network))
        composeRule.waitForIdle()
        assertHealthy("NetworkStorageScreen")
        navigateBack()
        waitForHome()

        // 9. Favorites -> Back
        scrollAndClickText(context.getString(R.string.nav_favorites))
        composeRule.waitForIdle()
        assertHealthy("FavoritesScreen")
        navigateBack()
        waitForHome()

        // 10. Recent -> Back
        scrollAndClickText(context.getString(R.string.nav_recent))
        composeRule.waitForIdle()
        assertHealthy("RecentScreen")
        navigateBack()
        waitForHome()
    }

    private fun dismissStorageRationaleIfShown() {
        val continueText = context.getString(R.string.first_run_storage_continue_limited)
        runCatching {
            composeRule.waitUntil(timeoutMillis = 3_000) {
                composeRule.onAllNodesWithText(continueText).fetchSemanticsNodes().isNotEmpty()
            }
        }
        val rationaleNodes = composeRule.onAllNodesWithText(continueText).fetchSemanticsNodes()
        if (rationaleNodes.isNotEmpty()) {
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
        val backNodes = composeRule.onAllNodesWithContentDescription(backDesc).fetchSemanticsNodes()
        if (backNodes.isNotEmpty()) {
            composeRule.onAllNodesWithContentDescription(backDesc).onFirst().performClick()
        } else {
            device.pressBack()
        }
        composeRule.waitForIdle()
    }

    private fun waitForHome() {
        waitForText(context.getString(R.string.home_title))
        assertHealthy("HomeScreen_afterBack")
    }

    private fun waitForText(text: String, timeoutMs: Long = 5_000) {
        composeRule.waitUntil(timeoutMillis = timeoutMs) {
            runCatching {
                val matches = composeRule.onAllNodesWithText(text, substring = true)
                val count = matches.fetchSemanticsNodes().size
                (0 until count).any { idx ->
                    runCatching { matches[idx].assertIsDisplayed() }.isSuccess
                }
            }.getOrDefault(false)
        }
        composeRule.waitForIdle()
    }

    private fun assertHealthy(screenName: String) {
        composeRule.waitForIdle()
        AndroidUiInvariantAuditor.assertHealthyScreen(
            rule = composeRule,
            screenName = screenName,
            density = density,
            checkTouchTargets = true
        )
    }

    private fun SemanticsMatcher.isPresent(): Boolean =
        composeRule.onAllNodes(this).fetchSemanticsNodes().isNotEmpty()
}
