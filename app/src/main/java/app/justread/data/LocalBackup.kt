package app.justread.data

import app.justread.domain.Book
import app.justread.domain.LibraryFile

/** Reconcile editions only against bundled catalogs, not a claim made by the backup file. */
internal fun restoreArchiveEdition(
    prior: Book, saved: Book, chapters: Map<String, List<String>>,
    variants: List<Book>, bodies: Map<String, Map<String, List<String>>>,
): Book? {
    fun known(book: Book) = variants.firstOrNull { variant ->
        variant.archiveKey == book.archiveKey && variant.title == book.title && variant.author == book.author &&
            variant.chapters.map { it.id } == book.chapters.map { it.id }
    }
    if (known(prior) == null) return null
    val edition = known(saved) ?: return null
    if (chapters.any { (id, text) -> variants.none { bodies[it.id]?.get(id) == text } }) return null
    if (edition.chapters.any { it.cached && it.id !in chapters }) return null
    if ((saved.lastOpenedAt ?: 0L) <= (prior.lastOpenedAt ?: 0L)) return prior
    return edition.copy(id = prior.id, tocCount = prior.tocCount, addedAt = prior.addedAt,
        chapterIndex = saved.chapterIndex, paragraphIndex = saved.paragraphIndex, characterOffset = saved.characterOffset,
        chapterFraction = saved.chapterFraction, lastOpenedAt = saved.lastOpenedAt, finished = saved.finished, pinned = saved.pinned)
}

/** Build a consistent local-only snapshot, without including network rules or credentials. */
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
        appearance = appearance, marks = marks.filter { it.bookId in local }, presets = presets,
        textRules = textRules.filter { it.bookId == null || it.bookId in local },
        activities = activities.filter { it.bookId in local },
        noteDrafts = noteDrafts.filterKeys { key ->
            val owner = key.substringAfter('|').substringBefore('|')
            (key.startsWith("new|") && owner in local) || (key.startsWith("edit|") && owner in noteIds)
        },
    )
}
