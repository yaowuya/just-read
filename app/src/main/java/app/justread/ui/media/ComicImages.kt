package app.justread.ui.media

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import android.media.ExifInterface
import android.net.Uri
import android.os.CancellationSignal
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference

/** 只打开选择器授予的内容流。副本归页面协程所有，返回、重试和加载中断都会在后台清理。 */
internal suspend fun holdComic(context: Context, uri: Uri, show: (ComicArchive) -> Unit): Unit =
    withContext(Dispatchers.IO) {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT || uri.authority.isNullOrBlank()) {
            throw ComicProblem("请从系统文件中选择本地漫画。")
        }
        val signal = CancellationSignal()
        // 打开时通知文件提供器，拿到描述符后直接关闭它，避免管道读取忽略线程中断。
        val pending = AtomicReference<Closeable?>(Closeable { signal.cancel() })
        val cancelOpen = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                pending.getAndSet(null)?.close()
            }
        }
        var archive: ComicArchive? = null
        try {
            runInterruptible {
                val descriptor = context.contentResolver.openAssetFileDescriptor(uri, "r", signal)
                    ?: throw ComicProblem("无法打开文件，请重新选择漫画。")
                descriptor.use { file ->
                    pending.set(file)
                    ensureActive()
                    file.createInputStream().use { input ->
                        archive = ComicArchive.open(context.cacheDir, input, file.length) { ensureActive() }
                    }
                }
            }
            pending.set(null)
            cancelOpen.cancel()
            withContext(Dispatchers.Main.immediate) { show(checkNotNull(archive)) }
            awaitCancellation()
        } finally {
            cancelOpen.cancel()
            archive?.close()
        }
    }

// 滑动时两页可能同时进入组合，串行解压和解码以限制编码缓冲区的峰值。
private val pageDecoder = Dispatchers.IO.limitedParallelism(1)

/** 先沿原图水平方向镜像，再绕图片中心顺时针旋转。 */
internal data class ComicOrientation(val degrees: Int, val mirrorX: Boolean = false) {
    /** 四分之一圈的旋转会交换宽高，采样、适宽和拖动共用此方向。 */
    fun displaySize(width: Int, height: Int): IntSize =
        if (degrees == 90 || degrees == 270) IntSize(height, width) else IntSize(width, height)
}

/** 将 JPEG 的 EXIF 方向转换为绘制变换，缺失或未知值按原图显示。 */
internal fun comicOrientation(tag: Int): ComicOrientation = when (tag) {
    ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> ComicOrientation(0, true)
    ExifInterface.ORIENTATION_ROTATE_180 -> ComicOrientation(180)
    ExifInterface.ORIENTATION_FLIP_VERTICAL -> ComicOrientation(180, true)
    ExifInterface.ORIENTATION_TRANSPOSE -> ComicOrientation(270, true)
    ExifInterface.ORIENTATION_ROTATE_90 -> ComicOrientation(90)
    ExifInterface.ORIENTATION_TRANSVERSE -> ComicOrientation(90, true)
    ExifInterface.ORIENTATION_ROTATE_270 -> ComicOrientation(270)
    else -> ComicOrientation(0)
}

private fun jpegOrientation(bytes: ByteArray): ComicOrientation = try {
    bytes.inputStream().use { input ->
        val exif = ExifInterface(input)
        comicOrientation(exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL))
    }
} catch (_: IOException) {
    // 元数据不完整时仍交由 BitmapFactory 判断像素能否解码。
    ComicOrientation(0)
}

/** 只保留一份采样位图，旋转和镜像在绘制时完成。 */
internal class ComicImage(val bitmap: ImageBitmap, val orientation: ComicOrientation) {
    val size = orientation.displaySize(bitmap.width, bitmap.height)
}

/** 先读图片头，按阅读方向和可视区域采样，并检查解码器实际返回的内存占用。 */
internal suspend fun ComicArchive.decodePage(index: Int, viewport: IntSize): ComicImage = withContext(pageDecoder) {
    val bytes = readPage(index) { ensureActive() }
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    val orientation = when (options.outMimeType) {
        "image/jpeg" -> jpegOrientation(bytes)
        "image/png", "image/webp" -> ComicOrientation(0)
        else -> throw ComicProblem("无法识别这页图片，请翻到其他页。")
    }
    val size = orientation.displaySize(options.outWidth, options.outHeight)
    options.inSampleSize = comicSample(size.width, size.height, viewport.width, viewport.height)
    options.inJustDecodeBounds = false
    options.inScaled = false
    options.inPreferredConfig = Bitmap.Config.ARGB_8888
    options.inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
    ensureActive()
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        ?: throw ComicProblem("这页图片无法解码，可以翻到其他页。")
    if (bitmap.allocationByteCount > COMIC_BITMAP_BYTES || bitmap.width > 4096 || bitmap.height > 4096) {
        bitmap.recycle()
        throw ComicProblem("这页图片过大，可以翻到其他页。")
    }
    ComicImage(bitmap.asImageBitmap(), orientation)
}
