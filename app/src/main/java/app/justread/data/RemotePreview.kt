package app.justread.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.AtomicFile
import app.justread.domain.Book
import app.justread.domain.LibraryFile
import app.justread.source.RuleEngine
import java.io.File

/** Stable IDs can outlive a source switch. A matching hash alone does not prove this edition is saved. */
internal fun LibraryFile.bookForAddition(candidate: Book, newId: () -> String): Book {
    val source = sources.firstOrNull { it.enabled && it.url == candidate.sourceId } ?: error("当前书源已变化，请重新搜索。")
    val url = candidate.url ?: error("没有可用的书籍地址。")
    check(RuleEngine.sameOrigin(source.url, url) && candidate.chapters.isNotEmpty()) { "书籍地址或目录无效。" }
    val prior = books.firstOrNull { it.sourceId == source.url && it.url == url }
    if (prior != null) {
        val cover = candidate.coverUrl?.takeIf { RuleEngine.sameOrigin(source.url, it) }
        return prior.copy(inShelf = true, coverUrl = prior.coverUrl ?: cover)
    }
    return if (books.any { it.id == candidate.id }) candidate.copy(id = newId()) else candidate
}

/** 自动入架封面只使用已解析的同源地址，不重新查询目录。 */
internal fun Book.pendingShelfCoverUrl(): String? {
    val source = sourceId ?: return null
    if (!inShelf || coverRevision != 0L || url.isNullOrBlank()) return null
    return coverUrl?.takeIf { RuleEngine.sameOrigin(source, it) }
}

/** 下载期间手动换封面、移出书架或换源后，不接受旧结果。 */
internal fun Book.acceptsShelfCover(before: Book): Boolean =
    id == before.id && sourceId == before.sourceId && url == before.url &&
        pendingShelfCoverUrl()?.let { it == before.coverUrl } == true

internal fun coverSampleSize(width: Int, height: Int): Int? {
    if (width !in 1..8192 || height !in 1..8192 || width.toLong() * height > 20_000_000L) return null
    var sample = 1
    while (maxOf(width, height) / sample > 800) sample *= 2
    return sample
}

internal fun decodeCover(raw: ByteArray): Bitmap? {
    if (raw.size !in 1..2 * 1024 * 1024) return null
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(raw, 0, raw.size, options)
    options.inSampleSize = coverSampleSize(options.outWidth, options.outHeight) ?: return null
    options.inJustDecodeBounds = false
    return BitmapFactory.decodeByteArray(raw, 0, raw.size, options)
}

internal fun coverFile(root: File, book: Book): AtomicFile? {
    val url = book.coverUrl ?: return null
    if (!book.remote) return null
    val key = java.security.MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
    return AtomicFile(File(root, "covers/$key"))
}
