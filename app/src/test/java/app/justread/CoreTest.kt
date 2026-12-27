package app.justread

import app.justread.data.BackupCodec
import app.justread.domain.Book
import app.justread.domain.ChapterMeta
import app.justread.importing.EpubImporter
import app.justread.importing.TxtImporter
import app.justread.reader.paginate
import app.justread.data.WebDavOptions
import app.justread.domain.TextRule
import app.justread.rss.RssFeedParser
import app.justread.domain.RssSource
import app.justread.source.RuleEngine
import app.justread.source.ScriptSandbox
import app.justread.source.SourceImport
import app.justread.text.TextRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class CoreTest {
    @Test
    fun txtSplitsOnChineseHeadingsAndRejectsOversize() {
        val text = "引言一段\n第一章 出发\n路上\n第二章 回来\n到家"
        val imported = TxtImporter.parse(text.toByteArray(), "海边.txt", "local-1", 10L)
        assertEquals("海边", imported.book.title)
        assertEquals(listOf("引言", "第一章 出发", "第二章 回来"), imported.book.chapters.map { it.title })
        assertEquals(listOf("路上"), imported.paragraphs.getValue(imported.book.chapters[1].id))
        try {
            TxtImporter.parse(ByteArray(TxtImporter.MAX_BYTES + 1), "big.txt", "local-2", 10L)
            error("should reject")
        } catch (error: IllegalStateException) {
            assertTrue(error.message!!.contains("2 MiB"))
        }
    }

    @Test
    fun pagesKeepParagraphAnchors() {
        val pages = paginate(listOf("一二三四五", "六七八"), pageHeight = 4, gap = 0) { it.length }
        assertEquals(0, pages[0].first().paragraphIndex)
        assertTrue(pages.flatten().any { it.paragraphIndex == 1 })
        val joined = pages.flatten().filter { it.paragraphIndex == 0 }.joinToString("") { it.text }
        assertEquals("一二三四五", joined)
    }

    @Test
    fun exploreFormsKeepTextAndSelectKinds() {
        val kinds = RuleEngine.exploreKinds(
            """[{"title":"分类","url":"/xuanhuan","type":"url"},{"title":"关键词","type":"text"},{"title":"脚本按钮","type":"button","action":"<js>host.exit()</js>"}]""",
            "https://example.com",
        )
        assertEquals(listOf("url", "text", "button"), kinds.map { it.type })
        assertEquals(true, kinds.last().needsScript)
        assertEquals("https://example.com/xuanhuan", kinds.first().url)
    }

    @Test
    fun exploreJsonKeepsStaticCategories() {
        val links = RuleEngine.exploreLinks(
            """[{"title":"玄幻","url":"/xuanhuan"},{"title":"脚本","url":"@js:java.lang.System.exit(0)"}]""",
            "https://example.com",
        )
        assertEquals(listOf("玄幻" to "https://example.com/xuanhuan"), links)
    }

    @Test
    fun jsonPathAndXPathReadSimpleValues() {
        assertEquals("月下", RuleEngine.jsonPath("""{"book":{"name":"月下"}}""", "$.book.name"))
        val html = """<div class="book"><a href="/b/1">月下</a></div>"""
        val rules = kotlinx.serialization.json.Json.parseToJsonElement(
            """{"bookList":"@CSS:.book","name":"//a","bookUrl":"@CSS:a@href"}""",
        ) as kotlinx.serialization.json.JsonObject
        assertEquals("月下", RuleEngine.search(html, "http://localhost:8766", "本地", rules).single().name)
    }

    @Test
    fun putAndGetStayInsideOneBookElement() {
        val html = """<div class="book"><a href="/b/1">月下</a><span class="author">原作者</span></div>"""
        val rules = kotlinx.serialization.json.Json.parseToJsonElement(
            """{"bookList":"@CSS:.book","name":"@CSS:a@text@put:{n}","author":"@get:{n}","bookUrl":"@CSS:a@href"}""",
        ) as kotlinx.serialization.json.JsonObject
        val hits = RuleEngine.search(html, "http://localhost:8766", "本地", rules)
        assertEquals("月下", hits.single().author)
    }

    @Test
    fun cssRulesReadTheFixtureShape() {
        val html = """
            <div class="book"><a href="/b/1">月下</a><span class="author">测试</span><p class="intro">简介</p></div>
        """.trimIndent()
        val rules = kotlinx.serialization.json.Json.parseToJsonElement(
            """{"bookList":"@CSS:.book","name":"@CSS:a@text","author":"@CSS:.author@text","intro":"@CSS:.intro@text","bookUrl":"@CSS:a@href"}""",
        ) as kotlinx.serialization.json.JsonObject
        val hits = RuleEngine.search(html, "http://localhost:8766", "本地", rules)
        assertEquals(1, hits.size)
        assertEquals("月下", hits[0].name)
        assertEquals("测试", hits[0].author)
        assertEquals("http://localhost:8766/b/1", hits[0].bookUrl)
    }

    @Test
    fun sourceImportKeepsTextSourcesOnly() {
        val draft = SourceImport.parse(
            """[{"bookSourceUrl":"https://example.com","bookSourceName":"甲","bookSourceType":0},{"bookSourceUrl":"https://example.com/a","bookSourceName":"乙","bookSourceType":1}]""",
        )
        assertEquals(listOf("甲"), draft.sources.map { it.name })
        assertEquals(1, draft.skipped)
    }

    @Test
    fun backupRoundTripRejectsWrongPassword() {
        val payload = app.justread.data.BackupPayload(
            books = listOf(
                Book(
                    id = "b1",
                    title = "浮生",
                    author = "沈复",
                    chapters = listOf(ChapterMeta("c1", "卷一", paragraphCount = 1, cached = true)),
                ),
            ),
        )
        val secret = "page".toCharArray()
        val bytes = BackupCodec.encode(payload, secret.copyOf())
        val preview = BackupCodec.preview(bytes, "page".toCharArray())
        assertEquals("浮生", preview.books.single().title)
        try {
            BackupCodec.decode(bytes, "nope".toCharArray())
            error("should reject")
        } catch (error: IllegalStateException) {
            assertTrue(error.message!!.contains("密码"))
        }
    }

    @Test
    fun epubRejectsEncryptionAndReadsAPlainChapter() {
        try {
            EpubImporter.parse(byteArrayOf(1, 2, 3), "a.epub", "e1", 1L)
            error("should reject")
        } catch (error: IllegalStateException) {
            assertTrue(error.message!!.isNotBlank())
        }
        val imported = EpubImporter.parse(sampleEpub(), "赤壁.epub", "e2", 1L)
        assertEquals("赤壁", imported.book.title)
        assertEquals("苏轼", imported.book.author)
        assertEquals(listOf("清风徐来，水波不兴。"), imported.paragraphs.values.single())
    }

    @Test
    fun displayRulesReplaceLiteralTextAndKeepScope() {
        val book = Book(id = "b", title = "浮生六记", author = "沈复", sourceId = "https://example.com")
        val rule = TextRule(id = "r", needle = "广告", replacement = "", scopeContent = true)
        assertEquals("正文", TextRules.apply("广告正文", listOf(rule), book, title = false, clean = true))
        val scoped = rule.copy(scope = "别的书")
        assertEquals("广告正文", TextRules.apply("广告正文", listOf(scoped), book, title = false, clean = true))
        assertEquals("广告正文", TextRules.apply("广告正文", listOf(rule), book, title = false, clean = false))
    }

    @Test
    fun sandboxRewritesResultAndRefusesHostBridges() {
        assertEquals("月下!", ScriptSandbox.evaluate("result + '!'", "月下"))
        try {
            ScriptSandbox.evaluate("fetch('https://example.com')", "月下")
            error("should refuse")
        } catch (error: IllegalStateException) {
            assertTrue(error.message!!.contains("宿主"))
        }
    }

    @Test
    fun rssAndWebDavStayInsideTheirBounds() {
        val source = RssSource(url = "https://example.com/feed", name = "示例")
        val page = RssFeedParser.parse(
            """
            <rss><channel><title>示例</title>
            <item><title>一</title><link>https://example.com/a</link><description>摘要</description></item>
            <item><title>外站</title><link>https://other.example/a</link></item>
            </channel></rss>
            """.trimIndent(),
            source,
            "https://example.com/feed",
        )
        assertEquals(listOf("一"), page.items.map { it.title })
        assertEquals("https://example.com/dav", WebDavOptions.validateEndpoint(" https://example.com/dav "))
        try {
            WebDavOptions.validateEndpoint("https://user:pass@example.com/dav")
            error("should refuse")
        } catch (error: IllegalStateException) {
            assertTrue(error.message!!.contains("账号"))
        }
    }

    @Test fun epubMarkupBudgetStillRejectsTheFirstExcessOpeningTag() {
        val bytes = sampleEpub("<html><body><p>正文</p>${"<BR/>".repeat(29_998)}</body></html>")
        val error = runCatching { EpubImporter.parse(bytes, "test.epub", "book", 1L) }.exceptionOrNull()
        assertEquals("EPUB XHTML 结构过大。", error?.message)
    }

    @Test fun epubMarkupCheckKeepsTextAndOrderInLongChapters() {
        val lines = List(2_000) { "第 $it 段正文" }
        val bytes = sampleEpub("<html><body>" + lines.joinToString("") { "<p>$it</p>" } + "</body></html>")
        val imported = EpubImporter.parse(bytes, "test.epub", "book", 1L)
        assertEquals(lines, imported.paragraphs.values.single())
    }

    private fun sampleEpub(
        chapter: String = "<html><body><h1>前赤壁赋</h1><p>清风徐来，水波不兴。</p></body></html>",
    ): ByteArray {
        val mime = "application/epub+zip".toByteArray()
        val container = """
            <container xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles>
            <rootfile full-path="book.opf" media-type="application/oebps-package+xml"/>
            </rootfiles></container>
        """.trimIndent().toByteArray()
        val opf = """
            <package xmlns="http://www.idpf.org/2007/opf"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
            <dc:title>赤壁</dc:title><dc:creator>苏轼</dc:creator></metadata>
            <manifest><item id="c1" href="c1.xhtml" media-type="application/xhtml+xml"/></manifest>
            <spine><itemref idref="c1"/></spine></package>
        """.trimIndent().toByteArray()
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            stored(zip, "mimetype", mime)
            deflated(zip, "META-INF/container.xml", container)
            deflated(zip, "book.opf", opf)
            deflated(zip, "c1.xhtml", chapter.toByteArray())
        }
        return out.toByteArray()
    }

    private fun stored(zip: ZipOutputStream, name: String, bytes: ByteArray) {
        val entry = ZipEntry(name)
        entry.method = ZipEntry.STORED
        entry.size = bytes.size.toLong()
        entry.compressedSize = bytes.size.toLong()
        val crc = CRC32()
        crc.update(bytes)
        entry.crc = crc.value
        zip.putNextEntry(entry)
        zip.write(bytes)
        zip.closeEntry()
    }

    private fun deflated(zip: ZipOutputStream, name: String, bytes: ByteArray) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(bytes)
        zip.closeEntry()
    }
}
