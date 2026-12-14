package app.justread.source

import app.justread.domain.BookSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceHealthTest {
    @Test fun reviewRulesDoNotDiscardASource() {
        val draft = SourceImport.parse(
            """[{"bookSourceName":"示例","bookSourceUrl":"https://example.com","ruleReview":{"review":"x"}}]""",
        )
        assertEquals(1, draft.sources.size)
        assertEquals("示例", draft.sources.single().name)
    }

    @Test fun sourceImportBudgetAllowsHundredMegabytePackages() {
        assertEquals(100 * 1024 * 1024, SourceImport.MAX_BYTES)
        assertEquals(20 * 1024 * 1024, SourceImport.SUBSCRIPTION_MAX_BYTES)
        assertEquals("书源文件不能超过 100 MiB。", SourceImport.tooLargeMessage)
        assertFalse(SourceImport.exceedsBudget(" ".repeat(100), maxBytes = 100))
        assertTrue(SourceImport.exceedsBudget(" ".repeat(101), maxBytes = 100))
        // 中文字符的 UTF-8 字节数大于字符数，二次检查仍要拒绝。
        assertFalse(SourceImport.exceedsBudget("中".repeat(30), maxBytes = 100))
        assertTrue(SourceImport.exceedsBudget("中".repeat(40), maxBytes = 100))
    }

    @Test fun missingExtractionRuleCannotPassEvenWhenTheSiteHasHtml() {
        val source = BookSource("https://example.invalid", "无正文规则", searchUrl = "/s", rawJson = """{"ruleContent":{"content":" "}}""")
        val verdict = SourceHealth.check(source, SourceHttp(timeoutMs = 50), "测试", false)
        assertEquals("failed", verdict.status)
        assertEquals("正文", verdict.stage)
        assertEquals("书源缺少正文规则。", verdict.summary)
    }
}
