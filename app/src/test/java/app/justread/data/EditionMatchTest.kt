package app.justread.data

import app.justread.domain.Book
import app.justread.domain.ChapterMeta
import org.junit.Assert.*
import org.junit.Test

class EditionMatchTest {
    private fun edition(vararg names: String) = Book("novel", "原书", "作者", chapters = names.mapIndexed { i, s -> ChapterMeta("c$i", s) })
    private val original = edition("序言", "第一回：春天", "第二回 夏日").copy(chapterIndex = 1)

    @Test fun matchesLocalNumbersAndUniqueSuffixAndSkipsHeadings() {
        val chapter = edition("第十回 春天")
        assertEquals(1, matchEdition(chapter, edition("序", "第10章 春日")).index)
        assertEquals(1, matchEdition(chapter, edition("序", "第五章 春天")).index)
        val header = edition("第十回 春天", "正文")
        assertEquals(1, matchEdition(chapter, header.copy(chapters = listOf(header.chapters[0].copy(volume = true), header.chapters[1]))).index)
        assertEquals(0, matchEdition(chapter, edition("序", "第五章 春天", "第六章 春天")).index)
    }

    @Test fun alignedChapterWinsOverNumericPosition() {
        val match = matchEdition(original, edition("第一回 春天", "第二回 夏日"))
        assertEquals(0, match.index)
        assertTrue(match.confident)
    }

    @Test fun ambiguousOrChangedTitlesRequireConfirmation() {
        assertFalse(matchEdition(original, edition("第一回 冬天", "尾声")).confident)
        assertFalse(matchEdition(original, edition("缺少序言")).confident)
        assertFalse(matchEdition(original, edition("第一回春天", "第一回春天")).confident)
        assertFalse(matchEdition(original, original.copy(author = "同名异书")).confident)
    }

    @Test fun mismatchesCanBeDeclinedWithoutProceeding() = kotlinx.coroutines.runBlocking {
        val changed = edition("序言", "第一回 冬天")
        assertNull(chooseChapter(original, changed) { from, to, _ ->
            assertEquals("第一回：春天", from)
            assertEquals("第一回 冬天", to)
            false
        })
        assertEquals(1, chooseChapter(original, changed) { _, _, _ -> true })
        assertEquals(1, chooseChapter(original, original) { _, _, _ -> error("same chapter") })
    }

    @Test fun archivedPositionSurvivesPunctuationAndRepeatedParagraphs() {
        val paragraph = "一段，文字。"
        assertEquals(2 to 3, findPassage(listOf("一段,文字。", "另一段", "一段,文字。"), paragraph, 2, 3))
        assertEquals(1 to 0, findPassage(listOf("序", "其他段"), "找不到", 3, 9))
    }
}
