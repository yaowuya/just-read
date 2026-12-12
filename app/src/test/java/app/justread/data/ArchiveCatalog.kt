package app.justread.data

import app.justread.domain.Book
import app.justread.domain.ChapterMeta
import app.justread.importing.ImportedBook
import app.justread.reader.localFraction
import app.justread.reader.textLength
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal class ArchiveCatalog(
    val books: List<ImportedBook>,
    val alternatives: Map<String, List<ImportedBook>>,
) {
    companion object {
        fun decode(text: String): ArchiveCatalog {
            val archive = Json { ignoreUnknownKeys = true }.decodeFromString<ArchiveFile>(text)
            val books = archive.books.map { item -> item.asBook() }
            val alternatives = archive.books.zip(books).filter { (item, _) -> item.variants.isNotEmpty() }
                .associate { (item, primary) ->
                    item.id to (listOf(primary) + item.variants.map { edition ->
                        item.copy(id = edition.id, sourceKey = edition.id.substringAfter('@'), sourceLabel = edition.sourceLabel,
                            provenance = edition.provenance, chapters = edition.chapters, tocCount = edition.tocCount,
                            metadataOnly = edition.metadataOnly, position = ArchivePosition(), lastOpenedAt = null).asBook()
                    })
                }
            return ArchiveCatalog(books, alternatives)
        }
    }
}

@Serializable
private data class ArchiveFile(val books: List<ArchiveBook>)

@Serializable
private data class ArchiveBook(
    val id: String,
    val title: String,
    val author: String,
    val description: String = "",
    val category: String = "文学",
    val coverStyle: Int = 0,
    val sourceKey: String = "local",
    val sourceLabel: String = "本地公版选段",
    val provenance: String = "",
    val bookUrl: String? = null,
    val addedAt: Long = 0,
    val lastOpenedAt: Long? = null,
    val isExcerpt: Boolean = false,
    val metadataOnly: Boolean = false,
    val tocCount: Int = 0,
    val latestChapter: String = "",
    val wordCount: String = "",
    val updatedAt: String = "",
    val position: ArchivePosition = ArchivePosition(),
    val chapters: List<ArchiveChapter> = emptyList(),
    val variants: List<ArchiveEdition> = emptyList(),
) {
    fun asBook(): ImportedBook {
        val bodies = linkedMapOf<String, List<String>>()
        val metas = chapters.mapIndexed { index, chapter ->
            val chapterId = "$id-$index"
            val body = if (metadataOnly) emptyList() else chapter.paragraphs.filter(String::isNotBlank)
            if (body.isNotEmpty()) bodies[chapterId] = body
            ChapterMeta(chapterId, chapter.title, chapter.url, body.size, body.isNotEmpty())
        }
        val progressed = position.chapter > 0 || position.paragraph > 0 || position.characterOffset > 0
        val text = chapters.getOrNull(position.chapter)?.paragraphs.orEmpty()
        val offset = app.justread.reader.chapterOffset(text, position.paragraph, position.characterOffset)
        val complete = sourceKey == "local" && bodies.size == chapters.size
        val fraction = if (complete) text.localFraction(position.paragraph, position.characterOffset)
            else offset.toFloat() / app.justread.reader.chapterLength(text).coerceAtLeast(1)
        val book = Book(
            localChapterLengths = if (complete) chapters.map { it.paragraphs.textLength() } else emptyList(),
            id = id, title = title, author = author, description = description, category = category,
            coverStyle = coverStyle, sourceLabel = sourceLabel, addedAt = addedAt, isExcerpt = isExcerpt,
            provenance = provenance, url = bookUrl, latestChapter = latestChapter, wordCount = wordCount,
            updatedAt = updatedAt, chapters = metas, chapterIndex = position.chapter, paragraphIndex = position.paragraph,
            lastOpenedAt = lastOpenedAt.takeIf { progressed }, metadataOnly = metadataOnly, tocCount = tocCount,
            characterOffset = position.characterOffset, archiveKey = sourceKey, chapterFraction = fraction,
        )
        return ImportedBook(book, bodies)
    }
}

@Serializable
private data class ArchivePosition(val chapter: Int = 0, val paragraph: Int = 0, val characterOffset: Int = 0)

@Serializable
private data class ArchiveChapter(val title: String, val url: String? = null, val paragraphs: List<String> = emptyList())

@Serializable
private data class ArchiveEdition(
    val id: String,
    val sourceLabel: String,
    val provenance: String,
    val tocCount: Int = 0,
    val metadataOnly: Boolean = false,
    val chapters: List<ArchiveChapter> = emptyList(),
)
