package app.justread.data

import app.justread.domain.Book
import app.justread.domain.ChapterMeta
import app.justread.domain.LibraryFile
import app.justread.domain.ReaderMark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ReaderMarkParityTest {
    private val raw = " 甲乙丙丁 "
    private val chapter = ChapterMeta("c", "章节", paragraphCount = 1, cached = true)
    private val book = Book("b", "书", "作者", chapters = listOf(chapter))
    private val range = ReaderMark("m", "b", null, "c", 0, ReaderMark.fingerprint(raw), "mint", "想法", 11L, "乙丙")
    private val file = LibraryFile(books = listOf(book), marks = listOf(range))

    @Test
    fun saveChecksTheCapturedSourceAndUpdatesOnlyAnExactMatch() {
        val target = MarkTarget(book, 0, 0, raw, "乙丙", range)
        fun save(current: LibraryFile, selection: MarkTarget = target, text: String = raw) =
            current.saveMark(selection, "blue", "新备注", { _, _ -> listOf(text) }) { "created" to 12L }
        val edited = save(file)
        assertEquals(range.copy(color = "blue", note = "新备注"), edited.marks.single())
        assertThrows(IllegalStateException::class.java) { save(edited) }
        assertThrows(IllegalStateException::class.java) { save(file, text = "另一段乙丙") }
        assertThrows(IllegalStateException::class.java) { save(file.copy(books = listOf(book.copy(sourceId = "other")))) }
        assertThrows(IllegalStateException::class.java) { save(file.copy(books = listOf(book.copy(url = "other")))) }
        assertThrows(IllegalStateException::class.java) { save(file, target.copy(selectedText = "甲乙", existing = null)) }
        assertEquals(2, save(file, target.copy(selectedText = "丁", existing = null)).marks.size)
        assertEquals(2, save(file, target.copy(selectedText = null, existing = null)).marks.size)
        assertThrows(IllegalStateException::class.java) { edited.changeMarkRemoval(range, undo = false) }
        val deleted = file.changeMarkRemoval(range, undo = false)
        assertEquals(file, deleted.changeMarkRemoval(range, undo = true))
        assertThrows(IllegalStateException::class.java) { edited.changeMarkRemoval(range, undo = true) }
        val replacement = save(deleted, target.copy(selectedText = "甲乙", existing = null))
        assertThrows(IllegalStateException::class.java) { replacement.changeMarkRemoval(range, undo = true) { _, _ -> listOf(raw) } }
        val adjacent = save(deleted, target.copy(selectedText = "丁", existing = null))
        assertEquals(2, adjacent.changeMarkRemoval(range, undo = true) { _, _ -> listOf(raw) }.marks.size)
    }

    @Test
    fun backupPreservesLegacyParagraphsAndLocalSelectionsOnly() {
        val remote = book.copy(id = "network", sourceId = "other")
        val excluded = range.copy(id = "remote", bookId = remote.id, sourceId = remote.sourceId, selectedText = "远程文本")
        val legacy = range.copy(id = "old", selectedText = null)
        val saved = file.copy(books = listOf(book, remote), marks = listOf(legacy, range, excluded)).localBackup { id, _ ->
            assertEquals("b", id)
            listOf(raw)
        }
        val bytes = BackupCodec.encode(saved, null)
        assertFalse(bytes.decodeToString().contains("远程文本"))
        assertEquals(listOf(legacy, range), BackupCodec.decode(bytes, null).marks)
        val old = """{"payload":{"books":[{"id":"b","title":"书","author":"作者","chapters":[{"id":"c","title":"章节"}]}],"marks":[{"id":"old","bookId":"b","chapterId":"c","paragraphIndex":0,"fingerprint":"original","color":"blue","createdAt":11}]}}"""
        assertNull(BackupCodec.decode(old.encodeToByteArray(), null).marks.single().selectedText)
    }

    @Test
    fun backupRejectsForgedOrOverlappingRangesAndChecksCodePoints() {
        val saved = file.localBackup { _, _ -> listOf(raw) }
        val limit = "𠀀".repeat(240)
        val unicode = saved.copy(marks = listOf(range.copy(note = limit)))
        assertEquals(unicode, BackupCodec.decode(BackupCodec.encode(unicode, null), null))
        fun reject(vararg marks: ReaderMark) {
            assertThrows(IllegalStateException::class.java) { saved.copy(marks = marks.toList()).validate() }
        }
        reject(range.copy(selectedText = ""))
        reject(range.copy(selectedText = "甲\u0000"))
        reject(range.copy(selectedText = "别的内容"))
        reject(range.copy(fingerprint = "old"))
        reject(range.copy(sourceId = "other"))
        reject(range.copy(note = limit + "x"))
        reject(range, range.copy(id = "second", selectedText = "丙丁"))
        assertThrows(IllegalStateException::class.java) { saved.copy(chapters = emptyMap()).validate() }
        assertEquals(1, range.offset(raw, raw.trim()))
        assertNull(range.offset(raw, "新乙丙丁"))
        assertNull(range.copy(selectedText = "aa", fingerprint = ReaderMark.fingerprint("aaa")).offset("aaa"))
    }
}
