package com.Hrshd1eux.filemanager.core.ruthless

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.Hrshd1eux.filemanager.core.drop.model.DropHistoryRetention
import com.Hrshd1eux.filemanager.core.drop.model.DropLogEntry
import com.Hrshd1eux.filemanager.core.drop.model.DropSessionOutcome
import com.Hrshd1eux.filemanager.core.drop.model.DropTransferItem
import com.Hrshd1eux.filemanager.core.drop.repository.ArcaDropHistoryRepository
import com.Hrshd1eux.filemanager.core.drop.server.ArcaDropHtmlPortal
import com.Hrshd1eux.filemanager.core.drop.server.ArcaDropManager
import com.Hrshd1eux.filemanager.core.storage.util.toStorageNode
import com.Hrshd1eux.filemanager.testing.TestPayloads
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ArcaDropPortalAndHistoryRuthlessTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context

    private val prefsName = "arca_drop_history_prefs"
    private val keyLogs = "drop_logs_json"
    private val keyRetention = "drop_history_retention"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().clear().commit()
        val manager = ArcaDropManager.getInstance()
        manager.clearSharedQueue()
        manager.clearHistory()
        manager.updateHistoryRetention(DropHistoryRetention.ONE_MONTH)
    }

    @After
    fun tearDown() {
        val manager = ArcaDropManager.getInstance()
        manager.clearSharedQueue()
        manager.clearHistory()
        manager.updateHistoryRetention(DropHistoryRetention.ONE_MONTH)
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().clear().commit()
    }

    // --- ArcaDropHtmlPortal ---

    @Test
    fun escapeHtml_escapesAllFiveHtmlMetacharacters() {
        val raw = """<script attr="x" alt='y'>&alert(1)</script>"""
        val escaped = ArcaDropHtmlPortal.escapeHtml(raw)
        assertEquals(
            "&lt;script attr=&quot;x&quot; alt=&#39;y&#39;&gt;&amp;alert(1)&lt;/script&gt;",
            escaped
        )
        assertFalse(escaped.contains("<"))
        assertFalse(escaped.contains(">"))
        assertFalse(escaped.contains("\""))
        assertFalse(escaped.contains("'"))
    }

    @Test
    fun escapeHtml_preservesUnicodeAndHandlesEmptyAndHugeInput() {
        assertEquals("", ArcaDropHtmlPortal.escapeHtml(""))
        val unicode = "日本語 हिन्दी தமிழ் বাংলা العربية 🚀"
        assertEquals(unicode, ArcaDropHtmlPortal.escapeHtml(unicode))

        val huge = "<script>".repeat(15_000)
        val escaped = ArcaDropHtmlPortal.escapeHtml(huge)
        assertFalse(escaped.contains("<script>"))
        assertEquals("&lt;script&gt;".length * 15_000, escaped.length)
    }

    @Test
    fun escapeJson_neutralizesScriptBreakoutAndControlSequences() {
        val malicious = """</script><img src=x onerror="alert(1)"> & \ "line1
line2	end"""
        val escaped = ArcaDropHtmlPortal.escapeJson(malicious)
        assertFalse("Raw </script> must never survive escapeJson", escaped.contains("</script>", ignoreCase = true))
        assertFalse("Raw < must never survive escapeJson", escaped.contains("<"))
        assertFalse("Raw > must never survive escapeJson", escaped.contains(">"))
        assertFalse("Raw & must never survive escapeJson", escaped.contains("&"))
        assertFalse("Raw newline must never survive escapeJson", escaped.contains("\n"))
        assertFalse("Raw carriage return must never survive escapeJson", escaped.contains("\r"))
        assertFalse("Raw tab must never survive escapeJson", escaped.contains("\t"))
        assertTrue(escaped.contains("\\u003C"))
        assertTrue(escaped.contains("\\u003E"))
        assertTrue(escaped.contains("\\u0026"))
        assertTrue(escaped.contains("\\\""))
        assertTrue(escaped.contains("\\\\"))
    }

    @Test
    fun renderPinGateHtml_omitsAlertWhenNullOrBlank() {
        val htmlNull = ArcaDropHtmlPortal.renderPinGateHtml(null)
        val htmlBlank = ArcaDropHtmlPortal.renderPinGateHtml("   ")
        assertFalse(htmlNull.contains("""<div class="alert">"""))
        assertFalse(htmlBlank.contains("""<div class="alert">"""))
        assertTrue(htmlNull.contains("<!DOCTYPE html>"))
        assertTrue(htmlNull.contains("""name="pin""""))
    }

    @Test
    fun renderPinGateHtml_escapesXssInErrorMessage() {
        val payload = """<img src=x onerror="alert('xss')"><script>evil()</script>"""
        val html = ArcaDropHtmlPortal.renderPinGateHtml(payload)
        assertTrue(html.contains("""<div class="alert">"""))
        assertFalse(html.contains("<script>evil()</script>"))
        assertFalse(html.contains("""<img src=x onerror="""))
        assertTrue(html.contains("&lt;script&gt;evil()&lt;/script&gt;"))
    }

    @Test
    fun renderPortalHtml_escapesMaliciousFilenamesSharedTextFolderAndPin() {
        val xssName = """<svg onload=alert(1)>"';</script>.txt"""
        val xssSharedText = """<b>hi</b><script>window.pwned=1;</script>"&'"""
        val xssFolder = """<iframe src=evil></iframe>"""
        val xssPin = """123456";alert(1);//<script>"""

        val items = listOf(
            DropTransferItem(
                id = "id\"</script>",
                name = xssName,
                relativePath = "dir/$xssName",
                mimeType = "text/plain</script>",
                size = 2048L
            ),
            DropTransferItem(
                id = "neg",
                name = "negative.bin",
                relativePath = "negative.bin",
                mimeType = "application/octet-stream",
                size = -500L
            )
        )

        val html = ArcaDropHtmlPortal.renderPortalHtml(
            items = items,
            sharedText = xssSharedText,
            receiveFolderName = xssFolder,
            pinToken = xssPin
        )

        // None of the injected raw tags/scripts should appear
        assertFalse(html.contains("<svg onload=alert(1)>"))
        assertFalse(html.contains("<script>window.pwned=1;</script>"))
        assertFalse(html.contains("<iframe src=evil></iframe>"))
        assertFalse(html.contains("""const PIN = "123456";alert(1);//"""))

        // Escaped content must appear
        assertTrue(html.contains("&lt;iframe src=evil&gt;&lt;/iframe&gt;"))
        assertTrue(html.contains("&lt;b&gt;hi&lt;/b&gt;"))
        assertTrue(html.contains("""const PIN = "123456&quot;;alert(1);//&lt;script&gt;";"""))

        // Negative item size must be coerced to 0 in total (2048 bytes = 2.0 KB)
        assertTrue(html.contains("2 items (2.0 KB)"))
    }

    @Test
    fun renderPortalHtml_handlesEmptyItemsNullSharedTextAndHugeSharedText() {
        val emptyHtml = ArcaDropHtmlPortal.renderPortalHtml(
            items = emptyList(),
            sharedText = null,
            receiveFolderName = "ARCA Drop",
            pinToken = "654321"
        )
        assertFalse(emptyHtml.contains("id=\"sharedTextBox\""))
        assertTrue(emptyHtml.contains("0 items (0 B)"))
        assertTrue(emptyHtml.contains("const ITEMS = [];") || emptyHtml.contains("ITEMS = [];") || emptyHtml.contains("[]"))

        val hugeText = "ARCA_🚀_".repeat(10_000) + "<script>x</script>"
        val hugeHtml = ArcaDropHtmlPortal.renderPortalHtml(
            items = emptyList(),
            sharedText = hugeText,
            receiveFolderName = "ARCA Drop",
            pinToken = "000000"
        )
        assertTrue(hugeHtml.contains("id=\"sharedTextBox\""))
        assertFalse(hugeHtml.contains("<script>x</script>"))
    }

    // --- ArcaDropHistoryRepository ---

    @Test
    fun historyRepository_appendOrdersNewestFirstAndPreservesErrorAndBlankFlags() = runTest {
        val repo = ArcaDropHistoryRepository(context)
        assertEquals(DropHistoryRetention.ONE_MONTH, repo.retention.value)
        assertTrue(repo.logs.value.isEmpty())

        repo.logs.test {
            assertEquals(emptyList<DropLogEntry>(), awaitItem())

            val first = repo.appendLog("first info", isError = false)
            assertNotNull(first)
            val afterFirst = awaitItem()
            assertEquals(1, afterFirst.size)
            assertFalse(afterFirst[0].isError)

            val second = repo.appendLog("second error", isError = true)
            assertNotNull(second)
            val afterSecond = awaitItem()
            assertEquals(2, afterSecond.size)
            assertEquals("second error", afterSecond[0].message)
            assertTrue(afterSecond[0].isError)
            assertEquals("first info", afterSecond[1].message)

            val blank = repo.appendLog("", isError = false)
            assertNotNull(blank)
            val afterBlank = awaitItem()
            assertEquals("", afterBlank[0].message)

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun historyRepository_stopRetentionClearsAndRefusesNewLogs() {
        val repo = ArcaDropHistoryRepository(context)
        repo.appendLog("existing")
        assertEquals(1, repo.logs.value.size)

        repo.updateRetention(DropHistoryRetention.STOP)
        assertEquals(DropHistoryRetention.STOP, repo.retention.value)
        assertTrue(repo.logs.value.isEmpty())

        val ignored = repo.appendLog("must not be recorded", isError = true)
        assertNull(ignored)
        assertTrue(repo.logs.value.isEmpty())

        // Reloading from prefs preserves STOP & empty logs
        val reloaded = ArcaDropHistoryRepository(context)
        assertEquals(DropHistoryRetention.STOP, reloaded.retention.value)
        assertTrue(reloaded.logs.value.isEmpty())
    }

    @Test
    fun historyRepository_retentionPrunesExpiredEntriesUnderOneMonthButKeepsUnderLifetime() {
        val now = System.currentTimeMillis()
        val oldTs = now - (35L * 24L * 60L * 60L * 1000L)
        val freshTs = now - (2L * 24L * 60L * 60L * 1000L)
        val entries = listOf(
            DropLogEntry(timestampMs = freshTs, message = "fresh", isError = false),
            DropLogEntry(timestampMs = oldTs, message = "expired", isError = true)
        )
        val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val encoded = Json.encodeToString(entries)

        // Under LIFETIME both survive
        prefs.edit()
            .putString(keyRetention, DropHistoryRetention.LIFETIME.name)
            .putString(keyLogs, encoded)
            .commit()
        val lifetimeRepo = ArcaDropHistoryRepository(context)
        assertEquals(2, lifetimeRepo.logs.value.size)

        // Under ONE_MONTH expired entry is pruned immediately on load
        prefs.edit()
            .putString(keyRetention, DropHistoryRetention.ONE_MONTH.name)
            .putString(keyLogs, encoded)
            .commit()
        val monthRepo = ArcaDropHistoryRepository(context)
        assertEquals(1, monthRepo.logs.value.size)
        assertEquals("fresh", monthRepo.logs.value.single().message)
    }

    @Test
    fun historyRepository_capsPersistedLogsAt1000() {
        val now = System.currentTimeMillis()
        val entries = (0 until 1050).map { i ->
            DropLogEntry(timestampMs = now - i, message = "log-$i")
        }
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            .edit()
            .putString(keyRetention, DropHistoryRetention.LIFETIME.name)
            .putString(keyLogs, Json.encodeToString(entries))
            .commit()

        val repo = ArcaDropHistoryRepository(context)
        assertEquals(1000, repo.logs.value.size)
        assertEquals("log-0", repo.logs.value.first().message)
    }

    @Test
    fun historyRepository_recoversFromCorruptJsonAndUnknownRetention() {
        val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        listOf("{corrupt", "[{\"broken\":", "12345", "").forEach { badJson ->
            prefs.edit()
                .putString(keyLogs, badJson)
                .putString(keyRetention, "NON_EXISTENT_POLICY")
                .commit()
            val repo = ArcaDropHistoryRepository(context)
            assertEquals(DropHistoryRetention.ONE_MONTH, repo.retention.value)
            assertTrue("Bad JSON '$badJson' must recover to empty list", repo.logs.value.isEmpty())
        }
    }

    @Test
    fun historyRepository_clearHistoryPersistsEmptyList() {
        val repo = ArcaDropHistoryRepository(context)
        repo.appendLog("a")
        repo.appendLog("b", isError = true)
        repo.clearHistory()
        assertTrue(repo.logs.value.isEmpty())

        val reloaded = ArcaDropHistoryRepository(context)
        assertTrue(reloaded.logs.value.isEmpty())
    }

    // --- ArcaDropManager ---

    @Test
    fun manager_receiveDirectoryRejectsBlankAndVaultPaths() {
        val manager = ArcaDropManager.getInstance()
        val customDir = tempFolder.newFolder("receive_ok")
        manager.setReceiveDirectory(customDir.absolutePath)
        assertEquals(customDir.absolutePath, manager.getReceiveDirectoryFile().absolutePath)

        manager.setReceiveDirectory("")
        manager.setReceiveDirectory("   ")
        manager.setReceiveDirectory("/storage/emulated/0/vault/secret")
        manager.setReceiveDirectory("/storage/emulated/0/.vault")
        assertEquals(customDir.absolutePath, manager.state.value.receiveDirectoryPath)
    }

    @Test
    fun manager_sharedTextNormalizesBlankAndPreservesUnicode() {
        val manager = ArcaDropManager.getInstance()
        manager.setSharedText("hello 🚀 नमस्ते")
        assertEquals("hello 🚀 नमस्ते", manager.state.value.sharedText)

        manager.setSharedText("   \n\t  ")
        assertNull(manager.state.value.sharedText)

        manager.setSharedText("restored")
        manager.setSharedText(null)
        assertNull(manager.state.value.sharedText)
    }

    @Test
    fun manager_addFilePathsAndNodesDeduplicatesSkipsMissingAndHiddenAndVault() {
        val manager = ArcaDropManager.getInstance()
        val root = tempFolder.newFolder("drop_root")
        val f1 = File(root, "doc.txt").apply { writeText("hello") }
        val hidden = File(root, ".secret").apply { writeText("nope") }
        val nestedDir = File(root, "sub").apply { mkdirs() }
        val f2 = File(nestedDir, "data.bin").apply { writeBytes(TestPayloads.deterministicBytes(256)) }
        val fakeVaultDir = File(root, "vault").apply { mkdirs() }
        val vaultFile = File(fakeVaultDir, "master.enc").apply { writeText("encrypted") }
        val missing = File(root, "does_not_exist.txt")

        manager.addFilePaths(listOf(missing.absolutePath, f1.absolutePath, f1.absolutePath))
        assertEquals(1, manager.state.value.sharedItems.size)
        assertEquals("doc.txt", manager.state.value.sharedItems[0].name)

        manager.addStorageNodes(listOf(root.toStorageNode(), vaultFile.toStorageNode()))
        val names = manager.state.value.sharedItems.map { it.name }.toSet()
        assertTrue(names.contains("doc.txt"))
        assertTrue(names.contains("data.bin"))
        assertFalse("Hidden files should be excluded during folder expansion", names.contains(hidden.name))
        assertFalse("Vault files must never be queued", names.contains(vaultFile.name))
        assertEquals("Deduplication must prevent duplicate doc.txt", 1, manager.state.value.sharedItems.count { it.name == "doc.txt" })

        val nestedItem = manager.state.value.sharedItems.first { it.name == "data.bin" }
        assertFalse("Relative path must use forward slashes", nestedItem.relativePath.contains('\\'))
    }

    @Test
    fun manager_removeSharedItemAndClearQueueLeaveRealFilesIntact() {
        val manager = ArcaDropManager.getInstance()
        val realFile = tempFolder.newFile("keep_me.txt").apply { writeText("important") }
        val realFile2 = tempFolder.newFile("keep_me_2.txt").apply { writeText("important2") }

        manager.addFilePaths(listOf(realFile.absolutePath, realFile2.absolutePath))
        manager.setSharedText("note")
        assertEquals(2, manager.state.value.sharedItems.size)

        val firstId = manager.state.value.sharedItems.first { it.name == "keep_me.txt" }.id
        manager.removeSharedItem(firstId)
        assertEquals(1, manager.state.value.sharedItems.size)
        assertTrue(realFile.exists())

        manager.removeSharedItem("non-existent-id")
        assertEquals(1, manager.state.value.sharedItems.size)

        manager.clearSharedQueue()
        assertTrue(manager.state.value.sharedItems.isEmpty())
        assertNull(manager.state.value.sharedText)
        assertTrue(realFile2.exists())
    }

    @Test
    fun manager_cancelMissingUploadAndCleanupCacheAreSafe() {
        val manager = ArcaDropManager.getInstance()
        manager.cancelReceivingUpload("missing-upload-id")
        manager.cancelAllReceivingUploads()

        val stageDir = File(context.cacheDir, "arca_drop_stage").apply { mkdirs() }
        val stagedFile = File(stageDir, "temp.bin").apply { writeText("temp") }
        assertTrue(stagedFile.exists())

        manager.cleanupStagedCache(context)
        assertFalse(stageDir.exists())
        // Calling twice is idempotent
        manager.cleanupStagedCache(context)
    }

    @Test
    fun manager_transferEndedComputesSafeBoundsAndCapsReceivedHistory() {
        val manager = ArcaDropManager.getInstance()
        manager.onTransferEnded(
            name = "weird.bin",
            outcome = DropSessionOutcome.RECEIVED,
            bytesTransferred = -10L,
            totalBytes = -5L,
            durationMs = 0L,
            savedPath = "/tmp/weird.bin"
        )
        val latest = manager.state.value.receivedFiles.first()
        assertEquals(0L, latest.bytesTransferred)
        assertEquals(0L, latest.sizeBytes)
        assertEquals(0L, latest.avgSpeedBytesPerSec)
    }
}
