package app.justread.data

import app.justread.domain.LibraryFile
import app.justread.domain.Note
import org.junit.Assert.*
import org.junit.Test

class NoteCommitTest {
    private val original = Note("one", "novel", 0, 0, "原文", "旧想法", 1)
    private val fresh = "new|novel||0|1|0"
    private val library = LibraryFile(notes = listOf(original), noteDrafts = mapOf(
        "edit|one" to "新想法", "edit:one" to "旧草稿", fresh to "另一个草稿"))

    @Test fun editingClearsOnlyThisNotesDraftInTheSameSnapshot() {
        val saved = library.commitNote(original.copy(body = "新想法"))
        assertEquals("新想法", saved.notes.single().body)
        assertEquals(mapOf(fresh to "另一个草稿"), saved.noteDrafts)
        assertEquals(3, library.noteDrafts.size)
    }

    @Test fun anotherNoteAndItsDraftAreUnaffectedByNewThought() {
        val other = original.copy(id = "two", paragraphIndex = 1)
        val saved = library.commitNote(other, fresh)
        assertEquals(listOf(other, original), saved.notes)
        assertEquals(library.noteDrafts - fresh, saved.noteDrafts)
    }
}
