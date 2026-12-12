package app.justread.rss

import app.justread.domain.SubscriptionDef
import app.justread.source.BoundedJson
import app.justread.source.NetworkAddressPolicy
import app.justread.source.RuleEngine
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.InputStream
import java.net.URI
import java.nio.charset.CharacterCodingException

/** RuleSub files contain definitions only, never downloaded content. */
internal object SubscriptionDefinitions {
    const val MAX_BYTES = 1024 * 1024
    private const val TOO_LARGE = "订阅定义 JSON 不能超过 1 MiB。"
    private const val MAX_COUNT = 200

    fun read(input: InputStream): List<SubscriptionDef> {
        val bytes = ByteArray(MAX_BYTES + 1)
        var size = 0
        while (size <= MAX_BYTES) {
            val count = input.read(bytes, size, bytes.size - size)
            if (count < 0) break
            check(count > 0) { "无法读取订阅定义。" }
            size += count
        }
        check(size <= MAX_BYTES) { TOO_LARGE }
        val text = try {
            bytes.decodeToString(endIndex = size, throwOnInvalidSequence = true)
        } catch (_: CharacterCodingException) {
            error("请选择 UTF-8 编码的 JSON 文件。")
        }
        return parse(text)
    }

    fun parse(text: String): List<SubscriptionDef> {
        check(text.length <= MAX_BYTES && text.toByteArray().size <= MAX_BYTES) { TOO_LARGE }
        val array = BoundedJson.parse(text.removePrefix("\uFEFF"), maxDepth = 32) as? JsonArray
            ?: error("订阅定义应为 JSON 数组。")
        check(array.size in 1..MAX_COUNT) { "请选择包含 1 到 $MAX_COUNT 条订阅定义的文件。" }
        val definitions = array.mapIndexed { index, item ->
            fun invalid(): Nothing = error("第 ${index + 1} 条订阅定义缺少字段或字段类型错误。")
            val obj = item as? JsonObject ?: invalid()
            fun string(key: String) = (obj[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim() ?: invalid()
            fun unquoted(key: String) = (obj[key] as? JsonPrimitive)?.takeUnless { it.isString } ?: invalid()
            SubscriptionDef(
                id = unquoted("id").longOrNull ?: invalid(), name = string("name"), url = string("url"),
                type = unquoted("type").intOrNull ?: invalid(),
                customOrder = if ("customOrder" in obj) unquoted("customOrder").intOrNull ?: invalid() else 0,
                autoUpdate = if ("autoUpdate" in obj) unquoted("autoUpdate").booleanOrNull ?: invalid() else false,
                update = if ("update" in obj) unquoted("update").longOrNull ?: invalid() else 0L,
            )
        }
        return merge(emptyList(), definitions)
    }

    fun encode(definitions: List<SubscriptionDef>): ByteArray {
        val rows = merge(emptyList(), definitions).map { def ->
            buildJsonObject {
                put("id", def.id)
                put("name", def.name)
                put("url", def.url)
                put("type", def.type)
                put("customOrder", def.customOrder)
                put("autoUpdate", def.autoUpdate)
                put("update", def.update)
            }
        }
        return JsonArray(rows).toString().toByteArray().also { check(it.size <= MAX_BYTES) { TOO_LARGE } }
    }

    /** Check both before preview and inside the repository edit; do not overwrite by URL. */
    fun merge(saved: List<SubscriptionDef>, incoming: List<SubscriptionDef>): List<SubscriptionDef> {
        check(incoming.isNotEmpty()) { "没有可导入的订阅定义。" }
        val incomingIds = incoming.map { it.id }.toSet()
        check(incomingIds.size == incoming.size) { "订阅定义中有重复的 ID。" }
        val byId = saved.associateByTo(linkedMapOf()) { it.id }
        incoming.forEachIndexed { i, def ->
            check(def.name.isNotBlank() && def.name.length <= 256 && def.type in 0..3) {
                "第 ${i + 1} 条订阅的名称应为 1 至 256 个字符，类型应为 0 至 3。"
            }
            check(urlKey(def.url) != null) { "第 ${i + 1} 条订阅地址必须是无账号密码的公开 HTTP(S) 地址，最多 4096 个字符。" }
            byId[def.id] = def
        }
        check(byId.size <= MAX_COUNT) { "最多保存 $MAX_COUNT 条订阅定义。" }
        val urls = mutableSetOf<String>()
        byId.values.forEach { def ->
            val key = urlKey(def.url) ?: return@forEach
            check(urls.add(key)) { "这个订阅地址已经存在，请检查重复的定义。" }
        }
        return byId.values.sortedBy { it.customOrder }
    }

    /** Literal checks only: saving a definition must not trigger DNS or a download. */
    fun urlKey(url: String): String? {
        if (url.length > 4096) return null
        val uri = runCatching { URI(url).normalize() }.getOrNull() ?: return null
        val origin = RuleEngine.origin(url) ?: return null
        if (uri.rawUserInfo != null || uri.port == 0 || uri.port > 65535 || NetworkAddressPolicy.isForbiddenHost(uri.host)) return null
        return origin + uri.rawPath.orEmpty().ifEmpty { "/" } + (uri.rawQuery?.let { "?$it" } ?: "")
    }
}
