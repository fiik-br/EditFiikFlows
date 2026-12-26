package com.fiik.EditFlows.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.IOException
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max

data class DecodedPcm(
    val samples: ShortArray,
    val sampleRate: Int,
    val channels: Int
)

/** Decodifica áudio para PCM primitivo, sem boxing por amostra. */
object PcmDecoder {
    fun decode(context: Context, uri: Uri): DecodedPcm =
        decodeInternal(context, uri, 0L, Long.MAX_VALUE / 1000L)

    /** Gera picos normalizados sem reter o áudio inteiro em memória. */
    fun peaks(context: Context, uri: Uri, buckets: Int): List<Float> {
        require(buckets > 0)
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            val (trackIndex, format, mime) = selectAudioTrack(extractor, context, uri)
            extractor.selectTrack(trackIndex)
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val durationUs = extractor.getCachedDuration().let { cached ->
                if (cached > 0L) cached else Long.MAX_VALUE
            }
            val maxima = FloatArray(buckets)
            val info = MediaCodec.BufferInfo()
            var inputEos = false
            var outputEos = false
            var lastTimeUs = 0L

            while (!outputEos) {
                if (!inputEos) {
                    val inputIndex = codec.dequeueInputBuffer(10_000L)
                    if (inputIndex >= 0) {
                        val buffer = codec.getInputBuffer(inputIndex)
                            ?: throw IOException("Buffer de entrada indisponível")
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(
                                inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputEos = true
                        } else {
                            lastTimeUs = extractor.sampleTime
                            codec.queueInputBuffer(inputIndex, 0, size, lastTimeUs, 0)
                            extractor.advance()
                        }
                    }
                }
                when (val outputIndex = codec.dequeueOutputBuffer(info, 10_000L)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED, MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    else -> if (outputIndex >= 0) {
                        val buffer = codec.getOutputBuffer(outputIndex)
                            ?: throw IOException("Buffer de saída indisponível")
                        if (info.size > 0) {
                            buffer.order(ByteOrder.nativeOrder())
                            val shorts = buffer.asShortBuffer()
                            val timeUs = if (info.presentationTimeUs > 0L) {
                                info.presentationTimeUs
                            } else {
                                lastTimeUs
                            }
                            val fraction = if (durationUs != Long.MAX_VALUE && durationUs > 0L) {
                                (timeUs.toFloat() / durationUs.toFloat()).coerceIn(0f, 1f)
                            } else {
                                (timeUs % 60_000_000L) / 60_000_000f
                            }
                            val bucket = (fraction * buckets).toInt().coerceIn(0, buckets - 1)
                            while (shorts.hasRemaining()) {
                                maxima[bucket] = max(
                                    maxima[bucket],
                                    abs(shorts.get().toInt()).toFloat()
                                )
                            }
                        }
                        codec.releaseOutputBuffer(outputIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            outputEos = true
                        }
                    }
                }
            }
            val global = maxima.maxOrNull()?.coerceAtLeast(1f) ?: 1f
            return maxima.map { (it / global).coerceIn(0f, 1f) }
        } finally {
            release(codec, extractor)
        }
    }

    fun decode(context: Context, uri: Uri, startMs: Long, endMs: Long): DecodedPcm {
        require(endMs > startMs)
        return decodeInternal(context, uri, startMs, endMs)
    }

    private fun decodeInternal(
        context: Context,
        uri: Uri,
        startMs: Long,
        endMs: Long
    ): DecodedPcm {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            val (trackIndex, format, mime) = selectAudioTrack(extractor, context, uri)
            extractor.selectTrack(trackIndex)
            val startUs = startMs * 1000L
            val limitedEnd = endMs < Long.MAX_VALUE / 1000L
            val endUs = endMs * 1000L
            if (startUs > 0L) {
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            var collected = ShortArray(4096)
            var count = 0
            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val info = MediaCodec.BufferInfo()
            var inputEos = false
            var outputEos = false
            // Em algumas versões do Android (ex.: API 27) o MediaCodec depois de
            // um seek devolve PTS deslocado por alguns quadros. Por isso o corte
            // usa a contagem de quadros a partir do primeiro sample do extractor,
            // que é confiável em todas as versões.
            var anchorUs: Long? = null
            var decodedFrames = 0L

            while (!outputEos) {
                if (!inputEos) {
                    val inputIndex = codec.dequeueInputBuffer(10_000L)
                    if (inputIndex >= 0) {
                        val input = codec.getInputBuffer(inputIndex)
                            ?: throw IOException("Buffer de entrada indisponível")
                        val size = extractor.readSampleData(input, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(
                                inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputEos = true
                        } else {
                            val sampleTime = extractor.sampleTime
                            if (anchorUs == null) {
                                anchorUs = sampleTime.coerceAtLeast(0L)
                            }
                            codec.queueInputBuffer(
                                inputIndex, 0, size, sampleTime, 0
                            )
                            extractor.advance()
                        }
                    }
                }

                when (val outputIndex = codec.dequeueOutputBuffer(info, 10_000L)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val output = codec.outputFormat
                        sampleRate = output.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = output.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    else -> if (outputIndex >= 0) {
                        val buffer = codec.getOutputBuffer(outputIndex)
                            ?: throw IOException("Buffer de saída indisponível")
                        var reachedEnd = false
                        if (info.size > 0) {
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            buffer.order(ByteOrder.nativeOrder())
                            val shorts = buffer.asShortBuffer()
                            val basePosition = shorts.position()
                            val frameCount = shorts.remaining() / channels
                            if (frameCount > 0) {
                                val anchor = anchorUs ?: 0L
                                val requestedStartFrames = if (startUs > anchor) {
                                    (startUs - anchor) * sampleRate / 1_000_000L
                                } else {
                                    0L
                                }
                                val requestedEndFrames = if (limitedEnd) {
                                    ((endUs - anchor).coerceAtLeast(0L) *
                                        sampleRate / 1_000_000L)
                                } else {
                                    Long.MAX_VALUE
                                }
                                val bufferStart = decodedFrames
                                val bufferEnd = bufferStart + frameCount
                                val keepStart = maxOf(bufferStart, requestedStartFrames)
                                val keepEnd = minOf(bufferEnd, requestedEndFrames)
                                if (keepEnd > keepStart) {
                                    val firstFrame = (keepStart - bufferStart).toInt()
                                    val framesToCopy = (keepEnd - keepStart).toInt()
                                    val sampleCount = framesToCopy * channels
                                    shorts.position(basePosition + firstFrame * channels)
                                    val chunk = ShortArray(sampleCount)
                                    shorts.get(chunk)
                                    if (count + chunk.size > collected.size) {
                                        collected = collected.copyOf(
                                            maxOf(collected.size * 2, count + chunk.size)
                                        )
                                    }
                                    System.arraycopy(chunk, 0, collected, count, chunk.size)
                                    count += chunk.size
                                }
                                decodedFrames = bufferEnd
                                if (limitedEnd && decodedFrames >= requestedEndFrames) {
                                    reachedEnd = true
                                }
                            }
                        }
                        codec.releaseOutputBuffer(outputIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            outputEos = true
                        }
                        if (reachedEnd) outputEos = true
                    }
                }
            }
            return DecodedPcm(collected.copyOf(count), sampleRate, channels)
        } finally {
            release(codec, extractor)
        }
    }

    private data class TrackInfo(
        val index: Int,
        val format: MediaFormat,
        val mime: String
    )

    private fun selectAudioTrack(
        extractor: MediaExtractor,
        context: Context,
        uri: Uri
    ): TrackInfo {
        extractor.setDataSource(context, uri, null)
        val index = (0 until extractor.trackCount).firstOrNull { i ->
            extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)
                ?.startsWith("audio/") == true
        } ?: throw IOException("Arquivo sem faixa de áudio")
        val format = extractor.getTrackFormat(index)
        val mime = format.getString(MediaFormat.KEY_MIME)
            ?: throw IOException("MIME de áudio desconhecido")
        return TrackInfo(index, format, mime)
    }

    private fun release(codec: MediaCodec?, extractor: MediaExtractor) {
        try {
            codec?.stop()
        } catch (_: Exception) {
        }
        try {
            codec?.release()
        } catch (_: Exception) {
        }
        extractor.release()
    }
}
