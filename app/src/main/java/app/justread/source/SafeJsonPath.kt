package app.justread.source

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * A small, bounded JSONPath reader for source rules.
 *
 * Supported: child and descendant names, `*`, quoted names and name unions, positive and
 * negative indexes, slices and filter expressions over `@` paths with comparisons, `&&`, `||`
 * and `!`. Regular-expression functions are refused because they cannot be bounded.
 */
internal object SafeJsonPath {
    const val MAX_PATH = 4096
    const val MAX_RESULTS = 10_000
    const val MAX_VISITED = 25_000
    private const val MAX_FILTER_DEPTH = 16

    private val forbidden = Regex("""\b(?:match|search)\s*\(|=~""", RegexOption.IGNORE_CASE)
    private val nameStop = setOf(
        '.', '[', ']', '(', ')', '\'', '"', '@', ',', ':', ';', '&', '|', '!', '<', '>', '=', '*', '?',
    )

    private sealed class Kind {
        data class Name(val name: String?) : Kind()

        data class Index(val index: Int) : Kind()

        data class Names(val names: List<String>) : Kind()

        data class Slice(val start: Int?, val end: Int?) : Kind()

        data class Filter(val expression: Expr) : Kind()
    }

    private data class Step(val kind: Kind, val descendant: Boolean)

    private sealed class Expr {
        data class Exists(val path: List<Key>) : Expr()

        data class Compare(val left: Operand, val operator: String, val right: Operand) : Expr()

        data class And(val left: Expr, val right: Expr) : Expr()

        data class Or(val left: Expr, val right: Expr) : Expr()

        data class Not(val inner: Expr) : Expr()
    }

    private sealed class Operand {
        data class Path(val path: List<Key>) : Operand()

        data class Literal(val value: JsonElement) : Operand()
    }

    private sealed class Key {
        data class Name(val name: String) : Key()

        data class Index(val index: Int) : Key()

        object Any : Key()
    }

    fun values(root: JsonElement?, path: String): List<JsonElement?> {
        val steps = parse(path)
        var current: List<JsonElement?> = listOf(root)
        var visited = 0
        for (step in steps) {
            val next = mutableListOf<JsonElement?>()
            for (node in current) {
                val candidates = if (step.descendant) descendants(node) else listOf(node)
                for (candidate in candidates) {
                    if (++visited > MAX_VISITED) throw RuleFormatException("JSONPath 结果过大。")
                    apply(step.kind, candidate, next)
                    if (next.size > MAX_RESULTS) throw RuleFormatException("JSONPath 结果过大。")
                }
            }
            current = next
        }
        return current
    }

    fun text(value: JsonElement?): String = when (value) {
        null, JsonNull -> ""
        is JsonPrimitive -> value.content
        else -> value.toString()
    }

    private fun parse(raw: String): List<Step> {
        val path = raw.trim()
        if (!path.startsWith("$")) throw RuleFormatException("JSONPath 必须从根节点 $ 开始。")
        if (path.length > MAX_PATH || forbidden.containsMatchIn(path)) {
            throw RuleFormatException("JSONPath 超出安全子集。")
        }
        val steps = mutableListOf<Step>()
        var index = 1
        while (index < path.length) {
            var descendant = false
            when {
                path.startsWith("..", index) -> {
                    descendant = true
                    index += 2
                }
                path.startsWith(".", index) -> index += 1
                path.startsWith("[", index) -> Unit
                else -> throw RuleFormatException("JSONPath 表达式无效或不受支持。")
            }
            if (index >= path.length) throw RuleFormatException("JSONPath 表达式无效或不受支持。")
            if (path[index] == '[') {
                val close = bracketEnd(path, index)
                steps.add(Step(parseBracket(path.substring(index + 1, close).trim()), descendant))
                index = close + 1
            } else if (path[index] == '*') {
                steps.add(Step(Kind.Name(null), descendant))
                index += 1
            } else {
                val start = index
                while (index < path.length && isNameChar(path[index])) index++
                if (index == start) throw RuleFormatException("JSONPath 表达式无效或不受支持。")
                steps.add(Step(Kind.Name(path.substring(start, index)), descendant))
            }
        }
        return steps
    }

    private fun isNameChar(char: Char): Boolean =
        char !in nameStop && !char.isWhitespace() && char.code >= 0x20

    private fun bracketEnd(path: String, open: Int): Int {
        var depth = 0
        var quote: Char? = null
        var escaped = false
        for (index in open until path.length) {
            val char = path[index]
            val current = quote
            if (current != null) {
                when {
                    escaped -> escaped = false
                    char == '\\' -> escaped = true
                    char == current -> quote = null
                }
                continue
            }
            when (char) {
                '\'', '"' -> quote = char
                '[' -> depth++
                ']' -> {
                    depth--
                    if (depth == 0) return index
                }
            }
        }
        throw RuleFormatException("JSONPath 表达式无效或不受支持。")
    }

    private fun parseBracket(body: String): Kind {
        if (body.isEmpty()) throw RuleFormatException("JSONPath 表达式无效或不受支持。")
        if (body == "*") return Kind.Name(null)
        body.toIntOrNull()?.let { return Kind.Index(it) }
        if (body.startsWith("?")) {
            val inner = body.removePrefix("?").trim()
            if (!inner.startsWith("(") || !inner.endsWith(")")) {
                throw RuleFormatException("JSONPath 表达式无效或不受支持。")
            }
            return Kind.Filter(FilterParser(inner.substring(1, inner.length - 1)).parse())
        }
        if (body.startsWith("'") || body.startsWith("\"")) {
            val names = mutableListOf<String>()
            var index = 0
            while (index < body.length) {
                val quote = body[index]
                if (quote != '\'' && quote != '"') throw RuleFormatException("JSONPath 表达式无效或不受支持。")
                val end = body.indexOf(quote, index + 1)
                if (end < 0) throw RuleFormatException("JSONPath 表达式无效或不受支持。")
                names.add(body.substring(index + 1, end))
                index = end + 1
                if (index < body.length) {
                    if (body[index] != ',') throw RuleFormatException("JSONPath 表达式无效或不受支持。")
                    index += 1
                    while (index < body.length && body[index].isWhitespace()) index++
                }
            }
            return Kind.Names(names)
        }
        if (body.contains(':')) {
            val parts = body.split(':')
            if (parts.size != 2) throw RuleFormatException("JSONPath 表达式无效或不受支持。")
            val start = parts[0].trim().takeIf { it.isNotEmpty() }?.toIntOrNull()
            val end = parts[1].trim().takeIf { it.isNotEmpty() }?.toIntOrNull()
            if (parts[0].trim().isNotEmpty() && start == null) throw RuleFormatException("JSONPath 表达式无效或不受支持。")
            if (parts[1].trim().isNotEmpty() && end == null) throw RuleFormatException("JSONPath 表达式无效或不受支持。")
            return Kind.Slice(start, end)
        }
        throw RuleFormatException("JSONPath 表达式无效或不受支持。")
    }

    private fun descendants(node: JsonElement?): List<JsonElement?> {
        val output = mutableListOf<JsonElement?>()
        val pending = ArrayDeque<JsonElement?>()
        pending.addLast(node)
        while (pending.isNotEmpty() && output.size <= MAX_RESULTS) {
            val value = pending.removeLast()
            output.add(value)
            val children = when (value) {
                is JsonObject -> value.values.toList()
                is JsonArray -> value.toList()
                else -> emptyList()
            }
            // The stack pops from the end, so push siblings in reverse to keep document order.
            for (index in children.indices.reversed()) pending.addLast(children[index])
        }
        return output
    }

    private fun apply(kind: Kind, node: JsonElement?, out: MutableList<JsonElement?>) {
        when (kind) {
            is Kind.Name -> when (node) {
                is JsonObject -> {
                    val name = kind.name
                    if (name == null) out.addAll(node.values) else node[name]?.let { out.add(it) }
                }
                is JsonArray -> if (kind.name == null) out.addAll(node)
                else -> Unit
            }
            is Kind.Index -> if (node is JsonArray) {
                val position = if (kind.index < 0) node.size + kind.index else kind.index
                node.getOrNull(position)?.let { out.add(it) }
            }
            is Kind.Names -> if (node is JsonObject) kind.names.forEach { name -> node[name]?.let { out.add(it) } }
            is Kind.Slice -> if (node is JsonArray) {
                val from = (kind.start ?: 0).let { if (it < 0) (node.size + it).coerceAtLeast(0) else it.coerceAtMost(node.size) }
                val to = (kind.end ?: node.size).let { if (it < 0) (node.size + it).coerceAtLeast(0) else it.coerceAtMost(node.size) }
                if (from < to) out.addAll(node.subList(from, to))
            }
            is Kind.Filter -> when (node) {
                is JsonArray -> node.forEach { if (matches(kind.expression, it)) out.add(it) }
                is JsonObject -> node.values.forEach { if (matches(kind.expression, it)) out.add(it) }
                else -> Unit
            }
        }
    }

    private fun resolve(node: JsonElement?, path: List<Key>): JsonElement? {
        var current: JsonElement? = node
        for (key in path) {
            current = when (key) {
                is Key.Name -> (current as? JsonObject)?.get(key.name)
                is Key.Index -> (current as? JsonArray)?.let { array ->
                    val position = if (key.index < 0) array.size + key.index else key.index
                    array.getOrNull(position)
                }
                Key.Any -> when (val value = current) {
                    is JsonObject -> value.values.firstOrNull()
                    is JsonArray -> value.firstOrNull()
                    else -> null
                }
            }
            if (current == null) return null
        }
        return current
    }

    private fun matches(expression: Expr, node: JsonElement?): Boolean = when (expression) {
        is Expr.Exists -> resolve(node, expression.path) != null
        is Expr.Not -> !matches(expression.inner, node)
        is Expr.And -> matches(expression.left, node) && matches(expression.right, node)
        is Expr.Or -> matches(expression.left, node) || matches(expression.right, node)
        is Expr.Compare -> compare(expression, node)
    }

    private fun compare(expression: Expr.Compare, node: JsonElement?): Boolean {
        val left = operand(expression.left, node)
        val right = operand(expression.right, node)
        val equal = when {
            left == null || right == null -> left == null && right == null
            left is JsonPrimitive && right is JsonPrimitive -> {
                val leftNumber = left.content.toDoubleOrNull()
                val rightNumber = right.content.toDoubleOrNull()
                if (leftNumber != null && rightNumber != null) leftNumber == rightNumber
                else left.content == right.content
            }
            else -> left == right
        }
        if (expression.operator == "==") return equal
        if (expression.operator == "!=") return !equal
        if (left !is JsonPrimitive || right !is JsonPrimitive) return false
        val leftNumber = left.content.toDoubleOrNull()
        val rightNumber = right.content.toDoubleOrNull()
        val ordering = when {
            leftNumber != null && rightNumber != null -> leftNumber.compareTo(rightNumber)
            else -> left.content.compareTo(right.content)
        }
        return when (expression.operator) {
            "<" -> ordering < 0
            "<=" -> ordering <= 0
            ">" -> ordering > 0
            ">=" -> ordering >= 0
            else -> false
        }
    }

    private fun operand(operand: Operand, node: JsonElement?): JsonElement? = when (operand) {
        is Operand.Path -> resolve(node, operand.path)
        is Operand.Literal -> operand.value
    }

    private class FilterParser(private val source: String) {
        private var index = 0
        private var depth = 0

        fun parse(): Expr {
            val expression = parseOr()
            skipSpace()
            if (index < source.length) throw RuleFormatException("JSONPath 表达式无效或不受支持。")
            return expression
        }

        private fun parseOr(): Expr {
            var left = parseAnd()
            while (true) {
                skipSpace()
                if (!source.startsWith("||", index)) return left
                index += 2
                left = Expr.Or(left, parseAnd())
            }
        }

        private fun parseAnd(): Expr {
            var left = parseUnary()
            while (true) {
                skipSpace()
                if (!source.startsWith("&&", index)) return left
                index += 2
                left = Expr.And(left, parseUnary())
            }
        }

        private fun parseUnary(): Expr {
            skipSpace()
            if (index < source.length && source[index] == '!') {
                index += 1
                return Expr.Not(parseUnary())
            }
            if (index < source.length && source[index] == '(') {
                if (++depth > MAX_FILTER_DEPTH) throw RuleFormatException("JSONPath 表达式无效或不受支持。")
                index += 1
                val inner = parseOr()
                skipSpace()
                if (index >= source.length || source[index] != ')') {
                    throw RuleFormatException("JSONPath 表达式无效或不受支持。")
                }
                index += 1
                depth--
                return inner
            }
            val left = parseOperand()
            skipSpace()
            val operator = listOf("==", "!=", "<=", ">=", "<", ">").firstOrNull { source.startsWith(it, index) }
                ?: return when (left) {
                    is Operand.Path -> Expr.Exists(left.path)
                    is Operand.Literal -> throw RuleFormatException("JSONPath 表达式无效或不受支持。")
                }
            index += operator.length
            return Expr.Compare(left, operator, parseOperand())
        }

        private fun parseOperand(): Operand {
            skipSpace()
            if (index >= source.length) throw RuleFormatException("JSONPath 表达式无效或不受支持。")
            val char = source[index]
            if (char == '@') {
                index += 1
                val path = mutableListOf<Key>()
                while (index < source.length) {
                    when {
                        source.startsWith("..", index) -> {
                            index += 2
                            val start = index
                            while (index < source.length && isNameChar(source[index])) index++
                            if (index == start) throw RuleFormatException("JSONPath 表达式无效或不受支持。")
                            path.add(Key.Name(source.substring(start, index)))
                        }
                        source[index] == '.' -> {
                            index += 1
                            if (index < source.length && source[index] == '*') {
                                index += 1
                                path.add(Key.Any)
                            } else {
                                val start = index
                                while (index < source.length && isNameChar(source[index])) index++
                                if (index == start) throw RuleFormatException("JSONPath 表达式无效或不受支持。")
                                path.add(Key.Name(source.substring(start, index)))
                            }
                        }
                        source[index] == '[' -> {
                            val close = bracketEnd(source, index)
                            when (val kind = parseBracket(source.substring(index + 1, close).trim())) {
                                is Kind.Index -> path.add(Key.Index(kind.index))
                                is Kind.Name -> path.add(kind.name?.let { Key.Name(it) } ?: Key.Any)
                                else -> throw RuleFormatException("JSONPath 表达式无效或不受支持。")
                            }
                            index = close + 1
                        }
                        else -> return Operand.Path(path)
                    }
                }
                return Operand.Path(path)
            }
            if (char == '\'' || char == '"') {
                val end = source.indexOf(char, index + 1)
                if (end < 0) throw RuleFormatException("JSONPath 表达式无效或不受支持。")
                val value = source.substring(index + 1, end)
                index = end + 1
                return Operand.Literal(JsonPrimitive(value))
            }
            val rest = source.substring(index)
            val number = Regex("""-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?""").matchAt(rest, 0)
            if (number != null) {
                index += number.value.length
                return Operand.Literal(JsonPrimitive(number.value.toDoubleOrNull() ?: 0.0))
            }
            for (word in listOf("true", "false", "null")) {
                if (rest.startsWith(word)) {
                    index += word.length
                    return Operand.Literal(
                        when (word) {
                            "true" -> JsonPrimitive(true)
                            "false" -> JsonPrimitive(false)
                            else -> JsonNull
                        },
                    )
                }
            }
            throw RuleFormatException("JSONPath 表达式无效或不受支持。")
        }

        private fun skipSpace() {
            while (index < source.length && source[index].isWhitespace()) index++
        }
    }
}
