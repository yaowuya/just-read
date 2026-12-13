package app.justread.source

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale

/**
 * Request and response encodings a book source may declare.
 *
 * Names are normalised the way HTTP headers and HTML meta tags spell them. A name outside the
 * list is refused instead of being decoded as UTF-8 by accident.
 */
object SourceCharset {
    private val utf8 = Charsets.UTF_8
    private val aliases = mapOf(
        "utf-8" to "UTF-8",
        "utf8" to "UTF-8",
        "us-ascii" to "UTF-8",
        "ascii" to "UTF-8",
        "gbk" to "GBK",
        "gb2312" to "GBK",
        "cp936" to "GBK",
        "windows-936" to "GBK",
        "gb18030" to "GB18030",
        "shift-jis" to "Shift_JIS",
        "sjis" to "Shift_JIS",
        "windows-31j" to "Shift_JIS",
        "ms932" to "Shift_JIS",
        "cp932" to "Shift_JIS",
        "x-sjis" to "Shift_JIS",
        "euc-kr" to "EUC-KR",
        "ks-c-5601-1987" to "EUC-KR",
        "cp949" to "EUC-KR",
        "euc-jp" to "EUC-JP",
    )

    val supported: Set<String> = aliases.keys

    private val headerCharset = Regex("""charset\s*=\s*["']?([^;\s"']+)""", RegexOption.IGNORE_CASE)
    private val metaCharset = Regex("""charset\s*=\s*["']?\s*([\w-]+)""", RegexOption.IGNORE_CASE)
    private val xmlEncoding = Regex("""encoding\s*=\s*["']([\w-]+)["']""", RegexOption.IGNORE_CASE)

    fun normalize(declared: String?): String =
        declared?.trim()?.lowercase(Locale.ROOT)?.replace('_', '-') ?: ""

    /** The charset for [declared], UTF-8 when nothing is declared, or null when unsupported. */
    fun forName(declared: String?): Charset? {
        val name = normalize(declared)
        if (name.isEmpty()) return utf8
        val javaName = aliases[name] ?: return null
        return try {
            Charset.forName(javaName)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * 检测本地书源文件的编码：BOM 优先，否则按严格 UTF-8 解码样本，
     * 失败时回退 GBK，兼容常见中文书源包。
     */
    fun detect(bytes: ByteArray): Charset {
        if (bytes.size >= 2) {
            val first = bytes[0].toInt() and 0xff
            val second = bytes[1].toInt() and 0xff
            if (first == 0xff && second == 0xfe) return Charsets.UTF_16LE
            if (first == 0xfe && second == 0xff) return Charsets.UTF_16BE
        }
        return if (isValidUtf8(bytes)) utf8 else forName("gbk") ?: utf8
    }

    private fun isValidUtf8(bytes: ByteArray): Boolean {
        val result = utf8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes), CharBuffer.allocate(bytes.size), false)
        return !result.isError
    }

    /**
     * Decodes a response body.
     *
     * Order: byte-order mark, charset declared by the response header (unknown names are
     * refused), charset declared by the document itself, strict UTF-8, then GBK with
     * replacement so a page with a few stray bytes still reads.
     */
    fun decode(bytes: ByteArray, contentType: String?): String {
        if (bytes.size >= 2) {
            val first = bytes[0].toInt() and 0xff
            val second = bytes[1].toInt() and 0xff
            if (first == 0xff && second == 0xfe) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            if (first == 0xfe && second == 0xff) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        val declared = headerCharset.find(contentType.orEmpty())?.groupValues?.get(1)
        if (!declared.isNullOrBlank()) {
            val charset = forName(declared)
                ?: throw SourceTransportException(
                    SourceTransportException.Kind.INVALID_ENCODING,
                    "暂不支持书源响应编码 $declared。",
                )
            if (charset != utf8) return lenient(bytes, charset)
        }
        val sniffed = sniff(bytes)
        val sniffedCharset = sniffed?.let { forName(it) }
        if (sniffedCharset != null && sniffedCharset != utf8) return lenient(bytes, sniffedCharset)
        val body = if (bytes.size >= 3 &&
            bytes[0].toInt() and 0xff == 0xef &&
            bytes[1].toInt() and 0xff == 0xbb &&
            bytes[2].toInt() and 0xff == 0xbf
        ) {
            bytes.copyOfRange(3, bytes.size)
        } else {
            bytes
        }
        return try {
            strict(body, utf8)
        } catch (_: CharacterCodingException) {
            lenient(body, forName("gbk") ?: utf8)
        }
    }

    /** The charset the document declares in its first bytes, if it is markup. */
    fun sniff(bytes: ByteArray): String? {
        val head = String(bytes, 0, minOf(bytes.size, 2048), Charsets.ISO_8859_1)
        val trimmed = head.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        if (!trimmed.startsWith("<")) return null
        val match = if (trimmed.startsWith("<?xml", ignoreCase = true)) {
            xmlEncoding.find(trimmed) ?: metaCharset.find(trimmed)
        } else {
            metaCharset.find(trimmed)
        }
        return match?.groupValues?.get(1)?.lowercase(Locale.ROOT)?.replace('_', '-')
    }

    /** Encodes request text, refusing characters the charset cannot represent. */
    fun encode(value: String, charset: Charset): ByteArray = try {
        val buffer = charset.newEncoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .encode(java.nio.CharBuffer.wrap(value))
        ByteArray(buffer.remaining()).also { buffer.get(it) }
    } catch (_: CharacterCodingException) {
        throw SourceTransportException(
            SourceTransportException.Kind.INVALID_REQUEST,
            "文本包含 ${charset.name()} 无法编码的字符。",
        )
    }

    /** Percent-encodes [value] for a query string, using the unreserved set of RFC 3986. */
    fun queryEncode(value: String, charset: Charset): String {
        val output = StringBuilder()
        for (byte in encode(value, charset)) {
            val code = byte.toInt() and 0xff
            when {
                code in 0x41..0x5a || code in 0x61..0x7a || code in 0x30..0x39 -> output.append(code.toChar())
                code == 0x2d || code == 0x2e || code == 0x5f || code == 0x7e -> output.append(code.toChar())
                code == 0x20 -> output.append('+')
                else -> output.append('%').append(String.format(Locale.ROOT, "%02X", code))
            }
        }
        return output.toString()
    }

    private fun strict(bytes: ByteArray, charset: Charset): String = charset.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes))
        .toString()

    private fun lenient(bytes: ByteArray, charset: Charset): String = charset.newDecoder()
        .onMalformedInput(CodingErrorAction.REPLACE)
        .onUnmappableCharacter(CodingErrorAction.REPLACE)
        .decode(ByteBuffer.wrap(bytes))
        .toString()
}
