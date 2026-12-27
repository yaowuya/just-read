package app.justread.data

import app.justread.domain.LibraryFile
import app.justread.domain.MediaPosition
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test

class MediaProgressTest {
    @Test fun rememberOnlyPositionsNotDocumentUrisAndKeepThemOutOfLocalBackups() {
        val uri = "content://provider/private/file.cbz"
        val key = mediaPositionKey("comic", uri)
        val saved = LibraryFile().withMediaPosition(key, 4)
        val encoded = Json.encodeToString(saved)
        assertFalse(encoded.contains("private"))
        assertNotEquals(key, mediaPositionKey("audio", uri))
        assertEquals(MediaPosition(key, 4), Json.decodeFromString<LibraryFile>(encoded).mediaPositions.single())
        assertFalse(Json.encodeToString(saved.localBackup { _, _ -> emptyList() }).contains(key))
        assertEquals(emptyList<MediaPosition>(), saved.withMediaPosition(key, 0).mediaPositions)
    }

    @Test fun last64SelectionsAreKeptAndRevisitingMovesFileToFront() {
        var file = LibraryFile()
        repeat(64) { file = file.withMediaPosition(it.toString(), 1) }
        val touched = file.withMediaPosition("0", 1)
        assertNotEquals(file, touched)
        assertFalse(touched.withMediaPosition("64", 1).mediaPositions.any { it.key == "1" })
        file = file.withMediaPosition("0", 9).withMediaPosition("64", 1)
        assertEquals(64, file.mediaPositions.size)
        assertEquals(MediaPosition("0", 9), file.mediaPositions[1])
        assertFalse(file.mediaPositions.any { it.key == "1" })
    }
}
