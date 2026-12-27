package app.justread.reader

import app.justread.domain.Book
import app.justread.domain.ChapterMeta

/**
 * 单次听书的章节位置。[remaining] 包含当前章，null 表示不限章数。
 * [destination] 单独保留退出时要返回的手选章节，自动续读不写入阅读进度。
 */
internal data class SpeechQueue(
    private val start: Int,
    val index: Int = start,
    val destination: Int? = null,
    val remaining: Int? = 1,
) {
    /** 保留手动切章规则。用前后章回到原章保留原位置，显式从目录重选则回到章首。 */
    fun select(target: Int, fromDirectory: Boolean = false) = copy(
        index = target,
        destination = target.takeIf { fromDirectory || target != start },
    )

    /** 从卷标题启动连读时直接进入首个可用正文，卷标题不占连读额度。 */
    fun startingBody(entry: Book, current: Book?, resumeNext: Boolean = false): SpeechQueue? {
        val chapter = entry.checkedChapter(current, index) ?: return null
        // 章节已读完但下一章尚未载入时，额度已经扣除，不应重新播放上一章。
        return if (resumeNext || (chapter.volume && remaining != 1)) nextCached(entry, current) else this
    }

    /** 仅在语音读完本章时扣减一次，返回 null 表示到达上限。后续正文加载失败也不回补章数。 */
    fun completed(): SpeechQueue? = when (remaining) {
        null -> this
        1 -> null
        else -> copy(remaining = remaining - 1)
    }

    /** 在 [completed] 返回的队列中查找下一章。只略过分卷标题，遇到不可用的正文就停止。 */
    fun nextCached(entry: Book, current: Book?): SpeechQueue? {
        if (entry.checkedChapter(current, index) == null) return null
        for (target in index + 1 until entry.chapters.size) {
            val chapter = entry.checkedChapter(current, target) ?: return null
            if (chapter.volume) continue
            if (!chapter.cached) return null
            return copy(index = target)
        }
        return null
    }

    private fun Book.checkedChapter(current: Book?, target: Int): ChapterMeta? {
        if (current == null || !sameChapter(current, target)) return null
        val original = chapters[target]
        val chapter = current.chapters[target]
        // sameChapter 只校验身份，权限和分卷标志可能在相同 ID 下改变。
        if (original.locked || chapter.locked || original.volume != chapter.volume) return null
        return chapter
    }
}
