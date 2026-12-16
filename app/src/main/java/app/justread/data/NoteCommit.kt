package app.justread.data

import app.justread.domain.LibraryFile
import app.justread.domain.Note

/** The index must never commit draft removal without also committing its note. */
internal fun LibraryFile.commitNote(note: Note, draftKey: String? = null): LibraryFile {
    val editing = notes.any { it.id == note.id }
    val saved = if (editing) notes.map { if (it.id == note.id) note else it } else listOf(note) + notes
    val remaining = when {
        editing -> noteDrafts - "edit|${note.id}" - "edit:${note.id}"
        draftKey != null -> noteDrafts - draftKey
        else -> noteDrafts
    }
    return copy(notes = saved, noteDrafts = remaining)
}
