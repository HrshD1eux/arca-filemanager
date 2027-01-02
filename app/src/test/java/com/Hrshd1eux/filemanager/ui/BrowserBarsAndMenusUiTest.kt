package com.Hrshd1eux.filemanager.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.Hrshd1eux.filemanager.R
import com.Hrshd1eux.filemanager.core.operations.clipboard.StagedTransfer
import com.Hrshd1eux.filemanager.core.operations.clipboard.StagedTransferType
import com.Hrshd1eux.filemanager.core.search.model.CategoryFilter
import com.Hrshd1eux.filemanager.core.storage.model.StorageBreakdown
import com.Hrshd1eux.filemanager.core.storage.volume.PhysicalVolume
import com.Hrshd1eux.filemanager.feature.browser.components.BrowserTabBar
import com.Hrshd1eux.filemanager.feature.browser.components.ContextualActionBar
import com.Hrshd1eux.filemanager.feature.browser.components.SelectionBottomBar
import com.Hrshd1eux.filemanager.feature.browser.components.StagedMoveFloatingBar
import com.Hrshd1eux.filemanager.feature.browser.components.StagedTransferFloatingBar
import com.Hrshd1eux.filemanager.feature.browser.components.StorageNodeCompactItem
import com.Hrshd1eux.filemanager.feature.browser.components.StorageNodeGridItem
import com.Hrshd1eux.filemanager.feature.browser.components.StorageNodeItem
import com.Hrshd1eux.filemanager.feature.browser.model.BrowserTab
import com.Hrshd1eux.filemanager.feature.browser.model.TabType
import com.Hrshd1eux.filemanager.feature.home.components.HomeCategoriesGrid
import com.Hrshd1eux.filemanager.feature.home.components.HomeQuickAccessRow
import com.Hrshd1eux.filemanager.feature.home.components.HomeStorageCard
import com.Hrshd1eux.filemanager.feature.home.components.SecondaryVolumeCard
import com.Hrshd1eux.filemanager.testing.DeviceMatrix
import com.Hrshd1eux.filemanager.testing.TestPayloads
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = DeviceMatrix.MEDIUM_412x915)
class BrowserBarsAndMenusUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun browserTabBar_selectsClosesAndAddsTabs() {
        val tabs = listOf(
            BrowserTab(id = "t1", title = "Internal", path = "/storage/emulated/0", type = TabType.INTERNAL, isClosable = false),
            BrowserTab(id = "t2", title = "SD Card", path = "/storage/sdcard", type = TabType.SD_CARD, isClosable = true)
        )
        var selected: BrowserTab? = null
        var closed: BrowserTab? = null
        var added = false

        composeRule.setContent {
            ThemedTestContent {
                BrowserTabBar(
                    tabs = tabs,
                    activeTabId = "t1",
                    onTabSelected = { selected = it },
                    onTabClosed = { closed = it },
                    onAddTab = { added = true }
                )
            }
        }

        composeRule.onNodeWithText("Internal").assertIsDisplayed()
        composeRule.onNodeWithText("SD Card").performClick()
        assertEquals("t2", selected?.id)

        composeRule.onNodeWithContentDescription("Close tab").performClick()
        assertEquals("t2", closed?.id)

        composeRule.onNodeWithContentDescription("New Tab").performClick()
        assertTrue(added)

        assertAllRootsPassAudit(composeRule, "BrowserTabBar", DeviceMatrix.MEDIUM_412x915)
    }

    @Test
    fun contextualActionBar_triggersToolbarAndOverflowActions() {
        var closed = false
        var selectAll = false
        var copied = false
        var deleted = false
        var renamed = false

        composeRule.setContent {
            ThemedTestContent {
                ContextualActionBar(
                    selectedCount = 1,
                    totalCount = 5,
                    onCloseSelection = { closed = true },
                    onSelectAllToggle = { selectAll = true },
                    onBulkCopy = { copied = true },
                    onBulkDelete = { deleted = true },
                    onRename = { renamed = true }
                )
            }
        }

        composeRule.onNodeWithText(str(R.string.selection_count, 1)).assertIsDisplayed()
        assertAllRootsPassAudit(composeRule, "ContextualActionBar", DeviceMatrix.MEDIUM_412x915)

        composeRule.onNodeWithContentDescription(str(R.string.action_select_all)).performClick()
        composeRule.onNodeWithContentDescription(str(R.string.action_more)).performClick()
        composeRule.onNodeWithText(str(R.string.action_copy_to)).performClick()
        assertTrue(copied)

        composeRule.onNodeWithContentDescription(str(R.string.action_more)).performClick()
        composeRule.onNodeWithText(str(R.string.action_rename)).performClick()
        assertTrue(renamed)

        composeRule.onNodeWithContentDescription(str(R.string.action_more)).performClick()
        composeRule.onNodeWithText(str(R.string.action_delete)).performClick()
        assertTrue(deleted)

        composeRule.onNodeWithContentDescription(str(R.string.action_clear_selection)).performClick()
        assertTrue(closed)
        assertTrue(selectAll)
    }

    @Test
    fun selectionBottomBar_opensMoreMenuAndTriggersActions() {
        var moved = false
        var encrypted = false
        var compared = false

        composeRule.setContent {
            ThemedTestContent {
                SelectionBottomBar(
                    selectedCount = 2,
                    onMove = { moved = true },
                    onCopy = {},
                    onCompress = {},
                    onDelete = {},
                    onEncrypt = { encrypted = true },
                    onShare = {},
                    onRename = {},
                    onProperties = {},
                    onCompare = { compared = true },
                    lastMoveDestination = sampleFolderNode("Archive"),
                    onMoveToRecent = {}
                )
            }
        }

        assertAllRootsPassAudit(composeRule, "SelectionBottomBar", DeviceMatrix.MEDIUM_412x915)
        composeRule.onNodeWithText(str(R.string.action_move_to)).performClick()
        assertTrue(moved)

        composeRule.onNodeWithText(str(R.string.action_more)).performClick()
        composeRule.onNodeWithText(str(R.string.action_encrypt)).performClick()
        assertTrue(encrypted)

        composeRule.onNodeWithText(str(R.string.action_more)).performClick()
        composeRule.onNodeWithText(str(R.string.action_compare_items)).performClick()
        assertTrue(compared)
    }

    @Test
    fun stagedMoveFloatingBar_disablesSameDirAndCommitsInNewDir() {
        val item = sampleFileNode("movie.mp4", path = "/storage/emulated/0/Movies/movie.mp4")
        var moved = false
        var cancelled = false

        composeRule.setContent {
            ThemedTestContent {
                StagedMoveFloatingBar(
                    stagedItems = listOf(item),
                    currentFolder = sampleFolderNode("Backup", path = "/storage/emulated/0/Backup"),
                    onMoveHere = { moved = true },
                    onCancel = { cancelled = true }
                )
            }
        }

        composeRule.onNodeWithText("Moving 1 item (Storage)").assertIsDisplayed()
        composeRule.onNodeWithText("Move here").assertIsEnabled().performClick()
        assertTrue(moved)

        composeRule.onNodeWithContentDescription("Cancel Staged Transfer").performClick()
        assertTrue(cancelled)
        assertAllRootsPassAudit(composeRule, "StagedMoveFloatingBar", DeviceMatrix.MEDIUM_412x915)
    }

    @Test
    fun stagedMoveFloatingBar_disablesMoveIntoSameParentDirectory() {
        val item = sampleFileNode("movie.mp4", path = "/storage/emulated/0/Movies/movie.mp4")
        composeRule.setContent {
            ThemedTestContent {
                StagedMoveFloatingBar(
                    stagedItems = listOf(item),
                    currentFolder = sampleFolderNode("Movies", path = "/storage/emulated/0/Movies"),
                    onMoveHere = {},
                    onCancel = {}
                )
            }
        }

        composeRule.onNodeWithText("Move here").assertIsNotEnabled()
    }

    @Test
    fun stagedTransferFloatingBar_rendersCopyModeAndCommits() {
        val items = listOf(sampleFileNode("a.txt"), sampleFileNode("b.txt"))
        var committed = false
        composeRule.setContent {
            ThemedTestContent {
                StagedTransferFloatingBar(
                    transfer = StagedTransfer(items, StagedTransferType.COPY, "Home NAS"),
                    currentFolder = sampleFolderNode("Downloads", path = "/storage/emulated/0/Downloads"),
                    onCommitTransfer = { committed = true },
                    onCancel = {}
                )
            }
        }

        composeRule.onNodeWithText("Copying 2 items (Home NAS)").assertIsDisplayed()
        composeRule.onNodeWithText("Copy here").assertIsEnabled().performClick()
        assertTrue(committed)
        assertAllRootsPassAudit(composeRule, "StagedTransferFloatingBar", DeviceMatrix.MEDIUM_412x915)
    }

    @Test
    fun storageNodeItem_handlesLongFilenameMenuAndLongPress() {
        val longName = "VeryLongArchive_" + "a".repeat(160) + ".zip"
        val node = sampleArchiveNode(name = longName)
        var clicked = false
        var longPressed = false
        var extracted = false

        composeRule.setContent {
            ThemedTestContent {
                StorageNodeItem(
                    node = node,
                    isSelected = false,
                    isSelectionMode = false,
                    onClick = { clicked = true },
                    onToggleSelection = { longPressed = true },
                    onExtractClick = { extracted = true }
                )
            }
        }

        composeRule.onNodeWithText(longName).assertIsDisplayed().performClick()
        assertTrue(clicked)

        composeRule.onNodeWithText(longName).performTouchInput { longClick() }
        assertTrue(longPressed)

        composeRule.onNodeWithContentDescription("More actions").performClick()
        composeRule.onNodeWithText(str(R.string.action_extract_ellipsis)).performClick()
        assertTrue(extracted)
        assertAllRootsPassAudit(composeRule, "StorageNodeItem", DeviceMatrix.MEDIUM_412x915)
    }

    @Test
    fun storageNodeGridItem_handlesClickAndLongPress() {
        val node = sampleFolderNode("VeryLongFolderName_${"X".repeat(60)}")
        var clicked = false
        var toggled = false

        composeRule.setContent {
            ThemedTestContent {
                StorageNodeGridItem(
                    node = node,
                    isSelected = true,
                    isSelectionMode = true,
                    onClick = { clicked = true },
                    onToggleSelection = { toggled = true }
                )
            }
        }

        composeRule.onNodeWithText(node.name).assertIsDisplayed().performClick()
        assertTrue(toggled)
        assertAllRootsPassAudit(composeRule, "StorageNodeGridItem", DeviceMatrix.MEDIUM_412x915)
        assertEquals(false, clicked)
    }

    @Test
    fun storageNodeCompactItem_opensMenuAndTriggersRename() {
        val node = sampleFileNode("compact_file.txt", size = 512L)
        var renamed = false

        composeRule.setContent {
            ThemedTestContent {
                StorageNodeCompactItem(
                    node = node,
                    isSelected = false,
                    isSelectionMode = false,
                    isFavorite = false,
                    onClick = {},
                    onToggleSelection = {},
                    onToggleFavorite = {},
                    onCopyClick = {},
                    onMoveClick = {},
                    onRenameClick = { renamed = true },
                    onDeleteClick = {},
                    onShareClick = {},
                    onInfoClick = {}
                )
            }
        }

        composeRule.onNodeWithText("compact_file.txt").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("More actions").performClick()
        composeRule.onNodeWithText(str(R.string.action_rename)).performClick()
        assertTrue(renamed)
        assertAllRootsPassAudit(composeRule, "StorageNodeCompactItem", DeviceMatrix.MEDIUM_412x915)
    }

    @Test
    fun homeQuickAccessRow_clicksAllFourTiles() {
        var recents = false
        var favs = false
        var vault = false
        var network = false

        composeRule.setContent {
            ThemedTestContent {
                HomeQuickAccessRow(
                    recentCount = 3,
                    favoriteCount = 5,
                    onRecentsClick = { recents = true },
                    onFavoritesClick = { favs = true },
                    onVaultClick = { vault = true },
                    onNetworkClick = { network = true }
                )
            }
        }

        assertAllRootsPassAudit(composeRule, "HomeQuickAccessRow", DeviceMatrix.MEDIUM_412x915)
        composeRule.onNodeWithText(str(R.string.nav_recent)).performClick()
        composeRule.onNodeWithText(str(R.string.nav_favorites)).performClick()
        composeRule.onNodeWithText(str(R.string.vault_title)).performClick()
        composeRule.onNodeWithText(str(R.string.nav_network)).performClick()

        assertTrue(recents && favs && vault && network)
    }

    @Test
    fun homeCategoriesGrid_clicksEveryCategory() {
        val clickedCategories = mutableListOf<CategoryFilter>()
        var appsClicked = false
        var trashClicked = false

        composeRule.setContent {
            ThemedTestContent {
                HomeCategoriesGrid(
                    onCategoryClick = { clickedCategories += it },
                    onAppsClick = { appsClicked = true },
                    onTrashClick = { trashClicked = true }
                )
            }
        }

        assertAllRootsPassAudit(composeRule, "HomeCategoriesGrid", DeviceMatrix.MEDIUM_412x915)
        composeRule.onNodeWithText(str(R.string.category_images)).performClick()
        composeRule.onNodeWithText(str(R.string.category_videos)).performClick()
        composeRule.onNodeWithText(str(R.string.category_audio)).performClick()
        composeRule.onNodeWithText(str(R.string.category_documents)).performClick()
        composeRule.onNodeWithText(str(R.string.category_archives)).performClick()
        composeRule.onNodeWithText(str(R.string.category_apks)).performClick()
        composeRule.onNodeWithText(str(R.string.category_trash)).performClick()

        assertTrue(CategoryFilter.IMAGES in clickedCategories)
        assertTrue(CategoryFilter.VIDEOS in clickedCategories)
        assertTrue(CategoryFilter.AUDIO in clickedCategories)
        assertTrue(CategoryFilter.DOCUMENTS in clickedCategories)
        assertTrue(CategoryFilter.ARCHIVES in clickedCategories)
        assertTrue(appsClicked)
        assertTrue(trashClicked)
    }

    @Test
    fun homeStorageCard_andSecondaryVolumeCard_renderMetricsAndClick() {
        var primaryClicked = false
        var analyzerClicked = false
        var sdClicked = false

        val breakdown = StorageBreakdown(
            totalBytes = 128L * 1024 * 1024 * 1024,
            freeBytes = 42L * 1024 * 1024 * 1024,
            usedBytes = 86L * 1024 * 1024 * 1024
        )
        val sdVolume = PhysicalVolume(
            id = "sd-1",
            name = "SD Card",
            path = "/storage/sdcard1",
            isRemovable = true,
            isAvailable = true,
            totalBytes = 64L * 1024 * 1024 * 1024,
            freeBytes = 48L * 1024 * 1024 * 1024,
            usedBytes = 16L * 1024 * 1024 * 1024
        )

        composeRule.setContent {
            ThemedTestContent {
                androidx.compose.foundation.layout.Column {
                    HomeStorageCard(
                        breakdown = breakdown,
                        title = "Internal Storage",
                        onCardClick = { primaryClicked = true },
                        onStorageAnalyzerClick = { analyzerClicked = true }
                    )
                    SecondaryVolumeCard(
                        volume = sdVolume,
                        onCardClick = { sdClicked = true }
                    )
                }
            }
        }

        composeRule.onNodeWithText("Internal Storage").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("67%").performClick()
        composeRule.onNodeWithText("SD Card").performClick()

        assertTrue(primaryClicked)
        assertTrue(analyzerClicked)
        assertTrue(sdClicked)
        assertAllRootsPassAudit(composeRule, "HomeStorageCards", DeviceMatrix.MEDIUM_412x915)
    }
}
