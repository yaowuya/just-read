package app.justread.data

import app.justread.domain.Book
import app.justread.domain.BookSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest

/** Recent all-source scans, separate from the library and backups. A broken cache is a cache miss. */
@OptIn(ExperimentalSerializationApi::class)
internal class SourceCandidateCache(resolveDirectory: () -> File) {
    // cacheDir 也可能触发文件系统访问；由第一次 IO 读写解析，而非启动时在主线程获取。
    private val directory by lazy {
        try {
            resolveDirectory()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // 缓存目录不可用时仍可正常查找和在本次会话内复用结果。
            null
        }
    }
    private val json = Json { ignoreUnknownKeys = true; maxNestingDepth = 16 }

    suspend fun read(book: Book, checkAuthor: Boolean, sources: List<BookSource>): SourceChange? = withContext(Dispatchers.IO) {
        val file = directory?.entry(book, checkAuthor) ?: return@withContext null
        if (file.length() !in 1L..MaxBytes) return@withContext null
        val snapshot = try {
            file.inputStream().buffered().use { json.decodeFromStream<Snapshot>(it) }
        } catch (_: IOException) {
            return@withContext null
        } catch (_: IllegalArgumentException) {
            return@withContext null
        }
        val eligible = sources.associateBy { it.url }
        val candidates = snapshot.candidates.mapNotNull { saved ->
            val source = eligible[saved.book.sourceId]?.takeIf { it.enabled && it.url != book.sourceId }
            if (source == null || source.rulesDigest() != saved.rulesDigest) null
            else Candidate(source, saved.book, saved.words, saved.wordChapterId)
        }
        SourceChange(book, candidates, snapshot.failures)
    }

    suspend fun write(row: SourceChange, checkAuthor: Boolean) = withContext(Dispatchers.IO) {
        val folder = directory ?: return@withContext
        folder.mkdirs()
        val file = folder.entry(row.book, checkAuthor)
        val temp = try { File.createTempFile("scan-", ".pending", folder) } catch (_: IOException) { return@withContext }
        try {
            val snapshot = Snapshot(row.failures, row.candidates.map { candidate ->
                // Keep the catalog for remapping another chapter; do not duplicate source rules or their session variables.
                CachedCandidate(candidate.source.rulesDigest(), candidate.book.copy(sourceVariables = emptyMap()),
                    candidate.words, candidate.wordChapterId)
            })
            temp.outputStream().buffered().use { json.encodeToStream(snapshot, LimitedOutput(it)) }
            currentCoroutineContext().ensureActive()
            Files.move(temp.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            folder.listFiles { _, name -> name.endsWith(".json") }?.sortedByDescending(File::lastModified)
                ?.drop(MaxEntries)?.forEach { it.delete() }
        } catch (_: IOException) {
            // Keep the last complete file when storage is full or the result exceeds the cache budget.
        } finally {
            temp.delete()
        }
    }

    private fun File.entry(book: Book, checkAuthor: Boolean): File {
        val author = if (checkAuthor) book.author.matchKey() else ""
        return File(this, "${digest("${book.id}\u0000${book.title.matchKey()}\u0000$checkAuthor\u0000$author")}.json")
    }

    @Serializable
    private data class Snapshot(val failures: Int, val candidates: List<CachedCandidate>)

    @Serializable
    private data class CachedCandidate(val rulesDigest: String, val book: Book, val words: Int, val wordChapterId: String?)

    /** Cap bytes as they are encoded rather than building an unbounded encoded string in memory. */
    private class LimitedOutput(private val target: OutputStream) : OutputStream() {
        private var remaining = MaxBytes

        override fun write(b: Int) {
            charge(1)
            target.write(b)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            charge(len)
            target.write(b, off, len)
        }

        private fun charge(bytes: Int) {
            if (bytes > remaining) throw IOException("Source cache exceeds its size limit")
            remaining -= bytes
        }
    }

    private companion object {
        const val MaxEntries = 8
        const val MaxBytes = 8 * 1024 * 1024L
        fun digest(value: String): String = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
            .joinToString("") { "%02x".format(it) }
        fun BookSource.rulesDigest() = digest("$searchUrl\u0000$rawJson")
    }
}
