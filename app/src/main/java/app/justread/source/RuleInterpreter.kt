package app.justread.source

import app.justread.text.ContentReplacement
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

/**
 * Evaluates the declarative subset of imported source rules.
 *
 * One interpreter owns one [RuleSession], so `@put:` / `@get:` values never leak between
 * books, chapters or pages. Every selector failure is contained: a branch that cannot run
 * contributes nothing, which lets a following `||` branch still supply a value.
 */
class RuleInterpreter(
    val session: RuleSession = RuleSession(),
    private val maxOutput: Int = RuleEngine.MAX_OUTPUT,
) {
    fun isJsonRule(rule: String): Boolean {
        val lower = rule.trimStart().lowercase()
        return lower.startsWith("@json:") || lower.startsWith("$")
    }

    fun select(input: RuleNode, rule: String): List<RuleNode> {
        val prepared = interpolateGets(applyPuts(input, rule).first)
        return selectCombined(input, prepared, allowThrow = true)
    }

    /** Limits later rules to the nodes [rule] selects; no match yields an empty node. */
    fun scope(input: RuleNode, rule: String): RuleNode {
        val matches = select(input, rule)
        if (matches.size == 1) return matches[0]
        if (matches.isEmpty()) {
            return if (input is RuleNode.Json) RuleNode.Json(null) else RuleNode.Html(Element("div"))
        }
        val parent = Element("div")
        val jsonValues = mutableListOf<JsonElement>()
        for (match in matches) {
            when (match) {
                is RuleNode.Html -> parent.appendChild(match.element.clone())
                is RuleNode.Json -> match.value?.let { jsonValues.add(it) }
            }
        }
        if (parent.children().isNotEmpty()) return RuleNode.Html(parent)
        if (jsonValues.isNotEmpty()) return RuleNode.Json(JsonArray(jsonValues))
        return matches.first()
    }

    fun extract(input: RuleNode, rule: String?): String = extractInternal(input, rule, firstOnly = false)

    fun extractFirst(input: RuleNode, rule: String?): String = extractInternal(input, rule, firstOnly = true)

    /** Extracts a list-item link. JSON rows may fill a fixed template from their own fields. */
    fun extractBookUrl(input: RuleNode, rule: String?): String {
        val template = rule?.trim().orEmpty()
        if (input is RuleNode.Html && input.element.normalName() == "a" && template.equals("a@href", ignoreCase = true)) {
            return extractFirst(input, "href")
        }
        if (input !is RuleNode.Json || !template.contains("{{")) return extractFirst(input, rule)
        val row = input.value as? JsonObject ?: return ""
        if (template.length > 4096 || !fixedLinkPrefix.containsMatchIn(template)) return ""
        val output = StringBuilder()
        var cursor = 0
        var count = 0
        for (slot in linkField.findAll(template)) {
            val field = row[slot.groupValues[1]]
            if (++count > 16 || field !is JsonPrimitive || field is JsonNull || field.content.isBlank()) return ""
            val value = field.content
            if (value.trim().isEmpty() || value.length > 512 || value == "." || value == "..") return ""
            output.append(template, cursor, slot.range.first)
            output.append(SourceCharset.queryEncode(value, Charsets.UTF_8))
            if (output.length > 8192 || output.length > maxOutput) return ""
            cursor = slot.range.last + 1
        }
        output.append(template, cursor, template.length)
        if (count == 0 || output.length > 8192 || output.length > maxOutput) return ""
        val url = output.toString()
        return if (invalidLinkLiteral.containsMatchIn(url)) "" else url
    }

    /** Runs a sandboxed `@js:` post-processor over the value the base rule extracted. */
    fun extractWithScripts(
        input: RuleNode,
        rule: String?,
        rawSource: String = "",
        firstOnly: Boolean = false,
    ): String {
        if (rule.isNullOrEmpty()) return ""
        val (remaining, simpleKeys) = applyPuts(input, rule)
        readStandaloneGet(remaining)?.let { return it }
        val prepared = interpolateGets(remaining)
        val marker = RuleTokenizer.indexOfTopLevel(prepared, "@js:", ignoreCase = true)
        if (marker < 0) {
            val value = extractPrepared(input, prepared, firstOnly)
            simpleKeys.forEach { session.put(it, value) }
            return value
        }
        val baseRule = prepared.substring(0, marker)
        val tail = prepared.substring(marker + 4).trim()
        val firstHash = tail.indexOf("##")
        val script = if (firstHash < 0) tail else tail.substring(0, firstHash).trim()
        if (script.isEmpty()) throw RuleFormatException("JavaScript 后处理规则不能为空。")
        if (!ScriptSandbox.isSandboxed(script)) {
            throw RuleFormatException("书源规则脚本依赖不支持的宿主接口，或超过沙箱限制。")
        }
        val extracted = if (baseRule.isBlank()) rawSource else extractPrepared(input, baseRule, firstOnly)
        var value = ScriptSandbox.evaluate(script, extracted)
        if (value.length > maxOutput) throw RuleFormatException("脚本处理结果过大。")
        if (firstHash >= 0) {
            val cleanup = ContentReplacement.parseField(tail.substring(firstHash))
            val pattern = cleanup.pattern
            if (!pattern.isNullOrEmpty() && value.isNotEmpty()) {
                value = try {
                    ContentReplacement.applyRegex(
                        value,
                        pattern,
                        cleanup.replacement,
                        cleanup.firstMatchOnly,
                        maxOutput,
                        rejectEmptyMatches = true,
                    )
                } catch (_: IllegalStateException) {
                    value
                }
            }
        }
        simpleKeys.forEach { session.put(it, value) }
        return value
    }

    /** Turns a sandboxed list-script result into row nodes. */
    fun nodesFromScriptList(value: String): List<RuleNode> {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return emptyList()
        if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
            val decoded = BoundedJson.parseOrNull(trimmed)
            if (decoded is JsonArray) {
                if (decoded.size > MAX_SCRIPT_LIST_ITEMS) throw RuleFormatException("脚本列表超过 10000 项。")
                return decoded.map { RuleNode.Json(it) }
            }
            if (decoded is JsonObject) return listOf(RuleNode.Json(decoded))
        }
        if (trimmed.startsWith("<")) {
            val body = Jsoup.parseBodyFragment(trimmed).body()
            val children = body.children()
            if (children.size > MAX_SCRIPT_LIST_ITEMS) throw RuleFormatException("脚本列表超过 10000 项。")
            if (children.isNotEmpty()) return children.map { RuleNode.Html(it) }
        }
        val lines = trimmed.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.size > MAX_SCRIPT_LIST_ITEMS) throw RuleFormatException("脚本列表超过 10000 项。")
        return lines.map { RuleNode.Json(JsonPrimitive(it)) }
    }

    private fun extractInternal(input: RuleNode, rule: String?, firstOnly: Boolean): String {
        if (rule.isNullOrEmpty()) return ""
        val (remaining, simpleKeys) = applyPuts(input, rule)
        readStandaloneGet(remaining)?.let { return it }
        val value = extractPrepared(input, interpolateGets(remaining), firstOnly)
        simpleKeys.forEach { session.put(it, value) }
        return value
    }

    private fun extractPrepared(input: RuleNode, prepared: String, firstOnly: Boolean): String {
        // Some packs wrap a complete selector chain in template delimiters. Only unwrap
        // a declarative chain. Never promote arbitrary expressions to executable code.
        val trimmed = prepared.trim()
        val expression = if (trimmed.startsWith("{{") && trimmed.endsWith("}}")) {
            val inner = trimmed.substring(2, trimmed.length - 2).trim()
            if (inner.startsWith("@css:", true) || inner.startsWith("@xpath:", true) || isJsonRule(inner)) inner else trimmed
        } else trimmed
        val (operator, branches) = splitCombine(expression)
        if (branches.size == 1) return extractSingle(input, branches[0], firstOnly)
        val values = mutableListOf<String>()
        for (rawBranch in branches) {
            // Recurse so a later `||` branch may still contain `&&` / `%%`.
            val value = extractInternal(input, rawBranch, firstOnly)
            if (value.isEmpty()) continue
            values.add(value)
            if (operator == "||") break
        }
        if (values.isEmpty()) return ""
        if (operator == "%%") {
            val parts = values.map { it.split('\n') }
            return interleave(parts).joinToString("\n")
        }
        return values.joinToString("\n")
    }

    private fun extractSingle(input: RuleNode, rawBranch: String, firstOnly: Boolean): String {
        val parts = ContentReplacement.parseField(rawBranch)
        val baseRule = parts.baseRule
        if (baseRule.isBlank()) return ""
        var value = try {
            when {
                isJsonRule(baseRule) -> extractJson(input, baseRule, firstOnly)
                XPathSubset.looksLikeXPath(baseRule) -> extractXPath(input, baseRule, firstOnly)
                else -> extractCss(input, baseRule, firstOnly)
            }
        } catch (_: RuleFormatException) {
            ""
        }
        val pattern = parts.pattern
        if (!pattern.isNullOrEmpty() && value.isNotEmpty()) {
            value = try {
                ContentReplacement.applyRegex(
                    value,
                    pattern,
                    parts.replacement,
                    parts.firstMatchOnly,
                    maxOutput,
                    rejectEmptyMatches = true,
                )
            } catch (_: IllegalStateException) {
                // Invalid cleanup and budget failures leave the extracted value intact.
                value
            }
        }
        return value
    }

    private fun selectCombined(input: RuleNode, rule: String, allowThrow: Boolean): List<RuleNode> {
        val (operator, branches) = splitCombine(rule)
        if (branches.size == 1) return selectSingle(input, branches[0].trim(), swallowErrors = !allowThrow)
        val results = mutableListOf<List<RuleNode>>()
        for (rawBranch in branches) {
            val nodes = selectCombined(input, rawBranch.trim(), allowThrow = false)
            if (nodes.isEmpty()) continue
            results.add(nodes)
            if (operator == "||") break
        }
        if (results.isEmpty()) return emptyList()
        if (operator == "%%") return interleave(results)
        return results.flatten()
    }

    private fun selectSingle(input: RuleNode, branch: String, swallowErrors: Boolean): List<RuleNode> {
        if (branch.isEmpty()) return emptyList()
        val base = ContentReplacement.parseField(branch).baseRule
        if (base.isBlank()) return emptyList()
        return try {
            when {
                // A list rule that lands on an array selects its rows.
                isJsonRule(base) -> jsonValues(input, base).flatMap { value ->
                    if (value is JsonArray) value.map { RuleNode.Json(it) } else listOf(RuleNode.Json(value))
                }
                XPathSubset.looksLikeXPath(base) -> {
                    XPathSubset.elements(html(input), XPathSubset.parse(base)).map { RuleNode.Html(it) }
                }
                else -> selectCss(input, base).map { RuleNode.Html(it) }
            }
        } catch (error: RuleFormatException) {
            if (!swallowErrors) throw error
            emptyList()
        }
    }

    /** Stores `@put:` assignments and removes them from the rule. */
    private fun applyPuts(input: RuleNode, rule: String): Pair<String, List<String>> {
        var current = rule
        val simpleKeys = mutableListOf<String>()
        for (match in putPattern.findAll(rule).toList().asReversed()) {
            val body = match.groupValues[1]
            current = current.replaceRange(match.range, "")
            val inner = body.trim().removeSurrounding("{", "}").trim()
            if (inner.startsWith("\"")) {
                val decoded = BoundedJson.parseOrNull(body.trim(), 16) as? JsonObject ?: continue
                for ((key, element) in decoded) {
                    val valueRule = SafeJsonPath.text(element)
                    val extracted = if (valueRule.isBlank()) "" else extractSingle(input, valueRule, firstOnly = false)
                    session.put(key, if (extracted.isNotEmpty() || looksLikeRule(valueRule)) extracted else valueRule)
                }
            } else if (inner.isNotEmpty()) {
                simpleKeys.add(inner)
            }
        }
        return current to simpleKeys
    }

    private fun interpolateGets(rule: String): String =
        getPattern.replace(rule) { session.get(it.groupValues[1].trim()) }

    private fun readStandaloneGet(rule: String): String? {
        val trimmed = rule.trim()
        val match = getPattern.matchEntire(trimmed) ?: return null
        val value = session.get(match.groupValues[1].trim())
        return if (value.length <= maxOutput) value else ""
    }

    private fun splitCombine(rule: String): Pair<String?, List<String>> {
        val andAt = RuleTokenizer.indexOfTopLevel(rule, "&&")
        val orAt = RuleTokenizer.indexOfTopLevel(rule, "||")
        val pctAt = RuleTokenizer.indexOfTopLevel(rule, "%%")
        val candidates = mutableListOf<Pair<Int, String>>()
        if (andAt >= 0) candidates.add(andAt to "&&")
        if (orAt >= 0) candidates.add(orAt to "||")
        if (pctAt >= 0) candidates.add(pctAt to "%%")
        if (candidates.isEmpty()) return null to listOf(rule)
        val operator = candidates.minByOrNull { it.first }!!.second
        return operator to RuleTokenizer.splitTopLevel(rule, operator)
    }

    private fun extractJson(input: RuleNode, rule: String, firstOnly: Boolean): String {
        val output = StringBuilder()
        val values = jsonValues(input, rule)
        for (value in if (firstOnly) values.take(1) else values) {
            val text = SafeJsonPath.text(value)
            if (text.isEmpty()) continue
            if (output.length + text.length > maxOutput) throw RuleFormatException("规则提取出的内容过大，请缩小选择范围。")
            if (output.isNotEmpty()) output.append('\n')
            output.append(text)
        }
        return output.toString()
    }

    private fun jsonValues(input: RuleNode, rule: String): List<JsonElement?> {
        val wrapped = (input as? RuleNode.Json)?.value
            ?: throw RuleFormatException("当前规则需要 JSON 输入。")
        val path = rule.replaceFirst(jsonPrefix, "")
        return SafeJsonPath.values(wrapped, path)
    }

    private fun extractXPath(input: RuleNode, rule: String, firstOnly: Boolean): String {
        val query = XPathSubset.parse(rule)
        val elements = XPathSubset.elements(html(input), query)
        val output = StringBuilder()
        for (element in if (firstOnly) elements.take(1) else elements) {
            val value = elementValue(element, query.accessor)
            if (value.isEmpty()) continue
            if (output.length + value.length > maxOutput) throw RuleFormatException("规则提取出的内容过大，请缩小选择范围。")
            if (output.isNotEmpty()) output.append('\n')
            output.append(value)
        }
        return output.toString()
    }

    private fun selectCss(input: RuleNode, rule: String): List<Element> {
        val root = html(input)
        val legacyText = legacyTextQuery(rule, forSelection = true)
        if (legacyText != null) return legacyTextElements(root, legacyText.text)
        val parts = cssParts(rule, forSelection = true)
        val steps = parts.legacySteps
        return when {
            steps != null -> selectLegacyChain(root, steps)
            parts.selector.isEmpty() -> listOf(root)
            else -> querySelectorAllSafe(root, parts.selector)
        }
    }

    private fun extractCss(input: RuleNode, rule: String, firstOnly: Boolean): String {
        val root = html(input)
        val legacyText = legacyTextQuery(rule)
        val parts = if (legacyText == null) cssParts(rule) else CssParts("", legacyText.accessor, null)
        val elements = when {
            legacyText != null -> legacyTextElements(root, legacyText.text)
            parts.legacySteps != null -> selectLegacyChain(root, parts.legacySteps)
            parts.selector.isEmpty() -> listOf(root)
            else -> querySelectorAllSafe(root, parts.selector)
        }
        val output = StringBuilder()
        for (element in if (firstOnly) elements.take(1) else elements) {
            val value = elementValue(element, parts.accessor)
            if (value.isEmpty()) continue
            if (output.length + value.length > maxOutput) throw RuleFormatException("规则提取出的内容过大，请缩小选择范围。")
            if (output.isNotEmpty()) output.append('\n')
            output.append(value)
        }
        return output.toString()
    }

    private fun html(input: RuleNode): Element =
        (input as? RuleNode.Html)?.element ?: throw RuleFormatException("当前规则需要 HTML 输入。")

    private data class CssParts(val selector: String, val accessor: String, val legacySteps: List<String>?)

    private data class LegacyTextQuery(val text: String, val accessor: String)

    private fun cssParts(rule: String, forSelection: Boolean = false): CssParts {
        val trimmed = rule.trim()
        if (!forSelection && bareAccessor.matches(trimmed)) return CssParts("", trimmed, null)
        val explicitCss = rule.startsWith("@css:", ignoreCase = true)
        if (!explicitCss) {
            val parts = rule.split('@')
            val legacy = parts.any { part ->
                val lower = part.trimStart().lowercase()
                lower.startsWith("class.") || lower.startsWith("id.") || lower.startsWith("tag.")
            }
            if (legacy) {
                val selectorParts = parts.map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
                val accessor = if (forSelection || selectorParts.size == 1) {
                    "text"
                } else {
                    selectorParts.removeAt(selectorParts.lastIndex)
                }
                return CssParts("", accessor.trim(), selectorParts)
            }
        }
        var selector = rule.replaceFirst(cssPrefix, "")
        if (forSelection) return CssParts(selector.trim(), "text", null)
        val index = selector.lastIndexOf('@')
        val accessor = if (index < 0) "text" else selector.substring(index + 1)
        if (index >= 0) selector = selector.substring(0, index)
        return CssParts(selector.trim(), accessor.trim(), null)
    }

    private fun legacyTextQuery(rule: String, forSelection: Boolean = false): LegacyTextQuery? {
        val trimmed = rule.trim()
        if (trimmed.startsWith("@")) return null
        val accessorAt = trimmed.lastIndexOf('@')
        val selector = if (accessorAt < 0) trimmed else trimmed.substring(0, accessorAt).trim()
        if (!selector.startsWith("text.", ignoreCase = true) || selector.length <= 5) return null
        return LegacyTextQuery(
            text = selector.substring(5),
            accessor = if (forSelection || accessorAt < 0) "text" else trimmed.substring(accessorAt + 1).trim(),
        )
    }

    private fun legacyTextElements(root: Element, expected: String): List<Element> {
        val output = mutableListOf<Element>()
        if (elementValue(root, "text") == expected) output.add(root)
        for (element in root.select("*")) {
            if (element !== root && elementValue(element, "text") == expected) output.add(element)
        }
        return output
    }

    private fun legacySelector(raw: String): String {
        val part = raw.trim()
        val lower = part.lowercase()
        return when {
            lower.startsWith("class.") -> "." + part.substring(6)
            lower.startsWith("id.") -> "#" + part.substring(3)
            lower.startsWith("tag.") -> part.substring(4)
            else -> part
        }
    }

    /** Queries [root], honouring the legacy `tag.a.0` positional suffix. */
    private fun querySelectorAllSafe(root: Element, selector: String): List<Element> {
        val parts = RuleTokenizer.splitTopLevel(selector, ",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { splitIndexes(it) }
        if (parts.none { it.second.isNotEmpty() }) return queryAll(root, selector)
        val selected = LinkedHashSet<Element>()
        for ((base, indexes) in parts) selected.addAll(applyIndexes(queryAll(root, base), indexes))
        return selected.toList()
    }

    private fun selectLegacyChain(root: Element, steps: List<String>): List<Element> {
        var current = listOf(root)
        for (step in steps) {
            if (current.isEmpty()) return emptyList()
            val (base, indexes) = splitIndexes(legacySelector(step))
            val matches = LinkedHashSet<Element>()
            for (element in current) {
                if (base.isEmpty()) matches.add(element) else matches.addAll(queryAll(element, base))
            }
            current = applyIndexes(matches.toList(), indexes)
        }
        return current
    }

    private fun splitIndexes(selector: String): Pair<String, List<Int>> {
        var base = selector.trim()
        val indexes = mutableListOf<Int>()
        while (true) {
            val match = trailingIndex.find(base) ?: break
            indexes.add(0, match.groupValues[1].toInt())
            base = base.substring(0, match.range.first).trim()
        }
        return base to indexes
    }

    private fun applyIndexes(matches: List<Element>, indexes: List<Int>): List<Element> {
        if (indexes.isEmpty()) return matches
        val picked = mutableListOf<Element>()
        for (index in indexes) {
            val resolved = if (index < 0) matches.size + index else index
            if (resolved in matches.indices) picked.add(matches[resolved])
        }
        return picked
    }

    private fun queryAll(root: Element, selector: String): List<Element> = try {
        if (selector.isEmpty()) listOf(root) else root.select(selector)
    } catch (_: Exception) {
        // A selector no engine accepts simply matches nothing.
        emptyList()
    }

    private fun elementValue(element: Element, accessor: String): String {
        val clean = if (element.select("script, style").isEmpty()) {
            element
        } else {
            element.clone().apply { select("script, style").remove() }
        }
        return when (accessor.lowercase()) {
            "text" -> if (clean.selectFirst("br") == null) clean.text().trim() else clean.wholeText().trim()
            "owntext" -> clean.textNodes().joinToString(" ") { it.wholeText }.trim()
            "textnodes" -> clean.textNodes().map { it.wholeText.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
            "html" -> clean.outerHtml()
            else -> clean.attr(accessor).trim()
        }
    }

    private companion object {
        const val MAX_SCRIPT_LIST_ITEMS = 10_000

        val putPattern = Regex("""@put:(\{[^}]*\})""", RegexOption.IGNORE_CASE)
        val getPattern = Regex("""@get:\{([^}]*)\}""", RegexOption.IGNORE_CASE)
        val cssPrefix = Regex("""^@css:""", RegexOption.IGNORE_CASE)
        val jsonPrefix = Regex("""^@json:""", RegexOption.IGNORE_CASE)
        val bareAccessor = Regex("""^(?:text|ownText|textNodes|html|href|src|data-[\w-]+|aria-[\w-]+)$""")
        val trailingIndex = Regex("""\.(-?\d+)$""")
        val linkField = Regex("""\{\{\$\.([a-zA-Z_][a-zA-Z0-9_]{0,63})\}\}""")
        val fixedLinkPrefix = Regex("""^(?:/(?!/)|https?://[a-zA-Z0-9.-]+(?::[0-9]{1,5})?/)""")
        val invalidLinkLiteral = Regex("""[{}<>\s\\\x00-\x1f]|##|@js:""", RegexOption.IGNORE_CASE)

        fun looksLikeRule(value: String): Boolean {
            val trimmed = value.trimStart().lowercase()
            return trimmed.startsWith("@") ||
                trimmed.startsWith("$") ||
                trimmed.startsWith("/") ||
                trimmed.startsWith("class.") ||
                trimmed.startsWith("id.") ||
                trimmed.startsWith("tag.") ||
                trimmed.startsWith("text.")
        }

        fun <T> interleave(groups: List<List<T>>): List<T> {
            if (groups.isEmpty()) return emptyList()
            val output = mutableListOf<T>()
            val width = groups.first().size
            for (index in 0 until width) {
                for (group in groups) if (index < group.size) output.add(group[index])
            }
            return output
        }
    }
}
