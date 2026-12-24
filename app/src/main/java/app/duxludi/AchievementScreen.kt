package app.duxludi

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONException
import java.io.IOException

@Composable
fun AchievementsScreen(app: MainActivity, gameId: String) {
    val game = Library.game(gameId) ?: return
    var connected by remember { mutableStateOf(Retro.connected(app)) }
    Column(Modifier.fillMaxSize()) {
        Header(tr("Achievements"), { app.back() }) {
            if (connected && game.retroId != null) TextButton({ Library.update(game.copy(retroId = null, retroAsk = true)) }) { Text(tr("Wrong game?")) }
        }
        when {
            !connected -> ConnectRetro(app) { connected = true }
            game.retroId == null -> PickRetroGame(game)
            else -> AchievementList(app, game.retroId)
        }
    }
}

@Composable
private fun ConnectRetro(app: MainActivity, onDone: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun connect() {
        if (busy || name.isBlank() || key.isBlank()) return
        scope.launch {
            busy = true
            problem = tryOnline { Retro.connect(app, name, key) }
            busy = false
            if (problem == null) onDone()
        }
    }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr("See what you've earned on RetroAchievements beside your guides. The key only reads your progress, and it stays on this device."), color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(tr("RetroAchievements user name")) }, singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next))
        OutlinedTextField(
            key, { key = it }, Modifier.fillMaxWidth(), label = { Text(tr("Web API key")) }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { connect() }),
        )
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ connect() }, enabled = !busy && name.isNotBlank() && key.isNotBlank()) { Text(if (busy) tr("Checking…") else tr("Connect")) }
            TextButton({ app.browse("https://retroachievements.org/controlpanel.php") }) { Text(tr("Get my key")) }
        }
    }
}

fun MainActivity.browse(url: String) = try {
    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
} catch (e: ActivityNotFoundException) {
    say(tr("No web browser is installed"))
}

/** Runs [work] and returns what went wrong, in words for the person, or null. */
suspend fun tryOnline(work: suspend () -> Unit): String? = try {
    work()
    null
} catch (e: java.net.UnknownHostException) {
    tr("You're offline")
} catch (e: java.net.SocketTimeoutException) {
    tr("The server took too long to answer")
} catch (e: IOException) {
    e.message ?: tr("The connection failed")
} catch (e: JSONException) {
    tr("The server's answer made no sense")
}

@Composable
private fun PickRetroGame(game: Game) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var problem by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var find by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(game.id) {
        problem = tryOnline { Retro.loadPlayed(context) }
        loading = false
        if (!game.retroAsk) Retro.match(game, Retro.played)?.let { Library.update((Library.game(game.id) ?: game).copy(retroId = it.id)) }
    }
    if (loading) return PanelNote(tr("Looking up {0}…", game.name))
    problem?.let { return PanelNote(it) }
    Text(tr("Which game is {0}? If it's missing, start it once with RetroAchievements on.", game.name), Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    OutlinedTextField(find, { find = it }, Modifier.fillMaxWidth().padding(16.dp, 8.dp), placeholder = { Text(tr("Search the games you've played")) }, singleLine = true)
    val words = find.lowercase().split(' ').filter { it.isNotBlank() }
    LazyColumn {
        items(Retro.played.filter { p -> words.all { it in p.title.lowercase() || it in p.console.lowercase() } }, key = { it.id }) { p ->
            Column(Modifier.fillMaxWidth().clickable { Library.update(game.copy(retroId = p.id, retroAsk = false)) }.padding(16.dp, 10.dp)) {
                Text(p.title)
                Text(tr("{0}, {1} of {2}", p.console, p.earned, p.total), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun AchievementList(app: MainActivity, id: Int) {
    var problem by remember { mutableStateOf<String?>(null) }
    var shown by rememberSaveable { mutableStateOf(0) }
    var order by rememberSaveable { mutableStateOf(0) }
    LaunchedEffect(id) {
        app.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                problem = tryOnline { Retro.load(app, id) }
                delay(60_000) // New ones show up while the game runs.
            }
        }
    }
    val progress = Retro.progress[id] ?: return PanelNote(problem ?: tr("Loading…"))
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val list = progress.achievements
    val points = list.filter { it.earned }.sumOf { it.points }
    LazyColumn(contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text(progress.title, fontSize = 17.sp)
            Text(tr("{0}, {1} of {2}, {3} of {4} points", progress.console, progress.earned, list.size, points, list.sumOf { it.points }), color = quiet, fontSize = 14.sp)
            LinearProgressIndicator(
                { if (list.isEmpty()) 0f else progress.earned.toFloat() / list.size }, Modifier.fillMaxWidth().padding(vertical = 8.dp).height(4.dp),
                trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), drawStopIndicator = {},
            )
            problem?.let { Text(tr("{0}. Showing the last saved progress.", it), color = quiet, fontSize = 13.sp) }
            Choices(listOf(tr("To do"), tr("Missable"), tr("Story"), tr("Beats the game"), tr("Earned"), tr("All")), shown) { shown = it }
            Choices(listOf(tr("Game order"), tr("Most earned first"), tr("Most points first")), order) { order = it }
        }
        val visible = list.filter {
            when (shown) {
                0 -> !it.earned
                1 -> !it.earned && it.type == "missable"
                2 -> it.type == "progression" || it.type == "win_condition"
                3 -> it.type == "win_condition"
                4 -> it.earned
                else -> true
            }
        }.let { all -> when (order) { 1 -> all.sortedByDescending { it.winners }; 2 -> all.sortedByDescending { it.points }; else -> all } }
        if (visible.isEmpty()) item {
            PanelNote(when { list.isEmpty() -> tr("This game has no achievements yet."); shown == 0 -> tr("All done."); shown == 1 -> tr("Nothing you can still miss."); shown == 2 || shown == 3 -> tr("RetroAchievements hasn't marked any for this game."); else -> tr("None yet.") })
        }
        items(visible, key = { it.id }) { a ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                WebPicture("https://media.retroachievements.org/Badge/${a.badge}${if (a.earned) "" else "_lock"}.png", Modifier.size(48.dp).clip(RoundedCornerShape(6.dp)))
                Column(Modifier.weight(1f).alpha(if (a.earned && shown != 4) 0.65f else 1f)) {
                    Text(a.title)
                    Text(a.description, color = quiet, fontSize = 14.sp, lineHeight = 18.sp)
                    val tag = when (a.type) { "missable" -> tr("Can be missed"); "progression" -> tr("Story"); "win_condition" -> tr("Beats the game"); else -> null }
                    if (tag != null) Text(tag, color = if (a.type == "missable") MaterialTheme.colorScheme.primary else quiet, fontSize = 13.sp)
                }
                Text("${a.points}", color = quiet)
            }
        }
    }
}

/** One line on the game's page. */
@Composable
fun AchievementsRow(app: MainActivity, game: Game) {
    val now = game.retroId?.let { Retro.progress[it] }
    LaunchedEffect(game.retroId) { if (game.retroId != null && Retro.connected(app)) tryOnline { Retro.load(app, game.retroId) } }
    LinkRow(tr("Achievements"), if (now != null) tr("{0} of {1} earned", now.earned, now.achievements.size) else if (Retro.connected(app)) "" else tr("Not connected")) { app.go(Place.Achievements(game.id)) }
}
