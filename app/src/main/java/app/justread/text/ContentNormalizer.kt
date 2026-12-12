package app.justread.text

/**
 * Deterministic, source-agnostic cleanup of extracted chapter text.
 *
 * Logical paragraphs come from real line breaks and HTML block boundaries only. Leading and
 * trailing blanks are trimmed, empty paragraphs are dropped, and a paragraph that only repeats
 * the chapter title at the very start is removed together with adjacent duplicates. Whitespace
 * inside a paragraph keeps its width; tabs and no-break spaces become ordinary spaces.
 */
object ContentNormalizer {
    private const val BLANKS = "\\u0000-\\u0020\\u00a0\\u1680\\u2000-\\u200b\\u202f\\u205f\\u3000\\ufeff"
    private val breakTag = Regex("""<\s*br\s*/?\s*>""", RegexOption.IGNORE_CASE)
    private val entity = Regex(
        """&(nbsp|ensp|emsp|thinsp|amp|lt|gt|quot|apos|#160|#x0*a0);""",
        RegexOption.IGNORE_CASE,
    )
    private val edgeWhitespace = Regex("^[$BLANKS]+|[$BLANKS]+$")
    private val comparisonWhitespace = Regex("""[\s$BLANKS]+""")
    // Sources often indent paragraphs with runs of spaces and no <br>. Two spaces stay
    // significant mid-sentence, so a paragraph gap needs three spaces or two ideographic ones.
    private val lineBreak = Regex("""\n+|[ \t\u00a0]{3,}|\u3000{2,}""")

    val blockTags = setOf(
        "p", "div", "br", "li", "h1", "h2", "h3", "h4", "h5", "h6",
        "section", "article", "blockquote", "pre", "dd", "dt", "td", "tr",
    )

    /** Expands one raw block into display paragraphs, preserving order. */
    fun splitParagraphs(raw: String, decode: Boolean = true): List<String> {
        val prepared = (if (decode) decodeBoundaries(raw) else raw)
            .replace("\r\n", "\n")
            .replace('\r', '\n')
        return prepared.split(lineBreak).mapNotNull { block ->
            val text = trimEdges(block)
            text.takeIf { it.isNotEmpty() }
        }
    }

    /** Punctuation stays significant when comparing titles and duplicate text. */
    fun normalize(input: Iterable<String>, chapterTitle: String): List<String> {
        val output = mutableListOf<String>()
        val titleKey = comparisonKey(chapterTitle)
        var previousKey: String? = null
        for (raw in input) {
            for (text in splitParagraphs(raw)) {
                val key = comparisonKey(text)
                if (output.isEmpty() && titleKey.isNotEmpty() && key == titleKey) continue
                if (previousKey == key) continue
                output += text
                previousKey = key
            }
        }
        return output
    }

    /** Light semantic normalisation for text that was not parsed as HTML. */
    fun decodeBoundaries(value: String): String = value
        .replace(breakTag, "\n")
        .replace(entity) { match ->
            when (match.groupValues[1].lowercase()) {
                "amp" -> "&"
                "lt" -> "<"
                "gt" -> ">"
                "quot" -> "\""
                "apos" -> "'"
                "emsp" -> "　"
                else -> " "
            }
        }
        .replace('\u00a0', ' ')
        .replace('\t', ' ')

    fun trimEdges(value: String): String = value.replace(edgeWhitespace, "")

    fun comparisonKey(value: String): String =
        trimEdges(value).lowercase().replace(comparisonWhitespace, " ")
}
