package app.justread.ui.media

import java.io.Closeable
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

private const val MIB = 1024 * 1024
private const val MAX_ENTRIES = 4096
private const val MAX_ARCHIVE = 256L * MIB
private const val ARCHIVE_TOO_LARGE = "请选择不超过 256 MiB 的漫画压缩包。"
private const val MAX_EXPANDED = 512L * MIB
private const val MAX_PAGE = 16L * MIB
private const val BAD_ZIP = "漫画压缩包不完整，或格式不受支持。"
private const val BAD_PAGE = "这页图片已损坏，可以翻到其他页。"

/** 只向界面提供本地生成的提示，避免显示底层异常中的路径或文档标识。 */
internal class ComicProblem(val hint: String) : IOException(hint)

/** 仅持有目录和应用私有的压缩包副本。页号从零开始，所有操作均在后台执行。 */
internal class ComicArchive private constructor(
    private val file: File,
    private val zip: ZipFile,
    private val pages: List<ZipEntry>,
) : Closeable {
    val pageCount: Int get() = pages.size

    /** 只读目标页。目录里的长度不可信，最多展开声明长度再探测一个字节，并复核 CRC。 */
    fun readPage(index: Int, checkActive: () -> Unit = {}): ByteArray {
        val entry = pages[index]
        if (entry.size !in 1..MAX_PAGE || entry.compressedSize !in 1..MAX_PAGE + 65536) {
            throw ComicProblem("这页图片为空或超过 16 MiB，可以翻到其他页。")
        }
        val bytes = ByteArray(entry.size.toInt())
        DataInputStream(zip.getInputStream(entry)).use { input ->
            var offset = 0
            while (offset < bytes.size) {
                checkActive()
                val length = minOf(64 * 1024, bytes.size - offset)
                input.readFully(bytes, offset, length)
                offset += length
            }
            if (input.read() != -1 || CRC32().apply { update(bytes) }.value != entry.crc) throw ComicProblem(BAD_PAGE)
        }
        return bytes
    }

    /** 无论关闭目录是否成功，都尝试移除本次阅读的副本。 */
    override fun close() {
        try {
            zip.close()
        } finally {
            file.delete()
        }
    }

    companion object {
        /** 复制文件选择器提供的流，建立可随机访问的页目录。流由调用方关闭。 */
        fun open(
            cache: File,
            input: InputStream,
            declaredBytes: Long = -1,
            checkActive: () -> Unit = {},
        ): ComicArchive {
            if (declaredBytes > MAX_ARCHIVE) throw ComicProblem(ARCHIVE_TOO_LARGE)
            val file = File.createTempFile("comic-", ".zip", cache)
            try {
                copyArchive(file, input, checkActive)
                checkDirectory(file)
                val zip = ZipFile(file)
                try {
                    return ComicArchive(file, zip, pageIndex(zip))
                } catch (failure: Throwable) {
                    zip.close()
                    throw failure
                }
            } catch (failure: Throwable) {
                file.delete()
                throw failure
            }
        }
    }
}

private fun copyArchive(file: File, input: InputStream, checkActive: () -> Unit) {
    val buffer = ByteArray(64 * 1024)
    var remaining = MAX_ARCHIVE
    file.outputStream().use { output ->
        while (true) {
            checkActive()
            val count = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining + 1).toInt())
            if (count < 0) break
            if (count == 0) throw ComicProblem(BAD_ZIP)
            if (count > remaining) throw ComicProblem(ARCHIVE_TOO_LARGE)
            output.write(buffer, 0, count)
            remaining -= count
        }
    }
}

/** ZipFile 打开时就会分配中央目录，先在 ZIP 可变长注释之前核对标准单卷目录大小。 */
private fun checkDirectory(file: File) = RandomAccessFile(file, "r").use { input ->
    val size = input.length()
    val tail = ByteBuffer.allocate(minOf(size, 65535L + 22).toInt()).order(ByteOrder.LITTLE_ENDIAN)
    val base = size - tail.capacity()
    input.seek(base)
    input.readFully(tail.array())
    val end = (tail.capacity() - 22 downTo 0).firstOrNull {
        tail.getInt(it) == 0x06054b50 && (tail.getShort(it + 20).toInt() and 0xffff) == tail.capacity() - it - 22
    } ?: throw ComicProblem(BAD_ZIP)
    val count = tail.getShort(end + 10).toInt() and 0xffff
    val bytes = tail.getInt(end + 12)
    val offset = tail.getInt(end + 16)
    if (count > MAX_ENTRIES || bytes !in 0..2 * MIB) throw ComicProblem("漫画目录过大，最多支持 4096 个条目。")
    if (offset < 0 || offset.toLong() + bytes != base + end || tail.getInt(end + 4) != 0) throw ComicProblem(BAD_ZIP)
}

internal const val COMIC_BITMAP_BYTES = 12 * MIB

/** 按显示方向的宽高做二次幂采样，在纹理和 ARGB 内存上限内保留双击放大与适宽细节。 */
internal fun comicSample(width: Int, height: Int, viewWidth: Int, viewHeight: Int): Int {
    if (width !in 1..32768 || height !in 1..32768 || width.toLong() * height > 64L * MIB) {
        throw ComicProblem("这页图片尺寸无效或过大，可以翻到其他页。")
    }
    require(viewWidth > 0 && viewHeight > 0)
    var sample = 1
    while (true) {
        val w = (width + sample - 1) / sample
        val h = (height + sample - 1) / sample
        val fits = w <= 4096 && h <= 4096 && w.toLong() * h * 4 <= COMIC_BITMAP_BYTES
        // 再减半会使长条图窄于视口时，允许高度超过四屏，硬性上限仍然生效。
        val withinViewport = w < viewWidth * 4L && h < viewHeight * 4L
        if (fits && (withinViewport || w < viewWidth * 2L)) return sample
        sample *= 2
    }
}

private val imageExtensions = setOf("jpg", "jpeg", "png", "webp")
private val digits = Regex("[0-9]+")

private fun pageIndex(zip: ZipFile): List<ZipEntry> {
    if (zip.size() > MAX_ENTRIES) throw ComicProblem(BAD_ZIP)
    val pages = mutableListOf<Pair<String, ZipEntry>>()
    var remaining = MAX_EXPANDED
    for (entry in zip.entries()) {
        if (entry.size !in 0..remaining) throw ComicProblem("漫画解压后超过 512 MiB。")
        remaining -= entry.size
        // 部分打包工具会加上当前目录前缀，只规范排序用的名字，取页始终使用原始条目。
        val name = entry.name.removePrefix("./")
        if (!entry.isDirectory && isPage(name)) pages += naturalKey(name) to entry
    }
    if (pages.isEmpty()) throw ComicProblem("压缩包中没有 JPG、PNG 或 WebP 图片。")
    pages.sortWith(compareBy({ it.first }, { it.second.name.length }, { it.second.name }))
    return pages.map { it.second }
}

private fun isPage(name: String): Boolean {
    if (name.length > 512 || ':' in name || '\\' in name || '\u0000' in name) return false
    if (name.substringAfterLast('.', "").lowercase() !in imageExtensions) return false
    return name.split('/').none { it.isEmpty() || it.startsWith('.') || it == "__MACOSX" }
}

/** 每段数字按有效位数再按字面值比较，章节名和页名中的长数字都不会溢出。 */
private fun naturalKey(name: String): String = digits.replace(name.lowercase()) { run ->
    val number = run.value.trimStart('0')
    number.length.toString().padStart(3, '0') + number
}
