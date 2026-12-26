package com.fiik.EditFlows.io

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ProjectStoreTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun store(): ProjectStore = ProjectStore(temp.newFolder())

    @Test
    fun `create makes folder and json, load roundtrips`() {
        val store = store()
        val data = store.create("Meu vídeo", 30_000L)

        assertTrue(File(store.root, data.id).isDirectory)
        assertEquals(30_000L, data.durationMs)
        assertEquals(data, store.load(data.id))
    }

    @Test
    fun `list returns projects sorted by updatedAt desc and ignores invalid folders`() {
        val store = store()
        val older = store.create("A")
        val newer = store.create("B")
        File(File(store.root, older.id), "project.json").writeText("{invalid json")

        assertEquals(listOf(newer.id), store.list().map { it.id })
    }

    @Test
    fun `rename updates the name`() {
        val store = store()
        val data = store.create("Antigo")
        assertTrue(store.rename(data.id, "Novo nome"))
        assertEquals("Novo nome", store.load(data.id)?.name)
        assertFalse(store.rename(data.id, "  "))
        assertFalse(store.rename("missing", "X"))
    }

    @Test
    fun `duplicate copies id name and duration`() {
        val store = store()
        val data = store.create("Original", 45_000L)
        val copy = store.duplicate(data.id)!!

        assertNotEquals(data.id, copy.id)
        assertEquals("Original (cópia)", copy.name)
        assertEquals(45_000L, copy.durationMs)
        assertEquals(2, store.list().size)
    }

    @Test
    fun `delete removes the project folder`() {
        val store = store()
        val data = store.create("Doomed")
        assertTrue(store.delete(data.id))
        assertEquals(emptyList<ProjectSummary>(), store.list())
    }

    @Test
    fun `duplicate copies media files and normalizes audio path`() {
        val store = store()
        val data = store.create("Com mídia")
        val dir = File(store.root, data.id)
        File(dir, "background.png").writeBytes(byteArrayOf(1, 2, 3))
        File(dir, "mask.png").writeBytes(byteArrayOf(4, 5))
        File(dir, "audio.mp3").writeBytes(byteArrayOf(6))
        store.save(
            data.copy(
                image = ProjectMedia("background.png", null, 10, 10),
                mask = ProjectMedia("mask.png", null, 10, 10),
                maskEffectEnabled = true,
                audio = ProjectAudio(
                    file = "${dir.absolutePath}/audio.mp3",
                    name = "Som",
                    startMs = 0L,
                    segments = emptyList(),
                    sourceDurationMs = 1_000L,
                    volume = 1f,
                    peaks = emptyList()
                )
            )
        )

        val copy = store.duplicate(data.id)!!
        val copyDir = File(store.root, copy.id)

        assertArrayEquals(byteArrayOf(1, 2, 3), File(copyDir, "background.png").readBytes())
        assertArrayEquals(byteArrayOf(4, 5), File(copyDir, "mask.png").readBytes())
        assertEquals("audio.mp3", copy.audio?.file)
        assertTrue(File(copyDir, "audio.mp3").isFile)
        assertEquals(File(dir, "audio.mp3"), store.audioFile(data.id, "audio.mp3"))
        assertEquals(File("/fora/audio.mp3"), store.audioFile(data.id, "/fora/audio.mp3"))
    }

    @Test
    fun `copyAudio writes stream and deleteAudio removes the file`() {
        val store = store()
        val data = store.create("Música")
        val saved = store.copyAudio(data.id, ByteArrayInputStream(byteArrayOf(1, 2, 3)), "audio.mp3")!!

        assertEquals(File(File(store.root, data.id), "audio.mp3"), saved)
        assertTrue(saved.isFile)
        store.deleteAudio(data.id)
        assertFalse(saved.exists())
    }

    @Test
    fun `save writes project json atomically`() {
        val store = store()
        val data = store.create("X")
        store.save(data.copy(name = "X 2", playheadMs = 1_000L))
        val loaded = store.load(data.id)
        assertEquals("X 2", loaded?.name)
        assertEquals(1_000L, loaded?.playheadMs)
        assertTrue(File(File(store.root, data.id), "project.json").isFile)
        assertFalse(File(File(store.root, data.id), "project.json.tmp").exists())
    }

    @Test
    fun `thumbnail file is found when present`() {
        val store = store()
        val data = store.create("Thumb")
        val thumb = File(File(store.root, data.id), "thumb.jpg").apply { writeText("x") }
        assertEquals(thumb, store.thumbnailFile(store.list().single()))
    }

    @Test
    fun `exportBackup and restoreBackup roundtrip files and ids`() {
        val source = store()
        val data = source.create("Viagem", 42_000L)
        val dir = File(source.root, data.id)
        File(dir, "background.jpg").writeBytes(byteArrayOf(1, 2, 3, 4))
        File(dir, "extra/info.txt").apply {
            parentFile?.mkdirs()
            writeText("detalhe")
        }
        val out = ByteArrayOutputStream()
        assertEquals(1, source.exportBackup(out))

        val destination = ProjectStore(temp.newFolder())
        assertEquals(1, destination.restoreBackup(ByteArrayInputStream(out.toByteArray())))

        val restored = destination.list().single()
        assertEquals(data.id, restored.id)
        assertEquals("Viagem", restored.name)
        assertEquals(42_000L, destination.load(restored.id)?.durationMs)
        assertArrayEquals(
            byteArrayOf(1, 2, 3, 4),
            File(File(destination.root, restored.id), "background.jpg").readBytes()
        )
        assertEquals(
            "detalhe",
            File(File(destination.root, restored.id), "extra/info.txt").readText()
        )
    }

    @Test
    fun `restoreBackup creates new id when project already exists`() {
        val source = store()
        val data = source.create("Original")
        val out = ByteArrayOutputStream()
        source.exportBackup(out)
        val raw = out.toByteArray()

        val destination = ProjectStore(temp.newFolder())
        assertEquals(1, destination.restoreBackup(ByteArrayInputStream(raw)))
        assertEquals(1, destination.restoreBackup(ByteArrayInputStream(raw)))

        val names = destination.list().map { it.name }.sorted()
        assertEquals(listOf("Original", "Original"), names)
        assertEquals(2, destination.list().map { it.id }.distinct().size)
        assertEquals(data.id, destination.list().first { it.id == data.id }.id)
    }

    @Test
    fun `restoreBackup ignores invalid projects and zip slip entries`() {
        val root = temp.newFolder("projects")
        val store = ProjectStore(root)
        val zipBytes = ByteArrayOutputStream().also { bytes ->
            ZipOutputStream(bytes).use { zip ->
                fun entry(name: String, content: String) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(content.toByteArray())
                    zip.closeEntry()
                }
                entry("../escapou/project.json", """{"name":"Fora"}""")
                entry("valido/../solto.txt", "x")
                entry("invalido/project.json", "{nao e json")
                entry(
                    "bom/project.json",
                    """{"name":"Bom","createdAt":1,"updatedAt":2,"durationMs":30000,"layers":[]}"""
                )
            }
        }.toByteArray()

        assertEquals(1, store.restoreBackup(ByteArrayInputStream(zipBytes)))
        assertEquals(listOf("Bom"), store.list().map { it.name })
        assertFalse(File(root.parentFile, "escapou").exists())
        assertFalse(File(root, "solto.txt").exists())
    }

    @Test
    fun `restoreBackup keeps media inside project folder and drops missing audio`() {
        val root = temp.newFolder("projects-media")
        val store = ProjectStore(root)
        val zipBytes = ByteArrayOutputStream().also { bytes ->
            ZipOutputStream(bytes).use { zip ->
                fun entry(name: String, content: String) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(content.toByteArray())
                    zip.closeEntry()
                }
                entry(
                    "midia/project.json",
                    """{"name":"Mídia","durationMs":30000,"layers":[],""" +
                        """"image":{"file":"../foto.png","originalName":null,"width":10,"height":10},""" +
                        """"audio":{"file":"/fora/audio.mp3","name":"Som","sourceDurationMs":1000,"segments":[],"peaks":[]}}"""
                )
                entry("midia/foto.png", "png")
            }
        }.toByteArray()

        assertEquals(1, store.restoreBackup(ByteArrayInputStream(zipBytes)))
        val restored = store.load("midia")!!
        assertEquals("foto.png", restored.image?.file)
        assertNull(restored.audio)
        assertEquals("png", File(File(root, "midia"), "foto.png").readText())
    }

    @Test
    fun `exportBackup of empty store and restore of empty zip return zero`() {
        val store = store()
        val out = ByteArrayOutputStream()
        assertEquals(0, store.exportBackup(out))
        assertEquals(0, ProjectStore(temp.newFolder()).restoreBackup(ByteArrayInputStream(out.toByteArray())))
    }
}
