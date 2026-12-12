package app.justread.reader

import app.justread.domain.Book
import app.justread.domain.ChapterMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PaginatorTest {
    /** Height model: every [charsPerLine] characters (indent included) is one line. */
    private fun lines(charsPerLine: Int): (String) -> Int = { text ->
        (text.length + charsPerLine - 1) / charsPerLine
    }

    private fun book(chapters: Int, cached: Int = chapters): Book = Book(
        id = "b",
        title = "测试",
        author = "佚名",
        chapters = List(chapters) { ChapterMeta("c$it", "第 ${it + 1} 章", cached = it < cached) },
    )

    @Test fun schemeBIndentsOpeningProseButNeverContinuationSlices() {
        val body = listOf("词以境界为最上。有境界则自成高格。")
        val pages = paginate(body, 1, 0, indentOpening = true) { text, indent ->
            (text.length + (if (indent) 2 else 0) + 7) / 8
        }
        assertTrue(pages.first().first().indent)
        assertEquals("词以境界为最", pages.first().first().text)
        assertTrue(pages.drop(1).flatten().none { it.indent })
        assertTrue(scrollSlices(body, indentOpening = true).first().indent)
        assertEquals(body.first(), pages.flatten().joinToString("") { it.text })
    }

    @Test fun indentDoesNotChangeTheTextPassedToNativeLayout() {
        val body = "Curiouser and curiouser! 词以境界为最上。"
        val pages = paginate(listOf(body), 1, 0, indentOpening = true) { text, indent ->
            assertTrue("Layout must receive a source slice", text in body)
            assertEquals(body.startsWith(text), indent)
            (text.length + (if (indent) 2 else 0) + 15) / 16
        }
        assertTrue(pages.first().first().indent)
        assertEquals(body, pages.flatten().joinToString("") { it.text })
    }

    @Test
    fun pagesKeepParagraphAnchorsAndOffsets() {
        val paragraphs = listOf("一二三四五", "六七八")
        val pages = paginate(paragraphs, pageHeight = 2, gap = 0, measure = lines(2))

        assertEquals(0, pages[0].first().paragraphIndex)
        assertEquals("一二三四五", pages.flatten().filter { it.paragraphIndex == 0 }.joinToString("") { it.text })
        assertEquals("六七八", pages.flatten().filter { it.paragraphIndex == 1 }.joinToString("") { it.text })

        val second = pages.flatten().filter { it.paragraphIndex == 1 }
        assertEquals(listOf(0, 2), second.map { it.start })
        assertEquals(listOf(2, 3), second.map { it.end })
        assertTrue(second.first().indent)
        assertFalse(second.last().indent)

        assertEquals(0, pageOfAnchor(pages, 0, 0))
        assertEquals(0, pageOfAnchor(pages, 0, 3))
        assertEquals(1, pageOfAnchor(pages, 0, 4))
        assertEquals(1, pageOfAnchor(pages, 0, 5))
        assertEquals(2, pageOfAnchor(pages, 1, 0))
        assertEquals(3, pageOfAnchor(pages, 1, 2))
        assertEquals(Anchor(1, 0), anchorOfPage(pages, 2))
        assertEquals(Anchor(1, 3), endAnchorOfPage(pages, 3))
    }

    @Test
    fun longParagraphIsSplitWithoutLosingText() {
        val text = (0 until 1000).joinToString("") { "字" }
        val pages = paginate(listOf(text), pageHeight = 5, gap = 0, measure = lines(10))

        assertEquals(20, pages.size)
        var expectedStart = 0
        pages.flatten().forEach { slice ->
            assertEquals(expectedStart, slice.start)
            assertEquals(text.substring(slice.start, slice.end), slice.text)
            expectedStart = slice.end
        }
        assertEquals(text.length, expectedStart)
        assertEquals(19, pageOfAnchor(pages, 0, 999))
        assertEquals(19, pageOfAnchor(pages, 0, 1000))
    }

    @Test
    fun pageCutsMoveAnEnglishWordAsAUnitWhenThereIsRoom() {
        val text = "This was a conversation about books."
        val pages = paginate(listOf(text), 1, 0, lines(16))
        assertEquals("This was a ", pageText(pages, 0))
        assertTrue(pageText(pages, 1).startsWith("conversation"))
        assertEquals(text, pages.flatten().joinToString("") { it.text })
        val long = "A".repeat(300)
        assertEquals(long, paginate(listOf(long), 1, 0, lines(6)).flatten().joinToString("") { it.text })
    }

    @Test
    fun stationaryLongPressSelectsAWholeWordOrCharacterInTheCorrectSlice() {
        val slice = PageSlice(3, "甲 Alice𠀀", false, 41, 50)
        val slices = listOf(slice)
        fun selected(at: Int) = PageSelection(2, 0, at, 0, at).withDefaultRange(slices).quote(slices)
        assertEquals("甲", selected(41))
        assertEquals("Alice", selected(45))
        assertEquals("𠀀", selected(49))
        assertEquals("𠀀", selected(50))
        val dragged = PageSelection(2, 0, 41, 0, 44)
        assertEquals(dragged, dragged.withDefaultRange(slices))
    }

    @Test
    fun newDraftBelongsToItsEditionWhileEditingFollowsTheNote() {
        val first = book(1).copy(archiveKey = "primary", chapters = listOf(ChapterMeta("b-0", "第一章")))
        val second = first.copy(archiveKey = "other", chapters = listOf(ChapterMeta("b@other-0", "第一章")))
        assertEquals(draftKey(null, "b", null, 0, 0, 0), first.draftKeyFor(null, 0, 0, 0))
        assertFalse(first.draftKeyFor(null, 0, 0, 0) == second.draftKeyFor(null, 0, 0, 0))
        assertEquals("edit|n", second.draftKeyFor("n", 0, 0, 0))
    }

    @Test
    fun pageCutsRespectClosingAndOpeningMarks() {
        val closing = "甲".repeat(10) + "。" + "乙".repeat(10)
        val closingPages = paginate(listOf(closing), pageHeight = 1, gap = 0, measure = lines(10))
        assertEquals("甲".repeat(9), closingPages[0].single().text)
        assertTrue(closingPages.flatten().none { it.text.startsWith("。") })

        val opening = "甲".repeat(9) + "（" + "乙".repeat(10)
        val openingPages = paginate(listOf(opening), pageHeight = 1, gap = 0, measure = lines(10))
        assertEquals("甲".repeat(9), openingPages[0].single().text)
        assertTrue(openingPages[1].single().text.startsWith("（"))

        assertEquals(closing, closingPages.flatten().joinToString("") { it.text })
        assertEquals(opening, openingPages.flatten().joinToString("") { it.text })
    }

    @Test
    fun pageCutsNeverSplitASurrogatePair() {
        val text = "甲".repeat(9) + "𠀀" + "乙".repeat(5)
        val pages = paginate(listOf(text), pageHeight = 1, gap = 0, measure = lines(10))
        pages.flatten().forEach { slice ->
            assertFalse(Character.isLowSurrogate(slice.text.first()))
            assertFalse(Character.isHighSurrogate(slice.text.last()))
        }
        assertEquals(text, pages.flatten().joinToString("") { it.text })
    }

    @Test
    fun anOversizedCharacterStillMakesProgress() {
        val pages = paginate(listOf("甲乙丙"), pageHeight = 2, gap = 0) { 5 }
        assertEquals(3, pages.size)
        assertEquals(listOf("甲", "乙", "丙"), pages.map { it.single().text })
    }

    @Test
    fun paragraphGapOnlyAppliesInsideAPage() {
        val paragraphs = listOf("甲".repeat(10), "乙".repeat(10))
        val measure = lines(10)
        val tight = paginate(paragraphs, pageHeight = 3, gap = 1, measure = measure)
        // Page one: the first paragraph, the gap, then as much of the second as fits.
        assertEquals(2, tight.size)
        assertEquals(listOf(0, 1), tight[0].map { it.paragraphIndex })
        assertEquals(listOf(0, 0), tight[0].map { it.start })
        assertEquals(listOf(8), tight[1].map { it.start })
        assertEquals(listOf(10), tight[1].map { it.end })

        val roomy = paginate(paragraphs, pageHeight = 4, gap = 1, measure = measure)
        assertEquals(1, roomy.size)
        assertEquals(listOf(0, 1), roomy.single().map { it.paragraphIndex })
    }

    @Test
    fun skippedParagraphsFallBackToThePrecedingPage() {
        val pages = paginate(listOf("甲乙", "", "丙丁"), pageHeight = 1, gap = 0, measure = lines(2))
        assertEquals(3, pages.size)
        assertEquals(listOf(0, 2, 2), pages.flatten().map { it.paragraphIndex })
        assertEquals(0, pageOfParagraph(pages, 1))
        assertEquals(1, pageOfParagraph(pages, 2))
        assertEquals(0, pageOfAnchor(pages, 1, 0))
    }

    @Test
    fun progressUsesTheDirectoryBaselineNotTheCacheCount() {
        val body = listOf("甲".repeat(100), "乙".repeat(100))
        val local = book(chapters = 10, cached = 3)

        val start = readingProgress(local, 0, 0, 0, body)
        assertEquals(0f, start.percent, 0.01f)
        assertEquals(10, start.totalChapters)
        assertFalse(start.estimated)

        val middle = readingProgress(local, 1, 1, 50, body)
        assertEquals(17.5f, middle.percent, 0.01f)
        assertEquals(0.75f, middle.fraction, 0.001f)

        val estimated = readingProgress(local, 1, 1, 50, body, tocCount = 100)
        assertEquals(1.75f, estimated.percent, 0.01f)
        assertEquals(100, estimated.totalChapters)
        assertTrue(estimated.estimated)

        val nearEnd = readingProgress(local, 9, 0, 0, body)
        assertEquals(90f, nearEnd.percent, 0.01f)

        val atEnd = readingProgress(local, 9, 1, 100, body)
        assertEquals(100f, atEnd.percent, 0.01f)
        assertTrue(atChapterEnd(body, Anchor(1, 100)))

        val finished = readingProgress(local.copy(finished = true), 2, 0, 0, body)
        assertEquals(100f, finished.percent, 0.01f)
    }

    @Test
    fun progressNeverClaimsTheEndEarly() {
        val body = listOf("甲".repeat(100))
        val single = book(chapters = 1)
        val almost = readingProgress(single, 0, 0, 99, body)
        assertEquals(99f, almost.percent, 0.01f)
        assertEquals(100f, readingProgress(single, 0, 0, 100, body).percent, 0.01f)
        assertEquals(0, readingProgress(book(chapters = 0), 0, 0, 0, emptyList()).totalChapters)
    }

    @Test
    fun quotesDraftKeysAndSelectionsStayAnchored() {
        val body = listOf("  第一段文字  ", "第二段")
        assertEquals("第一段文字", quoteAt(body, Anchor(0, 0), 80))
        assertEquals("二段", quoteAt(body, Anchor(1, 1), 80))
        assertEquals("", quoteAt(body, Anchor(5, 0), 80))
        assertEquals(Anchor(1, 3), Anchor(1, 9).clamped(body))
        assertEquals(Anchor(0, 0), Anchor(7, 3).clamped(emptyList()))

        val fresh = draftKey(null, "b1", "https://s", 2, 5, 40)
        assertEquals(fresh, draftKey(null, "b1", "https://s", 2, 5, 40))
        assertFalse(fresh == draftKey(null, "b1", "https://s", 2, 5, 41))
        assertEquals("edit|n1", draftKey("n1", "b1", null, 2, 5, 40))

        val slices = listOf(PageSlice(0, "甲乙丙丁", false, 0, 4), PageSlice(0, "戊己庚", false, 4, 7))
        val selection = PageSelection(0, 0, 2, 1, 6)
        assertEquals("丙丁戊己", selection.quote(slices))
        assertFalse(selection.empty)
        assertTrue(PageSelection(0, 1, 2, 1, 2).empty)
        assertEquals("", PageSelection(0, 1, 2, 1, 2).quote(slices))
    }
}
