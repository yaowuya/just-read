package app.justread.data

import app.justread.domain.Book
import app.justread.domain.ChapterMeta
import app.justread.domain.LibraryFile
import app.justread.domain.ReaderMark
import app.justread.text.TextRules

private const val MAX_BOOKS = 1_000
private const val MAX_CHAPTERS_PER_BOOK = 10_000
private const val MAX_PARAGRAPHS = 200_000
private const val MAX_NOTES = 10_000
private val markColors = setOf("amber", "mint", "blue")

private inline fun <T> List<T>.indexById(kind: String, limit: Int, id: (T) -> String): Map<String, T> {
    check(size <= limit) { "备份${kind}过多。" }
    val result = HashMap<String, T>(size)
    for (item in this) {
        val key = id(item)
        check(key.length <= 512 && key.isNotBlank() && key.none(Char::isISOControl) && result.put(key, item) == null) {
            "备份${kind}标识无效或重复。"
        }
    }
    return result
}

/** Validate both the preview and the data that will actually be restored. */
internal fun BackupPayload.validate() {
    check(format == BackupCodec.FORMAT) { "无法识别的备份内容版本。" }
    val byId = books.indexById("书籍", MAX_BOOKS) { it.id }
    val groupIds = groups.indexById("分组", 32) { it.id }.keys
    check(groups.all { it.name.isNotBlank() && it.name.length <= 24 }) { "备份分组名称无效。" }
    check(chapters.keys.all { it in byId }) { "备份正文引用了不存在的书籍。" }

    val catalogs = validateBooks(groupIds)
    val noteIds = validateNotes(byId, catalogs)
    validateDrafts(byId.keys, noteIds)
    validateMarks(byId, catalogs)
    validateActivities(byId, catalogs)
    validateTextRules(byId.keys)
    presets.indexById("阅读预设", 10) { it.id }
    check(presets.all { it.name.isNotBlank() && it.name.length <= 24 }) { "备份阅读预设名称无效。" }
    // 外观语义版本号缺失表示旧备份：light / white / dark 都是旧固定偏好，放行校验，由恢复归一为跟随系统。
    // 带当前版本号的备份里外观是用户的明确选择，只接受当前三项；未知版本号无法判断语义，直接拒绝。
    val version = appearanceVersion
    check(version == null || version == BackupCodec.APPEARANCE_VERSION) {
        "备份外观版本 $version 不受支持，请升级应用或重新导出备份。"
    }
    check(if (version == null) appearance == null || appearance in LibraryFile.APPEARANCES + "white" else appearance in LibraryFile.APPEARANCES) {
        "备份外观设置无效，只支持跟随系统、白天或夜晚。"
    }
}

private fun BackupPayload.validateBooks(groupIds: Set<String>): Map<String, Map<String, ChapterMeta>> {
    var paragraphs = 0
    return books.associate { book ->
        check(!book.remote && book.coverUrl == null && book.title.isNotBlank()) { "备份只能包含本地书籍。" }
        check(validBookRemark(book.remark)) { "备份中的书籍备注无效。" }
        check(book.groupIds.size <= groupIds.size && book.groupIds.all { it in groupIds } &&
            book.groupIds.toSet().size == book.groupIds.size) { "备份书籍分组引用无效。" }
        val catalog = book.chapters.indexById("章节", MAX_CHAPTERS_PER_BOOK) { it.id }.toMutableMap()
        val bodies = chapters[book.id].orEmpty()
        // An annotation can still belong to another local edition. Keep its original
        // chapter ID and validate its own text, never the current edition at the same index.
        for ((id, body) in bodies) {
            if (id in catalog) continue
            check(book.archiveKey != null && body.isNotEmpty() && catalog.size < MAX_CHAPTERS_PER_BOOK &&
                id.length <= 512 && book.archiveChapterIndex(id) != null &&
                id.substringBeforeLast('-') != book.chapters.firstOrNull()?.id?.substringBeforeLast('-')) {
                "备份正文引用了不存在的章节。"
            }
            catalog[id] = ChapterMeta(id, "归档原文", paragraphCount = body.size)
        }
        for (chapter in catalog.values) {
            val body = bodies[chapter.id].orEmpty()
            // Local archive editions may contain chapter URLs and only a partial table of contents.
            check(book.archiveKey != null || book.metadataOnly || chapter.url == null) { "本地备份包含网络章节。" }
            check(chapter.paragraphCount >= 0 && (body.isEmpty() || chapter.paragraphCount == 0 ||
                chapter.paragraphCount == body.size)) { "备份章节段落数量无效。" }
            val count = maxOf(body.size, chapter.paragraphCount)
            check(count <= MAX_PARAGRAPHS - paragraphs) { "备份正文段落过多。" }
            paragraphs += count
            check(body.none { it.isEmpty() || '\u001e' in it }) { "备份正文段落无效。" }
        }
        check(book.tocCount >= 0 && (book.chapterFraction == null || book.chapterFraction in 0f..1f)) {
            "备份阅读进度无效。"
        }
        if (catalog.isEmpty()) {
            check(book.chapterIndex == 0 && book.paragraphIndex == 0 && book.characterOffset == 0) { "备份阅读位置无效。" }
        } else {
            val chapter = book.chapters.getOrNull(book.chapterIndex) ?: error("备份阅读章节无效。")
            anchor(book, chapter, book.paragraphIndex, book.characterOffset)
        }
        book.id to catalog
    }
}

private fun Book.archiveChapterIndex(chapterId: String): Int? {
    val edition = chapterId.substringBeforeLast('-', "")
    if (edition != id && (!edition.startsWith("$id@") || !edition.substringAfterLast('@').matches(Regex("[a-zA-Z0-9_-]+")))) return null
    val index = chapterId.substringAfterLast('-').toIntOrNull() ?: return null
    return index.takeIf { it in 0 until MAX_CHAPTERS_PER_BOOK && chapterId == "$edition-$it" }
}

private fun Book.boundChapter(index: Int, id: String?, catalog: Map<String, ChapterMeta>): ChapterMeta? {
    val current = chapters.getOrNull(index)
    if (id == null || current?.id == id) return current
    if (archiveKey == null || archiveChapterIndex(id) != index) return null
    return catalog[id]
}

private fun BackupPayload.validateNotes(byId: Map<String, Book>, catalogs: Map<String, Map<String, ChapterMeta>>): Set<String> {
    val noteIds = notes.indexById("笔记", MAX_NOTES) { it.id }.keys
    val fingerprints = mutableMapOf<String, String>()
    for (note in notes) {
        val book = byId[note.bookId] ?: error("备份笔记引用了不存在的书籍。")
        val chapter = book.boundChapter(note.chapterIndex, note.chapterId, catalogs.getValue(book.id))
            ?: error("备份笔记章节无效。")
        check(note.sourceId == chapter.sourceOf(book)) { "备份笔记章节不匹配。" }
        val raw = anchor(book, chapter, note.paragraphIndex, note.characterOffset)
        if (raw != null && note.paragraphFingerprint != null) {
            check(note.paragraphFingerprint == fingerprints.getOrPut(raw) { ReaderMark.fingerprint(raw) }) {
                "备份笔记与原文不匹配。"
            }
        }
    }
    return noteIds
}

private fun BackupPayload.validateDrafts(bookIds: Set<String>, noteIds: Set<String>) {
    check(noteDrafts.size <= 64) { "备份笔记草稿过多。" }
    for ((key, body) in noteDrafts) {
        check(key.isNotBlank() && key.length <= 240 && body.length <= 2000) { "备份笔记草稿无效。" }
        // An edit draft must never attach to an unrelated note already on this device.
        when {
            key.startsWith("edit|") || key.startsWith("edit:") -> check(key.drop(5) in noteIds) { "备份草稿引用了不存在的笔记。" }
            key.startsWith("new|") -> check(key.drop(4).substringBefore('|') in bookIds) { "备份草稿引用了不存在的书籍。" }
        }
    }
}

private fun BackupPayload.validateMarks(byId: Map<String, Book>, catalogs: Map<String, Map<String, ChapterMeta>>) {
    marks.indexById("标注", books.size * ReaderMark.MAX_PER_BOOK) { it.id }
    val marksPerBook = mutableMapOf<String, Int>()
    val ranges = mutableMapOf<Triple<String, String, Int>, MutableList<IntRange>>()
    for (mark in marks) {
        val book = byId[mark.bookId] ?: error("备份标注引用了不存在的书籍。")
        val chapter = catalogs[book.id]?.get(mark.chapterId) ?: error("备份标注章节无效。")
        val count = (marksPerBook[book.id] ?: 0) + 1
        check(count <= ReaderMark.MAX_PER_BOOK && mark.sourceId == chapter.sourceOf(book) && mark.fingerprint.isNotBlank() &&
            mark.color in markColors && ReaderMark.validNote(mark.note)) { "备份标注无效。" }
        marksPerBook[book.id] = count
        val raw = anchor(book, chapter, mark.paragraphIndex, 0)
        // Legacy paragraph marks may use a display fingerprint or lack a body. They stay inert on mismatch.
        val quote = mark.selectedText ?: continue
        val start = raw?.let { mark.offset(it) } ?: error("备份标注选区与原文不匹配。")
        val range = start until start + quote.length
        val prior = ranges.getOrPut(Triple(book.id, chapter.id, mark.paragraphIndex)) { mutableListOf() }
        check(prior.none { it.first <= range.last && range.first <= it.last }) { "备份标注选区重叠。" }
        prior += range
    }
}

private fun BackupPayload.validateActivities(byId: Map<String, Book>, catalogs: Map<String, Map<String, ChapterMeta>>) {
    activities.indexById("阅读记录", 200) { it.id }
    for (entry in activities) {
        check(entry.durationMillis == null || entry.durationMillis in 0..MAX_READING_DAY_MS) { "备份中的阅读时长无效。" }
        check(entry.continuedFrom == null || (entry.continuedFrom.length in 1..512 && entry.continuedFrom != entry.id)) {
            "备份中的跨日足迹无效。"
        }
        val book = byId[entry.bookId] ?: error("备份阅读记录引用了不存在的书籍。")
        val chapter = book.boundChapter(entry.chapterIndex, entry.chapterId, catalogs.getValue(book.id))
        // 旧足迹按整书来源记载，实测足迹则必须与当章来源严格绑定。
        check(chapter != null && (entry.sourceId == chapter.sourceOf(book) ||
            (entry.durationMillis == null && entry.sourceId == book.sourceId))) {
            "备份阅读记录章节无效。"
        }
    }
}

private fun BackupPayload.validateTextRules(bookIds: Set<String>) {
    textRules.indexById("替换规则", TextRules.MAX_GLOBAL + books.size * TextRules.MAX_PER_BOOK) { it.id }
    textRules.groupingBy { it.bookId }.eachCount().forEach { (id, count) ->
        check(id == null || id in bookIds) { "备份替换规则引用了不存在的书籍。" }
        val limit = if (id == null) TextRules.MAX_GLOBAL else TextRules.MAX_PER_BOOK
        check(count <= limit) { "备份替换规则过多。" }
    }
    textRules.forEach(TextRules::validate)
}

private fun BackupPayload.anchor(book: Book, chapter: ChapterMeta, paragraph: Int, offset: Int): String? {
    val body = chapters[book.id]?.get(chapter.id).orEmpty()
    // Old v1 files may omit bodies, and a catalog-only chapter has a single origin (0, 0).
    val count = maxOf(body.size, chapter.paragraphCount)
    check(paragraph in 0 until count.coerceAtLeast(1) && offset >= 0 && (count > 0 || offset == 0)) {
        "备份段落位置无效。"
    }
    val raw = body.getOrNull(paragraph) ?: return null
    check(offset <= raw.length && !(offset in 1 until raw.length && raw[offset - 1].isHighSurrogate() && raw[offset].isLowSurrogate())) {
        "备份段落内的字符位置无效。"
    }
    return raw
}
