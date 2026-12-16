package app.justread.data

import app.justread.domain.Book
import app.justread.domain.ChapterMeta
import app.justread.domain.Note
import app.justread.domain.ReaderSettings
import app.justread.domain.ShelfGroup
import app.justread.domain.TextRule
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Base64

/** Import-only schema for Flutter's LocalBackupCodec. Never deserialize foreign books as native
 * ones: the local export deliberately excludes network, archive and device-only fields. */
internal object ReadPilotBackup {
    const val MAX_PLAIN_BYTES = 10 * 1024 * 1024
    private const val MAX_ENVELOPE_BYTES = 16 * 1024 * 1024
    private const val FORMAT = "read-pilot-local"
    private val whitespace = Regex("\\s+")
    private val lineBreaks = setOf('\r', '\n', '\u0085', 0x2028.toChar(), 0x2029.toChar())

    @Serializable
    class Encrypted(val format: String, val version: Int, val kdf: Kdf, val cipher: Ciphertext)

    @Serializable
    class Kdf(val algorithm: String, val iterations: Int, val salt: String)

    @Serializable
    class Ciphertext(val algorithm: String, val nonce: String, val ciphertext: String, val mac: String)

    fun encryptedOrNull(json: Json, text: String, size: Int): Encrypted? {
        check(size <= MAX_ENVELOPE_BYTES) { "本地备份超过 16 MiB。" }
        val envelope = try {
            json.decodeFromString<Encrypted>(text)
        } catch (_: SerializationException) {
            return null
        }
        checkFields(json, text)
        check(envelope.format == "$FORMAT-encrypted" && envelope.version == 1) { "无法识别的加密备份版本。" }
        check(envelope.cipher.algorithm == "AES-256-GCM") { "备份加密算法无效。" }
        return envelope
    }

    @Serializable
    private class LocalBackup(
        val format: String,
        val version: Int,
        val createdAt: String,
        val books: List<LocalBook>,
        val bookmarks: List<Bookmark>,
        val groups: List<Group>,
        val textRules: Map<String, List<Rule>>,
        val settings: Settings,
    )

    @Serializable
    private class LocalBook(
        val id: String,
        val title: String,
        val author: String = "佚名",
        val description: String = "",
        val category: String = "文学",
        val coverStyle: Int = 0,
        val sourceLabel: String = "本地导入",
        val addedAt: String,
        val isExcerpt: Boolean = false,
        val provenance: String = "",
        val chapters: List<Chapter>,
        val position: Position,
        val lastOpenedAt: String? = null,
        val finished: Boolean = false,
    )

    @Serializable
    private class Chapter(val id: String, val title: String, val paragraphs: List<String>)

    @Serializable
    private class Position(val chapterIndex: Int, val paragraphIndex: Int)

    @Serializable
    private class Bookmark(
        val id: String,
        val bookId: String,
        val chapterIndex: Int,
        val paragraphIndex: Int,
        val quote: String,
        val sourceId: String? = null,
        val chapterId: String? = null,
        val paragraphFingerprint: String? = null,
        val note: String = "",
        val createdAt: String,
    )

    @Serializable
    private class Group(val id: String, val name: String, val createdAt: String, val bookIds: List<String>)

    @Serializable
    private class Rule(val id: String, val needle: String, val replacement: String, val enabled: Boolean = true)

    @Serializable
    private class Settings(
        val theme: String = "paper",
        val flow: String = "paged",
        val fontSize: Float = 19f,
        val lineHeight: Float = 1.95f,
        val paragraphSpacing: Float = 20f,
        val brightness: Float = 100f,
        val serif: Boolean = true,
        val boldText: Boolean = false,
        val tocDescending: Boolean = false,
    )

    fun decodePlain(json: Json, text: String): BackupPayload {
        checkFields(json, text)
        val backup = json.decodeFromString<LocalBackup>(text)
        check(backup.format == FORMAT && backup.version == 1) { "无法识别的备份版本。" }
        // Dart serializes both UTC instants and local wall times (with up to six fractional digits).
        val date = DateTimeFormatter.ISO_DATE_TIME.withZone(ZoneId.systemDefault())
        fun millis(value: String) = date.parse(value, Instant::from).toEpochMilli()
        millis(backup.createdAt)
        val ids = backup.books.associate { it.id to it.id.localId() }
        fun bookId(id: String) = ids[id] ?: error("备份引用了不存在的书籍。")

        val memberships = mutableMapOf<String, MutableList<String>>()
        val groupNames = mutableSetOf<String>()
        val groups = backup.groups.map { group ->
            check(group.name.length in 1..24 && group.name == group.name.trim().replace(whitespace, " ") &&
                groupNames.add(group.name.lowercase())) { "备份分组名称无效或重复。" }
            val id = group.id.localId(128)
            for (member in group.bookIds) memberships.getOrPut(bookId(member)) { mutableListOf() }.add(id)
            ShelfGroup(id, group.name, millis(group.createdAt))
        }
        val bodies = mutableMapOf<String, Map<String, List<String>>>()
        val books = backup.books.map { book ->
            val id = bookId(book.id)
            val content = mutableMapOf<String, List<String>>()
            val catalog = book.chapters.map { chapter ->
                val key = chapter.id.localId()
                content[key] = chapter.paragraphs
                ChapterMeta(key, chapter.title, paragraphCount = chapter.paragraphs.size, cached = chapter.paragraphs.isNotEmpty())
            }
            bodies[id] = content
            val position = book.position
            val current = catalog.getOrNull(position.chapterIndex) ?: error("备份阅读章节无效。")
            Book(
                id = id, title = book.title, author = book.author, description = book.description,
                category = book.category, coverStyle = book.coverStyle, sourceLabel = book.sourceLabel,
                addedAt = millis(book.addedAt), isExcerpt = book.isExcerpt, provenance = book.provenance,
                chapters = catalog, chapterIndex = position.chapterIndex, paragraphIndex = position.paragraphIndex,
                chapterFraction = position.paragraphIndex.toFloat() / current.paragraphCount.coerceAtLeast(1),
                lastOpenedAt = book.lastOpenedAt?.let(::millis), finished = book.finished,
                groupIds = memberships[id].orEmpty(),
            )
        }
        val notes = backup.bookmarks.map { note ->
            Note(
                id = note.id.localId(), bookId = bookId(note.bookId), chapterIndex = note.chapterIndex,
                paragraphIndex = note.paragraphIndex, quote = note.quote, body = note.note,
                createdAt = millis(note.createdAt), chapterId = note.chapterId?.localId(),
                sourceId = note.sourceId, paragraphFingerprint = note.paragraphFingerprint,
            )
        }
        val rules = backup.textRules.flatMap { (owner, rules) ->
            val id = bookId(owner)
            rules.map { rule ->
                check(rule.needle.length <= 64 && rule.needle.isNotBlank() && rule.replacement.length <= 128 &&
                    rule.needle.none(lineBreaks::contains) && rule.replacement.none(lineBreaks::contains)) {
                    "备份替换规则无效。"
                }
                // Flutter rule IDs are unique per book; native restore deduplicates across all books.
                val ruleId = "$id:${rule.id.localId(128)}".localId()
                TextRule(ruleId, rule.needle, rule.replacement, rule.enabled, bookId = id)
            }
        }
        val settings = with(backup.settings) {
            check(theme in setOf("paper", "light", "dark", "sage", "mist") && flow in setOf("paged", "scrolling") &&
                fontSize in 16f..32f && lineHeight in 1.4f..2.4f && paragraphSpacing in 0f..40f && brightness in 65f..100f) {
                "备份阅读设置无效。"
            }
            ReaderSettings(theme, flow, fontSize, lineHeight, paragraphSpacing, brightness, serif, boldText, tocDescending)
        }
        return BackupPayload(books = books, chapters = bodies, notes = notes, groups = groups, settings = settings, textRules = rules)
    }

    private val scalarFields = setOf(
        "version", "iterations", "chapterIndex", "paragraphIndex", "coverStyle", "isExcerpt", "finished", "enabled",
        "fontSize", "lineHeight", "paragraphSpacing", "brightness", "serif", "boldText", "tocDescending",
    )

    // kotlinx.serialization accepts quoted numbers/booleans and silently keeps the last value
    // of a repeated field. Check the original tokens before that information is lost. Leave
    // grammar, escape decoding and field types to the strict serializers above.
    private fun checkFields(json: Json, text: String) {
        val objects = ArrayDeque<MutableSet<String>>()
        var index = 0
        var stringValues = 0
        while (index < text.length) {
            when (text[index++]) {
                '{' -> {
                    check(objects.size < 16) { "备份结构过深。" }
                    objects.addLast(hashSetOf())
                }
                '}' -> objects.removeLast()
                '"' -> {
                    val start = index - 1
                    while (index < text.length) {
                        when (text[index++]) {
                            '"' -> break
                            '\\' -> index++
                            in '\u0000'..'\u001f' -> error("备份字符串无效。")
                        }
                    }
                    val end = index
                    while (index < text.length && text[index].isWhitespace()) index++
                    if (text.getOrNull(index) != ':') {
                        // Bound allocation for a malformed array of millions of tiny strings.
                        check(++stringValues <= 1_000_000) { "备份内容过多。" }
                        continue
                    }
                    val keys = objects.last()
                    check(keys.size < 1_000 && end - start <= 512 * 6 + 2) { "备份字段过多或过长。" }
                    val key = json.decodeFromString<String>(text.substring(start, end))
                    check(keys.add(key)) { "备份字段重复。" }
                    index++
                    while (index < text.length && text[index].isWhitespace()) index++
                    check(key !in scalarFields || text.getOrNull(index) != '"') { "备份字段类型无效。" }
                }
            }
        }
    }

    private val simpleId = Regex("[a-zA-Z0-9_-]{1,63}")

    // Keep IDs shared with the bundled catalog. Never pass a path or a draft-key separator to
    // storage. Reserve the prefix so a literal ID cannot alias a mapped one on a later import.
    private fun String.localId(limit: Int = 512): String {
        check(length <= limit && isNotBlank() && none(Char::isISOControl)) { "备份标识无效。" }
        if (matches(simpleId) && !startsWith("rp-")) return this
        val hash = MessageDigest.getInstance("SHA-256").digest(encodeToByteArray(throwOnInvalidSequence = true))
        return "rp-" + Base64.getUrlEncoder().withoutPadding().encodeToString(hash)
    }
}
