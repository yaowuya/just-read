package app.justread.data

import app.justread.domain.Book
import app.justread.domain.LibraryFile
import app.justread.text.TextRules
import java.security.MessageDigest

// 旧版只有一个书目支持离线跨版本合并。只带校验值，不再打包任何目录和正文。
private val editionDigests = setOf(
    "0770d2f0dba545327d6546e75ef120e9ab2f77277f5c007c56296a3e5be04cc5",
    "b6446dc69972b57b0d137de58c461f91e3fb7d505cf5951dd4ccb1ff2d6e31b5",
)
private val chapterDigests = mapOf(
    "dushu_honglou-0" to "602f3c9e690e3c0aeae4abd188b9ee156c0c3eced7051de83515eea9c4fdd566",
    "dushu_honglou-1" to "64d86d7224afedb2883417182902116a42ea79e5890c6196374296bcbd80e660",
    "dushu_honglou@etwxw_verified-0" to "96954d8003c2d16caade2c767c32f2a68376460f2edcbe7116d2e0dad84bfdf5",
    "dushu_honglou@etwxw_verified-1" to "3a9034b35d303d6aeaacf4ff3f1b6a936d5ae48d375a130d733df219bcfff028",
)

private fun digest(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
    .joinToString("") { "%02x".format(it) }

private fun Book.knownEdition(): Boolean {
    if (id != "dushu_honglou" || archiveKey == null || chapters.size !in setOf(108, 120)) return false
    val fields = mutableListOf(title, author, archiveKey)
    chapters.forEach { fields.addAll(listOf(it.id, it.title, it.url.orEmpty())) }
    return digest(fields.joinToString("\u0000")) in editionDigests
}

/** 仅信任旧版的已知归档，含被跨版本笔记引用的正文；不依赖 APK 提供书籍。 */
internal fun restoreArchiveEdition(prior: Book?, saved: Book, chapters: Map<String, List<String>>): Book? {
    if (!saved.knownEdition() || (prior != null && !prior.knownEdition())) return null
    if (chapters.any { (id, lines) -> chapterDigests[id] != digest(lines.joinToString("\u001e")) }) return null
    if (saved.chapters.take(2).any { it.id !in chapters }) return null
    if (prior != null && (saved.lastOpenedAt ?: 0L) <= (prior.lastOpenedAt ?: 0L)) {
        // 修改整书备注不会更新时间戳。保留较新进度的同时，仍需补入此前为空的备注。
        return if (prior.remark.isBlank() && saved.remark.isNotBlank()) prior.copy(remark = saved.remark) else prior
    }
    return saved.copy(tocCount = prior?.tocCount ?: saved.tocCount, addedAt = prior?.addedAt ?: saved.addedAt,
        remark = prior?.remark?.ifBlank { saved.remark } ?: saved.remark,
        chapters = saved.chapters.map { it.copy(cached = it.id in chapters, paragraphCount = chapters[it.id]?.size ?: 0) })
}

/** 两个目录均来自本地文件时才开放离线切换；目录标识与稳定的书架 ID 分开。 */
internal fun LibraryFile.withRestoredArchive(prior: Book?, incoming: Book, merged: Book): LibraryFile {
    val next = if (prior == null) listOf(merged) + books else books.map { if (it.id == merged.id) merged else it }
    if (prior == null || prior.archiveKey == incoming.archiveKey) return copy(books = next)
    val pair = listOf(prior, incoming).map { it.copy(id = it.chapters.first().id.substringBeforeLast('-')) }
    return copy(books = next, archiveEditions = archiveEditions + (merged.id to pair))
}

/**
 * 本地备份带上当前外观和外观语义版本号；迁移标记不进入备份。
 * 已迁移的 light、dark 是用户的明确选择，原样导出；本机尚未迁移的外观不是明确选择
 * （启动迁移写盘失败时会继续使用旧索引），white 和未知取值也一样，导出为跟随系统。
 */
internal fun LibraryFile.localBackup(read: (String, String) -> List<String>): BackupPayload {
    val books = books.filterNot { it.remote }
    val local = books.mapTo(hashSetOf()) { it.id }
    val referenced = buildMap<String, MutableSet<String>> {
        fun add(book: String, chapter: String) { getOrPut(book) { linkedSetOf() }.add(chapter) }
        notes.forEach { note -> note.chapterId?.let { add(note.bookId, it) } }
        marks.forEach { add(it.bookId, it.chapterId) }
        activities.forEach { add(it.bookId, it.chapterId) }
    }
    val chapters = books.associate { book ->
        val ids = book.chapters.filter { it.cached }.mapTo(linkedSetOf()) { it.id }
        if (book.archiveKey != null) ids.addAll(referenced[book.id].orEmpty())
        book.id to ids.associateWith { id ->
            read(book.id, id).ifEmpty { error("《${book.title}》有正文缺失，请检查后重试。") }
        }
    }
    val notes = notes.filter { it.bookId in local }
    val noteIds = notes.mapTo(hashSetOf()) { it.id }
    return BackupPayload(
        books = books, chapters = chapters, notes = notes, groups = groups, settings = settings,
        // 版本号会把写出的外观固定成「明确选择」，所以未迁移的旧固定偏好必须先按一次性规则归一。
        appearance = if (appearanceMigrated) appearance.takeIf { it in LibraryFile.APPEARANCES } ?: "system" else "system",
        appearanceVersion = BackupCodec.APPEARANCE_VERSION,
        marks = marks.filter { it.bookId in local }, presets = presets,
        textRules = textRules.filter { it.bookId == null || it.bookId in local },
        activities = activities.filter { it.bookId in local },
        noteDrafts = noteDrafts.filterKeys { key ->
            val owner = key.substringAfter('|').substringBefore('|')
            (key.startsWith("new|") && owner in local) || (key.startsWith("edit|") && owner in noteIds)
        },
    )
}

/**
 * 显式恢复成功后套用备份里的设置，并记下一次性外观迁移已完成。
 * 带当前外观版本号的备份里外观是用户的明确选择，原样保留；版本号缺失或其他取值一律归一为跟随系统
 * （旧备份里的 light 与新版的白天同名，但它是旧固定偏好）。
 * 备份未带外观时保留本机外观：本机已迁移的是明确选择；尚未迁移的旧固定偏好按同一条一次性规则改为跟随系统，
 * 否则记完成之后启动迁移不再修正它。
 * 落盘的外观始终留在三项之内：本机的 white 或未知取值同样归一为跟随系统，索引里不留新选项之外的取值。
 * [includeSettings] 为假时不套用备份里的设置，只记完成并归一本机外观：恢复是用户的显式动作，之后不再迁移本机外观。
 * [restored] 是本次接受的书籍 ID，备份里的替换规则只合并到这些书和全局规则里。
 */
internal fun LibraryFile.withRestoredSettings(payload: BackupPayload, includeSettings: Boolean, restored: Set<String>): LibraryFile {
    val incoming = payload.appearance
    val restoredAppearance = when {
        !includeSettings || incoming == null -> if (appearanceMigrated) appearance else "system"
        // 只有当前版本号能证明外观是用户的明确选择；缺失或未知时不能把 light 当成白天。
        payload.appearanceVersion != BackupCodec.APPEARANCE_VERSION -> "system"
        else -> incoming
    }.takeIf { it in LibraryFile.APPEARANCES } ?: "system"
    if (!includeSettings) return copy(appearance = restoredAppearance, appearanceMigrated = true)
    val rules = (textRules + payload.textRules.filter { it.bookId == null || it.bookId in restored }).distinctBy { it.id }
        .groupBy { it.bookId }.flatMap { (id, list) -> list.take(if (id == null) TextRules.MAX_GLOBAL else TextRules.MAX_PER_BOOK) }
    return copy(settings = payload.settings?.clamped() ?: settings, appearance = restoredAppearance, appearanceMigrated = true,
        presets = (presets + payload.presets).distinctBy { it.name.lowercase() }.distinctBy { it.id }.take(10), textRules = rules)
}
