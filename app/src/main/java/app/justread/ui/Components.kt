package app.justread.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.justread.R
import app.justread.domain.Book
import app.justread.reader.localProgress
import app.justread.ui.theme.CardRadius
import java.util.Locale

private val coverTones = listOf(
    Color(0xFFD1CABC) to Color(0xFF49473E),
    Color(0xFFC6B8AE) to Color(0xFF514940),
    Color(0xFFC4CCCB) to Color(0xFF414A4B),
    Color(0xFFCCC8CE) to Color(0xFF4B4650),
    Color(0xFFD5CBBB) to Color(0xFF554A3C),
    Color(0xFFCAD1C6) to Color(0xFF414A3E),
)

@Composable
fun BookCover(book: Book, modifier: Modifier = Modifier, aspectRatio: Float = 2f / 3f) {
    val colorIndex = when (book.id) {
        "cihua" -> 0
        "dushu_honglou" -> 1
        "dushu_xiyou", "zh_189169" -> 2
        "dushu_sanguo", "zh_957220" -> 3
        "zh_672340" -> 4
        else -> book.coverStyle.mod(coverTones.size)
    }
    val (paper, ink) = coverTones[colorIndex]
    val context = LocalContext.current
    // Keep the scheme-B typographic cover until the user explicitly refreshes a network image.
    if (book.remote && book.coverRevision != 0L) {
        val cover = androidx.compose.runtime.produceState<android.graphics.Bitmap?>(null, book.coverUrl, book.coverRevision) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val target = app.justread.data.coverFile(java.io.File(context.filesDir, "library"), book)
                try { target?.readFully()?.let { app.justread.data.decodeCover(it) } } catch (_: java.io.IOException) { null }
            }
        }.value
        if (cover != null) {
            androidx.compose.foundation.Image(cover.asImageBitmap(), null,
                modifier.aspectRatio(aspectRatio).clip(RoundedCornerShape(4.dp)), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            return
        }
    }
    val assets = context.assets
    val serif = remember(assets) { FontFamily(Font(path = "fonts/NotoSerifSC-Regular.otf", assetManager = assets)) }
    BoxWithConstraints(
        modifier.aspectRatio(aspectRatio)
            .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 5.dp, bottomStart = 3.dp, bottomEnd = 5.dp))
            .background(paper)
            .clearAndSetSemantics {},
    ) {
        val coverWidth = maxWidth.value
        val fullCover = coverWidth >= 68
        Canvas(Modifier.fillMaxSize()) {
            val faintInk = ink.copy(alpha = 0.14f)
            val unit = size.width / 100f
            drawLine(faintInk, Offset(5 * unit, 0f), Offset(5 * unit, size.height), strokeWidth = unit)
            when (colorIndex) {
                1 -> {
                    val center = Offset(size.width - 25 * unit, size.height - 59 * unit)
                    rotate(-45f, pivot = center) {
                        repeat(2) { i ->
                            val y = center.y + (if (i == 0) -35 else 35) * unit
                            drawLine(faintInk, Offset(center.x - 80 * unit, y), Offset(center.x + 80 * unit, y), unit)
                            val inset = if (i == 0) 12 else 25
                            val radii = Offset((80 - inset) * unit, (34 - inset) * unit)
                            drawOval(faintInk, center - radii, Size(2 * radii.x, 2 * radii.y), style = Stroke(unit))
                        }
                    }
                }
                2 -> {
                    val center = Offset(size.width * .8f, size.height * .932f)
                    rotate(45f, pivot = center) {
                        repeat(3) { i ->
                            val side = size.width * (1.58f - i * .25f)
                            drawRect(faintInk, center - Offset(side / 2f, side / 2f), Size(side, side), style = Stroke(unit))
                        }
                    }
                }
                else -> {
                    val small = size.width < 80.dp.toPx()
                    val center = if (small) Offset(size.width * .87f, size.height * .92f)
                        else Offset(size.width - 17.5f * unit, size.height - 34.5f * unit)
                    repeat(3) { i ->
                        val radius = if (small) 63f - i * 17.5f else 57f - i * 12.5f
                        drawCircle(faintInk, radius * unit, center, style = Stroke(unit))
                    }
                }
            }
        }
        val verticalTitle = book.id == "dushu_honglou" && fullCover
        Column(Modifier.fillMaxSize().padding((coverWidth * .09f).dp)) {
            if (fullCover) {
                Text("ZHI KAN SHU / SELECTED", color = ink, fontSize = (coverWidth * .036f).sp,
                    lineHeight = 6.sp, letterSpacing = .46.sp, maxLines = 1, overflow = TextOverflow.Clip)
                Spacer(Modifier.height((coverWidth * if (verticalTitle) .07f else .09f).dp))
            }
            val titleSize = when {
                coverWidth in 68f..77f -> 15f
                coverWidth >= 92f -> 20f
                else -> (coverWidth * .206f).coerceIn(9f, 19f)
            }
            val title = if (verticalTitle) book.title.toList().joinToString("\n") else book.title
            val titleWidth = if (fullCover && !verticalTitle && book.title.all { it.code in 0x3400..0x9fff })
                Modifier.widthIn(max = (titleSize * 4f).dp) else Modifier
            Text(
                title,
                Modifier.align(if (verticalTitle) Alignment.End else Alignment.Start).then(titleWidth),
                fontFamily = serif, color = ink, fontSize = titleSize.sp, lineHeight = (titleSize * if (verticalTitle) 1.15f else 1.3f).sp,
                letterSpacing = 1.sp, fontWeight = FontWeight.SemiBold,
                maxLines = if (verticalTitle) 3 else 2, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height((coverWidth * if (verticalTitle) .05f else .06f).dp))
            Text(book.author, color = ink, fontSize = (coverWidth * .069f).coerceIn(5f, 9f).sp,
                lineHeight = 10.sp, letterSpacing = .4.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.weight(1f))
            if (fullCover) Text("LITERATURE / 阅读", color = ink, fontSize = (coverWidth * .036f).sp,
                lineHeight = 6.sp, letterSpacing = .45.sp, maxLines = 1)
        }
    }
}

fun progressInBook(book: Book): Float {
    if (book.finished) return 1f
    val chapter = book.chapters.getOrNull(book.chapterIndex) ?: return 0f
    val withinChapter = book.chapterFraction ?: (book.paragraphIndex.toFloat() / chapter.paragraphCount.coerceAtLeast(1))
    book.localProgress(book.chapterIndex, withinChapter)?.let { return it }
    val catalogCount = book.tocCount.takeIf { it > 0 } ?: book.chapters.size.coerceAtLeast(1)
    return ((book.chapterIndex + withinChapter.coerceIn(0f, 1f)) / catalogCount).coerceIn(0f, 1f)
}

fun shelfStatus(book: Book): String = when {
    book.metadataOnly -> "已收录目录"
    book.finished -> "已读完"
    book.lastOpenedAt == null -> "还未开始"
    else -> "已读 ${String.format(Locale.ROOT, "%.1f", progressInBook(book) * 100)}%"
}

@Composable
fun BookRow(book: Book, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BookCover(book, Modifier.width(58.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(book.author, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(shelfStatus(book), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DesignIcon(R.drawable.ic_design_chevron_right, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun DesignIcon(@DrawableRes icon: Int, modifier: Modifier = Modifier, label: String? = null, tint: Color = MaterialTheme.colorScheme.onSurface) {
    Icon(painterResource(icon), label, modifier.size(22.dp), tint = tint)
}

@Composable
fun IconAction(@DrawableRes icon: Int, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) { DesignIcon(icon, label = label) }
}

@Composable
fun TaskHeading(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconAction(R.drawable.ic_design_back, "返回", onBack)
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.titleMedium)
}

@Composable
fun QuietCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(CardRadius), color = MaterialTheme.colorScheme.surfaceVariant, content = content)
}

@Composable
fun DesignRow(@DrawableRes icon: Int, title: String, summary: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(42.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
            DesignIcon(icon)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (summary.isNotBlank()) Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DesignIcon(R.drawable.ic_design_chevron_right, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
