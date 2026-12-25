package app.duxludi

import org.json.JSONException
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineScope
import android.widget.Toast
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

@Composable
fun ManualScreen(app: MainActivity, gameId: String) {
    val game = Library.game(gameId)
    if (game == null) { // Deleted in another window.
        LaunchedEffect(Unit) { app.back() }
        return
    }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var words by rememberSaveable { mutableStateOf(game.name) }
    var asked by rememberSaveable { mutableStateOf(game.name) }
    /** Manuals for exactly this game, then others from the app's own list, then what a search at the archive finds. */
    var exact by remember { mutableStateOf<List<ManualHit>?>(null) }
    var close by remember { mutableStateOf(emptyList<ManualHit>()) }
    var hits by remember { mutableStateOf<List<ManualHit>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf<ManualHit?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    var job by remember { mutableStateOf<Job?>(null) }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant

    LaunchedEffect(asked) {
        hits = null
        problem = null
        val language = Lang.locale.language
        val (same, others) = withContext(Dispatchers.IO) {
            val same = ManualIndex.find(app, if (asked == game.name) game else Game("", asked), language)
            same to ManualIndex.like(app, asked, language) - same.toSet()
        }
        exact = same
        close = others
        problem = tryOnline { hits = withContext(Dispatchers.IO) { Manuals.search(asked) } }
    }
    fun save(hit: ManualHit) {
        if (saving != null) return
        saving = hit
        progress = 0f
        job = scope.launch {
            try {
                tryOnline {
                    val guide = withContext(Dispatchers.IO) { Manuals.download(hit, gameId) { ensureActive(); progress = it } }
                    Library.add(guide)
                    app.back()
                    app.goToGuide(guide.id)
                }?.let { app.say(it) }
            } finally {
                saving = null
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        Header(tr("Find a manual"), { app.back() })
        OutlinedTextField(
            words, { words = it }, Modifier.fillMaxWidth().padding(16.dp, 0.dp), singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); asked = words.trim() }),
        )
        saving?.let {
            Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tr("Saving {0}", it.title), maxLines = 1)
                    LinearProgressIndicator({ progress.coerceIn(0f, 1f) }, Modifier.fillMaxWidth().padding(top = 6.dp), drawStopIndicator = {})
                }
                TextButton({ job?.cancel() }) { Text(tr("Cancel")) }
            }
        }
        val same = exact ?: return@Column PanelNote(tr("Searching…"))
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            fun rows(name: String, list: List<ManualHit>) = items(list, key = { "$name ${it.id} ${it.file}" }) { ManualRow(it, enabled = saving == null) { save(it) } }
            if (same.isNotEmpty()) item { ListTitle(tr("For this game")) }
            rows("same", same)
            if (close.isNotEmpty()) item { ListTitle(tr("Similar names")) }
            rows("close", close)
            item { ListTitle(tr("Search results from the Internet Archive")) }
            val found = hits
            when {
                problem != null -> item { PanelNote(problem!!) }
                found == null -> item { PanelNote(tr("Searching…")) }
                found.isEmpty() -> item { PanelNote(if (same.isEmpty() && close.isEmpty()) tr("No manuals found. Try fewer words, or the name used in another country.") else tr("Nothing more was found.")) }
                else -> rows("found", found)
            }
            item { ListTitle(tr("Look on other sites")) }
            items(Sources.MANUAL_SITES, key = { it.id }) { site ->
                Column(Modifier.fillMaxWidth().clickable { app.go(Place.Web(gameId, site.search(Net.encode(asked).replace("+", "%20")))) }.padding(16.dp, 10.dp)) {
                    Text(tr(site.name))
                    Text(tr(site.about), color = quiet, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun ListTitle(text: String) = Text(text, Modifier.padding(16.dp, 14.dp, 16.dp, 4.dp), color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)

@Composable
private fun ManualRow(hit: ManualHit, enabled: Boolean, onClick: () -> Unit) = Column(Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(16.dp, 10.dp)) {
    Text(if (hit.console.isEmpty()) hit.title else Detect.title(hit.title))
    val about = about(hit)
    if (about.isNotEmpty()) Text(about, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
}

/** "SNES · English · 3 MB" */
private fun about(hit: ManualHit) = listOfNotNull(
    hit.console.ifEmpty { null },
    hit.languages.map { it.substringBefore('-') }.distinct().let { l -> if (l.size > 3) tr("{0} languages", l.size) else l.joinToString { Lang.nameOf(it) }.ifEmpty { null } },
    if (hit.bytes == 0L) null else (hit.bytes / 1_000_000).coerceAtLeast(1).let { if (hit.file == null) tr("Up to {0} MB", it) else "$it MB" },
).joinToString(" · ")

/** Gets manuals for many games, one after another. It goes on while the app is open, whatever screen is shown. */
object ManualRun {
    enum class State { WAITING, SAVING, SAVED, FAILED }

    /** Stands for the manual on the person's RomM server, among the choices from the app's list. */
    private const val ROMM = "RomM"

    class Row(val game: Game, val listed: List<ManualHit>) {
        var choices by mutableStateOf(listed)
        /** Games that came out on several consoles start without a choice, because the wrong manual is worse than none. */
        var choice by mutableStateOf(choices.singleOrNull())
        var state by mutableStateOf(State.WAITING)
        var progress by mutableFloatStateOf(0f)
    }

    val rows = mutableStateListOf<Row>()
    var job by mutableStateOf<Job?>(null)
        private set

    fun missing() = Library.games.filter { g -> Library.guidesOf(g.id).none(Manuals::isManual) }

    /** Looks up every game that has no manual yet. Rows that were there before keep their choice. */
    suspend fun look(app: MainActivity) {
        if (job != null) return
        val games = missing().sortedBy { Detect.key(it.name) }
        val language = Lang.locale.language
        val fresh = withContext(Dispatchers.IO) { games.map { Row(it, ManualIndex.find(app, it, language)) } }
        if (job != null) return
        val old = rows.associateBy { it.game.id }
        rows.clear()
        rows += fresh.map { row -> old[row.game.id]?.takeIf { it.game.name == row.game.name && it.listed == row.listed && it.state == State.WAITING } ?: row }
    }

    /** Asks the person's RomM server about every game, one after another. Its manual comes first, and is chosen unless the person chose another. */
    suspend fun askRomm(app: MainActivity) {
        if (!Romm.connected(app)) return
        var failed = 0
        for (row in rows.toList()) {
            if (row.choices.any { it.id == ROMM } || row.state == State.SAVED) continue
            val id = row.game.id
            if (Library.game(id)?.rommId !in Romm.info) {
                val problem = tryOnline { Romm.load(app, id) }
                // One odd game shouldn't hide the manuals of the rest, but a server that is off should end this soon.
                if (problem == null) failed = 0 else if (++failed == 3) return app.say(problem) else continue
            }
            if (row.choices.any { it.id == ROMM }) continue // The other window was faster.
            val manual = Romm.manualOf(id) ?: continue
            val hit = ManualHit(ROMM, manual.title, manual.bytes, ROMM, file = manual.path)
            val untouched = row.choice == row.listed.singleOrNull()
            row.choices = listOf(hit) + row.listed
            if (untouched && row.state == State.WAITING) row.choice = hit
        }
    }

    fun chosen() = rows.filter { it.choice != null && it.state != State.SAVED }

    /** Outlives the window that started it, which closes when it moves to the other screen. Not "immediate", so that [job] is set before the work can end. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun start(c: Context) {
        if (job != null) return
        val app = c.applicationContext
        fun say(message: String) = Toast.makeText(app, message, Toast.LENGTH_LONG).show()
        val todo = chosen()
        job = scope.launch {
            try {
                var failed = 0
                for (row in todo) {
                    val hit = row.choice ?: continue
                    if (Library.game(row.game.id) == null) continue
                    if (Library.guidesOf(row.game.id).any(Manuals::isManual)) { row.state = State.SAVED; continue } // Saved by hand in the meantime.
                    row.progress = 0f
                    row.state = State.SAVING
                    try {
                        save(app, row, hit)
                        row.state = State.SAVED
                        failed = 0
                    } catch (e: HttpProblem) {
                        row.state = State.FAILED
                        if (e.code == 429) return@launch say(tr("The Internet Archive asks for a break. Try again in a few minutes."))
                        if (e.code >= 500 && ++failed == 3) return@launch say(tr("The connection failed"))
                    } catch (e: Unreadable) { // The connection is fine.
                        row.state = State.FAILED
                        failed = 0
                    } catch (e: IOException) {
                        row.state = State.FAILED
                        if ("ENOSPC" in e.message.orEmpty()) return@launch say(tr("There is no room left on this device"))
                        if (++failed == 3) return@launch say(tr("The connection failed"))
                    } catch (e: JSONException) { // The archive's page about this one is broken. The next may be fine.
                        row.state = State.FAILED
                    }
                    if (hit.id != ROMM) delay(1000) // The archive asks automatic downloads to go slowly.
                }
                say(tr("{0} manuals saved", todo.count { it.state == State.SAVED }))
            } finally {
                rows.filter { it.state == State.SAVING }.forEach { it.state = State.WAITING }
                job = null
            }
        }
    }

    private suspend fun save(c: Context, row: Row, hit: ManualHit) {
        val guide = if (hit.id == ROMM) coroutineScope { Romm.manual(c, row.game) { ensureActive(); row.progress = it } } ?: throw IOException(tr("RomM doesn't have that any more"))
        else withContext(Dispatchers.IO) { Manuals.download(hit, row.game.id) { ensureActive(); row.progress = it } }
        if (Library.game(row.game.id) != null) Library.add(guide) else withContext(Dispatchers.IO) { Library.guideDir(guide.id).deleteRecursively() }
    }

    fun stop() { job?.cancel() }
}

@Composable
fun AllManualsScreen(app: MainActivity) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    var ready by remember { mutableStateOf(ManualRun.job != null) }
    var choosing by remember { mutableStateOf<ManualRun.Row?>(null) }
    LaunchedEffect(Unit) { ManualRun.look(app); ready = true; ManualRun.askRomm(app) }
    Column(Modifier.fillMaxSize()) {
        Header(tr("Manuals for all games"), { app.back() })
        if (!ready) return@Column PanelNote(tr("Searching…"))
        val found = ManualRun.rows.filter { it.choices.isNotEmpty() }
        val none = ManualRun.rows.filter { it.choices.isEmpty() }
        val chosen = ManualRun.chosen()
        if (ManualRun.rows.isEmpty()) return@Column PanelNote(tr("Every game has a manual."))
        if (found.isNotEmpty()) Row(Modifier.padding(16.dp, 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val size = chosen.sumOf { it.choice!!.bytes } / 1_000_000
            Text(
                if (ManualRun.job != null) tr("Saving {0} of {1}", found.count { it.state == ManualRun.State.SAVED } + 1, found.count { it.choice != null })
                else if (chosen.isEmpty() && found.any { it.state == ManualRun.State.SAVED }) tr("{0} manuals saved", found.count { it.state == ManualRun.State.SAVED })
                else tr("{0} manuals chosen, about {1} MB", chosen.size, size.coerceAtLeast(1)),
                Modifier.weight(1f), color = quiet,
            )
            if (ManualRun.job != null) TextButton({ ManualRun.stop() }) { Text(tr("Stop")) }
            else Button({ ManualRun.start(app) }, enabled = chosen.isNotEmpty()) { Text(tr("Download")) }
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            items(found, key = { it.game.id }) { row ->
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = ManualRun.job == null && row.state != ManualRun.State.SAVED) {
                        if (row.choices.size > 1) choosing = row else row.choice = if (row.choice == null) row.choices[0] else null
                    }.padding(16.dp, 4.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(row.game.name)
                        val hit = row.choice
                        Text(
                            when {
                                row.state == ManualRun.State.SAVED -> tr("Saved")
                                row.state == ManualRun.State.FAILED -> tr("This manual could not be downloaded.")
                                hit != null -> about(hit)
                                row.choices.size > 1 -> tr("Choose a console") + ": " + row.choices.joinToString { it.console }
                                else -> tr("Left out")
                            }, color = if (hit == null && row.choices.size > 1) MaterialTheme.colorScheme.primary else quiet, fontSize = 13.sp,
                        )
                        if (row.state == ManualRun.State.SAVING) LinearProgressIndicator({ row.progress.coerceIn(0f, 1f) }, Modifier.fillMaxWidth().padding(top = 6.dp), drawStopIndicator = {})
                    }
                    Checkbox(row.choice != null, null, Modifier.padding(12.dp))
                }
            }
            if (none.isNotEmpty()) item { ListTitle(tr("Not in the list. Tap one to search the web.")) }
            items(none, key = { it.game.id }) { row -> Text(row.game.name, Modifier.fillMaxWidth().clickable { app.go(Place.Manuals(row.game.id)) }.padding(16.dp, 12.dp)) }
        }
    }
    choosing?.let { row ->
        AlertDialog(
            { choosing = null }, modifier = Modifier.dialogEdge(), title = { Text(row.game.name) },
            text = {
                LazyColumn {
                    items(row.choices) { hit -> Text(about(hit), Modifier.fillMaxWidth().clickable { row.choice = hit; choosing = null }.padding(vertical = 14.dp)) }
                    item { Text(tr("Leave this game out"), Modifier.fillMaxWidth().clickable { row.choice = null; choosing = null }.padding(vertical = 14.dp)) }
                }
            },
            confirmButton = { TextButton({ choosing = null }) { Text(tr("Cancel")) } },
        )
    }
}
