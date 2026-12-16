package app.justread.text

import app.justread.domain.Book
import app.justread.domain.TextRule

object TextRules {
    const val MAX_GLOBAL = 10
    const val MAX_PER_BOOK = 10
    private const val MAX_INPUT = 256 * 1024
    private const val MAX_OUTPUT = 2 * 1024 * 1024
    private val separators = Regex("[,，、;；\\r\\n]+")

    fun validate(rule: TextRule) {
        if (!rule.scopeTitle && !rule.scopeContent) error("至少选择章名或正文之一。")
        if (rule.name.length > 64 || rule.name.contains('\n')) error("规则名称最多 64 字，不能换行。")
        if (rule.group.length > 32 || rule.group.any { it == '\r' || it == '\n' }) error("规则分组最多 32 字，不能换行。")
        for (field in listOf(rule.scope, rule.scopeExclude)) {
            if (field.length > 2048) error("规则范围文字过长。")
            if (!rule.legadoScope && field.isNotBlank() && terms(field).distinct().size !in 1..32) error("每个范围需要 1 至 32 个有效词条。")
        }
        if (rule.needle.isEmpty()) error("要替换的文字不能为空。")
        if (rule.needle.length > 2048 || rule.replacement.length > 2048) error("替换文字过长。")
        if (rule.isRegex && !isSafeRegex(rule.needle)) {
            error("这条正则超出安全范围。不支持反向引用、后行断言和嵌套的无界量词。")
        }
    }

    fun applies(rule: TextRule, book: Book, title: Boolean): Boolean {
        if (!rule.enabled) return false
        if (title && !rule.scopeTitle) return false
        if (!title && !rule.scopeContent) return false
        if (rule.bookId != null) return rule.bookId == book.id
        if (rule.legadoScope) {
            // The reference compares 'scope LIKE %identifier%', not the reverse. A budget
            // exhaustion is not a match for inclusion, but must block an exclusion.
            val keys = listOfNotNull(book.title, book.sourceId).filter(String::isNotEmpty)
            if (rule.scopeExclude.isNotEmpty() && keys.any { likeContains(rule.scopeExclude, it) != false }) return false
            return rule.scope.isEmpty() || keys.any { likeContains(rule.scope, it) == true }
        }
        val titleKey = book.title.trim()
        fun matches(field: String) = terms(field).any { it == titleKey || it == book.sourceId }
        return !matches(rule.scopeExclude) && (rule.scope.isBlank() || matches(rule.scope))
    }

    fun apply(text: String, rules: List<TextRule>, book: Book, title: Boolean, clean: Boolean): String {
        if (!clean || text.length > MAX_INPUT) return text
        var current = text
        val ordered = rules.filter { it.bookId == null } + rules.filter { it.bookId != null }
        for (rule in ordered) {
            if (!applies(rule, book, title)) continue
            current = try {
                one(current, rule)
            } catch (_: IllegalStateException) {
                return text
            }
        }
        return current
    }

    private fun one(input: String, rule: TextRule): String {
        if (!rule.isRegex) {
            val out = if (rule.firstOnly) input.replaceFirst(rule.needle, rule.replacement)
            else input.replace(rule.needle, rule.replacement)
            if (out.length > MAX_OUTPUT) error("替换结果超过安全限制。")
            return out
        }
        val expression = Regex(rule.needle)
        val matches = expression.findAll(
            BudgetedSequence(input, budget = BudgetedSequence.Budget(ContentReplacement.WORK_BUDGET)),
        )
        if (rule.firstOnly) {
            val match = matches.firstOrNull() ?: return input
            if (match.value.isEmpty()) error("替换匹配不能为空。")
            val replaced = ContentReplacement.replaceMatches(
                match.value,
                sequenceOf(match),
                rule.replacement,
                MAX_OUTPUT,
                matchLimit = 1,
                rejectEmptyMatches = true,
            )
            val out = input.replaceRange(match.range, replaced)
            if (out.length > MAX_OUTPUT) error("替换结果超过安全限制。")
            return out
        }
        return ContentReplacement.replaceMatches(
            input,
            matches,
            rule.replacement,
            MAX_OUTPUT,
            rejectEmptyMatches = true,
        )
    }

    private fun terms(scope: String): List<String> =
        scope.split(separators).map { it.trim() }.filter { it.isNotEmpty() }

    private fun likeContains(field: String, identifier: String): Boolean? {
        if (identifier.length > 2048) return null
        if ('%' !in identifier && '_' !in identifier) return field.contains(identifier, ignoreCase = true)
        val pattern = "%${identifier.lowercase()}%".codePoints().toArray()
        val text = field.lowercase().codePoints().toArray()
        var i = 0
        var j = 0
        var star = -1
        var retry = 0
        var steps = 0
        while (i < text.size) {
            if (++steps > 65_536) return null
            when {
                j < pattern.size && pattern[j] == '%'.code -> { star = j++; retry = i }
                j < pattern.size && (pattern[j] == '_'.code || pattern[j] == text[i]) -> { i++; j++ }
                star >= 0 -> { i = ++retry; j = star + 1 }
                else -> return false
            }
        }
        while (j < pattern.size && pattern[j] == '%'.code) j++
        return j == pattern.size
    }

    fun isSafeRegex(pattern: String): Boolean = SafeRegex.isSafe(pattern)
}
