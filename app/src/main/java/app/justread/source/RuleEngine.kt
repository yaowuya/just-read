package app.justread.source

import app.justread.text.ContentNormalizer
import app.justread.text.ContentReplacement
import app.justread.text.SafeRegex
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import java.net.URI

data class ExploreKind(
    val title: String,
    val url: String? = null,
    val type: String = "url",
    val options: List<String> = emptyList(),
    val needsScript: Boolean = false,
    val action: String? = null,
    val defaultValue: String? = null,
)

data class SearchHit(
    val sourceUrl: String,
    val sourceName: String,
    val name: String,
    val author: String,
    val bookUrl: String,
    val intro: String = "",
    val coverUrl: String? = null,
    val category: String = "",
    val wordCount: String = "",
    val latestChapter: String = "",
)

class RuleSession(initial: Map<String, String> = emptyMap()) {
    private val values = linkedMapOf<String, String>()

    init {
        // Stored variables are untrusted input: keep only entries this session could write.
        for ((key, value) in initial) {
            val normalized = key.trim()
            if (normalized.isEmpty() || normalized.length > MAX_KEY || value.length > MAX_VALUE) continue
            if (normalized !in values && values.size >= MAX_ENTRIES) break
            values[normalized] = value
        }
    }

    fun get(key: String): String = values[key.trim()] ?: ""

    /** A read-only copy for script globals and for carrying values across rule stages. */
    fun snapshot(): Map<String, String> = values.toMap()

    fun put(key: String, value: String) {
        val normalized = key.trim()
        if (normalized.isEmpty() || normalized.length > MAX_KEY || value.length > MAX_VALUE) {
            error("规则变量超出安全限制。")
        }
        if (normalized !in values && values.size >= MAX_ENTRIES) error("规则变量数量超出安全限制。")
        values[normalized] = value
    }

    private companion object {
        const val MAX_ENTRIES = 32
        const val MAX_KEY = 64
        const val MAX_VALUE = 4096
    }
}

data class RemoteChapter(
    val title: String,
    val url: String?,
    val vip: Boolean = false,
    val paid: Boolean = false,
    val volume: Boolean = false,
)

/** Optional inputs one search call may add to the four arguments it always takes. */
data class SearchOptions(
    /** The address the response actually came from, used to resolve relative links. */
    val pageUrl: String? = null,
    /**
     * `bookUrlPattern`: when the final search address matches, the response is a detail page,
     * not a result list. It is not a per-hit URL filter.
     */
    val urlPattern: String? = null,
    /** `ruleBookInfo`, used by the detail-page fallback. */
    val infoRules: JsonObject? = null,
)

/** Descriptive fields one detail page can provide. */
data class BookInfo(
    val name: String = "",
    val author: String = "",
    val intro: String = "",
    val kind: String = "",
    val coverUrl: String? = null,
    val lastChapter: String = "",
    val wordCount: String = "",
    val updateTime: String = "",
)

/** One field of an imported source and what this runtime does with it. */
data class CapabilityNote(val field: String, val status: String, val note: String)

/**
 * The declarative source runtime: reading rules, building links and bounding every step.
 *
 * Nothing here touches the network. Callers fetch a page with [SourceHttp] and hand the body
 * to the matching function; relative links are resolved against the address the body came
 * from and must stay on the source's own origin.
 */
object RuleEngine {
    const val MAX_CHAPTERS = 10_000
    const val MAX_TOC_PAGES = 500
    const val MAX_STALLED_TOC_PAGES = 10
    const val MAX_CONTENT_PAGES = 50
    const val MAX_DOM_NODES = 50_000
    const val MAX_DOM_DEPTH = 128
    const val MAX_OUTPUT = 2 * 1024 * 1024
    const val MAX_SEARCH_TARGETS = 8
    const val MAX_PAGINATION_LINKS = 16

    private const val TEMPLATE_OPEN = "JrOpen0"
    private const val TEMPLATE_CLOSE = "JrClose0"
    private val templateSlot = Regex("""\{\{[^}]*\}\}""")
    private val illegalUriChars = setOf(' ', '"', '<', '>', '\\', '^', '`', '{', '}', '|')
    private val htmlTag = Regex("""</?[a-zA-Z][^>]*>""")
    private val tagStart = Regex("""<[a-zA-Z]""")
    private val bookNameNoise = Regex("""\s+作\s*者.*|\s+\S+\s+著""")
    private val bookAuthorNoise = Regex("""^\s*作\s*者[:：\s]+|\s+著""")
    private val voidTags = setOf(
        "area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "param", "source", "track", "wbr",
    )
    private val scriptMarkers = Regex("""@js:|<js>|</js>|@webjs:|<webjs>""", RegexOption.IGNORE_CASE)

    /** The root object of a stored source definition, or null when it cannot be read. */
    fun rootObject(rawJson: String): JsonObject? = BoundedJson.parseOrNull(rawJson, BoundedJson.MAX_IMPORT_DEPTH) as? JsonObject

    fun ruleObject(rawJson: String, key: String): JsonObject? {
        val root = rootObject(rawJson) ?: return null
        return when (val element = root[key]) {
            is JsonObject -> element
            is JsonPrimitive -> element.contentOrNull
                ?.let { BoundedJson.parseOrNull(it, BoundedJson.MAX_IMPORT_DEPTH) as? JsonObject }
            else -> null
        }
    }

    fun field(rules: JsonObject?, key: String): String =
        (rules?.get(key) as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

    /** Legado's `checkKeyWord` is a plain health-check probe, not a search-result filter. */
    fun checkKeyword(rawJson: String): String? {
        val value = field(ruleObject(rawJson, "ruleSearch"), "checkKeyWord")
        return value.takeIf {
            it.isNotBlank() && !it.contains("http") && !it.contains("::") &&
                !it.contains("++") && !it.contains("--")
        }
    }

    fun search(
        html: String,
        sourceUrl: String,
        sourceName: String,
        rules: JsonObject?,
        options: SearchOptions = SearchOptions(),
        session: RuleSession = RuleSession(),
    ): List<SearchHit> {
        val pageUrl = options.pageUrl ?: sourceUrl
        val detailPattern = options.urlPattern?.takeIf { SafeRegex.isSafe(it) }?.let { Regex(it) }
        // Legado 用 bookUrlPattern 判断“搜索地址被带到了详情页”，不是过滤每条命中的链接。
        if (detailPattern?.matches(pageUrl) == true) {
            return listOfNotNull(detailHit(html, pageUrl, sourceUrl, sourceName, options.infoRules, session))
        }
        val rawListRule = field(rules, "bookList").trimStart()
        val reversed = rawListRule.startsWith("-")
        val listRule = rawListRule.removePrefix("-").removePrefix("+").trim()
        if (listRule.isEmpty()) {
            return if (detailPattern == null) {
                listOfNotNull(detailHit(html, pageUrl, sourceUrl, sourceName, options.infoRules, session))
            } else emptyList()
        }
        val interpreter = RuleInterpreter(session)
        // A scripted list gets its rows from the raw body. JSONPath field rules describe those
        // rows, not the page, so do not make root() parse an HTML search page as JSON first.
        val root = if (interpreter.isWholeScriptRule(listRule)) {
            RuleNode.Html(document(html))
        } else {
            root(html, listOf(listRule) + SEARCH_FIELDS.map { field(rules, it) })
        }
        val selected = interpreter.selectWithScripts(root, listRule, rawSource = html, baseUrl = pageUrl)
        val items = if (reversed) selected.asReversed() else selected
        val hits = items.mapNotNull { element ->
            val name = bookName(
                interpreter.extractWithScripts(element, field(rules, "name"), firstOnly = true, baseUrl = pageUrl),
            ).trim()
            val bookUrl = absUrl(pageUrl, interpreter.extractBookUrl(element, field(rules, "bookUrl"), baseUrl = pageUrl))
            if (name.isEmpty() || bookUrl == null || !sameOrigin(sourceUrl, bookUrl)) return@mapNotNull null
            SearchHit(
                sourceUrl = sourceUrl,
                sourceName = sourceName,
                name = name,
                author = bookAuthor(
                    interpreter.extractWithScripts(element, field(rules, "author"), firstOnly = true, baseUrl = pageUrl),
                ).trim().ifEmpty { "佚名" },
                bookUrl = bookUrl,
                intro = interpreter.extractWithScripts(element, field(rules, "intro"), baseUrl = pageUrl).trim(),
                coverUrl = absUrl(
                    pageUrl,
                    interpreter.extractWithScripts(element, field(rules, "coverUrl"), firstOnly = true, baseUrl = pageUrl),
                ),
                category = kindList(interpreter.extractWithScripts(element, field(rules, "kind"), baseUrl = pageUrl)),
                wordCount = shortLabel(
                    interpreter.extractWithScripts(element, field(rules, "wordCount"), firstOnly = true, baseUrl = pageUrl),
                    40,
                ),
                latestChapter = shortLabel(
                    interpreter.extractWithScripts(element, field(rules, "lastChapter"), firstOnly = true, baseUrl = pageUrl),
                    120,
                ),
            )
        }.distinctBy { it.bookUrl }
        if (hits.isEmpty() && detailPattern == null) {
            return listOfNotNull(detailHit(html, pageUrl, sourceUrl, sourceName, options.infoRules, session))
        }
        return hits
    }

    /**
     * A search response that is already a detail page; returns null when the rules cannot name it.
     * A zero-result search page can share a URL shape with a detail page, so an incompatible
     * info rule must yield an empty result instead of failing the whole source.
     */
    private fun detailHit(
        html: String,
        pageUrl: String,
        sourceUrl: String,
        sourceName: String,
        infoRules: JsonObject?,
        session: RuleSession,
    ): SearchHit? = try {
        if (infoRules == null || !sameOrigin(sourceUrl, pageUrl)) {
            null
        } else {
            val info = infoFields(html, pageUrl, infoRules, session)
            if (info.name.isBlank()) {
                null
            } else {
                SearchHit(
                    sourceUrl = sourceUrl,
                    sourceName = sourceName,
                    name = info.name,
                    author = info.author.ifBlank { "佚名" },
                    bookUrl = pageUrl,
                    intro = info.intro,
                    coverUrl = info.coverUrl,
                    category = info.kind,
                    wordCount = info.wordCount,
                    latestChapter = info.lastChapter,
                )
            }
        }
    } catch (_: RuleFormatException) {
        null
    }

    /** `次数/毫秒` or a single number meaning that many requests per second; 0 means unlimited. */
    fun paceMillis(rawJson: String): Long {
        val raw = (rootObject(rawJson)?.get("concurrentRate") as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        if (raw.isBlank() || raw == "0") return 0
        val parts = raw.split("/")
        val times = parts[0].trim().toIntOrNull() ?: return 0
        val window = if (parts.size == 2) parts[1].trim().toLongOrNull() ?: 1000L else 1000L
        if (times <= 0 || window <= 0) return 0
        return (window / times).coerceIn(0, 5_000)
    }

    fun tocUrl(
        html: String,
        pageUrl: String,
        rules: JsonObject?,
        session: RuleSession = RuleSession(),
    ): String {
        val rule = field(rules, "tocUrl")
        if (rule.isEmpty()) return pageUrl
        val root = root(html, listOf(rule, field(rules, "name"), field(rules, "intro")))
        val link = RuleInterpreter(session).extractWithScripts(
            root,
            rule,
            rawSource = html,
            firstOnly = true,
            baseUrl = pageUrl,
        )
        return absUrl(pageUrl, link) ?: pageUrl
    }

    fun infoName(html: String, pageUrl: String, rules: JsonObject?, session: RuleSession = RuleSession()): String =
        infoFields(html, pageUrl, rules, session).name

    fun infoIntro(html: String, pageUrl: String, rules: JsonObject?, session: RuleSession = RuleSession()): String =
        infoFields(html, pageUrl, rules, session).intro

    /** Reads every descriptive field one detail page offers. */
    fun infoFields(
        html: String,
        pageUrl: String,
        rules: JsonObject?,
        session: RuleSession = RuleSession(),
    ): BookInfo {
        if (rules == null) return BookInfo()
        val root = root(html, rules.values.mapNotNull { (it as? JsonPrimitive)?.contentOrNull })
        val interpreter = RuleInterpreter(session)
        val init = field(rules, "init")
        val scoped = if (init.isNotEmpty() && !scriptMarkers.containsMatchIn(init)) interpreter.scope(root, init) else root
        fun first(key: String): String =
            interpreter.extractWithScripts(scoped, field(rules, key), rawSource = html, firstOnly = true, baseUrl = pageUrl)
        fun all(key: String): String =
            interpreter.extractWithScripts(scoped, field(rules, key), rawSource = html, baseUrl = pageUrl)
        return BookInfo(
            name = bookName(first("name")),
            author = bookAuthor(first("author")),
            intro = all("intro").trim(),
            kind = kindList(all("kind")),
            coverUrl = absUrl(pageUrl, first("coverUrl")),
            lastChapter = shortLabel(first("lastChapter"), 120),
            wordCount = shortLabel(first("wordCount"), 40),
            updateTime = shortLabel(first("updateTime"), 40),
        )
    }

    /** True when the source marks its catalog as newest-first with a leading `-`. */
    fun tocReversed(rules: JsonObject?): Boolean = field(rules, "chapterList").trimStart().startsWith("-")

    fun chapters(
        html: String,
        pageUrl: String,
        sourceUrl: String,
        rules: JsonObject?,
        session: RuleSession = RuleSession(),
    ): List<RemoteChapter> {
        val rawListRule = field(rules, "chapterList")
        val reversed = rawListRule.trimStart().startsWith("-")
        val listRule = rawListRule.trimStart().removePrefix("-").removePrefix("+").trim().ifEmpty { "a" }
        val nameRule = field(rules, "chapterName").ifEmpty { "@text" }
        val urlRule = field(rules, "chapterUrl").ifEmpty { "@href" }
        val interpreter = RuleInterpreter(session)
        // Script rows may carry JSONPath fields while the catalog page itself is HTML.
        val root = if (interpreter.isWholeScriptRule(listRule)) {
            RuleNode.Html(document(html))
        } else {
            root(html, listOf(listRule, nameRule, urlRule))
        }
        val items = interpreter.selectWithScripts(root, listRule, rawSource = html, baseUrl = pageUrl)
        if (items.size > MAX_CHAPTERS) error("目录超过 $MAX_CHAPTERS 章，已拒绝而不是截断。")
        val unique = LinkedHashMap<String, RemoteChapter>()
        for (element in items) {
            val title = interpreter.extractWithScripts(element, nameRule, firstOnly = true, baseUrl = pageUrl).trim()
            if (title.isEmpty()) continue
            val url = absUrl(
                pageUrl,
                interpreter.extractWithScripts(element, urlRule, firstOnly = true, baseUrl = pageUrl),
            )
            if (url != null && !sameOrigin(sourceUrl, url)) continue
            val chapter = RemoteChapter(
                title = title,
                url = url,
                vip = flag(
                    interpreter.extractWithScripts(element, field(rules, "isVip"), firstOnly = true, baseUrl = pageUrl),
                ),
                paid = flag(
                    interpreter.extractWithScripts(element, field(rules, "isPay"), firstOnly = true, baseUrl = pageUrl),
                ),
                volume = flag(
                    interpreter.extractWithScripts(element, field(rules, "isVolume"), firstOnly = true, baseUrl = pageUrl),
                ),
            )
            val key = url?.substringBefore('#') ?: "volume:${unique.size}:$title"
            if (!unique.containsKey(key)) unique[key] = chapter
            if (unique.size > MAX_CHAPTERS) error("目录超过 $MAX_CHAPTERS 章，已拒绝而不是截断。")
        }
        val ordered = unique.values.toList()
        return if (reversed) ordered.asReversed() else ordered
    }

    /**
     * Paragraphs of one content page.
     *
     * [chapterTitle] lets the leading duplicate of the title be dropped; [applyReplaceRegex]
     * runs the chapter cleanup on this page's text. A caller that has every page should use
     * [pageParagraphs] per page and [normalizeChapter] once, so the cleanup sees the chapter.
     */
    fun paragraphs(
        html: String,
        pageUrl: String,
        rules: JsonObject?,
        chapterTitle: String = "",
        applyReplaceRegex: Boolean = true,
        session: RuleSession = RuleSession(),
    ): List<String> = ContentNormalizer.normalize(
        pageParagraphs(html, pageUrl, rules, applyReplaceRegex, session),
        chapterTitle,
    )

    /** Raw paragraphs of one content page, before chapter-level cleanup. */
    fun pageParagraphs(
        html: String,
        pageUrl: String,
        rules: JsonObject?,
        applyReplaceRegex: Boolean = false,
        session: RuleSession = RuleSession(),
    ): List<String> {
        val rule = field(rules, "content").ifEmpty { "@CSS:body@html" }
        val root = root(html, listOf(rule, field(rules, "title"), field(rules, "nextContentUrl")))
        val extracted = RuleInterpreter(session).extractWithScripts(root, rule, rawSource = html, baseUrl = pageUrl)
        val selectorPart = rule.substringBefore("##").trim()
        val looksLikeHtml = selectorPart.endsWith("@html", ignoreCase = true) ||
            htmlTag.containsMatchIn(rule) ||
            htmlTag.containsMatchIn(extracted)
        val paragraphs = if (looksLikeHtml) {
            ContentNormalizer.splitParagraphs(fragmentText(extracted), decode = false)
        } else {
            ContentNormalizer.splitParagraphs(extracted)
        }
        if (!applyReplaceRegex) return paragraphs
        return applyReplaceRegex(paragraphs, rules)
    }

    /** Applies `ruleContent.replaceRegex` to already extracted paragraphs. */
    fun applyReplaceRegex(paragraphs: List<String>, rules: JsonObject?): List<String> {
        val rule = field(rules, "replaceRegex")
        if (rule.isBlank() || !ContentReplacement.isSupported(rule)) return paragraphs
        val replaced = try {
            ContentReplacement.apply(paragraphs.joinToString("\n"), rule)
        } catch (_: IllegalStateException) {
            // An unsafe or oversized cleanup must not make the chapter unreadable.
            return paragraphs
        }
        return ContentNormalizer.splitParagraphs(replaced, decode = false)
    }

    /** Whole-chapter cleanup and paragraph normalisation for concatenated pages. */
    fun normalizeChapter(paragraphs: List<String>, rules: JsonObject?, chapterTitle: String): List<String> =
        ContentNormalizer.normalize(applyReplaceRegex(paragraphs, rules), chapterTitle)

    /** The title a content page declares for itself, or an empty string. */
    fun contentTitle(
        html: String,
        pageUrl: String,
        rules: JsonObject?,
        session: RuleSession = RuleSession(),
    ): String {
        val rule = field(rules, "title")
        if (rule.isBlank()) return ""
        val root = root(html, listOf(rule, field(rules, "content")))
        return RuleInterpreter(session).extractWithScripts(
            root,
            rule,
            rawSource = html,
            firstOnly = true,
            baseUrl = pageUrl,
        ).trim()
    }

    /** The first valid next-page link of a content page, or null when paging ends. */
    fun nextContentUrl(
        html: String,
        pageUrl: String,
        sourceUrl: String,
        rules: JsonObject?,
        session: RuleSession = RuleSession(),
    ): String? = paginationLinks(
        html,
        pageUrl,
        sourceUrl,
        field(rules, "nextContentUrl"),
        firstPage = true,
        session = session,
    ).firstOrNull()

    /** The first valid next-page link of a catalog page, or null when paging ends. */
    fun nextTocUrl(
        html: String,
        pageUrl: String,
        sourceUrl: String,
        rules: JsonObject?,
        session: RuleSession = RuleSession(),
    ): String? = paginationLinks(
        html,
        pageUrl,
        sourceUrl,
        field(rules, "nextTocUrl"),
        firstPage = true,
        session = session,
    ).firstOrNull()

    /**
     * Same-origin page links a paging rule produced, in rule order and without duplicates.
     *
     * A link that is not a usable same-origin HTTP(S) address is skipped so one bad entry
     * cannot strand a chapter. [boundary] is the next chapter's address: paging never crosses it.
     */
    fun paginationLinks(
        html: String,
        pageUrl: String,
        sourceUrl: String,
        rule: String,
        firstPage: Boolean,
        boundary: String? = null,
        session: RuleSession = RuleSession(),
    ): List<String> {
        if (rule.isBlank()) return emptyList()
        val root = root(html, listOf(rule))
        val value = RuleInterpreter(session).extractWithScripts(
            root,
            rule,
            rawSource = html,
            firstOnly = !firstPage,
            baseUrl = pageUrl,
        )
        var values = value.split('\n')
        val trimmed = value.trimStart()
        if (trimmed.startsWith("[")) {
            val decoded = BoundedJson.parseOrNull(trimmed, 16) as? JsonArray
            if (decoded != null && decoded.all { it is JsonPrimitive && it.isString }) {
                values = decoded.map { (it as JsonPrimitive).content }
            }
        }
        val links = LinkedHashSet<String>()
        for (raw in values) {
            if (raw.isBlank()) continue
            val link = absUrl(pageUrl, raw) ?: continue
            if (!sameOrigin(sourceUrl, link)) continue
            links.add(link)
            if (!firstPage) break
        }
        links.remove(pageUrl)
        if (boundary != null) links.removeAll { sameLink(it, boundary) }
        return links.take(MAX_PAGINATION_LINKS)
    }

    fun exploreKinds(exploreUrl: String, sourceUrl: String): List<ExploreKind> {
        val trimmed = exploreUrl.trim()
        if (trimmed.isEmpty()) return emptyList()
        if (trimmed.startsWith("@js", ignoreCase = true) || trimmed.startsWith("<js", ignoreCase = true)) {
            return listOf(ExploreKind(title = "发现", needsScript = true))
        }
        if (trimmed.startsWith("[") || trimmed.startsWith("{")) return exploreKindJson(trimmed, sourceUrl)
        return trimmed.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.mapNotNull { line ->
            val parts = line.split("::", limit = 2)
            if (parts.size == 2) parts[0].trim() to parts[1].trim() else "发现" to line
        }.mapNotNull { (title, href) ->
            if (href.contains("@js", true) || href.contains("<js", true)) {
                return@mapNotNull ExploreKind(title = title.ifEmpty { "发现" }, needsScript = true)
            }
            val url = absUrl(sourceUrl, href) ?: return@mapNotNull null
            if (!sameOrigin(sourceUrl, url)) return@mapNotNull null
            ExploreKind(title = title.ifEmpty { "发现" }, url = url, type = "url")
        }.toList()
    }

    fun exploreLinks(exploreUrl: String, sourceUrl: String): List<Pair<String, String>>? {
        val kinds = exploreKinds(exploreUrl, sourceUrl)
        if (kinds.any { it.needsScript } && kinds.none { it.url != null }) return null
        return kinds.mapNotNull { kind ->
            val url = kind.url ?: return@mapNotNull null
            kind.title to url
        }
    }

    private fun exploreKindJson(text: String, sourceUrl: String): List<ExploreKind> {
        val element = BoundedJson.parseOrNull(text, BoundedJson.MAX_IMPORT_DEPTH) ?: return emptyList()
        val items = when (element) {
            is JsonArray -> element
            is JsonObject -> JsonArray(listOf(element))
            else -> return emptyList()
        }
        return items.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val title = (obj["title"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty().ifEmpty { "发现" }
            val type = (obj["type"] as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase().orEmpty().ifEmpty { "url" }
            val href = (obj["url"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            val action = (obj["action"] as? JsonPrimitive)?.contentOrNull?.trim()
            val defaultValue = (obj["default"] as? JsonPrimitive)?.contentOrNull
            val options = (obj["chars"] as? JsonArray)?.mapNotNull {
                (it as? JsonPrimitive)?.contentOrNull
            }.orEmpty()
            val scripted = href.contains("@js", true) || href.contains("<js", true) ||
                action?.contains("@js", true) == true || action?.contains("<js", true) == true ||
                type == "button" && !action.isNullOrBlank()
            if (scripted && type == "button") {
                return@mapNotNull ExploreKind(
                    title = title,
                    type = type,
                    options = options,
                    needsScript = true,
                    action = action,
                    defaultValue = defaultValue,
                )
            }
            val url = href.takeIf { it.isNotEmpty() }?.let { absUrl(sourceUrl, it) }?.takeIf { sameOrigin(sourceUrl, it) }
            ExploreKind(
                title = title,
                url = url,
                type = type,
                options = options,
                needsScript = scripted && url == null,
                action = action,
                defaultValue = defaultValue,
            )
        }
    }

    /**
     * The address one search template addresses.
     *
     * Returns null when the template names a variable nobody supplied or cannot be a URL, so
     * callers can move on to the next template.
     */
    fun buildUrl(sourceUrl: String, template: String, key: String, page: Int): String? = try {
        RequestPlanner.plan(sourceUrl, template, mapOf("key" to key, "page" to page.toString())).url
    } catch (_: IllegalStateException) {
        null
    }

    /** A full request for one template, including method, body, headers and charset. */
    fun planRequest(
        sourceUrl: String,
        rawJson: String,
        template: String,
        variables: Map<String, String>,
    ): SourceRequest {
        val merged = RequestPlanner.sourceVariables(rawJson) + variables
        val resolved = resolveTemplate(rawJson, template, merged)
        val headerScript = RequestPlanner.headerScript(rawJson)
        val headers = if (headerScript == null) {
            RequestPlanner.staticHeaders(rawJson)
        } else {
            headerScriptHeaders(headerScript, merged, sourceUrl)
        }
        return RequestPlanner.plan(sourceUrl, resolved, merged, headers)
    }

    /** Runs a sandboxed `<js>` / `@js:` request template; a plain template is returned as is. */
    fun resolveTemplate(rawJson: String, template: String, variables: Map<String, String>): String {
        val script = RequestPlanner.requestScript(template) ?: return template
        if (!ScriptSandbox.isSandboxed(script)) {
            error("书源请求脚本需要宿主接口，沙箱不能执行。")
        }
        val result = ScriptSandbox.evaluate(script, "", baseUrl = variables["baseUrl"] ?: "", globals = variables)
        if (result.isBlank()) error("书源请求脚本没有返回地址。")
        return result.trim()
    }

    private fun headerScriptHeaders(script: String, variables: Map<String, String>, sourceUrl: String): Map<String, String> {
        val result = ScriptSandbox.evaluate(script, "", baseUrl = sourceUrl, globals = variables)
        val decoded = BoundedJson.parseOrNull(result.trim(), 16) as? JsonObject
            ?: error("书源请求头脚本没有返回对象。")
        return RequestPlanner.headerFields(decoded)
    }

    /** One search template per line, skipping comments; a whole-value script stays one target. */
    fun searchTargets(searchUrl: String): List<String> {
        if (RequestPlanner.requestScript(searchUrl) != null) return listOf(searchUrl.trim())
        val trimmed = searchUrl.trim()
        if (trimmed.startsWith("[")) {
            val decoded = BoundedJson.parseOrNull(trimmed, 16) as? JsonArray
            if (decoded != null && decoded.all { it is JsonPrimitive && it.isString }) {
                return decoded.map { (it as JsonPrimitive).content.trim() }.filter { it.isNotEmpty() }.take(MAX_SEARCH_TARGETS)
            }
        }
        val lines = searchUrl.split(Regex("""\r?\n""")).map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("//") && !it.startsWith("#") }
        if (lines.isEmpty()) return emptyList()
        if (lines.size > MAX_SEARCH_TARGETS) error("搜索地址最多 $MAX_SEARCH_TARGETS 条。")
        return lines
    }

    /** A safe `bookUrlPattern` regex, or null when the source declares none that can run. */
    fun bookUrlPattern(rawJson: String): String? =
        text(rawJson, "bookUrlPattern").takeIf { it.isNotBlank() && SafeRegex.isSafe(it) }

    /** What this runtime does with the fields one source declares. */
    fun capabilities(rawJson: String): List<CapabilityNote> {
        val root = rootObject(rawJson) ?: return emptyList()
        val notes = mutableListOf<CapabilityNote>()
        fun note(field: String, status: String, message: String) {
            notes.add(CapabilityNote(field, status, message))
        }
        val text = { key: String -> (root[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty() }
        if (text("loginUrl").isNotEmpty() || text("loginUi").isNotEmpty()) {
            note("loginUrl/loginUi", "retained", "登录流程不会执行，字段只保留。")
        }
        if (root.containsKey("cookieJar") || text("cookie").isNotEmpty()) {
            note("cookie", "retained", "不会保存或重放 Cookie。")
        }
        if (text("jsLib").isNotEmpty()) {
            val safe = ScriptSandbox.isSandboxed(text("jsLib"))
            note("jsLib", if (safe) "partial" else "retained", if (safe) "只作为受限沙箱的函数库，不单独运行。" else "包含宿主接口，不会执行。")
        }
        if (RequestPlanner.headerScript(rawJson) != null) {
            note("header", "implemented", "请求头脚本在受限沙箱中执行。")
        }
        if (RequestPlanner.requestScript(text("searchUrl")) != null) {
            note("searchUrl", "implemented", "搜索地址脚本在受限沙箱中执行。")
        }
        val supportedOptions = setOf("method", "body", "headers", "charset", "retry")
        val ignoredOptions = sortedSetOf<String>()
        for (template in listOf(text("searchUrl"), text("exploreUrl"))) {
            ignoredOptions += RequestPlanner.optionKeys(template) - supportedOptions
        }
        if (ignoredOptions.isNotEmpty()) {
            note("request options", "retained", "${ignoredOptions.joinToString()} 选项不会执行。")
        }
        if (text("concurrentRate").isNotEmpty()) note("concurrentRate", "implemented", "按书源声明限速。")
        if (text("bookUrlPattern").isNotEmpty()) {
            note("bookUrlPattern", if (bookUrlPattern(rawJson) != null) "implemented" else "retained", "用于检测搜索跳转到详情页；只接受安全正则。")
        }
        if (field(ruleObject(rawJson, "ruleSearch"), "checkKeyWord").isNotEmpty()) {
            note("checkKeyWord", "implemented", "健康检查使用配置的探测词，不按它过滤搜索结果。")
        }
        val content = ruleObject(rawJson, "ruleContent")
        if (field(content, "replaceRegex").isNotEmpty()) {
            val supported = ContentReplacement.isSupported(field(content, "replaceRegex"))
            note("ruleContent.replaceRegex", if (supported) "implemented" else "retained", "不安全或不支持的清洗规则会被跳过。")
        }
        val review = root["ruleReview"]
        if (review != null) {
            note("ruleReview", "retained", "评论规则不进入阅读流程。")
        }
        val type = (root["bookSourceType"] as? JsonPrimitive)?.contentOrNull
        if (type != null && type != "0") note("bookSourceType", "retained", "只有文字书源会参与搜索和阅读。")
        return notes
    }

    private fun text(rawJson: String, key: String): String =
        (rootObject(rawJson)?.get(key) as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

    fun sameOrigin(sourceUrl: String, other: String): Boolean = origin(sourceUrl) == origin(other)

    /** Compares two addresses ignoring the fragment but keeping the query. */
    fun sameLink(left: String, right: String): Boolean =
        left.substringBefore('#') == right.substringBefore('#')

    fun origin(url: String): String? = try {
        val uri = URI(url.replace(templateSlot, "x"))
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (!uri.userInfo.isNullOrBlank()) return null
        val host = uri.host?.lowercase() ?: return null
        // A scheme's default port names the same origin whether it is written or implied.
        val port = uri.port
        val suffix = if (port == -1 || (scheme == "http" && port == 80) || (scheme == "https" && port == 443)) "" else ":$port"
        "$scheme://$host$suffix"
    } catch (_: Exception) {
        null
    }

    fun hostOf(url: String): String? = try {
        URI(url.replace(templateSlot, "x")).host
    } catch (_: Exception) {
        null
    }

    /**
     * Resolves [href] against [base] into an absolute HTTP(S) address without credentials.
     *
     * Characters that cannot appear in a URL are percent-encoded; `{{name}}` template slots
     * survive so a discover category can be resolved before its variables are known.
     */
    fun absUrl(base: String, href: String?): String? {
        val raw = href?.trim().orEmpty()
        if (raw.isEmpty() || raw.startsWith("javascript:", ignoreCase = true) || raw.startsWith("data:", ignoreCase = true) ||
            raw.startsWith("file:", ignoreCase = true) || raw.startsWith("vbscript:", ignoreCase = true)
        ) {
            return null
        }
        val prepared = escape(raw.replace("{{", TEMPLATE_OPEN).replace("}}", TEMPLATE_CLOSE))
        return try {
            val resolved = if (prepared.startsWith("http://", ignoreCase = true) || prepared.startsWith("https://", ignoreCase = true)) {
                URI(prepared)
            } else {
                URI(escape(base.replace(templateSlot, "x"))).resolve(prepared)
            }
            // The JDK keeps a leading `..` that climbs above the site root; RFC 3986 removes it.
            val normalized = resolved.normalize()
            val path = normalized.rawPath.orEmpty()
            val text = if ("/.." in path) {
                buildString {
                    append(normalized.scheme).append("://").append(normalized.rawAuthority)
                    append(removeDotSegments(path))
                    normalized.rawQuery?.let { append('?').append(it) }
                    normalized.rawFragment?.let { append('#').append(it) }
                }
            } else {
                normalized.toASCIIString()
            }
            if (origin(text) == null) return null
            text.replace(TEMPLATE_OPEN, "{{").replace(TEMPLATE_CLOSE, "}}")
        } catch (_: Exception) {
            null
        }
    }

    private fun removeDotSegments(path: String): String {
        val output = mutableListOf<String>()
        var rest = path
        while (rest.isNotEmpty()) {
            when {
                rest.startsWith("../") -> rest = rest.removePrefix("../")
                rest.startsWith("./") -> rest = rest.removePrefix("./")
                rest.startsWith("/./") -> rest = "/" + rest.removePrefix("/./")
                rest == "/." -> rest = "/"
                rest.startsWith("/../") -> {
                    if (output.isNotEmpty()) output.removeAt(output.lastIndex)
                    rest = "/" + rest.removePrefix("/../")
                }
                rest == "/.." -> {
                    if (output.isNotEmpty()) output.removeAt(output.lastIndex)
                    rest = "/"
                }
                rest == "." || rest == ".." -> rest = ""
                else -> {
                    val end = rest.indexOf('/', if (rest.startsWith('/')) 1 else 0).let { if (it < 0) rest.length else it }
                    output += rest.substring(0, end)
                    rest = rest.substring(end)
                }
            }
        }
        return output.joinToString("")
    }

    private fun escape(text: String): String = buildString(text.length) {
        for (char in text) {
            if (char.code < 0x20 || char.code == 0x7f || char in illegalUriChars) {
                char.toString().toByteArray(Charsets.UTF_8).forEach { append('%').append(String.format("%02X", it.toInt() and 0xff)) }
            } else {
                append(char)
            }
        }
    }

    fun jsonPath(text: String, path: String): String {
        val root = BoundedJson.parseOrNull(text) ?: return ""
        return try {
            SafeJsonPath.values(root, path).mapNotNull { SafeJsonPath.text(it).takeIf(String::isNotEmpty) }.joinToString("\n")
        } catch (_: IllegalStateException) {
            ""
        }
    }

    private val SEARCH_FIELDS = listOf(
        "name", "author", "intro", "kind", "coverUrl", "wordCount", "lastChapter", "bookUrl", "updateTime",
    )

    /** The node source rules start from: JSON when any rule is a JSONPath, else the HTML document. */
    fun root(content: String, rules: Iterable<String>): RuleNode {
        val interpreter = RuleInterpreter()
        if (rules.any { interpreter.isJsonRule(it) }) {
            return RuleNode.Json(BoundedJson.parse(content))
        }
        return RuleNode.Html(document(content))
    }

    private fun document(content: String): Element {
        checkMarkup(content)
        val parsed = Jsoup.parse(content)
        checkTree(parsed)
        return parsed.selectFirst("html") ?: parsed.body()
    }

    /** Visible text of an HTML fragment, with a line break at every block boundary. */
    fun fragmentText(markup: String): String {
        checkMarkup(markup)
        val fragment = Jsoup.parseBodyFragment(markup)
        checkTree(fragment)
        val buffer = StringBuilder()
        visit(fragment.body(), buffer, 0)
        return buffer.toString()
    }

    private fun visit(node: Node, buffer: StringBuilder, depth: Int) {
        if (depth > MAX_DOM_DEPTH) return
        if (node is TextNode) {
            buffer.append(node.wholeText)
            return
        }
        val block = node is Element && node.normalName() in ContentNormalizer.blockTags
        if (node is Element && node.normalName() in setOf("script", "style")) return
        if (block) buffer.append('\n')
        for (child in node.childNodes()) visit(child, buffer, depth + 1)
        if (block) buffer.append('\n')
    }

    private fun checkMarkup(content: String) {
        if (content.length > MAX_OUTPUT) error("书源页面结构过大，已停止解析。")
        if (tagStart.findAll(content).take(MAX_DOM_NODES + 1).count() > MAX_DOM_NODES) {
            error("书源页面结构过大，已停止解析。")
        }
        if (approximateDepth(content) > MAX_DOM_DEPTH) error("书源页面结构过深或节点过多。")
    }

    /** Nesting depth of unclosed start tags, used to refuse pathological markup before parsing. */
    private fun approximateDepth(content: String): Int {
        var depth = 0
        var max = 0
        var index = 0
        while (index < content.length) {
            val open = content.indexOf('<', index)
            if (open < 0 || open + 1 >= content.length) break
            val next = content[open + 1]
            when {
                next == '!' -> {
                    val end = content.indexOf('>', open)
                    index = if (end < 0) content.length else end + 1
                    continue
                }
                next == '?' -> {
                    val end = content.indexOf("?>", open)
                    index = if (end < 0) content.length else end + 2
                    continue
                }
                next == '/' -> {
                    val end = content.indexOf('>', open)
                    if (end < 0) break
                    if (depth > 0) depth--
                    index = end + 1
                }
                next.isLetter() -> {
                    val end = content.indexOf('>', open)
                    if (end < 0) break
                    val name = content.substring(open + 1, end).takeWhile { !it.isWhitespace() && it != '/' }.lowercase()
                    val selfClosing = content[end - 1] == '/' || name in voidTags
                    if (!selfClosing) {
                        if (name == "script" || name == "style") {
                            val close = content.indexOf("</$name", end, ignoreCase = true)
                            index = if (close < 0) content.length else close
                            continue
                        }
                        depth++
                        if (depth > max) max = depth
                    }
                    index = end + 1
                }
                else -> index = open + 1
            }
        }
        return max
    }

    private fun checkTree(root: Node) {
        val pending = ArrayDeque<Pair<Node, Int>>()
        pending.addLast(root to 0)
        var visited = 0
        while (pending.isNotEmpty()) {
            val (node, depth) = pending.removeLast()
            if (++visited > MAX_DOM_NODES || depth > MAX_DOM_DEPTH) {
                error("书源页面结构过深或节点过多。")
            }
            for (child in node.childNodes()) pending.addLast(child to depth + 1)
        }
    }

    private fun flag(value: String): Boolean {
        val text = value.trim().lowercase()
        return text.isNotEmpty() && text != "0" && text != "false" && text != "否"
    }

    private fun bookName(value: String): String = value.replace(bookNameNoise, "").trim()

    private fun bookAuthor(value: String): String = value.replace(bookAuthorNoise, "").trim()

    private fun kindList(value: String): String =
        value.split(Regex("""\r?\n""")).map { it.trim() }.filter { it.isNotEmpty() }.joinToString(",").take(1000)

    private fun shortLabel(value: String, limit: Int): String {
        val text = value.trim().replace(Regex("""\s+"""), " ")
        return if (text.length <= limit) text else text.substring(0, limit)
    }
}
