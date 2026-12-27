package app.justread.domain

import kotlinx.serialization.Serializable

@Serializable
data class ChapterMeta(
    val id: String,
    val title: String,
    val url: String? = null,
    val paragraphCount: Int = 0,
    val cached: Boolean = false,
    val vip: Boolean = false,
    val paid: Boolean = false,
    val volume: Boolean = false,
    /** Set when this chapter alone came from another source than its book. */
    val sourceId: String? = null,
    /** @put values from the detail/toc/content pages of a chapter-only source. */
    val sourceVariables: Map<String, String> = emptyMap(),
) {
    fun sourceOf(book: Book): String? = sourceId ?: book.sourceId

    val catalogLabel: String
        get() {
            val marks = buildList {
                if (volume) add("卷")
                if (vip && !paid) add("付费")
                if (paid) add("已购")
            }
            return if (marks.isEmpty()) title else "$title · ${marks.joinToString(" · ")}"
        }

    val locked: Boolean get() = vip && !paid
}

@Serializable
data class Book(
    val id: String,
    val title: String,
    val author: String,
    val description: String = "",
    val category: String = "文学",
    val coverStyle: Int = 0,
    val sourceLabel: String = "",
    val addedAt: Long = 0L,
    val isExcerpt: Boolean = false,
    val provenance: String = "",
    val sourceId: String? = null,
    val url: String? = null,
    val coverUrl: String? = null,
    val latestChapter: String = "",
    val wordCount: String = "",
    val updatedAt: String = "",
    val chapters: List<ChapterMeta> = emptyList(),
    val chapterIndex: Int = 0,
    val paragraphIndex: Int = 0,
    val lastOpenedAt: Long? = null,
    val finished: Boolean = false,
    val groupIds: List<String> = emptyList(),
    val inShelf: Boolean = true,
    val metadataOnly: Boolean = false,
    val tocCount: Int = 0,
    val characterOffset: Int = 0,
    val chapterFraction: Float? = null,
    val archiveKey: String? = null,
    val pinned: Boolean = false,
    val coverRevision: Long = 0L,
    // UTF-16 lengths including paragraph separators; absent on partial/network catalogs.
    val localChapterLengths: List<Int> = emptyList(),
    // Variables a source kept with @put, scoped to this book and source.
    val sourceVariables: Map<String, String> = emptyMap(),
    /** 用户给整本书的私人备注，不是书源简介，也不作为网络查询参数。 */
    val remark: String = "",
) {
    val remote: Boolean get() = sourceId != null || (archiveKey == null && !url.isNullOrBlank())
    val progressLabel: String
        get() {
            if (chapters.isEmpty()) return "尚无章节"
            val chapter = chapters.getOrNull(chapterIndex.coerceIn(0, chapters.lastIndex))
            val percent = if (finished) 100 else ((chapterIndex + (chapterFraction ?: 0f)) * 100 /
                (tocCount.takeIf { it > 0 } ?: chapters.size)).toInt().coerceIn(0, 100)
            return "${chapter?.title ?: "正文"} · $percent%"
        }
}

@Serializable
data class ShelfGroup(
    val id: String,
    val name: String,
    val createdAt: Long,
)

@Serializable
data class Note(
    val id: String,
    val bookId: String,
    val chapterIndex: Int,
    val paragraphIndex: Int,
    val quote: String,
    val body: String = "",
    val createdAt: Long,
    val characterOffset: Int = 0,
    val chapterId: String? = null,
    val sourceId: String? = null,
    val paragraphFingerprint: String? = null,
) {
    val isBookmark: Boolean get() = body.isBlank()
}

/** 保存排版和手选纸色；自动夜间纸色只影响显示，不覆盖手选值。 */
@Serializable
data class ReaderSettings(
    val theme: String = "paper",
    val flow: String = "paged",
    val fontSize: Float = 22f,
    val lineHeight: Float = 1.95f,
    val paragraphSpacing: Float = 22f,
    val brightness: Float = 100f,
    val serif: Boolean = true,
    val boldText: Boolean = false,
    val tocDescending: Boolean = false,
    val cleanText: Boolean = true,
    val wifiOnlyDownloads: Boolean = false,
    val margin: Float = 26f,
    val autoHideTools: Boolean = true,
    val autoNightPaper: Boolean = true,
    val volumePageTurn: Boolean = false,
    val reverseVolume: Boolean = false,
    val verticalPageTurn: Boolean = false,
    val keepScreenOn: Boolean = false,
    val instantPageTurn: Boolean = false,
    /** 空串沿用旧版左右热区。自定义时按行保存九个动作，中央始终可以唤起菜单。 */
    val tapZones: String = "",
    val quickTools: String = DEFAULT_QUICK_TOOLS,
) {
    /** 应用进入夜晚时可临时使用夜读纸色，不改写手选纸色。 */
    fun displayedPaper(appNight: Boolean): String = if (autoNightPaper && appNight) "dark" else theme

    fun clamped(): ReaderSettings = copy(
        theme = theme.takeIf { it in THEMES } ?: "paper",
        tapZones = tapZones.takeIf { it.validTapZones() }.orEmpty(),
        quickTools = quickTools.takeIf { it.validQuickTools() } ?: DEFAULT_QUICK_TOOLS,
        flow = if (flow == "scrolling") "scrolling" else "paged",
        fontSize = fontSize.takeIf(Float::isFinite)?.coerceIn(16f, 32f) ?: DEFAULT_FONT,
        lineHeight = lineHeight.takeIf(Float::isFinite)?.coerceIn(1.4f, 2.4f) ?: DEFAULT_LINE,
        paragraphSpacing = paragraphSpacing.takeIf(Float::isFinite)?.coerceIn(0f, 44f) ?: 22f,
        brightness = brightness.takeIf(Float::isFinite)?.coerceIn(65f, 100f) ?: 100f,
        margin = margin.takeIf(Float::isFinite)?.coerceIn(14f, 44f) ?: 26f,
    )

    companion object {
        val THEMES = setOf("paper", "white", "light", "dark", "sage", "mist")
        const val DEFAULT_FONT = 22f
        const val DEFAULT_LINE = 1.95f
    }
}

@Serializable
data class StylePreset(
    val id: String,
    val name: String,
    val settings: ReaderSettings,
)

@Serializable
data class BookSource(
    val url: String,
    val name: String,
    val group: String = "",
    val comment: String = "",
    val enabled: Boolean = true,
    val enabledExplore: Boolean = true,
    val customOrder: Int = 0,
    val searchUrl: String = "",
    val exploreUrl: String = "",
    val respondTimeMs: Long = 0,
    val rawJson: String,
)

@Serializable
data class ActivityEntry(
    val id: String,
    val bookId: String,
    val sourceId: String? = null,
    val chapterIndex: Int,
    val chapterId: String,
    val type: String,
    val at: Long,
    /** 只累计正文在前台的时间。null 是旧版足迹，不能误算成零时长。 */
    val durationMillis: Long? = null,
    /** 跨日续记的初始足迹，不要求它仍在最近 200 条记录中。 */
    val continuedFrom: String? = null,
)

/** 用户的本机书库。新库直接进入空书架，旧文件保留原书籍与阅读记录。 */
@Serializable
data class LibraryFile(
    val welcomeDone: Boolean = true,
    val shelfGrid: Boolean = true,
    val books: List<Book> = emptyList(),
    val groups: List<ShelfGroup> = emptyList(),
    val notes: List<Note> = emptyList(),
    val settings: ReaderSettings = ReaderSettings(),
    val presets: List<StylePreset> = emptyList(),
    val sources: List<BookSource> = emptyList(),
    val activities: List<ActivityEntry> = emptyList(),
    val textRules: List<TextRule> = emptyList(),
    val rssSources: List<RssSource> = emptyList(),
    val checkPlan: SourceCheckPlan = SourceCheckPlan(),
    val sourceListSort: String = "manual",
    val sourceListGroupByDomain: Boolean = false,
    val checkHistory: List<SourceCheckRecord> = emptyList(),
    val webDavEndpoint: String? = null,
    val webDavAutomatic: Boolean = false,
    val marks: List<ReaderMark> = emptyList(),
    val subscriptions: List<SubscriptionDef> = emptyList(),
    val appearance: String = "system",
    // 一次性外观迁移已完成。旧索引没有这个标记：首次打开时把旧固定偏好改为跟随系统，保存成功才记完成。
    // 标记随索引一起落盘，不进入备份；旧索引里的 lastDayAppearance 已无对应字段，读取时按未知键忽略。
    val appearanceMigrated: Boolean = false,
    val profileName: String = "书友",
    val shelfFilter: String = "all",
    val shelfSort: String = "recent",
    val searchHistory: List<String> = emptyList(),
    val noteDrafts: Map<String, String> = emptyMap(),
    // Set only in the on-disk index. An absent slot identifies a legacy, single-file library.
    val sourceSlot: Int? = null,
    val changeSource: ChangeSourceSettings = ChangeSourceSettings(),
    // 仅保存已在本机出现过的旧版归档目录，以便恢复另一版本后仍能切回原文。
    val archiveEditions: Map<String, List<Book>> = emptyMap(),
    val shelfColumns: Int = 0,
    // 本机选择的媒体只保存文档标识摘要与上次位置，不持久化文档权限，不进入文字书备份。
    val mediaPositions: List<MediaPosition> = emptyList(),
) {
    /** 明确选择三项外观之一，不改写保存在 settings.theme 中的手选纸色。 */
    internal fun withAppearance(mode: String): LibraryFile {
        require(mode in APPEARANCES) { "外观选项无效。" }
        // 选择与迁移标记在同一次写入里落盘：漏记标记会让下次启动把明确选择当成旧偏好迁回跟随系统。
        return copy(appearance = mode, appearanceMigrated = true)
    }

    /**
     * 一次性迁移：标记缺失且仍是旧固定偏好时改为跟随系统并记完成，返回需要写盘的书库。
     * 其余情况返回 null，调用方不写盘：已迁移的明确选择保持原样；未知取值视为无效旧数据，不覆盖、不记标。
     */
    internal fun withMigratedAppearance(): LibraryFile? = when {
        appearanceMigrated || appearance !in LEGACY_APPEARANCES -> null
        else -> copy(appearance = "system", appearanceMigrated = true)
    }

    internal fun withProfileName(input: String): LibraryFile {
        val name = input.trim()
        require(name.codePointCount(0, name.length) in 1..20 && name.none(Char::isISOControl)) { "请填写 1 至 20 个字符的昵称。" }
        return copy(profileName = name)
    }

    companion object {
        /** 设置里可选的外观：跟随系统、白天、夜晚。 */
        val APPEARANCES = setOf("system", "light", "dark")
        /** 旧版的固定外观：暖白、纯白、强制夜晚。 */
        private val LEGACY_APPEARANCES = setOf("light", "white", "dark")
    }
}

@Serializable
data class SubscriptionDef(
    val id: Long,
    val name: String,
    val url: String,
    val type: Int,
    val customOrder: Int = 0,
    // RuleSub metadata only. As in Read Pilot, importing a definition never schedules a request.
    val autoUpdate: Boolean = false,
    val update: Long = 0L,
)

@Serializable
data class ReaderMark(
    val id: String,
    val bookId: String,
    val sourceId: String? = null,
    val chapterId: String,
    val paragraphIndex: Int,
    val fingerprint: String,
    val color: String,
    val note: String = "",
    val createdAt: Long,
    val selectedText: String? = null,
) {
    /** Paragraph marks predate range marks. Both bind to the unmodified source. */
    fun offset(raw: String, displayed: String = raw): Int? {
        if (displayed.isBlank() || fingerprint(raw) != fingerprint) return null
        val quote = selectedText ?: return 0
        if (displayed != raw && displayed != raw.trim()) return null
        if (!validSelection(quote) || !hasUniqueOccurrence(raw, quote)) return null
        return displayed.indexOf(quote).takeIf { it >= 0 }
    }

    companion object {
        const val MAX_PER_BOOK = 100
        const val MAX_CHARACTERS = 240
        fun validNote(value: String) = '\u0000' !in value && value.codePointCount(0, value.length) <= MAX_CHARACTERS
        fun validSelection(value: String) = value.isNotBlank() && validNote(value) &&
            !value.first().isLowSurrogate() && !value.last().isHighSurrogate()

        fun hasUniqueOccurrence(raw: String, quote: String): Boolean {
            val start = raw.indexOf(quote)
            return start >= 0 && raw.indexOf(quote, start + 1) < 0
        }

        fun fingerprint(value: String): String {
            var hash = 0
            for (unit in value) hash = hash * 31 + unit.code
            return "${value.length.toString(36)}-${hash.toUInt().toString(16)}"
        }
    }
}

@Serializable
data class TextRule(
    val id: String,
    val needle: String,
    val replacement: String = "",
    val enabled: Boolean = true,
    val name: String = "",
    val scope: String = "",
    val scopeExclude: String = "",
    val scopeTitle: Boolean = false,
    val scopeContent: Boolean = true,
    val isRegex: Boolean = false,
    val firstOnly: Boolean = false,
    val legadoScope: Boolean = false,
    val bookId: String? = null,
    val group: String = "",
)

@Serializable
data class RssSource(
    val url: String,
    val name: String,
    val group: String = "",
    val comment: String = "",
    val sortUrl: String = "",
    val ruleArticles: String = "",
    val ruleTitle: String = "",
    val rulePubDate: String = "",
    val ruleDescription: String = "",
    val ruleLink: String = "",
    val ruleNextPage: String = "",
    val ruleContent: String = "",
    val customOrder: Int = 0,
)

@Serializable
data class SourceCheckPlan(
    val enabled: Boolean = false,
    val intervalHours: Int = 0,
    val retryTransient: Boolean = false,
    val keyword: String = "的",
    val lastRunAt: Long = 0,
)

@Serializable
data class SourceCheckRecord(
    val id: String,
    val sourceUrl: String,
    val sourceName: String,
    val at: Long,
    val status: String,
    val stage: String,
    val summary: String,
    val elapsedMs: Long,
    val retries: Int = 0,
)

data class ReaderPalette(
    val label: String,
    val background: Long,
    val ink: Long,
    val muted: Long,
    val dark: Boolean,
)

fun paletteOf(theme: String): ReaderPalette = when (theme) {
    "white" -> ReaderPalette("纯白", 0xFFFFFFFF, 0xFF242621, 0xFF62645B, false)
    "light" -> ReaderPalette("米白", 0xFFFDFCF8, 0xFF30312D, 0xFF72736B, false)
    "dark" -> ReaderPalette("夜间", 0xFF20211F, 0xFFD5D6CD, 0xFFA8AAA0, true)
    "sage" -> ReaderPalette("青苔", 0xFFE7ECE3, 0xFF343B32, 0xFF65705F, false)
    "mist" -> ReaderPalette("晨雾", 0xFFEDF2F5, 0xFF29313A, 0xFF5E6873, false)
    else -> ReaderPalette("暖纸", 0xFFF6EED9, 0xFF30312D, 0xFF68695F, false)
}
