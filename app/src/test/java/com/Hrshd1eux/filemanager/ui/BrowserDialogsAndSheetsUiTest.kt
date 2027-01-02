package com.Hrshd1eux.filemanager.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.Hrshd1eux.filemanager.R
import com.Hrshd1eux.filemanager.core.actions.QuickActionType
import com.Hrshd1eux.filemanager.core.display.model.SortDirection
import com.Hrshd1eux.filemanager.core.display.model.SortField
import com.Hrshd1eux.filemanager.core.display.model.SortOrder
import com.Hrshd1eux.filemanager.core.operations.model.ConflictResolution
import com.Hrshd1eux.filemanager.core.operations.model.OperationProgress
import com.Hrshd1eux.filemanager.core.operations.queue.OperationStatus
import com.Hrshd1eux.filemanager.core.operations.queue.OperationType
import com.Hrshd1eux.filemanager.core.operations.queue.QueuedOperation
import com.Hrshd1eux.filemanager.core.operations.recovery.JournalOperationType
import com.Hrshd1eux.filemanager.core.operations.recovery.RecoveryReport
import com.Hrshd1eux.filemanager.core.storage.util.ComparisonItem
import com.Hrshd1eux.filemanager.core.storage.util.ComparisonStatus
import com.Hrshd1eux.filemanager.core.storage.util.FolderComparisonReport
import com.Hrshd1eux.filemanager.feature.browser.components.BatchRenameDialog
import com.Hrshd1eux.filemanager.feature.browser.components.BulkDeleteConfirmationDialog
import com.Hrshd1eux.filemanager.feature.browser.components.CreateFolderDialog
import com.Hrshd1eux.filemanager.feature.browser.components.DeleteConfirmationDialog
import com.Hrshd1eux.filemanager.feature.browser.components.DestinationPickerDialog
import com.Hrshd1eux.filemanager.feature.browser.components.EncryptChoiceDialog
import com.Hrshd1eux.filemanager.feature.browser.components.FileComparisonDialog
import com.Hrshd1eux.filemanager.feature.browser.components.FileConflictDialog
import com.Hrshd1eux.filemanager.feature.browser.components.FolderComparisonDialog
import com.Hrshd1eux.filemanager.feature.browser.components.GoToPathDialog
import com.Hrshd1eux.filemanager.feature.browser.components.InterruptedOperationRecoveryDialog
import com.Hrshd1eux.filemanager.feature.browser.components.OperationProgressDialog
import com.Hrshd1eux.filemanager.feature.browser.components.QuickActionBottomSheet
import com.Hrshd1eux.filemanager.feature.browser.components.RenameDialog
import com.Hrshd1eux.filemanager.feature.browser.components.SortBottomSheet
import com.Hrshd1eux.filemanager.feature.checksum.components.ChecksumDialog
import com.Hrshd1eux.filemanager.feature.operations.components.OperationsQueueSheet
import com.Hrshd1eux.filemanager.testing.DeviceMatrix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class BrowserDialogsAndSheetsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun createFolderDialog_validatesAndConfirmsOrCancels() {
        var createdName: String? = null
        var dismissed = false

        composeRule.setContent {
            ThemedTestContent {
                CreateFolderDialog(
                    onConfirmCreate = { createdName = it },
                    onDismiss = { dismissed = true }
                )
            }
        }

        val createBtn = str(R.string.compress_button_create)
        composeRule.onNodeWithText(str(R.string.create_folder_dialog_title)).assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "CreateFolderDialog", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText(str(R.string.create_folder_default_name)).performTextClearance()
        composeRule.onNodeWithText(createBtn).assertIsNotEnabled()

        composeRule.onNodeWithText(str(R.string.folder_dialog_name_label)).performTextInput("bad/name")
        composeRule.onNodeWithText(str(R.string.rename_error_forbidden)).assertIsDisplayed()
        composeRule.onNodeWithText(createBtn).assertIsNotEnabled()

        composeRule.onNodeWithText("bad/name").performTextClearance()
        composeRule.onNodeWithText(str(R.string.folder_dialog_name_label)).performTextInput("Projects")
        composeRule.onNodeWithText(createBtn).assertIsEnabled().performClick()
        assertEquals("Projects", createdName)

        composeRule.onNodeWithText(str(R.string.action_cancel)).performClick()
        assertTrue(dismissed)
    }

    @Test
    fun renameDialog_disablesUnchangedAndValidatesForbiddenChars() {
        val node = sampleFileNode("notes.txt")
        var renamed: String? = null
        var dismissed = false

        composeRule.setContent {
            ThemedTestContent {
                RenameDialog(
                    node = node,
                    onConfirmRename = { renamed = it },
                    onDismiss = { dismissed = true }
                )
            }
        }

        val renameBtn = str(R.string.action_rename)
        composeRule.onNodeWithText(str(R.string.rename_dialog_title_file)).assertIsDisplayed()
        composeRule.onNodeWithText(renameBtn).assertIsNotEnabled()
        assertAllRootsPassAudit(composeRule, "RenameDialog", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText("notes.txt").performTextClearance()
        composeRule.onNodeWithText(str(R.string.label_name)).performTextInput("a:b.txt")
        composeRule.onNodeWithText(str(R.string.rename_error_forbidden)).assertIsDisplayed()
        composeRule.onNodeWithText(renameBtn).assertIsNotEnabled()

        composeRule.onNodeWithText("a:b.txt").performTextClearance()
        composeRule.onNodeWithText(str(R.string.label_name)).performTextInput("summary.txt")
        composeRule.onNodeWithText(renameBtn).assertIsEnabled().performClick()
        assertEquals("summary.txt", renamed)

        composeRule.onNodeWithText(str(R.string.action_cancel)).performClick()
        assertTrue(dismissed)
    }

    @Test
    fun batchRenameDialog_showsPreviewAndRenamesMultipleItems() {
        val nodes = listOf(sampleFileNode("a.jpg"), sampleFileNode("b.jpg"))
        var result: List<Pair<com.Hrshd1eux.filemanager.core.storage.model.StorageNode, String>>? = null
        var dismissed = false

        composeRule.setContent {
            ThemedTestContent {
                BatchRenameDialog(
                    nodes = nodes,
                    onConfirmBatchRename = { result = it },
                    onDismiss = { dismissed = true }
                )
            }
        }

        val renameBtn = str(R.string.batch_rename_button)
        composeRule.onNodeWithText(str(R.string.batch_rename_dialog_title, nodes.size)).assertIsDisplayed()
        composeRule.onNodeWithText(renameBtn).assertIsNotEnabled()
        assertAllRootsPassAudit(composeRule, "BatchRenameDialog", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText(str(R.string.batch_rename_base_label)).performTextInput("vacation")
        composeRule.onNodeWithText("Preview: vacation_01.jpg").assertIsDisplayed()
        composeRule.onNodeWithText(renameBtn).assertIsEnabled().performClick()

        assertEquals(listOf("vacation_01.jpg", "vacation_02.jpg"), result?.map { it.second })

        composeRule.onNodeWithText(str(R.string.action_cancel)).performClick()
        assertTrue(dismissed)
    }

    @Test
    fun deleteConfirmationDialog_togglesPermanentAndConfirms() {
        val node = sampleFileNode("draft.docx", size = 4096L)
        val results = mutableListOf<Boolean>()
        var dismissed = false

        composeRule.setContent {
            ThemedTestContent {
                DeleteConfirmationDialog(
                    node = node,
                    onConfirmDelete = { results += it },
                    onDismiss = { dismissed = true },
                    allowTrash = true
                )
            }
        }

        composeRule.onNodeWithText(str(R.string.delete_move_to_trash_title)).assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "DeleteConfirmationDialog", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText(str(R.string.delete_move_trash_button)).performClick()
        composeRule.onNodeWithText(str(R.string.delete_skip_trash_checkbox)).performClick()
        composeRule.onNodeWithText(str(R.string.delete_perm_button)).assertIsDisplayed().performClick()
        assertEquals(listOf(false, true), results)

        composeRule.onNodeWithText(str(R.string.action_cancel)).performClick()
        assertTrue(dismissed)
    }

    @Test
    fun bulkDeleteConfirmationDialog_togglesPermanentAndConfirms() {
        val nodes = listOf(sampleFileNode("one.bin", size = 1024L), sampleFileNode("two.bin", size = 2048L))
        val results = mutableListOf<Boolean>()
        var dismissed = false

        composeRule.setContent {
            ThemedTestContent {
                BulkDeleteConfirmationDialog(
                    selectedNodes = nodes,
                    onConfirmDelete = { results += it },
                    onDismiss = { dismissed = true },
                    allowTrash = true
                )
            }
        }

        composeRule.onNodeWithText(str(R.string.bulk_delete_trash_title, nodes.size)).assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "BulkDeleteConfirmationDialog", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText(str(R.string.delete_move_trash_button)).performClick()
        composeRule.onNodeWithText(str(R.string.delete_skip_trash_checkbox)).performClick()
        composeRule.onNodeWithText(str(R.string.delete_perm_button)).assertIsDisplayed().performClick()
        assertEquals(listOf(false, true), results)

        composeRule.onNodeWithText(str(R.string.action_cancel)).performClick()
        assertTrue(dismissed)
    }

    @Test
    fun fileConflictDialog_resolvesAllChoicesAndApplyToAll() {
        val src = sampleFileNode("photo.jpg", size = 5000L)
        val dst = sampleFileNode("photo.jpg", size = 3000L)
        val resolutions = mutableListOf<Pair<ConflictResolution, Boolean>>()
        var cancelled = false

        composeRule.setContent {
            ThemedTestContent {
                FileConflictDialog(
                    sourceNode = src,
                    destinationNode = dst,
                    onResolve = { res, all -> resolutions += res to all },
                    onCancel = { cancelled = true }
                )
            }
        }

        composeRule.onNodeWithText("File Conflict").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "FileConflictDialog", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText("Skip").performClick()
        composeRule.onNodeWithText("Keep Both").performClick()
        composeRule.onNodeWithText("Replace").performClick()
        assertEquals(
            listOf(
                ConflictResolution.SKIP to false,
                ConflictResolution.RENAME_AUTO to false,
                ConflictResolution.OVERWRITE to false
            ),
            resolutions
        )

        composeRule.onNodeWithText("Cancel Operation").performClick()
        assertTrue(cancelled)
    }

    @Test
    fun encryptChoiceDialog_dispatchesVaultAndArchiveAndCancel() {
        val node = sampleFileNode("secret.pdf")
        var toVault = false
        var toArchive = false
        var dismissCount = 0

        composeRule.setContent {
            ThemedTestContent {
                EncryptChoiceDialog(
                    node = node,
                    onEncryptToVault = { toVault = true },
                    onEncryptToArchive = { toArchive = true },
                    onDismiss = { dismissCount++ }
                )
            }
        }

        composeRule.onNodeWithText("Encrypt \"secret.pdf\"").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "EncryptChoiceDialog", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText(str(R.string.vault_title)).performClick()
        assertTrue(toVault)

        composeRule.onNodeWithText("Encrypted Archive").performClick()
        assertTrue(toArchive)

        composeRule.onNodeWithText(str(R.string.action_cancel)).performClick()
        assertEquals(3, dismissCount)
    }

    @Test
    fun goToPathDialog_resolvesDirectoryAndClearsInput() {
        val dir = tempFolder.newFolder("TargetJumpDir")
        var navigatedPath: String? = null
        var dismissed = false

        composeRule.setContent {
            ThemedTestContent {
                GoToPathDialog(
                    currentPath = tempFolder.root.absolutePath,
                    onNavigateToDirectory = { navigatedPath = it },
                    onOpenFile = {},
                    onDismiss = { dismissed = true }
                )
            }
        }

        composeRule.onNodeWithText("Go to Path").assertIsDisplayed()
        composeRule.onNodeWithText("Go").assertIsNotEnabled()
        assertAllRootsPassAudit(composeRule, "GoToPathDialog", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText("Folder or File Path").performTextInput(dir.absolutePath)
        composeRule.onNodeWithText("Go").assertIsEnabled().performClick()
        assertEquals(dir.canonicalPath, File(navigatedPath!!).canonicalPath)

        composeRule.onNodeWithContentDescription("Clear path").performClick()
        composeRule.onNodeWithText("Go").assertIsNotEnabled()

        composeRule.onNodeWithText("Cancel").performClick()
        assertTrue(dismissed)
    }

    @Test
    fun interruptedOperationRecoveryDialog_triggersAllActions() {
        val report = RecoveryReport(
            operationId = "op-1",
            title = "Copy Backup",
            operationType = JournalOperationType.COPY,
            verifiedBytes = 512L * 1024 * 1024,
            totalBytes = 1024L * 1024 * 1024,
            verifiedFilesCount = 4,
            totalFilesCount = 8,
            pendingFilesCount = 4,
            canResume = true,
            notice = "Some files need verification before continuing.",
            storageDisconnected = false
        )
        var resumed = false
        var restarted = false
        var discarded = false

        composeRule.setContent {
            ThemedTestContent {
                InterruptedOperationRecoveryDialog(
                    report = report,
                    onResume = { resumed = true },
                    onRestart = { restarted = true },
                    onDiscard = { discarded = true }
                )
            }
        }

        composeRule.onNodeWithText("Previous operation interrupted").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "InterruptedOperationRecoveryDialog", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText("Resume").assertIsEnabled().performClick()
        composeRule.onNodeWithText("Restart").performClick()
        composeRule.onNodeWithText("Discard").performClick()

        assertTrue(resumed)
        assertTrue(restarted)
        assertTrue(discarded)
    }

    @Test
    fun operationProgressDialog_displaysProgressAndCancels() {
        composeRule.mainClock.autoAdvance = false
        var cancelled = false
        val progress = OperationProgress(
            bytesProcessed = 500_000L,
            totalBytes = 1_000_000L,
            filesProcessed = 2,
            totalFiles = 5,
            currentFileName = "video_clip.mp4"
        )

        composeRule.setContent {
            ThemedTestContent {
                OperationProgressDialog(
                    progress = progress,
                    title = "Copying Files",
                    onCancel = { cancelled = true }
                )
            }
        }
        composeRule.mainClock.advanceTimeBy(300)

        composeRule.onNodeWithText("Copying Files").assertIsDisplayed()
        composeRule.onNodeWithText("video_clip.mp4").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "OperationProgressDialog", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText("Cancel").performClick()
        assertTrue(cancelled)
    }

    @Test
    fun quickActionBottomSheet_dispatchesActionForFile() {
        val node = sampleFileNode("presentation.pptx")
        var selectedAction: QuickActionType? = null
        var dismissed = false

        composeRule.setContent {
            ThemedTestContent {
                QuickActionBottomSheet(
                    node = node,
                    onActionClick = { selectedAction = it },
                    onDismiss = { dismissed = true }
                )
            }
        }

        composeRule.onNodeWithText("presentation.pptx").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "QuickActionBottomSheet", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText(QuickActionType.ENCRYPT.title).performModalSheetClick()
        assertEquals(QuickActionType.ENCRYPT, selectedAction)
        assertTrue(dismissed)
    }

    @Test
    fun sortBottomSheet_updatesFieldDirectionAndToggles() {
        val updates = mutableListOf<SortOrder>()
        var hiddenToggled: Boolean? = null

        composeRule.setContent {
            ThemedTestContent {
                SortBottomSheet(
                    currentOrder = SortOrder(SortField.NAME, SortDirection.ASCENDING, foldersFirst = true),
                    onSortOrderChange = { updates += it },
                    showHiddenFiles = false,
                    onShowHiddenFilesChange = { hiddenToggled = it },
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithText(str(R.string.sort_dialog_title)).assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "SortBottomSheet", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText(SortField.SIZE.displayName).performModalSheetClick()
        composeRule.onNodeWithText(SortDirection.DESCENDING.displayName).performModalSheetClick()
        composeRule.onNodeWithText("Show folders on top").performModalSheetClick()
        composeRule.onNodeWithText("Show hidden files").performModalSheetClick()

        assertTrue(updates.any { it.field == SortField.SIZE })
        assertTrue(updates.any { it.direction == SortDirection.DESCENDING })
        assertTrue(updates.any { !it.foldersFirst })
        assertEquals(true, hiddenToggled)
    }

    @Test
    fun destinationPickerDialog_rendersSmartShortcutsAndStageMove() {
        val root = tempFolder.newFolder("pickerRoot")
        File(root, "SubFolder").mkdirs()
        val provider = FakeStorageProvider(root)
        var staged = false
        var dismissed = false
        var selectedPath: String? = null

        composeRule.setContent {
            ThemedTestContent {
                DestinationPickerDialog(
                    storageProvider = provider,
                    title = "Select Destination",
                    confirmButtonText = "Copy Here",
                    lastMoveDestination = sampleFolderNode("Downloads", File(root, "Downloads").absolutePath),
                    onStageForMove = { staged = true },
                    onDestinationSelected = { node, _ -> selectedPath = node.path },
                    onDismiss = { dismissed = true }
                )
            }
        }

        composeRule.onNodeWithText("Select Destination").assertIsDisplayed()
        composeRule.onNodeWithText("Move to \"Downloads\"").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "DestinationPickerDialog", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText(str(R.string.action_move_here)).performClick()
        assertEquals(File(root, "Downloads").absolutePath, selectedPath)

        composeRule.onNodeWithText("Stage Copy").performClick()
        assertTrue(staged)

        composeRule.onNodeWithText(str(R.string.action_cancel)).performClick()
        assertTrue(dismissed)
    }

    @Test
    fun fileComparisonDialog_comparesTwoFilesAndCloses() {
        val f1 = tempFileWithContent(tempFolder.root, "left.txt", "hello world")
        val f2 = tempFileWithContent(tempFolder.root, "right.txt", "hello arca")
        val n1 = sampleFileNode(f1.name, f1.absolutePath, f1.length())
        val n2 = sampleFileNode(f2.name, f2.absolutePath, f2.length())
        var dismissed = false

        composeRule.setContent {
            ThemedTestContent {
                FileComparisonDialog(
                    file1 = n1,
                    file2 = n2,
                    onDismiss = { dismissed = true }
                )
            }
        }

        composeRule.waitUntil(5_000) {
            runCatching { composeRule.onNodeWithText("Differences Detected").assertIsDisplayed() }.isSuccess
        }
        assertAllRootsPassAudit(composeRule, "FileComparisonDialog", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText("Close").performClick()
        assertTrue(dismissed)
    }

    @Test
    fun folderComparisonDialog_filtersAndSyncsMissing() {
        val report = FolderComparisonReport(
            items = listOf(
                ComparisonItem(
                    name = "same.txt",
                    isDirectory = false,
                    status = ComparisonStatus.IDENTICAL,
                    leftNode = sampleFileNode("same.txt"),
                    rightNode = sampleFileNode("same.txt")
                ),
                ComparisonItem(
                    name = "only_left.txt",
                    isDirectory = false,
                    status = ComparisonStatus.UNIQUE_LEFT,
                    leftNode = sampleFileNode("only_left.txt"),
                    rightNode = null
                )
            ),
            identicalCount = 1,
            modifiedCount = 0,
            leftOnlyCount = 1,
            rightOnlyCount = 0
        )
        var synced = false
        var dismissed = false

        composeRule.setContent {
            ThemedTestContent {
                FolderComparisonDialog(
                    leftFolderName = "Phone",
                    rightFolderName = "SD Card",
                    report = report,
                    onSyncMissingToRight = { synced = true },
                    onDismiss = { dismissed = true }
                )
            }
        }

        composeRule.onNodeWithText("Folder Comparison").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "FolderComparisonDialog", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText("Same (1)").performClick()
        composeRule.onNodeWithText("same.txt").assertIsDisplayed()

        composeRule.onNodeWithText("Sync to Right (1)").performClick()
        assertTrue(synced)
        assertTrue(dismissed)
    }

    @Test
    fun checksumDialog_computesHashesAndChecksVerificationInput() {
        val f = tempFileWithContent(tempFolder.root, "sample.txt", "verify me")
        val node = sampleFileNode(f.name, f.absolutePath, f.length())
        var dismissed = false

        composeRule.setContent {
            ThemedTestContent {
                ChecksumDialog(
                    node = node,
                    onDismiss = { dismissed = true }
                )
            }
        }

        composeRule.waitUntil(5_000) {
            runCatching { composeRule.onNodeWithText("Calculated Hashes").assertIsDisplayed() }.isSuccess
        }
        assertAllRootsPassAudit(composeRule, "ChecksumDialog", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithText("Paste expected hash to verify...").performTextInput("deadbeef")
        composeRule.onNodeWithText("✗ Hash does not match any computed checksum").assertIsDisplayed()

        composeRule.onNodeWithText("Close").performClick()
        assertTrue(dismissed)
    }

    @Test
    fun operationsQueueSheet_showsActiveWaitingHistoryAndActions() {
        val active = QueuedOperation(
            id = "a1",
            title = "Copying Videos",
            type = OperationType.COPY,
            status = OperationStatus.RUNNING,
            progress = OperationProgress(500L, 1000L, 1, 2, "clip.mp4")
        )
        val waiting = listOf(
            QueuedOperation(id = "w1", title = "Extracting Archive", type = OperationType.EXTRACT)
        )
        val history = listOf(
            QueuedOperation(
                id = "h1",
                title = "Deleted Old Logs",
                type = OperationType.DELETE,
                status = OperationStatus.COMPLETED
            )
        )
        val cancelledIds = mutableListOf<String>()
        var cancelledAll = false
        var clearedHistory = false

        composeRule.setContent {
            ThemedTestContent {
                OperationsQueueSheet(
                    activeOperation = active,
                    waitingQueue = waiting,
                    completedHistory = history,
                    onCancelOperation = { cancelledIds += it },
                    onCancelAll = { cancelledAll = true },
                    onClearCompleted = { clearedHistory = true },
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithText("Operations").assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "OperationsQueueSheet", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithContentDescription("Cancel Operation").performModalSheetClick()
        composeRule.onNodeWithContentDescription("Remove from Queue").performModalSheetClick()
        composeRule.onNodeWithText("Cancel All").performModalSheetClick()
        composeRule.onNodeWithText("Clear History").performModalSheetClick()

        assertEquals(listOf("a1", "w1"), cancelledIds)
        assertTrue(cancelledAll)
        assertTrue(clearedHistory)
    }
}
