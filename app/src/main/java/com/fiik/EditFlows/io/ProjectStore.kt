package com.fiik.EditFlows.io

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.fiik.EditFlows.R
import com.fiik.EditFlows.model.EditorDocument
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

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
        const val BACKUP_MANIFEST_FILE = "backup.json"
        const val BACKUP_VERSION = 1
        private const val BACKGROUND_PNG = "background.png"
        private const val THUMB_HEIGHT = 236 // 16:9 aproximado para 420x236
        private const val MAX_BACKUP_BYTES = 512L * 1024 * 1024
        private val SAFE_ID = Regex("^[A-Za-z0-9_-]{1,80}$")
    }

    fun create(name: String, durationMs: Long = EditorDocument.DEFAULT_DURATION_MS): ProjectData {
        val now = System.currentTimeMillis()
        val data = ProjectData(
            id = UUID.randomUUID().toString(),
            name = name.trim().ifBlank {
                context?.getString(R.string.default_project_name) ?: "Projeto"
            },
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
            name = source.name + (context?.getString(R.string.project_copy_suffix) ?: " (cópia)"),
            createdAt = now,
            updatedAt = now,
            playheadMs = 0L,
            selectedId = null,
            audio = source.audio?.let { audio -> audio.copy(file = File(audio.file).name) }
        )
        val sourceDir = dirFor(source.id)
        val copyDir = dirFor(copy.id)
        copyDir.mkdirs()
        sourceDir.listFiles()
            ?.filter { it.isFile && it.name != PROJECT_FILE && it.name != "$PROJECT_FILE.tmp" }
            ?.forEach { file -> file.copyTo(File(copyDir, file.name), overwrite = true) }
        return save(copy)
    }

    fun delete(id: String): Boolean = dirFor(id).deleteRecursively()

    /**
     * Empacota todos os projetos válidos em um `.zip` (manifesto + uma pasta
     * por projeto com `project.json`, imagem, miniatura, áudio e máscara).
     * Retorna quantos projetos foram incluídos.
     */
    fun exportBackup(output: OutputStream): Int {
        val validDirs = root.listFiles { dir -> dir.isDirectory }?.filter { dir ->
            if (!SAFE_ID.matches(dir.name)) return@filter false
            val json = File(dir, PROJECT_FILE).takeIf { it.isFile }?.readText() ?: return@filter false
            ProjectCodec.fromJson(dir.name, json) != null
        }.orEmpty().sortedBy { it.name }
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry(BACKUP_MANIFEST_FILE))
            val manifest = JSONObject().apply {
                put("version", BACKUP_VERSION)
                put("exportedAt", System.currentTimeMillis())
                put("projects", validDirs.size)
            }.toString()
            zip.write(manifest.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            for (dir in validDirs) {
                val files = dir.walkTopDown()
                    .filter { it.isFile && it.name != "$PROJECT_FILE.tmp" }
                    .sortedBy { it.relativeTo(dir).invariantSeparatorsPath }
                    .toList()
                for (file in files) {
                    val relative = file.relativeTo(dir).invariantSeparatorsPath
                    zip.putNextEntry(ZipEntry("${dir.name}/$relative"))
                    file.inputStream().use { input -> input.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
        return validDirs.size
    }

    /**
     * Restaura os projetos de um `.zip` gerado por [exportBackup]. Projetos
     * inválidos ou entradas suspeitas (com `..` ou caminho absoluto) são
     * ignorados; se o ID já existir, o projeto restaurado recebe um novo ID.
     * Retorna quantos projetos foram restaurados.
     */
    fun restoreBackup(input: InputStream): Int {
        root.mkdirs()
        val staging = File(root, ".restore-${UUID.randomUUID()}")
        staging.mkdirs()
        try {
            var totalBytes = 0L
            ZipInputStream(input).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val name = entry.name.replace('\\', '/')
                    if (!entry.isDirectory && name != BACKUP_MANIFEST_FILE) {
                        val parts = name.split('/').filter { it.isNotEmpty() }
                        val safe = !name.startsWith("/") &&
                            !name.contains("..") &&
                            name.length <= 300 &&
                            parts.size >= 2 &&
                            SAFE_ID.matches(parts[0]) &&
                            parts.none { it == "." || it == ".." }
                        if (safe) {
                            val target = File(File(staging, parts[0]), parts.drop(1).joinToString(File.separator))
                            val stagingPrefix = staging.canonicalPath + File.separator
                            if (target.canonicalPath.startsWith(stagingPrefix)) {
                                target.parentFile?.mkdirs()
                                target.outputStream().use { out ->
                                    val buffer = ByteArray(8192)
                                    while (true) {
                                        val read = zip.read(buffer)
                                        if (read < 0) break
                                        totalBytes += read
                                        if (totalBytes > MAX_BACKUP_BYTES) {
                                            throw IOException("Backup maior que o limite")
                                        }
                                        out.write(buffer, 0, read)
                                    }
                                }
                            }
                        }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
            var restored = 0
            val incomingDirs = staging.listFiles { file -> file.isDirectory }.orEmpty()
            for (incoming in incomingDirs) {
                val json = File(incoming, PROJECT_FILE).takeIf { it.isFile }?.readText() ?: continue
                val parsed = ProjectCodec.fromJson(incoming.name, json) ?: continue
                val targetId = if (SAFE_ID.matches(incoming.name) && !dirFor(incoming.name).exists()) {
                    incoming.name
                } else {
                    newProjectId()
                }
                val target = dirFor(targetId)
                if (!incoming.renameTo(target)) {
                    incoming.copyRecursively(target, overwrite = true)
                    incoming.deleteRecursively()
                }
                val normalized = parsed.copy(
                    id = targetId,
                    image = normalizeRestoredMedia(parsed.image, target),
                    mask = normalizeRestoredMedia(parsed.mask, target),
                    audio = parsed.audio?.let { audio ->
                        val fileName = safeChildName(audio.file)
                        if (fileName != null && File(target, fileName).isFile) {
                            audio.copy(file = fileName)
                        } else {
                            null
                        }
                    }
                )
                File(target, PROJECT_FILE).writeText(ProjectCodec.toJson(normalized))
                restored++
            }
            return restored
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun newProjectId(): String {
        var id = UUID.randomUUID().toString()
        while (dirFor(id).exists()) id = UUID.randomUUID().toString()
        return id
    }

    private fun normalizeRestoredMedia(media: ProjectMedia?, dir: File): ProjectMedia? {
        if (media == null) return null
        val fileName = safeChildName(media.file) ?: return null
        return if (File(dir, fileName).isFile) media.copy(file = fileName) else null
    }

    private fun safeChildName(path: String): String? {
        val name = path.replace('\\', '/').substringAfterLast('/')
        return name.takeIf { it.isNotBlank() && it != "." && it != ".." }
    }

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
        val other = if (fileName == BACKGROUND_PNG) BACKGROUND_FILE else BACKGROUND_PNG
        File(dir, other).takeIf { it.isFile }?.delete()
        val thumb = File(dir, THUMB_FILE)
        val scaled = Bitmap.createScaledBitmap(bitmap, 420, (420 * bitmap.height) / bitmap.width, true)
        scaled.compress(Bitmap.CompressFormat.JPEG, 85, thumb.outputStream())
        scaled.recycle()
        return ProjectMedia(fileName, null, bitmap.width, bitmap.height)
    }

    /** Resolve o arquivo de áudio de um projeto (relativo à pasta ou caminho legado absoluto). */
    fun audioFile(id: String, stored: String): File {
        val direct = File(stored)
        return if (direct.isAbsolute) direct else File(dirFor(id), stored)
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
