package app.duxludi

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipFile
import kotlin.math.sqrt

/** A guide made of pictures: PDF pages, comic pages or a single map. */
interface Pages : AutoCloseable {
    /** Width divided by height, per page. */
    val shapes: List<Float>
    fun draw(page: Int, width: Int): Bitmap?
}

/** Android refuses to draw bitmaps over 100 MB, so stay under 24 million pixels. */
private const val MAX_PIXELS = 24_000_000

/** Turns pages negative. Scanned paper is never quite white, so anything close to it becomes fully black. */
private val NEGATIVE = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
    -1.15f, 0f, 0f, 0f, 270f, 0f, -1.15f, 0f, 0f, 270f, 0f, 0f, -1.15f, 0f, 270f, 0f, 0f, 0f, 1f, 0f,
)))

class PdfPages(file: File) : Pages {
    private val pdf = PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY))
    override val shapes = List(pdf.pageCount) { i -> pdf.openPage(i).use { it.width.toFloat() / it.height } }

    override fun draw(page: Int, width: Int): Bitmap {
        val w = minOf(width, sqrt(MAX_PIXELS * shapes[page]).toInt())
        val bitmap = Bitmap.createBitmap(w, (w / shapes[page]).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.WHITE)
        pdf.openPage(page).use { it.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
        return bitmap
    }

    override fun close() = pdf.close()
}

class PicturePages(private val sources: List<() -> InputStream>, private val onClose: () -> Unit = {}) : Pages {
    private val sizes = sources.map { open ->
        BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { o -> open().use { BitmapFactory.decodeStream(it, null, o) } }
            .let { it.outWidth to it.outHeight }
    }
    override val shapes = sizes.map { (w, h) -> if (w > 0 && h > 0) w.toFloat() / h else 1f }

    override fun draw(page: Int, width: Int): Bitmap? {
        val (w, h) = sizes[page]
        if (w <= 0) return null
        var sample = 1
        while (w / (sample * 2) >= width || w.toLong() / sample * (h / sample) > MAX_PIXELS) sample *= 2
        return sources[page]().use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
    }

    override fun close() = onClose()

    companion object {
        private val PICTURE = Regex(""".*\.(jpe?g|png|webp|gif|bmp)$""", RegexOption.IGNORE_CASE)

        fun comic(file: File): PicturePages {
            val zip = ZipFile(file)
            val pages = zip.entries().asSequence().filter { !it.isDirectory && PICTURE.matches(it.name) && "__MACOSX" !in it.name }
                .sortedWith { a, b -> naturalOrder(a.name, b.name) }.toList()
            return PicturePages(pages.map { { zip.getInputStream(it) } }) { zip.close() }
        }

        /** Orders "page2" before "page10". */
        fun naturalOrder(a: String, b: String): Int {
            val parts = Regex("""\d+|\D+""")
            val x = parts.findAll(a.lowercase()).map { it.value }.toList()
            val y = parts.findAll(b.lowercase()).map { it.value }.toList()
            for (i in 0 until minOf(x.size, y.size)) {
                val numbers = x[i][0].isDigit() && y[i][0].isDigit()
                val c = if (numbers) x[i].toBigInteger().compareTo(y[i].toBigInteger()) else x[i].compareTo(y[i])
                if (c != 0) return c
            }
            return x.size - y.size
        }
    }
}

@Composable
fun PageReader(guide: Guide, state: ReaderState, onTap: () -> Unit) {
    val lock = remember(guide.id) { Mutex() }
    var pages by remember(guide.id) { mutableStateOf<Pages?>(null) }
    LaunchedEffect(guide.id) {
        pages = withContext(Dispatchers.IO) {
            val file = Library.guideFile(guide)
            try {
                when (guide.kind) {
                    Kind.PDF -> PdfPages(file)
                    Kind.COMIC -> PicturePages.comic(file)
                    else -> PicturePages(listOf { file.inputStream() })
                }.takeIf { it.shapes.isNotEmpty() }
            } catch (e: IOException) {
                null
            } catch (e: SecurityException) { // A PDF with a password.
                null
            }
        }
        if (pages == null) state.error = tr("This file could not be opened. It may be damaged or need a password.")
    }
    val open = pages
    if (open == null) {
        if (state.error == null) Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val closer = rememberCoroutineScope()
    DisposableEffect(open) {
        // Wait for a page that is still being drawn.
        onDispose { Thread { kotlinx.coroutines.runBlocking { lock.withLock { open.close() } } }.start() }
    }

    var zoom by remember { mutableFloatStateOf(1f) }
    val list = rememberLazyListState(state.position.toInt().coerceIn(0, open.shapes.lastIndex))
    val across = rememberScrollState()
    LaunchedEffect(open) {
        fun height(page: Int) = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == page }?.size ?: 0
        state.contents = if (open.shapes.size > 1) open.shapes.indices.map { Entry(tr("Page {0}", it + 1), 0, it.toFloat()) } else emptyList()
        state.scroll = { list.animateScrollBy(it * list.layoutInfo.viewportSize.height) }
        state.drift = { list.scrollBy(it * list.layoutInfo.viewportSize.height) }
        state.goTo = {
            list.scrollToItem(it.toInt().coerceIn(0, open.shapes.lastIndex))
            list.scrollToItem(it.toInt().coerceIn(0, open.shapes.lastIndex), ((it % 1f) * height(it.toInt())).toInt())
        }
        if (state.position % 1f > 0f) {
            snapshotFlow { height(state.position.toInt()) }.first { it > 0 }
            state.goTo(state.position)
        }
        snapshotFlow { Triple(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset, list.canScrollForward) }.collect { (page, offset, more) ->
            state.position = page + (offset.toFloat() / height(page).coerceAtLeast(1)).coerceIn(0f, 0.999f)
            state.progress = if (more) state.position / open.shapes.size else 1f
        }
    }

    BoxWithConstraints(
        Modifier.fillMaxSize().pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.changes.count { it.pressed } >= 2) {
                        val before = zoom
                        zoom = (zoom * event.calculateZoom()).coerceIn(1f, 8f)
                        val grown = zoom / before
                        val centre = event.calculateCentroid(useCurrent = false)
                        // Keep the point between the fingers where it is.
                        if (grown != 1f && centre.x.isFinite()) closer.launch {
                            across.scrollTo(((across.value + centre.x) * grown - centre.x).toInt())
                            list.scrollToItem(list.firstVisibleItemIndex, ((list.firstVisibleItemScrollOffset + centre.y) * grown - centre.y).toInt().coerceAtLeast(0))
                        }
                        val pan = event.calculatePan()
                        across.dispatchRawDelta(-pan.x)
                        list.dispatchRawDelta(-pan.y)
                        event.changes.forEach { it.consume() }
                    }
                } while (event.changes.any { it.pressed })
            }
        }.pointerInput(Unit) { detectTapGestures(onDoubleTap = { if (!state.markup.on) zoom = if (zoom > 1.1f) 1f else 2.5f }) { if (!state.markup.on) onTap() } },
    ) {
        val width = maxWidth * zoom
        val pixels = with(LocalDensity.current) { maxWidth.toPx() }
        // Redraw in steps, so a pinch does not redraw the page on every frame.
        val sharpness = if (zoom <= 1.05f) 1f else if (zoom <= 2f) 2f else if (zoom <= 4f) 4f else 8f
        Box(Modifier.fillMaxSize().horizontalScroll(across)) {
            LazyColumn(state = list, modifier = Modifier.width(width).fillMaxHeight()) {
                items(open.shapes.size) { page ->
                    val bitmap by produceState<Bitmap?>(null, page, sharpness) {
                        value = withContext(Dispatchers.IO) { lock.withLock { open.draw(page, (pixels * sharpness).toInt()) } }
                    }
                    Box(Modifier.fillMaxWidth().padding(bottom = 6.dp).aspectRatio(open.shapes[page]), Alignment.Center) {
                        bitmap?.let { Image(it.asImageBitmap(), tr("Page {0}", page + 1), Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds, colorFilter = if (guide.darkPages) NEGATIVE else null) }
                        MarkLayer(guide.id, page, state.markup)
                    }
                }
            }
        }
    }
}
