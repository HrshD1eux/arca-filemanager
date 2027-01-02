package com.Hrshd1eux.filemanager.ui

import android.graphics.Bitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.Hrshd1eux.filemanager.R
import com.Hrshd1eux.filemanager.core.drop.server.ArcaDropManager
import com.Hrshd1eux.filemanager.core.network.model.NetworkAuthType
import com.Hrshd1eux.filemanager.core.network.model.NetworkProtocol
import com.Hrshd1eux.filemanager.core.network.model.NetworkServerConfig
import com.Hrshd1eux.filemanager.core.operations.model.ConflictResolution
import com.Hrshd1eux.filemanager.feature.archive.components.ExtractOptionsBottomSheet
import com.Hrshd1eux.filemanager.feature.browser.components.DestinationPickerDialog
import com.Hrshd1eux.filemanager.feature.browser.components.StorageNodeGridItem
import com.Hrshd1eux.filemanager.feature.drop.ArcaDropScreen
import com.Hrshd1eux.filemanager.feature.drop.ArcaDropViewModel
import com.Hrshd1eux.filemanager.feature.ftp.FtpServerScreen
import com.Hrshd1eux.filemanager.feature.network.NetworkStorageScreen
import com.Hrshd1eux.filemanager.feature.network.components.AddConnectionDialog
import com.Hrshd1eux.filemanager.core.network.repository.NetworkConnectionRepositoryImpl
import kotlinx.coroutines.runBlocking
import com.Hrshd1eux.filemanager.feature.viewer.unified.loader.PdfPageMetrics
import com.Hrshd1eux.filemanager.feature.viewer.unified.loader.PdfPageTextLayer
import com.Hrshd1eux.filemanager.feature.viewer.unified.loader.PdfWordBox
import com.Hrshd1eux.filemanager.feature.viewer.unified.ui.PdfPreviewContent
import com.Hrshd1eux.filemanager.testing.DeviceMatrix
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Calendar
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = DeviceMatrix.MEDIUM_412x915)
class FeatureUpgradesUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    @Config(qualifiers = DeviceMatrix.SMALL_320x568)
    fun ftpServerScreen_accessibleFolderButtons_equalHeightAndWidth_onSmallScreen() {
        composeRule.setContent {
            ThemedTestContent {
                FtpServerScreen(onNavigateBack = {})
            }
        }

        val internalBounds = composeRule.onNode(
            hasText(str(R.string.ftp_internal_storage)) and hasClickAction()
        ).getBoundsInRoot()
        val chooseBounds = composeRule.onNode(
            hasText(str(R.string.ftp_choose_folder)) and hasClickAction()
        ).getBoundsInRoot()

        val internalHeight = internalBounds.bottom.value - internalBounds.top.value
        val chooseHeight = chooseBounds.bottom.value - chooseBounds.top.value
        val internalWidth = internalBounds.right.value - internalBounds.left.value
        val chooseWidth = chooseBounds.right.value - chooseBounds.left.value

        assertTrue(
            "Buttons in Transfer to PC must align horizontally with matching heights ($internalHeight vs $chooseHeight)",
            abs(internalBounds.top.value - chooseBounds.top.value) < 4f && abs(internalHeight - chooseHeight) < 4f
        )
        assertTrue(
            "Buttons must share equal width column weight ($internalWidth vs $chooseWidth)",
            abs(internalWidth - chooseWidth) < 24f
        )
        assertAllRootsPassAudit(composeRule, "FtpServerScreenSmall", DeviceMatrix.SMALL_320x568)
    }

    @Test
    @Config(qualifiers = DeviceMatrix.SMALL_320x568)
    fun addConnectionDialog_protocolCards_equalAlignedGridAndWarnings() {
        composeRule.setContent {
            ThemedTestContent {
                AddConnectionDialog(
                    onDismiss = {},
                    onSaveConnection = {}
                )
            }
        }

        val sftpBounds = composeRule.onNodeWithText("SFTP").getBoundsInRoot()
        val webDavBounds = composeRule.onNodeWithText("WebDAV").getBoundsInRoot()
        assertTrue(
            "SFTP & WebDAV cards must align in the same top row (${sftpBounds.top} vs ${webDavBounds.top})",
            abs(sftpBounds.top.value - webDavBounds.top.value) < 4f
        )

        composeRule.onNodeWithText("FTP").performClick()
        composeRule.onNodeWithText("⚠ FTP is not encrypted.").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "AddConnectionDialogSmall", DeviceMatrix.SMALL_320x568)
    }

    @Test
    fun networkStorageScreen_singleAddButtonInEmptyAndPopulatedStates() {
        val repo = NetworkConnectionRepositoryImpl(context = null)

        composeRule.setContent {
            ThemedTestContent {
                NetworkStorageScreen(
                    onNavigateBack = {},
                    onConnectToRemote = {},
                    onNavigateToFtpServer = {},
                    onNavigateToDiagnostics = {},
                    repository = repo
                )
            }
        }

        composeRule.onNodeWithText("Add Remote Connection").assertIsDisplayed()
        composeRule.onAllNodesWithContentDescription("Add Connection").assertCountEquals(0)
        assertAllRootsPassAudit(composeRule, "NetworkStorageEmpty", DeviceMatrix.MEDIUM_412x915)

        // Populated state: strictly 1 FAB Add Connection button, no duplicate TopAppBar '+'
        runBlocking {
            repo.saveConnection(
                NetworkServerConfig(
                    id = "nas-test",
                    name = "Home NAS",
                    protocol = NetworkProtocol.SFTP,
                    host = "192.168.1.50",
                    port = 22,
                    authType = NetworkAuthType.PASSWORD,
                    username = "admin",
                    password = "secret"
                )
            )
        }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithContentDescription("Add Connection").assertCountEquals(1)
        assertAllRootsPassAudit(composeRule, "NetworkStoragePopulated", DeviceMatrix.MEDIUM_412x915)
        runBlocking { repo.deleteConnection("nas-test") }
    }

    @Test
    fun arcaDropScreen_groupsLogsByDateAndDisplaysSessionCards() {
        val manager = ArcaDropManager.getInstance()
        manager.clearHistory()
        manager.appendLog("Received contract.pdf (125 KB)", isError = false)
        manager.appendLog("Connection timeout from 192.168.1.9", isError = true)

        composeRule.setContent {
            ThemedTestContent {
                ArcaDropScreen(
                    onNavigateBack = {}
                )
            }
        }

        composeRule.onNodeWithText("Today").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "ArcaDropGroupedLogs", DeviceMatrix.MEDIUM_412x915)
        manager.clearHistory()
    }

    @Test
    @Config(qualifiers = DeviceMatrix.SMALL_320x568)
    fun extractOptionsDialog_compoundExtensionAndFlowChipsPassResponsiveAudit() {
        var resolved: Pair<ConflictResolution, Boolean>? = null
        composeRule.setContent {
            ThemedTestContent(fontScale = 1.4f) {
                ExtractOptionsBottomSheet(
                    archiveName = "release.v2.tar.gz",
                    isSelective = false,
                    onExtractToSubfolder = { r, v -> resolved = r to v },
                    onExtractHere = { _, _ -> },
                    onExtractToCustom = { _, _ -> },
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithText(str(R.string.extract_to_subfolder_title, "release.v2")).assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "ExtractPopupSmallLargeFont", DeviceMatrix.SMALL_320x568)

        composeRule.onNodeWithText(str(R.string.extract_advanced_title)).performModalSheetClick()
        composeRule.onNodeWithText(str(R.string.extract_conflict_skip)).performModalSheetClick()
        composeRule.onNodeWithText(str(R.string.extract_to_subfolder_title, "release.v2")).performModalSheetClick()
        assertEquals(ConflictResolution.SKIP to false, resolved)
    }

    @Test
    fun storageNodeGridItem_exposesThreeDotMenuButtonForArchives() {
        var quickActionTriggered = false
        val archive = sampleArchiveNode(name = "backup.tar.gz")
        composeRule.setContent {
            ThemedTestContent {
                StorageNodeGridItem(
                    node = archive,
                    isSelected = false,
                    isSelectionMode = false,
                    onClick = {},
                    onToggleSelection = {},
                    onQuickActionClick = { quickActionTriggered = true }
                )
            }
        }

        composeRule.onNodeWithContentDescription("More actions").assertIsDisplayed().performClick()
        assertTrue("3-dot click on grid archive item must trigger quick action sheet", quickActionTriggered)
        assertAllRootsPassAudit(composeRule, "StorageNodeGridItemArchive", DeviceMatrix.MEDIUM_412x915)
    }

    @Test
    fun destinationPickerDialog_disablesMoveHereForSameParentFolder() {
        val docsDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOCUMENTS)
        val fakeProvider = FakeStorageProvider(tempFolder.root)
        composeRule.setContent {
            ThemedTestContent {
                DestinationPickerDialog(
                    storageProvider = fakeProvider,
                    title = "Move to...",
                    confirmButtonText = str(R.string.action_move_here),
                    sourceParentPaths = setOf(docsDir.absolutePath),
                    onDestinationSelected = { _, _ -> },
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithText("Documents").performClick()
        composeRule.onNodeWithText("Selected items are already in this folder").assertIsDisplayed()
        composeRule.onNodeWithText(str(R.string.action_move_here)).assertIsNotEnabled()
    }

    @Test
    fun pdfPreviewContent_rendersContinuousPagesWithWordSelectionTextLayer() {
        val dummyPdf = tempFolder.newFile("sample.pdf")
        val bmp = Bitmap.createBitmap(400, 600, Bitmap.Config.ARGB_8888)
        composeRule.setContent {
            ThemedTestContent {
                PdfPreviewContent(
                    file = dummyPdf,
                    pageCount = 2,
                    currentPageIndex = 0,
                    currentPageBitmap = bmp,
                    onPreviousPage = {},
                    onNextPage = {},
                    pageMetrics = listOf(
                        PdfPageMetrics(0, 612, 792),
                        PdfPageMetrics(1, 612, 792)
                    ),
                    renderedPages = mapOf(0 to bmp, 1 to bmp),
                    pageTextLayers = mapOf(
                        0 to PdfPageTextLayer(
                            pageIndex = 0,
                            words = listOf(PdfWordBox(0, 0, "Contract", 0.1f, 0.1f, 0.3f, 0.14f)),
                            fullText = "Contract Agreement"
                        )
                    )
                )
            }
        }

        composeRule.onNodeWithText("1 / 2").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "PdfPreviewContent", DeviceMatrix.MEDIUM_412x915)
    }
}
