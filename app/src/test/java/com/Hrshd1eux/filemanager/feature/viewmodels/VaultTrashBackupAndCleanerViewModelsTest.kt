package com.Hrshd1eux.filemanager.feature.viewmodels

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.Hrshd1eux.filemanager.core.backup.engine.BackupEngine
import com.Hrshd1eux.filemanager.core.backup.model.BackupMode
import com.Hrshd1eux.filemanager.core.backup.model.BackupProfile
import com.Hrshd1eux.filemanager.core.backup.repository.BackupProfileRepository
import com.Hrshd1eux.filemanager.core.cleaner.engine.CleanupSafetyValidator
import com.Hrshd1eux.filemanager.core.cleaner.engine.DuplicateFinderEngine
import com.Hrshd1eux.filemanager.core.cleaner.model.LargeFileThreshold
import com.Hrshd1eux.filemanager.core.cleaner.scanner.LargeFilesScanner
import com.Hrshd1eux.filemanager.core.operations.engine.FileOperationEngine
import com.Hrshd1eux.filemanager.core.storage.analyzer.InstalledAppsRepository
import com.Hrshd1eux.filemanager.core.storage.analyzer.StorageAnalyzer2Engine
import com.Hrshd1eux.filemanager.core.storage.analyzer.SystemStorageRepository
import com.Hrshd1eux.filemanager.core.storage.model.AppStorageMeasurement
import com.Hrshd1eux.filemanager.core.storage.model.AppTypeFilter
import com.Hrshd1eux.filemanager.core.storage.model.InstalledAppInfo
import com.Hrshd1eux.filemanager.core.storage.model.InstalledAppSortOrder
import com.Hrshd1eux.filemanager.core.storage.model.StorageComponentMeasurement
import com.Hrshd1eux.filemanager.core.storage.model.StorageMeasurementSource
import com.Hrshd1eux.filemanager.core.storage.model.StorageNode
import com.Hrshd1eux.filemanager.core.storage.model.SystemStorageBreakdown
import com.Hrshd1eux.filemanager.core.trash.manager.TrashManager
import com.Hrshd1eux.filemanager.core.vault.VaultManager
import com.Hrshd1eux.filemanager.core.vault.model.VaultUiState
import com.Hrshd1eux.filemanager.feature.backup.BackupViewModel
import com.Hrshd1eux.filemanager.feature.cleaner.apps.InstalledAppsViewModel
import com.Hrshd1eux.filemanager.feature.cleaner.duplicates.DuplicateFinderUiState
import com.Hrshd1eux.filemanager.feature.cleaner.duplicates.DuplicateFinderViewModel
import com.Hrshd1eux.filemanager.feature.cleaner.largefiles.LargeFilesUiState
import com.Hrshd1eux.filemanager.feature.cleaner.largefiles.LargeFilesViewModel
import com.Hrshd1eux.filemanager.feature.cleaner.storage.StorageAnalyzer2ViewModel
import com.Hrshd1eux.filemanager.feature.cleaner.storage.StorageAnalyzerTab
import com.Hrshd1eux.filemanager.feature.trash.TrashSortBy
import com.Hrshd1eux.filemanager.feature.trash.TrashViewModel
import com.Hrshd1eux.filemanager.feature.trash.TrashViewMode
import com.Hrshd1eux.filemanager.feature.vault.VaultViewModel
import com.Hrshd1eux.filemanager.testing.MainDispatcherRule
import com.Hrshd1eux.filemanager.testing.TestPayloads
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.RandomAccessFile

/**
 * State-machine & concurrency tests covering:
 * - VaultViewModel
 * - TrashViewModel
 * - BackupViewModel
 * - DuplicateFinderViewModel
 * - LargeFilesViewModel
 * - StorageAnalyzer2ViewModel
 * - InstalledAppsViewModel
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VaultTrashBackupAndCleanerViewModelsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        VaultManager.resetInstance()
        File(app.filesDir, "vault").deleteRecursively()
        listOf(
            "arca_vault_lock_prefs",
            "arca_backup_profiles_prefs"
        ).forEach { name ->
            app.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    @After
    fun tearDown() {
        VaultManager.resetInstance()
        File(app.filesDir, "vault").deleteRecursively()
    }

    private fun File.toNode() = StorageNode(
        id = absolutePath,
        name = name,
        path = absolutePath,
        size = if (isDirectory) 0L else length(),
        lastModified = lastModified(),
        isDirectory = isDirectory
    )

    private fun fakeApp(pkg: String, name: String, bytes: Long, isSystem: Boolean = false): InstalledAppInfo {
        val m = AppStorageMeasurement(
            packageComponent = StorageComponentMeasurement.exact(bytes),
            totalComponent = StorageComponentMeasurement.exact(bytes),
            source = StorageMeasurementSource.APK_ON_DISK
        )
        return InstalledAppInfo(
            packageName = pkg,
            appName = name,
            versionName = "1.0",
            versionCode = 1L,
            isSystemApp = isSystem,
            storageMeasurement = m
        )
    }

    @Test
    fun vaultViewModel_unconfiguredCreateLockWrongUnlockSearchAndDelete() = runTest(mainDispatcherRule.dispatcher) {
        val vaultDir = File(app.filesDir, "vault")
        val testVaultManager = VaultManager(vaultDir = vaultDir, ioDispatcher = mainDispatcherRule.dispatcher)
        val vm = VaultViewModel(app, injectedVaultManager = testVaultManager)
        runCurrent()
        assertTrue(vm.uiState.value is VaultUiState.Unconfigured)

        // Create vault -> Unlocked (use runCurrent() because idleCheckJob runs periodic delay while unlocked)
        vm.createVault("Master#123".toCharArray())
        runCurrent()
        assertTrue(vm.uiState.value is VaultUiState.Unlocked)

        // Lock -> Locked
        vm.lockVault()
        runCurrent()
        assertTrue(vm.uiState.value is VaultUiState.Locked)

        // Wrong password -> Locked with error
        vm.unlockVault("wrong".toCharArray())
        runCurrent()
        val lockedErr = vm.uiState.value as VaultUiState.Locked
        assertTrue(!lockedErr.error.isNullOrBlank())

        // Right password -> Unlocked, search toggle clears query
        vm.unlockVault("Master#123".toCharArray())
        runCurrent()
        vm.onSearchQueryChange("secret")
        val searchingState = vm.uiState.value as VaultUiState.Unlocked
        assertTrue(searchingState.isSearching)
        assertEquals("secret", searchingState.searchQuery)

        vm.toggleSearch(false)
        val afterToggle = vm.uiState.value as VaultUiState.Unlocked
        assertFalse(afterToggle.isSearching)
        assertEquals("", afterToggle.searchQuery)

        // Delete vault resets to Unconfigured & cancels idleCheckJob
        vm.deleteVault()
        advanceUntilIdle()
        assertTrue(vm.uiState.value is VaultUiState.Unconfigured)
    }

    @Test
    fun trashViewModel_sortViewModeSelectRestoreAndShredCleanupSelection() = runTest(mainDispatcherRule.dispatcher) {
        val workDir = tempFolder.newFolder("trash_vm_work")
        val trashDir = File(tempFolder.root, "trash_vm_store")
        val trashManager = TrashManager(app, mainDispatcherRule.dispatcher, trashDir)

        val f1 = File(workDir, "z_small.txt").apply { writeText("a") }
        val f2 = File(workDir, "a_large.txt").apply { writeText("a".repeat(200)) }
        // Trash f2 (a_large) first, then f1 (z_small) second so DELETED_DATE_DESC = [f1, f2],
        // guaranteeing NAME_ASC = [f2, f1] changes list order and emits a distinct StateFlow value!
        val e2 = trashManager.moveToTrash(f2.toNode()).getOrThrow()
        Thread.sleep(5)
        val e1 = trashManager.moveToTrash(f1.toNode()).getOrThrow()

        val vm = TrashViewModel(app, trashManager)

        vm.sortedEntries.test {
            // Drain initial stateIn emptyList and advance scheduler so combine/stateIn emit real list
            val firstList = awaitItem()
            advanceUntilIdle()
            val populated = if (firstList.isEmpty()) awaitItem() else firstList
            assertEquals(2, populated.size)

            vm.updateSortBy(TrashSortBy.NAME_ASC)
            advanceUntilIdle()
            assertEquals("a_large.txt", awaitItem().first().originalName)

            vm.updateSortBy(TrashSortBy.SIZE_ASC)
            advanceUntilIdle()
            assertEquals("z_small.txt", awaitItem().first().originalName)

            cancelAndIgnoreRemainingEvents()
        }

        // Toggle view mode
        assertEquals(TrashViewMode.LIST, vm.viewMode.value)
        vm.toggleViewMode()
        assertEquals(TrashViewMode.GRID, vm.viewMode.value)

        // Select all -> restore e1 -> selection drops e1, keeps e2
        vm.selectAll()
        assertEquals(setOf(e1.id, e2.id), vm.selectedIds.value)
        vm.restore(e1)
        advanceUntilIdle()
        assertEquals(setOf(e2.id), vm.selectedIds.value)
        assertTrue(f1.exists())

        // Shred e2 -> selection empty, trash empty
        vm.shredPermanently(e2)
        advanceUntilIdle()
        assertTrue(vm.selectedIds.value.isEmpty())
        assertTrue(vm.entries.value.isEmpty())
    }

    @Test
    fun backupViewModel_saveDeleteProfilePreviewAndCancelSafety() = runTest(mainDispatcherRule.dispatcher) {
        val repo = BackupProfileRepository(app)
        val engine = BackupEngine(ioDispatcher = mainDispatcherRule.dispatcher, repository = repo)
        val vm = BackupViewModel(app, repo, engine)

        val srcDir = tempFolder.newFolder("bk_src")
        val dstDir = tempFolder.newFolder("bk_dst")
        val profile = BackupProfile(
            id = "vm-bk-1",
            name = "VM Backup",
            sourcePaths = listOf(srcDir.absolutePath),
            destinationPath = dstDir.absolutePath,
            mode = BackupMode.COPY
        )

        vm.saveProfile(profile)
        advanceUntilIdle()
        assertTrue(vm.profiles.value.any { it.id == "vm-bk-1" })

        // Cancel when idle must stay clean
        vm.cancelExecution()
        assertFalse(vm.isExecuting.value)
        assertNull(vm.progress.value)

        vm.dismissPreview()
        vm.dismissLastReport()
        vm.clearError()

        vm.deleteProfile("vm-bk-1")
        advanceUntilIdle()
        assertFalse(vm.profiles.value.any { it.id == "vm-bk-1" })
    }

    @Test
    fun duplicateFinderViewModel_scanSelectKeepNewestOldestAndDelete() = runTest(mainDispatcherRule.dispatcher) {
        val scanDir = tempFolder.newFolder("dup_vm_root")
        val payload = TestPayloads.deterministicBytes(2048, 0x1F)
        val oldFile = File(scanDir, "old.bin").apply {
            writeBytes(payload)
            setLastModified(1_000_000L)
        }
        val newFile = File(scanDir, "new.bin").apply {
            writeBytes(payload)
            setLastModified(9_000_000L)
        }

        val vm = DuplicateFinderViewModel(
            ioDispatcher = mainDispatcherRule.dispatcher,
            engine = DuplicateFinderEngine(mainDispatcherRule.dispatcher),
            operationEngine = FileOperationEngine(mainDispatcherRule.dispatcher)
        )
        vm.setRootPath(scanDir.absolutePath)
        advanceUntilIdle()

        val success = vm.uiState.value as DuplicateFinderUiState.Success
        assertEquals(1, success.result.groups.size)

        // Keep newest selects ONLY old.bin
        vm.selectKeepNewest()
        assertEquals(setOf(oldFile.absolutePath), vm.selectedIds.value)

        // Keep oldest selects ONLY new.bin
        vm.selectKeepOldest()
        assertEquals(setOf(newFile.absolutePath), vm.selectedIds.value)

        // Permanently delete selected duplicate -> rescans to Empty
        vm.deleteSelected(permanent = true)
        advanceUntilIdle()
        assertTrue(vm.selectedIds.value.isEmpty())
        assertFalse(newFile.exists())
        assertTrue(oldFile.exists())
        assertTrue(vm.uiState.value is DuplicateFinderUiState.Empty)
    }

    @Test
    fun largeFilesViewModel_thresholdSwitchSelectionAndDelete() = runTest(mainDispatcherRule.dispatcher) {
        val scanDir = tempFolder.newFolder("large_vm_root")
        val f30 = File(scanDir, "30mb.bin").apply {
            RandomAccessFile(this, "rw").use { it.setLength(30L * 1024 * 1024) }
        }
        val f60 = File(scanDir, "60mb.bin").apply {
            RandomAccessFile(this, "rw").use { it.setLength(60L * 1024 * 1024) }
        }

        val vm = LargeFilesViewModel(
            ioDispatcher = mainDispatcherRule.dispatcher,
            scanner = LargeFilesScanner(mainDispatcherRule.dispatcher),
            operationEngine = FileOperationEngine(mainDispatcherRule.dispatcher)
        )
        vm.setRootPath(scanDir.absolutePath)
        vm.setThreshold(LargeFileThreshold.MB_25)
        advanceUntilIdle()

        val s25 = vm.uiState.value as LargeFilesUiState.Success
        assertEquals(2, s25.files.size)
        assertEquals(90L * 1024 * 1024, s25.totalBytes)

        // Raising threshold to 50 MB clears selection and shows only 60mb.bin
        vm.selectAll()
        assertEquals(2, vm.selectedIds.value.size)
        vm.setThreshold(LargeFileThreshold.MB_50)
        advanceUntilIdle()
        assertTrue(vm.selectedIds.value.isEmpty())
        val s50 = vm.uiState.value as LargeFilesUiState.Success
        assertEquals(listOf(f60.name), s50.files.map { it.name })

        // Cleanup delete
        vm.selectAll()
        vm.deleteSelected(permanent = true)
        advanceUntilIdle()
        assertFalse(f60.exists())
        assertTrue(f30.exists())
        assertTrue(vm.uiState.value is LargeFilesUiState.Empty)
    }

    @Test
    fun storageAnalyzer2ViewModel_tabSwitchingClearsSelectionAndScans() = runTest(mainDispatcherRule.dispatcher) {
        val scanDir = tempFolder.newFolder("analyzer_vm_root")
        File(scanDir, "empty_sub").mkdirs()
        File(scanDir, "photo.jpg").writeBytes(ByteArray(1024))

        val vm = StorageAnalyzer2ViewModel(
            engine = StorageAnalyzer2Engine(mainDispatcherRule.dispatcher),
            safetyValidator = CleanupSafetyValidator(mainDispatcherRule.dispatcher),
            ioDispatcher = mainDispatcherRule.dispatcher
        )
        vm.setRootPath(scanDir.absolutePath)
        advanceUntilIdle()

        vm.selectTab(StorageAnalyzerTab.EMPTY_FOLDERS)
        advanceUntilIdle()
        assertEquals(StorageAnalyzerTab.EMPTY_FOLDERS, vm.uiState.value.activeTab)
        assertEquals(1, vm.uiState.value.emptyFolders.size)

        vm.selectAll()
        assertEquals(1, vm.uiState.value.selectedIds.size)
        assertEquals(1, vm.getSelectedCleanupCandidates().size)

        // Switching tab must clear selection
        vm.selectTab(StorageAnalyzerTab.OVERVIEW)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.selectedIds.isEmpty())
    }

    @Test
    fun installedAppsViewModel_searchFilterSortAndSelectionStateMachine() = runTest(mainDispatcherRule.dispatcher) {
        val mockApps = listOf(
            fakeApp("com.example.alpha", "Alpha Notes", 50_000_000L, isSystem = false),
            fakeApp("com.example.beta", "Beta Player", 10_000_000L, isSystem = false),
            fakeApp("com.android.sys", "System Core", 90_000_000L, isSystem = true)
        )
        val repo = InstalledAppsRepository(
            context = app,
            ioDispatcher = mainDispatcherRule.dispatcher,
            mockApps = mockApps
        )
        val sysRepo = SystemStorageRepository(
            context = app,
            installedAppsRepository = repo,
            ioDispatcher = mainDispatcherRule.dispatcher,
            mockBreakdown = SystemStorageBreakdown(
                androidOsBytes = 10_000_000_000L,
                systemAppsBytes = 90_000_000L,
                systemAppsCount = 1,
                userAppsBytes = 60_000_000L,
                userAppsCount = 2
            )
        )

        val vm = InstalledAppsViewModel(app, repo, sysRepo)
        advanceUntilIdle()

        // Default filter = USER -> excludes system app
        assertFalse(vm.uiState.value.isLoading)
        assertEquals(2, vm.uiState.value.filteredApps.size)
        assertEquals("Alpha Notes", vm.uiState.value.filteredApps.first().appName)

        // Search filter
        vm.setSearchQuery("beta")
        assertEquals(1, vm.uiState.value.filteredApps.size)
        assertEquals("Beta Player", vm.uiState.value.filteredApps.first().appName)

        // Reset search, switch to ALL, sort NAME_ASC
        vm.setSearchQuery("")
        vm.setTypeFilter(AppTypeFilter.ALL)
        vm.setSortOrder(InstalledAppSortOrder.NAME_ASC)
        assertEquals(3, vm.uiState.value.filteredApps.size)
        assertEquals("Alpha Notes", vm.uiState.value.filteredApps.first().appName)

        // Selection toggle & selectAll toggle
        vm.toggleAppSelection("com.example.alpha")
        assertTrue(vm.uiState.value.isSelectionMode)
        vm.selectAll()
        assertEquals(3, vm.uiState.value.selectedPackageNames.size)
        vm.selectAll()
        assertTrue(vm.uiState.value.selectedPackageNames.isEmpty())
    }
}
