package app.justread.source

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SourceRuleTest {
    private fun rules(text: String): JsonObject = Json.parseToJsonElement(text) as JsonObject

    private fun node(html: String): RuleNode = RuleEngine.root(html, listOf("@CSS:body"))

    @Test
    fun combineOperatorsJoinFallBackAndInterleave() {
        val html = """
            <ul class="list">
              <li class="a">甲</li><li class="a">乙</li>
              <li class="b">一</li><li class="b">二</li>
            </ul>
            <p class="intro">简介</p>
        """.trimIndent()
        val root = node(html)
        val interpreter = RuleInterpreter()
        assertEquals("甲\n乙\n一\n二", interpreter.extract(root, "@CSS:.a@text&&@CSS:.b@text"))
        assertEquals("甲\n一\n乙\n二", interpreter.extract(root, "@CSS:.a@text%%@CSS:.b@text"))
        assertEquals("简介", interpreter.extract(root, "@CSS:.missing@text||@CSS:.intro@text"))
        val selected = interpreter.select(root, "@CSS:.a%%@CSS:.b").map { (it as RuleNode.Html).element.text() }
        assertEquals(listOf("甲", "一", "乙", "二"), selected)
        assertEquals(listOf("甲", "乙"), interpreter.select(root, "@CSS:.a||@CSS:.b").map { (it as RuleNode.Html).element.text() })
    }

    @Test
    fun legacySelectorsKeepChainsPositionsAndTextLookup() {
        val html = """
            <div class="book"><a href="/b/1">月下</a><a href="/b/2">风起</a></div>
            <span id="author">原作者</span>
            <p>月下</p>
        """.trimIndent()
        val root = node(html)
        val interpreter = RuleInterpreter()
        assertEquals("月下", interpreter.extractFirst(root, "class.book@tag.a@text"))
        assertEquals("月下\n风起", interpreter.extract(root, "class.book@tag.a@text"))
        assertEquals("风起", interpreter.extractFirst(root, "class.book@tag.a.1@text"))
        assertEquals("/b/2", interpreter.extractFirst(root, "class.book@tag.a.-1@href"))
        assertEquals("原作者", interpreter.extractFirst(root, "id.author@text"))
        assertEquals("/b/1", interpreter.extractFirst(root, "text.月下@href"))
        assertEquals("月下", interpreter.extractFirst(root, "@CSS:.book a.0@text"))
    }

    @Test
    fun accessorsReadTextOwnTextNodesHtmlAndAttributes() {
        val html = """<div class="box">前<b>中</b><i>后</i><script>var x = 1;</script></div>"""
        val root = node(html)
        val interpreter = RuleInterpreter()
        assertEquals("前中后", interpreter.extract(root, "@CSS:.box@text"))
        assertEquals("前", interpreter.extract(root, "@CSS:.box@ownText"))
        assertEquals("前", interpreter.extract(root, "@CSS:.box@textNodes"))
        assertTrue(interpreter.extract(root, "@CSS:.box@html").contains("<b>中</b>"))
        assertFalse(interpreter.extract(root, "@CSS:.box@html").contains("var x"))
        assertEquals("前中后", interpreter.extract(root, "text"))
    }

    @Test
    fun xPathSubsetReadsPathsPredicatesAndAccessors() {
        val html = """
            <div class="book"><a href="/b/1" data-kind="x">月下</a><a href="/b/2" data-kind="y">风起</a></div>
            <ul><li>一</li><li>二</li><li>三</li></ul>
        """.trimIndent()
        val root = node(html)
        val interpreter = RuleInterpreter()
        assertEquals("月下", interpreter.extractFirst(root, "//div[@class='book']/a/text()"))
        assertEquals("/b/2", interpreter.extract(root, "//a[contains(@href,'/b/2')]/@href"))
        assertEquals("二", interpreter.extract(root, "//li[2]/text()"))
        assertEquals("三", interpreter.extract(root, "//li[last()]/text()"))
        assertEquals("月下\n风起", interpreter.extract(root, "//div[@class='book']/a/text()"))
        assertEquals("", interpreter.extract(root, "//a[position()=1]"))
        assertEquals("", interpreter.extract(root, "//a[@href=/b/1]"))
    }

    @Test
    fun jsonPathReadsNamesIndexesFiltersAndRejectsRegexFunctions() {
        val text = """
            {"data":{"list":[{"name":"甲","vip":true,"id":1},{"name":"乙","vip":false,"id":2}],"tags":["a","b","c"]}}
        """.trimIndent()
        assertEquals("甲", RuleEngine.jsonPath(text, "$.data.list[0].name"))
        assertEquals("乙", RuleEngine.jsonPath(text, "$.data.list[-1].name"))
        assertEquals("甲\n乙", RuleEngine.jsonPath(text, "$.data.list[*].name"))
        assertEquals("甲\n乙", RuleEngine.jsonPath(text, "$..name"))
        assertEquals("甲\n乙", RuleInterpreter().extract(RuleNode.Json(BoundedJson.parse(text)), "$..name"))
        assertEquals("甲", RuleEngine.jsonPath(text, "$.data.list[?(@.vip == true)].name"))
        assertEquals("乙", RuleEngine.jsonPath(text, "$.data.list[?(@.vip != true)].name"))
        assertEquals("乙", RuleEngine.jsonPath(text, "$.data.list[?(@.id > 1)].name"))
        assertEquals("b", RuleEngine.jsonPath(text, "$.data.tags[1]"))
        assertEquals("a\nb", RuleEngine.jsonPath(text, "$.data.tags[0:2]"))
        assertEquals("甲", RuleEngine.jsonPath(text, "$['data']['list'][0]['name']"))
        assertEquals("", RuleEngine.jsonPath(text, "$.data.list[?(@.name =~ /甲/)].name"))
        assertEquals("", RuleEngine.jsonPath(text, "$.data.list[?(@.name.match('甲'))].name"))
        assertEquals("", RuleEngine.jsonPath(text, "not json"))
    }

    @Test
    fun jsonSearchReadsRowsAndBuildsBookLinks() {
        val body = """
            {"list":[{"title":"月下","writer":"原作者","id":12,"intro":"简介一"},{"title":"风起","writer":"另一人","id":13}]}
        """.trimIndent()
        val hits = RuleEngine.search(
            body,
            "https://books.example.org",
            "示例",
            rules(
                """{"bookList":"$.list","name":"$.title","author":"$.writer","intro":"$.intro","bookUrl":"https://books.example.org/book/{{$.id}}"}""",
            ),
        )
        assertEquals(listOf("月下", "风起"), hits.map { it.name })
        assertEquals(listOf("原作者", "另一人"), hits.map { it.author })
        assertEquals("https://books.example.org/book/12", hits[0].bookUrl)
        assertEquals("简介一", hits[0].intro)
    }

    @Test
    fun regexCleanupSupportsDeleteAndFirstMatchModes() {
        val html = """<div class="box">广告正文广告</div>"""
        val root = node(html)
        val interpreter = RuleInterpreter()
        assertEquals("正文", interpreter.extract(root, "@CSS:.box@text##广告"))
        assertEquals("正文", interpreter.extract(root, "@CSS:.box@text##广告##"))
        assertEquals("广告正文广告", interpreter.extract(root, "@CSS:.box@text##"))
        assertEquals("正文", interpreter.extract(root, "@CSS:.box@text##广告##"))
        assertEquals("正文", interpreter.extract(root, "@CSS:.box@text##广告(正文)广告##$1"))
        assertEquals("正文", interpreter.extract(root, "@CSS:.box@text##广告.*?正文##正文###"))
        assertEquals("", interpreter.extract(root, "@CSS:.box@text##没有##正文###"))
        assertEquals("广告正文广告", interpreter.extract(root, "@CSS:.box@text##(a+)+##"))
        assertEquals("广告正文广告", interpreter.extract(root, "@CSS:.box@text##(a+)+b##"))
    }

    @Test
    fun putAndGetShareOneElementAndJsonAssignments() {
        val html = """<div class="book"><a href="/b/1">月下</a><span class="author">原作者</span><i>标签</i></div>"""
        val hits = RuleEngine.search(
            html,
            "https://books.example.org",
            "示例",
            rules(
                """{"bookList":"@CSS:.book","name":"@CSS:a@text@put:{n}","author":"@get:{n}","bookUrl":"@CSS:a@href"}""",
            ),
        )
        assertEquals("月下", hits.single().author)
        val interpreter = RuleInterpreter()
        val rest = interpreter.extract(node(html), """@CSS:.book@put:{"label":"@CSS:i@text"}""")
        assertTrue(rest.contains("月下"))
        assertEquals("标签", interpreter.extract(node(html), "@get:{label}"))
    }

    @Test
    fun sandboxedPostProcessingRunsOnExtractedValues() {
        val html = """<div class="box">  月下  </div>"""
        assertEquals("月下", RuleInterpreter().extractWithScripts(node(html), "@CSS:.box@text@js:result.trim()"))
        try {
            RuleInterpreter().extractWithScripts(node(html), "@CSS:.box@text@js:java.lang.System.exit(0)")
            fail("host bridge must be refused")
        } catch (error: IllegalStateException) {
            assertTrue(error.message!!.contains("宿主"))
        }
    }

    @Test
    fun inlineTemplatesRunSandboxedExpressionsAndNestedRules() {
        val html = """<div class="box">月下</div>"""
        val root = node(html)
        assertEquals("月下!", RuleInterpreter().extractWithScripts(root, "@CSS:.box@text{{'!'}}"))
        assertEquals("月下", RuleInterpreter().extractWithScripts(root, "{{@CSS:.box@text}}"))
        assertEquals(
            "https://books.example.org/b/12",
            RuleInterpreter().extractWithScripts(
                RuleNode.Json(BoundedJson.parse("""{"id":12}""")),
                "{{baseUrl}}/b/{{$.id}}",
                rawSource = """{"id":12}""",
                baseUrl = "https://books.example.org",
            ),
        )
        assertEquals(
            "月下",
            RuleInterpreter().extractWithScripts(root, "{{java.lang.System.exit(0)}}||@CSS:.box@text"),
        )
    }

    @Test
    fun listScriptRulesBuildRows() {
        val html = """<div class="box">月下</div>"""
        val root = node(html)
        val rows = RuleInterpreter().selectWithScripts(
            root,
            """@js:[{"name":"甲"},{"name":"乙"}]""",
            rawSource = html,
        )
        assertEquals(listOf("甲", "乙"), rows.map { RuleInterpreter().extractFirst(it, "$.name") })
        val htmlRows = RuleInterpreter().selectWithScripts(
            root,
            "<js>'<p>一</p><p>二</p>'</js>",
            rawSource = html,
        )
        assertEquals(listOf("一", "二"), htmlRows.map { RuleInterpreter().extractFirst(it, "text") })
    }

    @Test
    fun searchAndChaptersUseListAndFieldScripts() {
        val hits = RuleEngine.search(
            """{"ok":true}""",
            "https://books.example.org",
            "示例",
            rules(
                """{"bookList":"@js:[{\"title\":\"月下\",\"id\":12}]","name":"$.title","author":"@js:'原作者'","bookUrl":"https://books.example.org/book/{{$.id}}"}""",
            ),
        )
        assertEquals("月下", hits.single().name)
        assertEquals("原作者", hits.single().author)
        assertEquals("https://books.example.org/book/12", hits.single().bookUrl)

        val chapters = RuleEngine.chapters(
            """{"ok":true}""",
            "https://books.example.org/book/1",
            "https://books.example.org",
            rules(
                """{"chapterList":"@js:[{\"title\":\"第一章\",\"url\":\"/c/1\"}]","chapterName":"$.title","chapterUrl":"$.url"}""",
            ),
        )
        assertEquals("第一章", chapters.single().title)
        assertEquals("https://books.example.org/c/1", chapters.single().url)
    }

    @Test
    fun scriptedListsReadJsonFieldsFromHtmlBodies() {
        val html = """<div class="page">页面本身不是 JSON</div>"""
        val hits = RuleEngine.search(
            html,
            "https://books.example.org",
            "示例",
            rules(
                """{"bookList":"@js:[{\"title\":\"月下\",\"id\":12}]","name":"$.title","bookUrl":"https://books.example.org/book/{{$.id}}"}""",
            ),
        )
        assertEquals("月下", hits.single().name)
        assertEquals("https://books.example.org/book/12", hits.single().bookUrl)

        val chapters = RuleEngine.chapters(
            html,
            "https://books.example.org/book/1",
            "https://books.example.org",
            rules(
                """{"chapterList":"@js:[{\"title\":\"第一章\",\"url\":\"/c/1\"}]","chapterName":"$.title","chapterUrl":"$.url"}""",
            ),
        )
        assertEquals("第一章", chapters.single().title)
        assertEquals("https://books.example.org/c/1", chapters.single().url)
    }

    @Test
    fun putDecoratedListScriptsStillUseTheScriptRoot() {
        val hits = RuleEngine.search(
            """<div class="page">页面不是 JSON</div>""",
            "https://books.example.org",
            "示例",
            rules(
                """{"bookList":"@put:{seen}@js:[{\"title\":\"月下\",\"id\":12}]","name":"$.title","bookUrl":"https://books.example.org/book/{{$.id}}"}""",
            ),
        )
        assertEquals("月下", hits.single().name)
        assertEquals("https://books.example.org/book/12", hits.single().bookUrl)
    }

    @Test
    fun literalTemplatePrefixesAndBookUrlScriptsSurvive() {
        val json = RuleNode.Json(BoundedJson.parse("""{"id":12}"""))
        val interpreter = RuleInterpreter()
        assertEquals(
            "/book/12.html",
            interpreter.extractWithScripts(json, "/book/{{$.id}}.html", rawSource = """{"id":12}"""),
        )
        assertEquals(
            "//cdn.example.com/a/12",
            interpreter.extractWithScripts(json, "//cdn.example.com/a/{{$.id}}", rawSource = """{"id":12}"""),
        )

        val html = """
            <div class="b"><a href="/b/12">月下</a></div>
            <div class="b"><a href="/b/34">风起</a></div>
        """.trimIndent()
        val block = RuleEngine.search(
            html,
            "https://books.example.org",
            "示例",
            rules(
                """{"bookList":"@CSS:.b","name":"@CSS:a@text","bookUrl":"<js>'https://books.example.org/b/'+result.match(/\\d+/)[0]</js>"}""",
            ),
        )
        assertEquals(
            listOf("https://books.example.org/b/12", "https://books.example.org/b/34"),
            block.map { it.bookUrl },
        )
        val base = RuleEngine.search(
            """<div class="b"><a href="/b/12">月下</a></div>""",
            "https://books.example.org",
            "示例",
            rules(
                """{"bookList":"@CSS:.b","name":"@CSS:a@text","bookUrl":"@js:baseUrl + '/b/12'"}""",
            ),
        )
        assertEquals("https://books.example.org/b/12", base.single().bookUrl)

        val chained = RuleEngine.search(
            """{"list":[{"id":12}]}""",
            "https://books.example.org",
            "示例",
            rules(
                """{"bookList":"$.list","name":"@js:'月下'","bookUrl":"/b/{{$.id}}?x=1<js>'https://example.org/b/'+result</js>"}""",
            ),
        )
        assertTrue(chained.isEmpty())
    }

    @Test
    fun malformedTemplateDoesNotRecurse() {
        val interpreter = RuleInterpreter()
        assertEquals("", interpreter.extractWithScripts(node("""<div class="x">月下</div>"""), "@CSS:.x@text{{"))
        assertEquals("", interpreter.extractWithScripts(node("""<div class="x">月下</div>"""), "{{@CSS:.x@text"))
    }

    @Test
    fun cleanupInsideATemplateStaysWithTheNestedRule() {
        val html = """<div class="x">月下</div>"""
        assertEquals(
            "前缀明下",
            RuleInterpreter().extractWithScripts(
                node(html),
                "前缀{{@CSS:.x@text##月##明}}",
            ),
        )
    }

    @Test
    fun fieldTemplateErrorsYieldAnEmptyFieldInsteadOfFailingTheSource() {
        val hits = RuleEngine.search(
            """<div class="b"><a href="/b/12">月下</a></div>""",
            "https://books.example.org",
            "示例",
            rules(
                """{"bookList":"@CSS:.b","name":"@CSS:a@text","author":"{{result.match(/作者[:：](\\w+)/)[1]}}","bookUrl":"@CSS:a@href"}""",
            ),
        )
        assertEquals(1, hits.size)
        assertEquals("佚名", hits.single().author)
    }

    @Test
    fun zeroHitSearchWithIncompatibleInfoRulesIsEmpty() {
        val hits = RuleEngine.search(
            "<html><body>没有结果</body></html>",
            "https://books.example.org",
            "示例",
            rules("""{"bookList":"@CSS:.missing","name":"@CSS:a@text"}"""),
            SearchOptions(infoRules = rules("""{"name":"$.title"}""")),
        )
        assertTrue(hits.isEmpty())
    }

    @Test
    fun ruleSessionCarriesVariablesAcrossRowsAndStages() {
        val session = RuleSession(mapOf("k" to "v", "x".repeat(65) to "bad", "big" to "z".repeat(5000)))
        val interpreter = RuleInterpreter(session)
        assertEquals("v", interpreter.extract(node("""<div>x</div>"""), "@get:{k}"))
        assertEquals(mapOf("k" to "v"), session.snapshot())

        val sharedInterpreter = RuleInterpreter()
        assertEquals(
            "一",
            sharedInterpreter.extractWithScripts(
                node("""<div class="c"><a class="n" href="/c/1">一</a></div>"""),
                "@CSS:a.n@text@put:{seen}",
            ),
        )
        assertEquals(
            "一",
            sharedInterpreter.extractWithScripts(
                node("""<div class="c"><span>二</span></div>"""),
                "@get:{seen}",
            ),
        )
        assertEquals(
            "一",
            sharedInterpreter.extractWithScripts(
                node("""<div class="c"><span>二</span></div>"""),
                "@js:seen",
            ),
        )

        val toc = """<div class="c"><a href="/c/1">第一章</a></div>"""
        val detail = """<h1>月下</h1>"""
        val shared = RuleSession()
        assertEquals(
            "月下",
            RuleEngine.infoFields(
                detail,
                "https://books.example.org/b/1",
                rules("""{"name":"@CSS:h1@text@put:{detailName}"}"""),
                shared,
            ).name,
        )
        assertEquals(
            "月下",
            RuleEngine.chapters(
                toc,
                "https://books.example.org/b/1",
                "https://books.example.org",
                rules("""{"chapterList":"@CSS:.c","chapterName":"@get:{detailName}"}"""),
                shared,
            ).single().title,
        )
    }

    @Test
    fun paragraphsKeepLineBoundariesAndNormaliseEdges() {
        val html = """
            <div class="content">
              <p>第一章 出发</p>
              <p>　　第一段　</p>
              <p>第二段<br>第二段续</p>
              <p>  </p>
              <p>第一章 出发</p>
              <p>第二段</p>
              <p>第二段</p>
              <p>甲&nbsp;乙&amp;丙</p>
            </div>
        """.trimIndent()
        val rules = rules("""{"content":"@CSS:.content@html"}""")
        val paragraphs = RuleEngine.paragraphs(html, "https://books.example.org/1", rules, "第一章 出发")
        assertEquals(
            listOf("第一段", "第二段", "第二段续", "第一章 出发", "第二段", "甲 乙&丙"),
            paragraphs,
        )
        val text = "第一章 出发\n正文一\n正文一\n正文二"
        assertEquals(
            listOf("正文一", "正文二"),
            RuleEngine.normalizeChapter(text.split("\n"), null, "第一章 出发"),
        )
    }

    @Test
    fun textContentDecodesBreakTagsAndEntities() {
        val rules = rules("""{"content":"@CSS:.content@text"}""")
        val html = """<div class="content">一&lt;br&gt;二&nbsp;&amp;三</div>"""
        assertEquals(listOf("一", "二 &三"), RuleEngine.paragraphs(html, "https://books.example.org/1", rules))
    }

    @Test
    fun wholeChapterCleanupRunsBeforeNormalisation() {
        val rules = rules("""{"content":"@CSS:.content@html","replaceRegex":"广告##\n"}""")
        val html = """<div class="content"><p>正文一</p><p>广告</p><p>正文二</p></div>"""
        assertEquals(listOf("正文一", "正文二"), RuleEngine.paragraphs(html, "https://books.example.org/1", rules))
        val unsafe = rules("""{"content":"@CSS:.content@html","replaceRegex":"(a+)+##"}""")
        assertEquals(
            listOf("正文一", "广告", "正文二"),
            RuleEngine.pageParagraphs(html, "https://books.example.org/1", unsafe, applyReplaceRegex = true),
        )
    }

    @Test
    fun chaptersDropCrossOriginDuplicatesAndHonourOrder() {
        val html = """
            <div id="chapters">
              <a href="/c/1">第一章</a>
              <a href="/c/1#top">第一章</a>
              <a href="/c/2">第二章</a>
              <a href="https://other.example/c/3">外站</a>
              <span class="volume">第一卷</span>
              <a href="/c/3">第三章</a>
            </div>
        """.trimIndent()
        val rules = rules("""{"chapterList":"@CSS:#chapters a","chapterName":"@text","chapterUrl":"@href"}""")
        val chapters = RuleEngine.chapters(html, "https://books.example.org/toc", "https://books.example.org", rules)
        assertEquals(listOf("第一章", "第二章", "第三章"), chapters.map { it.title })
        assertEquals("https://books.example.org/c/3", chapters.last().url)
        val reversed = RuleEngine.chapters(
            html,
            "https://books.example.org/toc",
            "https://books.example.org",
            rules("""{"chapterList":"-@CSS:#chapters a"}"""),
        )
        assertEquals(listOf("第三章", "第二章", "第一章"), reversed.map { it.title })
        val flagged = RuleEngine.chapters(
            html,
            "https://books.example.org/toc",
            "https://books.example.org",
            rules("""{"chapterList":"@CSS:#chapters *","isVolume":"@CSS:.volume@text"}"""),
        )
        assertEquals(listOf("第一卷"), flagged.filter { it.volume }.map { it.title })
    }

    @Test
    fun catalogRefusesMoreThanTheChapterLimit() {
        val html = buildString {
            append("<div>")
            repeat(RuleEngine.MAX_CHAPTERS + 1) { append("<a href=\"/c/").append(it).append("\">第").append(it).append("章</a>") }
            append("</div>")
        }
        try {
            RuleEngine.chapters(html, "https://books.example.org/toc", "https://books.example.org", null)
            fail("oversized catalog must be refused")
        } catch (error: IllegalStateException) {
            assertTrue(error.message!!.contains("已拒绝而不是截断"))
        }
    }

    @Test
    fun paginationLinksSkipInvalidEntriesAndStopAtTheNextChapter() {
        val html = """
            <div class="pager">
              <a class="next" href="/c/1?page=2">下一页</a>
              <a class="next" href="/c/1?page=3">下下一页</a>
              <a class="next" href="https://other.example/x">外站</a>
              <a class="next" href="javascript:void(0)">脚本</a>
            </div>
        """.trimIndent()
        val links = RuleEngine.paginationLinks(
            html,
            "https://books.example.org/c/1",
            "https://books.example.org",
            "@CSS:.next@href",
            firstPage = true,
        )
        assertEquals(listOf("https://books.example.org/c/1?page=2", "https://books.example.org/c/1?page=3"), links)
        val bounded = RuleEngine.paginationLinks(
            html,
            "https://books.example.org/c/1",
            "https://books.example.org",
            "@CSS:.next@href",
            firstPage = true,
            boundary = "https://books.example.org/c/1?page=3",
        )
        assertEquals(listOf("https://books.example.org/c/1?page=2"), bounded)
        val rules = rules("""{"nextContentUrl":"@CSS:.next@href"}""")
        assertEquals("https://books.example.org/c/1?page=2", RuleEngine.nextContentUrl(html, "https://books.example.org/c/1", "https://books.example.org", rules))
        val scripted = rules("""{"nextContentUrl":"@CSS:.next@href@js:result.split('?')[0] + '?p=9'"}""")
        assertEquals(
            "https://books.example.org/c/1?p=9",
            RuleEngine.nextContentUrl(html, "https://books.example.org/c/1", "https://books.example.org", scripted),
        )
    }

    @Test
    fun requestPlanningExpandsOptionsHeadersAndCharsets() {
        val request = RuleEngine.planRequest(
            "https://books.example.org",
            """{"header":{"Referer":"https://books.example.org/","X-Trace":"1"}}""",
            "/search?q={{key}}&page={{page}},{\"method\":\"POST\",\"body\":{\"q\":\"{{key}}\"},\"charset\":\"GBK\"}",
            mapOf("key" to "月下", "page" to "2"),
        )
        assertEquals("POST", request.method)
        assertEquals("https://books.example.org/search?q=%D4%C2%CF%C2&page=2", request.url)
        assertEquals("q=%D4%C2%CF%C2", String(request.body!!, Charsets.ISO_8859_1))
        assertEquals("https://books.example.org/", request.headers["referer"])
        assertEquals("1", request.headers["x-trace"])
        assertTrue(request.headers["content-type"]!!.startsWith("application/x-www-form-urlencoded"))
        assertTrue(request.headers["user-agent"]!!.isNotEmpty())
        assertNull(RuleEngine.buildUrl("https://books.example.org", "/s?q={{key}}&c={{custom}}", "月下", 1))
        assertEquals(
            "https://books.example.org/s?q=%E6%9C%88%E4%B8%8B&page=1",
            RuleEngine.buildUrl("https://books.example.org", "/s?q={{key}}&page={{page}}", "月下", 1),
        )
        assertEquals(listOf("/a", "/b"), RuleEngine.searchTargets("// comment\n/a\n# comment\n/b"))
    }

    @Test
    fun requestPlanningRefusesUnsafeOptions() {
        val problems = listOf(
            "/s,{\"method\":\"PUT\"}",
            "/s,{\"headers\":{\"Host\":\"evil.example\"}}",
            "/s,{\"headers\":{\"X-Trace\":\"a\\r\\nb\"}}",
            "/s,{\"method\":\"GET\",\"body\":\"x\"}",
            "/s,{\"charset\":\"EBCDIC\"}",
        )
        for (template in problems) {
            try {
                RequestPlanner.plan("https://books.example.org", template, mapOf("key" to "x"))
                fail("template must be refused: $template")
            } catch (error: SourceTransportException) {
                assertTrue(error.message!!.isNotEmpty())
            }
        }
    }

    @Test
    fun linksResolveAgainstTheResponseAndStayOnTheOrigin() {
        assertEquals("https://books.example.org/b/1", RuleEngine.absUrl("https://books.example.org/list", "../b/1"))
        assertEquals("https://books.example.org/a%20b", RuleEngine.absUrl("https://books.example.org/", "/a b"))
        assertEquals("https://books.example.org/%E4%B8%AD", RuleEngine.absUrl("https://books.example.org/", "/中"))
        assertEquals("https://books.example.org/sort/1/{{page}}", RuleEngine.absUrl("https://books.example.org", "/sort/1/{{page}}.html").let { it!!.removeSuffix(".html") })
        assertNull(RuleEngine.absUrl("https://books.example.org", "javascript:alert(1)"))
        assertNull(RuleEngine.absUrl("https://books.example.org", "https://user:pass@books.example.org/x"))
        assertTrue(RuleEngine.sameOrigin("https://books.example.org/a", "https://BOOKS.example.org:443/b"))
        assertTrue(!RuleEngine.sameOrigin("https://books.example.org", "http://books.example.org"))
        assertTrue(RuleEngine.sameLink("https://books.example.org/c/1#a", "https://books.example.org/c/1#b"))
        assertTrue(!RuleEngine.sameLink("https://books.example.org/c/1?p=1", "https://books.example.org/c/1?p=2"))
    }

    @Test
    fun structuralLimitsRefuseOversizedInput() {
        val deepHtml = "<div>".repeat(200) + "正文" + "</div>".repeat(200)
        try {
            RuleEngine.paragraphs(deepHtml, "https://books.example.org/1", rules("""{"content":"@CSS:body@text"}"""))
            fail("deep markup must be refused")
        } catch (error: IllegalStateException) {
            assertTrue(error.message!!.contains("过深") || error.message!!.contains("过大"))
        }
        val deepJson = "[".repeat(200) + "]".repeat(200)
        try {
            RuleEngine.root(deepJson, listOf("$.a"))
            fail("deep JSON must be refused")
        } catch (error: IllegalStateException) {
            assertTrue(error.message!!.contains("过深"))
        }
        try {
            BoundedJson.parse("{\"a\":1", 8)
            fail("broken JSON must be refused")
        } catch (error: IllegalStateException) {
            assertTrue(error.message!!.contains("JSON"))
        }
    }

    @Test
    fun bookUrlPatternOnlyMarksDetailPagesAndNeverFiltersListHits() {
        val html = """<div class="book"><a href="/b/1">月下集</a></div><div class="book"><a href="/x/2">风起</a></div>"""
        val rules = rules("""{"bookList":"@CSS:.book","name":"@CSS:a@text","bookUrl":"@CSS:a@href"}""")
        val all = RuleEngine.search(
            html,
            "https://books.example.org",
            "示例",
            rules,
            SearchOptions(urlPattern = "^https://books\\.example\\.org/b/.*"),
        )
        assertEquals(listOf("月下集", "风起"), all.map { it.name })

        val reversed = RuleEngine.search(
            html,
            "https://books.example.org",
            "示例",
            rules("""{"bookList":"-@CSS:.book","name":"@CSS:a@text","bookUrl":"@CSS:a@href"}"""),
        )
        assertEquals(listOf("风起", "月下集"), reversed.map { it.name })

        val stripped = RuleEngine.search(
            html,
            "https://books.example.org",
            "示例",
            rules("""{"bookList":"+@CSS:.book","name":"@CSS:a@text","bookUrl":"@CSS:a@href"}"""),
        )
        assertEquals(listOf("月下集", "风起"), stripped.map { it.name })
    }

    @Test
    fun detailPageFallbackUsesBookInfoRules() {
        val detailHtml = """<div id="name">月下集</div><div id="author">某人</div><p class="intro">简介</p>"""
        val infoRules = rules("""{"name":"@CSS:#name@text","author":"@CSS:#author@text","intro":"@CSS:.intro@text"}""")
        assertEquals("月下集", RuleEngine.infoFields(detailHtml, "https://books.example.org/b/1", infoRules).name)
        val patterns = SearchOptions(
            pageUrl = "https://books.example.org/b/1",
            urlPattern = "^https://books\\.example\\.org/b/.*",
            infoRules = infoRules,
        )
        val detail = RuleEngine.search(detailHtml, "https://books.example.org", "示例",
            rules("""{"bookList":"@CSS:.missing"}"""), patterns)
        assertEquals(1, detail.size)
        assertEquals("月下集", detail.single().name)
        assertEquals("某人", detail.single().author)
        assertEquals("https://books.example.org/b/1", detail.single().bookUrl)

        val fallback = RuleEngine.search(detailHtml, "https://books.example.org", "示例",
            rules("""{"bookList":"@CSS:.missing"}"""),
            SearchOptions(pageUrl = "https://books.example.org/b/1", infoRules = infoRules))
        assertEquals(listOf("月下集"), fallback.map { it.name })
    }

    @Test
    fun checkKeywordIsAProbeWordNotASearchFilter() {
        assertEquals("月下", RuleEngine.checkKeyword("""{"ruleSearch":{"checkKeyWord":"月下"}}"""))
        assertNull(RuleEngine.checkKeyword("""{"ruleSearch":{"checkKeyWord":"https://example.org"}}"""))
        assertNull(RuleEngine.checkKeyword("""{"ruleSearch":{"checkKeyWord":"作者::月下"}}"""))
        assertNull(RuleEngine.checkKeyword("""{"ruleSearch":{"checkKeyWord":"++月下"}}"""))
        assertNull(RuleEngine.checkKeyword("""{"ruleSearch":{"checkKeyWord":"--月下"}}"""))
    }

    @Test
    fun rateLimitAndCapabilitiesReadTheDefinition() {
        assertEquals(333L, RuleEngine.paceMillis("""{"concurrentRate":"3/1000"}"""))
        assertEquals(200L, RuleEngine.paceMillis("""{"concurrentRate":"5"}"""))
        assertEquals(0L, RuleEngine.paceMillis("""{"concurrentRate":"0"}"""))
        assertEquals(0L, RuleEngine.paceMillis("""{}"""))
        val notes = RuleEngine.capabilities(
            """{"loginUrl":"https://books.example.org/login","jsLib":"function f(){return java.net.URL}","searchUrl":"/s?q={{key}},{\"js\":\"x\",\"retry\":1}","bookUrlPattern":"(a+)+","concurrentRate":"3/1000"}""",
        )
        assertTrue(notes.any { it.field.startsWith("loginUrl") && it.status == "retained" })
        assertTrue(notes.any { it.field == "jsLib" && it.status == "retained" })
        assertTrue(notes.any { it.field == "bookUrlPattern" && it.status == "retained" })
        assertTrue(notes.any { it.field == "concurrentRate" && it.status == "implemented" })
        assertTrue(notes.any { it.field == "request options" && "js" in it.note && "retry" !in it.note })
    }

    private fun assertFalse(value: Boolean) = assertTrue(!value)
}
