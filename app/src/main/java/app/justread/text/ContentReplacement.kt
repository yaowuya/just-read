package app.justread.text

/**
 * Bounded `pattern##replacement` cleanup shared by field rules and whole chapters.
 *
 * Accepted forms: `pattern##replacement`, `pattern##` (delete), `##pattern` (delete) and
 * `##pattern##replacement`. A `###` suffix after an explicit replacement keeps only the
 * first match and applies the replacement inside it; no match yields an empty result.
 * A rule outside the safe subset is refused instead of being applied halfway.
 */
object ContentReplacement {
    const val MAX_INPUT = 256 * 1024
    const val MAX_OUTPUT = 2 * 1024 * 1024
    const val MAX_MATCHES = 10_000
    const val WORK_BUDGET = 100_000_000L

    private val groupReference = Regex("""\$(\d+)""")
    private val lineBreak = Regex("""\r?\n""")

    data class Rule(val pattern: String, val replacement: String, val firstMatchOnly: Boolean)

    data class FieldRule(
        val baseRule: String,
        val pattern: String?,
        val replacement: String,
        val firstMatchOnly: Boolean,
    )

    /** Parses one whole-chapter cleanup line, or null when it names no pattern. */
    fun parse(rule: String): Rule? {
        val first = rule.indexOf("##")
        if (first < 0) return null
        val patternStart = if (first == 0) 2 else 0
        val separator = if (first == 0) rule.indexOf("##", patternStart) else first
        val pattern = rule.substring(patternStart, if (separator < 0) rule.length else separator)
        if (pattern.isBlank()) return null
        val (replacement, firstMatchOnly) = replacementParts(if (separator < 0) "" else rule.substring(separator + 2))
        return Rule(pattern, replacement, firstMatchOnly)
    }

    /** Splits one field selector from its optional `##pattern##replacement` cleanup. */
    fun parseField(branch: String): FieldRule {
        val first = firstCleanupIndex(branch)
        if (first < 0) return FieldRule(branch.trimEnd(), null, "", false)
        val second = firstCleanupIndex(branch, first + 2)
        val (replacement, firstMatchOnly) = replacementParts(
            if (second < 0) "" else branch.substring(second + 2),
        )
        return FieldRule(
            baseRule = branch.substring(0, first),
            pattern = branch.substring(first + 2, if (second < 0) branch.length else second),
            replacement = replacement,
            firstMatchOnly = firstMatchOnly,
        )
    }

    /**
     * `##` inside a `{{...}}` template belongs to the nested rule's cleanup, not the field.
     * Skip template bodies so a prefix template such as `前缀{{@CSS:.x@text##月##明}}` keeps
     * its complete base rule.
     */
    private fun firstCleanupIndex(branch: String, from: Int = 0): Int {
        var depth = 0
        var index = from
        while (index < branch.length - 1) {
            when {
                branch.startsWith("{{", index) -> {
                    depth++
                    index += 2
                }
                branch.startsWith("}}", index) && depth > 0 -> {
                    depth--
                    index += 2
                }
                depth == 0 && branch.startsWith("##", index) -> return index
                else -> index++
            }
        }
        return -1
    }

    private fun replacementParts(replacement: String): Pair<String, Boolean> {
        val trimmed = replacement.trimEnd()
        if (!trimmed.endsWith("###")) return replacement to false
        return trimmed.substring(0, trimmed.length - 3) to true
    }

    private fun safeLines(rule: String): List<String> = rule.split(lineBreak).mapNotNull { raw ->
        val line = raw.trim()
        if (line.isEmpty() || line.startsWith("//") || (line.startsWith("#") && !line.startsWith("##"))) {
            return@mapNotNull null
        }
        val parsed = parse(line) ?: return@mapNotNull null
        line.takeIf { SafeRegex.isSafe(parsed.pattern, parsed.replacement) }
    }

    fun isSupported(rule: String): Boolean = safeLines(rule).isNotEmpty()

    /** Applies every safe line of [rule] in order. Throws when no line can run. */
    fun apply(input: String, rule: String): String {
        val lines = safeLines(rule)
        if (lines.isEmpty()) error("replaceRegex 必须使用安全的“正则##替换文本”格式。")
        var current = input
        for (line in lines) {
            val parsed = parse(line) ?: error("replaceRegex 必须使用安全的“正则##替换文本”格式。")
            current = applyRegex(current, parsed.pattern, parsed.replacement, parsed.firstMatchOnly)
        }
        return current
    }

    fun applyRegex(
        input: String,
        pattern: String,
        replacement: String,
        firstMatchOnly: Boolean,
        outputLimit: Int = MAX_OUTPUT,
        rejectEmptyMatches: Boolean = false,
    ): String {
        if (!SafeRegex.isSafe(pattern, replacement)) {
            error("replaceRegex 必须使用安全的“正则##替换文本”格式。")
        }
        if (input.length > MAX_INPUT) error("replaceRegex 输入超过 262144 个 UTF-16 代码单元安全限制。")
        val expression = Regex(pattern)
        var text = input
        if (firstMatchOnly) {
            val first = expression.find(BudgetedSequence(input, budget = BudgetedSequence.Budget(WORK_BUDGET)))
                ?: return ""
            if (first.range.isEmpty()) error("replaceRegex 匹配不能为空。")
            // Assertions can behave differently once the surrounding text is gone.
            text = first.value
        }
        val matches = expression.findAll(BudgetedSequence(text, budget = BudgetedSequence.Budget(WORK_BUDGET)))
        return replaceMatches(
            text,
            if (firstMatchOnly) matches.take(1) else matches,
            replacement,
            outputLimit,
            rejectEmptyMatches = firstMatchOnly || rejectEmptyMatches,
        )
    }

    /** Renders `$1` style replacements for matches of an already checked pattern. */
    fun replaceMatches(
        text: String,
        matches: Sequence<MatchResult>,
        replacement: String,
        outputLimit: Int,
        matchLimit: Int = MAX_MATCHES,
        rejectEmptyMatches: Boolean = false,
    ): String {
        val output = StringBuilder()
        var cursor = 0
        var count = 0

        fun write(value: String) {
            if (output.length + value.length > outputLimit) error("替换结果超过安全限制。")
            output.append(value)
        }

        for (match in matches) {
            if (++count > matchLimit) error("替换次数超过安全限制。")
            if (rejectEmptyMatches && match.range.isEmpty()) error("替换匹配不能为空。")
            write(text.substring(cursor, match.range.first))
            var replacementCursor = 0
            for (reference in groupReference.findAll(replacement)) {
                write(replacement.substring(replacementCursor, reference.range.first))
                val group = reference.groupValues[1].toInt()
                if (group <= match.groupValues.lastIndex) write(match.groupValues[group])
                replacementCursor = reference.range.last + 1
            }
            write(replacement.substring(replacementCursor))
            cursor = match.range.last + 1
        }
        write(text.substring(cursor))
        return output.toString()
    }
}
