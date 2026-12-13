package app.justread.source

import java.nio.charset.Charset
import org.junit.Assert.assertEquals
import org.junit.Test

class SourceCharsetTest {
    private val sample = """[{"bookSourceName":"测试书源","bookSourceUrl":"https://example.com"}]"""

    @Test fun detectPrefersBomAndFallsBackToGbk() {
        assertEquals(Charsets.UTF_8, SourceCharset.detect(sample.toByteArray(Charsets.UTF_8)))
        assertEquals(Charset.forName("GBK"), SourceCharset.detect(sample.toByteArray(Charset.forName("GBK"))))

        val le = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + sample.toByteArray(Charsets.UTF_16LE)
        val be = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + sample.toByteArray(Charsets.UTF_16BE)
        assertEquals(Charsets.UTF_16LE, SourceCharset.detect(le))
        assertEquals(Charsets.UTF_16BE, SourceCharset.detect(be))
    }

    @Test fun detectDoesNotRejectAUtf8SampleCutInsideACharacter() {
        val bytes = "中文".toByteArray(Charsets.UTF_8)
        assertEquals(Charsets.UTF_8, SourceCharset.detect(bytes.copyOf(bytes.size - 1)))
    }
}
