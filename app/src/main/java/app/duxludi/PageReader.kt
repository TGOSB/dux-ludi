package app.duxludi

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipFile
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A guide made of pictures: PDF pages, comic pages or a single map. */
interface Pages : AutoCloseable {
    /** Width divided by height, per page. */
    val shapes: List<Float>
    fun draw(page: Int, width: Int): Bitmap?
    /** Draws only [part] of a page, given in fractions of it, about [width] pixels wide. Null if this kind of picture can't. */
    fun drawPart(page: Int, part: Rect, width: Int): Bitmap?
}

/** Android refuses to draw bitmaps over 100 MB, so stay under 24 million pixels. */
private const val MAX_PIXELS = 24_000_000

private fun shape(w: Int, h: Int) = (w.toFloat() / h.coerceAtLeast(1)).coerceIn(0.01f, 100f)

/** How far a page [width] pixels wide can be zoomed. Compose closes the app over views past these sizes, which tall maps reach. */
fun mostZoom(width: Float, shapes: List<Float>): Float {
    val tallest = width / shapes.min()
    val narrow = minOf(8_000f / width, 250_000f / tallest)
    val wide = minOf(32_000f / width, 64_000f / tallest)
    return maxOf(narrow, wide).coerceIn(1f, 8f)
}

/** Turns pages negative. Scanned paper is never quite white, so anything close to it becomes fully black. */
private val NEGATIVE = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
    -1.15f, 0f, 0f, 0f, 270f, 0f, -1.15f, 0f, 0f, 270f, 0f, 0f, -1.15f, 0f, 270f, 0f, 0f, 0f, 1f, 0f,
)))

/** Measuring hundreds of pages takes seconds, so the sizes are kept beside the file for the next time. */
private fun measured(file: File, count: Int, measure: (Int) -> Pair<Int, Int>): List<Pair<Int, Int>> {
    val kept = File(file.path + ".sizes")
    if (kept.exists()) {
        val sizes = kept.readLines().mapNotNull { l -> l.split(' ').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 2 }?.let { it[0] to it[1] } }
        if (sizes.size == count) return sizes
    }
    return List(count, measure).also { all ->
        if (count > 20) try { SafeFile.write(kept, all.joinToString("\n") { "${it.first} ${it.second}" }) } catch (e: IOException) { } // A full disk. Measure again next time.
    }
}

class PdfPages(file: File) : Pages {
    private val pdf = PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY))
    override val shapes = measured(file, pdf.pageCount) { i ->
        // One damaged page shouldn't keep the rest of the book closed. It shows as an empty sheet.
        try { pdf.openPage(i).use { it.width to it.height } } catch (e: RuntimeException) { 210 to 297 } catch (e: IOException) { 210 to 297 }
    }.map { (w, h) -> shape(w, h) }

    override fun draw(page: Int, width: Int): Bitmap {
        val w = minOf(width, sqrt(MAX_PIXELS * shapes[page]).toInt()).coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(w, (w / shapes[page]).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.WHITE)
        pdf.openPage(page).use { it.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
        return bitmap
    }

    override fun drawPart(page: Int, part: Rect, width: Int): Bitmap {
        val whole = width / part.width
        val bitmap = Bitmap.createBitmap(width, (whole / shapes[page] * part.height).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.WHITE)
        pdf.openPage(page).use {
            val place = Matrix().apply {
                setScale(whole / it.width, whole / shapes[page] / it.height)
                postTranslate(-part.left * whole, -part.top * whole / shapes[page])
            }
            it.render(bitmap, null, place, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        }
        return bitmap
    }

    override fun close() = pdf.close()
}

class PicturePages(file: File, private val sources: List<() -> InputStream>, private val onClose: () -> Unit = {}) : Pages {
    private val sizes = measured(file, sources.size) { i ->
        BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { o ->
            try { sources[i]().use { BitmapFactory.decodeStream(it, null, o) } } catch (e: IOException) { o.outWidth = 0 }
        }.let { it.outWidth to it.outHeight }
    }
    override val shapes = sizes.map { (w, h) -> if (w > 0 && h > 0) shape(w, h) else 1f }

    override fun draw(page: Int, width: Int): Bitmap? {
        val (w, h) = sizes[page]
        if (w <= 0) return null
        var sample = 1
        while (w / (sample * 2) >= width * 2 || w.toLong() / sample * (h / sample) > MAX_PIXELS) sample *= 2
        return sources[page]().use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }?.apply { setHasMipMap(true) }
    }

    private var cutter: Pair<Int, BitmapRegionDecoder?>? = null

    override fun drawPart(page: Int, part: Rect, width: Int): Bitmap? {
        val (w, h) = sizes[page]
        if (cutter?.first != page) {
            cutter?.second?.recycle()
            @Suppress("DEPRECATION")
            cutter = page to try { sources[page]().use { BitmapRegionDecoder.newInstance(it, false) } } catch (e: IOException) { null } // GIF and BMP.
        }
        val from = cutter?.second ?: return null
        val area = android.graphics.Rect((part.left * w).toInt(), (part.top * h).toInt(), (part.right * w).toInt().coerceIn(1, w), (part.bottom * h).toInt().coerceIn(1, h))
        var sample = 1
        // Sampling skips pixels, which would drop thin lines on a map. So keep twice the detail and let the drawing average it.
        while (area.width() / (sample * 2) >= width * 2) sample *= 2
        return from.decodeRegion(area, BitmapFactory.Options().apply { inSampleSize = sample })?.apply { setHasMipMap(true) }
    }

    override fun close() {
        cutter?.second?.recycle()
        onClose()
    }

    companion object {
        private val PICTURE = Regex(""".*\.(jpe?g|png|webp|gif|bmp)$""", RegexOption.IGNORE_CASE)

        /** Older comics don't always store their file names as UTF-8. */
        private fun open(file: File) = try { ZipFile(file) } catch (e: IOException) { ZipFile(file, Charsets.ISO_8859_1) } catch (e: IllegalArgumentException) { ZipFile(file, Charsets.ISO_8859_1) }

        private fun pictures(zip: ZipFile) = zip.entries().asSequence().filter { !it.isDirectory && isPicture(it.name) }

        /** Whether [path] in a comic is a page. Macs add hidden files that only look like one. */
        fun isPicture(path: String) = PICTURE.matches(path) && "__MACOSX" !in path && !path.substringAfterLast('/').startsWith("._")

        fun hasPictures(file: File) = open(file).use { pictures(it).any() }

        fun comic(file: File): PicturePages {
            val zip = open(file)
            val pages = pictures(zip).sortedWith { a, b -> naturalOrder(a.name, b.name) }.toList()
            return PicturePages(file, pages.map { { zip.getInputStream(it) } }) { zip.close() }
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

/** One damaged page, or one too big for the memory left, stays blank instead of closing the app. */
private fun drawn(width: Int, draw: (Int) -> Bitmap?): Bitmap? = try {
    draw(width)
} catch (e: IOException) {
    null
} catch (e: RuntimeException) { // PdfRenderer reports damage this way.
    null
} catch (e: OutOfMemoryError) {
    if (width > 1500) drawn(width / 2, draw) else null
}

/** The visible part of a zoomed page, drawn sharply over the page itself. */
private class Detail(val part: Rect, val picture: ImageBitmap)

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
                    else -> PicturePages(file, listOf { file.inputStream() })
                }.takeIf { it.shapes.isNotEmpty() }
            } catch (e: IOException) {
                null
            } catch (e: RuntimeException) { // A PDF with a password, or one too damaged to list its pages.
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
    var most by remember { mutableFloatStateOf(8f) }
    val details = remember(open) { mutableStateMapOf<Int, Detail>() }
    /** Draw whole pages at every zoom, because this file's pages can't be drawn in parts. */
    var whole by remember(open) { mutableStateOf(false) }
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

    /** Zooms to [to] and keeps the point at [centre] where it is. */
    fun zoomTo(to: Float, centre: Offset) {
        val before = zoom
        zoom = to.coerceIn(1f, most)
        val grown = zoom / before
        if (grown != 1f && centre.x.isFinite()) closer.launch {
            withFrameNanos {} // The page has to grow before it can scroll that far.
            across.scrollTo(((across.value + centre.x) * grown - centre.x).toInt())
            list.scrollToItem(list.firstVisibleItemIndex, ((list.firstVisibleItemScrollOffset + centre.y) * grown - centre.y).toInt().coerceAtLeast(0))
        }
    }

    BoxWithConstraints(
        Modifier.fillMaxSize().pointerInput(open) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.changes.count { it.pressed } >= 2) {
                        val before = zoom
                        zoom = (zoom * event.calculateZoom()).coerceIn(1f, most)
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
        }.pointerInput(open) { detectTapGestures(onDoubleTap = { if (!state.markup.on) zoomTo(if (zoom > 1.1f) 1f else 2.5f, it) }) { if (!state.markup.on) onTap() } },
    ) {
        val width = maxWidth * zoom
        val pixels = with(LocalDensity.current) { maxWidth.toPx() }
        LaunchedEffect(open, pixels) { most = mostZoom(pixels, open.shapes); zoom = zoom.coerceAtMost(most) }
        // Redraw in steps, so a pinch does not redraw the page on every frame.
        val sharpness = if (zoom <= 1.05f) 1f else if (zoom <= 2f || !whole) 2f else if (zoom <= 4f) 4f else 8f
        val high = with(LocalDensity.current) { maxHeight.toPx() }
        LaunchedEffect(open, pixels, high) {
            snapshotFlow { listOf(zoom, across.value, list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset) }.collectLatest {
                if (zoom <= 1.05f || whole) return@collectLatest details.clear()
                delay(120) // Wait for the fingers to rest.
                val wide = pixels * zoom
                val seen = list.layoutInfo.visibleItemsInfo.map { it.index to it.offset }
                details.keys.retainAll(seen.map { it.first }.toSet())
                for ((page, offset) in seen) {
                    val tall = wide / open.shapes[page]
                    val part = Rect((across.value / wide).coerceIn(0f, 1f), (-offset / tall).coerceIn(0f, 1f), ((across.value + pixels) / wide).coerceIn(0f, 1f), ((high - offset) / tall).coerceIn(0f, 1f))
                    if (part.width <= 0f || part.height <= 0f) continue
                    val picture = withContext(Dispatchers.IO) { lock.withLock { drawn((part.width * wide).toInt().coerceAtLeast(1)) { open.drawPart(page, part, it) } } }
                    if (picture == null) { whole = true; break }
                    details[page] = Detail(part, picture.asImageBitmap())
                }
            }
        }
        Box(Modifier.fillMaxSize().horizontalScroll(across)) {
            LazyColumn(state = list, modifier = Modifier.width(width).fillMaxHeight()) {
                items(open.shapes.size) { page ->
                    val bitmap by produceState<Bitmap?>(null, page, sharpness) {
                        value = withContext(Dispatchers.IO) { lock.withLock { drawn((pixels * sharpness).toInt()) { open.draw(page, it) } } }
                    }
                    Box(Modifier.fillMaxWidth().padding(bottom = 6.dp).aspectRatio(open.shapes[page]), Alignment.Center) {
                        bitmap?.let { Image(it.asImageBitmap(), tr("Page {0}", page + 1), Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds, colorFilter = if (guide.darkPages) NEGATIVE else null) }
                        details[page]?.let { d ->
                            Canvas(Modifier.fillMaxSize()) {
                                drawImage(
                                    d.picture, dstOffset = IntOffset((d.part.left * size.width).roundToInt(), (d.part.top * size.height).roundToInt()),
                                    dstSize = IntSize((d.part.width * size.width).roundToInt(), (d.part.height * size.height).roundToInt()), colorFilter = if (guide.darkPages) NEGATIVE else null,
                                )
                            }
                        }
                        MarkLayer(guide.id, page, state.markup)
                    }
                }
            }
        }
    }
}
