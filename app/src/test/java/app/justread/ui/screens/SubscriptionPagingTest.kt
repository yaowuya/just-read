package app.justread.ui.screens

import app.justread.domain.RssSource
import app.justread.rss.RssFeedParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class SubscriptionPagingTest {
    private val source = RssSource("https://example.org/news/index?page=1", "新闻")

    @Test
    fun onlySameOriginFeedLevelLinksAreEligibleAndDeclarationsStayBlocked() {
        val links = """<link rel="next" href="https://elsewhere.example/more"/>
            <link rel="next" href="https://user@example.org/secret"/>
            <link rel="next" href="javascript:alert(1)"/>
            <link rel="next" href="#same"/>
            <entry><link rel="alternate" href="/one"/><link rel="next" href="/not-a-page"/></entry>"""
        val feed = """<feed xmlns="http://www.w3.org/2005/Atom">$links</feed>"""
        assertNull(RssFeedParser.parse(feed, source, source.url).nextUrl)
        assertThrows(IllegalStateException::class.java) {
            RssFeedParser.parse("<!DOCTYPE feed [<!ENTITY title 'text'>]>$feed", source, source.url)
        }
    }

    @Test
    fun prefixedAtomFeedResolvesRelativeNextLinksWithoutTreatingThemAsArticles() {
        val xml = """<a:feed xmlns:a="http://www.w3.org/2005/Atom">
            <a:link href="next.xml" rel="next"/>
            <a:entry><a:title>第一篇</a:title><a:link href="/one"/></a:entry>
            <a:entry><a:title>不是文章</a:title><a:link rel="next" href="/not-an-article"/></a:entry>
        </a:feed>"""
        val page = RssFeedParser.parse(xml, source, source.url)
        assertEquals("https://example.org/news/next.xml", page.nextUrl)
        assertEquals(listOf("第一篇"), page.items.map { it.title })
    }

    @Test
    fun repeatedArticleUrlsDoNotConsumeTheDistinctItemBudget() {
        val xml = buildString {
            append("<rss><channel>")
            repeat(100) { append("<item><title>相同</title><link>/one#$it</link></item>") }
            append("<item><title>另一个</title><link>/two</link></item></channel></rss>")
        }
        val page = RssFeedParser.parse(xml, source, source.url)
        assertEquals(listOf("相同", "另一个"), page.items.map { it.title })
    }

    @Test
    fun sessionCapsDistinctArticlesAcrossPagesAndDoesNotContinueEmptyPages() {
        val first = FeedSession.start(source, source.url)
        fun page(url: String, ids: IntRange) = RssFeedParser.parse(buildString {
            append("""<feed><link rel="next" href="?cursor=${ids.last}"/>""")
            for (id in ids) append("""<entry><title>$id</title><link href="/$id"/></entry>""")
            append("</feed>")
        }, source, url)
        val start = first.append(page(source.url, 1..85))
        val next = requireNotNull(start.nextUrl)
        val last = start.append(page(next, 80..105))
        assertEquals(100, last.items.size)
        assertEquals("100", last.items.last().title)
        assertNull(last.nextUrl)
        assertNull(start.append(page(next, IntRange.EMPTY)).nextUrl)
    }

    @Test
    fun rssChannelNextLinkKeepsPathAndAtomNextLinkStopsAtVisitedPage() {
        val first = FeedSession.start(source, source.url)
        val rss = """<rss xmlns:atom="http://www.w3.org/2005/Atom"><channel>
            <title>晨报</title><link>https://example.org/</link>
            <atom:link rel="next" href="?cursor=2&amp;limit=5#top"/>
            <item><title>早间</title><link>/one</link></item>
        </channel></rss>"""
        val second = first.append(RssFeedParser.parse(rss, source, requireNotNull(first.nextUrl)))
        assertEquals("https://example.org/news/index?cursor=2&limit=5", second.nextUrl)
        assertEquals("晨报", second.title)
        val atom = """<feed xmlns="http://www.w3.org/2005/Atom">
            <link rel="self" href="index?cursor=2"/><link rel="next" href="index?page=1#again"/>
            <entry><title>早间</title><link href="/one#copy"/></entry>
            <entry><title>午间</title><link href="/two"/></entry>
        </feed>"""
        val last = second.append(RssFeedParser.parse(atom, source, requireNotNull(second.nextUrl)))
        assertNull(last.nextUrl)
        assertEquals(listOf("早间", "午间"), last.items.map { it.title })
    }
}
