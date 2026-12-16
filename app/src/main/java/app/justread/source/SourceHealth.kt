package app.justread.source

import app.justread.domain.BookSource

data class HealthVerdict(
    val status: String,
    val stage: String,
    val summary: String,
    val tag: String?,
    val retries: Int,
)

/**
 * One end-to-end check of a source: search or discover, detail, catalog and first chapter.
 *
 * The check uses the same request planning, transport limits and rule interpreter as reading,
 * so a verdict describes what a reader would actually get.
 */
object SourceHealth {
    val tags = setOf(
        "搜索链接规则为空",
        "发现规则为空",
        "搜索失效",
        "发现失效",
        "搜索目录失效",
        "发现目录失效",
        "搜索正文失效",
        "发现正文失效",
        "校验超时",
        "js失效",
        "网站失效",
    )

    fun isHealthTag(group: String): Boolean =
        group in tags || group.contains("失效") || group == "校验超时"

    fun check(source: BookSource, http: SourceHttp, keyword: String, retry: Boolean): HealthVerdict {
        if (source.searchUrl.isBlank() && source.exploreUrl.isBlank()) {
            return HealthVerdict("failed", "搜索", "没有搜索或发现地址。", "搜索链接规则为空", 0)
        }
        val contentRules = RuleEngine.ruleObject(source.rawJson, "ruleContent")
        if (source.searchUrl.isNotBlank() && RuleEngine.field(contentRules, "content").isBlank()) {
            return HealthVerdict("failed", "正文", "书源缺少正文规则。", "搜索正文失效", 0)
        }
        var retries = 0
        val pace = RuleEngine.paceMillis(source.rawJson)

        fun fetch(request: SourceRequest): SourceResponse = try {
            http.execute(request, source.url, pace)
        } catch (error: Exception) {
            val transient = (error as? SourceTransportException)?.transient
                ?: (error.message?.contains("HTTP") != true)
            if (retry && retries == 0 && transient) {
                retries += 1
                http.execute(request, source.url, pace)
            } else {
                throw error
            }
        }

        fun request(template: String, variables: Map<String, String>): SourceRequest =
            RuleEngine.planRequest(source.url, source.rawJson, template, variables)

        try {
            if (source.searchUrl.isBlank()) {
                return explore(source, ::request, ::fetch, retries)
            }
            val target = RuleEngine.searchTargets(source.searchUrl).firstOrNull()
                ?: return HealthVerdict("failed", "搜索", "没有搜索地址。", "搜索链接规则为空", retries)
            val scripted = RequestPlanner.requestScript(target) != null
            if (scripted && !ScriptSandbox.isSandboxed(target)) {
                return HealthVerdict("failed", "搜索", "搜索地址需要脚本。", "js失效", retries)
            }
            val probe = RuleEngine.checkKeyword(source.rawJson) ?: keyword
            val searchRequest = try {
                request(target, mapOf("key" to probe, "page" to "1"))
            } catch (error: Exception) {
                return HealthVerdict(
                    "failed",
                    "搜索",
                    error.message ?: "搜索地址无效。",
                    if (scripted) "js失效" else "搜索失效",
                    retries,
                )
            }
            val searchResponse = fetch(searchRequest)
            val hits = RuleEngine.search(
                searchResponse.text,
                source.url,
                source.name,
                RuleEngine.ruleObject(source.rawJson, "ruleSearch"),
                SearchOptions(
                    pageUrl = searchResponse.finalUrl,
                    urlPattern = RuleEngine.bookUrlPattern(source.rawJson),
                    infoRules = RuleEngine.ruleObject(source.rawJson, "ruleBookInfo"),
                ),
            )
            if (hits.isEmpty()) return HealthVerdict("failed", "搜索", "搜索没有结果。", "搜索失效", retries)
            if (source.exploreUrl.isNotBlank()) {
                val exploreVerdict = explore(source, ::request, ::fetch, retries)
                if (exploreVerdict.status != "passed") return exploreVerdict.copy(retries = retries)
            }
            val hit = hits.first()
            val info = fetch(request(hit.bookUrl, emptyMap()))
            val infoRules = RuleEngine.ruleObject(source.rawJson, "ruleBookInfo")
            // Reading shares one session from detail through content; the health check must do
            // the same or a source that reads correctly is reported as broken.
            val session = RuleSession()
            RuleEngine.infoFields(info.text, info.finalUrl, infoRules, session)
            val tocPage = RuleEngine.tocUrl(info.text, info.finalUrl, infoRules, session)
            val tocResponse = if (tocPage == info.finalUrl) info else fetch(request(tocPage, session.snapshot()))
            val chapters = RuleEngine.chapters(
                tocResponse.text,
                tocResponse.finalUrl,
                source.url,
                RuleEngine.ruleObject(source.rawJson, "ruleToc"),
                session,
            )
            val chapter = chapters.firstOrNull { !it.volume && !it.vip && it.url != null }
                ?: return HealthVerdict("failed", "详情与目录", "没有可读章节。", "搜索目录失效", retries)
            val content = fetch(request(chapter.url!!, session.snapshot()))
            val paragraphs = RuleEngine.paragraphs(
                content.text,
                content.finalUrl,
                contentRules,
                chapter.title,
                session = session,
            )
            if (paragraphs.isEmpty()) return HealthVerdict("failed", "正文", "没有读到正文。", "搜索正文失效", retries)
            return HealthVerdict("passed", "正文", "搜索、目录和正文都有响应。", null, retries)
        } catch (error: Exception) {
            val timedOut = (error as? SourceTransportException)?.kind == SourceTransportException.Kind.TIMEOUT ||
                error.message?.contains("超时") == true ||
                error.message?.contains("timed out", true) == true
            return HealthVerdict(
                if (timedOut) "timedOut" else "failed",
                "搜索",
                error.message ?: "书源没有响应。",
                if (timedOut) "校验超时" else "网站失效",
                retries,
            )
        }
    }

    private fun explore(
        source: BookSource,
        request: (String, Map<String, String>) -> SourceRequest,
        fetch: (SourceRequest) -> SourceResponse,
        retries: Int,
    ): HealthVerdict {
        val template = try {
            RuleEngine.resolveTemplate(source.rawJson, source.exploreUrl, mapOf("baseUrl" to source.url))
        } catch (error: Exception) {
            return HealthVerdict("failed", "发现", error.message ?: "发现规则需要脚本。", "js失效", retries)
        }
        val links = RuleEngine.exploreLinks(template, source.url)
            ?: return HealthVerdict("failed", "发现", "发现规则需要脚本。", "js失效", retries)
        val url = links.firstOrNull()?.second
            ?: return HealthVerdict("failed", "发现", "没有发现地址。", "发现规则为空", retries)
        return try {
            fetch(request(url, mapOf("page" to "1")))
            HealthVerdict("passed", "发现", "发现页有响应。", null, retries)
        } catch (error: Exception) {
            HealthVerdict("failed", "发现", error.message ?: "发现页没有响应。", "发现失效", retries)
        }
    }
}
