package app.justread.rss

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SubscriptionPreviewTest {
    private val book = """{"bookSourceName":"书源甲","bookSourceUrl":"https://example.org/books"}"""
    private val feed = """{"sourceName":"晨报","sourceUrl":"https://example.org/news"}"""
    private val rule = """{"pattern":"广告","replacement":""}"""

    @Test
    fun malformedOrUnknownPayloadsNeverFallThroughToLiteralRules() {
        for (text in listOf("[]", "{}", "[{},$rule]", "[1]", "null", "broken", "[".repeat(65) + rule + "]".repeat(65))) {
            assertThrows(IllegalStateException::class.java) { SubscriptionPreview.parse(3, text) }
        }
        assertThrows(IllegalStateException::class.java) { SubscriptionPreview.parse(4, rule) }
        assertThrows(IllegalStateException::class.java) { SubscriptionPreview.parse(1, rule) }
        assertThrows(IllegalStateException::class.java) { SubscriptionPreview.parse(2, feed) }
        assertThrows(IllegalStateException::class.java) { SubscriptionPreview.parse(3, "[$feed,{}]") }
        assertThrows(IllegalStateException::class.java) { SubscriptionPreview.parse(3, """{"pattern":true}""") }
        assertThrows(IllegalStateException::class.java) { SubscriptionPreview.parse(3, feed.replace("\"晨报\"", "1")) }
    }

    @Test
    fun skipsDuplicatesAndRegexRulesAndRechecksDetectedTypeLimits() {
        val feeds = SubscriptionPreview.parse(3, "[$feed,$feed]") as SubscriptionPreview.Feeds
        assertEquals(1, feeds.sources.size)
        assertEquals(1, feeds.skipped)
        val regex = """{"pattern":"xx","isRegex":true}"""
        val invalid = """{"pattern":"无效","scopeTitle":false,"scopeContent":false}"""
        val rules = SubscriptionPreview.parse(3, "[$rule,$regex,$invalid]") as SubscriptionPreview.Rules
        assertEquals(listOf("广告"), rules.entries.map { it.pattern })
        assertEquals(2, rules.skipped)
        assertEquals("[$rule]", rules.toJson())
        assertThrows(IllegalStateException::class.java) { SubscriptionPreview.parse(3, feed.replace("晨报", "字".repeat(257))) }
        assertThrows(IllegalStateException::class.java) { SubscriptionPreview.parse(3, feed.replace("example.org", "127.0.0.1")) }
        assertThrows(IllegalStateException::class.java) { SubscriptionPreview.parse(3, regex) }
        assertThrows(IllegalStateException::class.java) { SubscriptionPreview.parse(3, rule + " ".repeat(128 * 1024)) }
        assertThrows(IllegalStateException::class.java) { SubscriptionPreview.parse(3, feed + " ".repeat(2 * 1024 * 1024)) }
    }

    @Test fun autoDetectUsesTheBookSourceBudgetInsteadOfTheSmallerFeedLimit() {
        val large = "[" + book + "]" + " ".repeat(2 * 1024 * 1024)
        val preview = SubscriptionPreview.parse(3, large) as SubscriptionPreview.Books
        assertEquals("书源甲", preview.draft.sources.single().name)
    }

    @Test
    fun autoDetectPreparesEachSupportedKindForReviewWithoutSavingOrFetching() {
        val books = SubscriptionPreview.parse(3, "\uFEFF[$book,{}]") as SubscriptionPreview.Books
        assertEquals("书源甲", books.draft.sources.single().name)
        assertEquals(1, books.draft.skipped)
        val feeds = SubscriptionPreview.parse(3, feed) as SubscriptionPreview.Feeds
        assertEquals("晨报", feeds.sources.single().name)
        val rules = SubscriptionPreview.parse(3, "[$rule]") as SubscriptionPreview.Rules
        assertEquals("广告", rules.entries.single().pattern)
    }
}
