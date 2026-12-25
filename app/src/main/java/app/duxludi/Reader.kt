package app.duxludi

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/** An entry in a guide's contents. [position] uses the same units as [Guide.position]. */
data class Entry(val title: String, val level: Int, val position: Float)

/** What the toolbar and the controller can ask of whichever kind of guide is open. */
class ReaderState(private val scope: CoroutineScope, start: Guide) {
    var contents by mutableStateOf<List<Entry>>(emptyList())
    var position by mutableFloatStateOf(start.position)
    var progress by mutableFloatStateOf(start.progress)
    var matches by mutableIntStateOf(0)
    var match by mutableIntStateOf(0)
    var error by mutableStateOf<String?>(null)
    var panel by mutableStateOf(Panel.None)
    /** A short line about work in progress, such as a language download. */
    var notice by mutableStateOf<String?>(null)
    var question by mutableStateOf("")
    var answer by mutableStateOf<Answer?>(null)
    var askProblem by mutableStateOf<String?>(null)
    var asking by mutableStateOf(false)
    val markup = Markup()
    /** Sections that match the person's place in the game, while they are on offer. */
    var whereabouts by mutableStateOf<Whereabouts?>(null)
    /** A picture from the page, shown at full size. */
    var picture by mutableStateOf<java.io.File?>(null)
    /** Places left by jumping, the latest last. */
    val trail = mutableStateListOf<Float>()
    val panelOpen get() = panel != Panel.None

    /** Scrolls by a fraction of the screen's height. */
    var scroll: suspend (Float) -> Unit = {}
    var goTo: suspend (Float) -> Unit = {}
    /** Like [scroll], but at once, for following a stick. */
    var drift: suspend (Float) -> Unit = {}
    /** What to search for once the guide has loaded. */
    var sought = ""
    var search: (String) -> Unit = { sought = it }
    var showMatch: suspend (Int) -> Unit = {}
    /** Saves the translation as its own guide. Null while there is no translation to save. */
    var saveCopy by mutableStateOf<(suspend () -> Guide)?>(null)
    var passages: suspend () -> List<Passage> = { emptyList() }

    /** Runs [work] for as long as the guide is open, whichever panel shows. */
    fun launch(work: suspend CoroutineScope.() -> Unit) = scope.launch(block = work)

    /** The section being read: the last one that starts at or above the top of the screen. */
    val current get() = contents.indexOfLast { it.position <= position + 0.0005f }

    fun page(direction: Int) { scope.launch { scroll(0.88f * direction) } }
    fun step(direction: Int) { scope.launch { scroll(0.22f * direction) } }
    fun jump(to: Float) {
        remember()
        scope.launch { goTo(to) }
    }
    fun remember() {
        trail += position
        if (trail.size > 30) trail.removeAt(0)
    }
    fun retrace() { trail.removeLastOrNull()?.let { scope.launch { goTo(it) } } }

    private var tilt = 0f
    private var drifting: Job? = null

    /** Scrolls for as long as the stick is held. [amount] is -1..1. */
    fun stick(amount: Float) {
        tilt = if (abs(amount) < 0.18f) 0f else amount
        if (tilt == 0f || drifting?.isActive == true) return
        drifting = scope.launch {
            var last = withFrameNanos { it }
            while (tilt != 0f) {
                val now = withFrameNanos { it }
                // Squared, so a small tilt scrolls slowly enough to read along.
                drift(tilt * abs(tilt) * STICK_SPEEDS[Library.settings.stick.coerceIn(0, 2)] * (now - last) / 1_000_000_000f)
                last = now
            }
        }
    }

    fun section(direction: Int) {
        contents.getOrNull(if (direction < 0 && current < 0) -1 else current + direction)?.let { e -> scope.launch { goTo(e.position) } }
    }

    fun toggleContents() { panel = if (panel == Panel.Contents) Panel.None else Panel.Contents }

    fun nextMatch(direction: Int) {
        if (matches == 0) return
        match = (match + direction + matches) % matches
        scope.launch { showMatch(match) }
    }

    enum class Panel { None, Contents, Search, Bookmarks, Display, Tasks, Ask }
}

/** Screens per second at full tilt. */
private val STICK_SPEEDS = listOf(0.7f, 1.6f, 3.2f)

@Composable
fun ReaderScreen(app: MainActivity, guideId: String) {
    val guide = Library.guide(guideId)
    if (guide == null) {
        LaunchedEffect(Unit) { app.back() }
        return
    }
    val scope = rememberCoroutineScope()
    val state = remember(guideId) { ReaderState(scope, guide) }
    var bar by rememberSaveable { mutableStateOf(true) }

    DisposableEffect(state) {
        app.reader = state
        Library.update(guide.copy(opened = System.currentTimeMillis()))
        Library.game(guide.gameId)?.let { Library.update(it.copy(opened = System.currentTimeMillis())) }
        onDispose {
            if (app.reader === state) app.reader = null
            app.typing = false
            savePlace(guideId, state)
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.position }.collectLatest {
            delay(600)
            savePlace(guideId, state)
        }
    }
    ContinueWatch(app, guide, state)
    BackHandler(state.panelOpen || state.markup.on || state.picture != null) {
        if (state.picture != null) state.picture = null
        else if (state.markup.labelling != null) state.markup.labelling = null
        else if (state.markup.on) state.markup.stop()
        else state.panel = ReaderState.Panel.None
    }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val onTap = { if (state.panelOpen) state.panel = ReaderState.Panel.None else bar = !bar }
            when (guide.kind) {
                Kind.TEXT -> TextReader(guide, state, onTap)
                Kind.HTML -> HtmlReader(guide, state, app, onTap)
                Kind.PDF, Kind.COMIC, Kind.IMAGE -> PageReader(guide, state, onTap)
                Kind.LINK -> {}
            }
            state.picture?.let { FullPicture(it) { state.picture = null } }
            state.error?.let { Text(it, Modifier.align(Alignment.Center).padding(24.dp), color = MaterialTheme.colorScheme.onSurface) }
        }
        state.notice?.let { Text(it, Modifier.fillMaxWidth().raised().padding(16.dp, 10.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp) }
        if (!state.panelOpen && !state.markup.on) ContinueBar(app, guide, state)
        if (state.panelOpen && state.panel != ReaderState.Panel.Search) {
            Panel(state, guide, app, Modifier.fillMaxWidth().weight(1.4f, fill = false))
        }
        if (bar || state.panelOpen || state.markup.on) ReaderBar(app, guide, state)
    }
}

private fun savePlace(id: String, state: ReaderState) {
    val now = Library.guide(id) ?: return
    if (now.position != state.position || now.progress != state.progress) {
        Library.update(now.copy(position = state.position, progress = state.progress))
    }
}

@Composable
private fun ReaderBar(app: MainActivity, guide: Guide, state: ReaderState) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.raised()) {
        Box(Modifier.fillMaxWidth().height(2.dp)) {
            Box(Modifier.fillMaxWidth(state.progress.coerceIn(0f, 1f)).height(2.dp).background(colors.primary))
        }
        if (state.markup.on) return@Column MarkBar(app, guide.id, state.markup)
        if (state.panel == ReaderState.Panel.Search) return@Column SearchBar(app, state)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.SpaceBetween) {
            Tool(Icons.Back, tr("Leave guide")) { app.back() }
            Tool(Icons.Previous, tr("Previous section"), enabled = state.contents.isNotEmpty()) { state.section(-1) }
            Tool(Icons.Contents, tr("Contents")) { state.toggleContents() }
            Tool(Icons.Next, tr("Next section"), enabled = state.contents.isNotEmpty()) { state.section(1) }
            if (guide.kind == Kind.TEXT || guide.kind == Kind.HTML) {
                Tool(Icons.Search, tr("Search")) { state.panel = ReaderState.Panel.Search }
                Tool(Icons.Ask, tr("Ask about this guide")) { state.toggle(ReaderState.Panel.Ask) }
            } else {
                Tool(Icons.Pen, tr("Draw and label")) { state.panel = ReaderState.Panel.None; state.markup.on = true }
            }
            Tool(Icons.Bookmark, tr("Bookmarks")) { state.toggle(ReaderState.Panel.Bookmarks) }
            Tool(Icons.Tune, tr("Reading settings")) { state.toggle(ReaderState.Panel.Display) }
            if (Screens.other(app) != null) Tool(Icons.Swap, tr("Move to the other screen")) { app.swapScreens() }
        }
    }
}

fun ReaderState.toggle(p: ReaderState.Panel) { panel = if (panel == p) ReaderState.Panel.None else p }

@Composable
private fun SearchBar(app: MainActivity, state: ReaderState) {
    var query by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val colors = MaterialTheme.colorScheme
    DisposableEffect(Unit) {
        app.typing = true
        onDispose { app.typing = false; state.search("") }
    }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    LaunchedEffect(app.typing) {
        if (app.typing) {
            delay(250) // The window has to get focus before the keyboard can open.
            focus.requestFocus()
            keyboard?.show()
        } else {
            keyboard?.hide()
            focusManager.clearFocus()
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Tool(Icons.Close, tr("Close search")) { state.panel = ReaderState.Panel.None }
        BasicTextField(
            query, { query = it },
            Modifier.weight(1f).padding(horizontal = 4.dp).focusRequester(focus).onFocusChanged { if (it.isFocused) app.typing = true },
            textStyle = TextStyle(color = colors.onSurface, fontSize = 17.sp), singleLine = true, cursorBrush = SolidColor(colors.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                state.search(query.trim())
                app.typing = false // Closes the keyboard and stops this window taking the controller.
            }),
            decorationBox = { field ->
                if (query.isEmpty()) Text(tr("Search this guide"), color = colors.onSurfaceVariant, fontSize = 17.sp)
                field()
            },
        )
        if (!app.typing) {
            Text(if (state.matches == 0) tr("No matches") else tr("{0} of {1}", state.match + 1, state.matches), color = colors.onSurfaceVariant)
            Tool(Icons.Previous, tr("Previous match"), enabled = state.matches > 0) { state.nextMatch(-1) }
            Tool(Icons.Next, tr("Next match"), enabled = state.matches > 0) { state.nextMatch(1) }
            Tool(Icons.Search, tr("Change search")) { app.typing = true }
        }
    }
}

@Composable
private fun Panel(state: ReaderState, guide: Guide, app: MainActivity, modifier: Modifier) {
    Box(modifier.raised()) {
        when (state.panel) {
            ReaderState.Panel.Contents -> ContentsPanel(state, guide, app)
            ReaderState.Panel.Bookmarks -> BookmarksPanel(state, guide)
            ReaderState.Panel.Display -> DisplayPanel(state, guide, app)
            ReaderState.Panel.Tasks -> TasksPanel(guide.gameId)
            ReaderState.Panel.Ask -> AskPanel(state, guide, app)
            else -> {}
        }
    }
}

@Composable
private fun ContentsPanel(state: ReaderState, guide: Guide, app: MainActivity) {
    if (state.contents.isEmpty() && state.trail.isEmpty()) return PanelNote(tr("No sections were found in this guide."))
    val list = rememberLazyListState((state.current - 2).coerceAtLeast(0))
    LazyColumn(state = list) {
        if (state.trail.isNotEmpty()) item {
            TextButton({ state.retrace(); state.panel = ReaderState.Panel.None }, Modifier.padding(horizontal = 4.dp)) { Text(tr("Back to where you were")) }
        }
        if (state.contents.isNotEmpty() && Retro.connected(app)) item {
            TextButton({ state.panel = ReaderState.Panel.None; state.launch { state.findPlace(app, guide, asked = true) } }, Modifier.padding(horizontal = 4.dp)) {
                Text(tr("Find my place in the game"))
            }
        }
        itemsIndexed(state.contents) { i, entry ->
            val here = i == state.current
            Text(
                entry.title,
                Modifier.fillMaxWidth().clickable { state.jump(entry.position); state.panel = ReaderState.Panel.None }
                    .padding(start = (16 + 18 * entry.level).dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
                color = if (here) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                fontWeight = if (here) FontWeight.Bold else null, fontSize = 16.sp,
            )
        }
    }
}

@Composable
private fun BookmarksPanel(state: ReaderState, guide: Guide) = Column(Modifier.verticalScroll(rememberScrollState())) {
    TextButton({ Library.update(guide.copy(bookmarks = (guide.bookmarks + state.position).distinct().sorted())) }, Modifier.padding(horizontal = 4.dp)) {
        Text(tr("Bookmark this spot"))
    }
    if (guide.bookmarks.isEmpty()) PanelNote(tr("Bookmarks you add show up here."))
    guide.bookmarks.forEach { mark ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                describe(guide, state, mark),
                Modifier.weight(1f).clickable { state.jump(mark); state.panel = ReaderState.Panel.None }.padding(16.dp, 12.dp),
                fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Tool(Icons.Close, tr("Delete bookmark")) { Library.update(guide.copy(bookmarks = guide.bookmarks - mark)) }
        }
    }
}

private fun describe(guide: Guide, state: ReaderState, mark: Float): String {
    val section = state.contents.lastOrNull { it.position <= mark + 0.0005f }?.title
    val place = when (guide.kind) {
        Kind.TEXT -> tr("line {0}", mark.toInt() + 1)
        Kind.HTML -> "${(mark * 100).toInt()}%"
        else -> tr("page {0}", mark.toInt() + 1)
    }
    return if (section != null && guide.kind != Kind.PDF && guide.kind != Kind.COMIC) "$section, $place" else place.replaceFirstChar { it.uppercase() }
}

@Composable
private fun DisplayPanel(state: ReaderState, guide: Guide, app: MainActivity) = Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp, 8.dp)) {
    val s = Library.settings
    val readable = guide.kind == Kind.TEXT || guide.kind == Kind.HTML
    if (guide.kind == Kind.TEXT) {
        Choices(listOf(tr("Fit to screen"), tr("Original layout")), if (guide.reflow) 0 else 1) { Library.update(guide.copy(reflow = it == 0)) }
    }
    if (readable) {
        val size = guide.textSize ?: s.textSize
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Text size"), Modifier.weight(1f))
            TextButton({ Library.update(guide.copy(textSize = (size - 1).coerceAtLeast(9))) }) { Text("A−", fontSize = 17.sp) }
            Text("$size")
            TextButton({ Library.update(guide.copy(textSize = (size + 1).coerceAtMost(40))) }) { Text("A+", fontSize = 21.sp) }
        }
        val font = guide.font ?: s.font
        Choices(FONTS.keys.toList(), FONTS.keys.indexOf(font)) { Library.update(guide.copy(font = FONTS.keys.elementAt(it))) }
        TranslateSetting(guide, state, app)
    } else {
        Text(tr("Pinch to zoom."), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Toggle(tr("Dark pages"), tr("Turns white pages black. Pictures look like negatives."), guide.darkPages) { Library.update(guide.copy(darkPages = it)) }
    }
    ThemePicker(Modifier.padding(vertical = 6.dp))
    if (Screens.other(app) != null) {
        Toggle(tr("Leave the controller with the game"), tr("Turn off to page through the guide with L1 and R1"), s.handsOff) { Library.update(s.copy(handsOff = it)) }
    }
    if (Screens.other(app) == null || !s.handsOff) StickSpeed()
    Row {
        TextButton({ state.panel = ReaderState.Panel.Tasks }) { Text(tr("Checklist")) }
        TextButton({ app.go(Place.Achievements(guide.gameId)) }) { Text(tr("Achievements")) }
        if (Screens.other(app) != null) TextButton({ app.openOnOtherScreen(guide.id) }) { Text(tr("Show on both screens")) }
        else TextButton({ app.openAnother(guide.id) }) { Text(tr("Open in another window")) }
    }
}

@Composable
fun StickSpeed() {
    Text(tr("Scrolling with the stick"), Modifier.padding(top = 6.dp))
    Choices(listOf(tr("Slow"), tr("Normal"), tr("Fast")), Library.settings.stick) { Library.update(Library.settings.copy(stick = it)) }
}

/** A picture at its own size. Pinch or double tap to zoom, tap to close. */
@Composable
private fun FullPicture(file: java.io.File, onClose: () -> Unit) {
    val picture by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, file) { value = withContext(Dispatchers.IO) { loadPicture(file, 3000) } }
    var zoom by remember { mutableFloatStateOf(1f) }
    var move by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).clipToBounds()
            .pointerInput(file) { detectTapGestures(onDoubleTap = { zoom = if (zoom > 1.1f) 1f else 2.5f; move = androidx.compose.ui.geometry.Offset.Zero }) { onClose() } }
            .pointerInput(file) {
                detectTransformGestures { _, pan, grow, _ ->
                    zoom = (zoom * grow).coerceIn(1f, 10f)
                    val room = androidx.compose.ui.geometry.Offset(size.width * (zoom - 1) / 2, size.height * (zoom - 1) / 2)
                    move = androidx.compose.ui.geometry.Offset((move.x + pan.x).coerceIn(-room.x, room.x), (move.y + pan.y).coerceIn(-room.y, room.y))
                }
            },
    ) {
        picture?.let {
            androidx.compose.foundation.Image(it, null, Modifier.fillMaxSize().graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = move.x; translationY = move.y })
        }
    }
}

@Composable
private fun TranslateSetting(guide: Guide, state: ReaderState, app: MainActivity) {
    var choosing by remember { mutableStateOf(false) }
    val to = guide.translateTo ?: Library.settings.translateTo ?: Interpreter.home()
    val name = Lang.nameOf(to)
    fun set(code: String?) = Library.update(guide.copy(translateTo = code, reflow = if (code != null) true else guide.reflow))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { Toggle(tr("Translate to {0}", name), tr("Works on this device. Tables and maps stay as they are."), guide.translateTo != null) { set(if (it) to else null) } }
        TextButton({ choosing = true }) { Text(tr("Language")) }
    }
    val copy = state.saveCopy
    if (guide.translateTo != null && copy != null) TextButton({
        state.saveCopy = null
        state.panel = ReaderState.Panel.None
        state.launch {
            try {
                app.say(tr("Saved \"{0}\"", copy().title))
            } catch (e: java.io.IOException) {
                app.say(tr("The guide could not be saved: {0}", e.message))
            } finally {
                state.notice = null
                state.saveCopy = copy
            }
        }
    }) { Text(tr("Save the translation as its own guide")) }
    if (choosing) AlertDialog(
        { choosing = false }, modifier = Modifier.dialogEdge(), title = { Text(tr("Translate to")) },
        text = {
            val languages = remember { Interpreter.languages }
            LazyColumn {
                items(languages) { (code, label) ->
                    Text(label, Modifier.fillMaxWidth().clickable {
                        choosing = false
                        Library.update(Library.settings.copy(translateTo = code))
                        set(code)
                    }.padding(vertical = 14.dp))
                }
            }
        },
        confirmButton = { TextButton({ choosing = false }) { Text(tr("Cancel")) } },
    )
}

@Composable
private fun TasksPanel(gameId: String) {
    val items = Library.checklist(gameId)
    if (items.isEmpty()) return PanelNote(tr("This game's checklist is empty. Add to it from the game's page."))
    LazyColumn { itemsIndexed(items) { i, item -> CheckRow(gameId, items, i, item) } }
}

@Composable
fun CheckRow(gameId: String, items: List<CheckItem>, index: Int, item: CheckItem, modifier: Modifier = Modifier) {
    fun toggle() = Library.setChecklist(gameId, items.toMutableList().also { it[index] = item.copy(done = !item.done) })
    Row(modifier.fillMaxWidth().clickable { toggle() }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(item.done, { toggle() })
        Text(item.text, Modifier.padding(end = 12.dp), color = if (item.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
fun PanelNote(text: String) = Text(text, Modifier.padding(20.dp, 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
fun Choices(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) =
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.forEachIndexed { i, label -> FilterChip(i == selected, { onSelect(i) }, { Text(label) }) }
    }

@Composable
fun Toggle(title: String, detail: String?, on: Boolean, onChange: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().clickable { onChange(!on) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Spacer(Modifier.width(12.dp))
        Switch(on, onChange)
    }

fun fontOf(guide: Guide): FontFamily = FONTS[guide.font ?: Library.settings.font] ?: FontFamily.Serif
