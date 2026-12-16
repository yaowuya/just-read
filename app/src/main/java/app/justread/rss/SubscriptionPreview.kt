package app.justread.rss

import app.justread.domain.RssSource
import app.justread.domain.SubscriptionDef
import app.justread.domain.TextRule
import app.justread.source.BoundedJson
import app.justread.source.SourceDraft
import app.justread.source.SourceImport
import app.justread.text.TextRules
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/** A manual download is untrusted input. Preparing it never writes to the library. */
internal sealed interface SubscriptionPreview {
    data class Books(val draft: SourceDraft) : SubscriptionPreview
    sealed interface Batch : SubscriptionPreview
    data class Definitions(val definitions: List<SubscriptionDef>) : Batch
    data class Feeds(val sources: List<RssSource>, val skipped: Int) : Batch
    data class Rules(val entries: List<LiteralRule>, val skipped: Int) : Batch {
        fun toJson() = JsonArray(entries.map { it.original }).toString()
    }

    companion object {
        const val MAX_BYTES = 2 * 1024 * 1024
        private const val RULE_BYTES = 128 * 1024

        fun parse(type: Int, text: String): SubscriptionPreview {
            if (type == 0) return Books(SourceImport.parse(text))
            if (type != 3) check(text.length <= MAX_BYTES) { "订阅内容不能超过 2 MiB。" }
            val raw = text.removePrefix("\uFEFF")
            val root = if (type == 3) SourceImport.document(raw) else BoundedJson.parse(raw, maxDepth = 32)
            val items = if (root is JsonArray) root else listOf(root)
            val first = items.firstOrNull() as? JsonObject
            val kind = when {
                type != 3 -> type
                first?.containsKey("bookSourceUrl") == true -> 0
                first?.containsKey("sourceUrl") == true -> 1
                first?.containsKey("pattern") == true -> 2
                else -> error("无法识别订阅类型，请使用书源、RSS 订阅源或替换规则 JSON。")
            }
            if (kind == 0) return Books(SourceImport.parseRows(root))
            val size = if (text.length > MAX_BYTES) text.length else text.toByteArray().size
            check(size <= MAX_BYTES) { "订阅内容不能超过 2 MiB。" }
            if (type == 3) BoundedJson.checkTree(root, maxDepth = 32)
            return when (kind) {
                1 -> {
                    val sources = FeedDefinitions.parse(root)
                    Feeds(sources, items.size - sources.size)
                }
                2 -> {
                    check(size <= RULE_BYTES) { "替换规则文件不能超过 128 KiB。" }
                    check(items.size in 1..100) { "一次可导入 1 到 100 条替换规则。" }
                    val entries = items.mapNotNull { (it as? JsonObject)?.literalRule() }
                    check(entries.isNotEmpty()) { "没有可导入的字面替换规则，正则规则已跳过。" }
                    Rules(entries, items.size - entries.size)
                }
                else -> error("不支持此订阅类型。")
            }
        }
    }
}

/** Retain the validated input so confirmation can use the existing rule importer and its limits. */
internal data class LiteralRule(val pattern: String, val replacement: String, val original: JsonObject)

private fun JsonObject.literalRule(): LiteralRule? {
    fun field(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()
    fun flag(key: String) = (get(key) as? JsonPrimitive)?.booleanOrNull
    if ("isRegex" in this && flag("isRegex") != false) return null
    if (listOf("name", "pattern", "regex", "replacement").any { it in this && (get(it) as? JsonPrimitive)?.isString != true }) return null
    val pattern = field("pattern").ifBlank { field("regex") }
    if (pattern.isBlank()) return null
    val rule = TextRule(
        id = "preview", name = field("name"), needle = pattern, replacement = field("replacement"),
        scopeTitle = flag("scopeTitle") == true, scopeContent = flag("scopeContent") != false,
    )
    if (runCatching { TextRules.validate(rule) }.isFailure) return null
    return LiteralRule(pattern, rule.replacement, this)
}
