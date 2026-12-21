package com.fiik.EditFlows.io

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.fiik.EditFlows.model.EditorDocument
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/**
 * Sistema de arquivos de um projeto: pasta `root/<uuid>/` com
 * `project.json`, `background.<ext>`, `thumb.jpg` e `audio.<ext>`.
 *
 * Todas as operações de arquivo ficam fora da thread principal.
 */
class ProjectStore(val root: File, private val context: Context? = null) {
    constructor(context: Context) : this(File(context.filesDir, "projects"), context)

    companion object {
        const val PROJECT_FILE = "project.json"
        const val BACKGROUND_FILE = "background.jpg"
        const val AUDIO_FILE = "audio.mp3"
        const val THUMB_FILE = "thumb.jpg"
        const val MASK_FILE = "mask.png"
        private const val BACKGROUND_PNG = "background.png"
        private const val THUMB_HEIGHT = 236 // 16:9 aproximado para 420x236
    }

    fun create(name: String, durationMs: Long = EditorDocument.DEFAULT_DURATION_MS): ProjectData {
        val now = System.currentTimeMillis()
        val data = ProjectData(
            id = UUID.randomUUID().toString(),
            name = name.trim().ifBlank { "Projeto" },
            createdAt = now,
            updatedAt = now,
            durationMs = durationMs.coerceIn(1_000L, EditorDocument.MAX_DURATION_MS),
            playheadMs = 0L,
            selectedId = null,
            image = null,
            audio = null,
            layers = emptyList()
        )
        return save(data)
    }

    fun list(): List<ProjectSummary> {
        val roots = root.listFiles { dir -> dir.isDirectory }
        if (roots == null) return emptyList()
        return roots.mapNotNull { dir -> summaryFromDir(dir) }
            .sortedByDescending { it.updatedAt }
    }

    fun load(id: String): ProjectData? {
        val json = projectFile(id).takeIf { it.isFile }?.readText() ?: return null
        return ProjectCodec.fromJson(id, json)
    }

    /** Grava o projeto de forma atômica e devolve o objeto persistido. */
    fun save(data: ProjectData): ProjectData {
        val dir = dirFor(data.id)
        dir.mkdirs()
        val updated = data.copy(updatedAt = maxOf(data.updatedAt, System.currentTimeMillis()))
        val tmp = File(dir, "project.json.tmp")
        tmp.writeText(ProjectCodec.toJson(updated))
        try {
            Files.move(
                tmp.toPath(),
                projectFile(data.id).toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
        } catch (error: Exception) {
            projectFile(data.id).writeText(tmp.readText())
        }
        if (tmp.exists()) tmp.delete()
        return updated
    }

    fun rename(id: String, name: String): Boolean {
        val data = load(id) ?: return false
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return false
        save(data.copy(name = trimmed))
        return true
    }

    fun duplicate(id: String): ProjectData? {
        val source = load(id) ?: return null
        val now = System.currentTimeMillis()
        val copy = source.copy(
            id = UUID.randomUUID().toString(),
            name = source.name + " (cópia)",
            createdAt = now,
            updatedAt = now,
            playheadMs = 0L,
            selectedId = null,
            audio = source.audio
        )
        dirFor(copy.id).mkdirs()
        source.image?.let { media ->
            File(dirFor(source.id), media.file).copyTo(File(dirFor(copy.id), media.file), true)
        }
        File(dirFor(source.id), THUMB_FILE).takeIf { it.isFile }
            ?.copyTo(File(dirFor(copy.id), THUMB_FILE), true)
        return save(copy)
    }

    fun delete(id: String): Boolean = dirFor(id).deleteRecursively()

    fun saveBackground(id: String, bitmap: Bitmap): ProjectMedia {
        val dir = dirFor(id)
        dir.mkdirs()
        val fileName = if (bitmap.hasAlpha()) BACKGROUND_PNG else BACKGROUND_FILE
        val outFile = File(dir, fileName)
        val ok = if (fileName == BACKGROUND_PNG) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 92, outFile.outputStream())
        } else {
            bitmap.compress(Bitmap.CompressFormat.JPEG, 92, outFile.outputStream())
        }
        if (!ok) return ProjectMedia("", null, 0, 0)
        val thumb = File(dir, THUMB_FILE)
        val scaled = Bitmap.createScaledBitmap(bitmap, 420, (420 * bitmap.height) / bitmap.width, true)
        scaled.compress(Bitmap.CompressFormat.JPEG, 85, thumb.outputStream())
        scaled.recycle()
        bitmap.recycle()
        return ProjectMedia(fileName, null, bitmap.width, bitmap.height)
    }

    fun copyAudio(id: String, uri: Uri): File? {
        val resolver = context?.contentResolver ?: return null
        val stream = resolver.openInputStream(uri) ?: return null
        return copyAudio(id, stream, "audio.mp3")
    }

    fun copyAudio(id: String, stream: InputStream, targetName: String): File? {
        val dir = dirFor(id)
        dir.mkdirs()
        dir.listFiles { file -> file.name.startsWith("audio.") }?.forEach { it.delete() }
        val target = File(dir, targetName)
        stream.use { input ->
            target.outputStream().use { output ->
                input.copyTo(output)
            }
        }
        return target
    }

    fun deleteAudio(id: String) {
        dirFor(id).listFiles { file -> file.name.startsWith("audio.") }?.forEach { it.delete() }
    }

    fun loadBackground(data: ProjectData): Bitmap? {
        val file = File(dirFor(data.id), data.image?.file ?: return null)
        return BitmapFactory.decodeFile(file.absolutePath)
    }

    /** Grava a máscara de seleção (PNG com alfa). Não recicla: a ViewModel continua pintando nela. */
    fun saveMask(id: String, bitmap: Bitmap): ProjectMedia {
        val dir = dirFor(id)
        dir.mkdirs()
        val outFile = File(dir, MASK_FILE)
        val ok = bitmap.compress(Bitmap.CompressFormat.PNG, 100, outFile.outputStream())
        if (!ok) return ProjectMedia("", null, 0, 0)
        return ProjectMedia(MASK_FILE, null, bitmap.width, bitmap.height)
    }

    fun loadMask(data: ProjectData): Bitmap? {
        val file = File(dirFor(data.id), data.mask?.file ?: return null)
        if (!file.isFile) return null
        return BitmapFactory.decodeFile(file.absolutePath)
    }

    fun deleteMask(id: String) {
        File(dirFor(id), MASK_FILE).takeIf { it.isFile }?.delete()
    }

    fun thumbnailFile(summary: ProjectSummary): File? {
        val thumb = File(dirFor(summary.id), THUMB_FILE)
        return thumb.takeIf { it.isFile }
    }

    private fun dirFor(id: String): File = File(root, id)

    private fun projectFile(id: String): File = File(dirFor(id), PROJECT_FILE)

    private fun summaryFromDir(dir: File): ProjectSummary? {
        val json = File(dir, PROJECT_FILE).takeIf { it.isFile }?.readText() ?: return null
        return ProjectCodec.summaryFromJson(dir.name, json)
            ?.copy(thumbnailFile = File(dir, THUMB_FILE).takeIf { it.isFile }?.name)
    }
}
