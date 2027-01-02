package com.Hrshd1eux.filemanager.core.ruthless

import com.Hrshd1eux.filemanager.core.cleaner.engine.CleanupSafetyValidator
import com.Hrshd1eux.filemanager.core.cleaner.model.CleanupCandidate
import com.Hrshd1eux.filemanager.core.cleaner.model.RevalidationStatus
import com.Hrshd1eux.filemanager.core.crypto.CryptoEngine
import com.Hrshd1eux.filemanager.core.crypto.aead.AeadCipherEngine
import com.Hrshd1eux.filemanager.core.crypto.aead.EncryptedPayload
import com.Hrshd1eux.filemanager.core.crypto.kdf.KeyDerivationEngine
import com.Hrshd1eux.filemanager.core.privacy.NotificationPrivacyGuard
import com.Hrshd1eux.filemanager.core.storage.model.StorageCategory
import com.Hrshd1eux.filemanager.core.vault.stealth.VaultStealthSecurity
import com.Hrshd1eux.filemanager.testing.TestPayloads
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

class CryptoVaultAndSecurityRuthlessTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val aead = AeadCipherEngine()
    private val kdf = KeyDerivationEngine()

    private fun testKey(seed: Byte = 0x2A): SecretKey =
        SecretKeySpec(TestPayloads.deterministicBytes(32, seed), "AES")

    // --- AeadCipherEngine ---

    @Test
    fun aeadPayload_roundTripAndIvUniquenessAcross50Runs() {
        val key = testKey()
        val plaintext = "Secret ARCA Payload 🔐".toByteArray()
        val aad = "doc-id:42".toByteArray()
        val ivHexes = mutableSetOf<String>()

        repeat(50) {
            val enc = aead.encryptPayload(plaintext, key, aad)
            assertEquals(12, enc.iv.size)
            ivHexes.add(enc.iv.joinToString("") { "%02x".format(it) })
            assertArrayEquals(plaintext, aead.decryptPayload(enc, key, aad))
        }
        assertEquals("Every GCM nonce MUST be unique across 50 encryptions", 50, ivHexes.size)
    }

    @Test
    fun aeadPayload_oneBitFlipInIvCiphertextTagOrAadOrWrongKeyThrows() {
        val key = testKey(0x11)
        val wrongKey = testKey(0x22)
        val plaintext = TestPayloads.deterministicBytes(512)
        val aad = "meta-v1".toByteArray()
        val enc = aead.encryptPayload(plaintext, key, aad)

        // Flip 1 bit in IV
        val badIv = enc.iv.copyOf().apply { this[0] = (this[0].toInt() xor 0x01).toByte() }
        assertThrowsSecurity { aead.decryptPayload(EncryptedPayload(badIv, enc.ciphertextWithTag), key, aad) }

        // Flip 1 bit in ciphertext body
        val badCt = enc.ciphertextWithTag.copyOf().apply { this[0] = (this[0].toInt() xor 0x01).toByte() }
        assertThrowsSecurity { aead.decryptPayload(EncryptedPayload(enc.iv, badCt), key, aad) }

        // Flip 1 bit in auth tag (last byte)
        val badTag = enc.ciphertextWithTag.copyOf().apply { this[lastIndex] = (this[lastIndex].toInt() xor 0x01).toByte() }
        assertThrowsSecurity { aead.decryptPayload(EncryptedPayload(enc.iv, badTag), key, aad) }

        // Wrong AAD
        assertThrowsSecurity { aead.decryptPayload(enc, key, "meta-v2".toByteArray()) }

        // Wrong key
        assertThrowsSecurity { aead.decryptPayload(enc, wrongKey, aad) }
    }

    @Test
    fun aeadStream_exact64KBoundariesRoundTripAndTamperDetection() = runTest {
        val key = testKey()
        val dispatcher = StandardTestDispatcher(testScheduler)

        for (size in TestPayloads.BOUNDARY_SIZES) {
            val plaintext = TestPayloads.deterministicBytes(size, (size and 0x7F).toByte())
            val encOut = ByteArrayOutputStream()
            aead.encryptStream(ByteArrayInputStream(plaintext), encOut, key, dispatcher)
            val cipherStream = encOut.toByteArray()

            val decOut = ByteArrayOutputStream()
            aead.decryptStream(ByteArrayInputStream(cipherStream), decOut, key, dispatcher)
            assertArrayEquals("Stream round-trip failed for size $size", plaintext, decOut.toByteArray())

            // Corrupt magic header byte
            val badHeader = cipherStream.copyOf().apply { this[0] = (this[0].toInt() xor 0x01).toByte() }
            try {
                aead.decryptStream(ByteArrayInputStream(badHeader), ByteArrayOutputStream(), key, dispatcher)
                fail("Corrupted header must throw for size $size")
            } catch (_: GeneralSecurityException) {
                // expected
            }
        }
    }

    @Test
    fun aeadStream_chunkReorderingAttackIsRejectedBySequenceAad() = runTest {
        val key = testKey()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val twoChunks = TestPayloads.deterministicBytes(TestPayloads.CHUNK_64K * 2, 0x44)
        val encOut = ByteArrayOutputStream()
        aead.encryptStream(ByteArrayInputStream(twoChunks), encOut, key, dispatcher)
        val bytes = encOut.toByteArray()

        // Frame format: [8-byte magic] [4-byte len][12-byte iv][ct] [4-byte len][12-byte iv][ct] [4-byte 0]
        val magic = bytes.copyOfRange(0, 8)
        val buf = ByteBuffer.wrap(bytes, 8, bytes.size - 8)
        val len1 = buf.int
        val frame1Start = 8
        val frame1End = frame1Start + 4 + 12 + len1
        val frame1 = bytes.copyOfRange(frame1Start, frame1End)

        val buf2 = ByteBuffer.wrap(bytes, frame1End, bytes.size - frame1End)
        val len2 = buf2.int
        val frame2End = frame1End + 4 + 12 + len2
        val frame2 = bytes.copyOfRange(frame1End, frame2End)
        val eof = bytes.copyOfRange(frame2End, bytes.size)

        val swapped = magic + frame2 + frame1 + eof
        try {
            aead.decryptStream(ByteArrayInputStream(swapped), ByteArrayOutputStream(), key, dispatcher)
            fail("Swapping encrypted chunks MUST fail authentication via sequence AAD")
        } catch (_: GeneralSecurityException) {
            // expected
        }
    }

    @Test
    fun aeadStream_rejectsBitFlipInCiphertextAndMalformedFrameSize() = runTest {
        val key = testKey()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val plaintext = TestPayloads.deterministicBytes(1024)
        val encOut = ByteArrayOutputStream()
        aead.encryptStream(ByteArrayInputStream(plaintext), encOut, key, dispatcher)
        val valid = encOut.toByteArray()

        // Flip bit inside first frame ciphertext/tag
        val flipped = valid.copyOf().apply { this[valid.size - 6] = (this[valid.size - 6].toInt() xor 0x01).toByte() }
        try {
            aead.decryptStream(ByteArrayInputStream(flipped), ByteArrayOutputStream(), key, dispatcher)
            fail("1-bit flip in stream payload must throw")
        } catch (_: GeneralSecurityException) {
            // expected
        }

        // Negative frame length
        val negLen = valid.copyOfRange(0, 8) + byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte())
        try {
            aead.decryptStream(ByteArrayInputStream(negLen), ByteArrayOutputStream(), key, dispatcher)
            fail("Negative frame length must throw")
        } catch (_: GeneralSecurityException) {
            // expected
        }
    }

    // --- KeyDerivationEngine ---

    @Test
    fun kdf_rejectsWeakInputsAndSupportsUnicodePasswords() {
        val salt = TestPayloads.deterministicBytes(16, 0x07)

        assertThrowsIllegalArg { kdf.deriveKeyFromPassword(charArrayOf(), salt, 10_000) }
        assertThrowsIllegalArg { kdf.deriveKeyFromPassword("pw".toCharArray(), byteArrayOf(), 10_000) }
        assertThrowsIllegalArg { kdf.deriveKeyFromPassword("pw".toCharArray(), salt, 9_999) }

        val unicodePw = "नमस्ते_🔐_日本語".toCharArray()
        val k1 = kdf.deriveKeyFromPassword(unicodePw, salt, 10_000)
        val k2 = kdf.deriveKeyFromPassword(unicodePw, salt, 10_000)
        val k3 = kdf.deriveKeyFromPassword(unicodePw, TestPayloads.deterministicBytes(16, 0x08), 10_000)

        assertEquals(32, k1.encoded.size)
        assertArrayEquals(k1.encoded, k2.encoded)
        assertFalse("Different salts must yield different keys", k1.encoded.contentEquals(k3.encoded))
    }

    @Test
    fun kdf_expandSubKeyProducesDistinctDeterministicSubkeysAndValidatesBounds() {
        val master = testKey()
        val s1 = kdf.expandSubKey(master, "metadata".toByteArray(), 32)
        val s1Again = kdf.expandSubKey(master, "metadata".toByteArray(), 32)
        val s2 = kdf.expandSubKey(master, "thumbnail".toByteArray(), 32)
        assertArrayEquals(s1.encoded, s1Again.encoded)
        assertFalse(s1.encoded.contentEquals(s2.encoded))

        assertThrowsIllegalArg { kdf.expandSubKey(master, "x".toByteArray(), 0) }
        assertThrowsIllegalArg { kdf.expandSubKey(master, "x".toByteArray(), 255 * 32 + 1) }
    }

    // --- CryptoEngine ---

    @Test
    fun cryptoEngine_encryptDecryptFileAndWipeZeroizesMemory() = runTest {
        val engine = CryptoEngine(ioDispatcher = StandardTestDispatcher(testScheduler))
        val key = testKey()
        val src = tempFolder.newFile("plain.bin").apply {
            writeBytes(TestPayloads.deterministicBytes(TestPayloads.CHUNK_64K + 1))
        }
        val enc = File(tempFolder.root, "enc.vault")
        val dec = File(tempFolder.root, "dec.bin")

        engine.encryptFile(src, enc, key)
        assertFalse("Encrypted bytes must not equal plaintext", src.readBytes().contentEquals(enc.readBytes()))

        engine.decryptFile(enc, dec, key)
        assertArrayEquals(src.readBytes(), dec.readBytes())

        // Missing file & directory rejected
        val missing = File(tempFolder.root, "nope.bin")
        val dir = tempFolder.newFolder("not_a_file")
        assertThrowsIllegalArgSuspend { engine.encryptFile(missing, enc, key) }
        assertThrowsIllegalArgSuspend { engine.decryptFile(dir, dec, key) }

        // Wipe sensitive arrays
        val secretBytes = byteArrayOf(1, 2, 3, 4)
        val secretChars = charArrayOf('p', 'a', 's', 's')
        engine.wipeSensitiveData(secretBytes, null)
        engine.wipeSensitiveData(secretChars)
        engine.wipeSensitiveData(null as CharArray?)
        assertArrayEquals(byteArrayOf(0, 0, 0, 0), secretBytes)
        assertArrayEquals(charArrayOf('\u0000', '\u0000', '\u0000', '\u0000'), secretChars)
    }

    // --- VaultStealthSecurity ---

    @Test
    fun vaultStealthSecurity_roundTripVerificationAndCorruptInputs() {
        val code = "#secret_🔐_99"
        val creds = VaultStealthSecurity.createStealthCredentials(code)

        assertTrue(VaultStealthSecurity.verifyTriggerCode(code, creds.saltHex, creds.hashHex))
        assertTrue(VaultStealthSecurity.verifyTriggerCode("  $code  ", creds.saltHex, creds.hashHex))
        assertFalse(VaultStealthSecurity.verifyTriggerCode("#wrong", creds.saltHex, creds.hashHex))
        assertFalse(VaultStealthSecurity.verifyTriggerCode("   ", creds.saltHex, creds.hashHex))

        // Blank code defaults to DEFAULT_TRIGGER_CODE
        val defaultCreds = VaultStealthSecurity.createStealthCredentials("   ")
        assertTrue(
            VaultStealthSecurity.verifyTriggerCode(
                VaultStealthSecurity.DEFAULT_TRIGGER_CODE,
                defaultCreds.saltHex,
                defaultCreds.hashHex
            )
        )

        // Unconfigured salt/hash accepts default trigger code only
        assertTrue(VaultStealthSecurity.verifyTriggerCode(VaultStealthSecurity.DEFAULT_TRIGGER_CODE, "", ""))
        assertFalse(VaultStealthSecurity.verifyTriggerCode("#other", "", ""))

        // Corrupt/odd-length hex must not crash
        assertFalse(VaultStealthSecurity.verifyTriggerCode("#vault", "abc", "def"))
        assertFalse(VaultStealthSecurity.verifyTriggerCode("#vault", "zzzz", "1234"))

        // Decrypt round-trip
        assertEquals(code, VaultStealthSecurity.decryptCode(creds.encryptedPayloadHex, creds.saltHex))

        // Tampered payload falls back safely (documents silent fallback quirk)
        val tampered = creds.encryptedPayloadHex.dropLast(2) + "00"
        assertEquals(
            VaultStealthSecurity.DEFAULT_TRIGGER_CODE,
            VaultStealthSecurity.decryptCode(tampered, creds.saltHex)
        )
        assertNotEquals(code, VaultStealthSecurity.decryptCode("malformed_no_colon", creds.saltHex))
    }

    // --- CleanupSafetyValidator ---

    @Test
    fun cleanupSafetyValidator_blocksAndroidRestrictedPathsAndDetectsStaleOrNonEmptyTargets() = runTest {
        val validator = CleanupSafetyValidator(StandardTestDispatcher(testScheduler))

        // Restricted Android paths (POSIX, Windows backslashes, mixed case)
        listOf(
            "/storage/emulated/0/Android/data/com.example/cache/a.tmp",
            "/storage/emulated/0/Android/obb/com.game/main.obb",
            """\storage\emulated\0\android\DATA\pkg\x"""
        ).forEach { restrictedPath ->
            val res = validator.revalidateTarget(
                CleanupCandidate("r", restrictedPath, "x", 10, 100, false, StorageCategory.OTHER, "junk")
            )
            assertEquals("Path $restrictedPath must be restricted", RevalidationStatus.PERMISSION_RESTRICTED, res.status)
        }

        // Missing file
        val missing = File(tempFolder.root, "gone.tmp")
        assertEquals(
            RevalidationStatus.TARGET_NOT_FOUND,
            validator.revalidateTarget(
                CleanupCandidate("m", missing.absolutePath, "gone.tmp", 0, 0, false, StorageCategory.OTHER, "tmp")
            ).status
        )

        // Stale file (size changed)
        val staleFile = tempFolder.newFile("stale.tmp").apply { writeText("updated content") }
        val staleRes = validator.revalidateTarget(
            CleanupCandidate("s", staleFile.absolutePath, "stale.tmp", 1L, staleFile.lastModified(), false, StorageCategory.OTHER, "tmp")
        )
        assertEquals(RevalidationStatus.STALE_MODIFIED, staleRes.status)

        // Non-empty directory aborted
        val nonEmptyDir = tempFolder.newFolder("not_empty").also { File(it, "keep.txt").writeText("keep") }
        assertEquals(
            RevalidationStatus.STALE_MODIFIED,
            validator.revalidateTarget(
                CleanupCandidate("d", nonEmptyDir.absolutePath, "not_empty", 0, nonEmptyDir.lastModified(), true, StorageCategory.OTHER, "empty")
            ).status
        )

        // Valid empty directory deleted by executeSafeDeletion
        val emptyDir = tempFolder.newFolder("truly_empty")
        val report = validator.executeSafeDeletion(
            listOf(
                CleanupCandidate("e", emptyDir.absolutePath, "truly_empty", 0, emptyDir.lastModified(), true, StorageCategory.OTHER, "empty"),
                CleanupCandidate("s", staleFile.absolutePath, "stale.tmp", 1L, staleFile.lastModified(), false, StorageCategory.OTHER, "tmp"),
                CleanupCandidate("r", "/storage/emulated/0/Android/data/foo", "foo", 10, 10, false, StorageCategory.OTHER, "cache")
            )
        )
        assertEquals(3, report.requestedCount)
        assertEquals(1, report.deletedCount)
        assertEquals(1, report.skippedStaleCount)
        assertEquals(1, report.restrictedCount)
        assertFalse(emptyDir.exists())
        assertTrue(staleFile.exists())
        assertTrue(File(nonEmptyDir, "keep.txt").exists())
    }

    @Test
    fun cleanupSafetyValidator_mustNeverAuthorizeVaultTrashOrUserDirs() {
        val validator = CleanupSafetyValidator()
        val fakeRoot = tempFolder.newFolder("emulated")
        val sensitivePaths = listOf(
            File(fakeRoot, ".arca_vault/secret.enc"),
            File(fakeRoot, ".arca_trash/trashed.bin"),
            File(fakeRoot, "DCIM/Camera/IMG_001.jpg"),
            File(fakeRoot, "Download/passport.pdf"),
            File(fakeRoot, "Documents/tax.pdf")
        )
        sensitivePaths.forEach { f ->
            f.parentFile?.mkdirs()
            f.writeText("precious user data")
            val candidate = CleanupCandidate(
                id = f.name,
                path = f.absolutePath,
                name = f.name,
                size = f.length(),
                lastModified = f.lastModified(),
                isDirectory = false,
                category = StorageCategory.DOCUMENTS,
                flagReason = "junk"
            )
            val result = validator.revalidateTarget(candidate)
            assertNotEquals(
                "CRITICAL: CleanupSafetyValidator must NOT return VALID for protected path ${f.path}",
                RevalidationStatus.VALID,
                result.status
            )
        }
    }

    // --- NotificationPrivacyGuard ---

    @Test
    fun notificationPrivacyGuard_neverLeaksFilenamesPathsOrUnknownDetails() {
        val msgSingle = NotificationPrivacyGuard.sanitizeNotificationMessage(1, 0)
        val msgZero = NotificationPrivacyGuard.sanitizeNotificationMessage(0, 0)
        val msgMulti = NotificationPrivacyGuard.sanitizeNotificationMessage(10, 3)
        assertEquals("Processing operation...", msgSingle)
        assertEquals("Processing operation...", msgZero)
        assertEquals("Processing 3 of 10 items...", msgMulti)

        assertEquals("Copying files", NotificationPrivacyGuard.sanitizeNotificationTitle("COPY"))
        assertEquals("Moving files", NotificationPrivacyGuard.sanitizeNotificationTitle("Move"))
        assertEquals("Deleting files", NotificationPrivacyGuard.sanitizeNotificationTitle("delete"))
        assertEquals("Archiving files", NotificationPrivacyGuard.sanitizeNotificationTitle("ZIP"))
        assertEquals("Extracting files", NotificationPrivacyGuard.sanitizeNotificationTitle("UNZIP"))
        assertEquals("File Operation in Progress", NotificationPrivacyGuard.sanitizeNotificationTitle("secret_tax.pdf"))

        assertEquals("Encrypting files into Vault", NotificationPrivacyGuard.sanitizeVaultNotification("import"))
        assertEquals("Decrypting files from Vault", NotificationPrivacyGuard.sanitizeVaultNotification("EXPORT"))
        assertEquals("Securely deleting vault items", NotificationPrivacyGuard.sanitizeVaultNotification("delete"))
        assertEquals("Organizing vault items", NotificationPrivacyGuard.sanitizeVaultNotification("move"))
        assertEquals("Vault operation in progress", NotificationPrivacyGuard.sanitizeVaultNotification("/vault/nudes.jpg"))

        assertEquals("Imported 1 file into Vault", NotificationPrivacyGuard.sanitizeVaultMessage("imported", 1))
        assertEquals("Imported 5 files into Vault", NotificationPrivacyGuard.sanitizeVaultMessage("imported", 5))
        assertEquals("Exported 1 file from Vault", NotificationPrivacyGuard.sanitizeVaultMessage("exported", 1))
        assertEquals("Deleted 3 items permanently", NotificationPrivacyGuard.sanitizeVaultMessage("deleted", 3))
        assertEquals("Operation completed", NotificationPrivacyGuard.sanitizeVaultMessage("bank_statement.pdf", 1))
    }

    private fun assertThrowsSecurity(block: () -> Unit) {
        try {
            block()
            fail("Expected GeneralSecurityException")
        } catch (_: GeneralSecurityException) {
            // expected
        }
    }

    private fun assertThrowsIllegalArg(block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    private suspend fun assertThrowsIllegalArgSuspend(block: suspend () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }
}
