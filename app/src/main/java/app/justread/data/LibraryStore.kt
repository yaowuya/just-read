package app.justread.data

import app.justread.domain.BookSource
import app.justread.domain.LibraryFile
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Serialized by LibraryRepository's mutex. The small index is the only commit point. */
@OptIn(ExperimentalSerializationApi::class)
internal class LibraryStore(private val root: File) {
    private val index = File(root, "library.json")
    private val json = Json { ignoreUnknownKeys = true }
    private var active: Int? = null
    private var lastSources: List<BookSource>? = null

    private fun rules(slot: Int) = File(root, "sources-$slot.json")

    /** 只在确实没有索引时创建空书库。旧库损坏时必须让调用方看到错误，不能覆盖。 */
    fun open(): LibraryFile = read() ?: LibraryFile().also(::write)

    fun read(): LibraryFile? {
        // A pre-migration Android AtomicFile may have left a committed backup behind.
        val oldBackup = File(root, "library.json.bak")
        if (oldBackup.exists()) replace(oldBackup, index)
        if (!index.exists()) return null
        val state = index.inputStream().buffered().use { json.decodeFromStream<LibraryFile>(it) }
        val slot = state.sourceSlot
        if (slot == null) {
            write(state)
            return state
        }
        require(slot in 0..1) { "书源索引无效。" }
        val sources = rules(slot).inputStream().buffered().use { json.decodeFromStream<List<BookSource>>(it) }
        active = slot
        lastSources = sources
        return state.copy(sources = sources, sourceSlot = null)
    }

    fun write(state: LibraryFile) {
        val old = active
        val changed = old == null || state.sources != lastSources
        val slot = if (changed) (if (old == 0) 1 else 0) else checkNotNull(old)
        if (changed) writeFile(rules(slot), state.sources)
        // A crash before this rename still points at the previous complete rule set.
        writeFile(index, state.copy(sources = emptyList(), sourceSlot = slot))
        active = slot
        lastSources = state.sources
        if (changed && old != null) rules(old).delete()
    }

    private inline fun <reified T> writeFile(target: File, value: T) {
        val tmp = File(root, "${target.name}.pending")
        try {
            FileOutputStream(tmp).use { stream ->
                val buffer = stream.buffered()
                json.encodeToStream(value, buffer)
                buffer.flush()
                stream.fd.sync()
            }
            replace(tmp, target)
        } finally {
            tmp.delete()
        }
    }

    private fun replace(source: File, target: File) {
        Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }
}
