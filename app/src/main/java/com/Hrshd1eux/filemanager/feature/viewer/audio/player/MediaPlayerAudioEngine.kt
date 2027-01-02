package com.Hrshd1eux.filemanager.feature.viewer.audio.player

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import com.Hrshd1eux.filemanager.ArcaApplication
import java.io.File
import java.io.FileInputStream

/**
 * Concrete implementation of [AudioPlayerEngine] backed by Android platform [MediaPlayer].
 * Opens local files via FileDescriptor to avoid Android scoped-storage FUSE/path parsing failures
 * and cleanly recreates internal instances after native error states.
 */
class MediaPlayerAudioEngine : AudioPlayerEngine {

    private var mediaPlayer: MediaPlayer? = null
    private var isPrepared: Boolean = false
    private var onPreparedCallback: (() -> Unit)? = null
    private var onCompletionCallback: (() -> Unit)? = null
    private var onErrorCallback: ((Int, Int) -> Boolean)? = null

    private fun createFreshPlayer(): MediaPlayer {
        runCatching { mediaPlayer?.release() }
        isPrepared = false
        return MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            setOnPreparedListener {
                isPrepared = true
                onPreparedCallback?.invoke()
            }
            setOnCompletionListener {
                onCompletionCallback?.invoke()
            }
            setOnErrorListener { _, what, extra ->
                isPrepared = false
                runCatching { reset() }
                onErrorCallback?.invoke(what, extra) ?: false
            }
        }.also { mediaPlayer = it }
    }

    private fun ensurePlayer(): MediaPlayer {
        return mediaPlayer ?: createFreshPlayer()
    }

    override val isPlaying: Boolean
        get() = runCatching { isPrepared && mediaPlayer?.isPlaying == true }.getOrDefault(false)

    override val currentPositionMs: Long
        get() = runCatching {
            if (!isPrepared) 0L else mediaPlayer?.currentPosition?.toLong()?.coerceAtLeast(0L) ?: 0L
        }.getOrDefault(0L)

    override val durationMs: Long
        get() = runCatching {
            if (!isPrepared) 0L else mediaPlayer?.duration?.toLong()?.coerceAtLeast(0L) ?: 0L
        }.getOrDefault(0L)

    override fun setDataSource(path: String) {
        val player = createFreshPlayer()
        isPrepared = false

        if (path.startsWith("content://", ignoreCase = true)) {
            val ctx = ArcaApplication.instance
            if (ctx != null) {
                ctx.contentResolver.openFileDescriptor(Uri.parse(path), "r")?.use { pfd ->
                    player.setDataSource(pfd.fileDescriptor)
                    return
                }
            }
            player.setDataSource(path)
            return
        }

        val file = File(path)
        if (file.exists() && file.isFile) {
            try {
                FileInputStream(file).use { fis ->
                    player.setDataSource(fis.fd)
                }
                return
            } catch (_: Exception) {
                // Fall back to direct path API if FD binding fails
                player.reset()
            }
        }
        player.setDataSource(path)
    }

    override fun prepareAsync() {
        runCatching {
            mediaPlayer?.prepareAsync()
        }.onFailure {
            isPrepared = false
            onErrorCallback?.invoke(-1004, 0)
        }
    }

    override fun start() {
        if (!isPrepared) return
        runCatching {
            mediaPlayer?.start()
        }.onFailure {
            onErrorCallback?.invoke(-1, 0)
        }
    }

    override fun pause() {
        runCatching {
            if (isPrepared && mediaPlayer?.isPlaying == true) {
                mediaPlayer?.pause()
            }
        }
    }

    override fun stop() {
        isPrepared = false
        runCatching {
            mediaPlayer?.stop()
        }
    }

    override fun seekTo(positionMs: Long) {
        if (!isPrepared) return
        runCatching {
            mediaPlayer?.seekTo(positionMs.toInt().coerceAtLeast(0))
        }
    }

    override fun reset() {
        isPrepared = false
        runCatching {
            mediaPlayer?.reset()
        }
    }

    override fun release() {
        isPrepared = false
        runCatching {
            mediaPlayer?.stop()
        }
        runCatching {
            mediaPlayer?.reset()
        }
        runCatching {
            mediaPlayer?.release()
        }
        mediaPlayer = null
    }

    override fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        runCatching {
            mediaPlayer?.setVolume(clamped, clamped)
        }
    }

    override fun setOnPreparedListener(listener: () -> Unit) {
        this.onPreparedCallback = listener
    }

    override fun setOnCompletionListener(listener: () -> Unit) {
        this.onCompletionCallback = listener
    }

    override fun setOnErrorListener(listener: (what: Int, extra: Int) -> Boolean) {
        this.onErrorCallback = listener
    }
}
