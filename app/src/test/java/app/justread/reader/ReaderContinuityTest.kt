package app.justread.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderContinuityTest {
    @Test
    fun measuringLongParagraphsDoesNotRepeatedlyLayOutTheRestOfTheChapter() {
        val body = "甲".repeat(100_000)
        var longestProbe = 0
        val pages = paginate(listOf(body), 200, 0) { probe ->
            longestProbe = maxOf(longestProbe, probe.length)
            probe.length
        }
        assertEquals(500, pages.size)
        assertTrue("A 200-character page probed $longestProbe characters", longestProbe <= 512)
        assertEquals(body, pages.joinToString("") { it.single().text })
    }

    @Test
    fun oversizedSupplementaryCharactersStayIntactEvenOnTinyPages() {
        val pages = paginate(listOf("𠀀甲𠀁"), 1, 0) { it.length }
        assertEquals(listOf("𠀀", "甲", "𠀁"), pages.map { it.single().text })
        assertEquals(Anchor(0, 2), anchorOfPage(pages, 1))
    }

    @Test
    fun retryResolvesTheSameSearchHitOrPreviousChapterEndAgainstTheLoadedText() {
        val text = listOf("开头", "  甲𠀀乙丙  ")
        val search = ChapterJump(2, Anchor(1), query = "乙")
        assertEquals(Anchor(1, 3), search.resolve(text) { it.trim() })
        assertEquals(Anchor(1, 5), ChapterJump(0, Anchor(), toEnd = true).resolve(text) { it.trim() })
        assertEquals(Anchor(1, 1), ChapterJump(1, Anchor(1, 2)).resolve(text) { it.trim() })
    }

    @Test
    fun previousChapterLandsOnTheLastPageOfItsPreparedText() {
        val landing = ChapterJump(1, Anchor(), toEnd = true).prepareLanding(
            listOf("开头", "末尾"),
            display = { if (it == "末尾") "𠀀甲乙丙丁戊" else it },
            measure = { paragraphs -> paginate(paragraphs, 4, 0) { it.length } },
        )

        assertEquals(listOf("开头", "𠀀甲乙丙丁戊"), landing.paragraphs)
        assertEquals(Anchor(1, 7), landing.anchor)
        assertTrue(landing.pages.size > 1)
        assertEquals(landing.pages.lastIndex, pageOfAnchor(landing.pages, landing.anchor))
    }

    @Test
    fun scrollingChapterResolvesTheSearchInThePreparedTextWithoutPages() {
        val landing = ChapterJump(2, Anchor(1), query = "乙").prepareLanding(
            listOf("第一段", " 甲𠀀乙丙 "), display = { it.trim() }, measure = { emptyList() },
        )

        assertEquals(Anchor(1, 3), landing.anchor)
        assertEquals("甲𠀀乙丙", landing.paragraphs[1])
        assertTrue(landing.pages.isEmpty())
    }

    @Test
    fun layoutOnlySpacesNewParagraphsInsideThePage() {
        assertEquals(0, paragraphGap(0, 0, 22))
        assertEquals(22, paragraphGap(1, 0, 22))
        assertEquals(0, paragraphGap(1, 14, 22))
    }

    @Test
    fun scrollSlicesKeepOriginalOffsetsWithoutAddingIndentToContinuations() {
        val long = "乙".repeat(1023) + "𠀀" + "丙".repeat(4000)
        val body = listOf("甲", "", long)
        val slices = scrollSlices(body)
        assertEquals(long, slices.drop(1).joinToString("") { it.text })
        assertEquals(1, slices.count { it.indent })
        assertEquals(Anchor(2, 1023), Anchor(2, 1024).clamped(body))
        for ((i, slice) in slices.withIndex()) {
            assertTrue(slice.length <= 1024 && !slice.text.first().isLowSurrogate())
            assertEquals(i, itemOfAnchor(slices.size, Anchor(slice.paragraphIndex, slice.start)) { slices[it] })
        }
    }

    @Test
    fun progressUsesCharacterOffsetsAndTheFullDirectoryEvenWhenMostChaptersAreMissing() {
        val offsets = ChapterOffsets(listOf("甲".repeat(100), "", "乙".repeat(100)))
        assertEquals(18, offsets.percent(1, 10, Anchor(2, 50), false))
        assertEquals(2, offsets.percent(1, 100, Anchor(2, 50), false))
        assertEquals(99, offsets.percent(9, 10, Anchor(2, 99), false))
        assertEquals(100, offsets.percent(9, 10, Anchor(2, 100), false))
        assertEquals(100, offsets.percent(0, 100, Anchor(), true))
    }

    @Test
    fun aJumpToTheNextSliceOrAnEmptyParagraphKeepsTheIntendedPage() {
        val pages = paginate(listOf("甲".repeat(10_000), "", "乙丙"), 10, 0) { it.length }
        for (page in pages.indices) assertEquals(page, pageOfAnchor(pages, anchorOfPage(pages, page)))
        assertEquals(999, pageOfAnchor(pages, 0, 10_000))
        assertEquals(999, pageOfAnchor(pages, 1, 0))
        assertEquals(1_000, pageOfParagraph(pages, 2))
    }
}
