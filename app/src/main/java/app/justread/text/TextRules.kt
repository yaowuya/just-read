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

    /** 章名、搜索和朗读只需要替换结果，不保留锚点映射。 */
    fun apply(text: String, rules: List<TextRule>, book: Book, title: Boolean, clean: Boolean): String =
        if (clean) transform(text, rules, book, title, null) else text

    /** 与正文净化共用同一次匹配。规则失败时同时丢弃此前的替换和位移。 */
    internal fun paragraph(raw: String, rules: List<TextRule>, book: Book, clean: Boolean): ReaderParagraph {
        if (!clean) return ReaderParagraph(raw)
        val text = raw.trim()
        val leading = if (text.length == raw.length) 0 else raw.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
        if (rules.isEmpty()) return ReaderParagraph(text, leading)
        val changes = mutableListOf<RuleOffsets>()
        val displayed = transform(text, rules, book, false, changes)
        return ReaderParagraph(displayed, leading, changes)
    }

    private fun transform(
        text: String, rules: List<TextRule>, book: Book, title: Boolean, changes: MutableList<RuleOffsets>?,
    ): String {
        if (text.length > MAX_INPUT) return text
        var current = text
        val ordered = rules.filter { it.bookId == null } + rules.filter { it.bookId != null }
        for (rule in ordered) {
            if (!applies(rule, book, title)) continue
            val offsets = changes?.let { RuleOffsets() }
            current = try {
                one(current, rule, offsets)
            } catch (_: IllegalStateException) {
                changes?.clear()
                return text
            }
            if (offsets != null && !offsets.isEmpty) changes?.add(offsets)
        }
        return current
    }

    private fun one(input: String, rule: TextRule, offsets: RuleOffsets?): String {
        val output = StringBuilder()
        var cursor = 0
        fun replace(start: Int, end: Int, value: String) {
            if (output.length + start - cursor + value.length > MAX_OUTPUT) error("替换结果超过安全限制。")
            output.append(input, cursor, start).append(value)
            offsets?.record(input, start, end, value)
            cursor = end
        }
        if (rule.isRegex) {
            replaceRegex(input, rule, ::replace)
        } else {
            if (rule.needle.isEmpty()) error("替换匹配不能为空。")
            while (true) {
                val start = input.indexOf(rule.needle, cursor)
                if (start < 0) break
                replace(start, start + rule.needle.length, rule.replacement)
                if (rule.firstOnly) break
            }
        }
        if (cursor == 0) return input
        if (output.length + input.length - cursor > MAX_OUTPUT) error("替换结果超过安全限制。")
        return output.append(input, cursor, input.length).toString()
    }

    private fun replaceRegex(input: String, rule: TextRule, replace: (Int, Int, String) -> Unit) {
        val matches = Regex(rule.needle).findAll(
            BudgetedSequence(input, budget = BudgetedSequence.Budget(ContentReplacement.WORK_BUDGET)),
        )
        for ((index, match) in matches.withIndex()) {
            if (index >= ContentReplacement.MAX_MATCHES) error("替换次数超过安全限制。")
            if (match.range.isEmpty()) error("替换匹配不能为空。")
            replace(match.range.first, match.range.last + 1, replacement(match, rule.replacement))
            if (rule.firstOnly) break
        }
    }

    private fun replacement(match: MatchResult, template: String): String {
        if ('$' !in template) return template
        // 复用分组展开语义。传入的是匹配子串，范围也必须相对该子串，尤其是非段首的 firstOnly。
        val matchedText = match.value
        val local = object : MatchResult by match { override val range = matchedText.indices }
        return ContentReplacement.replaceMatches(matchedText, sequenceOf(local), template, MAX_OUTPUT)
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
