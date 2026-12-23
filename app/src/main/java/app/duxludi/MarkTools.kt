package app.duxludi

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.min

enum class MarkTool(val label: String, val shape: Mark.Shape?) {
    MOVE("Move", null), PEN("Draw", Mark.Shape.PEN), CIRCLE("Circle", Mark.Shape.CIRCLE), BOX("Box", Mark.Shape.BOX),
    LABEL("Label", Mark.Shape.LABEL), ERASE("Erase", null)
}

private val INKS = linkedMapOf("Red" to 0xFFFF3B30, "Yellow" to 0xFFFFD60A, "Green" to 0xFF30D158, "Blue" to 0xFF0A84FF, "White" to 0xFFFFFFFF, "Black" to 0xFF000000)

/** What the person is doing with the markup tools in one window. */
class Markup {
    var on by mutableStateOf(false)
    var tool by mutableStateOf(MarkTool.PEN)
    var ink by mutableStateOf(INKS.values.first().toInt())

    /** Where the label being typed goes: its page and spot. */
    var labelling by mutableStateOf<Pair<Int, Spot>?>(null)
    val drawing get() = on && tool != MarkTool.MOVE && labelling == null

    fun stop() { on = false; labelling = null }
}

/** Draws a page's marks over it, and takes touches while a drawing tool is picked. */
@Composable
fun MarkLayer(guideId: String, page: Int, markup: Markup) {
    val marks = MarkStore.of(guideId)
    var current by remember { mutableStateOf<Mark?>(null) }
    val measurer = rememberTextMeasurer()
    val state by rememberUpdatedState(markup)
    val touch = if (!markup.drawing) Modifier else Modifier.pointerInput(guideId, page) {
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            fun spot(o: Offset) = Spot((o.x / size.width).coerceIn(0f, 1f), (o.y / size.height).coerceIn(0f, 1f))
            val tool = state.tool
            val points = mutableListOf(spot(down.position))
            var moved = false
            var cancelled = false
            while (true) {
                val event = awaitPointerEvent()
                // A second finger means pinch or pan, so drop the stroke.
                if (event.changes.count { it.pressed } > 1) { cancelled = true; current = null }
                val change = event.changes.firstOrNull { it.id == down.id }
                if (change == null) break
                if (!cancelled && change.position != change.previousPosition) {
                    if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop / 2) moved = true
                    if (tool == MarkTool.PEN) {
                        // Android bundles quick movements into one event.
                        change.historical.forEach { points += spot(it.position) }
                        points += spot(change.position)
                    }
                    else if (points.size == 1) points += spot(change.position) else points[1] = spot(change.position)
                    if (moved && tool.shape != null && tool != MarkTool.LABEL) current = Mark(page, tool.shape, state.ink, points.toList())
                }
                change.consume()
                // Checked last, since lifting the finger can carry the final position.
                if (!change.pressed) break
            }
            val drawn = current
            current = null
            when {
                cancelled -> {}
                tool == MarkTool.LABEL -> state.labelling = page to points.last()
                tool == MarkTool.ERASE -> {
                    val reach = 22.dp.toPx()
                    val i = marks.indexOfLast { it.page == page && it.hit(points.first(), size.width.toFloat(), size.height.toFloat(), reach) }
                    if (i >= 0) { marks.removeAt(i); MarkStore.save(guideId) }
                }
                drawn != null -> { marks += drawn.copy(points = Mark.thin(drawn.points)); MarkStore.save(guideId) }
            }
        }
    }
    Canvas(Modifier.fillMaxSize().then(touch)) {
        marks.forEach { if (it.page == page) paint(it, measurer) }
        current?.let { paint(it, measurer) }
        markup.labelling?.let { (p, at) -> if (p == page) paint(Mark(page, Mark.Shape.LABEL, markup.ink, listOf(at)), measurer) }
    }
}

private fun DrawScope.paint(mark: Mark, measurer: TextMeasurer) {
    val ink = Color(mark.color)
    // A dark or light edge keeps the mark visible on any map.
    val light = (0.299f * ink.red + 0.587f * ink.green + 0.114f * ink.blue) > 0.35f
    val edge = if (light) Color.Black.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.75f)
    val p = mark.points.map { Offset(it.x * size.width, it.y * size.height) }
    val passes = listOf(edge to 6.dp.toPx(), ink to 3.5.dp.toPx())
    when (mark.shape) {
        Mark.Shape.PEN -> {
            val path = Path().apply { moveTo(p[0].x, p[0].y); p.drop(1).forEach { lineTo(it.x, it.y) } }
            for ((c, w) in passes) drawPath(path, c, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        Mark.Shape.BOX, Mark.Shape.CIRCLE -> {
            val corner = Offset(min(p[0].x, p[1].x), min(p[0].y, p[1].y))
            val area = Size(abs(p[0].x - p[1].x), abs(p[0].y - p[1].y))
            for ((c, w) in passes) {
                if (mark.shape == Mark.Shape.BOX) drawRoundRect(c, corner, area, CornerRadius(3.dp.toPx()), style = Stroke(w))
                else drawOval(c, corner, area, style = Stroke(w))
            }
        }
        Mark.Shape.LABEL -> {
            drawCircle(edge, 7.dp.toPx(), p[0])
            drawCircle(ink, 5.5.dp.toPx(), p[0])
            if (mark.text.isNotEmpty()) {
                val text = measurer.measure(mark.text, TextStyle(color = ink, fontSize = 15.sp, fontWeight = FontWeight.Bold), maxLines = 1, softWrap = false)
                val pad = 5.dp.toPx()
                // Near the right edge, put the text on the left of the dot.
                val right = p[0].x + 11.dp.toPx()
                val x = if (right + text.size.width + pad * 2 > size.width) (p[0].x - 11.dp.toPx() - text.size.width - pad * 2).coerceAtLeast(0f) else right
                val y = p[0].y - text.size.height / 2f
                drawRoundRect(edge, Offset(x, y - pad / 2), Size(text.size.width + pad * 2, text.size.height + pad), CornerRadius(4.dp.toPx()))
                drawText(text, topLeft = Offset(x + pad, y))
            }
        }
    }
}

/** Replaces the reading toolbar while marking up. */
@Composable
fun MarkBar(app: MainActivity, guideId: String, markup: Markup) {
    val marks = MarkStore.of(guideId)
    val label = markup.labelling
    if (label != null) return LabelField(app, { markup.labelling = null }) { text ->
        marks += Mark(label.first, Mark.Shape.LABEL, markup.ink, listOf(label.second), text)
        MarkStore.save(guideId)
        markup.labelling = null
    }
    var choosingInk by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (choosingInk) INKS.forEach { (name, value) ->
                InkDot(value.toInt(), tr("{0} ink", tr(name)), markup.ink == value.toInt()) { markup.ink = value.toInt(); choosingInk = false }
            } else MarkTool.entries.forEach { t ->
                FilterChip(markup.tool == t, { markup.tool = t }, { Text(tr(t.label), fontSize = 13.sp) }, Modifier.padding(end = 3.dp))
            }
        }
        if (!choosingInk) InkDot(markup.ink, tr("Change color"), false) { choosingInk = true }
        Tool(Icons.Undo, tr("Undo"), enabled = marks.isNotEmpty()) { marks.removeAt(marks.lastIndex); MarkStore.save(guideId) }
        TextButton({ markup.stop() }) { Text(tr("Done")) }
    }
}

@Composable
private fun InkDot(ink: Int, label: String, picked: Boolean, onClick: () -> Unit) = Box(
    Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onClick).semantics { contentDescription = label }.padding(10.dp)
        .border(if (picked) 3.dp else 1.dp, MaterialTheme.colorScheme.onSurface, CircleShape).padding(5.dp).background(Color(ink), CircleShape),
)

@Composable
private fun LabelField(app: MainActivity, onCancel: () -> Unit, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val colors = MaterialTheme.colorScheme
    fun finish() { if (text.isBlank()) onCancel() else onDone(text.trim()) }
    DisposableEffect(Unit) {
        app.typing = true
        onDispose { app.typing = false }
    }
    LaunchedEffect(Unit) {
        delay(250) // The window has to get focus before the keyboard can open.
        focus.requestFocus()
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Tool(Icons.Close, tr("Cancel label")) { onCancel() }
        BasicTextField(
            text, { text = it.take(60) }, Modifier.weight(1f).padding(horizontal = 4.dp).focusRequester(focus),
            textStyle = TextStyle(color = colors.onSurface, fontSize = 17.sp), singleLine = true, cursorBrush = SolidColor(colors.primary),
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { finish() }),
            decorationBox = { field ->
                if (text.isEmpty()) Text(tr("Label for this spot"), color = colors.onSurfaceVariant, fontSize = 17.sp)
                field()
            },
        )
        TextButton({ finish() }) { Text(tr("Add")) }
    }
}
