package app.justread.source

import kotlinx.serialization.json.JsonElement
import org.jsoup.nodes.Element

/** One value a source rule can read: an HTML element or a JSON node. */
sealed class RuleNode {
    class Html(val element: Element) : RuleNode()

    class Json(val value: JsonElement?) : RuleNode()
}

/** Splits rule expressions without breaking quoted or bracketed content. */
internal object RuleTokenizer {
    fun splitTopLevel(input: String, separator: String): List<String> {
        if (separator.isEmpty()) return listOf(input)
        val parts = mutableListOf<String>()
        val marks = Marks()
        var start = 0
        var index = 0
        while (index < input.length) {
            if (!marks.consume(input[index])) {
                if (marks.open && input.startsWith(separator, index)) {
                    parts.add(input.substring(start, index))
                    index += separator.length - 1
                    start = index + 1
                }
            }
            index++
        }
        parts.add(input.substring(start))
        return parts
    }

    fun indexOfTopLevel(input: String, marker: String, ignoreCase: Boolean = false): Int {
        if (marker.isEmpty()) return -1
        val marks = Marks()
        var index = 0
        while (index < input.length) {
            if (!marks.consume(input[index])) {
                if (marks.open && input.regionMatches(index, marker, 0, marker.length, ignoreCase)) return index
            }
            index++
        }
        return -1
    }

    private class Marks {
        private var parentheses = 0
        private var brackets = 0
        private var braces = 0
        private var quote: Char? = null
        private var escaped = false

        val open: Boolean get() = parentheses == 0 && brackets == 0 && braces == 0

        /** Returns true when [code] was consumed as quoted or bracketed content. */
        fun consume(code: Char): Boolean {
            val current = quote
            if (current != null) {
                when {
                    escaped -> escaped = false
                    code == '\\' -> escaped = true
                    code == current -> quote = null
                }
                return true
            }
            when (code) {
                '"', '\'' -> quote = code
                '(' -> parentheses++
                ')' -> if (parentheses > 0) parentheses--
                '[' -> brackets++
                ']' -> if (brackets > 0) brackets--
                '{' -> braces++
                '}' -> if (braces > 0) braces--
                else -> return false
            }
            return false
        }
    }
}
