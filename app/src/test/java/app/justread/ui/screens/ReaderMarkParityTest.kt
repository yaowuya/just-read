package app.justread.ui.screens

import app.justread.domain.Book
import app.justread.domain.ChapterMeta
import app.justread.domain.LibraryFile
import app.justread.domain.ReaderMark
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReaderMarkParityTest {
    private val book = Book("b", "书", "作者", chapters = listOf(ChapterMeta("c", "第一章", paragraphCount = 1)))
    private val raw = "这里写着原文"
    private val mark = ReaderMark("m", book.id, null, "c", 0, ReaderMark.fingerprint(raw), "mint", "想法", 11L)

    @Test
    fun nativeRangeResolvesOnlyItsUniqueQuoteAndUsesTheVisibleOffset() = runTest {
        val json = """{"id":"m","bookId":"b","chapterId":"c","paragraphIndex":0,"fingerprint":"${mark.fingerprint}","color":"blue","note":"选区备注","createdAt":1,"selectedText":"原文"}"""
        val selected = kotlinx.serialization.json.Json.decodeFromString(ReaderMark.serializer(), json)
        val file = LibraryFile(books = listOf(book), marks = listOf(selected))
        val row = resolveNoteRecords(file, null) { _, _ -> listOf(raw) }.single()
        assertEquals("原文", row.quote)
        assertEquals(4, row.note.characterOffset)
        assertEquals("【标注】选区备注", row.forExport().body)
        val repeated = "原文和原文"
        val ambiguous = file.copy(marks = listOf(selected.copy(fingerprint = ReaderMark.fingerprint(repeated))))
        assertNull(resolveNoteRecords(ambiguous, null) { _, _ -> listOf(repeated) }.single().chapterIndex)
    }

    @Test
    fun highlightsIgnoreWrongSourcesAndClipToTheVisiblePage() {
        val range = mark.copy(selectedText = "写着原文")
        val unrelated = range.copy(id = "else", sourceId = "other")
        val tints = app.justread.ui.reader.markHighlights(listOf(range, mark, unrelated), book, book.chapters.single(),
            listOf(raw), listOf(raw)).getValue(0)
        assertEquals(2, tints.size)
        assertEquals(0..5, tints.first().range)
        assertEquals(2..5, tints.last().range)
        assertEquals(3..4, tints.last().clip(3, 5))
        assertNull(tints.last().clip(0, 2))
    }

    @Test
    fun verifiedJumpReturnsOriginalPositionAfterTrimmingForBothReaderAndNotes() = runTest {
        val cached = book.copy(chapters = listOf(book.chapters.single().copy(cached = true)))
        val body = "　 🌱这里写着原文"
        val range = mark.copy(fingerprint = ReaderMark.fingerprint(body), selectedText = "原文")
        val file = LibraryFile(books = listOf(cached), marks = listOf(range))
        val target = verifiedMarkJump(file, range, { _, _ -> listOf(body) }) { file }
        assertEquals(body.indexOf("原文"), target?.offset)
    }

    @Test
    fun recheckBeforeJumpRejectsAReplacedMarkOrSourceAndMovedText() = runTest {
        val cached = book.copy(chapters = listOf(book.chapters.single().copy(cached = true)))
        val range = mark.copy(selectedText = "原文")
        val file = LibraryFile(books = listOf(cached), marks = listOf(range))
        suspend fun jump(latest: LibraryFile, text: String = raw) = verifiedMarkJump(file, range, { _, _ -> listOf(text) }) { latest }
        assertEquals(4, jump(file)?.offset)
        assertNull(jump(file.copy(marks = emptyList())))
        assertNull(jump(file.copy(books = listOf(cached.copy(sourceId = "else")))))
        assertNull(jump(file, "原文已经改变"))
    }

    @Test
    fun removedBooksAndChangedSourcesKeepTheNoteWithoutAJumpOrUnrelatedText() = runTest {
        for (books in listOf(emptyList(), listOf(book.copy(sourceId = "other")))) {
            val file = LibraryFile(books = books, marks = listOf(mark))
            val row = resolveNoteRecords(file, null) { _, _ -> error("unrelated chapter read") }.single()
            assertEquals(mark, row.mark)
            assertEquals("想法", row.note.body)
            assertNull(row.chapterIndex)
            assertEquals(-1, row.forExport().chapterIndex)
        }
    }
}
