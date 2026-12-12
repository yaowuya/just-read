package app.justread.source

import app.justread.domain.BookSource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

data class SourceDraft(
    val sources: List<BookSource>,
    val skipped: Int,
    /** Why entries were skipped, most frequent first. */
    val reasons: Map<String, Int> = emptyMap(),
)

/**
 * Reads pasted, file and downloaded source JSON into a preview.
 *
 * Nothing is written here. An entry that cannot be represented is skipped and counted with its
 * reason, so one malformed member of an aggregate feed does not cost the rest of the feed; a
 * payload that is not JSON at all, is too large, too deep or has too many entries is refused.
 */
object SourceImport {
    const val MAX_BYTES = 20 * 1024 * 1024
    const val MAX_SOURCES = 10_000
    private val json = Json { ignoreUnknownKeys = true }
    private val groupSeparators = Regex("""[,;，；]""")

    fun parse(text: String): SourceDraft = parseRows(document(text))

    /** Automatic RuleSub detection shares the same depth/size checks and parses the tree once. */
    internal fun document(text: String): kotlinx.serialization.json.JsonElement {
        if (text.length > MAX_BYTES ||
            (text.length > MAX_BYTES / 3 && text.toByteArray(Charsets.UTF_8).size > MAX_BYTES)
        ) {
            error("书源文件不能超过 20 MiB。")
        }
        if (BoundedJson.depth(text) > BoundedJson.MAX_IMPORT_DEPTH) error("书源 JSON 嵌套超过 64 层。")
        val root = try {
            json.parseToJsonElement(text.removePrefix("\uFEFF"))
        } catch (_: Exception) {
            error("书源不是合法的 JSON。")
        }
        return root
    }

    internal fun parseRows(root: kotlinx.serialization.json.JsonElement): SourceDraft {
        val items = when (root) {
            is JsonArray -> root
            is JsonObject -> JsonArray(listOf(root))
            else -> error("书源需要是 JSON 对象或数组。")
        }
        if (items.size > MAX_SOURCES) error("一次最多导入 $MAX_SOURCES 条书源。")
        val parsed = mutableListOf<BookSource>()
        val reasons = linkedMapOf<String, Int>()
        fun skip(reason: String) {
            reasons[reason] = (reasons[reason] ?: 0) + 1
        }
        items.forEach { element ->
            val obj = element as? JsonObject
            if (obj == null) {
                skip("条目不是 JSON 对象")
                return@forEach
            }
            val type = (obj["bookSourceType"] as? JsonPrimitive)?.intOrNull
            if (type != null && type != 0) {
                skip("不是文字书源")
                return@forEach
            }
            val url = text(obj, "bookSourceUrl")
            val name = text(obj, "bookSourceName")
            if (url.isBlank()) {
                skip("缺少 bookSourceUrl")
                return@forEach
            }
            if (name.isBlank()) {
                skip("缺少 bookSourceName")
                return@forEach
            }
            if (RuleEngine.origin(url) == null) {
                skip("bookSourceUrl 不是不带账号的 HTTP(S) 地址")
                return@forEach
            }
            val enabled = when (val enabledElement = obj["enabled"]) {
                null -> true
                is JsonPrimitive -> enabledElement.booleanOrNull ?: run {
                    skip("enabled 必须是布尔值")
                    return@forEach
                }
                else -> {
                    skip("enabled 必须是布尔值")
                    return@forEach
                }
            }
            val review = obj["ruleReview"]
            if (review != null && !(review is JsonArray && review.isEmpty())) {
                skip("不支持评论规则")
                return@forEach
            }
            val headerProblem = runCatching { RequestPlanner.staticHeaders(obj) }.exceptionOrNull()
            if (headerProblem != null) {
                skip(headerProblem.message ?: "header 无法解析")
                return@forEach
            }
            parsed += BookSource(
                url = url,
                name = name,
                group = groups(text(obj, "bookSourceGroup")),
                comment = text(obj, "bookSourceComment"),
                enabled = enabled,
                enabledExplore = (obj["enabledExplore"] as? JsonPrimitive)?.booleanOrNull ?: true,
                customOrder = (obj["customOrder"] as? JsonPrimitive)?.intOrNull ?: 0,
                searchUrl = searchUrl(text(obj, "searchUrl")),
                exploreUrl = text(obj, "exploreUrl"),
                rawJson = obj.toString(),
            )
        }
        if (parsed.isEmpty()) {
            error(if (reasons.isNotEmpty()) "没有可导入的文字书源。" else "书源内容是空的。")
        }
        val ordered = reasons.entries.sortedByDescending { it.value }.associate { it.key to it.value }
        return SourceDraft(parsed, items.size - parsed.size, ordered)
    }

    /** An empty, blank or `[]` search address means the source has no search. */
    private fun searchUrl(raw: String): String = if (raw == "[]") "" else raw

    private fun groups(raw: String): String = raw.split(groupSeparators)
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .joinToString(",")

    private fun text(obj: JsonObject, key: String): String =
        (obj[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
}
