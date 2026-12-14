package app.justread.source

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.nio.charset.Charset

/** One transport-ready request for a declared book source. */
data class SourceRequest(
    val url: String,
    val method: String = "GET",
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray? = null,
    val charset: Charset = Charsets.UTF_8,
    /** Declared retry count after the first attempt, or null to use the caller's default. */
    val retry: Int? = null,
)

/**
 * Compiles source templates into requests without doing any I/O.
 *
 * A template is a URL with `{{name}}` slots, optionally followed by `,{...}` request options
 * (`method`, `body`, `headers`, `charset`, `retry`). A URL segment such as `<1,2,3>` selects one
 * alternative by the request's `page` variable. Slots are filled from the call's variables, never
 * evaluated as expressions.
 */
object RequestPlanner {
    const val DEFAULT_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36"

    val prohibitedHeaders = setOf(
        "connection",
        "content-length",
        "host",
        "keep-alive",
        "proxy-authenticate",
        "proxy-authorization",
        "te",
        "trailer",
        "transfer-encoding",
        "upgrade",
    )

    private val placeholder = Regex("""\{\{(.*?)\}\}""")
    private val plainName = Regex("""^[A-Za-z_$][\w$]*$""")
    private val jsBlock = Regex("""^\s*<js>([\s\S]*)</js>\s*$""", RegexOption.IGNORE_CASE)
    private val hostBridge = Regex("""@webjs:|<webjs>""", RegexOption.IGNORE_CASE)
    private val pageChoices = Regex("""<([^<>]+)>""")

    fun plan(
        sourceUrl: String,
        template: String,
        variables: Map<String, String> = emptyMap(),
        staticHeaders: Map<String, String> = emptyMap(),
    ): SourceRequest {
        val (urlTemplate, rawOptions) = splitOptions(template)
        val options = when (rawOptions) {
            null -> JsonObject(emptyMap())
            else -> expandValue(rawOptions, sourceUrl, variables) as? JsonObject
                ?: throw invalid("请求 options 必须是 JSON 对象。")
        }
        val declaredCharset = text(options["charset"])
        val charset = SourceCharset.forName(declaredCharset)
            ?: throw SourceTransportException(
                SourceTransportException.Kind.UNSUPPORTED,
                "暂不支持请求编码 ${SourceCharset.normalize(declaredCharset)}。",
            )
        val expandedUrl = expand(
            selectPage(urlTemplate, variables["page"]),
            sourceUrl,
            variables,
            encodeForUrl = true,
            charset,
        )
        val url = RuleEngine.absUrl(sourceUrl, expandedUrl)
            ?: throw SourceTransportException(SourceTransportException.Kind.INVALID_URL, "书源请求地址无效。")
        val method = text(options["method"]).ifEmpty { "GET" }.uppercase()
        val retry = text(options["retry"]).toIntOrNull()?.coerceIn(0, 3)
        if (method !in setOf("GET", "POST", "HEAD")) {
            throw SourceTransportException(SourceTransportException.Kind.UNSUPPORTED, "暂不支持 HTTP $method。")
        }

        val headers = linkedMapOf<String, String>()
        staticHeaders.forEach { (name, value) ->
            headers[name.lowercase()] = expand(value, sourceUrl, variables, encodeForUrl = false, charset)
        }
        headers.putIfAbsent("user-agent", DEFAULT_USER_AGENT)
        headers.putAll(decodeHeaders(options["headers"]))

        var body: ByteArray? = null
        val bodyValue = options["body"]
        if (bodyValue != null && bodyValue !is JsonNull && method != "POST") {
            throw invalid("$method 请求不能携带 body。")
        }
        if (bodyValue != null && bodyValue !is JsonNull && method == "POST") {
            val contentType = headers["content-type"]?.lowercase()
            when {
                bodyValue is JsonObject && contentType?.contains("json") != true -> {
                    headers.putIfAbsent(
                        "content-type",
                        "application/x-www-form-urlencoded; charset=${charset.name().lowercase()}",
                    )
                    val fields = bodyValue.mapValues { (_, value) -> text(value) }
                    body = SourceCharset.encode(formEncode(fields, charset), charset)
                }
                bodyValue is JsonPrimitive -> {
                    headers.putIfAbsent("content-type", "text/plain; charset=${charset.name().lowercase()}")
                    body = SourceCharset.encode(bodyValue.content, charset)
                }
                else -> {
                    if (charset != Charsets.UTF_8) {
                        throw SourceTransportException(
                            SourceTransportException.Kind.UNSUPPORTED,
                            "JSON 请求正文只支持 UTF-8。",
                        )
                    }
                    headers.putIfAbsent("content-type", "application/json")
                    body = bodyValue.toString().toByteArray(Charsets.UTF_8)
                }
            }
        }
        return SourceRequest(url, method, validateHeaders(headers), body, charset, retry)
    }

    /**
     * Picks one `<a,b,c>` URL alternative by the one-based page number, clamping to the last
     * entry. A missing or non-numeric page selects the first alternative.
     */
    private fun selectPage(template: String, page: String?): String {
        val match = pageChoices.find(template) ?: return template
        val choices = match.groupValues[1].split(',').map { it.trim() }
        if (choices.isEmpty()) return template
        val index = ((page?.toIntOrNull() ?: 1).coerceAtLeast(1) - 1).coerceAtMost(choices.lastIndex)
        return template.replaceRange(match.range, choices[index])
    }

    /** Replaces `{{name}}` slots with request variables. */
    fun expand(
        value: String,
        sourceUrl: String,
        variables: Map<String, String>,
        encodeForUrl: Boolean,
        charset: Charset = Charsets.UTF_8,
    ): String = placeholder.replace(value) { match ->
        val name = match.groupValues[1].trim()
        if (name.isEmpty()) throw invalid("模板表达式 {{}} 缺少变量名。")
        val raw = if (name == "baseUrl") {
            sourceUrl
        } else {
            variables[name] ?: throw SourceTransportException(
                SourceTransportException.Kind.UNSUPPORTED,
                "模板表达式 {{$name}} 缺少变量。",
            )
        }
        if (encodeForUrl && name != "baseUrl") SourceCharset.queryEncode(raw, charset) else raw
    }

    /** The inner script when [value] is only `<js>...</js>` or `@js:...`. */
    fun requestScript(value: String): String? {
        val text = value.trim()
        val match = jsBlock.find(text)
        if (match != null) return match.groupValues[1].trim().takeIf { it.isNotEmpty() }
        if (!text.startsWith("@js:", ignoreCase = true)) return null
        if (hostBridge.containsMatchIn(text)) return null
        return text.substring(4).trim().takeIf { it.isNotEmpty() }
    }

    /** Option names a request template declares after its trailing `,{...}` block. */
    fun optionKeys(template: String): Set<String> {
        if (requestScript(template) != null) return emptySet()
        return splitOptions(template).second?.keys.orEmpty()
    }

    /** Static request headers declared by the source, with names in lower case. */
    fun staticHeaders(rawJson: String): Map<String, String> =
        RuleEngine.rootObject(rawJson)?.let { staticHeaders(it) }.orEmpty()

    internal fun staticHeaders(root: JsonObject): Map<String, String> {
        return when (val header = root["header"]) {
            is JsonObject -> headerFields(header)
            is JsonPrimitive -> {
                val text = header.content.trim()
                if (text.isEmpty() || requestScript(text) != null) emptyMap()
                else (BoundedJson.parseOrNull(text, 16) as? JsonObject)?.let { headerFields(it) } ?: emptyMap()
            }
            else -> emptyMap()
        }
    }

    /** A sandboxed `<js>` header script, or null when the header is static or unsafe. */
    fun headerScript(rawJson: String): String? {
        val root = RuleEngine.rootObject(rawJson) ?: return null
        val header = root["header"] as? JsonPrimitive ?: return null
        val script = requestScript(header.content) ?: return null
        return script.takeIf { ScriptSandbox.isSandboxed(it) }
    }

    fun headerFields(decoded: JsonObject): Map<String, String> {
        val headers = linkedMapOf<String, String>()
        for ((rawName, value) in decoded) {
            val name = rawName.trim()
            if (name.isEmpty() || name.contains('\r') || name.contains('\n')) {
                throw invalid("header 名称不能为空或包含换行。")
            }
            if (name.lowercase() in prohibitedHeaders) throw invalid("header.$name 不允许由书源设置。")
            if (value !is JsonPrimitive || value is JsonNull) throw invalid("header.$name 必须是字符串、数字或布尔值。")
            if (value.content.contains('\r') || value.content.contains('\n')) throw invalid("header.$name 不能包含换行。")
            headers[name.lowercase()] = value.content
        }
        return headers
    }

    /** Plain `variable` entries a request may substitute. */
    fun sourceVariables(rawJson: String): Map<String, String> {
        val root = RuleEngine.rootObject(rawJson) ?: return emptyMap()
        val raw = root["variable"] ?: return emptyMap()
        val entries: List<Pair<String, JsonElement>> = when (raw) {
            is JsonObject -> raw.entries.map { it.key to it.value }
            is JsonPrimitive -> {
                val text = raw.content.trim()
                if (text.isEmpty()) {
                    emptyList()
                } else if (text.startsWith("{")) {
                    (BoundedJson.parseOrNull(text, 16) as? JsonObject)?.map { it.key to it.value } ?: emptyList()
                } else {
                    text.split('\n').mapNotNull { line ->
                        val equals = line.indexOf('=')
                        if (equals <= 0) null else line.substring(0, equals) to JsonPrimitive(line.substring(equals + 1))
                    }
                }
            }
            else -> emptyList()
        }
        val output = linkedMapOf<String, String>()
        for ((key, value) in entries) {
            if (output.size >= 32) break
            val name = key.trim()
            if (!plainName.matches(name) || name == "key" || name == "page" || name == "baseUrl") continue
            if (value !is JsonPrimitive || value is JsonNull) continue
            val text = value.content.trim()
            if (text.isEmpty() || text.length > 512 || text.contains('\r') || text.contains('\n')) continue
            output[name] = text
        }
        return output
    }

    private fun splitOptions(template: String): Pair<String, JsonObject?> {
        var searchBefore = template.length
        while (true) {
            val comma = template.lastIndexOf(',', searchBefore - 1)
            if (comma < 0) return template.trim() to null
            val candidate = template.substring(comma + 1).trim()
            if (candidate.startsWith("{") && candidate.endsWith("}")) {
                val decoded = BoundedJson.parseOrNull(candidate, 16)
                if (decoded is JsonObject) return template.substring(0, comma).trim() to decoded
            }
            searchBefore = comma
        }
    }

    private fun expandValue(value: JsonElement, sourceUrl: String, variables: Map<String, String>): JsonElement =
        when (value) {
            is JsonPrimitive -> if (value is JsonNull) value
            else JsonPrimitive(expand(value.content, sourceUrl, variables, encodeForUrl = false))
            is JsonArray -> JsonArray(value.map { expandValue(it, sourceUrl, variables) })
            is JsonObject -> JsonObject(value.mapValues { (_, item) -> expandValue(item, sourceUrl, variables) })
        }

    private fun decodeHeaders(value: JsonElement?): Map<String, String> {
        if (value == null || value is JsonNull) return emptyMap()
        val decoded = when (value) {
            is JsonPrimitive -> {
                if (value.content.isEmpty()) return emptyMap()
                BoundedJson.parseOrNull(value.content, 16)
                    ?: throw invalid("请求 options.headers 不是有效的 JSON 对象。")
            }
            else -> value
        }
        if (decoded !is JsonObject) throw invalid("请求 options.headers 必须是对象。")
        return headerFields(decoded)
    }

    private fun validateHeaders(headers: Map<String, String>): Map<String, String> {
        for ((name, value) in headers) {
            if (name.isEmpty() || name.contains('\r') || name.contains('\n') || name.lowercase() in prohibitedHeaders ||
                value.contains('\r') || value.contains('\n') || value.length > 8192
            ) {
                throw invalid("请求 header $name 不安全。")
            }
        }
        return headers
    }

    private fun formEncode(fields: Map<String, String>, charset: Charset): String = fields.entries.joinToString("&") {
        "${SourceCharset.queryEncode(it.key, charset)}=${SourceCharset.queryEncode(it.value, charset)}"
    }

    private fun text(value: JsonElement?): String = when (value) {
        null, JsonNull -> ""
        is JsonPrimitive -> value.content
        else -> value.toString()
    }

    private fun invalid(message: String): SourceTransportException =
        SourceTransportException(SourceTransportException.Kind.INVALID_REQUEST, message)
}
