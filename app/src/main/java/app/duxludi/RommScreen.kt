package app.duxludi

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import java.util.TimeZone

@Composable
fun RommSetupScreen(app: MainActivity) {
    var address by rememberSaveable { mutableStateOf(Romm.address(app)) }
    var secret by remember { mutableStateOf("") }
    var connected by remember { mutableStateOf(Romm.connected(app)) }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    fun connect() {
        if (busy || address.isBlank() || secret.isBlank()) return
        scope.launch {
            busy = true
            problem = tryOnline { Romm.connect(app, address, secret) }
            busy = false
            if (problem == null) { secret = ""; connected = true; address = Romm.address(app) }
        }
    }
    Column(Modifier.fillMaxSize()) {
        Header("RomM", { app.back() })
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("If you run a RomM server, Dux Ludi can show what it knows about your games, and use its covers, manuals and walkthroughs. It never downloads the games."), color = quiet)
            if (connected) {
                Text(tr("Connected to {0}", address))
                Text(tr("Open a game and tap \"About this game\"."), color = quiet)
                OutlinedButton({ Romm.disconnect(app); connected = false }) { Text(tr("Disconnect")) }
                return@Column
            }
            OutlinedTextField(
                address, { address = it }, Modifier.fillMaxWidth(), label = { Text(tr("Address of your RomM server")) }, placeholder = { Text("192.168.0.10:8080") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            )
            Text(tr("In RomM, open Client API Tokens, make a token that may read games (roms.read), and choose to pair a device. Then type the code here within a minute."), color = quiet, fontSize = 14.sp)
            OutlinedTextField(
                secret, { secret = it }, Modifier.fillMaxWidth(), label = { Text(tr("Pairing code or token")) }, singleLine = true,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { connect() }),
            )
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button({ connect() }, enabled = !busy && address.isNotBlank() && secret.isNotBlank()) { Text(if (busy) tr("Checking…") else tr("Connect")) }
        }
    }
}

/** One line on the game's page, for people who use RomM. */
@Composable
fun AboutRow(app: MainActivity, game: Game) {
    if (!Romm.connected(app)) return
    LaunchedEffect(game.id, game.rommId) { tryOnline { Romm.load(app, game.id) } }
    val documents = game.rommId?.let { Romm.info[it] }?.documents.orEmpty()
    LinkRow(tr("About this game"), when (documents.size) { 0 -> ""; 1 -> tr("1 document in RomM"); else -> tr("{0} documents in RomM", documents.size) }) { app.go(Place.About(game.id)) }
}

@Composable
fun AboutScreen(app: MainActivity, gameId: String) {
    val game = Library.game(gameId) ?: return LaunchedEffect(Unit) { app.back() }
    var loading by remember { mutableStateOf(true) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(gameId, game.rommId) {
        loading = true
        problem = tryOnline { Romm.load(app, gameId) }
        loading = false
    }
    Column(Modifier.fillMaxSize()) {
        Header(tr("About this game"), { app.back() }) { if (game.rommId != null) TextButton({ Romm.unlink(gameId) }) { Text(tr("Wrong game?")) } }
        val about = game.rommId?.let { Romm.info[it] }
        when {
            about != null -> About(app, game, about, problem)
            loading -> PanelNote(tr("Looking up {0}…", game.name))
            game.rommId != null -> PanelNote(problem ?: tr("Loading…"))
            else -> PickRommGame(app, game)
        }
    }
}

@Composable
private fun PickRommGame(app: MainActivity, game: Game) {
    var words by rememberSaveable { mutableStateOf(game.name) }
    var asked by rememberSaveable { mutableStateOf(game.name) }
    var found by remember { mutableStateOf<List<RommGame>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    LaunchedEffect(asked) {
        found = null
        problem = tryOnline { found = withContext(Dispatchers.IO) { Romm.search(app, asked) } }
    }
    Text(tr("Which game in RomM is {0}?", game.name), Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    OutlinedTextField(
        words, { words = it }, Modifier.fillMaxWidth().padding(16.dp, 8.dp), singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); asked = words.trim() }),
    )
    val games = found
    when {
        problem != null -> PanelNote(problem!!)
        games == null -> PanelNote(tr("Searching…"))
        games.isEmpty() -> PanelNote(tr("RomM has no game with that name. Try fewer words."))
        else -> LazyColumn {
            items(games, key = { it.id }) { g ->
                Column(Modifier.fillMaxWidth().clickable { Romm.link(game.id, g) }.padding(16.dp, 10.dp)) {
                    Text(g.name)
                    Text(g.platform, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun About(app: MainActivity, game: Game, about: RommGame, problem: String?) {
    val server = Romm.address(app)
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf<RommDocument?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    var job by remember { mutableStateOf<Job?>(null) }
    fun open(document: RommDocument) {
        Library.guidesOf(game.id).firstOrNull { it.source == document.source }?.let { return app.goToGuide(it.id) }
        if (saving != null) return
        saving = document
        progress = 0f
        job = scope.launch {
            try {
                tryOnline {
                    val guide = withContext(Dispatchers.IO) { Romm.download(app, document, game.id) { ensureActive(); progress = it } }
                    Library.add(guide)
                    app.goToGuide(guide.id)
                }?.let { app.say(it) }
            } finally {
                saving = null
            }
        }
    }
    LazyColumn(contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                if (about.cover.isNotEmpty()) WebPicture(Romm.url(server, about.cover), Modifier.width(112.dp).aspectRatio(0.75f).clip(RoundedCornerShape(6.dp)))
                Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                    Text(about.name, fontFamily = FontFamily.Serif, fontSize = 20.sp, lineHeight = 24.sp)
                    Text(about.platform, color = quiet)
                    about.released?.let { Fact(tr("Released"), date(it)) }
                    if (about.makers.isNotEmpty()) Fact(tr("Made by"), about.makers.joinToString(", "))
                    if (about.genres.isNotEmpty()) Fact(tr("Genre"), about.genres.joinToString(", "))
                    if (about.players.isNotEmpty()) Fact(tr("Players"), about.players)
                    about.storyHours?.let { Fact(tr("Story"), tr("about {0} hours", it)) }
                    about.allHours?.let { Fact(tr("Everything"), tr("about {0} hours", it)) }
                }
            }
        }
        problem?.let { item { Text(tr("{0}. Showing what was saved last time.", it.trimEnd('.')), color = quiet, fontSize = 13.sp) } }
        saving?.let {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("Saving {0}", it.title), maxLines = 1)
                        // RomM doesn't say how big the manuals are that it found online.
                        if (it.bytes > 0) LinearProgressIndicator({ progress.coerceIn(0f, 1f) }, Modifier.fillMaxWidth().padding(top = 6.dp), drawStopIndicator = {})
                        else LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
                    }
                    TextButton({ job?.cancel() }) { Text(tr("Cancel")) }
                }
            }
        }
        items(about.documents, key = { it.path }) { d ->
            val saved = Library.guides.any { it.gameId == game.id && it.source == d.source }
            Row(Modifier.fillMaxWidth().raised(RoundedCornerShape(6.dp)).clickable { open(d) }.padding(14.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(d.title)
                    Text(listOf(if (d.walkthrough) tr("Walkthrough") else tr("Manual"), d.author).filter { it.isNotEmpty() }.joinToString(", "), color = quiet, fontSize = 13.sp)
                }
                Text(if (saved) tr("Open") else tr("Save"), color = MaterialTheme.colorScheme.primary)
            }
        }
        if (about.summary.isNotEmpty()) item { Text(about.summary, lineHeight = 22.sp) }
        if (about.screenshots.isNotEmpty()) item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                about.screenshots.take(8).forEach { WebPicture(Romm.url(server, it), Modifier.height(130.dp).aspectRatio(4f / 3).clip(RoundedCornerShape(6.dp))) }
            }
        }
        if (about.cover.isNotEmpty()) item {
            OutlinedButton({ scope.launch { app.say(tryOnline { Romm.saveCover(app, game.id, about) } ?: tr("Cover changed")) } }) { Text(tr("Use this cover")) }
        }
    }
}

@Composable
private fun Fact(name: String, value: String) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(name, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
    Text(value, Modifier.weight(1f), fontSize = 14.sp)
}

/** RomM keeps the day at midnight in London, which is the day before in America. */
private fun date(time: Long) = DateFormat.getDateInstance(DateFormat.MEDIUM, Lang.locale).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(time))
