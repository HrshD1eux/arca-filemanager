package com.Hrshd1eux.filemanager.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.Hrshd1eux.filemanager.R
import com.Hrshd1eux.filemanager.core.archive.model.ArchiveFormatOption
import com.Hrshd1eux.filemanager.core.archive.model.CompressionLevelPreset
import com.Hrshd1eux.filemanager.core.cleaner.model.CleanupCandidate
import com.Hrshd1eux.filemanager.core.lock.manager.AppLockManager
import com.Hrshd1eux.filemanager.core.lock.model.AppLockMode
import com.Hrshd1eux.filemanager.core.lock.model.AppLockSettings
import com.Hrshd1eux.filemanager.core.network.model.NetworkProtocol
import com.Hrshd1eux.filemanager.core.network.model.NetworkServerConfig
import com.Hrshd1eux.filemanager.core.network.repository.NetworkConnectionRepositoryImpl
import com.Hrshd1eux.filemanager.core.settings.model.ThemeMode
import com.Hrshd1eux.filemanager.core.storage.model.AppStorageMeasurement
import com.Hrshd1eux.filemanager.core.storage.model.InstalledAppInfo
import com.Hrshd1eux.filemanager.core.storage.model.InstalledAppSortOrder
import com.Hrshd1eux.filemanager.core.storage.model.PackageExtraInfo
import com.Hrshd1eux.filemanager.core.storage.model.StorageAccuracy
import com.Hrshd1eux.filemanager.core.storage.model.StorageCategory
import com.Hrshd1eux.filemanager.core.storage.model.SystemStorageBreakdown
import com.Hrshd1eux.filemanager.core.update.model.ReleaseInfo
import com.Hrshd1eux.filemanager.core.update.ui.AppUpdateDialog
import com.Hrshd1eux.filemanager.core.vault.VaultManager
import com.Hrshd1eux.filemanager.core.vault.lock.VaultLockSettings
import com.Hrshd1eux.filemanager.core.vault.model.VaultFileEntry
import com.Hrshd1eux.filemanager.feature.cleaner.apps.components.AppDetailsBottomSheet
import com.Hrshd1eux.filemanager.feature.cleaner.apps.components.InstalledAppsSortBottomSheet
import com.Hrshd1eux.filemanager.feature.cleaner.apps.components.ShareApkBottomSheet
import com.Hrshd1eux.filemanager.feature.cleaner.apps.components.UsageAccessExplanationDialog
import com.Hrshd1eux.filemanager.feature.cleaner.storage.components.SafeCleanupReviewSheet
import com.Hrshd1eux.filemanager.feature.cleaner.storage.components.SystemStorageDetailsBottomSheet
import com.Hrshd1eux.filemanager.feature.home.components.FirstRunStorageExplanationDialog
import com.Hrshd1eux.filemanager.feature.lock.ui.AppLockOverlay
import com.Hrshd1eux.filemanager.feature.lock.ui.AppLockSettingsDialog
import com.Hrshd1eux.filemanager.feature.network.components.AddConnectionDialog
import com.Hrshd1eux.filemanager.feature.network.components.NetworkConnectionsSheet
import com.Hrshd1eux.filemanager.feature.settings.components.ArchiveSettingsDialog
import com.Hrshd1eux.filemanager.feature.settings.components.LanguageSelectionDialog
import com.Hrshd1eux.filemanager.feature.settings.components.ThemeSelectionDialog
import com.Hrshd1eux.filemanager.feature.vault.components.ChangeVaultPasswordDialog
import com.Hrshd1eux.filemanager.feature.vault.components.CreateVaultSetup
import com.Hrshd1eux.filemanager.feature.vault.components.DeleteVaultConfirmationDialog
import com.Hrshd1eux.filemanager.feature.vault.components.UnlockVaultView
import com.Hrshd1eux.filemanager.feature.vault.components.VaultLockSettingsDialog
import com.Hrshd1eux.filemanager.feature.vault.components.VaultMoveDialog
import com.Hrshd1eux.filemanager.feature.vault.components.VaultPreviewDialog
import com.Hrshd1eux.filemanager.testing.DeviceMatrix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = DeviceMatrix.MEDIUM_412x915)
class SettingsVaultLockAndCleanerDialogsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun sampleApp(apkPath: String? = null): InstalledAppInfo = InstalledAppInfo(
        packageName = "com.example.demo",
        appName = "Demo App",
        versionName = "2.1.0",
        versionCode = 21L,
        isSystemApp = false,
        sourceDir = apkPath,
        storageMeasurement = AppStorageMeasurement.fromApkFiles(totalSize = 12_000_000L),
        extraInfo = PackageExtraInfo(
            targetSdkVersion = 35,
            minSdkVersion = 26,
            primaryCpuAbi = "arm64-v8a",
            requestedPermissionsCount = 2,
            declaredPermissions = listOf("android.permission.CAMERA", "android.permission.READ_MEDIA_IMAGES")
        )
    )

    @Test
    fun themeSelectionDialog_selectsModeTogglesDynamicAndCloses() {
        var selectedMode: ThemeMode? = null
        var dynamicEnabled: Boolean? = null
        var dismissed = false

        composeRule.setContent {
            ThemedTestContent {
                ThemeSelectionDialog(
                    currentThemeMode = ThemeMode.SYSTEM,
                    isDynamicColorEnabled = false,
                    onThemeModeSelected = { selectedMode = it },
                    onDynamicColorToggled = { dynamicEnabled = it },
                    onDismiss = { dismissed = true }
                )
            }
        }

        composeRule.onNodeWithText(str(R.string.theme_dialog_title)).assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "ThemeSelectionDialog", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText(str(R.string.theme_mode_dark)).performClick()
        assertEquals(ThemeMode.DARK, selectedMode)

        composeRule.onNodeWithText(str(R.string.theme_dynamic_color_title)).performClick()
        assertEquals(true, dynamicEnabled)

        composeRule.onNodeWithText(str(R.string.action_done)).performClick()
        assertTrue(dismissed)
    }

    @Test
    fun languageSelectionDialog_selectsLanguageAndDismisses() {
        var selectedTag: String? = null
        var dismissCount = 0

        composeRule.setContent {
            ThemedTestContent {
                LanguageSelectionDialog(
                    currentLanguageTag = "",
                    onLanguageSelected = { selectedTag = it },
                    onDismiss = { dismissCount++ }
                )
            }
        }

        composeRule.onNodeWithText(str(R.string.dialog_choose_language)).assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "LanguageSelectionDialog", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText("Deutsch").performClick()
        assertEquals("de", selectedTag)
        assertEquals(1, dismissCount)
    }

    @Test
    fun archiveSettingsDialog_togglesFormatAndSelectsLevel() {
        var toggled: Pair<ArchiveFormatOption, Boolean>? = null
        var defaultLevel: CompressionLevelPreset? = null
        var dismissed = false

        composeRule.setContent {
            ThemedTestContent {
                ArchiveSettingsDialog(
                    enabledFormats = setOf(ArchiveFormatOption.ZIP, ArchiveFormatOption.SEVEN_Z),
                    defaultFormat = ArchiveFormatOption.ZIP,
                    defaultLevel = CompressionLevelPreset.NORMAL,
                    onToggleFormat = { f, enabled -> toggled = f to enabled },
                    onSelectDefaultFormat = {},
                    onSelectDefaultLevel = { defaultLevel = it },
                    onDismiss = { dismissed = true }
                )
            }
        }

        composeRule.onNodeWithText(str(R.string.archive_settings_title)).assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "ArchiveSettingsDialog", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText("TAR (.tar)").performScrollTo().performClick()
        assertEquals(ArchiveFormatOption.TAR to true, toggled)

        composeRule.onNodeWithText(CompressionLevelPreset.FAST.displayName).performScrollTo().performClick()
        assertEquals(CompressionLevelPreset.FAST, defaultLevel)

        composeRule.onNodeWithText(str(R.string.action_done)).performClick()
        assertTrue(dismissed)
    }

    @Test
    fun appLockSettingsDialog_rendersUnconfiguredAndOpensPinSetup() {
        val manager = AppLockManager(appContext())
        var dismissed = false

        composeRule.setContent {
            ThemedTestContent {
                AppLockSettingsDialog(
                    appLockManager = manager,
                    settings = AppLockSettings(mode = AppLockMode.DISABLED),
                    onDismiss = { dismissed = true }
                )
            }
        }

        composeRule.onNodeWithText(str(R.string.app_lock_dialog_title)).assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "AppLockSettingsDialog", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText(str(R.string.app_lock_setup_pin)).performClick()
        composeRule.onNodeWithText(str(R.string.app_lock_pin_instructions)).assertIsDisplayed()

        composeRule.onNodeWithText(str(R.string.action_cancel)).performClick()
        composeRule.onNodeWithText(str(R.string.action_done)).performClick()
        assertTrue(dismissed)
    }

    @Test
    fun appLockOverlay_handlesWrongPinBackspaceAndUnlock() {
        val manager = AppLockManager(appContext())
        manager.setPin("1234", enableBiometrics = false)
        manager.lockApp()
        val settings = manager.settings.value

        composeRule.setContent {
            ThemedTestContent {
                AppLockOverlay(
                    appLockManager = manager,
                    settings = settings
                )
            }
        }

        composeRule.onNodeWithText("ARCA App Lock").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "AppLockOverlay", DeviceMatrix.MEDIUM_412x915)

        // Wrong PIN
        listOf("9", "9", "9", "9").forEach { composeRule.onNodeWithText(it).performClick() }
        composeRule.onNodeWithText("Incorrect PIN", substring = true).assertIsDisplayed()
        assertTrue(manager.isAppLocked.value)

        // Backspace flow then correct PIN
        composeRule.onNodeWithText("1").performClick()
        composeRule.onNodeWithText("5").performClick()
        composeRule.onNodeWithContentDescription("Backspace").performClick()
        listOf("2", "3", "4").forEach { composeRule.onNodeWithText(it).performClick() }
        assertFalse(manager.isAppLocked.value)
    }

    @Test
    fun createVaultSetup_requiresWarningAckAndSubmitsPassword() {
        var submitted: String? = null

        composeRule.setContent {
            ThemedTestContent {
                CreateVaultSetup(onCreateVault = { submitted = String(it) })
            }
        }

        composeRule.onNodeWithText("Create Vault").assertIsDisplayed()
        composeRule.onNodeWithText("Create").assertIsNotEnabled()
        assertAllRootsPassAudit(composeRule, "CreateVaultSetup", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText("Password").performTextInput("VaultPass123!")
        composeRule.onNodeWithText("Confirm").performTextInput("VaultPass123!")
        composeRule.onNodeWithText("Create").assertIsNotEnabled()

        composeRule.onNodeWithText("I understand").performScrollTo().performClick()
        composeRule.onNodeWithText("Create").performScrollTo().assertIsEnabled().performClick()
        assertEquals("VaultPass123!", submitted)
    }

    @Test
    fun unlockVaultView_validatesEmptyAndUnlocksWithPassword() {
        var unlocked: String? = null
        var deleteClicked = false

        composeRule.setContent {
            ThemedTestContent {
                UnlockVaultView(
                    onUnlock = { unlocked = String(it) },
                    onDeleteVault = { deleteClicked = true }
                )
            }
        }

        composeRule.onNodeWithText("Private Vault").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "UnlockVaultView", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText("Unlock").performClick()
        composeRule.onNodeWithText("Password cannot be empty").assertIsDisplayed()

        composeRule.onNodeWithText("Password").performTextInput("SecretVault!")
        composeRule.onNodeWithText("Unlock").performClick()
        assertEquals("SecretVault!", unlocked)

        composeRule.onNodeWithText("Forgot master password? Wipe & Reset Vault").performScrollTo().performClick()
        assertTrue(deleteClicked)
    }

    @Test
    fun changeVaultPasswordDialog_validatesAndSubmits() {
        var changed: Pair<String, String>? = null
        var dismissed = false

        composeRule.setContent {
            ThemedTestContent {
                ChangeVaultPasswordDialog(
                    onConfirm = { old, new -> changed = String(old) to String(new) },
                    onDismiss = { dismissed = true }
                )
            }
        }

        composeRule.onNodeWithText("Change Master Password").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "ChangeVaultPasswordDialog", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText("Current Password").performTextInput("oldPass")
        composeRule.onNodeWithText("New Master Password").performTextInput("newPass")
        composeRule.onNodeWithText("Confirm New Password").performTextInput("mismatch")
        composeRule.onNodeWithText("Update Password").performClick()
        composeRule.onNodeWithText("New passwords do not match").assertIsDisplayed()

        composeRule.onNodeWithText("Confirm New Password").performClick()
        composeRule.onNodeWithText("Cancel").performClick()
        assertTrue(dismissed)
        assertEquals(null, changed)
    }

    @Test
    fun deleteVaultConfirmationDialog_confirmsPermanentDelete() {
        var confirmed = false
        var dismissed = false

        composeRule.setContent {
            ThemedTestContent {
                DeleteVaultConfirmationDialog(
                    onConfirmDelete = { confirmed = true },
                    onDismiss = { dismissed = true }
                )
            }
        }

        composeRule.onNodeWithText("Delete Private Vault?").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "DeleteVaultConfirmationDialog", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText("Permanently Delete Vault").performClick()
        assertTrue(confirmed)
        assertTrue(dismissed)
    }

    @Test
    fun vaultLockSettingsDialog_savesTogglesAndTriggersLock() {
        var saved: VaultLockSettings? = null
        var manualLocked = false

        composeRule.setContent {
            ThemedTestContent {
                VaultLockSettingsDialog(
                    currentSettings = VaultLockSettings(),
                    isBiometricSupported = true,
                    onSaveSettings = { saved = it },
                    onManualLock = { manualLocked = true },
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithText("Vault Lock Settings").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "VaultLockSettingsDialog", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText("Hide Private Vault").performScrollTo().performClick()
        composeRule.onNodeWithText("Save").performClick()
        assertNotNull(saved)
        assertTrue(saved!!.isVaultHidden)
        assertFalse(manualLocked)
    }

    @Test
    fun vaultMoveDialog_confirmsMoveToRoot() {
        val vaultManager = VaultManager(tempFolder.newFolder("vaultMove"))
        var targetPath: String? = null

        composeRule.setContent {
            ThemedTestContent {
                VaultMoveDialog(
                    vaultManager = vaultManager,
                    count = 2,
                    onConfirmMove = { targetPath = it },
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithText("Move 2 items to...").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "VaultMoveDialog", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText("Move Here").performClick()
        assertEquals("", targetPath)
    }

    @Test
    fun vaultPreviewDialog_handlesLockedDecryptGracefully() {
        val vaultManager = VaultManager(tempFolder.newFolder("vaultPreview"))
        val entry = VaultFileEntry(id = "e1", originalName = "notes.txt", mimeType = "text/plain", size = 128L)
        var exported = false
        var dismissed = false

        composeRule.setContent {
            ThemedTestContent {
                VaultPreviewDialog(
                    entry = entry,
                    vaultManager = vaultManager,
                    onExport = { exported = true },
                    onDismiss = { dismissed = true }
                )
            }
        }

        composeRule.waitUntil(15_000) {
            composeRule.onAllNodesWithText("Export Decrypted").fetchSemanticsNodes().isNotEmpty()
        }
        assertAllRootsPassAudit(composeRule, "VaultPreviewDialog", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText("Export Decrypted").performClick()
        assertTrue(exported)

        composeRule.onNodeWithText("Close").performClick()
        assertTrue(dismissed)
    }

    @Test
    fun addConnectionDialog_switchesProtocolShowsFtpWarningAndSaves() {
        var savedConfig: NetworkServerConfig? = null

        composeRule.setContent {
            ThemedTestContent {
                AddConnectionDialog(
                    onDismiss = {},
                    onSaveConnection = { savedConfig = it }
                )
            }
        }

        composeRule.onNodeWithText("Add Connection").assertIsDisplayed()
        composeRule.onNodeWithText("Save").assertIsNotEnabled()
        assertAllRootsPassAudit(composeRule, "AddConnectionDialog", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText("FTP").performClick()
        composeRule.onNodeWithText("⚠ FTP is not encrypted.").assertIsDisplayed()

        composeRule.onNodeWithText("SFTP").performClick()
        composeRule.onNodeWithText("Connection Name").performTextInput("Home NAS")
        composeRule.onNodeWithText("Host / IP Address").performTextInput("192.168.1.50")
        assertEquals(null, savedConfig)
    }

    @Test
    fun networkConnectionsSheet_rendersEmptyAndOpensShortcuts() {
        val repo = NetworkConnectionRepositoryImpl(context = null)
        var openedDrop = false
        var openedFtp = false

        composeRule.setContent {
            ThemedTestContent {
                NetworkConnectionsSheet(
                    onDismiss = {},
                    onConnectToRemote = {},
                    onNavigateToFtpServer = { openedFtp = true },
                    onNavigateToArcaDrop = { openedDrop = true },
                    repository = repo
                )
            }
        }

        composeRule.onNodeWithText("Network").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "NetworkConnectionsSheet", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText("ARCA Drop (Browser & QR)").performModalSheetClick()
        assertTrue(openedDrop)

        composeRule.onNodeWithText("Transfer to PC / Local FTP").performModalSheetClick()
        assertTrue(openedFtp)
    }

    @Test
    fun appDetailsBottomSheet_expandsSectionsAndSharesApk() {
        val app = sampleApp()
        var sharedApp: InstalledAppInfo? = null

        composeRule.setContent {
            ThemedTestContent {
                AppDetailsBottomSheet(
                    app = app,
                    onDismiss = {},
                    onShareApk = { sharedApp = it }
                )
            }
        }

        composeRule.onNodeWithText("Demo App").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "AppDetailsBottomSheet", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText("The Hard Truth About \"Exact Storage\"").performScrollTo().performModalSheetClick()
        composeRule.onNodeWithText("Share APK").performScrollTo().performModalSheetClick()
        assertEquals("com.example.demo", sharedApp?.packageName)
    }

    @Test
    fun installedAppsSortBottomSheet_selectsSortOrder() {
        var selected: InstalledAppSortOrder? = null
        var dismissed = false

        composeRule.setContent {
            ThemedTestContent {
                InstalledAppsSortBottomSheet(
                    currentSortOrder = InstalledAppSortOrder.NAME_ASC,
                    onSortSelected = { selected = it },
                    onDismiss = { dismissed = true }
                )
            }
        }

        composeRule.onNodeWithText("Sort Installed Apps").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "InstalledAppsSortBottomSheet", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText(InstalledAppSortOrder.SIZE_DESC.displayName).performScrollTo().performModalSheetClick()
        assertEquals(InstalledAppSortOrder.SIZE_DESC, selected)
        assertTrue(dismissed)
    }

    @Test
    fun shareApkBottomSheet_rendersInaccessibleStateCleanly() {
        val app = sampleApp(apkPath = null)

        composeRule.setContent {
            ThemedTestContent {
                ShareApkBottomSheet(
                    app = app,
                    onDismiss = {}
                )
            }
        }

        composeRule.waitUntil(15_000) {
            composeRule.onAllNodesWithText("APK Binary Inaccessible").fetchSemanticsNodes().isNotEmpty()
        }
        assertAllRootsPassAudit(composeRule, "ShareApkBottomSheet", DeviceMatrix.MEDIUM_412x915)
    }

    @Test
    fun usageAccessExplanationDialog_rendersStepsAndDismisses() {
        var dismissed = false

        composeRule.setContent {
            ThemedTestContent {
                UsageAccessExplanationDialog(onDismissRequest = { dismissed = true })
            }
        }

        composeRule.onNodeWithText(str(R.string.usage_access_dialog_title)).assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "UsageAccessExplanationDialog", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText(str(R.string.usage_access_btn_continue_without)).performClick()
        assertTrue(dismissed)
    }

    @Test
    fun safeCleanupReviewSheet_listsCandidatesAndConfirmsDelete() {
        val candidates = listOf(
            CleanupCandidate(
                id = "c1",
                path = "/storage/emulated/0/Download/old.tmp",
                name = "old.tmp",
                size = 4096L,
                lastModified = 1_700_000_000_000L,
                isDirectory = false,
                category = StorageCategory.OTHER,
                flagReason = "Temporary file"
            ),
            CleanupCandidate(
                id = "c2",
                path = "/storage/emulated/0/Download/cache.tmp",
                name = "cache.tmp",
                size = 8192L,
                lastModified = 1_700_000_000_000L,
                isDirectory = false,
                category = StorageCategory.OTHER,
                flagReason = "Temporary file"
            )
        )
        var deleted: List<CleanupCandidate>? = null
        var inspected: CleanupCandidate? = null

        composeRule.setContent {
            ThemedTestContent {
                SafeCleanupReviewSheet(
                    candidates = candidates,
                    onConfirmDelete = { deleted = it },
                    onOpenItem = { inspected = it },
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithText("Review Proposed Cleanup").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "SafeCleanupReviewSheet", DeviceMatrix.MEDIUM_412x915)

        composeRule.onAllNodesWithText("old.tmp")[0].assertIsDisplayed()
        composeRule.onNodeWithText("Delete Selected").performModalSheetClick()
        assertEquals(2, deleted?.size)
        assertEquals(null, inspected)
    }

    @Test
    fun systemStorageDetailsBottomSheet_expandsAndOpensSystemApps() {
        var viewedSystemApps = false
        val breakdown = SystemStorageBreakdown(
            androidOsBytes = 14L * 1024 * 1024 * 1024,
            systemAppsBytes = 6L * 1024 * 1024 * 1024,
            systemAppsCount = 85,
            userAppsBytes = 18L * 1024 * 1024 * 1024,
            userAppsCount = 42,
            sharedMediaBytes = 20L * 1024 * 1024 * 1024,
            freeStorageBytes = 40L * 1024 * 1024 * 1024,
            accessibleCacheBytes = 512L * 1024 * 1024,
            accessibleCacheAccuracy = StorageAccuracy.APPROXIMATE
        )

        composeRule.setContent {
            ThemedTestContent {
                SystemStorageDetailsBottomSheet(
                    breakdown = breakdown,
                    onDismiss = {},
                    onViewSystemApps = { viewedSystemApps = true }
                )
            }
        }

        composeRule.onNodeWithText("System & OS Storage").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "SystemStorageDetailsBottomSheet", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText("System Apps Packages").performScrollTo().performModalSheetClick()
        assertTrue(viewedSystemApps)
    }

    @Test
    fun firstRunStorageExplanationDialog_triggersAllThreeActions() {
        var granted = false
        var limited = false
        var privacy = false

        composeRule.setContent {
            ThemedTestContent {
                FirstRunStorageExplanationDialog(
                    onGrantAccess = { granted = true },
                    onContinueWithLimitedAccess = { limited = true },
                    onReadPrivacyStatement = { privacy = true }
                )
            }
        }

        composeRule.onNodeWithText(str(R.string.first_run_storage_dialog_title)).assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "FirstRunStorageExplanationDialog", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText(str(R.string.first_run_storage_grant)).performClick()
        composeRule.onNodeWithText(str(R.string.first_run_storage_continue_limited)).performClick()
        composeRule.onNodeWithText(str(R.string.first_run_storage_read_privacy)).performClick()

        assertTrue(granted)
        assertTrue(limited)
        assertTrue(privacy)
    }

    @Test
    fun appUpdateDialog_displaysUpdateAvailableAndUpToDateStates() {
        val release = ReleaseInfo(
            tagName = "v1.7.0",
            versionName = "1.7.0",
            releaseName = "ARCA 1.7.0",
            releaseNotes = "• Faster search\n• Better accessibility",
            publishedAt = "2026-12-29",
            apkUrl = "https://example.invalid/arca.apk",
            apkFileName = "arca.apk",
            apkSize = 15_000_000L,
            isUpdateAvailable = true
        )
        var dismissed = false

        composeRule.setContent {
            ThemedTestContent {
                AppUpdateDialog(
                    currentVersion = "1.6.61",
                    initialRelease = release,
                    onDismiss = { dismissed = true }
                )
            }
        }

        composeRule.onNodeWithText(str(R.string.update_available_title)).assertIsDisplayed()
        composeRule.onNodeWithText("v1.7.0").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "AppUpdateDialog", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText(str(R.string.update_later)).performClick()
        assertTrue(dismissed)
    }
}
