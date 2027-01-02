package com.Hrshd1eux.filemanager.integration.flows

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.Hrshd1eux.filemanager.core.lock.manager.AppLockManager
import com.Hrshd1eux.filemanager.core.lock.model.AppLockMode
import com.Hrshd1eux.filemanager.core.lock.model.AppLockTimeout
import com.Hrshd1eux.filemanager.core.lock.model.PinUnlockResult
import com.Hrshd1eux.filemanager.core.lock.security.AppLockSecurity
import com.Hrshd1eux.filemanager.core.privacy.NotificationPrivacyGuard
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Tier 1/2 interconnected security-gate torture flow:
 * AppLockManager enable PIN -> timeout boundary (timeout - 1ms unlocked, timeout + 1ms locked)
 * -> background/foreground & screen-off lifecycle -> wrong PIN & progressive lockout
 * -> disable lock (wrong PIN rejected, right PIN disables)
 * -> NotificationPrivacyGuard redaction guarantees zero filename/path leakage.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppLockAndSecurityGateFlowTest {

    private lateinit var context: Context
    private lateinit var lockManager: AppLockManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(AppLockManager.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        AppLockManager.resetInstance()
        lockManager = AppLockManager(context)
    }

    @After
    fun tearDown() {
        AppLockManager.resetInstance()
    }

    @Test
    fun pinLifecycle_enableTimeoutBoundary_minus1msUnlocked_plus1msLocked() {
        assertFalse(lockManager.settings.value.isConfigured)
        assertFalse(lockManager.isAppLocked.value)

        // Enable 4-digit PIN with 30-second timeout
        lockManager.setPin("2580", enableBiometrics = false)
        lockManager.updateSettings(
            lockManager.settings.value.copy(
                timeout = AppLockTimeout.THIRTY_SECONDS,
                lockOnBackground = true,
                lockOnScreenOff = true
            )
        )

        // Manual lock then unlock with correct PIN
        lockManager.lockApp()
        assertTrue(lockManager.isAppLocked.value)
        assertEquals(PinUnlockResult.Success, lockManager.unlockWithPin("2580", currentTime = 10_000L))
        assertFalse(lockManager.isAppLocked.value)

        // Boundary 1: background for (timeout - 1ms) -> stays UNLOCKED
        val t0 = 100_000L
        lockManager.onAppBackgrounded(timestamp = t0)
        assertFalse("Must NOT lock immediately when timeout is 30s", lockManager.isAppLocked.value)
        lockManager.onAppForegrounded(currentTime = t0 + AppLockTimeout.THIRTY_SECONDS.durationMs - 1L)
        assertFalse("Must remain UNLOCKED at timeout - 1ms", lockManager.isAppLocked.value)

        // Boundary 2: background for (timeout + 1ms) -> LOCKED
        val t1 = 200_000L
        lockManager.onAppBackgrounded(timestamp = t1)
        lockManager.onAppForegrounded(currentTime = t1 + AppLockTimeout.THIRTY_SECONDS.durationMs + 1L)
        assertTrue("Must be LOCKED at timeout + 1ms", lockManager.isAppLocked.value)

        // Re-unlock, then screen-off forces immediate lock
        assertEquals(PinUnlockResult.Success, lockManager.unlockWithPin("2580", currentTime = 300_000L))
        assertFalse(lockManager.isAppLocked.value)
        lockManager.onScreenOff()
        assertTrue("Screen-off must immediately lock app", lockManager.isAppLocked.value)
    }

    @Test
    fun wrongPin_triggersProgressiveBruteForceLockout_andValidPinResetsState() {
        lockManager.setPin("135790")
        lockManager.lockApp()
        val now = 1_000_000L

        // First 4 wrong attempts -> InvalidPin
        for (attempt in 1 until AppLockSecurity.MAX_ATTEMPTS_BEFORE_FIRST_LOCKOUT) {
            val res = lockManager.unlockWithPin("000000", currentTime = now)
            assertTrue("Attempt $attempt expected InvalidPin, got $res", res is PinUnlockResult.InvalidPin)
            assertTrue(lockManager.isAppLocked.value)
        }

        // 5th wrong attempt triggers 30s lockout
        val lockoutRes = lockManager.unlockWithPin("000000", currentTime = now)
        assertTrue("5th failure must trigger LockedOut, got $lockoutRes", lockoutRes is PinUnlockResult.LockedOut)
        assertEquals(30L, (lockoutRes as PinUnlockResult.LockedOut).remainingSeconds)

        // Even the CORRECT PIN must be rejected while lockout is active
        val duringLockout = lockManager.unlockWithPin("135790", currentTime = now + 10_000L)
        assertTrue("Correct PIN must be blocked during active lockout", duringLockout is PinUnlockResult.LockedOut)
        assertTrue(lockManager.isAppLocked.value)

        // After lockout expires, correct PIN succeeds and resets failedAttempts
        val afterLockout = lockManager.unlockWithPin("135790", currentTime = now + 30_001L)
        assertEquals(PinUnlockResult.Success, afterLockout)
        assertFalse(lockManager.isAppLocked.value)
        assertEquals(0, lockManager.settings.value.failedAttempts)
        assertEquals(0L, lockManager.settings.value.lockoutUntilTimestamp)
    }

    @Test
    fun disableLock_andPersistenceAcrossRestart() {
        lockManager.setPin("9876", enableBiometrics = true)
        assertTrue(lockManager.settings.value.isBiometricsActive)

        // Wrong PIN cannot disable lock
        assertFalse(lockManager.disableAppLock("0000"))
        assertTrue(lockManager.settings.value.isConfigured)

        // Reload new instance -> persisted as configured and locked on cold start
        val reloaded = AppLockManager(context)
        assertTrue(reloaded.settings.value.isConfigured)
        assertEquals(AppLockMode.BIOMETRIC_WITH_PIN, reloaded.settings.value.mode)
        assertTrue("App must start locked when configured", reloaded.isAppLocked.value)

        // Valid PIN disables lock completely
        assertTrue(reloaded.disableAppLock("9876"))
        assertFalse(reloaded.settings.value.isConfigured)
        assertFalse(reloaded.isAppLocked.value)
        assertEquals(AppLockMode.DISABLED, reloaded.settings.value.mode)
    }

    @Test
    fun invalidPinLength_isRejected() {
        assertTrue(runCatching { lockManager.setPin("12") }.isFailure)
        assertTrue(runCatching { lockManager.setPin("123456789") }.isFailure)
    }

    @Test
    fun notificationPrivacyGuard_redactsAllSensitiveMetadataAndNeverLeaksFilenames() {
        val secretNames = listOf("passport.pdf", "salary_slip.docx", "/storage/emulated/0/Vault/private.jpg")
        val outputs = listOf(
            NotificationPrivacyGuard.sanitizeNotificationTitle("copy"),
            NotificationPrivacyGuard.sanitizeNotificationTitle("move"),
            NotificationPrivacyGuard.sanitizeNotificationTitle("delete"),
            NotificationPrivacyGuard.sanitizeNotificationTitle(secretNames[0]),
            NotificationPrivacyGuard.sanitizeNotificationMessage(totalItems = 1, completedItems = 0),
            NotificationPrivacyGuard.sanitizeNotificationMessage(totalItems = 5, completedItems = 2),
            NotificationPrivacyGuard.sanitizeVaultNotification("import"),
            NotificationPrivacyGuard.sanitizeVaultNotification("export"),
            NotificationPrivacyGuard.sanitizeVaultNotification(secretNames[2]),
            NotificationPrivacyGuard.sanitizeVaultMessage("imported", count = 3),
            NotificationPrivacyGuard.sanitizeVaultMessage("deleted", count = 1)
        )

        for (out in outputs) {
            assertTrue("Notification string must not be blank", out.isNotBlank())
            for (secret in secretNames) {
                assertFalse("Notification leaked sensitive text '$secret' in '$out'", out.contains(secret, ignoreCase = true))
            }
        }
    }
}
