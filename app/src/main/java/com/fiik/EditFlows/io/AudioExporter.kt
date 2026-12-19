package com.fiik.EditFlows.io

import android.content.Context
import android.media.MediaCodec
import android.media.MediaFormat
import android.net.Uri
import com.fiik.EditFlows.audio.AudioMixer
import com.fiik.EditFlows.audio.AudioTrack
import com.fiik.EditFlows.audio.PcmDecoder
import java.io.IOException

data class AudioPacket(val data: ByteArray, val presentationTimeUs: Long)
data class PreparedAudio(val trackFormat: MediaFormat, val packets: List<AudioPacket>)

/** Decodifica o trecho escolhido e o codifica em AAC para o MediaMuxer. */
object AudioExporter {
    private const val SAMPLE_RATE = 44100
    private const val CHANNELS = 2
    private const val FRAMES_PER_BUFFER = 1024
    private const val BIT_RATE = 128_000
    private const val AAC_PROFILE_LC = 2

    fun prepare(context: Context, audio: AudioTrack, projectDurationMs: Long): PreparedAudio {
        val totalFrames = (projectDurationMs * SAMPLE_RATE / 1000L).toInt()
        val timeline = ShortArray(totalFrames * CHANNELS)
        var elapsedTrackMs = 0L

        audio.segments.forEach { segment ->
            val decoded = PcmDecoder.decode(
                context,
                Uri.parse(audio.uri),
                segment.sourceStartMs,
                segment.sourceEndMs
            )
            val mixed = AudioMixer.resampleAndMix(
                decoded.samples,
                decoded.sampleRate,
                decoded.channels,
                SAMPLE_RATE,
                CHANNELS,
                audio.volume
            )
            val offsetFrames = ((audio.startMs + elapsedTrackMs) * SAMPLE_RATE / 1000L).toInt()
            val availableFrames = mixed.size / CHANNELS
            for (frame in 0 until availableFrames) {
                val target = (offsetFrames + frame) * CHANNELS
                if (target + CHANNELS <= timeline.size) {
                    timeline[target] = mixed[frame * CHANNELS]
                    timeline[target + 1] = mixed[frame * CHANNELS + 1]
                }
            }
            elapsedTrackMs += segment.durationMs
        }
        return encode(timeline)
    }

    private fun encode(pcm: ShortArray): PreparedAudio {
        val format = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AAC,
            SAMPLE_RATE,
            CHANNELS
        ).apply {
            setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
            setInteger(MediaFormat.KEY_AAC_PROFILE, AAC_PROFILE_LC)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val packets = mutableListOf<AudioPacket>()
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var frameIndex = 0
            var inputEos = false
            var outputEos = false
            var trackFormat: MediaFormat? = null

            while (!outputEos) {
                if (!inputEos) {
                    val index = codec.dequeueInputBuffer(10_000L)
                    if (index >= 0) {
                        val input = codec.getInputBuffer(index)
                            ?: throw IOException("Buffer AAC indisponível")
                        input.clear()
                        val totalFrames = pcm.size / CHANNELS
                        val frames = FRAMES_PER_BUFFER.coerceAtMost(
                            totalFrames - frameIndex * FRAMES_PER_BUFFER
                        )
                        if (frames <= 0) {
                            codec.queueInputBuffer(
                                index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputEos = true
                        } else {
                            val shorts = ShortArray(frames * CHANNELS)
                            System.arraycopy(
                                pcm,
                                frameIndex * FRAMES_PER_BUFFER * CHANNELS,
                                shorts,
                                0,
                                shorts.size
                            )
                            input.asShortBuffer().put(shorts)
                            val pts = frameIndex * FRAMES_PER_BUFFER * 1_000_000L / SAMPLE_RATE
                            codec.queueInputBuffer(index, 0, shorts.size * 2, pts, 0)
                            frameIndex++
                        }
                    }
                }
                when (val index = codec.dequeueOutputBuffer(info, 10_000L)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> trackFormat = codec.outputFormat
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    else -> if (index >= 0) {
                        val output = codec.getOutputBuffer(index)
                            ?: throw IOException("Saída AAC indisponível")
                        if (info.size > 0 && trackFormat != null) {
                            output.position(info.offset)
                            val bytes = ByteArray(info.size)
                            output.get(bytes)
                            packets += AudioPacket(bytes, info.presentationTimeUs)
                        }
                        codec.releaseOutputBuffer(index, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            outputEos = true
                        }
                    }
                }
            }
            return PreparedAudio(
                trackFormat ?: throw IOException("Formato AAC não informado"),
                packets
            )
        } finally {
            try {
                codec.stop()
            } catch (_: Exception) {
            }
            codec.release()
        }
    }
}
