package app.justread.reader

import app.justread.domain.Book
import app.justread.domain.ChapterMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalProgressTest {
    private fun local(lengths: List<Int>) = Book(
        id = "local", title = "试读", author = "",
        chapters = List(lengths.size) { ChapterMeta("id-$it", "$it") },
        localChapterLengths = lengths,
    )

    private class CountingLengths(override val size: Int) : AbstractList<Int>() {
        var reads = 0
        override fun get(index: Int): Int {
            reads++
            return index + 1
        }
    }

    @Test fun shelfNeedsAtMostOnePassWithoutCopyingPreviousChapters() {
        val lengths = CountingLengths(10_000)
        val book = local(lengths)
        assertEquals(1f, book.localProgress(9_999, 1f)!!, 0f)
        assertEquals(lengths.size, lengths.reads)
    }

    @Test fun turningPagesAndChangingChaptersNeverRescanTheLengths() {
        val lengths = CountingLengths(10_000)
        val book = local(lengths)
        val index = LocalProgressIndex.from(book)!!
        assertEquals(lengths.size, lengths.reads)
        repeat(500) { turn ->
            val chapter = (turn * 71) % lengths.size
            val expected = (chapter.toLong() * (chapter + 1) / 2 + .5f * (chapter + 1)) / 50_005_000L
            assertEquals(expected, index.progress(chapter, .5f)!!, .000001f)
        }
        assertEquals(lengths.size, lengths.reads)
    }

    @Test fun finishedBooksDoNotBuildAnUnusedIndex() {
        val lengths = CountingLengths(10_000)
        assertNull(LocalProgressIndex.from(local(lengths).copy(finished = true)))
        assertEquals(0, lengths.reads)
    }

    @Test fun indexedAndOneShotProgressAgreeAtCatalogBoundaries() {
        val book = local(listOf(Int.MAX_VALUE, 1, Int.MAX_VALUE))
        val index = LocalProgressIndex.from(book)!!
        for (chapter in -1..3) for (fraction in listOf(-1f, 0f, .35f, 1f, 2f)) {
            assertEquals(book.localProgress(chapter, fraction), index.progress(chapter, fraction))
        }
        assertNull(LocalProgressIndex.from(book.copy(sourceId = "remote")))
        assertNull(LocalProgressIndex.from(book.copy(tocCount = 4)))
        assertNull(LocalProgressIndex.from(book.copy(localChapterLengths = listOf(1))))
        assertNull(LocalProgressIndex.from(local(listOf(1, 0))))
        assertNull(LocalProgressIndex.from(local(emptyList())))
    }

    @Test fun fullTextUsesCharacterWeightsAndClampsFractions() {
        val book = local(listOf(100, 200, 700))
        assertEquals(0f, book.localProgress(0, -1f)!!, 0f)
        assertEquals(.15f, book.localProgress(1, .25f)!!, .00001f)
        assertEquals(1f, book.localProgress(2, 2f)!!, 0f)
        assertEquals(.75f, local(listOf(Int.MAX_VALUE, Int.MAX_VALUE)).localProgress(1, .5f)!!, .00001f)
    }

    @Test fun incompleteOrInvalidCatalogUsesTheReaderFallback() {
        val book = local(listOf(1, 2))
        assertNull(book.localProgress(-1, .2f))
        assertNull(book.localProgress(2, .2f))
        assertNull(book.copy(sourceId = "remote").localProgress(0, .2f))
        assertNull(book.copy(tocCount = 3).localProgress(0, .2f))
        assertNull(book.copy(localChapterLengths = listOf(2)).localProgress(0, .2f))
        assertNull(local(listOf(1, 0)).localProgress(0, .2f))
        assertNull(local(listOf(-1, 1)).localProgress(1, .2f))
    }
}
