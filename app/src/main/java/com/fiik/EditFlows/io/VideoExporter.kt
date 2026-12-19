package com.fiik.EditFlows.io

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.Paint
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.fiik.EditFlows.model.TextLayer
import com.fiik.EditFlows.render.TextRenderer
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

class VideoExportCancelledException : Exception("Exportação cancelada")

/**
 * Exporta a composição animada em MP4 (H.264) usando MediaCodec + MediaMuxer.
 *
 * Cada frame é desenhado em um Bitmap ARGB, convertido para YUV420 e enviado
 * ao encoder por ByteBuffer. Isso mantém os timestamps exatos, independente
 * da velocidade de renderização, e funciona sem EGL/OpenGL.
 */
class VideoExporter(context: Context) {
    private val context = context.applicationContext
    private val resolver = this.context.contentResolver

    fun export(
        background: Bitmap,
        layers: List<TextLayer>,
        durationMs: Long,
        options: VideoExportOptions,
        audio: PreparedAudio? = null,
        onProgress: (Float) -> Unit = {},
        isCancelled: () -> Boolean = { false }
    ): Uri {
        if (background.isRecycled) throw IOException("A imagem de fundo não está disponível")
        if (durationMs <= 0L) throw IOException("Duração inválida")
        val frameCount = ((durationMs * options.fps) / 1000L).toInt().coerceAtLeast(1)
        val tempFile = File.createTempFile("text3d_export_", ".mp4", context.cacheDir)
        val renderer = TextRenderer(context)

        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var frameBitmap: Bitmap? = null

        try {
            val frameBitmapForEncoder = Bitmap.createBitmap(
                options.width,
                options.height,
                Bitmap.Config.ARGB_8888
            )
            frameBitmap = frameBitmapForEncoder
            val encoder = MediaCodec.createEncoderByType(MIME_TYPE)
            codec = encoder
            val mediaFormat = MediaFormat.createVideoFormat(MIME_TYPE, options.width, options.height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, chooseColorFormat(encoder))
                setInteger(MediaFormat.KEY_BIT_RATE, options.bitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, options.fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, options.width * options.height * 3 / 2)
            }
            encoder.configure(mediaFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            val outputMuxer = MediaMuxer(tempFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = outputMuxer
            val audioTrackIndex = audio?.let { outputMuxer.addTrack(it.trackFormat) } ?: -1
            val audioIterator = audio?.packets?.iterator()
            val nextAudio: AudioPacket? = if (audioIterator?.hasNext() == true) {
                audioIterator.next()
            } else {
                null
            }
            val writer = MuxerWriter(encoder, outputMuxer, audioTrackIndex, audioIterator, nextAudio)
            muxerStarted = true

            val canvas = Canvas(frameBitmapForEncoder)
            val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val scale = max(
                options.width / background.width.toFloat(),
                options.height / background.height.toFloat()
            )
            val drawWidth = background.width * scale
            val drawHeight = background.height * scale
            val left = (options.width - drawWidth) / 2f
            val top = (options.height - drawHeight) / 2f

            for (frame in 0 until frameCount) {
                if (isCancelled()) throw VideoExportCancelledException()
                val timeMs = (frame * 1000L / options.fps).coerceAtMost(durationMs)
                canvas.drawColor(Color.BLACK)
                canvas.save()
                canvas.translate(left, top)
                canvas.scale(scale, scale)
                canvas.drawBitmap(background, 0f, 0f, backgroundPaint)
                renderer.drawAtTime(canvas, layers, timeMs)
                canvas.restore()

                val presentationTimeUs = frame * 1_000_000L / options.fps
                queueFrame(encoder, frameBitmapForEncoder, presentationTimeUs) { writer.drain(false) }
                writer.drain(false)
                onProgress((frame + 1).toFloat() / frameCount)
            }

            val endTimeUs = frameCount * 1_000_000L / options.fps
            queueEndOfStream(encoder, endTimeUs) { writer.drain(false) }
            writer.drain(true)
            writer.flushAudio()
            if (!writer.hasStarted) {
                throw IOException("O encoder não produziu faixa de vídeo")
            }

            outputMuxer.stop()
            muxerStarted = false
            outputMuxer.release()
            muxer = null
            encoder.stop()
            encoder.release()
            codec = null
            onProgress(1f)

            if (isCancelled()) throw VideoExportCancelledException()
            return publishVideo(tempFile, options, durationMs)
        } finally {
            if (muxerStarted) {
                try {
                    muxer?.stop()
                } catch (_: Exception) {
                    // O arquivo temporário será descartado.
                }
            }
            try {
                muxer?.release()
            } catch (_: Exception) {
                // Ignora falha de limpeza.
            }
            try {
                codec?.stop()
            } catch (_: Exception) {
                // Ignora falha de limpeza.
            }
            try {
                codec?.release()
            } catch (_: Exception) {
                // Ignora falha de limpeza.
            }
            renderer.close()
            frameBitmap?.let { bitmapToRelease ->
                if (!bitmapToRelease.isRecycled) bitmapToRelease.recycle()
            }
            tempFile.delete()
        }
    }

    @Suppress("DEPRECATION")
    private fun chooseColorFormat(codec: MediaCodec): Int {
        val capabilities = try {
            codec.codecInfo.getCapabilitiesForType(MIME_TYPE)
        } catch (error: Exception) {
            throw IOException("Encoder H.264 indisponível", error)
        }
        val formats = capabilities.colorFormats.toSet()
        val preferred = intArrayOf(
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible,
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar,
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar
        )
        return preferred.firstOrNull { it in formats }
            ?: throw IOException("Encoder sem formato YUV420 compatível")
    }

    private fun queueFrame(
        codec: MediaCodec,
        bitmap: Bitmap,
        presentationTimeUs: Long,
        drain: () -> Unit
    ) {
        var attempts = 0
        while (attempts < MAX_ENCODER_WAIT_ATTEMPTS) {
            val index = codec.dequeueInputBuffer(DEQUEUE_TIMEOUT_US)
            if (index >= 0) {
                val image = try {
                    codec.getInputImage(index)
                } catch (error: Exception) {
                    throw IOException("Falha ao obter buffer YUV do encoder", error)
                } ?: throw IOException("Encoder não expôs imagem YUV")
                copyBitmapToImage(bitmap, image)
                val size = codec.getInputBuffer(index)?.capacity()
                    ?: (bitmap.width * bitmap.height * 3 / 2)
                codec.queueInputBuffer(index, 0, size, presentationTimeUs, 0)
                return
            }
            drain()
            attempts++
        }
        throw IOException("O encoder de vídeo travou ao receber um frame")
    }

    private fun queueEndOfStream(
        codec: MediaCodec,
        presentationTimeUs: Long,
        drain: () -> Unit
    ) {
        var attempts = 0
        while (attempts < MAX_ENCODER_WAIT_ATTEMPTS) {
            val index = codec.dequeueInputBuffer(DEQUEUE_TIMEOUT_US)
            if (index >= 0) {
                codec.queueInputBuffer(
                    index,
                    0,
                    0,
                    presentationTimeUs,
                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                )
                return
            }
            drain()
            attempts++
        }
        throw IOException("O encoder não finalizou o vídeo")
    }

    private fun copyBitmapToImage(bitmap: Bitmap, image: Image) {
        if (image.format != ImageFormat.YUV_420_888) {
            throw IOException("Formato de imagem inesperado: ${image.format}")
        }
        val width = bitmap.width
        val height = bitmap.height
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]
        val yBuffer = yPlane.buffer
        val uBuffer = uPlane.buffer
        val vBuffer = vPlane.buffer
        val yRowStride = yPlane.rowStride
        val uRowStride = uPlane.rowStride
        val vRowStride = vPlane.rowStride
        val yPixelStride = yPlane.pixelStride
        val uPixelStride = uPlane.pixelStride
        val vPixelStride = vPlane.pixelStride

        val pixels = IntArray(width)
        var row = 0
        while (row < height) {
            bitmap.getPixels(pixels, 0, width, 0, row, width, 1)
            val yRowOffset = row * yRowStride
            val writeChroma = (row and 1) == 0
            val chromaRow = row / 2
            val uRowOffset = chromaRow * uRowStride
            val vRowOffset = chromaRow * vRowStride
            var column = 0
            while (column < width) {
                val pixel = pixels[column]
                val red = (pixel shr 16) and 0xFF
                val green = (pixel shr 8) and 0xFF
                val blue = pixel and 0xFF
                val yValue = ((66 * red + 129 * green + 25 * blue + 128) shr 8) + 16
                yBuffer.put(yRowOffset + column * yPixelStride, clampToByte(yValue))
                if (writeChroma && (column and 1) == 0) {
                    val uValue = ((-38 * red - 74 * green + 112 * blue + 128) shr 8) + 128
                    val vValue = ((112 * red - 94 * green - 18 * blue + 128) shr 8) + 128
                    val chromaColumn = column / 2
                    uBuffer.put(
                        uRowOffset + chromaColumn * uPixelStride,
                        clampToByte(uValue)
                    )
                    vBuffer.put(
                        vRowOffset + chromaColumn * vPixelStride,
                        clampToByte(vValue)
                    )
                }
                column++
            }
            row++
        }
    }

    private fun clampToByte(value: Int): Byte = value.coerceIn(0, 255).toByte()

    private fun publishVideo(
        tempFile: File,
        options: VideoExportOptions,
        durationMs: Long
    ): Uri {
        val fileName = "Text3D_${
            SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        }.mp4"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, MIME_TYPE)
            put(MediaStore.Video.Media.WIDTH, options.width)
            put(MediaStore.Video.Media.HEIGHT, options.height)
            put(MediaStore.Video.Media.DURATION, durationMs)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.put(MediaStore.Video.Media.RELATIVE_PATH, RELATIVE_PATH)
            values.put(MediaStore.Video.Media.IS_PENDING, 1)
            val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val uri = resolver.insert(collection, values)
                ?: throw IOException("Não foi possível criar o vídeo na galeria")
            try {
                resolver.openOutputStream(uri)?.use { output ->
                    tempFile.inputStream().use { input -> input.copyTo(output) }
                } ?: throw IOException("Não foi possível abrir o destino do vídeo")
                val published = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                if (resolver.update(uri, published, null, null) <= 0) {
                    throw IOException("Não foi possível publicar o vídeo na galeria")
                }
                return uri
            } catch (failure: Throwable) {
                try {
                    resolver.delete(uri, null, null)
                } catch (cleanup: Exception) {
                    failure.addSuppressed(cleanup)
                }
                throw failure
            }
        }

        val movies = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
        val directory = File(movies, "Text3D Editor")
        if (!directory.exists() && !directory.mkdirs()) {
            throw IOException("Não foi possível criar a pasta de vídeos")
        }
        val destination = File(directory, fileName)
        tempFile.copyTo(destination, overwrite = true)
        values.put(MediaStore.Video.Media.DATA, destination.absolutePath)
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
        if (uri == null) {
            destination.delete()
            throw IOException("Não foi possível registrar o vídeo na galeria")
        }
        return uri
    }

    private class MuxerWriter(
        private val codec: MediaCodec,
        private val muxer: MediaMuxer,
        private val audioTrackIndex: Int,
        audioIterator: Iterator<AudioPacket>?,
        firstAudio: AudioPacket?
    ) {
        private val bufferInfo = MediaCodec.BufferInfo()
        private var trackIndex = -1
        private var audioIterator: Iterator<AudioPacket>? = audioIterator
        private var nextAudio: AudioPacket? = firstAudio
        var hasStarted = false
            private set

        fun drain(endOfStream: Boolean) {
            var attempts = 0
            while (true) {
                val index = codec.dequeueOutputBuffer(
                    bufferInfo,
                    if (endOfStream) VideoExporter.DEQUEUE_TIMEOUT_US else 0L
                )
                when {
                    index == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (!endOfStream) return
                        attempts++
                        if (attempts > VideoExporter.MAX_ENCODER_WAIT_ATTEMPTS) {
                            throw IOException("O encoder demorou demais para finalizar")
                        }
                    }
                    index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!hasStarted) {
                            trackIndex = muxer.addTrack(codec.outputFormat)
                            muxer.start()
                            hasStarted = true
                        }
                    }
                    index >= 0 -> {
                        attempts = 0
                        val output = codec.getOutputBuffer(index)
                            ?: throw IOException("Buffer de saída indisponível")
                        if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                            bufferInfo.size = 0
                        }
                        if (bufferInfo.size > 0 && hasStarted) {
                            output.position(bufferInfo.offset)
                            output.limit(bufferInfo.offset + bufferInfo.size)
                            writeAudioUntil(bufferInfo.presentationTimeUs)
                            muxer.writeSampleData(trackIndex, output, bufferInfo)
                        }
                        codec.releaseOutputBuffer(index, false)
                        if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            return
                        }
                    }
                }
            }
        }

        fun flushAudio() {
            while (hasStarted && nextAudio != null) writeAudioUntil(Long.MAX_VALUE)
        }

        private fun writeAudioUntil(videoPtsUs: Long) {
            if (audioTrackIndex < 0) return
            while (hasStarted && nextAudio != null &&
                nextAudio!!.presentationTimeUs <= videoPtsUs
            ) {
                val packet = nextAudio!!
                val buffer = ByteBuffer.wrap(packet.data)
                val audioInfo = MediaCodec.BufferInfo()
                audioInfo.set(0, packet.data.size, packet.presentationTimeUs, 0)
                muxer.writeSampleData(audioTrackIndex, buffer, audioInfo)
                nextAudio = if (audioIterator?.hasNext() == true) {
                    audioIterator!!.next()
                } else {
                    null
                }
            }
        }
    }

    private companion object {
        const val MIME_TYPE = "video/avc"
        const val RELATIVE_PATH = "Movies/Text3D Editor"
        const val DEQUEUE_TIMEOUT_US = 10_000L
        const val MAX_ENCODER_WAIT_ATTEMPTS = 100
    }
}
