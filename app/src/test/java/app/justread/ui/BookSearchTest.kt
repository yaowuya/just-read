package app.justread.ui

import app.justread.domain.Book
import app.justread.domain.ChapterMeta
import app.justread.domain.LibraryFile
import app.justread.domain.TextRule
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookSearchTest {
    private val book = Book("b", "书", "作者", chapters = listOf(
        ChapterMeta("not-cached", "未下载"), ChapterMeta("local", "已保存", cached = true),
    ))

    @Test fun everyHitUsesDisplayedUtf16OffsetsAndOnlyCachedContent() = runTest {
        val file = LibraryFile(textRules = listOf(TextRule("id", "隐藏", "")))
        val result = searchSavedText(file, book, "雪") { chapter ->
            assertEquals("local", chapter)
            listOf("   藏隐藏雪🌱雪  ")
        }
        assertEquals(listOf(1, 4), result.matches.map { it.offset })
        assertEquals(listOf(1, 1), result.matches.map { it.chapterIndex })
        assertFalse(result.truncated)
    }

    @Test fun capsWorkAndDoesNotSplitSurrogatePairsInContext() = runTest {
        val text = "🌱" + "a".repeat(11) + "b" + "x".repeat(17) + "🌱" + "b".repeat(130)
        val result = searchSavedText(LibraryFile(), book, "b") { listOf(text) }
        assertEquals(100, result.matches.size)
        assertTrue(result.truncated)
        val snippet = result.matches.first().snippet
        assertFalse(snippet.first().isLowSurrogate())
        assertFalse(snippet.last().isHighSurrogate())
        val empty = searchSavedText(LibraryFile(), book, " ") { error("不应打开正文") }
        assertTrue(empty.matches.isEmpty())
    }
}
