package app.justread.data

import app.justread.domain.BookSource
import app.justread.domain.LibraryFile
import app.justread.domain.Note
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LibraryStoreTest {
    @get:Rule val directory = TemporaryFolder()
    private val index get() = File(directory.root, "library.json")
    private val source = BookSource("https://example.org", "🌿书源", rawJson = "{\"test\":\"${"甲".repeat(4000)}\"}")
    private val legacy = LibraryFile(welcomeDone = true, sources = listOf(source), notes = listOf(Note("note", "book", 0, 1, "引文", "笔记", 10L)))

    @Test fun upgradesEmbeddedSourcesAndSkipsThemOnProgressWrites() {
        index.writeText(Json.encodeToString(LibraryFile.serializer(), legacy))
        val store = LibraryStore(directory.root)
        val loaded = store.read()
        assertEquals(legacy, loaded)
        assertTrue(index.length() < 1024)
        val rules = directory.root.listFiles()!!.single { it.name.startsWith("sources-") }
        assertTrue(rules.setLastModified(1_000_000L))
        val next = loaded!!.copy(appearance = "white")
        store.write(next)
        assertEquals(1_000_000L, rules.lastModified())
        assertEquals(next, LibraryStore(directory.root).read())
        val deleted = next.copy(sources = emptyList())
        store.write(deleted)
        assertEquals(deleted, LibraryStore(directory.root).read())
    }

    @Test fun failedRuleWritePreservesLastCommittedState() {
        val store = LibraryStore(directory.root)
        store.write(legacy)
        val oldIndex = index.readText()
        val inactive = listOf("sources-0.json", "sources-1.json").map { File(directory.root, it) }.single { !it.exists() }
        assertTrue(inactive.mkdir())
        assertTrue(runCatching { store.write(legacy.copy(sources = listOf(source.copy(enabled = false)))) }.isFailure)
        assertEquals(oldIndex, index.readText())
        assertEquals(legacy, LibraryStore(directory.root).read())
    }

    @Test fun damagedIndexIsNeverReplacedByAnEmptyLibrary() {
        index.writeText("{broken")
        assertTrue(runCatching { LibraryStore(directory.root).read() }.isFailure)
        assertEquals("{broken", index.readText())
    }
}
