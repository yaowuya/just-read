package app.justread.source

import app.justread.domain.BookSource
import org.junit.Assert.assertEquals
import org.junit.Test

class SourceHealthTest {
    @Test fun sourceImportEnforcesThePickerBudgetBeforeParsing() {
        val oversized = " ".repeat(20 * 1024 * 1024 + 1)
        val message = runCatching { SourceImport.parse(oversized) }.exceptionOrNull()?.message
        assertEquals("书源文件不能超过 20 MiB。", message)
    }

    @Test fun missingExtractionRuleCannotPassEvenWhenTheSiteHasHtml() {
        val source = BookSource("https://example.invalid", "无正文规则", searchUrl = "/s", rawJson = """{"ruleContent":{"content":" "}}""")
        val verdict = SourceHealth.check(source, SourceHttp(timeoutMs = 50), "测试", false)
        assertEquals("failed", verdict.status)
        assertEquals("正文", verdict.stage)
        assertEquals("书源缺少正文规则。", verdict.summary)
    }
}
