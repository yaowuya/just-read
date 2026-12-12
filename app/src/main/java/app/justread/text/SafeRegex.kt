package app.justread.text

/** Raised when one regex operation spends more than its deterministic work budget. */
class RegexBudgetExceeded : IllegalStateException("正则处理超过安全预算，已中止。")

/**
 * Structural check for the regex shapes source rules and local text rules may use.
 *
 * Real sources clean chapters with alternations, bounded repeats and a couple of
 * `.*` runs, so those stay allowed. Back references, look-behind, stacked
 * quantifiers, unbounded quantifiers around a quantified or alternating group,
 * and long runs of optional atoms are refused. Matching itself is additionally
 * bounded by [BudgetedSequence], so an allowed pattern still cannot stall a page.
 */
object SafeRegex {
    const val MAX_PATTERN = 4096
    const val MAX_REPLACEMENT = 4096
    const val MAX_QUANTIFIERS = 25
    const val MAX_WILDCARDS_PER_BRANCH = 2
    const val MAX_REPEAT = 1000

    private val backReference = Regex("""\\[1-9]|\\k<""")
    private val lookBehind = Regex("""\(\?<[=!]""")
    private val stackedQuantifier = Regex("""[*+?}]\s*[*+{]""")
    private val digits = Regex("""\d+""")
    private val openEnded = Regex("""^\s*\d*\s*,\s*$""")
    private val anyCharacterClasses = setOf(
        """\s\S""", """\S\s""", """\d\D""", """\D\d""", """\w\W""", """\W\w""",
    )

    fun isSafe(pattern: String, replacement: String = ""): Boolean {
        if (pattern.isEmpty() || pattern.length > MAX_PATTERN || replacement.length > MAX_REPLACEMENT) {
            return false
        }
        if (backReference.containsMatchIn(pattern)) return false
        if (lookBehind.containsMatchIn(pattern)) return false
        if (stackedQuantifier.containsMatchIn(pattern)) return false
        if (!hasBoundedRepetitions(pattern)) return false
        return try {
            !Regex(pattern).containsMatchIn("")
        } catch (_: Exception) {
            false
        }
    }

    private class Group(var repetitions: Int = 0, var unbounded: Boolean = false, var alternation: Boolean = false)

    private fun hasBoundedRepetitions(pattern: String): Boolean {
        val stack = ArrayDeque<Group>()
        var repetitions = 0
        // Wildcard runs are counted per branch; an alternation starts a fresh branch.
        var wildcards = 0
        var adjacentWildcards = 0
        var atomWildcard = false
        var atomEnd = -1
        var escaped = false
        var inClass = false
        var classStart = 0

        for (index in pattern.indices) {
            val code = pattern[index]
            if (escaped) {
                escaped = false
                atomWildcard = false
                atomEnd = index
                continue
            }
            if (code == '\\') {
                escaped = true
                continue
            }
            if (inClass) {
                if (code == ']') {
                    inClass = false
                    val body = pattern.substring(classStart + 1, index).replace(Regex("\\s+"), "")
                    atomWildcard = body in anyCharacterClasses
                    atomEnd = index
                }
                continue
            }
            when (code) {
                '[' -> {
                    inClass = true
                    classStart = index
                    atomWildcard = false
                    atomEnd = -1
                    continue
                }
                '(' -> {
                    stack.addLast(Group())
                    atomWildcard = false
                    atomEnd = -1
                    continue
                }
                ')' -> {
                    if (stack.isEmpty()) return false
                    val group = stack.removeLast()
                    val next = if (index + 1 < pattern.length) pattern[index + 1] else ' '
                    val unboundedNext = next == '*' || next == '+' || next == '{'
                    if (unboundedNext && (group.unbounded || group.alternation)) return false
                    val closed = group.repetitions + if (unboundedNext || next == '?') 1 else 0
                    stack.lastOrNull()?.let { parent ->
                        parent.repetitions += closed
                        parent.unbounded = parent.unbounded || group.unbounded || unboundedNext
                        parent.alternation = parent.alternation || group.alternation
                    }
                    atomWildcard = false
                    atomEnd = index
                    continue
                }
                '|' -> {
                    wildcards = 0
                    adjacentWildcards = 0
                    atomWildcard = false
                    atomEnd = -1
                    stack.lastOrNull()?.alternation = true
                    continue
                }
            }
            val previous = if (index > 0) pattern[index - 1] else ' '
            val isQuantifier =
                (code == '*' || code == '+' || code == '?' || code == '{') && !(code == '?' && previous == '(')
            if (!isQuantifier) {
                atomWildcard = code == '.'
                atomEnd = index
                if (!atomWildcard) adjacentWildcards = 0
                continue
            }
            repetitions++
            val appliesToWildcard = atomWildcard && atomEnd == index - 1
            var unbounded = code != '?'
            if (code == '{') {
                val close = pattern.indexOf('}', index)
                if (close < 0) return false
                val body = pattern.substring(index + 1, close)
                if (!openEnded.containsMatchIn(body) && !Regex("""^\s*\d+\s*$""").containsMatchIn(body) &&
                    !Regex("""^\s*\d+\s*,\s*\d+\s*$""").containsMatchIn(body)
                ) {
                    return false
                }
                if (digits.findAll(body).any { it.value.length > 9 || it.value.toLong() > MAX_REPEAT }) return false
                unbounded = openEnded.containsMatchIn(body)
            }
            if (unbounded && appliesToWildcard) {
                wildcards++
                adjacentWildcards++
                if (wildcards > MAX_WILDCARDS_PER_BRANCH || adjacentWildcards > 1) return false
            } else if (!appliesToWildcard) {
                adjacentWildcards = 0
            }
            atomWildcard = appliesToWildcard && unbounded
            atomEnd = index
            stack.lastOrNull()?.let { group ->
                group.repetitions += 1
                group.unbounded = group.unbounded || unbounded
            }
        }
        if (stack.isNotEmpty()) return false
        return repetitions <= MAX_QUANTIFIERS
    }
}

/**
 * A view of [text] that stops the regex engine once it has read more than [budget] characters.
 *
 * The Java regex engine walks its input through [CharSequence.get], so counting reads bounds
 * the time one `find` sequence can take even when a pattern backtracks heavily.
 */
class BudgetedSequence(
    private val text: String,
    private val start: Int = 0,
    private val end: Int = text.length,
    private val budget: Budget = Budget(),
) : CharSequence {
    class Budget(var remaining: Long = Long.MAX_VALUE)

    override val length: Int get() = end - start

    override fun get(index: Int): Char {
        if (--budget.remaining < 0) throw RegexBudgetExceeded()
        return text[start + index]
    }

    override fun subSequence(startIndex: Int, endIndex: Int): CharSequence =
        BudgetedSequence(text, start + startIndex, start + endIndex, budget)

    override fun toString(): String = text.substring(start, end)
}
