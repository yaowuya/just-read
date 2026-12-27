package app.justread.importing

import app.justread.domain.Book
import app.justread.domain.ChapterMeta
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.TextNode
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.net.URI
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

object EpubImporter {
    const val MAX_BYTES = 20 * 1024 * 1024
    const val MAX_ENTRIES = 2048
    const val MAX_ENTRY_BYTES = 4 * 1024 * 1024
    const val MAX_UNCOMPRESSED = 50 * 1024 * 1024
    const val MAX_CHAPTERS = 2000
    const val MAX_PARAGRAPHS = 100_000
    const val MAX_TEXT = 20 * 1024 * 1024
    private val textTypes = setOf("application/xhtml+xml", "text/html")
    private val xmlDeclaration = Regex("<!\\s*(doctype|entity)\\b", RegexOption.IGNORE_CASE)
    private val markupStart = java.util.regex.Pattern.compile("<[A-Za-z]")
    private val inlineWhitespace = Regex("[\\t\\r\\n ]+")
    private val blocks = setOf("p", "div", "br", "li", "h1", "h2", "h3", "section", "article", "blockquote")
    private val ignored = setOf("script", "style", "noscript", "iframe", "object", "embed", "audio", "video", "svg", "math", "img")

    fun parse(bytes: ByteArray, fileName: String, id: String, now: Long): ImportedBook {
        if (bytes.isEmpty()) error("EPUB 文件为空。")
        if (bytes.size > MAX_BYTES) error("EPUB 不能超过 20 MiB。")
        if (!fileName.endsWith(".epub", ignoreCase = true)) error("请选择扩展名为 .epub 的本地电子书。")
        val files = try {
            readZip(bytes)
        } catch (_: ZipException) {
            error("EPUB 压缩包已损坏或格式不受支持。")
        }
        val mime = files["mimetype"] ?: error("不是标准的 EPUB 文件。")
        if (!mime.stored || !mime.bytes.contentEquals("application/epub+zip".toByteArray())) error("不是标准的 EPUB 文件。")
        if ("META-INF/encryption.xml" in files) error("不支持加密或 DRM EPUB。")
        val containerEntry = files.required("META-INF/container.xml")
        if (containerEntry.bytes.size > 65_536) error("EPUB 容器目录过大。")
        val container = xml(containerEntry.bytes, "EPUB 容器")
        val root = elements(container, "rootfile").firstOrNull() ?: error("EPUB 缺少有效的书籍目录。")
        if (attr(root, "media-type") != "application/oebps-package+xml") error("EPUB 缺少有效的书籍目录。")
        val opfPath = resolve("", attr(root, "full-path")) ?: error("EPUB 缺少有效的书籍目录。")
        val pack = xml(files.required(opfPath).bytes, "EPUB 目录")
        val title = metadata(pack, "title") ?: fallbackTitle(fileName)
        val author = metadata(pack, "creator") ?: "本地 EPUB"
        val manifest = linkedMapOf<String, Resource>()
        for (item in elements(pack, "item")) {
            val itemId = attr(item, "id")
            val path = resolve(opfPath, attr(item, "href")) ?: error("EPUB 目录包含无效章节资源。")
            if (itemId.isBlank() || itemId in manifest) error("EPUB 目录包含无效章节资源。")
            manifest[itemId] = Resource(path, attr(item, "media-type"))
        }
        val spine = elements(pack, "itemref")
        if (spine.size > MAX_CHAPTERS) error("EPUB 章节过多。")
        val chapters = mutableListOf<Pair<String, List<String>>>()
        var paragraphs = 0
        var characters = 0
        for ((index, ref) in spine.withIndex()) {
            val item = manifest[attr(ref, "idref")] ?: error("EPUB 阅读顺序引用无效。")
            if (item.type !in textTypes) continue
            val page = html(files.required(item.path).bytes)
            val name = page.body().selectFirst("h1,h2,h3")?.text()?.trim()?.take(256)?.takeIf { it.isNotEmpty() }
                ?: "第 ${index + 1} 章"
            val body = chapterText(page, name)
            if (body.isEmpty()) continue
            paragraphs += body.size
            characters += body.sumOf { it.length }
            if (paragraphs > MAX_PARAGRAPHS || characters > MAX_TEXT) error("EPUB 正文超过限制。")
            chapters += name to body
        }
        if (chapters.isEmpty()) error("EPUB 中没有可阅读的正文。")
        val metas = chapters.mapIndexed { index, (name, body) ->
            ChapterMeta(id = "$id-$index", title = name, paragraphCount = body.size, cached = true)
        }
        return ImportedBook(
            book = Book(
                id = id,
                title = title,
                author = author,
                description = "从 $fileName 导入的本地 EPUB。",
                category = "本地",
                coverStyle = 4,
                sourceLabel = "本地导入",
                provenance = "由你导入的本地 EPUB。",
                addedAt = now,
                chapters = metas,
            ),
            paragraphs = metas.mapIndexed { index, meta -> meta.id to chapters[index].second }.toMap(),
        )
    }

    private fun html(bytes: ByteArray): Document {
        val markup = decode(bytes)
        // Regex.findAll 每次 next 都会为整段输入新建 Matcher，长章在 Android 上代价很高。
        // 每份 XHTML 独立复用一个匹配器，仍在解析 DOM 前拒绝第 30,001 个起始标签。
        val tags = markupStart.matcher(markup)
        var tagCount = 0
        while (tags.find()) {
            if (++tagCount > 30_000) error("EPUB XHTML 结构过大。")
        }
        val page = Jsoup.parse(markup)
        val pending = ArrayDeque<Pair<org.jsoup.nodes.Node, Int>>()
        pending.addLast(page to 0)
        var nodes = 0
        while (pending.isNotEmpty()) {
            val (node, depth) = pending.removeLast()
            if (++nodes > 30_000 || depth > 64) error("EPUB XHTML 结构过深或过大。")
            node.childNodes().forEach { pending.addLast(it to depth + 1) }
        }
        return page
    }

    private fun chapterText(page: Document, title: String): List<String> {
        val buffer = StringBuilder()
        fun visit(node: org.jsoup.nodes.Node) {
            if (node is TextNode) {
                buffer.append(node.wholeText.replace(inlineWhitespace, " "))
                return
            }
            val tag = node.normalName()
            if (tag in ignored) return
            val block = tag in blocks
            if (block) buffer.append('\n')
            node.childNodes().forEach(::visit)
            if (block) buffer.append('\n')
        }
        visit(page.body())
        return buffer.lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
            .let { if (it.firstOrNull() == title) it.drop(1) else it }
    }

    private data class Entry(val bytes: ByteArray, val stored: Boolean)
    private data class Resource(val path: String, val type: String)

    private fun readZip(bytes: ByteArray): Map<String, Entry> {
        val files = linkedMapOf<String, Entry>()
        val seen = hashSetOf<String>()
        val buffer = ByteArray(8192)
        var total = 0L
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val path = canonical(entry.name.removeSuffix("/")) ?: error("EPUB 包含无效的资源路径。")
                if (seen.size >= MAX_ENTRIES || !seen.add(path)) error("EPUB 条目数量无效或过多。")
                if (entry.size > MAX_ENTRY_BYTES) error("EPUB 包含过大的资源。")
                val data = ByteArrayOutputStream()
                while (true) {
                    val read = zip.read(buffer)
                    if (read < 0) break
                    if (entry.isDirectory || data.size() + read > MAX_ENTRY_BYTES) error("EPUB 包含无效或过大的资源。")
                    total += read
                    if (total > MAX_UNCOMPRESSED) error("EPUB 解压后的内容过大。")
                    data.write(buffer, 0, read)
                }
                if (!entry.isDirectory) files[path] = Entry(data.toByteArray(), entry.method == ZipEntry.STORED)
            }
        }
        if (files.isEmpty()) error("EPUB 压缩包已损坏或格式不受支持。")
        return files
    }

    private fun decode(bytes: ByteArray): String = try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
    } catch (_: CharacterCodingException) {
        error("EPUB 资源的 UTF-8 编码无效。")
    }

    private fun xml(bytes: ByteArray, label: String): org.w3c.dom.Document {
        val input = decode(bytes)
        if (xmlDeclaration.containsMatchIn(input)) error("$label 包含不受支持的文档类型声明。")
        val document = try {
            // Android and the desktop JDK expose different sets of XML parser flags.
            // The input is already decoded as UTF-8 and declarations are rejected above.
            val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            factory.newDocumentBuilder().apply {
                setEntityResolver { _, _ -> throw SAXException("External entities are disabled") }
            }.parse(InputSource(StringReader(input)))
        } catch (_: Exception) {
            error("$label 无法解析。")
        }
        val stack = ArrayDeque<Pair<Node, Int>>()
        stack.addLast(document to 0)
        var nodes = 0
        while (stack.isNotEmpty()) {
            val (node, depth) = stack.removeLast()
            if (++nodes > 20_000 || depth > 64) error("$label 结构过深或过大。")
            val children = node.childNodes
            for (index in 0 until children.length) stack.addLast(children.item(index) to depth + 1)
        }
        return document
    }

    private fun elements(doc: org.w3c.dom.Document, local: String): List<Element> {
        val nodes = doc.getElementsByTagNameNS("*", local)
        return List(nodes.length) { nodes.item(it) as Element }
    }

    private fun metadata(doc: org.w3c.dom.Document, local: String): String? =
        elements(doc, local).firstOrNull()?.textContent?.trim()?.take(256)?.takeIf(String::isNotEmpty)

    private fun attr(element: Element, name: String): String = element.getAttribute(name).trim()

    private fun resolve(from: String, href: String): String? {
        val uri = runCatching { URI(href) }.getOrNull() ?: return null
        if (uri.isAbsolute || uri.rawAuthority != null || uri.rawQuery != null) return null
        val path = uri.path?.takeIf { it.isNotBlank() && !it.startsWith('/') && '\\' !in it } ?: return null
        val parts = from.substringBeforeLast('/', "").split('/').filter { it.isNotEmpty() }.toMutableList()
        for (part in path.split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> if (parts.isEmpty()) return null else parts.removeAt(parts.lastIndex)
                else -> parts.add(part)
            }
        }
        return canonical(parts.joinToString("/"))
    }

    fun canonical(raw: String?): String? {
        if (raw.isNullOrBlank() || raw.length > 512 || '\\' in raw || ':' in raw || '\u0000' in raw) return null
        return raw.takeUnless { it.split('/').any { part -> part.isEmpty() || part == "." || part == ".." } }
    }

    private fun Map<String, Entry>.required(path: String): Entry = this[path] ?: error("EPUB 缺少 $path。")

    private fun fallbackTitle(name: String): String = name.substringAfterLast('/').substringAfterLast('\\')
        .replace(Regex("\\.epub$", RegexOption.IGNORE_CASE), "").trim().ifEmpty { "未命名书籍" }
}
