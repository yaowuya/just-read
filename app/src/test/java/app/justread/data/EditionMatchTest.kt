package app.justread.data

import app.justread.domain.Book
import app.justread.domain.ChangeSourceSettings
import app.justread.domain.ChapterMeta
import kotlinx.coroutines.runBlocking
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
            assertEquals("第一回：春天（第 2/3 章）", from)
            assertEquals("第一回 冬天（第 2/2 章）", to)
            false
        })
        assertEquals(1, chooseChapter(original, changed) { _, _, _ -> true })
        assertEquals(1, chooseChapter(original, original) { _, _, _ -> error("same chapter") })
    }

    @Test fun comparisonLoadsOnceAndShowsTheClosestMatchingPassage() = runBlocking {
        val candidate = targetEdition()
        val old = "前".repeat(70) + "𠀀风起\n时" + "后".repeat(80)
        val current = original.copy(paragraphIndex = 2, characterOffset = old.indexOf("𠀀") + 1)
        val body = listOf(old, "间隔", old.replace("风起", "风，起"))
        var loads = 0
        val prepared = prepareSourceChapter(current, candidate, confirm = { _, _, _ -> error("unexpected legacy prompt") },
            compare = { index, fetched ->
                assertEquals(1, loads)
                val view = chapterComparison(current, candidate, index, old, fetched, reset = false)
                assertEquals("第一回：春天（第 2/3 章）", view.currentChapter)
                assertEquals("第一回 冬天（第 2/2 章）", view.targetChapter)
                assertEquals(ComparisonPosition.Matched, view.position)
                assertTrue(view.currentExcerpt.orEmpty().contains("𠀀风起 时"))
                assertTrue(view.targetExcerpt.orEmpty().contains("𠀀风，起 时"))
                assertTrue(view.currentExcerpt.orEmpty().length <= 74)
                assertTrue(view.targetExcerpt.orEmpty().length <= 74)
                true
            }, load = { chapter, nextUrl ->
                assertEquals(candidate.chapters[1], chapter)
                assertNull(nextUrl)
                loads++
                body
            })
        assertEquals(1, loads)
        assertEquals(1, prepared?.index)
        assertEquals(body, prepared?.body)
    }

    @Test fun unmatchedPassageShowsTheFallbackParagraphAndCanBeDeclined() = runBlocking {
        val candidate = targetEdition()
        val current = original.copy(paragraphIndex = 3, characterOffset = 7)
        val old = "只在原版里有的段落"
        val prepared = prepareSourceChapter(current, candidate, confirm = { _, _, _ -> error("unexpected legacy prompt") },
            compare = { index, fetched ->
                val view = chapterComparison(current, candidate, index, old, fetched, reset = false)
                assertEquals(ComparisonPosition.Unmatched, view.position)
                assertEquals(old, view.currentExcerpt)
                assertEquals("这里只能按段落回退", view.targetExcerpt)
                false
            }, load = { _, _ -> listOf("开篇", "这里只能按段落回退") })
        assertNull(prepared)
    }

    @Test fun noLocalAnchorAndProgressResetBothPreviewTheTargetChapterOpening() {
        val candidate = targetEdition()
        val current = original.copy(paragraphIndex = 1)
        val body = listOf("开篇正文", "读到这一段")
        val uncached = chapterComparison(current, candidate, 1, null, body, reset = false)
        assertEquals(ComparisonPosition.Unavailable, uncached.position)
        assertNull(uncached.currentExcerpt)
        assertEquals("开篇正文", uncached.targetExcerpt)

        val noProgress = ChangeSourceSettings(migrateReadingProgress = false)
        assertEquals(current, sourceChangeStart(current, "chapter", noProgress))
        assertEquals(0, matchEdition(sourceChangeStart(current, "book", noProgress), candidate).index)
        val reset = chapterComparison(current, candidate, 0, body[1], body, reset = true)
        assertEquals(ComparisonPosition.Reset, reset.position)
        assertEquals("第一回：春天（第 2/3 章）", reset.currentChapter)
        assertEquals("读到这一段", reset.currentExcerpt)
        assertEquals("开篇正文", reset.targetExcerpt)
    }

    @Test fun unreadableTargetsAreRejectedBeforePromptsOrFetch() = runBlocking {
        val candidate = targetEdition()
        val chapter = candidate.chapters.last()
        val invalid = listOf(candidate.copy(metadataOnly = true)) + listOf(
            chapter.copy(url = null), chapter.copy(url = " "), chapter.copy(volume = true), chapter.copy(vip = true),
        ).map { candidate.copy(chapters = listOf(it)) }
        for (book in invalid) {
            val failure = runCatching {
                prepareSourceChapter(original, book, confirm = { _, _, _ -> throw AssertionError("legacy prompt") },
                    compare = { _, _ -> throw AssertionError("comparison prompt") },
                    load = { _, _ -> throw AssertionError("network request") })
            }.exceptionOrNull()
            assertTrue("Expected unreadable target, got $failure", failure is IllegalStateException)
        }
    }

    @Test fun callersWithoutComparisonStillConfirmBeforeLoadingAnUncertainChapter() = runBlocking {
        val candidate = targetEdition()
        var asked = false
        assertNull(prepareSourceChapter(original, candidate, confirm = { _, _, _ -> asked = true; false },
            load = { _, _ -> error("loaded before consent") }))
        assertTrue(asked)
    }

    @Test fun confidentMatchLoadsWithoutEitherPrompt() = runBlocking {
        val candidate = targetEdition("序言", "第一回春天", "第二回 夏日")
        val prepared = prepareSourceChapter(original, candidate, confirm = { _, _, _ -> error("legacy prompt") },
            compare = { _, _ -> error("comparison prompt") }, load = { chapter, nextUrl ->
                assertEquals(candidate.chapters[1], chapter)
                assertEquals(candidate.chapters[2].url, nextUrl)
                listOf("目标正文")
            })
        assertEquals(1, prepared?.index)
        assertEquals(listOf("目标正文"), prepared?.body)
    }

    private fun targetEdition(vararg names: String): Book =
        edition(*(names.takeIf { it.isNotEmpty() } ?: arrayOf("序言", "第一回 冬天"))).let { book ->
            book.copy(chapters = book.chapters.map { it.copy(url = "https://example.test/${it.id}") })
        }

    @Test fun archivedPositionSurvivesPunctuationAndRepeatedParagraphs() {
        val paragraph = "一段，文字。"
        assertEquals(2 to 3, findPassage(listOf("一段,文字。", "另一段", "一段,文字。"), paragraph, 2, 3))
        assertEquals(1 to 0, findPassage(listOf("序", "其他段"), "找不到", 3, 9))
    }
}
