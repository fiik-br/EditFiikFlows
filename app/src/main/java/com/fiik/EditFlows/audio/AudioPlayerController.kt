package com.fiik.EditFlows.audio

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper

/** Reproduz a trilha sincronizada com o playhead, sem bloquear a thread principal. */
class AudioPlayerController(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private val advanceRunnable = Runnable { advanceToNextSegment() }
    private var player: MediaPlayer? = null
    private var prepared = false
    private var pendingStartAt: Long? = null
    private var track: AudioTrack? = null
    private var currentSegmentIndex = -1

    var onError: (() -> Unit)? = null

    fun prepare(audio: AudioTrack) {
        val existing = player
        if (existing != null && prepared && track?.uri == audio.uri) {
            track = audio
            try {
                existing.setVolume(audio.volume, audio.volume)
            } catch (_: IllegalStateException) {
            }
            return
        }
        release()
        track = audio
        val mediaPlayer = MediaPlayer()
        try {
            mediaPlayer.setDataSource(context, Uri.parse(audio.uri))
            mediaPlayer.setVolume(audio.volume, audio.volume)
            mediaPlayer.setOnPreparedListener {
                prepared = true
                pendingStartAt?.let { startAt(it) }
                pendingStartAt = null
            }
            mediaPlayer.setOnErrorListener { _, _, _ ->
                onError?.invoke()
                true
            }
            mediaPlayer.prepareAsync()
            player = mediaPlayer
        } catch (_: Exception) {
            try {
                mediaPlayer.release()
            } catch (_: Exception) {
            }
            player = null
            track = null
            onError?.invoke()
        }
    }

    fun startAt(playheadMs: Long) {
        val current = track ?: return
        val offset = playheadMs - current.startMs
        if (offset < 0L || offset >= current.durationMs) {
            pause()
            return
        }
        if (!prepared) {
            pendingStartAt = playheadMs
            return
        }
        val index = current.segmentIndexAt(offset)
        val sourcePosition = current.sourcePositionAt(offset) ?: return
        currentSegmentIndex = index
        val segmentStart = current.segmentTimelineStart(index)
        handler.removeCallbacks(advanceRunnable)
        try {
            player?.seekTo(sourcePosition.toInt())
            player?.start()
        } catch (_: IllegalStateException) {
            onError?.invoke()
            return
        }
        val remainingMs = current.segments[index].durationMs - (offset - segmentStart)
        handler.postDelayed(advanceRunnable, remainingMs.coerceAtLeast(0L))
    }

    private fun advanceToNextSegment() {
        val current = track ?: return
        val next = currentSegmentIndex + 1
        if (next >= current.segments.size) {
            pause()
            return
        }
        startAt(current.startMs + current.segmentTimelineStart(next))
    }

    fun pause() {
        handler.removeCallbacks(advanceRunnable)
        try {
            player?.pause()
        } catch (_: IllegalStateException) {
        }
    }

    fun stop() {
        handler.removeCallbacks(advanceRunnable)
        try {
            player?.stop()
        } catch (_: IllegalStateException) {
        }
    }

    fun setVolume(volume: Float) {
        val safe = volume.coerceIn(0f, 1f)
        try {
            player?.setVolume(safe, safe)
        } catch (_: IllegalStateException) {
        }
        track = track?.copy(volume = safe)
    }

    fun release() {
        handler.removeCallbacks(advanceRunnable)
        try {
            player?.release()
        } catch (_: Exception) {
        }
        player = null
        prepared = false
        pendingStartAt = null
        track = null
        currentSegmentIndex = -1
    }
}
