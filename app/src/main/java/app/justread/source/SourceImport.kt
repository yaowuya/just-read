package app.justread.source

import android.util.JsonReader
import android.util.JsonToken
import app.justread.domain.BookSource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.PushbackReader
import java.io.Reader
import java.nio.charset.Charset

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
 * File and link imports stream the top-level array, so a very large aggregate never needs a
 * second full copy of the JSON in memory.
 */
object SourceImport {
    /** 大型聚合书源包可达数十 MiB；上限与解析前的检查保持一致。 */
    const val MAX_BYTES = 100 * 1024 * 1024
    /** RuleSub 自动拉取仍走整段 fetchText，保留较小上限，避免多份完整副本。 */
    const val SUBSCRIPTION_MAX_BYTES = 20 * 1024 * 1024
    const val MAX_SOURCES = 20_000
    private const val CHARSET_SAMPLE_BYTES = 64 * 1024
    private val json = Json { ignoreUnknownKeys = true }
    private val groupSeparators = Regex("""[,;，；]""")

    fun parse(text: String): SourceDraft = parseRows(document(text))

    /** 文件导入先按样本检测编码，再流式读取，避免先变成一个大 String。 */
    fun parse(file: File): SourceDraft {
        val sampleSize = minOf(file.length(), CHARSET_SAMPLE_BYTES.toLong()).toInt()
        val sample = ByteArray(sampleSize)
        var read = 0
        file.inputStream().use { input ->
            while (read < sampleSize) {
                val count = input.read(sample, read, sampleSize - read)
                if (count < 0) break
                read += count
            }
        }
        val charset = SourceCharset.detect(sample.copyOf(read))
        return file.inputStream().use { parse(it, charset) }
    }

    /** 链接导入先下载到临时文件，再从这里流式读取。 */
    fun parse(input: InputStream, charset: Charset = Charsets.UTF_8): SourceDraft {
        val limited = BoundedInput(input, MAX_BYTES)
        val reader = PushbackReader(InputStreamReader(limited, charset), 1)
        val first = reader.read()
        if (first != -1 && first != 0xFEFF) reader.unread(first)
        return parse(reader)
    }

    /** 先按字符数快速拒绝；中英文混合的大包再按 UTF-8 字节数复核，避免提前复制整段字节。 */
    internal fun exceedsBudget(text: String, maxBytes: Int = MAX_BYTES): Boolean =
        text.length > maxBytes ||
            (text.length > maxBytes / 3 && text.toByteArray(Charsets.UTF_8).size > maxBytes)

    internal val tooLargeMessage: String
        get() = "书源文件不能超过 ${MAX_BYTES / (1024 * 1024)} MiB。"

    /** Automatic RuleSub detection shares the same depth/size checks and parses the tree once. */
    internal fun document(text: String): JsonElement {
        if (exceedsBudget(text)) error(tooLargeMessage)
        if (BoundedJson.depth(text) > BoundedJson.MAX_IMPORT_DEPTH) error("书源 JSON 嵌套超过 64 层。")
        return try {
            json.parseToJsonElement(text.removePrefix(0xFEFF.toChar().toString()))
        } catch (_: Exception) {
            error("书源不是合法的 JSON。")
        }
    }

    internal fun parseRows(root: JsonElement): SourceDraft {
        val items = when (root) {
            is JsonArray -> root
            is JsonObject -> JsonArray(listOf(root))
            else -> error("书源需要是 JSON 对象或数组。")
        }
        if (items.size > MAX_SOURCES) error("一次最多导入 $MAX_SOURCES 条书源。")
        val builder = DraftBuilder()
        items.forEach(builder::add)
        return builder.finish()
    }

    /** 流式读取顶层数组或对象，一次只保留一个书源对象。 */
    internal fun parse(reader: Reader): SourceDraft {
        val builder = DraftBuilder()
        val stream = JsonReader(reader).apply { isLenient = false }
        try {
            when (stream.peek()) {
                JsonToken.BEGIN_ARRAY -> {
                    stream.beginArray()
                    while (stream.hasNext()) {
                        if (builder.total >= MAX_SOURCES) error("一次最多导入 $MAX_SOURCES 条书源。")
                        builder.add(readElement(stream, 1))
                    }
                    stream.endArray()
                }
                JsonToken.BEGIN_OBJECT -> builder.add(readElement(stream, 1))
                else -> error("书源需要是 JSON 对象或数组。")
            }
            if (stream.peek() != JsonToken.END_DOCUMENT) error("书源不是合法的 JSON。")
        } catch (_: TooLargeResponse) {
            error(tooLargeMessage)
        } catch (_: IOException) {
            error("书源不是合法的 JSON。")
        } catch (failure: IllegalStateException) {
            val message = failure.message.orEmpty()
            if (message.startsWith("书源") || message.startsWith("一次最多")) throw failure
            error("书源不是合法的 JSON。")
        }
        return builder.finish()
    }

    private fun readElement(reader: JsonReader, depth: Int): JsonElement {
        if (depth > BoundedJson.MAX_IMPORT_DEPTH) error("书源 JSON 嵌套超过 64 层。")
        return when (reader.peek()) {
            JsonToken.BEGIN_OBJECT -> {
                reader.beginObject()
                val fields = linkedMapOf<String, JsonElement>()
                while (reader.hasNext()) {
                    val name = reader.nextName()
                    fields[name] = readElement(reader, depth + 1)
                }
                reader.endObject()
                JsonObject(fields)
            }
            JsonToken.BEGIN_ARRAY -> {
                reader.beginArray()
                val items = mutableListOf<JsonElement>()
                while (reader.hasNext()) items += readElement(reader, depth + 1)
                reader.endArray()
                JsonArray(items)
            }
            JsonToken.STRING -> JsonPrimitive(reader.nextString())
            JsonToken.NUMBER -> {
                val raw = reader.nextString()
                raw.toLongOrNull()?.let { return JsonPrimitive(it) }
                JsonPrimitive(raw.toDoubleOrNull() ?: 0.0)
            }
            JsonToken.BOOLEAN -> JsonPrimitive(reader.nextBoolean())
            JsonToken.NULL -> {
                reader.nextNull()
                JsonNull
            }
            else -> error("书源不是合法的 JSON。")
        }
    }

    private class DraftBuilder {
        val parsed = mutableListOf<BookSource>()
        val reasons = linkedMapOf<String, Int>()
        var total = 0
            private set

        private fun skip(reason: String) {
            reasons[reason] = (reasons[reason] ?: 0) + 1
        }

        fun add(element: JsonElement) {
            total++
            val obj = element as? JsonObject
            if (obj == null) {
                skip("条目不是 JSON 对象")
                return
            }
            val type = (obj["bookSourceType"] as? JsonPrimitive)?.intOrNull
            if (type != null && type != 0) {
                skip("不是文字书源")
                return
            }
            val url = text(obj, "bookSourceUrl")
            val name = text(obj, "bookSourceName")
            if (url.isBlank()) {
                skip("缺少 bookSourceUrl")
                return
            }
            if (name.isBlank()) {
                skip("缺少 bookSourceName")
                return
            }
            if (RuleEngine.origin(url) == null) {
                skip("bookSourceUrl 不是不带账号的 HTTP(S) 地址")
                return
            }
            val enabled = when (val enabledElement = obj["enabled"]) {
                null -> true
                is JsonPrimitive -> enabledElement.booleanOrNull ?: run {
                    skip("enabled 必须是布尔值")
                    return
                }
                else -> {
                    skip("enabled 必须是布尔值")
                    return
                }
            }
            val review = obj["ruleReview"]
            if (review != null && !(review is JsonArray && review.isEmpty())) {
                skip("不支持评论规则")
                return
            }
            val headerProblem = runCatching { RequestPlanner.staticHeaders(obj) }.exceptionOrNull()
            if (headerProblem != null) {
                skip(headerProblem.message ?: "header 无法解析")
                return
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

        fun finish(): SourceDraft {
            if (parsed.isEmpty()) error(if (reasons.isNotEmpty()) "没有可导入的文字书源。" else "书源内容是空的。")
            val ordered = reasons.entries.sortedByDescending { it.value }.associate { it.key to it.value }
            return SourceDraft(parsed, total - parsed.size, ordered)
        }
    }

    /** 链接和文件共用的大小上限；下载端也会按同一上限截断。 */
    private class BoundedInput(input: InputStream, private val maxBytes: Int) : FilterInputStream(input) {
        private var total = 0L

        override fun read(): Int {
            val value = super.read()
            if (value >= 0) count(1)
            return value
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val read = super.read(b, off, len)
            if (read > 0) count(read)
            return read
        }

        private fun count(read: Int) {
            total += read
            if (total > maxBytes) throw TooLargeResponse()
        }
    }

    private class TooLargeResponse : RuntimeException()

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
