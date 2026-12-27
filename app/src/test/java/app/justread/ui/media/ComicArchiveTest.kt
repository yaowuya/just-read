package app.justread.ui.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CancellationException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** 用实际 ZIP 条目验证阅读顺序、按页访问和临时文件生命周期。 */
class ComicArchiveTest {
    @get:Rule val cache = TemporaryFolder()

    @Test fun pagesSortByNumbersInFoldersAndNamesAndIgnoreSidecars() {
        val zip = archive(
            "卷10/1.webp", "卷2/10.PNG", "卷2/02.jpg", "卷2/1.JPEG", "卷2/99999999999999999999.jpg",
            "卷2/100000000000000000000.jpg", "__MACOSX/1.png", "卷2/._2.jpg", "封面.gif", "目录/", "说明.txt",
        )
        ComicArchive.open(cache.root, zip.inputStream()).use { comic ->
            assertEquals(6, comic.pageCount)
            assertEquals("卷10/1.webp", comic.readPage(5).decodeToString())
            assertEquals(
                listOf("卷2/1.JPEG", "卷2/02.jpg", "卷2/10.PNG", "卷2/99999999999999999999.jpg", "卷2/100000000000000000000.jpg"),
                (0..4).map { comic.readPage(it).decodeToString() },
            )
        }
        assertTrue(cache.root.listFiles()!!.isEmpty())
    }

    @Test fun relativePageNamesWorkWithoutFollowingPathsOrLinks() {
        val zip = archive("./卷2/10.jpg", "卷2/2.png", "../outside.jpg", "/absolute.webp", "https://invalid/cover.jpg")
        ComicArchive.open(cache.root, zip.inputStream()).use { comic ->
            assertEquals(2, comic.pageCount)
            assertEquals("卷2/2.png", comic.readPage(0).decodeToString())
            assertEquals("./卷2/10.jpg", comic.readPage(1).decodeToString())
        }
        assertTrue(cache.root.listFiles()!!.isEmpty())
    }

    @Test fun unsupportedBooksAndTooManyEntriesLeaveNoCache() {
        val crowded = archive("page.png", *Array(4096) { "data/$it.txt" })
        for (bytes in listOf(archive("cover.gif", "readme.txt"), crowded, byteArrayOf(1, 2))) {
            assertThrows(ComicProblem::class.java) { ComicArchive.open(cache.root, bytes.inputStream()).close() }
            assertTrue(cache.root.listFiles()!!.isEmpty())
        }
    }

    @Test fun anOversizedDirectoryAndOversizedExpandedBookFailBeforeReadingAnyPages() {
        val largeDirectory = archive("1.jpg").apply {
            ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN).putInt(size - 10, Int.MAX_VALUE)
        }
        val largeBook = archive("1.jpg", "attachment.bin").apply {
            val directory = ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN)
            val second = directory.getInt(size - 6) + 46 + "1.jpg".length
            directory.putInt(second + 24, Int.MAX_VALUE)
        }
        for (bytes in listOf(largeDirectory, largeBook)) {
            assertThrows(ComicProblem::class.java) { ComicArchive.open(cache.root, bytes.inputStream()).close() }
        }
    }

    @Test fun aFalseExpandedSizeOrCrcFailsOnlyThatPage() {
        for (field in listOf(24, 16)) {
            val zip = archive("1.jpg", "2.png").apply {
                val directory = ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN)
                directory.putInt(directory.getInt(size - 6) + field, 1)
            }
            ComicArchive.open(cache.root, zip.inputStream()).use { comic ->
                assertThrows(ComicProblem::class.java) { comic.readPage(0) }
                assertEquals("2.png", comic.readPage(1).decodeToString())
            }
        }
    }

    @Test fun oversizedDocumentIsRejectedBeforeCopyAndOversizedPageCanBeSkipped() {
        val zip = archive("1.jpg", "2.png")
        val input = zip.inputStream()
        assertThrows(ComicProblem::class.java) {
            ComicArchive.open(cache.root, input, 256L * 1024 * 1024 + 1).close()
        }
        assertEquals(zip.size, input.available())
        val directory = ByteBuffer.wrap(zip).order(ByteOrder.LITTLE_ENDIAN)
        directory.putInt(directory.getInt(zip.size - 6) + 24, 16 * 1024 * 1024 + 1)
        ComicArchive.open(cache.root, zip.inputStream()).use { comic ->
            assertThrows(ComicProblem::class.java) { comic.readPage(0) }
            assertEquals("2.png", comic.readPage(1).decodeToString())
        }
    }

    @Test fun cancelledCopyDiscardsPartialArchiveAndPropagatesCancellation() {
        val input = ByteArray(256 * 1024).inputStream()
        assertThrows(CancellationException::class.java) {
            ComicArchive.open(cache.root, input) {
                if (input.available() < 256 * 1024) throw CancellationException()
            }.close()
        }
        assertTrue(input.available() > 0)
        assertTrue(cache.root.listFiles()!!.isEmpty())
    }

    @Test fun samplingKeepsZoomDetailWithinViewportAndMemoryBudgets() {
        assertEquals(1, comicSample(1200, 1600, 600, 800))
        assertEquals(2, comicSample(2400, 3200, 600, 800))
        assertEquals(8, comicSample(1800, 2400, 100, 200))
        assertEquals(8, comicSample(8192, 8192, 3000, 3000))
        // 向上取整后，高度多一个像素就会越过 12 MiB 的位图预算。
        assertEquals(4, comicSample(4096, 3073, 4096, 3073))
        assertEquals(4, comicSample(16000, 128, 16000, 128))
    }

    @Test fun longStripsKeepWidthDetailWithoutExceedingTextureOrBitmapLimits() {
        // 在 360 × 640 dp 的设备上扣除工具栏后，横向适宽仍需要完整的 360 像素。
        assertEquals(2, comicSample(720, 7680, 360, 480))
        assertEquals(4, comicSample(720, 8193, 360, 480))
        assertEquals(2, comicSample(800, 4096, 360, 480))
    }

    @Test fun imageBoundsAreCheckedBeforeAnyPixelAllocation() {
        for ((width, height) in listOf(0 to 1, 1 to -1, 9000 to 9000, 100000 to 1, Int.MAX_VALUE to Int.MAX_VALUE)) {
            assertThrows(ComicProblem::class.java) { comicSample(width, height, 720, 1080) }
        }
    }

    private fun archive(vararg names: String): ByteArray = ByteArrayOutputStream().apply {
        ZipOutputStream(this).use { output ->
            names.forEach { name ->
                output.putNextEntry(ZipEntry(name))
                if (!name.endsWith('/')) output.write(name.toByteArray())
                output.closeEntry()
            }
        }
    }.toByteArray()
}
