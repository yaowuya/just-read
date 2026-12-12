package app.justread.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderSpeechTest {
    @Test fun playThroughTheEntireChapterInBoundedUtterancesAndSeekByRate() {
        val paragraphs = listOf("甲".repeat(95) + "𠀀。", "乙".repeat(4800))
        val speech = SpeechCursor(paragraphs)
        val whole = StringBuilder()
        while (true) {
            val part = speech.start() ?: break
            assertTrue(part.text.length in 1..800)
            assertFalse(part.text.last().isHighSurrogate())
            whole.append(part.text)
            assertTrue(speech.complete(part.id))
        }
        assertEquals(paragraphs.joinToString("\n"), whole.toString())
        speech.seek(0)
        assertEquals(120, speech.skip(15, 2f))
        assertEquals(15, speech.seconds(120, 2f))
        speech.seek(96)
        assertEquals(95, speech.position)
    }

    @Test fun pauseAndSeekInvalidateLateSpeechCallbacksWithoutChangingTheReadingAnchor() {
        val anchor = Anchor(1, 1)
        val speech = SpeechCursor(listOf("开头", "甲乙𠀀丙丁"), anchor)
        val first = requireNotNull(speech.start())
        assertEquals("乙𠀀丙丁", first.text)
        assertEquals(4, speech.position) // queued, not yet read
        speech.range(first.id, 2)
        assertEquals(5, speech.position) // never split a surrogate pair
        speech.pause()
        val resumed = requireNotNull(speech.start())
        assertEquals("𠀀丙丁", resumed.text)
        assertFalse(speech.complete(first.id))
        speech.seek(0)
        speech.range(resumed.id, 3)
        assertFalse(speech.complete(resumed.id))
        assertEquals(0, speech.position)
        val last = requireNotNull(speech.start())
        assertEquals("开头\n甲乙𠀀丙丁", last.text)
        assertTrue(speech.complete(last.id))
        assertEquals(9, speech.position)
    }
}
