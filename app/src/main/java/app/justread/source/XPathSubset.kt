package app.justread.source

import app.justread.text.ContentReplacement
import org.jsoup.nodes.Element

/**
 * A deliberately small XPath reader for ordinary HTML pages.
 *
 * Supported: element paths with `/` and `//`, one position or `last()` predicate per step,
 * attribute equality, `contains(@attr, 'value')`, `text()` and `/@attr` accessors. Anything
 * else is reported as outside the subset rather than guessed at.
 */
internal object XPathSubset {
    private const val MAX_PATH = 4096
    private val xpathPrefix = Regex("""^@xpath:""", RegexOption.IGNORE_CASE)
    private val textAccessor = Regex("""/text\(\)$""", RegexOption.IGNORE_CASE)
    private val attributeAccessor = Regex("""/@([A-Za-z_][\w:.-]*)$""")
    private val functionCall = Regex("""([A-Za-z_][\w-]*)\s*\(""")
    private val predicate = Regex("""\[([^\]]*)\]""")
    private val doublePosition = Regex(
        """\[(?:-?\d+|last\(\))\](?:\[[^\]]+\])*\[(?:-?\d+|last\(\))\]""",
        RegexOption.IGNORE_CASE,
    )
    private val attributeEquals = Regex("""^@[A-Za-z_][\w:.-]*\s*=\s*["'][^"']*["']$""")
    private val attributeContains = Regex(
        """^contains\(\s*@[A-Za-z_][\w:.-]*\s*,\s*["'][^"']*["']\s*\)$""",
        RegexOption.IGNORE_CASE,
    )
    private val shape = Regex(
        """^(?:\.?//?|/)?(?:[A-Za-z_*][\w-]*(?:\[[^\]]+\])*)(?:(?://|/)[A-Za-z_*][\w-]*(?:\[[^\]]+\])*)*$""",
    )
    private val tagName = Regex("""^([A-Za-z_][\w-]*|\*)""")

    data class Step(val selector: String, val descendant: Boolean, val position: Int?)

    data class Query(val steps: List<Step>, val accessor: String, val absolute: Boolean)

    fun looksLikeXPath(rule: String): Boolean {
        val value = ContentReplacement.parseField(rule).baseRule.trimStart().lowercase()
        return value.startsWith("@xpath:") || value.startsWith("/") || value.startsWith(".//")
    }

    fun isSafe(rule: String): Boolean {
        val branches = RuleTokenizer.splitTopLevel(rule, "||")
        if (branches.size > 1) {
            var found = false
            for (branch in branches) {
                if (!looksLikeXPath(branch)) continue
                found = true
                if (!isSafe(branch)) return false
            }
            return found
        }
        var path = ContentReplacement.parseField(rule).baseRule.replaceFirst(xpathPrefix, "").trim()
        if (path.isEmpty() || path.length > MAX_PATH) return false
        if (path.contains('|') || path.contains("::") || path.contains("..")) return false
        if (doublePosition.containsMatchIn(path)) return false
        for (match in functionCall.findAll(path)) {
            if (match.groupValues[1].lowercase() !in setOf("contains", "text", "last")) return false
        }
        val predicates = predicate.findAll(path).toList()
        if (Regex("""\[""").findAll(path).count() != predicates.size ||
            Regex("""\]""").findAll(path).count() != predicates.size
        ) {
            return false
        }
        for (match in predicates) {
            val body = match.groupValues[1].trim()
            val position = body.toIntOrNull()
            val valid = (position != null && position > 0) ||
                body.equals("last()", ignoreCase = true) ||
                attributeEquals.containsMatchIn(body) ||
                attributeContains.containsMatchIn(body)
            if (!valid) return false
        }
        path = path.replaceFirst(textAccessor, "").replaceFirst(attributeAccessor, "")
        return shape.containsMatchIn(path)
    }

    fun parse(rule: String): Query {
        if (!isSafe(rule)) throw RuleFormatException("XPath 表达式超出安全子集。")
        var path = rule.replaceFirst(xpathPrefix, "").trim()
        val absolute = path.startsWith("/")
        var accessor = "text"
        if (textAccessor.containsMatchIn(path)) {
            path = path.replaceFirst(textAccessor, "")
        } else {
            val match = attributeAccessor.find(path)
            if (match != null) {
                accessor = match.groupValues[1]
                path = path.substring(0, match.range.first)
            }
        }
        val segments = splitSegments(path)
        if (segments.isEmpty()) throw RuleFormatException("XPath 缺少元素路径。")
        return Query(segments.map { parseStep(it.first, it.second) }, accessor, absolute)
    }

    private fun splitSegments(path: String): List<Pair<String, Boolean>> {
        val segments = mutableListOf<Pair<String, Boolean>>()
        var index = 0
        var descendant = true
        when {
            path.startsWith(".//") -> index = 3
            path.startsWith("//") -> index = 2
            path.startsWith("/") -> {
                index = 1
                descendant = false
            }
        }
        while (index < path.length) {
            val start = index
            var brackets = 0
            var quote: Char? = null
            var escaped = false
            while (index < path.length) {
                val code = path[index]
                val current = quote
                if (current != null) {
                    when {
                        escaped -> escaped = false
                        code == '\\' -> escaped = true
                        code == current -> quote = null
                    }
                } else {
                    when (code) {
                        '"', '\'' -> quote = code
                        '[' -> brackets++
                        ']' -> {
                            if (brackets == 0) throw RuleFormatException("XPath 方括号不匹配。")
                            brackets--
                        }
                        '/' -> if (brackets == 0) break
                    }
                }
                index++
            }
            if (quote != null || brackets != 0) throw RuleFormatException("XPath 引号或方括号不匹配。")
            val value = path.substring(start, index).trim()
            if (value.isNotEmpty() && value != ".") segments.add(value to descendant)
            if (index >= path.length) break
            if (path.startsWith("//", index)) {
                descendant = true
                index += 2
            } else {
                descendant = false
                index += 1
            }
        }
        return segments
    }

    private fun parseStep(segment: String, descendant: Boolean): Step {
        val tag = tagName.find(segment) ?: throw RuleFormatException("不支持的 XPath 片段：$segment。")
        var selector = tag.groupValues[1]
        var position: Int? = null
        var rest = segment.substring(tag.range.last + 1)
        while (rest.isNotEmpty()) {
            if (!rest.startsWith("[")) throw RuleFormatException("不支持的 XPath 片段：$segment。")
            val close = predicateEnd(rest)
            val body = rest.substring(1, close).trim()
            rest = rest.substring(close + 1)
            val numeric = body.toIntOrNull()
            if (numeric != null) {
                if (numeric <= 0 || position != null) throw RuleFormatException("XPath 位置必须是唯一的正整数。")
                position = numeric
                continue
            }
            if (body.equals("last()", ignoreCase = true)) {
                if (position != null) throw RuleFormatException("XPath 位置条件重复。")
                position = -1
                continue
            }
            if (body.startsWith("@")) {
                val equals = body.indexOf('=')
                if (equals <= 1) throw RuleFormatException("不支持的 XPath 条件：$body。")
                val name = body.substring(1, equals).trim()
                val value = literal(body.substring(equals + 1).trim())
                selector += "[$name=\"${cssString(value)}\"]"
                continue
            }
            val contains = Regex("""^contains\((.*)\)$""", RegexOption.IGNORE_CASE).find(body)
            if (contains != null) {
                val arguments = contains.groupValues[1]
                val comma = arguments.indexOf(',')
                if (comma <= 1) throw RuleFormatException("不支持的 XPath contains：$body。")
                val attribute = arguments.substring(0, comma).trim()
                if (!attribute.startsWith("@")) throw RuleFormatException("XPath contains 仅支持属性：$body。")
                val name = attribute.substring(1).trim()
                val value = literal(arguments.substring(comma + 1).trim())
                selector += "[$name*=\"${cssString(value)}\"]"
                continue
            }
            throw RuleFormatException("不支持的 XPath 条件：$body。")
        }
        return Step(selector, descendant, position)
    }

    private fun predicateEnd(value: String): Int {
        var quote: Char? = null
        var escaped = false
        for (index in 1 until value.length) {
            val code = value[index]
            val current = quote
            if (current != null) {
                when {
                    escaped -> escaped = false
                    code == '\\' -> escaped = true
                    code == current -> quote = null
                }
            } else {
                when (code) {
                    '"', '\'' -> quote = code
                    ']' -> return index
                }
            }
        }
        throw RuleFormatException("XPath 条件缺少右方括号。")
    }

    private fun literal(value: String): String {
        if (value.length < 2) throw RuleFormatException("XPath 属性值必须使用引号：$value。")
        val quote = value.first()
        if ((quote != '"' && quote != '\'') || value.last() != quote) {
            throw RuleFormatException("XPath 属性值必须使用引号：$value。")
        }
        return value.substring(1, value.length - 1)
            .replace("\\\"", "\"")
            .replace("\\'", "'")
            .replace("\\\\", "\\")
    }

    private fun cssString(value: String): String = value.replace("\\", "\\\\").replace("\"", "\\\"")

    fun elements(root: Element, query: Query): List<Element> {
        var current = listOf(root)
        query.steps.forEachIndexed { stepIndex, step ->
            val next = LinkedHashSet<Element>()
            for (context in current) {
                val matches = mutableListOf<Element>()
                if (stepIndex == 0 && query.absolute && matchesSelector(context, step.selector)) {
                    matches.add(context)
                }
                if (step.descendant) {
                    matches.addAll(context.select(step.selector).filter { it !== context })
                } else {
                    matches.addAll(context.children().filter { matchesSelector(it, step.selector) })
                }
                val position = step.position
                when {
                    position == null -> next.addAll(matches)
                    matches.isEmpty() -> Unit
                    position == -1 -> next.add(matches.last())
                    position > 0 && position <= matches.size -> next.add(matches[position - 1])
                }
            }
            current = next.toList()
        }
        return current
    }

    private fun matchesSelector(element: Element, selector: String): Boolean = try {
        element.`is`(selector)
    } catch (_: Exception) {
        false
    }
}
