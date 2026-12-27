package app.justread.data

import app.justread.domain.LibraryFile
import app.justread.domain.MAX_BOOK_REMARK

/** 按 Unicode 码点计数，与详情页限制一致。允许换行，不接受空字符。 */
internal fun validBookRemark(text: String): Boolean =
    '\u0000' !in text && text.codePointCount(0, text.length) <= MAX_BOOK_REMARK

/** 备注与段落笔记互相独立；空白表示清除，不改动书源提供的简介。 */
internal fun LibraryFile.withBookRemark(id: String, input: String): LibraryFile {
    val remark = input.trim()
    require(validBookRemark(remark)) { "备注最多 $MAX_BOOK_REMARK 个字，不能包含空字符。" }
    val current = books.firstOrNull { it.id == id } ?: error("没有找到这本书。")
    if (current.remark == remark) return this
    return copy(books = books.map { if (it.id == id) it.copy(remark = remark) else it })
}
