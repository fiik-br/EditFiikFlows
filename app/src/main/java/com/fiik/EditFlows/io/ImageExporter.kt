package com.fiik.EditFlows.io

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.fiik.EditFlows.model.TextLayer
import com.fiik.EditFlows.render.TextRenderer
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class ExportFormat(val extension: String, val mimeType: String) {
    PNG("png", "image/png"),
    JPEG("jpg", "image/jpeg")
}

class ImageExporter(context: Context) {
    private val context = context.applicationContext
    private val resolver: ContentResolver = this.context.contentResolver

    fun export(
        background: Bitmap,
        layers: List<TextLayer>,
        format: ExportFormat,
        timeMs: Long = 0L
    ): Uri {
        if (background.isRecycled) throw IOException("A imagem de fundo não está disponível")
        val output = Bitmap.createBitmap(background.width, background.height, Bitmap.Config.ARGB_8888)
        val renderer = TextRenderer(context)
        var destination: Uri? = null
        try {
            val canvas = Canvas(output)
            canvas.drawBitmap(background, 0f, 0f, null)
            renderer.drawAtTime(canvas, layers, timeMs)

            val fileName = "Text3D_${SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())}.${format.extension}"
            val uri = insertDestination(fileName, format)
            destination = uri
            resolver.openOutputStream(uri, "w")?.use { stream ->
                val compressFormat = when (format) {
                    ExportFormat.PNG -> Bitmap.CompressFormat.PNG
                    ExportFormat.JPEG -> Bitmap.CompressFormat.JPEG
                }
                val quality = if (format == ExportFormat.JPEG) 95 else 100
                if (!output.compress(compressFormat, quality, stream)) {
                    throw IOException("Falha ao comprimir a imagem")
                }
                stream.flush()
            } ?: throw IOException("Não foi possível abrir o destino")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val published = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }
                if (resolver.update(uri, published, null, null) <= 0) {
                    throw IOException("Não foi possível publicar a imagem na galeria")
                }
            }
            return uri
        } catch (failure: Throwable) {
            destination?.let { uri ->
                try {
                    resolver.delete(uri, null, null)
                } catch (cleanupError: Exception) {
                    failure.addSuppressed(cleanupError)
                }
            }
            throw failure
        } finally {
            renderer.close()
            output.recycle()
        }
    }

    private fun insertDestination(fileName: String, format: ExportFormat): Uri {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, format.mimeType)
        }
        val collection: Uri
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Text3D Editor")
            values.put(MediaStore.Images.Media.IS_PENDING, 1)
            collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            val pictures = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
            val directory = File(pictures, "Text3D Editor")
            if (!directory.exists() && !directory.mkdirs()) {
                throw IOException("Não foi possível criar a pasta de exportação")
            }
            values.put(MediaStore.Images.Media.DATA, File(directory, fileName).absolutePath)
            collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        return resolver.insert(collection, values)
            ?: throw IOException("Não foi possível criar o item na galeria")
    }
}
