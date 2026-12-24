package app.duxludi

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

@Composable
fun TextReader(guide: Guide, state: ReaderState, onTap: () -> Unit) {
    val text by produceState<TextGuide?>(null, guide.id) {
        try {
            value = withContext(Dispatchers.IO) {
                TextGuide(TextGuide.decode(Library.guideFile(guide).readBytes())).also { it.reflowed }
            }
        } catch (e: IOException) {
            state.error = tr("This guide's file could not be read.")
        } catch (e: OutOfMemoryError) { // Hundreds of megabytes of text. Without this the app would close.
            state.error = tr("This guide's file could not be read.")
        }
    }
    val loaded = text
    if (loaded == null) {
        if (state.error == null) Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        return
    }
    LaunchedEffect(loaded) { state.contents = loaded.sections.map { Entry(it.title, it.level, it.line.toFloat()) } }
    LaunchedEffect(loaded) { state.passages = { withContext(Dispatchers.Default) { Ask.passages(loaded) } } }
    val interpreter = rememberInterpreter(guide, state, remember(loaded) { loaded.reflowed.filter { it.type == Block.Type.PARAGRAPH }.drop(3).take(40).joinToString(" ") { it.text } })
    LaunchedEffect(interpreter) {
        state.saveCopy = interpreter?.let { i ->
            {
                val translated = TextGuide.write(loaded.reflowed.mapIndexed { n, b ->
                    if (n % 10 == 0) state.notice = tr("Translating, {0}%", n * 100 / loaded.reflowed.size)
                    if (b.type == Block.Type.FIXED) b else b.copy(text = i.translate(b.text))
                })
                Library.addCopy(guide, Lang.nameOf(i.to), "guide.txt") { it.writeText(translated) }
            }
        }
    }
    // A fresh list per layout, opened at the line that was being read.
    androidx.compose.runtime.key(guide.reflow) { Lines(guide, loaded, state, interpreter, onTap) }
}

@Composable
private fun Lines(guide: Guide, text: TextGuide, state: ReaderState, interpreter: Interpreter?, onTap: () -> Unit) {
    val blocks = if (guide.reflow) text.reflowed else text.original
    fun indexOf(line: Float): Int = blocks.indexOfLast { it.line <= line.toInt() }.coerceAtLeast(0)
    val list = rememberLazyListState(remember { indexOf(state.position) })
    var query by remember { mutableStateOf(state.sought) }
    var hits by remember { mutableStateOf(emptyList<Int>()) }

    LaunchedEffect(blocks) {
        state.scroll = { list.animateScrollBy(it * list.layoutInfo.viewportSize.height) }
        state.drift = { list.scrollBy(it * list.layoutInfo.viewportSize.height) }
        state.goTo = { list.scrollToItem(indexOf(it)) }
        state.search = { query = it }
        snapshotFlow { list.firstVisibleItemIndex to list.canScrollForward }.collect { (first, more) ->
            state.position = blocks.getOrNull(first)?.line?.toFloat() ?: 0f
            state.progress = if (more) state.position / text.lines.size else 1f
        }
    }
    LaunchedEffect(query, blocks) {
        hits = if (query.isEmpty()) emptyList() else withContext(Dispatchers.Default) { blocks.indices.filter { blocks[it].text.contains(query, ignoreCase = true) } }
        state.showMatch = { hits.getOrNull(it)?.let { i -> list.scrollToItem(i) } }
        state.matches = hits.size
        state.match = 0
        if (hits.isNotEmpty()) {
            // Start from the first match after the current spot.
            state.match = hits.indexOfFirst { it >= list.firstVisibleItemIndex }.coerceAtLeast(0)
            state.showMatch(state.match)
        }
    }

    val size = guide.textSize ?: Library.settings.textSize
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    // Width of one fixed-width character at 1 sp, in pixels.
    val cell = remember(density) {
        measurer.measure("0".repeat(100), TextStyle(fontFamily = FontFamily.Monospace, fontSize = 20.sp)).size.width / 100f / 20f
    }
    val colors = MaterialTheme.colorScheme
    val font = fontOf(guide)
    val align = if (Library.settings.justify) TextAlign.Justify else TextAlign.Start

    BoxWithConstraints(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onTap() } }) {
        val side = if (guide.reflow) 14.dp else 6.dp
        val room = with(density) { (maxWidth - side * 2).toPx() }
        fun fitting(columns: Int) = room / (columns * cell) * 0.995f

        if (guide.reflow) {
            LazyColumn(state = list, contentPadding = PaddingValues(side, 12.dp), modifier = Modifier.fillMaxSize()) {
                itemsIndexed(blocks) { i, block ->
                    val words = if (block.type == Block.Type.FIXED) block.text else translated(block.text, interpreter)
                    val shown = marked(words, query, colors.primary, colors.onPrimary)
                    when (block.type) {
                        Block.Type.HEADING -> Text(
                            shown, Modifier.padding(top = if (i == 0) 0.dp else 18.dp, bottom = 8.dp), color = colors.primary,
                            fontFamily = font, fontWeight = FontWeight.Bold, fontSize = (size * 1.2f).sp, lineHeight = (size * 1.5f).sp,
                        )
                        Block.Type.PARAGRAPH -> Text(
                            shown, Modifier.padding(bottom = 10.dp), color = colors.onSurface, fontFamily = font,
                            fontSize = size.sp, lineHeight = (size * 1.45f).sp, textAlign = align,
                        )
                        Block.Type.FIXED -> {
                            val columns = block.text.lineSequence().maxOf { it.length }.coerceAtLeast(1)
                            // Shrink wide tables to fit, but not below a readable size. Past that they scroll sideways.
                            val fit = fitting(columns).coerceIn(minOf(7.5f, size.toFloat()), size * 0.9f)
                            Fixed(shown, fit, Modifier.padding(bottom = 10.dp).fillMaxWidth().horizontalScroll(rememberScrollState()))
                        }
                    }
                }
            }
        } else {
            // At the default size a whole line fits. Larger sizes scroll sideways.
            val fit = fitting(text.columns) * size / 17f
            val widest = remember(text) { text.lines.maxOf { it.length } }
            val width: Dp = with(density) { maxOf(room, widest * cell * fit).toDp() } + side * 2
            val across = rememberScrollState()
            Box(Modifier.fillMaxSize().horizontalScroll(across)) {
                LazyColumn(state = list, contentPadding = PaddingValues(side, 8.dp), modifier = Modifier.width(width).fillMaxHeight()) {
                    itemsIndexed(blocks) { _, block -> Fixed(marked(block.text, query, colors.primary, colors.onPrimary), fit, Modifier) }
                }
            }
        }
    }
}

@Composable
private fun Fixed(text: AnnotatedString, size: Float, modifier: Modifier) = Text(
    text, modifier, color = MaterialTheme.colorScheme.onSurface, fontFamily = FontFamily.Monospace,
    fontSize = size.sp, lineHeight = (size * 1.25f).sp, softWrap = false, letterSpacing = 0.sp,
)

private fun marked(text: String, query: String, back: Color, ink: Color): AnnotatedString {
    if (query.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        var at = text.indexOf(query, ignoreCase = true)
        while (at >= 0) {
            addStyle(SpanStyle(background = back, color = ink), at, at + query.length)
            at = text.indexOf(query, at + query.length, ignoreCase = true)
        }
    }
}
