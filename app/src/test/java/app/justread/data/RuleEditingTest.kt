package app.justread.data

import app.justread.domain.Book
import app.justread.domain.LibraryFile
import app.justread.domain.TextRule
import app.justread.text.TextRules
import org.junit.Assert.*
import org.junit.Test

class RuleEditingTest {
    private val book = Book("a", "红楼梦", "作者", sourceId = "https://A.example")
    private val first = TextRule("r1", "甲", "乙")
    private val second = TextRule("r2", "乙", "丙")
    private val other = TextRule("other", "乙", "二", bookId = "b")

    @Test fun legacyScopeUsesTheBookIdentifierAsPatternAndHonorsExclusions() {
        val rule = first.copy(scope = "书名：红楼梦，又名石头记", legadoScope = true)
        assertTrue(TextRules.applies(rule, book, false))
        assertFalse(TextRules.applies(rule.copy(scopeExclude = "源 https://a.example"), book, false))
        assertTrue(TextRules.applies(rule, book.copy(title = "红_梦"), false))
        assertFalse(TextRules.applies(rule.copy(scope = "红"), book, false))
        assertThrows(IllegalStateException::class.java) { TextRules.validate(first.copy(scope = ",，，")) }
        assertThrows(IllegalStateException::class.java) { TextRules.validate(first.copy(scope = "字".repeat(2049))) }
    }
    @Test fun editInPlaceAndReorderOnlyWithinTheChosenScope() {
        val file = LibraryFile(textRules = listOf(first, other, second))
        val edited = file.withTextRule(first.copy(enabled = false))
        assertEquals(listOf(first.copy(enabled = false), other, second), edited.textRules)
        assertEquals(listOf(second, other, first), file.shiftTextRule("r1", 1).textRules)
        assertEquals(file, file.shiftTextRule("other", 1))
    }
    @Test fun safeRulePreviewSortsAndOnlyIncludesExplicitRegexWhenRequested() {
        val text = """[{"pattern":"后","isRegex":false,"group":"古典","order":4},{"pattern":"前","isRegex":false,"order":1},{"pattern":"[1-3]","isRegex":true},{"pattern":"(a+)+","isRegex":true}]"""
        assertEquals(listOf("前", "后"), parseReplacementRules(text, false).map { it.needle })
        assertEquals(listOf("[1-3]", "前", "后"), parseReplacementRules(text, true).map { it.needle })
    }
}
