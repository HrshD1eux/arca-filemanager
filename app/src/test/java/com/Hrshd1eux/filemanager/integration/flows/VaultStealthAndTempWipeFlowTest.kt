package com.Hrshd1eux.filemanager.integration.flows

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.Hrshd1eux.filemanager.core.vault.VaultManager
import com.Hrshd1eux.filemanager.core.vault.backup.VaultBackupEngine
import com.Hrshd1eux.filemanager.core.vault.integrity.VaultIntegrityChecker
import com.Hrshd1eux.filemanager.core.vault.integrity.VaultIntegrityStatus
import com.Hrshd1eux.filemanager.core.vault.lock.VaultAutoLockTimeout
import com.Hrshd1eux.filemanager.core.vault.lock.VaultLockManager
import com.Hrshd1eux.filemanager.core.vault.lock.VaultLockSettings
import com.Hrshd1eux.filemanager.core.vault.search.VaultSearchEngine
import com.Hrshd1eux.filemanager.core.vault.stealth.VaultStealthSecurity
import com.Hrshd1eux.filemanager.core.vault.temp.VaultTempFileManager
import com.Hrshd1eux.filemanager.testing.MainDispatcherRule
import com.Hrshd1eux.filemanager.testing.TestPayloads
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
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
import java.security.GeneralSecurityException

/**
 * Tier 1/2 interconnected torture flow:
 * Create Vault -> wrong password rejected -> unlock -> Stealth trigger code hashing/verification
 * -> import file (encrypt & delete source) -> 1-bit ciphertext tamper fails AES-GCM auth
 * -> in-memory search -> VaultTempFileManager zero-wipe on lock -> change password (old fails, new works)
 * -> export exact bytes -> backup & corrupt-backup reject -> VaultIntegrityChecker status checks.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VaultStealthAndTempWipeFlowTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var context: Context
    private lateinit var vaultDir: File
    private lateinit var importDir: File
    private lateinit var exportDir: File
    private lateinit var tempDir: File
    private lateinit var vaultManager: VaultManager
    private lateinit var vaultLockManager: VaultLockManager
    private lateinit var tempFileManager: VaultTempFileManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("arca_vault_lock_prefs", Context.MODE_PRIVATE).edit().clear().commit()

        vaultDir = tempFolder.newFolder("arca_vault")
        importDir = tempFolder.newFolder("import_src")
        exportDir = tempFolder.newFolder("export_dst")
        tempDir = tempFolder.newFolder("vault_temp")

        vaultManager = VaultManager(
            vaultDir = vaultDir,
            ioDispatcher = mainDispatcherRule.dispatcher
        )
        vaultLockManager = VaultLockManager(context = context, vaultManager = vaultManager)
        tempFileManager = VaultTempFileManager(tempDir)
    }

    @Test
    fun fullVaultLifecycle_createImportSearchTempWipeChangePwdExportBackupAndIntegrity() =
        runTest(mainDispatcherRule.dispatcher) {
            val initialPwd = "VaultMaster#1"
            val updatedPwd = "VaultMaster#2_Rotated"

            // 1. Create Vault
            assertFalse(vaultManager.isConfigured())
            vaultManager.createVault(initialPwd.toCharArray()).getOrThrow()
            assertTrue(vaultManager.isConfigured())
            assertTrue(vaultManager.isUnlocked())

            // 2. Lock -> wrong password rejected -> unlock succeeds
            vaultManager.lock()
            assertFalse(vaultManager.isUnlocked())
            val wrongUnlock = vaultManager.unlock("WrongPwd!".toCharArray())
            assertTrue("Wrong password must fail unlock", wrongUnlock.isFailure)
            assertFalse(vaultManager.isUnlocked())
            vaultManager.unlock(initialPwd.toCharArray()).getOrThrow()
            assertTrue(vaultManager.isUnlocked())

            // 3. Configure Stealth trigger code and verify match vs non-match (math/decoy)
            val stealthCreds = VaultStealthSecurity.createStealthCredentials("#9090")
            vaultLockManager.updateSettings(
                VaultLockSettings(
                    autoLockTimeout = VaultAutoLockTimeout.IMMEDIATELY,
                    lockOnBackground = true,
                    lockOnScreenOff = true,
                    isVaultHidden = true,
                    secretCodeSalt = stealthCreds.saltHex,
                    secretCodeHash = stealthCreds.hashHex,
                    encryptedSecretCode = stealthCreds.encryptedPayloadHex
                )
            )
            assertTrue(vaultLockManager.matchesSecretCode("#9090"))
            assertFalse("Regular calculator math expression must NOT unlock stealth gate", vaultLockManager.matchesSecretCode("2+2=4"))
            assertFalse(vaultLockManager.matchesSecretCode("#0000"))
            assertEquals("#9090", VaultStealthSecurity.decryptCode(stealthCreds.encryptedPayloadHex, stealthCreds.saltHex))

            // 4. Import file across 64KB chunk boundary with deleteOriginals=true
            val originalBytes = TestPayloads.deterministicBytes(TestPayloads.CHUNK_64K + 19, 0x6B)
            val secretDoc = File(importDir, "passport_scan.bin").apply { writeBytes(originalBytes) }
            val imported = vaultManager.importFiles(
                sources = listOf(secretDoc),
                deleteOriginals = true
            ).getOrThrow()
            assertEquals(1, imported.size)
            assertFalse("Source file must be removed when deleteOriginals=true", secretDoc.exists())

            val entry = imported.first()
            val encFile = File(vaultDir, "data/${entry.encryptedFileName}")
            assertTrue("Encrypted payload file must exist on disk", encFile.exists())

            // 5. In-memory search matches filename & extension, rejects unrelated query
            val hits = VaultSearchEngine.search(vaultManager.getAllFiles(), "passport bin")
            assertEquals(1, hits.size)
            assertEquals(entry.id, hits.first().id)
            assertTrue(VaultSearchEngine.search(vaultManager.getAllFiles(), "nonexistent").isEmpty())

            // 6. Integrity check is PRISTINE
            val checker = VaultIntegrityChecker(vaultManager)
            assertEquals(VaultIntegrityStatus.PRISTINE, checker.performIntegrityCheck().status)

            // 7. Temp file creation & secure wipe on lock
            val tempViewFile = tempFileManager.createTempFile("preview_", ".bin")
            tempViewFile.writeBytes(originalBytes)
            assertTrue(tempViewFile.exists())

            vaultLockManager.onAppBackgrounded()
            assertFalse("Vault must lock on background with IMMEDIATELY timeout", vaultManager.isUnlocked())
            tempFileManager.wipeAllTempFiles()
            assertFalse("Temp preview file must be deleted on wipe", tempViewFile.exists())
            assertTrue("Temp directory must be empty after wipe", tempDir.listFiles().isNullOrEmpty())

            // 8. Re-unlock and change password (old fails, new works)
            vaultManager.unlock(initialPwd.toCharArray()).getOrThrow()
            val wrongChange = vaultManager.changePassword("bad-old".toCharArray(), updatedPwd.toCharArray())
            assertTrue(wrongChange.isFailure)

            vaultManager.changePassword(initialPwd.toCharArray(), updatedPwd.toCharArray()).getOrThrow()
            vaultManager.lock()
            assertTrue("Old password must fail after rotation", vaultManager.unlock(initialPwd.toCharArray()).isFailure)
            vaultManager.unlock(updatedPwd.toCharArray()).getOrThrow()

            // 9. Export decrypts exact original bytes
            val exportedCount = vaultManager.exportEntries(setOf(entry.id), exportDir).getOrThrow()
            assertEquals(1, exportedCount)
            val exportedFile = File(exportDir, "passport_scan.bin")
            assertTrue(exportedFile.exists())
            assertArrayEquals(originalBytes, exportedFile.readBytes())

            // 10. Verified backup creation + restore into fresh dir + corrupt backup rejection
            val backupEngine = VaultBackupEngine(vaultDir = vaultDir, ioDispatcher = mainDispatcherRule.dispatcher)
            val backupZip = File(tempFolder.root, "vault_backup.zip")
            val report = backupEngine.createBackup(backupZip).getOrThrow()
            assertTrue(report.isVerifiedRestoreTested)
            assertEquals(1, report.filesCount)

            val restoredVaultDir = tempFolder.newFolder("restored_vault")
            val restoredCount = backupEngine.restoreFromBackup(backupZip, restoredVaultDir).getOrThrow()
            assertEquals(1, restoredCount)
            val restoredManager = VaultManager(restoredVaultDir, ioDispatcher = mainDispatcherRule.dispatcher)
            restoredManager.unlock(updatedPwd.toCharArray()).getOrThrow()
            assertArrayEquals(originalBytes, restoredManager.decryptToMemory(restoredManager.getAllFiles().first()).getOrThrow())

            // Corrupt backup rejected
            val corruptBackup = File(tempFolder.root, "corrupt_backup.zip").apply { writeText("NOT_A_ZIP_BACKUP") }
            val corruptRestore = backupEngine.restoreFromBackup(corruptBackup, tempFolder.newFolder("bad_restore"))
            assertTrue("Corrupt backup must be rejected", corruptRestore.isFailure)
        }

    @Test
    fun ciphertextTamper_singleBitFlip_failsAesGcmAuthentication() = runTest(mainDispatcherRule.dispatcher) {
        vaultManager.createVault("TamperTest#99".toCharArray()).getOrThrow()
        val src = File(importDir, "integrity.bin").apply {
            writeBytes(TestPayloads.deterministicBytes(4096, 0x2A))
        }
        val entry = vaultManager.importFiles(listOf(src)).getOrThrow().first()
        val encFile = File(vaultDir, "data/${entry.encryptedFileName}")

        // Flip 1 bit in the encrypted payload bytes (past header/IV)
        val raw = encFile.readBytes()
        val flipIndex = raw.size - 8
        raw[flipIndex] = (raw[flipIndex].toInt() xor 0x01).toByte()
        encFile.writeBytes(raw)

        val decryptResult = vaultManager.decryptToMemory(entry)
        assertTrue("Tampered ciphertext MUST fail GCM authentication", decryptResult.isFailure)
        val ex = decryptResult.exceptionOrNull()
        assertNotNull(ex)
        assertTrue(
            "Expected GeneralSecurityException/AEADBadTagException, got $ex",
            ex is GeneralSecurityException || ex?.cause is GeneralSecurityException
        )
    }

    @Test
    fun integrityChecker_detectsOrphanFilesAndMissingManifestPayload() = runTest(mainDispatcherRule.dispatcher) {
        vaultManager.createVault("Integrity#1".toCharArray()).getOrThrow()
        val src = File(importDir, "tracked.txt").apply { writeText("tracked content") }
        val entry = vaultManager.importFiles(listOf(src)).getOrThrow().first()
        val checker = VaultIntegrityChecker(vaultManager)

        // Add orphan file
        val orphan = File(vaultDir, "data/orphan_stray.enc").apply { writeText("stray") }
        val orphanReport = checker.performIntegrityCheck()
        assertEquals(VaultIntegrityStatus.WARNING_ORPHANS, orphanReport.status)
        assertTrue(orphanReport.orphanFiles.contains("orphan_stray.enc"))

        // Remove orphan & delete tracked payload -> ERROR_MISSING_FILES
        orphan.delete()
        File(vaultDir, "data/${entry.encryptedFileName}").delete()
        val missingReport = checker.performIntegrityCheck()
        assertEquals(VaultIntegrityStatus.ERROR_MISSING_FILES, missingReport.status)
        assertEquals(1, missingReport.missingEntries.size)
    }
}
