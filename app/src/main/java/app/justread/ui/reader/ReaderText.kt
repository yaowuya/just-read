package app.justread.ui.reader

import android.content.Context
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.graphics.withTranslation
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import app.justread.reader.PageSelection
import app.justread.reader.PageSlice
import app.justread.reader.paragraphGap

/** Native font assets shipped in `assets/fonts`; 黑体 uses the system face. Loaded once per process. */
object ReaderFonts {
    private val cache = mutableMapOf<String, Typeface>()

    const val SERIF = "fonts/NotoSerifSC-Regular.otf"

    /**
     * 黑体用系统字体，与本机其它应用一致；宋体仍用随包的 Noto Serif SC。
     * 资产读取是阻塞的，调用方应放到主线程之外。
     */
    fun load(context: Context, serif: Boolean): Typeface {
        if (!serif) return Typeface.SANS_SERIF
        return synchronized(cache) {
            cache.getOrPut(SERIF) { Typeface.createFromAsset(context.applicationContext.assets, SERIF) }
        }
    }
}

/**
 * Builds the exact `StaticLayout` that is both measured for pagination and
 * drawn on screen, so a page never shows more or less than it was measured
 * for. Line height follows the Compose meaning of `lineHeight` (a fixed pixel
 * height per line) rather than a multiple of the font's own metrics.
 */
class ReaderTypesetter(
    typeface: Typeface,
    val fontSizePx: Float,
    val lineHeightPx: Float,
    val width: Int,
    bold: Boolean,
) {
    private val base = TextPaint().apply {
        isAntiAlias = true
        textSize = fontSizePx
        this.typeface = if (bold) Typeface.create(typeface, Typeface.BOLD) else typeface
        letterSpacing = if (fontSizePx > 0f) 0.15f / fontSizePx else 0f
    }
    private val natural = base.fontMetricsInt.let { (it.descent - it.ascent).coerceAtLeast(1).toFloat() }
    private val spacingAdd = (lineHeightPx - natural).coerceAtLeast(0f)
    private val spacingMult = if (spacingAdd > 0f) 1f else (lineHeightPx / natural).coerceAtLeast(0.5f)

    private val firstLineMargins = intArrayOf(
        (2 * fontSizePx).toInt().coerceIn(0, (width - fontSizePx.toInt()).coerceAtLeast(0)), 0,
    )

    fun layout(text: String, indent: Boolean, color: Int = android.graphics.Color.BLACK): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, TextPaint(base).apply { this.color = color }, width.coerceAtLeast(1))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(spacingAdd, spacingMult)
            .setIncludePad(false)
            .apply {
                // Keep the margin out of justification and use natural word spacing on narrow Latin lines.
                if (indent) setIndents(firstLineMargins, null)
                if (android.os.Build.VERSION.SDK_INT >= 35 && text.take(64).any { it in '一'..'鿿' }) {
                    setJustificationMode(android.graphics.text.LineBreaker.JUSTIFICATION_MODE_INTER_CHARACTER)
                }
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_HIGH_QUALITY)
                }
            }
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .build()

    // StaticLayout omits leading on its last line. CSS line boxes include that space on
    // every line, so measuring, painting, tap coordinates and scroll items must agree.
    val leading = (spacingAdd + .5f).toInt()
    fun heightOf(text: String, indent: Boolean): Int = if (text.isEmpty()) 0 else layout(text, indent).height + leading
}

/** A slice with its measured layout and its vertical place on the page. */
class PlacedSlice(
    val slice: PageSlice,
    val layout: StaticLayout,
    val top: Int,
) {
    val bottom: Int get() = top + layout.height

    fun layoutOffset(paragraphOffset: Int): Int =
        (paragraphOffset - slice.start).coerceIn(0, slice.length)

    fun paragraphOffset(layoutOffset: Int): Int =
        slice.start + layoutOffset.coerceIn(0, slice.length)

    /** Paragraph offset of the character boundary nearest to a point in page coordinates. */
    fun locate(point: Offset): Int {
        if (layout.lineCount <= 0) return slice.start
        val y = (point.y - top).coerceIn(0f, (layout.height - 1).coerceAtLeast(0).toFloat())
        val line = layout.getLineForVertical(y.toInt()).coerceIn(0, layout.lineCount - 1)
        val x = point.x.coerceIn(0f, layout.width.toFloat())
        return paragraphOffset(layout.getOffsetForHorizontal(line, x))
    }
}

fun placeSlices(
    typesetter: ReaderTypesetter,
    slices: List<PageSlice>,
    gapPx: Int,
    color: Int,
): List<PlacedSlice> {
    val placed = mutableListOf<PlacedSlice>()
    var top = 0
    slices.forEachIndexed { index, slice ->
        val layout = typesetter.layout(slice.text, slice.indent, color)
        top += paragraphGap(index, slice.start, gapPx)
        placed += PlacedSlice(slice, layout, top + typesetter.leading / 2)
        top += layout.height + typesetter.leading
    }
    return placed
}

/** A point of a long press, resolved to a slice and a paragraph offset. */
data class Located(val slice: Int, val offset: Int)

private fun DrawScope.drawSlices(
    placed: List<PlacedSlice>,
    tones: ReaderTones,
    marks: Map<Int, List<MarkHighlight>>,
    selection: PageSelection?,
) {
    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        val wash = android.graphics.Paint().apply { isAntiAlias = true }
        placed.forEachIndexed { index, item ->
            val layout = item.layout
            for (highlight in marks[item.slice.paragraphIndex].orEmpty()) {
                val part = highlight.clip(item.slice.start, item.slice.end) ?: continue
                val path = android.graphics.Path()
                layout.getSelectionPath(item.layoutOffset(part.first), item.layoutOffset(part.last + 1), path)
                wash.color = highlight.color.toArgb()
                native.withTranslation(y = item.top.toFloat()) { drawPath(path, wash) }
            }
            if (selection != null && !selection.empty && index in selection.startSlice..selection.endSlice) {
                val from = if (index == selection.startSlice) item.layoutOffset(selection.start) else 0
                val to = if (index == selection.endSlice) item.layoutOffset(selection.end) else layout.text.length
                wash.color = tones.selection.toArgb()
                for (line in 0 until layout.lineCount) {
                    val lineStart = layout.getLineStart(line)
                    val lineEnd = layout.getLineEnd(line)
                    val a = maxOf(from, lineStart)
                    val b = minOf(to, lineEnd)
                    if (a >= b) continue
                    val left = layout.getPrimaryHorizontal(a)
                    val right = if (b == lineEnd) layout.getLineRight(line) else layout.getPrimaryHorizontal(b)
                    native.drawRect(
                        left,
                        (item.top + layout.getLineTop(line)).toFloat(),
                        right,
                        (item.top + layout.getLineBottom(line)).toFloat(),
                        wash,
                    )
                }
            }
            // Layout.draw keeps the layout's own paints (typeface, size, ink).
            native.withTranslation(y = item.top.toFloat()) { layout.draw(this) }
        }
    }
}

/** Measures and places one page once per typesetter, gap and ink. */
@Composable
fun rememberPlaced(
    typesetter: ReaderTypesetter,
    slices: List<PageSlice>,
    gapPx: Int,
    ink: Color,
): List<PlacedSlice> = remember(slices, typesetter, gapPx, ink) {
    placeSlices(typesetter, slices, gapPx, ink.toArgb())
}

/**
 * Draws one measured page (or one scrolled paragraph) and turns gestures into
 * reader events: a tap reports its horizontal and vertical fractions, a long press reports
 * the character under the finger and follows a drag. A retained page remains
 * readable to accessibility services even while its gestures are disabled.
 */
@Composable
fun ReaderPageCanvas(
    placed: List<PlacedSlice>,
    tones: ReaderTones,
    marks: Map<Int, List<MarkHighlight>>,
    selection: PageSelection?,
    description: String,
    onTap: (Float, Float) -> Unit,
    onLongPress: (Located) -> Unit,
    onDrag: (Located) -> Unit,
    onLongPressEnd: () -> Unit,
    onLongPressCancel: () -> Unit,
    modifier: Modifier = Modifier,
    interactive: Boolean = true,
) {
    fun locate(point: Offset): Located {
        if (placed.isEmpty()) return Located(0, 0)
        val index = placed.indexOfFirst { point.y < it.bottom }.let { if (it < 0) placed.lastIndex else it }
        return Located(index, placed[index].locate(point))
    }
    val pageText = remember(placed) { AnnotatedString(placed.joinToString("\n") { it.slice.text }) }
    val tap by rememberUpdatedState(onTap)
    val start by rememberUpdatedState(onLongPress)
    val drag by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onLongPressEnd)
    val cancel by rememberUpdatedState(onLongPressCancel)
    Canvas(
        modifier
            .semantics {
                text = pageText
                if (description.isNotEmpty()) stateDescription = description
                if (interactive) onClick("显示或收起阅读工具") { tap(0.5f, 0.5f); true }
            }
            .pointerInput(placed, interactive) {
                if (!interactive) return@pointerInput
                detectTapGestures { offset ->
                    tap(offset.x / size.width.coerceAtLeast(1), offset.y / size.height.coerceAtLeast(1))
                }
            }
            .pointerInput(placed, interactive) {
                if (!interactive) return@pointerInput
                detectDragGesturesAfterLongPress(
                    onDragStart = { offset -> start(locate(offset)) },
                    onDrag = { change, _ -> drag(locate(change.position)) },
                    onDragEnd = { end() },
                    onDragCancel = { cancel() },
                )
            },
    ) {
        drawSlices(placed, tones, marks, selection)
    }
}
