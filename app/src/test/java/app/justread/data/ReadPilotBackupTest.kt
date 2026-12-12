package app.justread.data

import app.justread.domain.ReaderSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class ReadPilotBackupTest {
    // Synthetic LocalBackupCodec.encode output, formatted for readability. The second bookmark
    // predates chapter fingerprints. Dart emits local times without a UTC offset.
    private val plain = """
        {
          "format":"read-pilot-local","version":1,"createdAt":"2026-01-01T00:00:00.123456Z",
          "books":[{
            "id":"local-abc-0","title":"山路","author":"本地文件","description":"从 山路.txt 导入的本地文字。",
            "category":"本地","coverStyle":5,"sourceLabel":"本地导入","addedAt":"2025-12-31T12:34:56.234567",
            "isExcerpt":false,"provenance":"由你导入的本地 TXT，未上传到任何服务器。",
            "chapters":[
              {"id":"local-abc-0-0","title":"序言","paragraphs":["起始。"]},
              {"id":"local-abc-0-1","title":"第一章","paragraphs":["山上","回望来时路。"]}
            ],
            "position":{"chapterIndex":1,"paragraphIndex":1},
            "lastOpenedAt":"2026-01-01T00:00:00.123456Z","finished":false
          }],
          "bookmarks":[
            {"id":"note-123","bookId":"local-abc-0","chapterIndex":1,"paragraphIndex":1,"quote":"回望来时路。",
             "chapterId":"local-abc-0-1","paragraphFingerprint":"6-191ae861","note":"心中所想","createdAt":"2026-01-01T00:00:00.123456Z"},
            {"id":"note-124","bookId":"local-abc-0","chapterIndex":0,"paragraphIndex":0,"quote":"起始。",
             "note":"","createdAt":"2025-12-31T12:34:56.234567"}
          ],
          "groups":[{"id":"group-123","name":"收藏","createdAt":"2026-01-01T00:00:00.123456Z","bookIds":["local-abc-0"]}],
          "textRules":{"local-abc-0":[{"id":"rule-123","needle":"山上","replacement":"山中","enabled":false}]},
          "settings":{"theme":"sage","flow":"scrolling","fontSize":18.0,"lineHeight":1.65,"paragraphSpacing":15.0,
                      "brightness":78.0,"serif":false,"boldText":true,"tocDescending":true}
        }
    """.trimIndent()

    @Test
    fun previewsAndConvertsAnExportWithReadingProgressNotesGroupsRulesAndSettings() {
        val bytes = plain.encodeToByteArray()
        val preview = BackupCodec.preview(bytes, null)
        val payload = BackupCodec.decode(bytes, null)
        assertTrue(preview.hasSettings)
        assertEquals(preview.books, payload.books)
        val book = payload.books.single()
        assertEquals("local-abc-0", book.id)
        assertEquals("山路", book.title)
        assertEquals("本地文件", book.author)
        assertEquals("本地导入", book.sourceLabel)
        assertFalse(book.remote)
        val local = LocalDateTime.of(2025, 12, 31, 12, 34, 56, 234_000_000)
        assertEquals(local.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), book.addedAt)
        assertEquals(1_767_225_600_123L, book.lastOpenedAt)
        assertEquals(1, book.chapterIndex)
        assertEquals(1, book.paragraphIndex)
        assertEquals(0.5f, book.chapterFraction)
        assertEquals(listOf("序言", "第一章"), book.chapters.map { it.title })
        assertTrue(book.chapters.all { it.cached })
        assertEquals(2, book.chapters.last().paragraphCount)
        assertEquals(listOf("山上", "回望来时路。"), payload.chapters.getValue(book.id)[book.chapters.last().id])
        val note = payload.notes.first()
        assertEquals(book.id, note.bookId)
        assertEquals(book.chapters.last().id, note.chapterId)
        assertEquals("6-191ae861", note.paragraphFingerprint)
        assertEquals("回望来时路。", note.quote)
        assertEquals("心中所想", note.body)
        assertEquals(book.lastOpenedAt, note.createdAt)
        assertTrue(payload.notes.last().isBookmark)
        assertEquals(book.addedAt, payload.notes.last().createdAt)
        assertEquals("收藏", payload.groups.single().name)
        assertEquals(listOf(payload.groups.single().id), book.groupIds)
        val rule = payload.textRules.single()
        assertEquals(book.id, rule.bookId)
        assertEquals("山上", rule.needle)
        assertEquals("山中", rule.replacement)
        assertFalse(rule.enabled || rule.isRegex)
        assertEquals(ReaderSettings("sage", "scrolling", 18f, 1.65f, 15f, 78f, false, true, true), payload.settings)
        val native = BackupCodec.encode(payload, null)
        assertTrue(native.decodeToString().contains("\"format\":\"justread-backup-v1\""))
        assertEquals(payload, BackupCodec.decode(native, null))
    }

    @Test
    fun pathIdentifiersBecomeStableLocalKeysAndKeepTheirReferences() {
        fun imported(rawId: String) = BackupCodec.decode(
            plain.replace("local-abc-0", rawId).replace("group-123", "../group")
                .replace("note-123", "../note").replace("rule-123", "../rule").encodeToByteArray(), null,
        )
        val payload = imported("../../book|raw")
        assertEquals(payload, imported("../../book|raw"))
        val book = payload.books.single()
        val group = payload.groups.single()
        val rule = payload.textRules.single()
        val note = payload.notes.first()
        for (id in listOf(book.id, group.id, rule.id, note.id) + book.chapters.map { it.id }) {
            assertTrue(id.matches(Regex("[a-zA-Z0-9_-]{1,96}")))
        }
        assertTrue(book.id != imported(book.id).books.single().id)
        assertEquals(listOf(group.id), book.groupIds)
        assertEquals(book.id, rule.bookId)
        assertEquals(book.id, note.bookId)
        assertEquals(book.chapters.last().id, note.chapterId)
        assertEquals(listOf("山上", "回望来时路。"), payload.chapters.getValue(book.id)[note.chapterId])
    }

    @Test
    fun localRuleIdsAreScopedByBookAndQuotedTextIsNotParsedAsMetadata() {
        val book = """{"id":"public-test","title":"小集","addedAt":"2026-01-01T00:00:00Z",
            "chapters":[{"id":"one","title":"章","paragraphs":["{\"version\":2,\"version\":1}"]}],
            "position":{"chapterIndex":0,"paragraphIndex":0}}"""
        val rule = """"public-test":[{"id":"rule-123","needle":"甲","replacement":"乙"}]"""
        val text = plain.replace("\"books\":[", "\"books\":[$book,")
            .replace("\"textRules\":{", "\"textRules\":{$rule,")
        val payload = BackupCodec.decode(text.encodeToByteArray(), null)
        assertEquals(setOf("public-test", "local-abc-0"), payload.textRules.map { it.bookId }.toSet())
        assertEquals(2, payload.textRules.distinctBy { it.id }.size)
        assertEquals("""{"version":2,"version":1}""", payload.chapters["public-test"]?.get("one")?.single())
    }

    @Test
    fun enforcesTheFlutterByteLimitAndStrictUtf8BeforePreview() {
        val bytes = plain.encodeToByteArray()
        val large = ByteArray(10 * 1024 * 1024 + 1) { 32 }
        bytes.copyInto(large)
        assertThrows(IllegalStateException::class.java) { BackupCodec.preview(large, null) }
        bytes[bytes.indexOfFirst { it < 0 }] = -1
        assertThrows(IllegalStateException::class.java) { BackupCodec.preview(bytes, null) }
    }

    private fun reject(original: String, replacement: String) {
        val malformed = plain.replaceFirst(original, replacement)
        assertTrue(original, malformed != plain)
        val unused = "unused password".toCharArray()
        assertThrows(replacement, IllegalStateException::class.java) {
            BackupCodec.preview(malformed.encodeToByteArray(), unused)
        }
        assertTrue(unused.all { it == '\u0000' })
    }

    @Test
    fun rejectsMalformedOrUnsupportedDocumentsBeforePreview() {
        reject("read-pilot-local", "other-format")
        reject("\"version\":1", "\"version\":2")
        reject("\"version\":1", "\"version\":\"1\"")
        reject("\"version\":1", "\"version\":2,\"v\\u0065rsion\":1")
        reject("\"createdAt\":", "\"payload\":{},\"createdAt\":")
        reject("2025-12-31T12:34:56.234567", "2025-02-30T12:00:00")
        reject("\"author\":", "\"sourceId\":\"remote\",\"author\":")
        reject("\"paragraphs\":", "\"url\":\"file:///tmp/chapter\",\"paragraphs\":")
        reject("\"起始。\"", "23")
        reject("\"起始。\"", "\"first\\u001esecond\"")
        reject("\"id\":\"local-abc-0-1\"", "\"id\":\"local-abc-0-0\"")
        reject("\"paragraphIndex\":1", "\"paragraphIndex\":2")
        reject("\"bookId\":\"local-abc-0\"", "\"bookId\":\"not-present\"")
        reject("\"chapterId\":\"local-abc-0-1\"", "\"chapterId\":\"local-abc-0-0\"")
        reject("6-191ae861", "6-1010")
        reject("note-124", "note-123")
        reject("\"bookIds\":[\"local-abc-0\"]", "\"bookIds\":[\"missing\"]")
        reject("\"textRules\":{", "\"textRules\":{\"missing\":[],")
        reject("\"enabled\":false", "\"enabled\":true,\"isRegex\":true")
        reject("\"serif\":false", "\"wifiOnlyDownloads\":true")
    }

    @Test
    fun enforcesFlutterGroupRuleAndReadingSettingConstraints() {
        reject("\"name\":\"收藏\"", "\"name\":\" 收藏\"")
        reject("\"groups\":[", "\"groups\":[{\"id\":\"other\",\"name\":\"收藏\",\"bookIds\":[],\"createdAt\":\"2026-01-01T00:00:00Z\"},")
        reject("\"needle\":\"山上\"", "\"needle\":\"   \"")
        reject("\"needle\":\"山上\"", "\"needle\":\"${"a".repeat(65)}\"")
        reject("\"replacement\":\"山中\"", "\"replacement\":\"山\\n中\"")
        reject("\"replacement\":\"山中\"", "\"replacement\":\"${"b".repeat(129)}\"")
        reject("\"sage\"", "\"unknown\"")
        reject("\"scrolling\"", "\"diagonal\"")
        reject("\"brightness\":78.0", "\"brightness\":-10.0")
    }
}
