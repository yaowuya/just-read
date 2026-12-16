package app.justread.ui.screens

import app.justread.data.Candidate
import app.justread.domain.Book
import app.justread.domain.BookSource
import app.justread.domain.ChapterMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 换源面板的纯函数：排序优先级、筛选组合和同条件来源顺序。 */
class ChangeSourceFilterTest {
    private fun candidate(
        sourceName: String,
        words: Int,
        confident: Boolean = false,
        readable: Boolean = true,
        author: String = "作者",
        chapter: String = "第一章 开始",
        latest: String = "第二章 继续",
        chapterCount: Int = 1,
        wordCount: String = "",
    ): CandidateView {
        val source = BookSource(url = "https://$sourceName.test", name = sourceName, rawJson = "{}")
        val book = Book(
            id = "book-$sourceName",
            title = "测试书",
            author = author,
            latestChapter = latest,
            wordCount = wordCount,
            chapters = List(chapterCount) { index ->
                ChapterMeta(id = "$index", title = if (index == 0) chapter else "第 ${index + 1} 章")
            },
            tocCount = chapterCount,
        )
        return CandidateView(
            row = Candidate(source, book, words),
            chapterIndex = 0,
            chapterTitle = chapter,
            confident = confident,
            readable = readable,
        )
    }

    private fun source(
        name: String,
        group: String = "",
        comment: String = "",
        respond: Long = 0,
        order: Int = 0,
    ) = BookSource(
        url = "https://$name.example",
        name = name,
        group = group,
        comment = comment,
        customOrder = order,
        respondTimeMs = respond,
        rawJson = "{}",
    )

    @Test fun defaultScopeIncludesEverySearchableSource() {
        val sources = (0 until 100).map { index ->
            source("s$index", if (index < 5) "网站失效" else "", order = index)
        }.toMutableList()
        sources[80] = sources[80].copy(respondTimeMs = 100)

        val scope = defaultChangeScope(sources)

        assertEquals(sources.size, scope.size)
        assertEquals(sources.mapTo(linkedSetOf()) { it.url }, scope)
    }

    @Test fun defaultScopeStillIncludesAllWhenEverySourceIsMarkedFailed() {
        val sources = (0 until 100).map { index ->
            source("m$index", group = "网站失效", order = index)
        }

        val scope = defaultChangeScope(sources)

        assertEquals(sources.size, scope.size)
        assertEquals(sources.map { it.url }, scope.toList())
    }

    private fun orderOf(vararg views: CandidateView): Map<String, Int> =
        views.mapIndexed { index, view -> view.row.source.url to index }.toMap()

    @Test
    fun matchSortPutsConfidentCandidatesBeforeLargerChapters() {
        val alpha = candidate("Alpha", words = 900)
        val beta = candidate("Beta", words = 80, confident = true)
        val gamma = candidate("Gamma", words = 50, confident = true)
        val ordered = orderedCandidates(
            listOf(alpha, beta, gamma), SourceSort.Match,
            readableOnly = false, confidentOnly = false, scopeUrls = null, needle = "",
            sourceOrder = orderOf(alpha, beta, gamma),
        )
        assertEquals(listOf("Beta", "Gamma", "Alpha"), ordered.map { it.row.source.name })
    }

    @Test
    fun turningOffWordSortingKeepsSourceOrderWithinTheSameMatchTier() {
        val first = candidate("Short", words = 12, confident = true)
        val second = candidate("Long", words = 300, confident = true)
        val ordered = orderedCandidates(
            listOf(first, second), SourceSort.Match,
            readableOnly = false, confidentOnly = false, scopeUrls = null, needle = "",
            sourceOrder = orderOf(first, second), matchWordTiebreak = false,
        )
        assertEquals(listOf(first, second), ordered)
    }

    @Test
    fun wordsSortFallsBackToSourceOrderForTies() {
        val alpha = candidate("Alpha", words = 50)
        val beta = candidate("Beta", words = 50)
        val gamma = candidate("Gamma", words = 90)
        val ordered = orderedCandidates(
            listOf(alpha, beta, gamma), SourceSort.Words,
            readableOnly = false, confidentOnly = false, scopeUrls = null, needle = "",
            sourceOrder = orderOf(alpha, beta, gamma),
        )
        assertEquals(listOf("Gamma", "Alpha", "Beta"), ordered.map { it.row.source.name })
    }

    @Test
    fun nameSortIsCaseInsensitiveAndKeepsSourceOrderForEqualNames() {
        val lower = candidate("alpha", words = 10)
        val beta = candidate("Beta", words = 20)
        val upper = candidate("Alpha", words = 30)
        val ordered = orderedCandidates(
            listOf(lower, beta, upper), SourceSort.Name,
            readableOnly = false, confidentOnly = false, scopeUrls = null, needle = "",
            sourceOrder = orderOf(lower, beta, upper),
        )
        assertEquals(listOf("alpha", "Alpha", "Beta"), ordered.map { it.row.source.name })
    }

    @Test
    fun readableAndConfidentFiltersCombine() {
        val alpha = candidate("Alpha", words = 10, confident = false, readable = true)
        val beta = candidate("Beta", words = 20, confident = true, readable = true)
        val gamma = candidate("Gamma", words = 30, confident = true, readable = false)
        val ordered = orderedCandidates(
            listOf(alpha, beta, gamma), SourceSort.Match,
            readableOnly = true, confidentOnly = true, scopeUrls = null, needle = "",
            sourceOrder = orderOf(alpha, beta, gamma),
        )
        assertEquals(listOf("Beta"), ordered.map { it.row.source.name })
    }

    @Test
    fun scopeLimitsCandidatesAndEmptyScopeHidesAll() {
        val alpha = candidate("Alpha", words = 10)
        val beta = candidate("Beta", words = 20)
        val views = listOf(alpha, beta)
        val order = orderOf(alpha, beta)
        assertEquals(
            listOf("Alpha"),
            orderedCandidates(views, SourceSort.Match, false, false, setOf(alpha.row.source.url), "", order)
                .map { it.row.source.name },
        )
        assertTrue(
            orderedCandidates(views, SourceSort.Match, false, false, emptySet(), "", order).isEmpty(),
        )
    }

    @Test
    fun queryMatchesSourceAndChapterLabels() {
        val alpha = candidate(
            "Alpha", words = 10, author = "鲁迅", chapter = "楔子 开始", latest = "第三章 结束",
        )
        val beta = candidate("Beta", words = 20, author = "老舍", chapter = "第一章 开始", latest = "第二章 继续")
        val views = listOf(alpha, beta)
        val order = orderOf(alpha, beta)
        fun names(query: String) =
            orderedCandidates(views, SourceSort.Match, false, false, null, query, order).map { it.row.source.name }
        assertEquals(listOf("Beta"), names("beta"))
        assertTrue(names("鲁迅").isEmpty())
        assertEquals(listOf("Alpha"), names("楔子"))
        assertEquals(listOf("Alpha"), names("第三章"))
    }

    @Test
    fun candidateRowLabelsShowChapterProgressWordsAndLatest() {
        val view = candidate(
            "Alpha", words = 4990, author = "白刃斩春风", chapter = "第1章 戏鬼神",
            latest = "第271章 皮嫁骨，我孕我（四）", chapterCount = 274,
        )
        assertEquals("章节：第 1/274 章 · 第1章 戏鬼神", candidateChapterLabel(view))
        assertEquals("本章字数：4,990", candidateWordLabel(view))
        assertEquals("最新：第271章 皮嫁骨，我孕我（四）", candidateLatestLabel(view))

        val fallback = candidate("Beta", words = 0, chapterCount = 10, wordCount = "3K")
        assertEquals("全书字数：3K", candidateWordLabel(fallback))
        assertEquals("全书字数：6,359,232", candidateWordLabel(candidate("Gamma", words = 0, wordCount = "6359232")))
        assertEquals("本章字数：暂未获取", candidateWordLabel(candidate("Delta", words = 0, wordCount = "4.0分")))
        assertEquals("本章字数：暂未获取", candidateWordLabel(candidate("Epsilon", words = 0)))
        assertEquals("最新：暂无", candidateLatestLabel(fallback.copy(row = fallback.row.copy(book = fallback.row.book.copy(latestChapter = "")))))
    }

    @Test
    fun matchedChapterMustHaveAnAccessibleBody() {
        val book = Book("book", "测试书", "作者", chapters = listOf(ChapterMeta("one", "第一章")))
        val source = source("example")
        val usable = ChapterMeta("target", "第一章", url = "${source.url}/chapter")
        val otherChapter = ChapterMeta("other", "第二章", url = "${source.url}/other")
        val readable = book.copy(chapters = listOf(usable, otherChapter))
        val variants = listOf(
            readable,
            readable.copy(chapters = listOf(usable.copy(vip = true), otherChapter)),
            readable.copy(chapters = listOf(usable.copy(url = null), otherChapter)),
            readable.copy(metadataOnly = true),
            readable.copy(chapters = emptyList()),
        )

        val views = candidateViews(book, variants.map { Candidate(source, it) })

        assertEquals(listOf(true, false, false, false, false), views.map { it.readable })
        assertEquals(listOf(true, false, false, false, false), views.map { it.confident })
    }

    @Test
    fun resultsPreferVisibleCandidatesAndDistinguishTerminalStates() {
        assertEquals(SourceResultsState.Candidates, sourceResultsState(false, false, true, true, false, true))
        assertEquals(SourceResultsState.Filtered, sourceResultsState(false, false, true, false, true, true))
        assertEquals(SourceResultsState.Loading, sourceResultsState(true, false, false, false, true, false))
        assertEquals(SourceResultsState.Failed, sourceResultsState(false, false, false, false, true, true))
        assertEquals(SourceResultsState.Paused, sourceResultsState(false, true, false, false, true, false))
        assertEquals(SourceResultsState.Empty, sourceResultsState(false, false, false, false, false, false))
    }
}
