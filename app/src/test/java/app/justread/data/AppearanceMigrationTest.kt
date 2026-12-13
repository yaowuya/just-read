package app.justread.data

import app.justread.domain.Book
import app.justread.domain.ChapterMeta
import app.justread.domain.LibraryFile
import app.justread.domain.Note
import app.justread.domain.ReaderSettings
import app.justread.domain.StylePreset
import app.justread.domain.TextRule
import app.justread.text.TextRules
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AppearanceMigrationTest {
    @get:Rule val directory = TemporaryFolder()

    private fun index(root: File) = File(root, "library.json")

    // 旧版写下的索引：带 lastDayAppearance，appearance 是旧固定值，没有迁移标记。
    private fun legacyIndex(appearance: String) = """
        {"appearance":"$appearance","lastDayAppearance":"white","profileName":"小茶",
         "settings":{"theme":"sage"},
         "books":[{"id":"b","title":"书名","author":"作者","chapterIndex":1,"paragraphIndex":2,"characterOffset":3,
                   "chapters":[{"id":"c0","title":"一"},{"id":"c1","title":"二"}]}],
         "notes":[{"id":"n","bookId":"b","chapterIndex":1,"paragraphIndex":2,"quote":"引文","createdAt":5}]}
    """.trimIndent()

    private fun savedBook() = Book("b", "书名", "作者", chapterIndex = 1, paragraphIndex = 2, characterOffset = 3,
        chapters = listOf(ChapterMeta("c0", "一"), ChapterMeta("c1", "二")))

    private fun bytes(payload: BackupPayload) =
        Json.encodeToString(BackupEnvelope.serializer(), BackupEnvelope(payload = payload)).encodeToByteArray()

    // 备份原文：没有 appearanceVersion 的是旧备份，带版本号的是新备份。只带外观与纸色，其余字段取默认值。
    private fun backup(appearance: String? = null, version: Int? = null, theme: String = "white"): ByteArray = buildString {
        append("""{"payload":{""")
        if (appearance != null) append(""""appearance":"$appearance",""")
        if (version != null) append(""""appearanceVersion":$version,""")
        append(""""settings":{"theme":"$theme"}}}""")
    }.encodeToByteArray()

    @Test fun legacyFixedAppearancesBecomeSystemOnceWithoutTouchingOtherData() {
        for (legacy in listOf("light", "white", "dark")) {
            val root = directory.newFolder(legacy)
            index(root).writeText(legacyIndex(legacy))
            val file = LibraryStore(root).openWithMigratedAppearance()
            assertEquals("system", file.appearance)
            assertTrue(file.appearanceMigrated)
            // 纸色、昵称、书籍、进度和笔记都不随迁移改变。
            assertEquals(ReaderSettings(theme = "sage"), file.settings)
            assertEquals("小茶", file.profileName)
            assertEquals(savedBook(), file.books.single())
            assertEquals(Note("n", "b", 1, 2, "引文", createdAt = 5), file.notes.single())
            // 迁移必须写回索引，而不只是返回内存中的新值。
            val persisted = LibraryStore(root).open()
            assertEquals("system", persisted.appearance)
            assertTrue(persisted.appearanceMigrated)
            // 标记已落盘：再次打开得到同一份书库，不会重复迁移。
            assertEquals(file, LibraryStore(root).openWithMigratedAppearance())
        }
    }

    @Test fun explicitChoicesAfterMigrationAreNeverMigratedAgain() {
        for (choice in listOf("light", "dark")) {
            val root = directory.newFolder("explicit-$choice")
            LibraryStore(root).write(LibraryFile(appearance = choice, appearanceMigrated = true))
            val before = index(root).readText()
            val file = LibraryStore(root).openWithMigratedAppearance()
            assertEquals(choice, file.appearance)
            assertEquals(before, index(root).readText())
        }
        // 迁移完成后在设置里明确选择白天，重新打开仍是白天。
        val root = directory.newFolder("chosen")
        index(root).writeText(legacyIndex("white"))
        val migrated = LibraryStore(root).openWithMigratedAppearance()
        LibraryStore(root).write(migrated.withAppearance("light"))
        assertEquals("light", LibraryStore(root).openWithMigratedAppearance().appearance)
    }

    @Test fun failedOrInvalidMigrationKeepsOriginalDataAndMarker() {
        val root = directory.newFolder("failed")
        val original = LibraryFile(appearance = "white", settings = ReaderSettings(theme = "sage"))
        LibraryStore(root).write(original)
        val before = index(root).readText()
        // 索引的临时写入路径被占用，迁移保存失败。
        assertTrue(File(root, "library.json.pending").mkdir())
        val file = LibraryStore(root).openWithMigratedAppearance()
        assertEquals(original, file)
        assertFalse(file.appearanceMigrated)
        assertEquals(before, index(root).readText())

        // 无效旧数据：损坏的索引照旧报错且不被覆盖；未知外观原样保留、不记标。
        val damaged = directory.newFolder("damaged")
        index(damaged).writeText("{broken")
        assertTrue(runCatching { LibraryStore(damaged).openWithMigratedAppearance() }.isFailure)
        assertEquals("{broken", index(damaged).readText())
        val unknown = directory.newFolder("unknown")
        LibraryStore(unknown).write(LibraryFile(appearance = "sepia"))
        val untouched = index(unknown).readText()
        assertEquals("sepia", LibraryStore(unknown).openWithMigratedAppearance().appearance)
        assertEquals(untouched, index(unknown).readText())
    }

    @Test fun selectingAppearanceChangesOnlyAppearanceAndRejectsOtherValues() {
        val saved = LibraryFile(appearance = "system", settings = ReaderSettings(theme = "sage"))
        for (mode in listOf("dark", "light", "system")) {
            val next = saved.withAppearance(mode)
            assertEquals(mode, next.appearance)
            assertEquals("sage", next.settings.theme)
            assertTrue(next.appearanceMigrated)
        }
        for (invalid in listOf("white", "sepia", "")) {
            assertThrows(IllegalArgumentException::class.java) { saved.withAppearance(invalid) }
        }
        assertFalse(saved.appearanceMigrated)
    }

    @Test fun restoredBackupKeepsNewAppearancesNormalizesLegacyWhiteAndRejectsOthers() {
        // 本机是已迁移的明确选择（夜晚）：备份带外观时以备份为准，不带时保留本机。
        val current = LibraryFile(appearance = "dark", appearanceMigrated = true, settings = ReaderSettings(theme = "sage"))
        for (mode in listOf("system", "light", "dark")) {
            val restored = current.withRestoredSettings(BackupPayload(appearance = mode, appearanceVersion = BackupCodec.APPEARANCE_VERSION, settings = ReaderSettings(theme = "white")), true, emptySet())
            assertEquals(mode, restored.appearance)
            assertTrue(restored.appearanceMigrated)
            assertEquals("white", restored.settings.theme)
        }
        // 旧备份（没有版本号）里的 white 归一为跟随系统。
        val legacy = current.withRestoredSettings(BackupPayload(appearance = "white"), true, emptySet())
        assertEquals("system", legacy.appearance)
        assertTrue(legacy.appearanceMigrated)
        assertEquals("sage", legacy.settings.theme)
        // 不带设置的恢复保留本机的明确选择，同样记完成。
        val kept = current.withRestoredSettings(BackupPayload(appearance = "light", appearanceVersion = BackupCodec.APPEARANCE_VERSION), false, emptySet())
        assertEquals("dark", kept.appearance)
        assertTrue(kept.appearanceMigrated)
        val failure = assertThrows(IllegalStateException::class.java) { BackupCodec.decode(bytes(BackupPayload(appearance = "sepia")), null) }
        assertTrue(failure.message.orEmpty().contains("外观"))
    }

    @Test fun exportedBackupCarriesNewAppearanceWithoutMigrationMarker() {
        val file = LibraryFile(appearance = "dark", appearanceMigrated = true)
        val exported = BackupCodec.encode(file.localBackup { _, _ -> emptyList() }, null)
        assertFalse(exported.decodeToString().contains("appearanceMigrated"))
        assertTrue(exported.decodeToString().contains("\"appearanceVersion\":${BackupCodec.APPEARANCE_VERSION}"))
        assertEquals("dark", BackupCodec.decode(exported, null).appearance)
        // 尚未迁移的旧索引（启动迁移写盘失败时会继续使用它）导出时也只带新值：light / dark 不是明确选择，
        // 按一次性规则写跟随系统，否则版本号会把旧固定偏好固定成「明确选择」。
        for (legacy in listOf("light", "dark", "white")) {
            assertEquals("system", LibraryFile(appearance = legacy).localBackup { _, _ -> emptyList() }.appearance)
        }
    }

    @Test fun encoderStampsTheCurrentAppearanceVersionOnEveryExportedBackup() {
        // 不经 localBackup 手搓的载荷也要带版本号，否则写出的文件与旧备份无法区分，恢复时外观会被归一为跟随系统。
        for (mode in listOf("system", "light", "dark")) {
            val exported = BackupCodec.encode(BackupPayload(appearance = mode), null)
            assertTrue(exported.decodeToString().contains("\"appearanceVersion\":${BackupCodec.APPEARANCE_VERSION}"))
            assertEquals(BackupPayload(appearance = mode, appearanceVersion = BackupCodec.APPEARANCE_VERSION), BackupCodec.decode(exported, null))
        }
        // 加密路径同样写入版本号。
        val encrypted = BackupCodec.encode(BackupPayload(appearance = "light"), "page".toCharArray())
        assertEquals(BackupCodec.APPEARANCE_VERSION, BackupCodec.decode(encrypted, "page".toCharArray()).appearanceVersion)
        // 不带外观的载荷保持「未带外观」，不写版本号。
        assertNull(BackupCodec.decode(BackupCodec.encode(BackupPayload(), null), null).appearanceVersion)
        // 补上版本号后 white 不再是合法的新备份取值；旧备份里的 white 仍可读。
        assertThrows(IllegalStateException::class.java) { BackupCodec.encode(BackupPayload(appearance = "white"), null) }
        assertEquals("white", BackupCodec.decode(backup("white"), null).appearance)
    }

    @Test fun restoreWithoutBackupAppearanceKeepsExplicitChoiceAndMigratesUnmigratedValues() {
        // 备份不带外观（如 Read Pilot 备份）时保留本机外观：本机已迁移的是明确选择，原样保留。
        // 尚未迁移的旧固定偏好（启动迁移写盘失败时会继续使用旧索引）按一次性规则改为跟随系统，
        // 否则记完成之后启动迁移不再修正它；white 和未知取值同样归一，索引里不留新选项之外的取值。
        for ((local, migrated, expected) in listOf(
            Triple("dark", true, "dark"), Triple("light", true, "light"), Triple("system", false, "system"),
            Triple("light", false, "system"), Triple("dark", false, "system"), Triple("white", false, "system"), Triple("sepia", false, "system"),
        )) {
            val current = LibraryFile(appearance = local, appearanceMigrated = migrated, settings = ReaderSettings(theme = "sage"))
            val kept = current.withRestoredSettings(BackupPayload(settings = ReaderSettings(theme = "mist")), true, emptySet())
            assertEquals(expected, kept.appearance)
            assertTrue(kept.appearanceMigrated)
            assertEquals("mist", kept.settings.theme)
            // 不带设置的恢复只记完成，不套用备份里的设置。
            val withoutSettings = current.withRestoredSettings(BackupPayload(appearance = "light", settings = ReaderSettings(theme = "mist")), false, emptySet())
            assertEquals(expected, withoutSettings.appearance)
            assertTrue(withoutSettings.appearanceMigrated)
            assertEquals("sage", withoutSettings.settings.theme)
        }
    }

    @Test fun legacyBackupAppearancesRestoreAsSystemAndLeaveOtherDataAlone() {
        val current = LibraryFile(appearance = "dark", settings = ReaderSettings(theme = "sage"), profileName = "小茶",
            books = listOf(savedBook()), notes = listOf(Note("n", "b", 1, 2, "引文", createdAt = 5)))
        // 旧备份不带外观版本号：light / white / dark 都是旧固定偏好，恢复后一律跟随系统；system 本来就是跟随系统。
        for (legacy in listOf("light", "white", "dark", "system")) {
            val restored = current.withRestoredSettings(BackupCodec.decode(backup(legacy), null), true, emptySet())
            assertEquals("system", restored.appearance)
            // 备份里的纸色照常套用；昵称、书籍和笔记不随外观改变，迁移标记记为完成。
            assertEquals(current.copy(appearance = "system", appearanceMigrated = true, settings = ReaderSettings(theme = "white")), restored)
        }
    }

    @Test fun newBackupAppearancesAreKeptAsChosen() {
        val current = LibraryFile(appearance = "dark", settings = ReaderSettings(theme = "sage"))
        // 新备份带当前外观版本号：外观是用户的明确选择，原样保留。
        for (mode in listOf("light", "dark", "system")) {
            val restored = current.withRestoredSettings(BackupCodec.decode(backup(mode, BackupCodec.APPEARANCE_VERSION), null), true, emptySet())
            assertEquals(mode, restored.appearance)
            assertTrue(restored.appearanceMigrated)
            assertEquals("white", restored.settings.theme)
        }
    }

    @Test fun rejectsUnknownAppearanceVersionAndLegacyValuesInNewBackups() {
        // 未知版本号不能猜语义，错误信息要告诉用户怎么改。
        for (version in listOf(0, BackupCodec.APPEARANCE_VERSION + 1)) {
            val failure = assertThrows(IllegalStateException::class.java) { BackupCodec.decode(backup("light", version), null) }
            assertTrue(failure.message.orEmpty().contains(Regex("外观版本.*(升级|重新导出)")))
        }
        // 新备份里的 white 不是当前选项，外观缺失也不接受。
        for (invalid in listOf(backup("white", BackupCodec.APPEARANCE_VERSION), backup(version = BackupCodec.APPEARANCE_VERSION))) {
            val failure = assertThrows(IllegalStateException::class.java) { BackupCodec.decode(invalid, null) }
            assertTrue(failure.message.orEmpty().contains("外观"))
        }
        // 恢复逻辑自身也不把未知版本号当成明确选择（生产路径里 validate() 已先拒绝，这里钉住纯函数的行为）。
        val untrusted = LibraryFile(appearance = "dark", appearanceMigrated = true)
            .withRestoredSettings(BackupPayload(appearance = "light", appearanceVersion = BackupCodec.APPEARANCE_VERSION + 1), true, emptySet())
        assertEquals("system", untrusted.appearance)
    }

    @Test fun restoredRulesMergeOnlyForAcceptedBooksAndStayWithinLimits() {
        fun rule(id: String, bookId: String? = null) = TextRule(id = id, needle = id, bookId = bookId)
        val local = listOf(rule("g0"), rule("g1"), rule("b1-local", "b1"), rule("b2-local", "b2"))
        val incoming = listOf(rule("g1"), rule("g2"), rule("b1-new", "b1"), rule("b2-new", "b2"))
        // 同 ID 以本机为准；备份里只接受全局规则和本次恢复的书籍（b1）的规则，本机原有规则全部保留。
        val merged = LibraryFile(textRules = local)
            .withRestoredSettings(BackupPayload(textRules = incoming), true, setOf("b1")).textRules
        assertEquals(listOf(rule("g0"), rule("g1"), rule("g2"), rule("b1-local", "b1"), rule("b1-new", "b1"), rule("b2-local", "b2")), merged)

        val overflow = (1..12).map { rule("g$it") } + (1..12).map { rule("b1-$it", "b1") }
        val capped = LibraryFile().withRestoredSettings(BackupPayload(textRules = overflow), true, setOf("b1")).textRules
        assertEquals((1..TextRules.MAX_GLOBAL).map { rule("g$it") } + (1..TextRules.MAX_PER_BOOK).map { rule("b1-$it", "b1") }, capped)
    }

    @Test fun restoredPresetsKeepLocalOnesFirstAndDropNameOrIdDuplicatesBeyondTen() {
        fun preset(id: String, name: String) = StylePreset(id, name, ReaderSettings())
        val local = listOf(preset("p1", "阅读"), preset("p2", "夜间"))
        val incoming = listOf(preset("p3", "阅读"), preset("p1", "大字"), preset("p4", "护眼"))
        // 与本机同名（忽略大小写）或同 ID 的备份预设以本机为准。
        val merged = LibraryFile(presets = local).withRestoredSettings(BackupPayload(presets = incoming), true, emptySet()).presets
        assertEquals(listOf(preset("p1", "阅读"), preset("p2", "夜间"), preset("p4", "护眼")), merged)

        val many = (1..12).map { preset("q$it", "预设$it") }
        val capped = LibraryFile(presets = local).withRestoredSettings(BackupPayload(presets = many), true, emptySet()).presets
        assertEquals(local + many.take(8), capped)
    }
}
