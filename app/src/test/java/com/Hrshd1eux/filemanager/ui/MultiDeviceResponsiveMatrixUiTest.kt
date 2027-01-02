package com.Hrshd1eux.filemanager.ui

import androidx.compose.ui.test.junit4.createComposeRule
import com.Hrshd1eux.filemanager.core.lock.manager.AppLockManager
import com.Hrshd1eux.filemanager.core.settings.model.ThemeMode
import com.Hrshd1eux.filemanager.feature.about.AboutScreen
import com.Hrshd1eux.filemanager.feature.archive.components.CompressDialog
import com.Hrshd1eux.filemanager.feature.browser.components.CreateFolderDialog
import com.Hrshd1eux.filemanager.feature.browser.components.DeleteConfirmationDialog
import com.Hrshd1eux.filemanager.feature.browser.components.RenameDialog
import com.Hrshd1eux.filemanager.feature.browser.components.SelectionBottomBar
import com.Hrshd1eux.filemanager.feature.drop.ArcaDropScreen
import com.Hrshd1eux.filemanager.feature.ftp.FtpServerScreen
import com.Hrshd1eux.filemanager.feature.home.HomeScreen
import com.Hrshd1eux.filemanager.feature.lock.ui.AppLockOverlay
import com.Hrshd1eux.filemanager.feature.security.SecurityCenterScreen
import com.Hrshd1eux.filemanager.feature.settings.SettingsScreen
import com.Hrshd1eux.filemanager.feature.trash.TrashScreen
import com.Hrshd1eux.filemanager.feature.vault.components.UnlockVaultView
import com.Hrshd1eux.filemanager.testing.DeviceMatrix
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.runners.Enclosed
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Tier 2 multi-device responsive UI audit matrix.
 * Renders critical screens and dialogs across phones, landscape phones, foldables, tablets,
 * accessibility font scales (1.3x, 2.0x), dark theme, RTL layout direction, and tall/long locales.
 */
@RunWith(Enclosed::class)
class MultiDeviceResponsiveMatrixUiTest {

    abstract class BaseMatrixSuite(
        private val profileName: String,
        private val themeMode: ThemeMode = ThemeMode.LIGHT,
        private val fontScale: Float = 1.0f,
        private val isRtl: Boolean = false
    ) {
        @get:Rule
        val composeRule = createComposeRule()

        private fun audit(name: String) {
            assertAllRootsPassAudit(composeRule, name, profileName)
        }

        @Test
        fun homeScreen_passesAudit() {
            composeRule.setContent {
                ThemedTestContent(themeMode = themeMode, fontScale = fontScale, isRtl = isRtl) {
                    HomeScreen(
                        onNavigateToBrowser = { _, _ -> },
                        onNavigateToSearch = {},
                        onNavigateToSettings = {}
                    )
                }
            }
            audit("HomeScreen")
        }

        @Test
        fun selectionBottomBar_passesAudit() {
            composeRule.setContent {
                ThemedTestContent(themeMode = themeMode, fontScale = fontScale, isRtl = isRtl) {
                    SelectionBottomBar(
                        selectedCount = 3,
                        onMove = {},
                        onCopy = {},
                        onCompress = {},
                        onDelete = {},
                        onEncrypt = {},
                        onShare = {},
                        onRename = {},
                        onProperties = {}
                    )
                }
            }
            audit("SelectionBottomBar")
        }

        @Test
        fun deleteConfirmationDialog_passesAudit() {
            composeRule.setContent {
                ThemedTestContent(themeMode = themeMode, fontScale = fontScale, isRtl = isRtl) {
                    DeleteConfirmationDialog(
                        node = sampleFileNode("important_archive_backup.tar.gz", size = 128_000_000L),
                        onConfirmDelete = {},
                        onDismiss = {}
                    )
                }
            }
            audit("DeleteConfirmationDialog")
        }

        @Test
        fun compressDialog_passesAudit() {
            composeRule.setContent {
                ThemedTestContent(themeMode = themeMode, fontScale = fontScale, isRtl = isRtl) {
                    CompressDialog(
                        sources = listOf(sampleFileNode("a.pdf", size = 10_000L), sampleFileNode("b.pdf", size = 20_000L)),
                        defaultName = "ArchiveBundle.zip",
                        onConfirmCreate = { _, _, _ -> },
                        onDismiss = {}
                    )
                }
            }
            audit("CompressDialog")
        }

        @Test
        fun renameDialog_passesAudit() {
            composeRule.setContent {
                ThemedTestContent(themeMode = themeMode, fontScale = fontScale, isRtl = isRtl) {
                    RenameDialog(
                        node = sampleFileNode("quarterly_report_final_v2.pdf"),
                        onConfirmRename = {},
                        onDismiss = {}
                    )
                }
            }
            audit("RenameDialog")
        }

        @Test
        fun createFolderDialog_passesAudit() {
            composeRule.setContent {
                ThemedTestContent(themeMode = themeMode, fontScale = fontScale, isRtl = isRtl) {
                    CreateFolderDialog(
                        onConfirmCreate = {},
                        onDismiss = {}
                    )
                }
            }
            audit("CreateFolderDialog")
        }

        @Test
        fun settingsScreen_passesAudit() {
            composeRule.setContent {
                ThemedTestContent(themeMode = themeMode, fontScale = fontScale, isRtl = isRtl) {
                    SettingsScreen(
                        onNavigateBack = {},
                        onNavigateToPrivacy = {}
                    )
                }
            }
            audit("SettingsScreen")
        }

        @Test
        fun aboutScreen_passesAudit() {
            composeRule.setContent {
                ThemedTestContent(themeMode = themeMode, fontScale = fontScale, isRtl = isRtl) {
                    AboutScreen(onNavigateBack = {})
                }
            }
            audit("AboutScreen")
        }

        @Test
        fun trashScreen_passesAudit() {
            composeRule.setContent {
                ThemedTestContent(themeMode = themeMode, fontScale = fontScale, isRtl = isRtl) {
                    TrashScreen(onNavigateBack = {})
                }
            }
            audit("TrashScreen")
        }

        @Test
        fun unlockVaultView_passesAudit() {
            composeRule.setContent {
                ThemedTestContent(themeMode = themeMode, fontScale = fontScale, isRtl = isRtl) {
                    UnlockVaultView(
                        onUnlock = {},
                        isBiometricAvailable = true,
                        onUnlockWithBiometrics = {},
                        onDeleteVault = {}
                    )
                }
            }
            audit("UnlockVaultView")
        }

        @Test
        fun appLockOverlay_passesAudit() {
            val manager = AppLockManager(appContext())
            manager.setPin("1234", enableBiometrics = false)
            manager.lockApp()
            val settings = manager.settings.value

            composeRule.setContent {
                ThemedTestContent(themeMode = themeMode, fontScale = fontScale, isRtl = isRtl) {
                    AppLockOverlay(
                        appLockManager = manager,
                        settings = settings
                    )
                }
            }
            audit("AppLockOverlay")
        }

        @Test
        fun arcaDropScreen_passesAudit() {
            composeRule.setContent {
                ThemedTestContent(themeMode = themeMode, fontScale = fontScale, isRtl = isRtl) {
                    ArcaDropScreen(
                        autoStart = false,
                        onNavigateBack = {}
                    )
                }
            }
            audit("ArcaDropScreen")
        }

        @Test
        fun ftpServerScreen_passesAudit() {
            composeRule.setContent {
                ThemedTestContent(themeMode = themeMode, fontScale = fontScale, isRtl = isRtl) {
                    FtpServerScreen(onNavigateBack = {})
                }
            }
            audit("FtpServerScreen")
        }

        @Test
        fun securityCenterScreen_passesAudit() {
            composeRule.setContent {
                ThemedTestContent(themeMode = themeMode, fontScale = fontScale, isRtl = isRtl) {
                    SecurityCenterScreen(onNavigateBack = {})
                }
            }
            audit("SecurityCenterScreen")
        }
    }

    @RunWith(RobolectricTestRunner::class)
    @Config(sdk = [34], qualifiers = DeviceMatrix.SMALL_320x568)
    class Small320x568 : BaseMatrixSuite("small_320x568")

    @RunWith(RobolectricTestRunner::class)
    @Config(sdk = [34], qualifiers = DeviceMatrix.SMALL_360x640)
    class Small360x640 : BaseMatrixSuite("small_360x640")

    @RunWith(RobolectricTestRunner::class)
    @Config(sdk = [34], qualifiers = DeviceMatrix.MEDIUM_412x915)
    class Medium412x915 : BaseMatrixSuite("medium_412x915")

    @RunWith(RobolectricTestRunner::class)
    @Config(sdk = [34], qualifiers = DeviceMatrix.LARGE_448x998)
    class Large448x998 : BaseMatrixSuite("large_448x998")

    @RunWith(RobolectricTestRunner::class)
    @Config(sdk = [34], qualifiers = DeviceMatrix.LANDSCAPE_PHONE)
    class LandscapePhone : BaseMatrixSuite("landscape_844x390")

    @RunWith(RobolectricTestRunner::class)
    @Config(sdk = [34], qualifiers = DeviceMatrix.FOLDABLE_INNER_PORT)
    class FoldableInnerPort : BaseMatrixSuite("foldable_inner_720x840")

    @RunWith(RobolectricTestRunner::class)
    @Config(sdk = [34], qualifiers = DeviceMatrix.FOLDABLE_INNER_LAND)
    class FoldableInnerLand : BaseMatrixSuite("foldable_inner_840x720")

    @RunWith(RobolectricTestRunner::class)
    @Config(sdk = [34], qualifiers = DeviceMatrix.TABLET_PORT)
    class TabletPort : BaseMatrixSuite("tablet_800x1280")

    @RunWith(RobolectricTestRunner::class)
    @Config(sdk = [34], qualifiers = DeviceMatrix.TABLET_LAND)
    class TabletLand : BaseMatrixSuite("tablet_1280x800")

    @RunWith(RobolectricTestRunner::class)
    @Config(sdk = [34], qualifiers = DeviceMatrix.SMALL_360x640)
    class FontScale130Small : BaseMatrixSuite("fontscale_1_3_small", fontScale = 1.3f)

    @RunWith(RobolectricTestRunner::class)
    @Config(sdk = [34], qualifiers = DeviceMatrix.SMALL_360x640)
    class FontScale200Small : BaseMatrixSuite("fontscale_2_0_small", fontScale = 2.0f)

    @RunWith(RobolectricTestRunner::class)
    @Config(sdk = [34], qualifiers = DeviceMatrix.SMALL_DARK)
    class DarkThemeSmall : BaseMatrixSuite("small_dark", themeMode = ThemeMode.DARK)

    @RunWith(RobolectricTestRunner::class)
    @Config(sdk = [34], qualifiers = DeviceMatrix.SMALL_360x640)
    class RtlSmall : BaseMatrixSuite("small_rtl", isRtl = true)

    @RunWith(RobolectricTestRunner::class)
    @Config(sdk = [34], qualifiers = DeviceMatrix.SMALL_GERMAN)
    class GermanLocaleSmall : BaseMatrixSuite("locale_de_small")

    @RunWith(RobolectricTestRunner::class)
    @Config(sdk = [34], qualifiers = DeviceMatrix.SMALL_RUSSIAN)
    class RussianLocaleSmall : BaseMatrixSuite("locale_ru_small")

    @RunWith(RobolectricTestRunner::class)
    @Config(sdk = [34], qualifiers = DeviceMatrix.SMALL_HINDI)
    class HindiLocaleSmall : BaseMatrixSuite("locale_hi_small")

    @RunWith(RobolectricTestRunner::class)
    @Config(sdk = [34], qualifiers = DeviceMatrix.SMALL_TAMIL)
    class TamilLocaleSmall : BaseMatrixSuite("locale_ta_small")
}
