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
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import kotlinx.coroutines.test.StandardTestDispatcher
import com.Hrshd1eux.filemanager.R
import com.Hrshd1eux.filemanager.core.archive.model.ArchiveFormatOption
import com.Hrshd1eux.filemanager.core.archive.model.ArchiveIntegrityReport
import com.Hrshd1eux.filemanager.core.archive.model.ArchiveProperties
import com.Hrshd1eux.filemanager.core.archive.model.CompressionProfile
import com.Hrshd1eux.filemanager.core.operations.model.ConflictResolution
import com.Hrshd1eux.filemanager.core.operations.model.OperationProgress
import com.Hrshd1eux.filemanager.feature.apk.components.ApkInstallBottomSheet
import com.Hrshd1eux.filemanager.feature.archive.components.ArchiveAddItemsDialog
import com.Hrshd1eux.filemanager.feature.archive.components.ArchivePropertiesSheet
import com.Hrshd1eux.filemanager.feature.archive.components.ArchiveTestDialog
import com.Hrshd1eux.filemanager.feature.archive.components.CompressDialog
import com.Hrshd1eux.filemanager.feature.archive.components.ExtractOptionsBottomSheet
import com.Hrshd1eux.filemanager.feature.archive.components.PasswordGeneratorDialog
import com.Hrshd1eux.filemanager.feature.archive.components.PasswordPromptDialog
import com.Hrshd1eux.filemanager.feature.properties.BulkPropertiesSheet
import com.Hrshd1eux.filemanager.feature.properties.FilePropertiesSheet
import com.Hrshd1eux.filemanager.testing.DeviceMatrix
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = DeviceMatrix.MEDIUM_412x915)
class ArchiveAndPropertiesDialogsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun compressDialog_switchesModesValidatesAndCreatesArchive() {
        val sources = listOf(sampleFileNode("alpha.txt", size = 1024L), sampleFileNode("beta.txt", size = 2048L))
        var createdProfile: CompressionProfile? = null
        var createdName: String? = null
        var dismissed = false

        composeRule.setContent {
            ThemedTestContent {
                CompressDialog(
                    sources = sources,
                    defaultName = "bundle.zip",
                    destinationDirectory = "/storage/emulated/0/Download",
                    onConfirmCreate = { profile, name, _ ->
                        createdProfile = profile
                        createdName = name
                    },
                    onDismiss = { dismissed = true }
                )
            }
        }

        composeRule.onNodeWithText(str(R.string.compress_dialog_title)).assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "CompressDialog_Simple", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText("Advanced").performClick()
        composeRule.onNodeWithText("Method (7Z)").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "CompressDialog_Advanced", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText(str(R.string.compress_button_create)).assertIsEnabled().performClick()
        assertNotNull(createdProfile)
        assertEquals(ArchiveFormatOption.SEVEN_Z, createdProfile?.format)
        assertEquals("bundle.7z", createdName)

        composeRule.onNodeWithText(str(R.string.action_cancel)).performClick()
        assertTrue(dismissed)
    }

    @Test
    fun extractOptionsBottomSheet_expandsAdvancedAndExtracts() {
        var subfolderChoice: Pair<ConflictResolution, Boolean>? = null
        var hereChoice: Pair<ConflictResolution, Boolean>? = null
        var customChoice: Pair<ConflictResolution, Boolean>? = null

        composeRule.setContent {
            ThemedTestContent {
                ExtractOptionsBottomSheet(
                    archiveName = "photos.zip",
                    isSelective = false,
                    onExtractToSubfolder = { res, verify -> subfolderChoice = res to verify },
                    onExtractHere = { res, verify -> hereChoice = res to verify },
                    onExtractToCustom = { res, verify -> customChoice = res to verify },
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithText(str(R.string.extract_dialog_title)).assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "ExtractOptionsBottomSheet", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText(str(R.string.extract_advanced_title)).performModalSheetClick()
        composeRule.onNodeWithText(str(R.string.extract_conflict_overwrite)).performModalSheetClick()
        composeRule.onNodeWithText(str(R.string.extract_verify_integrity)).performModalSheetClick()

        composeRule.onNodeWithText(str(R.string.extract_to_subfolder_title, "photos")).performModalSheetClick()
        assertEquals(ConflictResolution.OVERWRITE to true, subfolderChoice)

        composeRule.onNodeWithText(str(R.string.extract_here_title)).performModalSheetClick()
        assertEquals(ConflictResolution.OVERWRITE to true, hereChoice)

        composeRule.onNodeWithText(str(R.string.extract_custom_title)).performModalSheetClick()
        assertEquals(ConflictResolution.OVERWRITE to true, customChoice)
    }

    @Test
    fun passwordPromptDialog_validatesEmptyAndUnlocks() {
        var unlockedPassword: String? = null
        var dismissed = false

        composeRule.setContent {
            ThemedTestContent {
                PasswordPromptDialog(
                    archiveName = "vault.7z",
                    onUnlock = { unlockedPassword = String(it) },
                    onDismiss = { dismissed = true }
                )
            }
        }

        composeRule.onNodeWithText("Password Required").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "PasswordPromptDialog", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText("Unlock").performClick()
        composeRule.onNodeWithText("Password cannot be empty").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Show password").performClick()
        composeRule.onNodeWithText("Password").performTextInput("hunter2!")
        composeRule.onNodeWithText("Unlock").performClick()
        assertEquals("hunter2!", unlockedPassword)

        composeRule.onNodeWithText("Cancel").performClick()
        assertTrue(dismissed)
    }

    @Test
    fun passwordGeneratorDialog_generatesCopiesAndUsesPassword() {
        var usedPassword: String? = null
        var dismissed = false

        composeRule.setContent {
            ThemedTestContent {
                PasswordGeneratorDialog(
                    initialLength = 20,
                    onDismiss = { dismissed = true },
                    onUsePassword = { usedPassword = it }
                )
            }
        }

        composeRule.onNodeWithText("Generate Password").assertIsDisplayed()
        composeRule.onNodeWithText("[ 20 ]").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "PasswordGeneratorDialog", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText("Generate").performClick()
        composeRule.onNodeWithText("Copy").performClick()
        composeRule.onNodeWithText("Copied!").assertIsDisplayed()

        composeRule.onNodeWithText("Use Password").performClick()
        assertNotNull(usedPassword)
        assertEquals(20, usedPassword?.length)
        assertTrue(dismissed)
    }

    @Test
    fun archiveAddItemsDialog_selectsFileAndConfirms() {
        val root = tempFolder.newFolder("addItemsRoot")
        tempFileWithContent(root, "doc1.txt", "abc")
        tempFileWithContent(root, "doc2.txt", "def")
        val provider = FakeStorageProvider(root)
        var addedFiles: List<File>? = null
        var dismissed = false

        composeRule.setContent {
            ThemedTestContent {
                ArchiveAddItemsDialog(
                    storageProvider = provider,
                    onItemsSelected = { addedFiles = it },
                    onDismiss = { dismissed = true }
                )
            }
        }

        composeRule.waitUntil(15_000) {
            composeRule.onAllNodesWithText("doc1.txt").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Select Items to Add").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "ArchiveAddItemsDialog", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText("doc1.txt").performClick()
        composeRule.onNodeWithText("Add (1)").assertIsEnabled().performClick()
        assertEquals(listOf("doc1.txt"), addedFiles?.map { it.name })

        composeRule.onNodeWithText("Cancel").performModalSheetClick()
        assertTrue(dismissed)
    }

    @Test
    fun archiveTestDialog_rendersPassedAndFailedReports() {
        var dismissed = false
        val passedReport = ArchiveIntegrityReport(
            archiveName = "backup.7z",
            totalEntries = 12,
            verifiedEntries = 12,
            corruptedEntries = emptyList(),
            elapsedMs = 45L
        )

        composeRule.setContent {
            ThemedTestContent {
                ArchiveTestDialog(
                    archiveName = "backup.7z",
                    isTesting = false,
                    progress = null,
                    report = passedReport,
                    onCancel = {},
                    onDismiss = { dismissed = true }
                )
            }
        }

        composeRule.onNodeWithText("Archive appears valid").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "ArchiveTestDialog_Passed", DeviceMatrix.MEDIUM_412x915)
        composeRule.onNodeWithText("Close").performClick()
        assertTrue(dismissed)
    }

    @Test
    fun archiveTestDialog_rendersTestingProgressAndCancels() {
        var cancelled = false
        composeRule.setContent {
            ThemedTestContent {
                ArchiveTestDialog(
                    archiveName = "large.7z",
                    isTesting = true,
                    progress = OperationProgress(
                        bytesProcessed = 250L,
                        totalBytes = 1000L,
                        filesProcessed = 3,
                        totalFiles = 10,
                        currentFileName = "data/file3.bin"
                    ),
                    report = null,
                    onCancel = { cancelled = true },
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithText("Testing large.7z").assertIsDisplayed()
        composeRule.onNodeWithText("data/file3.bin").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "ArchiveTestDialog_Testing", DeviceMatrix.MEDIUM_412x915)
        composeRule.onNodeWithText("Cancel").performClick()
        assertTrue(cancelled)
    }

    @Test
    fun archiveTestDialog_rendersCorruptedReport() {
        val corruptedReport = ArchiveIntegrityReport(
            archiveName = "broken.zip",
            totalEntries = 5,
            verifiedEntries = 3,
            corruptedEntries = listOf("bad_a.jpg", "bad_b.pdf"),
            elapsedMs = 120L
        )

        composeRule.setContent {
            ThemedTestContent {
                ArchiveTestDialog(
                    archiveName = "broken.zip",
                    isTesting = false,
                    progress = null,
                    report = corruptedReport,
                    onCancel = {},
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithText("Archive is damaged or corrupted").assertIsDisplayed()
        composeRule.onNodeWithText("• bad_a.jpg").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "ArchiveTestDialog_Corrupted", DeviceMatrix.MEDIUM_412x915)
    }

    @Test
    fun archivePropertiesSheet_displaysBadgesAndTriggersVerify() {
        var verified = false
        val props = ArchiveProperties(
            archiveName = "secure_backup.7z",
            archivePath = "/storage/emulated/0/Download/secure_backup.7z",
            totalFiles = 24,
            totalFolders = 3,
            uncompressedSize = 10_000_000L,
            compressedSize = 3_500_000L,
            lastModified = 1_735_000_000_000L,
            formatDisplayName = "7Z",
            compressionMethod = "LZMA2",
            isEncrypted = true,
            encryptionDetails = "AES-256",
            isSolid = true,
            isSplit = true,
            splitVolumeCount = 3,
            comment = "Encrypted snapshot"
        )

        composeRule.setContent {
            ThemedTestContent {
                ArchivePropertiesSheet(
                    properties = props,
                    onDismiss = {},
                    onVerifyChecksums = { verified = true }
                )
            }
        }

        composeRule.onNodeWithText("secure_backup.7z").assertIsDisplayed()
        composeRule.onNodeWithText("AES-256").assertIsDisplayed()
        composeRule.onNodeWithText("Solid Block").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "ArchivePropertiesSheet", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText("Verify File Integrity & Checksums").performModalSheetClick()
        assertTrue(verified)
    }

    @Test
    fun filePropertiesSheet_rendersFileMetadataAndActions() {
        val node = sampleFileNode(
            name = "architecture.pdf",
            size = 45_678L,
            mimeType = "application/pdf"
        )

        composeRule.setContent {
            ThemedTestContent {
                FilePropertiesSheet(
                    node = node,
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithText("architecture.pdf").assertIsDisplayed()
        composeRule.onNodeWithText("Copy Full Path").assertIsDisplayed()
        composeRule.onNodeWithText("Open with").assertIsDisplayed()
        composeRule.onNodeWithText("Share").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "FilePropertiesSheet", DeviceMatrix.MEDIUM_412x915)
    }

    @Test
    fun bulkPropertiesSheet_rendersAggregateCountsAndSizes() {
        val dir = tempFolder.newFolder("bulkDir")
        val f1 = tempFileWithContent(dir, "one.txt", "hello")
        val f2 = tempFileWithContent(dir, "two.txt", "world!")
        val nodes = listOf(
            sampleFileNode(f1.name, f1.absolutePath, f1.length()),
            sampleFileNode(f2.name, f2.absolutePath, f2.length())
        )

        composeRule.setContent {
            ThemedTestContent {
                BulkPropertiesSheet(
                    nodes = nodes,
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithText("2 Selected Items").assertIsDisplayed()
        composeRule.onNodeWithText("2 files, 0 folders").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "BulkPropertiesSheet", DeviceMatrix.MEDIUM_412x915)
    }

    @Test
    fun apkInstallBottomSheet_handlesCorruptApkGracefully() {
        val corruptApk = tempFileWithContent(tempFolder.root, "corrupt_app.apk", "NOT AN APK")
        val ioDispatcher = StandardTestDispatcher()
        var dismissed = false

        composeRule.setContent {
            ThemedTestContent {
                ApkInstallBottomSheet(
                    apkFile = corruptApk,
                    onDismiss = { dismissed = true },
                    ioDispatcher = ioDispatcher
                )
            }
        }

        composeRule.onNodeWithText("Analyzing package metadata…").assertIsDisplayed()
        ioDispatcher.scheduler.advanceUntilIdle()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Package Inspection Failed").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "ApkInstallBottomSheet_Failed", DeviceMatrix.MEDIUM_412x915)
        composeRule.onNodeWithText("Cancel").performModalSheetClick()
        assertTrue(dismissed)
    }
}
