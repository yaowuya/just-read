package app.justread.reader

import app.justread.data.withSavedPosition
import app.justread.domain.Book
import app.justread.domain.ChapterMeta
import app.justread.domain.LibraryFile
import app.justread.domain.Note
import app.justread.domain.ReaderMark
import app.justread.domain.TextRule
import app.justread.domain.markDisplay
import app.justread.domain.readerParagraph
import app.justread.ui.searchSavedText
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 查找和排版以显示正文定位，重开和重排以原文 UTF-16 锚点定位。 */
class ReaderAnchorTest {
    private val book = Book("b", "书", "作者", chapters = listOf(ChapterMeta("c", "一", cached = true)))

    @Test fun trimDeletionAndShorteningKeepTheSecondHitAndSurrogateBoundaries() {
        val raw = "　 雪\uD83C\uDF31广告广告甲乙雪  "
        val file = LibraryFile(textRules = listOf(TextRule("a", "广告"), TextRule("b", "甲乙", "甲")))
        val chapter = ChapterText(listOf("", raw)) { file.readerParagraph(book, it) }
        assertEquals("雪\uD83C\uDF31甲雪", chapter.paragraphs[1])
        assertEquals(Anchor(1, 2), chapter.positionAt(Anchor(1)).source)
        assertEquals(Anchor(1, 3), chapter.positionAt(Anchor(1, 2)).source)
        assertEquals(Anchor(1, 1), chapter.toDisplay(Anchor(1, 4)))
        assertEquals(Anchor(1, 9), chapter.positionAt(Anchor(1, 3)).source)
        assertEquals(Anchor(1, 3), chapter.toDisplay(Anchor(1, 7)))
        val position = ChapterJump(0, Anchor(1, 4), query = "雪").resolve(chapter)
        assertEquals(Anchor(1, 11), position.source)
        assertEquals(Anchor(1, 4), chapter.toDisplay(position.source))
        assertEquals(Anchor(1, 5), chapter.toDisplay(Anchor(1, raw.length)))
        val original = file.copy(settings = file.settings.copy(cleanText = false))
        val plain = ChapterText(chapter.raw) { original.readerParagraph(book, it) }
        assertEquals(Anchor(1, 11), position.displayedIn(plain))
        assertEquals(Anchor(1, 7), ChapterJump(0, Anchor(1, 7)).resolve(chapter).displayedIn(plain))
    }

    @Test fun regexFirstOnlyAndBookRulesShareSearchTextAndRollBackTogether() {
        val raw = " 首甲12甲34雪 "
        val file = LibraryFile(textRules = listOf(
            TextRule("book", "段", "章后", bookId = book.id),
            TextRule("global", "甲(\\d+)", "第\$1段", isRegex = true, firstOnly = true),
        ))
        val chapter = ChapterText(listOf(raw)) { file.readerParagraph(book, it) }
        assertEquals("首第12章后甲34雪", chapter.paragraphs.single())
        assertEquals(file.markDisplay(book, raw), chapter.paragraphs.single())
        assertEquals(Anchor(0, 8), chapter.positionAt(Anchor(0, 9)).source)
        assertEquals(Anchor(0, 9), chapter.toDisplay(Anchor(0, 8)))
        val rejected = file.copy(textRules = file.textRules + TextRule("empty", "(?=雪)", "字", isRegex = true))
        val fallback = ChapterText(listOf(raw)) { rejected.readerParagraph(book, it) }
        assertEquals("首甲12甲34雪", fallback.paragraphs.single())
        assertEquals(Anchor(0, 8), fallback.positionAt(Anchor(0, 7)).source)
    }

    @Test fun retainedSuffixUsesTheOriginalCharacterEvenInsideAReplacement() {
        val raw = "雪广告雪甲雪"
        val file = LibraryFile(textRules = listOf(
            TextRule("delete", "广告(雪)", "\$1", isRegex = true),
            TextRule("extend", "甲雪", "甲乙丙雪"),
        ))
        val chapter = ChapterText(listOf(raw)) { file.readerParagraph(book, it) }
        assertEquals("雪雪甲乙丙雪", chapter.paragraphs.single())
        assertEquals(Anchor(0, 3), chapter.toSource(Anchor(0, 1)))
        assertEquals(Anchor(0, 5), chapter.toDisplay(Anchor(0, 5)))
        assertEquals(Anchor(0, 5), chapter.toSource(Anchor(0, 5)))
    }

    @Test fun generatedHitsStayDistinctOnScreenButShareTheirSourceCharacter() {
        val file = LibraryFile(textRules = listOf(TextRule("r", "甲", "雪雪")))
        val chapter = ChapterText(listOf("甲乙")) { file.readerParagraph(book, it) }
        val landing = ChapterJump(0, Anchor(0, 1), query = "雪").prepareLanding(chapter) { emptyList() }
        assertEquals(Anchor(0, 1), landing.anchor)
        assertEquals(Anchor(), landing.position.source)
        assertEquals(Anchor(0, 2), chapter.toDisplay(Anchor(0, 1)))
    }

    @Test fun noteSelectionAndBookmarkUseRawOffsetsAndVisiblePageBoundaries() {
        val raw = "  甲甲甲雪尾"
        val file = LibraryFile(textRules = listOf(TextRule("r", "甲", "甲乙")))
        val chapter = ChapterText(listOf(raw)) { file.readerParagraph(book, it) }
        val pages = paginate(chapter.paragraphs, 6, 0) { it.length }
        val at = anchorOfPage(pages, 1)
        val selected = chapter.positionAt(at)
        val note = Note("n", book.id, 0, 0, quoteAt(chapter.paragraphs, at), createdAt = 1, characterOffset = selected.source.offset)
        assertEquals("雪尾", note.quote)
        assertEquals(5, note.characterOffset)
        val source = Anchor(note.paragraphIndex, note.characterOffset)
        assertFalse(chapter.onPage(source, pages.first()))
        assertTrue(chapter.onPage(source, pages.last()))
        assertEquals(at, ChapterJump(0, source).resolve(chapter).displayedIn(chapter))
        val mark = ReaderMark("m", book.id, null, "c", 0, ReaderMark.fingerprint(raw), "mint", createdAt = 1, selectedText = "雪")
        assertNull(mark.offset(raw, chapter.paragraphs.single()))
        assertEquals(3, mark.offset(raw, raw.trim()))
    }

    @Test fun scrollingAndTrimOnlyReflowKeepTheSameSupplementaryCharacter() {
        val body = listOf("  " + "甲".repeat(512) + "\uD83C\uDF31雪  ")
        val file = LibraryFile(textRules = listOf(TextRule("r", "甲", "甲乙")))
        val chapter = ChapterText(body) { file.readerParagraph(book, it) }
        val slice = scrollSlices(chapter.paragraphs)[1]
        val position = chapter.positionAt(Anchor(slice.paragraphIndex, slice.start))
        assertEquals(Anchor(0, 514), position.source)
        assertEquals(Anchor(0, 514), chapter.toSource(Anchor(0, 1025)))
        val trimmed = ChapterText(body) { LibraryFile().readerParagraph(book, it) }
        assertEquals(Anchor(0, 512), position.displayedIn(trimmed))
        assertEquals(Anchor(0, 514), trimmed.toSource(Anchor(0, 512)))
    }

    @Test fun bookmarkAndSelectionQuotesCannotEndWithHalfASurrogatePair() {
        val text = "甲".repeat(79) + "\uD83C\uDF31" + "乙".repeat(158) + "\uD83C\uDF31"
        assertEquals("甲".repeat(79), quoteAt(listOf(text), Anchor(), 80).asNoteQuote())
        assertEquals(239, text.asNoteQuote().length)
    }

    @Test fun secondHitSurvivesSavingAndReopeningWithDifferentPageSizes() = runTest {
        val body = listOf("雪" + "甲".repeat(500) + "雪")
        val file = LibraryFile(textRules = listOf(TextRule("r", "甲", "甲乙")))
        val hit = searchSavedText(file, book, "雪") { body }.matches[1]
        assertEquals(1001, hit.offset)
        val chapter = ChapterText(body) { file.readerParagraph(book, it) }
        val jump = ChapterJump(hit.chapterIndex, Anchor(hit.paragraphIndex, hit.offset), query = "雪")
        val position = jump.resolve(chapter)
        assertEquals(Anchor(0, 1001), position.displayedIn(chapter))
        val saved = book.withSavedPosition(0, position.source.paragraph, position.source.offset, body, 1L)
        assertEquals(501, saved.characterOffset)

        val reopened = ChapterText(body) { file.readerParagraph(saved, it) }
        val resume = ChapterJump(0, Anchor(saved.paragraphIndex, saved.characterOffset)).resolve(reopened)
        assertEquals(Anchor(0, 1001), resume.displayedIn(reopened))
        for (height in listOf(100, 200)) {
            val pages = paginate(reopened.paragraphs, height, 0) { it.length }
            assertEquals(pages.lastIndex, pageOfAnchor(pages, resume.displayedIn(reopened)))
        }
    }
}
