package app.justread.rss

import app.justread.domain.RssSource
import app.justread.source.BoundedJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/** Both manual input and subscription refresh must validate the complete batch before saving. */
internal object FeedDefinitions {
    fun parse(text: String): List<RssSource> {
        check(text.length <= 2 * 1024 * 1024) { "订阅配置文件过大。" }
        return parse(BoundedJson.parse(text.removePrefix("\uFEFF"), maxDepth = 32))
    }

    fun parse(root: JsonElement): List<RssSource> {
        val list = if (root is JsonArray) root else listOf(root)
        check(list.size in 1..200) { "请选择包含 1 到 200 个 RSS 订阅源的配置。" }
        return list.mapIndexed { i, item ->
            val obj = item as? JsonObject ?: error("第 ${i + 1} 个订阅源格式有误。")
            fun value(key: String) = (obj[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()
            val url = value("sourceUrl")
            val name = value("sourceName")
            val firstPage = url.replace(Regex("""\{\{\s*page\s*\}\}"""), "1")
            check(url.length <= 4096 && SubscriptionDefinitions.urlKey(firstPage) != null && name.length in 1..256) {
                "第 ${i + 1} 个订阅源需要公开的 HTTP(S) 地址和 1 至 256 字的名称。"
            }
            RssSource(
                url = url, name = name, group = value("sourceGroup"), comment = value("sourceComment"),
                sortUrl = value("sortUrl"), ruleArticles = value("ruleArticles"), ruleTitle = value("ruleTitle"),
                rulePubDate = value("rulePubDate"), ruleDescription = value("ruleDescription"), ruleLink = value("ruleLink"),
                ruleNextPage = value("ruleNextPage"), ruleContent = value("ruleContent"),
                customOrder = (obj["customOrder"] as? JsonPrimitive)?.intOrNull ?: i,
            )
        }.distinctBy { it.url }
    }
}
