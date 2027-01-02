package com.Hrshd1eux.filemanager.feature.privacy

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
import com.Hrshd1eux.filemanager.core.designsystem.ArcaTheme
import com.Hrshd1eux.filemanager.core.settings.model.ThemeMode
import com.Hrshd1eux.filemanager.testing.DeviceMatrix
import com.Hrshd1eux.filemanager.testing.UiInvariantAuditor
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Combines real dependency/manifest security checks WITH real Robolectric Compose rendering
 * of PrivacyStatementScreen (replacing the old source-text .readText() UI fake).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = DeviceMatrix.MEDIUM_412x915)
class PrivacyStatementVerificationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun getProjectFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("app/$relativePath"),
            File("../$relativePath")
        )
        return candidates.firstOrNull { it.exists() }
            ?: throw IllegalStateException("File $relativePath not found")
    }

    @Test
    fun dependencies_containZeroAnalyticsOrTelemetrySdks() {
        val buildGradle = getProjectFile("build.gradle.kts").readText()
        val catalog = getProjectFile("../gradle/libs.versions.toml").readText()
        val trackers = listOf(
            "firebase", "crashlytics", "google-analytics", "google.analytics",
            "sentry", "mixpanel", "segment", "adjust", "appsflyer",
            "datadog", "amplitude", "flurry", "bugsnag"
        )
        trackers.forEach { tracker ->
            assertFalse("build.gradle.kts must not contain $tracker", buildGradle.contains(tracker, ignoreCase = true))
            assertFalse("libs.versions.toml must not contain $tracker", catalog.contains(tracker, ignoreCase = true))
        }
    }

    @Test
    fun manifest_enforcesHardenedPrivacyFlags() {
        val manifest = getProjectFile("src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android:allowBackup=\"false\""))
        assertTrue(manifest.contains("android:usesCleartextTraffic=\"false\""))
        assertTrue(manifest.contains("android.permission.ACCESS_NETWORK_STATE\" tools:node=\"remove\""))
        assertTrue(manifest.contains("android.permission.INTERNET"))
        assertTrue(manifest.contains("android.permission.WAKE_LOCK"))
    }

    @Test
    fun privacyStatementScreen_rendersAllRequiredDisclosureCards() {
        lateinit var density: Density
        composeRule.setContent {
            density = LocalDensity.current
            ArcaTheme(themeMode = ThemeMode.LIGHT) {
                PrivacyStatementScreen(onNavigateBack = {})
            }
        }

        val requiredDisclosures = listOf(
            "Data Processed Locally on Your Device",
            "Permissions Requested",
            "What Happens When You Use Network Features",
            "Zero External Services",
            "Crash Reporting & Analytics",
            "Third-Party Library Disclosures",
            "Contact & Privacy Inquiries"
        )
        requiredDisclosures.forEach { heading ->
            composeRule.onNode(hasScrollAction())
                .performScrollToNode(hasText(heading, substring = true, ignoreCase = true))
            composeRule.onNodeWithText(heading, substring = true, ignoreCase = true)
                .assertIsDisplayed()
        }

        UiInvariantAuditor.assertNoViolations(
            rule = composeRule,
            screenName = "PrivacyStatementScreen",
            profileName = "medium_412x915",
            density = density,
            config = UiInvariantAuditor.AuditConfig(checkTouchTargets = false)
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = DeviceMatrix.SMALL_320x568, fontScale = 2.0f)
    fun privacyStatementScreen_extraSmallMaxFontScale_noCrash() {
        composeRule.setContent {
            ArcaTheme(themeMode = ThemeMode.DARK) {
                PrivacyStatementScreen(onNavigateBack = {})
            }
        }
        composeRule.onAllNodesWithText("Privacy", substring = true, ignoreCase = true).onFirst().assertIsDisplayed()
    }
}
