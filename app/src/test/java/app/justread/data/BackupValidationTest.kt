package app.justread.data

import app.justread.domain.ActivityEntry
import app.justread.domain.Book
import app.justread.domain.ChapterMeta
import app.justread.domain.Note
import app.justread.domain.ReaderMark
import app.justread.domain.ReaderSettings
import app.justread.domain.ShelfGroup
import app.justread.domain.StylePreset
import app.justread.domain.TextRule
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupValidationTest {
    private val chapter = ChapterMeta("c", "第一章", paragraphCount = 2, cached = true)
    private val book = Book("b", "书名", "作者", chapters = listOf(chapter))
    private val note = Note("n", "b", 0, 1, "乙", createdAt = 1, chapterId = "c")
    private val payload = BackupPayload(
        books = listOf(book),
        chapters = mapOf("b" to mapOf("c" to listOf("甲", "乙"))),
        notes = listOf(note),
    )

    private fun bytes(envelope: BackupEnvelope) = Json.encodeToString(BackupEnvelope.serializer(), envelope).encodeToByteArray()

    private fun reject(envelope: BackupEnvelope) {
        assertThrows(IllegalStateException::class.java) { BackupCodec.preview(bytes(envelope), null) }
    }

    private fun reject(payload: BackupPayload) = reject(BackupEnvelope(payload = payload))

    @Test
    fun omittedV1DefaultsAndEmptyArchivedBodiesRemainReadable() {
        val legacy = """{"payload":{"books":[{"id":"b","title":"书名","author":"作者","chapters":[{"id":"c","title":"第一章"}]}]}}"""
        assertEquals("b", BackupCodec.preview(legacy.encodeToByteArray(), null).books.single().id)
        assertEquals(BackupPayload(), BackupCodec.decode("""{"payload":{}}""".encodeToByteArray(), null))
        val archived = book.copy(
            archiveKey = "local", metadataOnly = true, tocCount = 1317,
            chapters = listOf(ChapterMeta("c", "目录", url = "https://example.invalid/chapter")),
        )
        val archive = BackupPayload(books = listOf(archived), chapters = mapOf("b" to mapOf("c" to emptyList())))
        assertEquals(archive, BackupCodec.decode(BackupCodec.encode(archive, null), null))
        assertFalse(BackupCodec.preview(bytes(BackupEnvelope(payload = archive)), null).hasSettings)
        val metadata = archive.copy(books = listOf(archived.copy(archiveKey = null)))
        assertEquals(metadata, BackupCodec.decode(bytes(BackupEnvelope(payload = metadata)), null))
    }

    @Test
    fun rejectsMissingPayloadBadVersionsAndMixedEnvelopes() {
        reject(BackupEnvelope())
        reject(BackupEnvelope(format = "future", payload = payload))
        reject(payload.copy(format = "future"))
        reject(BackupEnvelope(payload = payload, ciphertext = "AAAA"))
        reject(BackupEnvelope(payload = payload, iterations = 1))
    }

    @Test
    fun rejectsMalformedUtf8UnknownFieldsAndDeepNesting() {
        val badUtf8 = """{"payload":{"settings":{"theme":"x"}}}""".encodeToByteArray()
        badUtf8[badUtf8.indexOf('x'.code.toByte())] = -1
        val nested = """{"payload":{"extra":${"[".repeat(128)}0${"]".repeat(128)}}}"""
        for (data in listOf(byteArrayOf(), badUtf8, nested.encodeToByteArray(), """{"payload":{"version":2}}""".encodeToByteArray())) {
            assertThrows(IllegalStateException::class.java) { BackupCodec.preview(data, null) }
        }
        val text = "[\\\"{".repeat(128)
        val quoted = payload.copy(notes = listOf(note.copy(body = text)))
        assertEquals(quoted, BackupCodec.decode(bytes(BackupEnvelope(payload = quoted)), null))
    }

    @Test
    fun rejectsDuplicateIdsRemoteBooksAndOrphanedRecords() {
        reject(payload.copy(books = listOf(book, book)))
        reject(payload.copy(books = listOf(book.copy(chapters = listOf(chapter, chapter)))))
        reject(payload.copy(books = listOf(book.copy(sourceId = "remote"))))
        reject(payload.copy(books = listOf(book.copy(groupIds = listOf("missing")))))
        reject(payload.copy(chapters = mapOf("missing" to emptyMap())))
        reject(payload.copy(chapters = mapOf("b" to mapOf("missing" to listOf("甲")))))
        reject(payload.copy(notes = listOf(note, note)))
        reject(payload.copy(notes = listOf(note.copy(id = " "))))
        val group = ShelfGroup("g", "分组", 1)
        reject(payload.copy(groups = listOf(group, group)))
    }

    @Test
    fun checksReadingAndNotePositionsAgainstTheCorrectBody() {
        reject(payload.copy(books = listOf(book.copy(chapterIndex = 1))))
        reject(payload.copy(books = listOf(book.copy(paragraphIndex = -1))))
        reject(payload.copy(books = listOf(book.copy(characterOffset = 2))))
        reject(payload.copy(books = listOf(book.copy(chapterFraction = 1.1f))))
        reject(payload.copy(books = listOf(book.copy(chapters = listOf(chapter.copy(paragraphCount = -1))))))
        reject(payload.copy(chapters = mapOf("b" to mapOf("c" to listOf("甲")))))
        reject(payload.copy(notes = listOf(note.copy(bookId = "missing"))))
        reject(payload.copy(notes = listOf(note.copy(chapterIndex = -1))))
        reject(payload.copy(notes = listOf(note.copy(chapterId = "other"))))
        reject(payload.copy(notes = listOf(note.copy(paragraphIndex = 2))))
        reject(payload.copy(notes = listOf(note.copy(characterOffset = 2))))
        reject(payload.copy(notes = listOf(note.copy(paragraphFingerprint = "stale"))))
        val end = payload.copy(notes = listOf(note.copy(characterOffset = 1, chapterId = null)))
        assertEquals(end, BackupCodec.decode(bytes(BackupEnvelope(payload = end)), null))
    }

    @Test
    fun optionalRecordsRoundTripAndMustReferenceLocalData() {
        val mark = ReaderMark("m", "b", chapterId = "c", paragraphIndex = 1, fingerprint = ReaderMark.fingerprint("乙"), color = "blue", createdAt = 1)
        val activity = ActivityEntry("a", "b", chapterIndex = 0, chapterId = "c", type = "open", at = 1)
        val preset = StylePreset("p", "阅读", ReaderSettings())
        val rule = TextRule("r", "一", "二", bookId = "b")
        val extended = payload.copy(
            marks = listOf(mark), presets = listOf(preset), textRules = listOf(rule), activities = listOf(activity),
            noteDrafts = mapOf("edit|n" to "草稿"), appearance = "white",
        )
        // 旧备份里的 white 仍可读；编码器给带外观的载荷补上版本号后，white 不再能写出。
        assertEquals(extended, BackupCodec.decode(bytes(BackupEnvelope(payload = extended)), null))
        assertThrows(IllegalStateException::class.java) { BackupCodec.encode(extended, null) }
        reject(extended.copy(marks = listOf(mark.copy(paragraphIndex = 2))))
        reject(extended.copy(activities = listOf(activity.copy(chapterId = "other"))))
        reject(extended.copy(presets = listOf(preset, preset)))
        reject(extended.copy(textRules = listOf(rule.copy(bookId = "missing"))))
        reject(extended.copy(textRules = listOf(rule.copy(needle = "(a+)+", isRegex = true))))
        reject(extended.copy(noteDrafts = mapOf("edit|n" to "x".repeat(2001))))
        reject(extended.copy(noteDrafts = mapOf("edit|other" to "草稿")))
        reject(extended.copy(noteDrafts = mapOf("new|other||0|0|0" to "草稿")))
    }

    @Test
    fun archivedEditionKeepsOriginalAnchorsWithoutAttachingThemToDifferentProse() {
        val switched = book.copy(archiveKey = "second", chapters = listOf(chapter.copy(id = "b@second-0")))
        val oldNote = note.copy(chapterId = "b-0", paragraphFingerprint = ReaderMark.fingerprint("乙"))
        val activity = ActivityEntry("a", "b", chapterIndex = 0, chapterId = "b-0", type = "open", at = 1)
        val mark = ReaderMark("m", "b", chapterId = "b-0", paragraphIndex = 1,
            fingerprint = ReaderMark.fingerprint("乙"), color = "mint", createdAt = 1)
        val bodies = mapOf("b@second-0" to listOf("丙", "丁"), "b-0" to listOf("甲", "乙"))
        val saved = BackupPayload(books = listOf(switched), chapters = mapOf("b" to bodies),
            notes = listOf(oldNote), activities = listOf(activity), marks = listOf(mark))
        assertEquals(saved, BackupCodec.decode(BackupCodec.encode(saved, null), null))
        reject(saved.copy(chapters = mapOf("b" to bodies.minus("b-0"))))
        reject(saved.copy(chapters = mapOf("b" to bodies.plus("alien-0" to listOf("x")))))
        reject(saved.copy(activities = listOf(activity.copy(chapterIndex = 1))))
        reject(saved.copy(notes = listOf(oldNote.copy(paragraphFingerprint = ReaderMark.fingerprint("丁")))))
        reject(saved.copy(books = listOf(switched.copy(archiveKey = null))))
    }

    @Test
    fun exportIncludesOnlyReferencedChaptersOfPreviousArchiveEditions() {
        val switched = book.copy(archiveKey = "edition2", chapters = listOf(chapter.copy(id = "b@edition2-0")))
        val stored = app.justread.domain.LibraryFile(books = listOf(switched),
            notes = listOf(note.copy(chapterId = "b-0")),
            activities = listOf(ActivityEntry("a", "b", chapterIndex = 1, chapterId = "b-1", type = "open", at = 1)))
        val saved = stored.localBackup { _, id -> if (id == "b@edition2-0") listOf("丙", "丁") else listOf("甲", "乙") }
        assertEquals(setOf("b-0", "b-1", "b@edition2-0"), saved.chapters.getValue("b").keys)
        assertEquals(saved, BackupCodec.decode(BackupCodec.encode(saved, null), null))
    }

    @Test
    fun enforcesCollectionAndParagraphLimits() {
        reject(payload.copy(books = List(1001) { book.copy(id = "book-$it") }, chapters = emptyMap(), notes = emptyList()))
        reject(payload.copy(books = listOf(book.copy(chapters = listOf(chapter.copy(paragraphCount = 200_001)))), chapters = emptyMap()))
        val split = payload.copy(chapters = mapOf("b" to mapOf("c" to listOf("甲", "𠀀"))))
        reject(split.copy(notes = listOf(note.copy(characterOffset = 1))))
    }

    @Test
    fun decryptsLegacyV1AndValidatesTheAuthenticatedPayloadVersion() {
        // Native v1 omitted both format defaults. The vectors encrypt {} and {"format":"future"}.
        fun legacy(ciphertext: String) = """{
            "encrypted":true,"kdf":"PBKDF2-HMAC-SHA256","iterations":210000,
            "salt":"AAAAAAAAAAAAAAAAAAAAAA==","iv":"AAAAAAAAAAAAAAAA","ciphertext":"$ciphertext"
        }""".encodeToByteArray()
        val v1 = legacy("VTwzOHXnFY5T/qMtw6Ye8P90")
        assertEquals(BackupPayload(), BackupCodec.decode(v1, "page".toCharArray()))
        val future = legacy("VWNUk0jrnOSF96O9EobYDVd9OkdqojD+eM+ITpWOnDHyyyU=")
        val failure = assertThrows(IllegalStateException::class.java) { BackupCodec.preview(future, "page".toCharArray()) }
        assertTrue(failure.message.orEmpty().contains("版本"))
        val wrong = assertThrows(IllegalStateException::class.java) { BackupCodec.preview(v1, "nope".toCharArray()) }
        assertTrue(wrong.message.orEmpty().contains("密码"))
    }

    @Test
    fun rejectsLargeInputBeforeParsingAndClearsInvalidPasswords() {
        val oversized = ByteArray(BackupCodec.MAX_FILE_BYTES + 1)
        val failure = assertThrows(IllegalStateException::class.java) { BackupCodec.preview(oversized, null) }
        assertTrue(failure.message.orEmpty().contains("过大"))
        for (password in listOf("a\u0000b".toCharArray(), CharArray(129) { 'x' })) {
            assertThrows(IllegalStateException::class.java) { BackupCodec.encode(payload, password) }
            assertTrue(password.all { it == '\u0000' })
        }
    }

    @Test
    fun encryptedMetadataIsCheckedAndPasswordsAreClearedOnAllPaths() {
        val secret = "page".toCharArray()
        val encrypted = BackupCodec.encode(payload, secret)
        assertTrue(secret.all { it == '\u0000' })
        val envelope = Json.decodeFromString(BackupEnvelope.serializer(), encrypted.decodeToString())
        for (invalid in listOf(
            envelope.copy(kdf = "other"), envelope.copy(iterations = 1), envelope.copy(salt = "YQ=="),
            envelope.copy(iv = "YQ=="), envelope.copy(ciphertext = "YQ=="), envelope.copy(payload = payload),
        )) {
            val password = "page".toCharArray()
            assertThrows(IllegalStateException::class.java) { BackupCodec.decode(bytes(invalid), password) }
            assertTrue(password.all { it == '\u0000' })
        }
        val password = "page".toCharArray()
        assertEquals(payload, BackupCodec.decode(encrypted, password))
        assertTrue(password.all { it == '\u0000' })
        val unused = "page".toCharArray()
        assertEquals(payload, BackupCodec.decode(bytes(BackupEnvelope(payload = payload)), unused))
        assertTrue(unused.all { it == '\u0000' })
        val broken = "page".toCharArray()
        assertThrows(IllegalStateException::class.java) { BackupCodec.decode(byteArrayOf(), broken) }
        assertTrue(broken.all { it == '\u0000' })
    }
}
