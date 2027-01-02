package com.Hrshd1eux.filemanager.feature.viewer.unified

import com.Hrshd1eux.filemanager.core.archive.engine.ArchiveOperationHelper
import com.Hrshd1eux.filemanager.core.archive.engine.ZipEngine
import com.Hrshd1eux.filemanager.core.drop.model.DropLogEntry
import com.Hrshd1eux.filemanager.core.operations.model.ConflictResolution
import com.Hrshd1eux.filemanager.core.storage.model.StorageNode
import com.Hrshd1eux.filemanager.core.storage.util.FileTypeResolver
import com.Hrshd1eux.filemanager.feature.drop.groupDropLogsByDate
import com.Hrshd1eux.filemanager.feature.viewer.audio.model.AudioPlaybackState
import com.Hrshd1eux.filemanager.feature.viewer.audio.player.AudioPlaybackController
import com.Hrshd1eux.filemanager.feature.viewer.audio.player.AudioPlayerEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class PdfAndAudioUpgradeTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `stripArchiveExtension handles single compound and split extensions accurately`() {
        assertEquals("photos", FileTypeResolver.stripArchiveExtension("photos.zip"))
        assertEquals("backup", FileTypeResolver.stripArchiveExtension("backup.7z"))
        assertEquals("release.v1.2", FileTypeResolver.stripArchiveExtension("release.v1.2.tar.gz"))
        assertEquals("kernel-src", FileTypeResolver.stripArchiveExtension("kernel-src.tar.xz"))
        assertEquals("assets", FileTypeResolver.stripArchiveExtension("assets.tar.bz2"))
        assertEquals("logs", FileTypeResolver.stripArchiveExtension("logs.tgz"))
        assertEquals("archive", FileTypeResolver.stripArchiveExtension("archive.tbz2"))
        assertEquals("split_pack", FileTypeResolver.stripArchiveExtension("split_pack.7z.001"))
        assertEquals("noext", FileTypeResolver.stripArchiveExtension("noext"))
    }

    @Test
    fun `groupDropLogsByDate groups Today Yesterday and older formatted dates descending`() {
        val baseNow = Calendar.getInstance().apply {
            set(2027, Calendar.JANUARY, 15, 14, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val todayTs = baseNow.timeInMillis
        val earlierTodayTs = todayTs - 3_600_000L
        val yesterdayTs = (baseNow.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }.timeInMillis
        val olderCal = (baseNow.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -5) }
        val olderTs = olderCal.timeInMillis

        val dateFmt = SimpleDateFormat("dd MMM yyyy", Locale.US)
        val expectedOlderHeader = dateFmt.format(olderCal.time)

        val logs = listOf(
            DropLogEntry(timestampMs = olderTs, message = "Older log", isError = true),
            DropLogEntry(timestampMs = todayTs, message = "Newest today", isError = false),
            DropLogEntry(timestampMs = yesterdayTs, message = "Yesterday log", isError = false),
            DropLogEntry(timestampMs = earlierTodayTs, message = "Earlier today", isError = false)
        )

        val grouped = groupDropLogsByDate(logs, dateFmt, nowMs = todayTs)
        assertEquals(3, grouped.size)
        assertEquals("Today", grouped[0].first)
        assertEquals(listOf("Newest today", "Earlier today"), grouped[0].second.map { it.message })
        assertEquals("Yesterday", grouped[1].first)
        assertEquals(listOf("Yesterday log"), grouped[1].second.map { it.message })
        assertEquals(expectedOlderHeader, grouped[2].first)
        assertEquals(listOf("Older log"), grouped[2].second.map { it.message })
    }

    @Test
    fun `audioPlaybackController togglePlayPause recovers cleanly from Error state`() = runTest {
        var preparedCb: (() -> Unit)? = null
        var errorCb: ((Int, Int) -> Boolean)? = null
        var setDataSourceCalls = 0
        var startCalls = 0

        val engine = object : AudioPlayerEngine {
            override var isPlaying: Boolean = false
            override var currentPositionMs: Long = 0L
            override val durationMs: Long = 42_000L
            override fun setDataSource(path: String) {
                setDataSourceCalls++
            }
            override fun prepareAsync() {}
            override fun start() {
                startCalls++
                isPlaying = true
            }
            override fun pause() { isPlaying = false }
            override fun stop() { isPlaying = false }
            override fun seekTo(positionMs: Long) { currentPositionMs = positionMs }
            override fun reset() { isPlaying = false; currentPositionMs = 0L }
            override fun release() { isPlaying = false }
            override fun setVolume(volume: Float) {}
            override fun setOnPreparedListener(listener: () -> Unit) { preparedCb = listener }
            override fun setOnCompletionListener(listener: () -> Unit) {}
            override fun setOnErrorListener(listener: (what: Int, extra: Int) -> Boolean) { errorCb = listener }
        }

        val controller = AudioPlaybackController(
            context = null,
            engine = engine,
            customAudioFocusHelper = null,
            customBecomingNoisyReceiver = null,
            dispatcher = kotlinx.coroutines.test.UnconfinedTestDispatcher()
        )
        try {
            val node = StorageNode(
                id = "/music/voice_memo.amr",
                name = "voice_memo.amr",
                path = "/music/voice_memo.amr",
                isDirectory = false,
                size = 4096L
            )
            controller.playTrack(node, listOf(node))
            assertEquals(1, setDataSourceCalls)
            assertTrue(controller.playbackState.value is AudioPlaybackState.Preparing)

            // Simulate transient Android MediaPlayer error
            errorCb?.invoke(1, -1004)
            assertTrue(controller.playbackState.value is AudioPlaybackState.Error)

            // Tapping Play/Pause must retry loading instead of no-op
            controller.togglePlayPause()
            assertEquals(2, setDataSourceCalls)
            assertTrue(controller.playbackState.value is AudioPlaybackState.Preparing)

            preparedCb?.invoke()
            assertTrue(controller.playbackState.value is AudioPlaybackState.Playing)
            assertEquals(1, startCalls)
        } finally {
            controller.release()
        }
    }

    @Test
    fun `archiveOperationHelper extracts zip and rejects invalid archive without crash`() = runTest(testDispatcher) {
        val srcDir = tempFolder.newFolder("src_pack")
        val payload = File(srcDir, "hello.txt").apply { writeText("Archive extraction test payload") }
        val zipFile = File(tempFolder.root, "pack.zip")

        val created = ZipEngine(testDispatcher).createZip(
            sources = listOf(payload),
            destinationZip = zipFile
        )
        assertTrue(created.isSuccess)
        assertFalse(ArchiveOperationHelper.isArchiveEncrypted(zipFile, testDispatcher))

        val outDir = File(tempFolder.root, "extracted_pack")
        val extractResult = ArchiveOperationHelper.extractArchive(
            archiveFile = zipFile,
            destinationDir = outDir,
            conflictResolution = ConflictResolution.OVERWRITE,
            ioDispatcher = testDispatcher
        )
        assertTrue(extractResult.isSuccess)
        assertTrue(File(outDir, "hello.txt").exists())
        assertEquals("Archive extraction test payload", File(outDir, "hello.txt").readText())

        val badZip = File(tempFolder.root, "broken.zip").apply { writeText("CORRUPT_HEADER") }
        val badRes = ArchiveOperationHelper.extractArchive(
            archiveFile = badZip,
            destinationDir = File(tempFolder.root, "broken_out"),
            ioDispatcher = testDispatcher
        )
        assertTrue(badRes.isFailure)
    }
}
