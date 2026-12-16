package app.justread.rss

import app.justread.domain.RssSource
import app.justread.source.RuleEngine
import app.justread.source.RuleInterpreter
import app.justread.source.RuleNode
import app.justread.text.ContentNormalizer
import org.jsoup.Jsoup
import org.w3c.dom.Element
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

data class RssItem(
    val title: String,
    val link: String,
    val summary: String,
    val published: String = "",
)

data class RssPage(
    val title: String,
    val items: List<RssItem>,
    val nextUrl: String? = null,
)

/**
 * Reads a subscription: standard RSS/Atom XML, or a page described by the source's own rules.
 *
 * Nothing here fetches. Callers request one page at a time through the source transport, so
 * every address stays on the subscription's own origin.
 */
object RssFeedParser {
    const val MAX_ITEMS = 100
    const val MAX_PAGES = 10
    private const val MAX_CHARS = 2 * 1024 * 1024
    private val htmlTag = Regex("""</?[a-zA-Z][^>]*>""")

    fun categories(source: RssSource): List<Pair<String, String>> {
        val raw = source.sortUrl.trim()
        if (raw.isEmpty()) return listOf(source.name to source.url)
        val parsed = raw.lineSequence().flatMap { it.split("&&").asSequence() }.map { it.trim() }.filter { it.isNotEmpty() }
            .mapNotNull { line ->
                val parts = line.split("::", limit = 2)
                val title = if (parts.size == 2) parts[0].trim() else source.name
                val href = if (parts.size == 2) parts[1].trim() else line
                val url = RuleEngine.absUrl(source.url, href) ?: return@mapNotNull null
                if (!RuleEngine.sameOrigin(source.url, url)) return@mapNotNull null
                title.ifEmpty { source.name } to url
            }.toList()
        return parsed.ifEmpty { listOf(source.name to source.url) }
    }

    fun pageUrl(template: String, page: Int, base: String): String? {
        val expanded = template.replace(Regex("""\{\{\s*page\s*\}\}"""), page.toString())
        val url = RuleEngine.absUrl(base, expanded) ?: return null
        return url.takeIf { RuleEngine.sameOrigin(base, it) }
    }

    /** One session may read at most [MAX_PAGES] pages of a declarative list. */
    fun canPage(page: Int): Boolean = page in 1..MAX_PAGES

    fun parse(xml: String, source: RssSource, pageUrl: String): RssPage {
        val trimmed = xml.trim()
        if (trimmed.isEmpty()) error("订阅内容是空的。")
        if (trimmed.length > MAX_CHARS) error("订阅内容过大。")
        if (source.ruleArticles.isNotBlank()) return fromRules(trimmed, source, pageUrl)
        if (looksLikeFeed(trimmed)) return fromXml(trimmed, pageUrl, source.url)
        return fromRules(trimmed, source.copy(ruleArticles = source.ruleArticles.ifBlank { "item, entry" }), pageUrl)
    }

    fun articleText(html: String, source: RssSource, pageUrl: String): List<String> {
        val rule = source.ruleContent
        if (rule.isBlank()) {
            val doc = Jsoup.parse(html)
            doc.select("script,style,noscript").remove()
            val paragraphs = doc.select("p").map { it.text().trim() }.filter { it.isNotEmpty() }
            if (paragraphs.isNotEmpty()) return paragraphs
            return doc.body()?.text()?.trim()?.takeIf { it.isNotEmpty() }?.let(::listOf).orEmpty()
        }
        val root = RuleEngine.root(html, listOf(rule))
        val extracted = RuleInterpreter().extractWithScripts(root, rule, rawSource = html)
        return if (htmlTag.containsMatchIn(extracted)) {
            ContentNormalizer.splitParagraphs(RuleEngine.fragmentText(extracted), decode = false)
        } else {
            ContentNormalizer.splitParagraphs(extracted)
        }
    }

    private val feedTag = Regex("""<(?:[\w.-]+:)?(?:rss|feed|rdf)(?=[\s/>])""", RegexOption.IGNORE_CASE)
    private fun looksLikeFeed(text: String): Boolean = text.startsWith("<") && feedTag.containsMatchIn(text)

    private fun fromRules(html: String, source: RssSource, pageUrl: String): RssPage {
        val listRule = source.ruleArticles.ifBlank { "item, entry, article" }
        val root = RuleEngine.root(html, listOf(listRule, source.ruleTitle, source.ruleLink, source.ruleNextPage))
        val articles = RuleInterpreter().select(root, listRule)
        val items = articles.mapNotNull { element ->
            val session = RuleInterpreter()
            val title = textOf(element, session, source.ruleTitle.ifBlank { "title" })
            val link = RuleEngine.absUrl(pageUrl, linkOf(element, session, source.ruleLink.ifBlank { "link" }))
            if (title.isBlank() || link == null || !RuleEngine.sameOrigin(source.url, link)) return@mapNotNull null
            RssItem(
                title = title,
                link = link,
                summary = textOf(element, session, source.ruleDescription.ifBlank { "description, summary" }),
                published = textOf(element, session, source.rulePubDate.ifBlank { "pubDate, updated" }),
            )
        }.distinctBy { it.link }.take(MAX_ITEMS)
        val next = source.ruleNextPage.takeIf { it.isNotBlank() }?.let { rule ->
            RuleEngine.absUrl(pageUrl, RuleInterpreter().extractFirst(root, rule))
        }?.takeIf { RuleEngine.sameOrigin(source.url, it) }
        return RssPage(source.name, items, next)
    }

    private fun fromXml(xml: String, pageUrl: String, origin: String): RssPage {
        if (xml.contains("<!DOCTYPE", true) || xml.contains("<!ENTITY", true)) error("订阅内容包含不受支持的文档类型。")
        val document = try {
            // Android doesn't support all JDK parser flags. Parse the exact checked characters
            // (not bytes reinterpreted via an XML encoding declaration), and refuse external data.
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                isExpandEntityReferences = false
            }
            factory.newDocumentBuilder().apply {
                setEntityResolver { _, _ -> throw SAXException("不支持外部实体。") }
            }.parse(InputSource(StringReader(xml)))
        } catch (_: Exception) {
            error("订阅内容不是有效的 XML。")
        }
        val items = mutableListOf<RssItem>()
        val links = mutableSetOf<String>()
        val nodes = document.getElementsByTagName("*")
        for (i in 0 until nodes.length) {
            val node = nodes.item(i) as? Element ?: continue
            val local = node.localName ?: continue
            if (local != "item" && local != "entry") continue
            val title = childText(node, "title")
            val link = childLink(node) ?: continue
            val absolute = RuleEngine.absUrl(pageUrl, link) ?: continue
            if (!RuleEngine.sameOrigin(origin, absolute) || !links.add(absolute.substringBefore('#'))) continue
            items.add(
                RssItem(
                    title = title.ifBlank { absolute },
                    link = absolute,
                    summary = childText(node, "description").ifBlank { childText(node, "summary") }.ifBlank { childText(node, "content") },
                    published = childText(node, "pubDate").ifBlank { childText(node, "published") }.ifBlank { childText(node, "updated") },
                ),
            )
            if (items.size >= MAX_ITEMS) break
        }
        val root = document.documentElement
        val feed = if (root.localName == "feed") root else children(root, "channel").firstOrNull()
        val title = feed?.let { childText(it, "title") }.orEmpty()
        // Only a direct channel/feed child may continue this list, never an article's link.
        val next = feed?.let { children(it, "link") }?.firstNotNullOfOrNull { link ->
            if (!link.getAttribute("rel").trim().equals("next", ignoreCase = true)) return@firstNotNullOfOrNull null
            val href = link.getAttribute("href").trim().ifBlank { link.textContent.orEmpty().trim() }
            // URI.resolve("?cursor=…") on the JDK drops the last path segment.
            val address = if (href.startsWith('?')) pageUrl.substringBefore('#').substringBefore('?') + href else href
            RuleEngine.absUrl(pageUrl, address)?.substringBefore('#')?.takeIf {
                RuleEngine.sameOrigin(origin, it) && !RuleEngine.sameLink(pageUrl, it)
            }
        }
        return RssPage(title, items, next)
    }

    private fun children(parent: Element, local: String): Sequence<Element> {
        val nodes = parent.childNodes
        return (0 until nodes.length).asSequence().mapNotNull { nodes.item(it) as? Element }.filter { it.localName == local }
    }

    private fun childText(parent: Element, local: String): String =
        children(parent, local).firstOrNull()?.textContent?.trim().orEmpty()

    private fun childLink(parent: Element): String? {
        val children = parent.childNodes
        var fallback: String? = null
        for (i in 0 until children.length) {
            val child = children.item(i)
            if (child !is Element || child.localName != "link") continue
            val rel = child.getAttribute("rel").trim().lowercase()
            val href = child.getAttribute("href").trim()
            val text = child.textContent?.trim().orEmpty()
            val value = href.ifBlank { text }.ifBlank { null }
            if (rel.isEmpty() || rel == "alternate") return value
            if (rel != "self" && rel != "next" && fallback == null) fallback = value
        }
        return fallback
    }

    private fun selector(rule: String): String =
        rule.removePrefix("@CSS:").substringBefore('@').trim().ifBlank { "body" }

    /** Rule value, falling back to the text of a child element named like the rule. */
    private fun textOf(node: RuleNode, session: RuleInterpreter, rule: String): String {
        val value = session.extractFirst(node, rule).trim()
        if (value.isNotEmpty()) return value
        val element = (node as? RuleNode.Html)?.element ?: return ""
        return child(element, rule)?.text()?.trim().orEmpty()
    }

    private fun linkOf(node: RuleNode, session: RuleInterpreter, rule: String): String {
        val value = session.extractFirst(node, rule).trim()
        if (value.isNotEmpty()) return value
        val element = (node as? RuleNode.Html)?.element ?: return ""
        val child = child(element, rule) ?: return ""
        return child.attr("href").ifBlank { child.text() }.trim()
    }

    private fun child(element: org.jsoup.nodes.Element, rule: String): org.jsoup.nodes.Element? = try {
        element.select(selector(rule)).first()
    } catch (_: Exception) {
        null
    }
}
