package app.justread.ui.screens

import app.justread.domain.RssSource
import app.justread.rss.RssFeedParser
import app.justread.rss.RssItem
import app.justread.rss.RssPage
import app.justread.source.RuleEngine

/** Advance only on success, so a retry still addresses the failed page in this category. */
internal class FeedSession private constructor(
    private val source: RssSource,
    private val template: String,
    private val visited: Set<String>,
    val nextUrl: String?,
    val title: String,
    val items: List<RssItem>,
) {
    companion object {
        fun start(source: RssSource, template: String): FeedSession {
            val first = RssFeedParser.pageUrl(template, 1, source.url)?.substringBefore('#')
            return FeedSession(source, template, emptySet(), first, source.name, emptyList())
        }
    }

    fun append(page: RssPage): FeedSession {
        val current = nextUrl ?: return this
        val seen = visited + current
        val number = seen.size + 1
        val merged = (items + page.items).distinctBy { it.link.substringBefore('#') }.take(RssFeedParser.MAX_ITEMS)
        val candidate = when {
            page.items.isEmpty() || merged.size >= RssFeedParser.MAX_ITEMS || !RssFeedParser.canPage(number) -> null
            !page.nextUrl.isNullOrBlank() -> RuleEngine.absUrl(current, page.nextUrl)
            merged.size == items.size -> null
            source.ruleNextPage.isBlank() || source.ruleNextPage.equals("PAGE", ignoreCase = true) ->
                RssFeedParser.pageUrl(template, number, source.url)
            else -> null
        }
        val next = candidate?.substringBefore('#')?.takeIf { it !in seen && RuleEngine.sameOrigin(source.url, it) }
        return FeedSession(source, template, seen, next, page.title.ifBlank { title }, merged)
    }
}
