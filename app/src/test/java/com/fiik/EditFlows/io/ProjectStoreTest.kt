package com.fiik.EditFlows.io

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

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
}
