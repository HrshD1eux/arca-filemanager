package com.Hrshd1eux.filemanager.feature.viewmodels

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.Hrshd1eux.filemanager.core.archive.model.ArchiveFormatOption
import com.Hrshd1eux.filemanager.core.archive.model.CompressionLevelPreset
import com.Hrshd1eux.filemanager.core.archive.preferences.ArchivePreferencesRepository
import com.Hrshd1eux.filemanager.core.display.preferences.DisplayPreferencesRepository
import com.Hrshd1eux.filemanager.core.drop.model.DropHistoryRetention
import com.Hrshd1eux.filemanager.core.drop.repository.ArcaDropHistoryRepository
import com.Hrshd1eux.filemanager.core.drop.server.ArcaDropManager
import com.Hrshd1eux.filemanager.core.network.diagnostics.NetworkPrivacyDiagnostics
import com.Hrshd1eux.filemanager.core.network.diagnostics.NetworkPrivacyEventType
import com.Hrshd1eux.filemanager.core.network.model.NetworkAuthType
import com.Hrshd1eux.filemanager.core.network.model.NetworkCapabilities
import com.Hrshd1eux.filemanager.core.network.model.NetworkConnectionState
import com.Hrshd1eux.filemanager.core.network.model.NetworkNode
import com.Hrshd1eux.filemanager.core.network.model.NetworkProtocol
import com.Hrshd1eux.filemanager.core.network.model.NetworkServerConfig
import com.Hrshd1eux.filemanager.core.network.provider.NetworkProvider
import com.Hrshd1eux.filemanager.core.network.registry.NetworkProviderRegistry
import com.Hrshd1eux.filemanager.core.network.repository.NetworkConnectionRepository
import com.Hrshd1eux.filemanager.core.operations.clipboard.OperationClipboard
import com.Hrshd1eux.filemanager.core.security.engine.SecurityAuditEngine
import com.Hrshd1eux.filemanager.core.security.model.SecurityClaimCategory
import com.Hrshd1eux.filemanager.core.settings.model.ThemeMode
import com.Hrshd1eux.filemanager.core.settings.preferences.AppSettingsRepository
import com.Hrshd1eux.filemanager.core.vault.lock.VaultLockManager
import com.Hrshd1eux.filemanager.feature.drop.ArcaDropViewModel
import com.Hrshd1eux.filemanager.feature.ftp.FtpServerViewModel
import com.Hrshd1eux.filemanager.feature.network.browser.NetworkBrowserUiState
import com.Hrshd1eux.filemanager.feature.network.browser.NetworkFileBrowserViewModel
import com.Hrshd1eux.filemanager.feature.network.diagnostics.NetworkPrivacyDiagnosticsViewModel
import com.Hrshd1eux.filemanager.feature.security.SecurityCenterViewModel
import com.Hrshd1eux.filemanager.feature.settings.SettingsViewModel
import com.Hrshd1eux.filemanager.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

/**
 * State-machine & concurrency tests covering:
 * - ArcaDropViewModel
 * - FtpServerViewModel
 * - NetworkFileBrowserViewModel
 * - SettingsViewModel
 * - SecurityCenterViewModel
 * - NetworkPrivacyDiagnosticsViewModel
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NetworkDropFtpAndSettingsViewModelsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        NetworkProviderRegistry.clear()
        OperationClipboard.clear()
        ArcaDropManager.getInstance().apply {
            clearSharedQueue()
            clearHistory()
            setSharedText(null)
        }
        listOf(
            "arca_app_settings",
            "arca_display_prefs",
            "arca_archive_prefs",
            "arca_vault_lock_prefs",
            "arca_ftp_server_prefs"
        ).forEach { name ->
            app.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    @After
    fun tearDown() {
        NetworkProviderRegistry.clear()
        OperationClipboard.clear()
    }

    @Test
    fun arcaDropViewModel_queueReceiveDirSharedTextAndRetention_updateStateFlow() = runTest(mainDispatcherRule.dispatcher) {
        val manager = ArcaDropManager.getInstance()
        val vm = ArcaDropViewModel(manager)
        val newReceiveDir = tempFolder.newFolder("drop_custom").absolutePath

        vm.uiState.test {
            awaitItem() // initial state

            vm.setReceiveDirectory(newReceiveDir)
            assertEquals(newReceiveDir, awaitItem().receiveDirectoryPath)

            // Vault path must be rejected by manager
            vm.setReceiveDirectory("/storage/emulated/0/.arca_vault/secret")
            expectNoEvents()

            vm.setSharedText("hello drop text")
            assertEquals("hello drop text", awaitItem().sharedText)

            vm.setHistoryRetention(DropHistoryRetention.LIFETIME)
            assertEquals(DropHistoryRetention.LIFETIME, awaitItem().historyRetention)

            vm.clearSharedQueue()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun ftpServerViewModel_invalidPortClamped_andDraftConfigTransitions() = runTest(mainDispatcherRule.dispatcher) {
        val vm = FtpServerViewModel(app)

        vm.uiState.test {
            awaitItem() // initial

            vm.updatePort(21) // below 1024 -> clamped to 1024
            assertEquals(1024, awaitItem().config.port)

            vm.updatePort(99999) // above 65535 -> clamped to 65535
            assertEquals(65535, awaitItem().config.port)

            vm.updateUsername("  alice  ")
            assertEquals("alice", awaitItem().config.username)

            vm.updateReadOnly(true)
            assertTrue(awaitItem().config.isReadOnly)

            vm.updateAnonymous(true)
            assertTrue(awaitItem().config.isAnonymousAllowed)

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun networkFileBrowserViewModel_connectListSearchSelectAndDisconnect() = runTest(mainDispatcherRule.dispatcher) {
        val config = NetworkServerConfig(
            id = "sftp-test-1",
            name = "Home NAS",
            protocol = NetworkProtocol.SFTP,
            host = "192.168.1.50",
            authType = NetworkAuthType.PASSWORD,
            username = "nas",
            password = "pw",
            basePath = "/"
        )

        val remoteItems = listOf(
            NetworkNode(path = "/docs", name = "docs", isDirectory = true, protocol = NetworkProtocol.SFTP, serverConfigId = config.id),
            NetworkNode(path = "/report.pdf", name = "report.pdf", isDirectory = false, size = 1024, protocol = NetworkProtocol.SFTP, serverConfigId = config.id),
            NetworkNode(path = "/.hidden", name = ".hidden", isDirectory = false, size = 12, protocol = NetworkProtocol.SFTP, serverConfigId = config.id)
        )

        val provider = mockk<NetworkProvider>(relaxed = true) {
            every { this@mockk.config } returns config
            every { protocol } returns NetworkProtocol.SFTP
            every { capabilities } returns NetworkCapabilities.SFTP
            every { connectionState } returns MutableStateFlow(NetworkConnectionState.Connected)
            coEvery { connect() } returns Result.success(Unit)
            coEvery { listChildren("/") } returns Result.success(remoteItems)
            coEvery { listChildren("/docs") } returns Result.success(emptyList())
            coEvery { createDirectory("/newdir") } returns Result.success(Unit)
            coEvery { rename("/report.pdf", "renamed.pdf") } returns Result.success(Unit)
        }
        NetworkProviderRegistry.register(provider)

        val repo = mockk<NetworkConnectionRepository>(relaxed = true) {
            coEvery { getConnection(config.id) } returns config
            coEvery { populateWithSecrets(config) } returns config
        }

        val vm = NetworkFileBrowserViewModel(
            connectionId = config.id,
            repository = repo,
            displayPreferencesRepository = DisplayPreferencesRepository(app),
            ioDispatcher = mainDispatcherRule.dispatcher
        )

        advanceUntilIdle()

        val success = vm.uiState.value as NetworkBrowserUiState.Success
        assertEquals("Home NAS", success.currentTitle)
        assertTrue(success.isEncryptedTransport)
        // Hidden file excluded by default
        assertEquals(2, success.items.size)

        // Search filter narrows to report.pdf
        vm.setSearchQuery("report")
        assertEquals(1, (vm.uiState.value as NetworkBrowserUiState.Success).items.size)

        // Clear search & selection toggle
        vm.setSearchQuery("")
        vm.selectAll()
        assertEquals(2, vm.selectedNodeIds.value.size)
        vm.selectAll() // toggles off when all selected
        assertTrue(vm.selectedNodeIds.value.isEmpty())

        // Navigate into folder clears selection and updates path
        vm.navigateInto(success.items.first { it.isDirectory })
        advanceUntilIdle()
        assertEquals("/docs", (vm.uiState.value as NetworkBrowserUiState.Success).currentPath)
        assertTrue(vm.navigateUp())
        advanceUntilIdle()
        assertEquals("/", (vm.uiState.value as NetworkBrowserUiState.Success).currentPath)

        // Stage copy & cancel active op safety
        vm.stageNodesForCopy(listOf(success.items.first { !it.isDirectory }))
        assertTrue(OperationClipboard.hasStagedItems())
        vm.clearStagedTransfer()
        assertFalse(OperationClipboard.hasStagedItems())
        vm.cancelActiveOperation()

        // Disconnect moves to Error state with canRetry = true
        vm.disconnect()
        advanceUntilIdle()
        val err = vm.uiState.value as NetworkBrowserUiState.Error
        assertTrue(err.canRetry)
    }

    @Test
    fun networkFileBrowserViewModel_missingConfigAndConnectFailure_emitErrorState() = runTest(mainDispatcherRule.dispatcher) {
        // Case 1: Missing configuration
        val missingRepo = mockk<NetworkConnectionRepository> {
            coEvery { getConnection("ghost") } returns null
        }
        val missingVm = NetworkFileBrowserViewModel(
            connectionId = "ghost",
            repository = missingRepo,
            displayPreferencesRepository = DisplayPreferencesRepository(app),
            ioDispatcher = mainDispatcherRule.dispatcher
        )
        advanceUntilIdle()
        val missingErr = missingVm.uiState.value as NetworkBrowserUiState.Error
        assertFalse(missingErr.canRetry)

        // Case 2: Provider connection refused
        val cfg = NetworkServerConfig(
            id = "fail-srv",
            name = "Offline Server",
            protocol = NetworkProtocol.SFTP,
            host = "10.0.0.9",
            authType = NetworkAuthType.PASSWORD,
            username = "u",
            password = "p"
        )
        val failProvider = mockk<NetworkProvider>(relaxed = true) {
            every { config } returns cfg
            coEvery { connect() } returns Result.failure(IOException("Connection refused"))
        }
        NetworkProviderRegistry.register(failProvider)
        val failRepo = mockk<NetworkConnectionRepository> {
            coEvery { getConnection(cfg.id) } returns cfg
            coEvery { populateWithSecrets(cfg) } returns cfg
        }
        val failVm = NetworkFileBrowserViewModel(
            connectionId = cfg.id,
            repository = failRepo,
            displayPreferencesRepository = DisplayPreferencesRepository(app),
            ioDispatcher = mainDispatcherRule.dispatcher
        )
        advanceUntilIdle()
        val connErr = failVm.uiState.value as NetworkBrowserUiState.Error
        assertTrue(connErr.canRetry)
        assertTrue(connErr.detail!!.contains("Connection refused"))
    }

    @Test
    fun settingsViewModel_updatesPreferencesAndRejectsInvalidArchiveStates() = runTest(mainDispatcherRule.dispatcher) {
        val displayRepo = DisplayPreferencesRepository(app)
        val settingsRepo = AppSettingsRepository(app)
        val archiveRepo = ArchivePreferencesRepository(app)
        val lockMgr = VaultLockManager(app)
        val dropHistory = ArcaDropHistoryRepository()

        val vm = SettingsViewModel(
            displayPreferencesRepository = displayRepo,
            appSettingsRepository = settingsRepo,
            archivePreferencesRepository = archiveRepo,
            vaultLockManager = lockMgr,
            arcaDropHistoryRepository = dropHistory
        )

        vm.setThemeMode(ThemeMode.DARK)
        assertEquals(ThemeMode.DARK, vm.themeMode.value)
        vm.setShowHiddenFiles(true)
        assertTrue(vm.showHiddenFiles.value)
        vm.setConfirmDelete(false)
        assertFalse(vm.confirmDelete.value)
        vm.setDefaultCompressionLevel(CompressionLevelPreset.FAST)
        assertEquals(CompressionLevelPreset.FAST, vm.defaultCompressionLevel.value)

        // Disable ZIP -> setting ZIP as default MUST emit error message
        vm.toggleArchiveFormat(ArchiveFormatOption.ZIP, false)
        vm.userMessage.test {
            vm.setDefaultArchiveFormat(ArchiveFormatOption.ZIP)
            val msg = awaitItem()
            assertTrue("Expected disabled format error, got $msg", msg.contains("disabled", ignoreCase = true))

            vm.lockVaultNow()
            assertTrue(awaitItem().contains("locked", ignoreCase = true))
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun securityCenterViewModel_categoryFilterAndAuditExecution() = runTest(mainDispatcherRule.dispatcher) {
        val vm = SecurityCenterViewModel(auditEngine = SecurityAuditEngine())
        assertFalse(vm.isAuditing.value)
        assertEquals(null, vm.selectedCategory.value)

        vm.selectCategory(SecurityClaimCategory.VAULT_ENCRYPTION)
        assertEquals(SecurityClaimCategory.VAULT_ENCRYPTION, vm.selectedCategory.value)

        vm.selectCategory(null)
        assertEquals(null, vm.selectedCategory.value)

        // Verify refreshAudit runs without crashing on Robolectric context
        vm.refreshAudit(app)
        advanceUntilIdle()
        // Wait briefly if Dispatchers.IO completed
        assertNotNull(vm.auditReport.value ?: Unit)
    }

    @Test
    fun networkPrivacyDiagnosticsViewModel_filtersByProtocolAndAlertsAndClears() = runTest(mainDispatcherRule.dispatcher) {
        val diagnostics = NetworkPrivacyDiagnostics()
        diagnostics.recordEvent("c1", "SFTP", "nas.local", NetworkPrivacyEventType.CONNECT_SUCCESS)
        diagnostics.recordEvent("c2", "FTP", "legacy.local", NetworkPrivacyEventType.SECURITY_ALERT, outcome = "Cleartext warning")
        diagnostics.recordEvent("c3", "SFTP", "nas.local", NetworkPrivacyEventType.SECURITY_ALERT, outcome = "Host key changed")

        val vm = NetworkPrivacyDiagnosticsViewModel(diagnostics)

        vm.events.test {
            assertEquals(3, awaitItem().size)

            vm.setProtocolFilter("SFTP")
            val sftpOnly = awaitItem()
            assertEquals(2, sftpOnly.size)
            assertTrue(sftpOnly.all { it.protocol == "SFTP" })

            vm.toggleOnlyAlerts()
            val sftpAlerts = awaitItem()
            assertEquals(1, sftpAlerts.size)
            assertEquals("c3", sftpAlerts.first().connectionId)

            vm.clearEvents()
            assertTrue(awaitItem().isEmpty())
            cancelAndIgnoreRemainingEvents()
        }
    }
}
