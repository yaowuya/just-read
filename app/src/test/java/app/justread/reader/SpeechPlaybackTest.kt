package app.justread.reader

import app.justread.domain.Book
import app.justread.domain.ChapterMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** 段落和自动续读只移动听书位置，返回正文时只认手动选择。 */
class SpeechPlaybackTest {
    private val chapters = listOf(
        ChapterMeta("a", "第一章", cached = true),
        ChapterMeta("v", "卷二", volume = true),
        ChapterMeta("b", "第二章", cached = true, vip = true, paid = true),
        ChapterMeta("c", "第三章", cached = true),
        ChapterMeta("d", "第四章", cached = true),
    )
    private val book = Book("id", "书", "作者", chapters = chapters)

    @Test fun interruptedAutomaticLoadResumesAtTheNextChapterWithoutDoubleCounting() {
        val waiting = requireNotNull(SpeechQueue(0, remaining = 2).completed())
        val next = requireNotNull(waiting.startingBody(book, book, resumeNext = true))
        assertEquals(2, next.index)
        assertEquals(1, next.remaining)
        assertNull(next.completed())
        assertNull(waiting.startingBody(book, book.copy(chapters = chapters.take(2)), resumeNext = true))
    }

    @Test fun startingFromVolumeDoesNotUseUpTheFirstRealChapter() {
        val start = SpeechQueue(1, remaining = 2)
        val next = requireNotNull(start.startingBody(book, book))
        assertEquals(2, next.index)
        assertEquals(2, next.remaining)
        assertNull(next.destination)
        assertNull(start.startingBody(book, book.copy(chapters = chapters.take(2))))
        assertEquals(next, next.startingBody(book, book))
    }

    @Test fun completedChapterCountsEvenIfFollowingBodyIsMissingOrInterrupted() {
        val queue = SpeechQueue(0, remaining = 2)
        val after = requireNotNull(queue.completed())
        val gap = book.copy(chapters = chapters.map { it.copy(cached = false) })
        assertNull(after.nextCached(book, gap))
        assertEquals(0, after.index)
        assertEquals(1, after.remaining)
        assertNull(after.select(3).completed())
    }

    @Test fun chapterLimitIncludesCurrentChapterAndIgnoresVolumeHeadings() {
        val initial = SpeechQueue(0)
        assertNull(initial.completed())
        val after = requireNotNull(initial.copy(remaining = 2).completed())
        val second = requireNotNull(after.nextCached(book, book))
        assertEquals(2, second.index)
        assertEquals(1, second.remaining)
        assertNull(second.completed())
        assertNull(second.destination)
    }

    @Test fun continuationStopsAtFirstGapIncludingChangedLocksOrSources() {
        val queue = SpeechQueue(0, remaining = null)
        fun changed(at: Int, chapter: ChapterMeta) = book.copy(chapters = chapters.toMutableList().apply { set(at, chapter) })
        assertNull(queue.nextCached(book, changed(2, chapters[2].copy(cached = false))))
        assertNull(queue.nextCached(book, changed(2, chapters[2].copy(paid = false))))
        assertNull(queue.nextCached(book, changed(1, chapters[1].copy(vip = true))))
        assertNull(queue.nextCached(book, changed(0, chapters[0].copy(vip = true))))
        assertNull(queue.nextCached(book, changed(2, chapters[2].copy(sourceId = "other"))))
        assertNull(queue.nextCached(book, changed(2, chapters[2].copy(volume = true))))
        assertNull(queue.nextCached(book, book.copy(sourceId = "changed")))
        assertNull(queue.nextCached(book, book.copy(chapters = chapters.take(1))))
        assertNull(queue.nextCached(book, null))
    }

    @Test fun continuousPlaybackUsesFreshCacheAndStopsAtEndOfBook() {
        val earlier = book.copy(chapters = chapters.map { it.copy(cached = false) })
        var queue = SpeechQueue(0, remaining = null)
        for (expected in listOf(2, 3, 4)) {
            val after = requireNotNull(queue.completed())
            queue = requireNotNull(after.nextCached(earlier, book))
            assertEquals(expected, queue.index)
            assertNull(queue.remaining)
            assertNull(queue.destination)
        }
        assertNull(queue.nextCached(earlier, book))
    }

    @Test fun returningToTextUsesOnlyTheLastSuccessfulManualSelection() {
        val initial = SpeechQueue(0, remaining = 3)
        val selected = initial.select(2)
        assertEquals(3, selected.remaining)
        assertEquals(2, selected.destination)
        val after = requireNotNull(selected.completed())
        val afterPlayback = requireNotNull(after.nextCached(book, book))
        assertEquals(3, afterPlayback.index)
        assertEquals(2, afterPlayback.destination)
        assertNull(afterPlayback.select(0).destination)
        assertEquals(0, afterPlayback.select(0, fromDirectory = true).destination)
    }

    @Test fun enginesWithoutRangeCallbacksStillTrackParagraphBoundaries() {
        val speech = SpeechCursor(listOf("甲\n乙", "丙", "丁"))
        val first = requireNotNull(speech.startParagraph())
        assertEquals("甲\n乙\n", first.text)
        speech.complete(first.id)
        assertEquals(0, speech.adjacentParagraph(forward = false))
        assertEquals(6, speech.adjacentParagraph(forward = true))
        val second = requireNotNull(speech.startParagraph())
        assertEquals("丙\n", second.text)
        speech.pause()
        assertFalse(speech.complete(second.id))
        assertEquals(4, speech.position)
        speech.seek(speech.text.length)
        assertNull(speech.startParagraph())
        assertNull(speech.adjacentParagraph(forward = true))
        assertEquals(6, speech.adjacentParagraph(forward = false))
    }

    @Test fun emptyTextAndOnlyBlankParagraphsHaveNoNavigation() {
        for (paragraphs in listOf(emptyList(), listOf(" ", "", "　"))) {
            val speech = SpeechCursor(paragraphs)
            assertNull(speech.adjacentParagraph(forward = false))
            assertNull(speech.adjacentParagraph(forward = true))
        }
    }

    @Test fun paragraphButtonsSkipBlankParagraphsAndPreserveUtf16Boundaries() {
        val speech = SpeechCursor(listOf("甲𠀀", "　", "乙丙", "", "丁"), Anchor(2, 1))
        val old = requireNotNull(speech.start())
        assertEquals(0, speech.adjacentParagraph(forward = false))
        assertEquals(10, speech.adjacentParagraph(forward = true))
        speech.seek(requireNotNull(speech.adjacentParagraph(forward = true)))
        assertFalse(speech.complete(old.id))
        assertEquals("丁", speech.start()?.text)
        assertNull(speech.adjacentParagraph(forward = true))
        assertEquals(6, speech.adjacentParagraph(forward = false))
        speech.seek(0)
        assertNull(speech.adjacentParagraph(forward = false))
        assertEquals(6, speech.adjacentParagraph(forward = true))
    }
}
