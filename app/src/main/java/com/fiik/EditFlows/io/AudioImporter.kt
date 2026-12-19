package com.fiik.EditFlows.io

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.fiik.EditFlows.audio.AudioSegment
import com.fiik.EditFlows.audio.AudioTrack
import com.fiik.EditFlows.audio.PcmDecoder
import java.io.IOException

data class ImportedAudio(val track: AudioTrack, val peaks: List<Float>)

/** Lê duração/título e gera os picos do waveform de um arquivo de áudio. */
class AudioImporter(private val context: Context) {
    fun import(uri: Uri): ImportedAudio {
        val retriever = MediaMetadataRetriever()
        val durationMs: Long
        val title: String
        try {
            retriever.setDataSource(context, uri)
            durationMs = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_DURATION
            )?.toLongOrNull() ?: 0L
            title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?: "Música"
        } finally {
            retriever.release()
        }
        if (durationMs <= 0L) throw IOException("Áudio inválido")

        val peaks = PcmDecoder.peaks(context, uri, 160)
        val track = AudioTrack(
            uri = uri.toString(),
            name = title,
            startMs = 0L,
            segments = listOf(AudioSegment(0L, durationMs)),
            sourceDurationMs = durationMs,
            volume = 1f
        )
        return ImportedAudio(track, peaks)
    }
}
