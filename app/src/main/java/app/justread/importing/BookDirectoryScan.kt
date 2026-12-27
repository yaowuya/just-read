package app.justread.importing

import kotlinx.coroutines.CancellationException

// 对所有条目计数，避免大量非书籍文件耗尽时间。空目录还需单独限制提供方查询次数。
private const val MAX_ROWS = 4096
private const val MAX_FOLDERS = 128

/** 本次授权树中的文件元数据。文档 ID 是提供方给出的标识，不是文件路径。 */
internal data class ScannedBook(val id: String, val name: String, val size: Long, val folder: String)

/** 文件名过滤只改变显示范围，勾选项由页面单独保留。 */
internal class BookDirectoryScan(val books: List<ScannedBook>, val truncated: Boolean, val failedFolders: Int) {
    /** 用文件名做字面匹配，目录名不参与搜索。 */
    fun matches(query: String): List<ScannedBook> {
        val keyword = query.trim()
        return if (keyword.isEmpty()) books else books.filter { it.name.contains(keyword, ignoreCase = true) }
    }
}

/** 勾选按文档 ID 去重。已知大小超限时保留原选项，未知大小仍由 [stageBookImport] 限量读取。 */
internal data class BookScanSelection(val books: List<ScannedBook> = emptyList(), val warning: String? = null) {
    /** 拒绝超限的新增项，取消勾选始终有效。 */
    fun check(book: ScannedBook, checked: Boolean): BookScanSelection {
        if (!checked) return BookScanSelection(books.filterNot { it.id == book.id })
        if (books.any { it.id == book.id }) return copy(warning = null)
        val problem = additionProblem(book)
        return if (problem == null) BookScanSelection(books + book) else copy(warning = problem)
    }

    private fun additionProblem(book: ScannedBook): String? {
        if (books.size >= IMPORT_BATCH_LIMIT) return "每批最多选择 $IMPORT_BATCH_LIMIT 本，请先取消部分勾选。"
        val txt = book.name.endsWith(".txt", true)
        val limit = if (txt) TxtImporter.MAX_BYTES else EpubImporter.MAX_BYTES
        if (book.size > limit) return "${if (txt) "TXT" else "EPUB"} 文件不能超过 ${limit / (1024 * 1024)} MiB。"
        val bytes = books.sumOf { it.size.coerceAtLeast(0L) } + book.size.coerceAtLeast(0L)
        return if (bytes > 32L * 1024 * 1024) "这批文件合计超过 32 MiB，请分批选择。" else null
    }
}

/** 逐行接收目录元数据，返回 false 时提供方应立即停止枚举并关闭游标。 */
internal typealias VisitDocument = (id: String, name: String, size: Long, isDirectory: Boolean) -> Boolean

/** 按层枚举授权目录。子目录失败保留其他结果，根目录失败和取消交给页面处理。 */
internal fun scanBookDirectory(
    rootId: String,
    includeSubfolders: Boolean,
    children: (parentId: String, visit: VisitDocument) -> Unit,
): BookDirectoryScan {
    val pending = ArrayDeque<Pair<String, String>>()
    pending.addLast(rootId to "")
    val folders = mutableSetOf(rootId)
    val books = mutableMapOf<String, ScannedBook>()
    var rows = 0
    var truncated = false
    var failedFolders = 0
    while (pending.isNotEmpty() && rows < MAX_ROWS) {
        val (parent, folder) = pending.removeFirst()
        try {
            children(parent) { id, name, size, isDirectory ->
                if (++rows > MAX_ROWS) return@children false
                // 同一文档可从多个目录到达。只按 ID 去重，展示路径仅用来区分同名文件。
                when {
                    id.isBlank() || name.isBlank() -> Unit
                    id.length > 4096 || name.length > 512 -> truncated = true
                    isDirectory -> if (includeSubfolders && id !in folders) {
                        if (folders.size == MAX_FOLDERS) {
                            truncated = true
                        } else {
                            folders += id
                            pending.addLast(id to if (folder.isEmpty()) name else "$folder/$name")
                        }
                    }
                    name.endsWith(".txt", true) || name.endsWith(".epub", true) ->
                        books.putIfAbsent(id, ScannedBook(id, name, size, folder))
                }
                true
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (parent == rootId) throw error
            failedFolders++
        }
    }
    return BookDirectoryScan(
        books = books.values.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }),
        truncated = truncated || rows > MAX_ROWS || pending.isNotEmpty(),
        failedFolders = failedFolders,
    )
}
