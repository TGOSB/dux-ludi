package app.duxludi

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.text.DateFormat

@Composable
fun Header(title: String, onBack: (() -> Unit)?, tools: @Composable RowScope.() -> Unit = {}) =
    Row(Modifier.fillMaxWidth().padding(start = if (onBack == null) 16.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
        onBack?.let { Tool(Icons.Back, tr("Back"), onClick = it) }
        Text(title, Modifier.weight(1f), fontFamily = FontFamily.Serif, fontSize = 22.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        tools()
    }

@Composable
fun HomeScreen(app: MainActivity) {
    var adding by rememberSaveable { mutableStateOf(false) }
    var theming by rememberSaveable { mutableStateOf(false) }
    val s = Library.settings
    val games = if (s.byName) Library.games.sortedBy { Detect.key(it.name) } else Library.games.sortedByDescending { it.opened }
    val last = Library.guides.filter { it.opened > 0 }.maxByOrNull { it.opened }
    Column(Modifier.fillMaxSize()) {
        Header("Dux Ludi", null) {
            Tool(Icons.Add, tr("Add a game")) { adding = true }
            if (Screens.other(app) != null) Tool(Icons.Swap, tr("Move to the other screen")) { app.swapScreens() }
            Tool(Icons.Theme, tr("Theme")) { theming = true }
            Tool(Icons.Tune, tr("Settings")) { app.go(Place.Preferences) }
        }
        NowPlayingRow(app)
        ReadyRow(app)
        if (games.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                Text(tr("What are you playing?"), fontFamily = FontFamily.Serif, fontSize = 24.sp)
                Text(tr("Add a game, then find a guide for it online or bring your own files."), Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button({ adding = true }) { Text(tr("Add a game")) }
                TextButton({ app.go(Place.Monthly) }) { Text(tr("See the Game of the Month")) }
            }
        } else {
            LazyVerticalGrid(
                if (s.rows) GridCells.Fixed(1) else GridCells.Adaptive(118.dp), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 24.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(if (s.rows) 4.dp else 14.dp),
            ) {
                last?.let { g ->
                    item(key = "last", span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.padding(bottom = if (s.rows) 8.dp else 0.dp)) { GuideRow(app, g, Library.game(g.gameId)?.name) } }
                }
                items(games, key = { it.id }) { if (s.rows) GameRow(it) { app.go(Place.OfGame(it.id)) } else GameTile(it) { app.go(Place.OfGame(it.id)) } }
                if (ManualRun.missing().size > 1) item(key = "manuals", span = { GridItemSpan(maxLineSpan) }) {
                    TextButton({ app.go(Place.AllManuals) }) { Text(tr("Get manuals for all games")) }
                }
            }
        }
    }
    if (theming) AlertDialog(
        { theming = false }, modifier = Modifier.dialogEdge(), title = { Text(tr("Theme")) },
        text = { ThemePicker(Modifier.verticalScroll(rememberScrollState()), sample = 80.dp) },
        confirmButton = { TextButton({ theming = false }) { Text(tr("Done")) } },
    )
    if (adding) NameDialog(tr("Add a game"), tr("Game name"), "", { adding = false }, more = {
        TextButton({ adding = false; app.go(Place.Monthly) }) { Text(tr("See the Game of the Month")) }
    }) { app.startGame(it) }
}

/** Offers a new version of the app that has already been downloaded. */
@Composable
private fun ReadyRow(app: MainActivity) {
    val release = Updates.ready ?: return
    var hidden by rememberSaveable { mutableStateOf("") }
    var installing by remember { mutableStateOf(false) }
    if (hidden == release.version) return
    Row(Modifier.padding(start = 16.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(tr("Dux Ludi {0} is ready to install.", release.version), Modifier.weight(1f), fontSize = 15.sp)
        Button({
            app.lifecycleScope.launch {
                installing = true
                tryOnline { Updates.install(app, Updates.fetch(app, release) {})?.let { throw IOException(it) } }?.let(app::say)
                installing = false
            }
        }, enabled = !installing) { Text(tr("Update")) }
        Tool(Icons.Close, tr("Hide this")) { hidden = release.version }
    }
}

/** Shows the detected game, or how to turn detection on. */
@Composable
private fun NowPlayingRow(app: MainActivity) {
    val s = Library.settings
    val playing = app.playing
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    var choosing by remember { mutableStateOf(false) }
    if (playing == null) {
        if (s.detectionHint && s.cocoonFolder == null && s.retroArchFolder == null) Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Dux Ludi can open guides for the game you're playing."), Modifier.weight(1f), color = quiet, fontSize = 14.sp)
            TextButton({ app.go(Place.Preferences) }) { Text(tr("Set up")) }
            Tool(Icons.Close, tr("Hide this")) { Library.update(s.copy(detectionHint = false)) }
        }
        return
    }
    val title = playing.title
    val game = title?.let { Detect.match(it, Library.games) }
    if (title == null) Row(Modifier.padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(tr("{0} is open, but it doesn't say which game it's running.", playing.appLabel), Modifier.weight(1f).padding(vertical = 6.dp), color = quiet, fontSize = 14.sp)
        if (Library.games.isNotEmpty()) TextButton({ choosing = true }) { Text(tr("Choose")) }
    } else Row(Modifier.padding(start = 16.dp, end = 8.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(tr("Playing now"), color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)
            Text(game?.name ?: Detect.title(title), maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 17.sp, lineHeight = 21.sp)
        }
        if (game != null) Button({ app.openGame(game) }) { Text(tr("Open guide")) } else {
            if (Library.games.isNotEmpty()) TextButton({ choosing = true }) { Text(tr("Match")) }
            Button({ app.startGame(Detect.title(title)) }) { Text(tr("Add game")) }
        }
    }
    if (choosing) AlertDialog(
        { choosing = false }, modifier = Modifier.dialogEdge(), title = { Text(tr("Which of your games is this?")) },
        text = {
            LazyColumn {
                items(Library.games.sortedByDescending { it.opened }) { g ->
                    Text(g.name, Modifier.fillMaxWidth().clickable {
                        choosing = false
                        if (title != null) Library.update(g.copy(roms = (g.roms + Detect.key(title)).distinct()))
                        app.openGame(g)
                    }.padding(vertical = 14.dp))
                }
            }
        },
        confirmButton = { TextButton({ choosing = false }) { Text(tr("Cancel")) } },
    )
}

@Composable
private fun GameTile(game: Game, onClick: () -> Unit) = Column(Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick)) {
    val cover by produceState<ImageBitmap?>(null, game.cover) { value = withContext(Dispatchers.IO) { loadCover(game) } }
    Box(Modifier.fillMaxWidth().aspectRatio(1f).raised(RoundedCornerShape(6.dp)), Alignment.Center) {
        val image = cover
        if (image != null) Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(game.name.take(1).uppercase(), color = MaterialTheme.colorScheme.primary, fontFamily = FontFamily.Serif, fontSize = 56.sp)
    }
    Text(game.name, Modifier.padding(vertical = 6.dp), maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 15.sp, lineHeight = 19.sp)
}

/** A game as one line, for long lists. */
@Composable
private fun GameRow(game: Game, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick).padding(vertical = 4.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    val cover by produceState<ImageBitmap?>(null, game.cover) { value = withContext(Dispatchers.IO) { loadCover(game) } }
    Box(Modifier.size(44.dp).raised(RoundedCornerShape(4.dp)), Alignment.Center) {
        val image = cover
        if (image != null) Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(game.name.take(1).uppercase(), color = MaterialTheme.colorScheme.primary, fontFamily = FontFamily.Serif, fontSize = 22.sp)
    }
    Text(game.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 17.sp)
    val count = Library.guides.count { it.gameId == game.id }
    Text(if (count == 1) tr("1 guide") else tr("{0} guides", count), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
}

private fun loadCover(game: Game): ImageBitmap? = Library.cover(game)?.let { loadPicture(it, 400) }

/** Reads a picture, shrunk so that its short side stays at or above [side] pixels if it was that large. */
fun loadPicture(file: java.io.File, side: Int): ImageBitmap? {
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(file.path, it) }
    // Android refuses to draw pictures over 100 MB, whatever their shape.
    val sample = generateSequence(1) { it * 2 }.first { minOf(size.outWidth, size.outHeight) / (it * 2) < side && size.outWidth.toLong() / it * (size.outHeight / it) < 24_000_000 }
    return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GuideRow(app: MainActivity, guide: Guide, gameName: String? = null) {
    var menu by remember { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().raised(RoundedCornerShape(6.dp)), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clickable { app.goToGuide(guide.id) }.padding(14.dp, 10.dp)) {
            Text(guide.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 16.sp, lineHeight = 20.sp)
            val read = when {
                guide.kind == Kind.LINK -> Uri.parse(guide.source.orEmpty()).host.orEmpty().removePrefix("www.")
                guide.opened == 0L -> tr("not started")
                guide.progress >= 0.995f -> tr("finished")
                else -> tr("{0}% read", (guide.progress * 100).toInt())
            }
            val bytes by produceState(0L, guide.id, guide.file) { if (guide.kind != Kind.LINK) value = withContext(Dispatchers.IO) { Library.bytesOf(guide) } }
            Text(listOfNotNull(gameName, tr(guide.kind.label), if (bytes == 0L) null else Formatter.formatShortFileSize(app, bytes), read).joinToString(", "), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            if (guide.opened > 0 && guide.kind != Kind.LINK) LinearProgressIndicator({ guide.progress.coerceIn(0f, 1f) }, Modifier.fillMaxWidth().padding(top = 6.dp).height(2.dp), trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), drawStopIndicator = {})
        }
        Box {
            Tool(Icons.More, tr("More for this guide")) { menu = true }
            DropdownMenu(menu, { menu = false }, border = edge()) {
                if (guide.kind != Kind.LINK) {
                    if (Screens.other(app) != null) DropdownMenuItem({ Text(tr("Open on the other screen")) }, { menu = false; app.openOnOtherScreen(guide.id) })
                    DropdownMenuItem({ Text(tr("Open in another window")) }, { menu = false; app.openAnother(guide.id) })
                }
                DropdownMenuItem({ Text(tr("Rename")) }, { menu = false; renaming = true })
                DropdownMenuItem({ Text(tr("Delete")) }, { menu = false; deleting = true })
            }
        }
    }
    if (renaming) NameDialog(tr("Rename guide"), tr("Title"), guide.title, { renaming = false }) { Library.update(guide.copy(title = it)) }
    if (deleting) ConfirmDialog(tr("Delete this guide?"), tr("\"{0}\" and your place in it will be removed from this device.", guide.title), tr("Delete"), { deleting = false }) { Library.delete(guide) }
}

@Composable
fun LinkRow(title: String, detail: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick).padding(vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(title)
        Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    HorizontalDivider()
}

@Composable
fun GameScreen(app: MainActivity, gameId: String) {
    // It may have been deleted in the window on the other screen.
    val game = Library.game(gameId) ?: return LaunchedEffect(Unit) { app.back() }
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var linking by rememberSaveable { mutableStateOf(false) }

    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch { importing = true; importAll(app, uris, gameId); importing = false }
    }
    val picture = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            app.contentResolver.openInputStream(uri)?.use { Library.setCover(Library.game(gameId) ?: game, it) }
        } catch (e: IOException) {
            app.say(tr("That picture could not be read"))
        } catch (e: SecurityException) {
            app.say(tr("That picture could not be read"))
        }
    }
    Column(Modifier.fillMaxSize()) {
        Header(game.name, { app.back() }) {
            Box {
                Tool(Icons.More, tr("More for this game")) { menu = true }
                DropdownMenu(menu, { menu = false }, border = edge()) {
                    DropdownMenuItem({ Text(tr("Add a link")) }, { menu = false; linking = true })
                    DropdownMenuItem({ Text(tr("Find a cover")) }, { menu = false; app.go(Place.Cover(gameId)) })
                    DropdownMenuItem({ Text(tr("Use my own cover picture")) }, { menu = false; picture.launch(arrayOf("image/*")) })
                    DropdownMenuItem({ Text(tr("Rename")) }, { menu = false; renaming = true })
                    DropdownMenuItem({ Text(tr("Delete game")) }, { menu = false; deleting = true })
                }
            }
        }
        val guides = Library.guidesOf(gameId)
        LazyColumn(contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button({ app.go(Place.Web(gameId, preferred = true)) }) { Text(tr("Find online")) }
                    OutlinedButton({ app.go(Place.Manuals(gameId)) }) { Text(tr("Find manual")) }
                    OutlinedButton({ files.launch(arrayOf("*/*")) }, enabled = !importing) { Text(if (importing) tr("Adding…") else tr("Add files")) }
                }
            }
            item {
                val tasks = Library.checklist(gameId)
                LinkRow(tr("Checklist"), if (tasks.isEmpty()) tr("Empty") else tr("{0} of {1} done", tasks.count { it.done }, tasks.size)) { app.go(Place.Tasks(gameId)) }
                AchievementsRow(app, game)
                AboutRow(app, game)
            }
            if (guides.isEmpty()) item { PanelNote(tr("No guides yet.")) }
            items(guides, key = { it.id }) { GuideRow(app, it) }
            if (guides.any { it.kind != Kind.LINK }) item {
                val size by produceState(0L, guides.map { it.id }) { value = withContext(Dispatchers.IO) { guides.sumOf { Library.size(it) } } }
                if (size > 0) Text(tr("{0} on this device", android.text.format.Formatter.formatShortFileSize(app, size)), Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            }
        }
    }
    if (linking) NameDialog(tr("Add a link"), tr("Web address"), "", { linking = false }, web = true) { typed ->
        val address = if ("://" in typed) typed else "https://$typed"
        Library.addLink(gameId, Uri.parse(address).let { (it.host.orEmpty().removePrefix("www.") + it.path.orEmpty()).trimEnd('/') }, address)
    }
    if (renaming) NameDialog(tr("Rename game"), tr("Game name"), game.name, { renaming = false }) { Library.update(game.copy(name = it)) }
    if (deleting) ConfirmDialog(
        tr("Delete {0}?", game.name), tr("Its {0} guides and its checklist will be removed from this device.", Library.guidesOf(gameId).size), tr("Delete"), { deleting = false },
    ) { app.back(); Library.delete(game) }
}

suspend fun importAll(app: MainActivity, uris: List<Uri>, gameId: String): Guide? {
    var last: Guide? = null
    for (uri in uris) {
        try {
            val guide = withContext(Dispatchers.IO) { Importer.fromUri(app, uri, gameId) }
            Library.add(guide)
            last = guide
        } catch (e: IOException) {
            app.say(e.message ?: tr("A file could not be added"))
        } catch (e: SecurityException) {
            app.say(tr("The other app did not allow that file to be read"))
        }
    }
    return last
}

/** Shown when another app sends a file to Dux Ludi. */
@Composable
fun ChooseGame(app: MainActivity) {
    var adding by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun cancel() { app.incoming = emptyList(); app.sharedLink = null }
    fun put(gameId: String) {
        val uris = app.incoming
        val link = app.sharedLink
        cancel()
        if (link != null) return app.go(Place.Web(gameId, link))
        app.lifecycleScope.launch { importAll(app, uris, gameId)?.let { app.goToGuide(it.id) } }
    }
    if (adding) return NameDialog(tr("Add a game"), tr("Game name"), "", { adding = false }) { put(Library.addGame(it).id) }
    AlertDialog(
        { cancel() }, modifier = Modifier.dialogEdge(),
        confirmButton = { TextButton({ adding = true }) { Text(tr("New game")) } },
        dismissButton = { TextButton({ cancel() }) { Text(tr("Cancel")) } },
        title = { Text(tr("Which game is this for?")) },
        text = {
            LazyColumn {
                items(Library.games.sortedByDescending { it.opened }) { g ->
                    Text(g.name, Modifier.fillMaxWidth().clickable { put(g.id) }.padding(vertical = 14.dp))
                }
            }
        },
    )
}

@Composable
fun ChecklistScreen(app: MainActivity, gameId: String) {
    val items = Library.checklist(gameId)
    var text by rememberSaveable { mutableStateOf("") }
    fun add() {
        val new = text.lines().map { it.trim().removePrefix("- ").trim() }.filter { it.isNotEmpty() }.map { CheckItem(it, false) }
        if (new.isNotEmpty()) Library.setChecklist(gameId, items + new)
        text = ""
    }
    Column(Modifier.fillMaxSize()) {
        Header(tr("Checklist"), { app.back() }) {
            if (items.any { it.done }) TextButton({ Library.setChecklist(gameId, items.filterNot { it.done }) }) { Text(tr("Clear done")) }
        }
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                text, { text = it }, Modifier.weight(1f), placeholder = { Text(tr("Add an item, or paste a list")) }, maxLines = 3,
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { add() }),
            )
            Tool(Icons.Add, tr("Add")) { add() }
        }
        LazyColumn(Modifier.padding(top = 8.dp)) {
            itemsIndexed(items) { i, item ->
                Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    CheckRow(gameId, items, i, item, Modifier.weight(1f))
                    Tool(Icons.Close, tr("Remove item")) { Library.setChecklist(gameId, items.toMutableList().also { it.removeAt(i) }) }
                }
            }
        }
    }
}

@Composable
fun PreferencesScreen(app: MainActivity) {
    val s = Library.settings
    var restoring by remember { mutableStateOf<Uri?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch {
            busy = tr("Backing up…")
            val index = Library.snapshot()
            app.say(try {
                withContext(Dispatchers.IO) { (app.contentResolver.openOutputStream(uri) ?: throw IOException()).use { Library.backup(index, it) } }
                tr("Backup saved")
            } catch (e: IOException) { tr("The backup could not be written") })
            busy = null
        }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { restoring = it }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Header(tr("Settings"), { app.back() })
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Title(tr("Theme"))
            ThemePicker()
            LanguageRow()
            Title(tr("Library"))
            Choices(listOf(tr("Covers"), tr("List")), if (s.rows) 1 else 0) { Library.update(s.copy(rows = it == 1)) }
            Choices(listOf(tr("Latest first"), tr("By name")), if (s.byName) 1 else 0) { Library.update(s.copy(byName = it == 1)) }
            val bytes by produceState<Long?>(null, Library.guides.size) {
                val all = Library.guides.toList()
                value = withContext(Dispatchers.IO) { all.sumOf(Library::bytesOf) }
            }
            bytes?.let { Text(tr("Your guides take up {0}", Formatter.formatShortFileSize(app, it)), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Title(tr("Finding guides"))
            SourceSettings(app)
            Title(tr("Game detection"))
            DetectionSettings(app)
            Title(tr("Accounts"))
            var retro by remember { mutableStateOf(Accounts.get(app, Accounts.RETRO_NAME)) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(if (retro.isEmpty()) tr("RetroAchievements: connect from any game's page") else "RetroAchievements: $retro", Modifier.weight(1f))
                if (retro.isNotEmpty()) TextButton({ Retro.disconnect(app); retro = "" }) { Text(tr("Disconnect")) }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val romm = Romm.address(app)
                Text(if (romm.isEmpty()) tr("RomM: your own game library server") else "RomM: ${romm.substringAfter("://")}", Modifier.weight(1f))
                TextButton({ app.go(Place.RommSetup) }) { Text(if (romm.isEmpty()) tr("Set up") else tr("Change")) }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Answers from guides"), Modifier.weight(1f))
                TextButton({ app.go(Place.AnswerSetup) }) { Text(if (Ask.ready(app)) tr("Change") else tr("Set up")) }
            }
            ScreenScraperRow(app)
            Title(tr("Reading"))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Text size"), Modifier.weight(1f))
                TextButton({ Library.update(s.copy(textSize = (s.textSize - 1).coerceAtLeast(9))) }) { Text("A−") }
                Text("${s.textSize}")
                TextButton({ Library.update(s.copy(textSize = (s.textSize + 1).coerceAtMost(40))) }) { Text("A+") }
            }
            Choices(FONTS.keys.toList(), FONTS.keys.indexOf(s.font)) { Library.update(s.copy(font = FONTS.keys.elementAt(it))) }
            Toggle(tr("Justify text"), null, s.justify) { Library.update(s.copy(justify = it)) }
            Toggle(tr("Keep the screen on while reading"), null, s.keepScreenOn) { Library.update(s.copy(keepScreenOn = it)) }
            Title(tr("Two screens"))
            Toggle(tr("Open on the smaller screen"), tr("On a Thor, that is the bottom one"), s.smallScreenFirst) { Library.update(s.copy(smallScreenFirst = it)) }
            Toggle(tr("Leave the controller with the game"), tr("While you read, buttons keep going to the other screen. Turn off to page with L1 and R1."), s.handsOff) { Library.update(s.copy(handsOff = it)) }
            StickSpeed()
            OutlinedButton({ app.openAnother() }) { Text(tr("Open another window")) }
            Text(tr("A, B and the D-pad work everywhere. In a guide, L1 and R1 turn pages, L2 and R2 change section, X opens the contents, Y the bookmarks and Start the reading settings."), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            Title(tr("Backup"))
            Text(tr("Deleting the app deletes your guides, so keep a backup somewhere else."), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ backup.launch("dux-ludi-backup.zip") }, enabled = busy == null) { Text(busy ?: tr("Back up")) }
                OutlinedButton({ restore.launch(arrayOf("application/zip", "application/octet-stream")) }, enabled = busy == null) { Text(tr("Restore")) }
            }
            Title(tr("About"))
            UpdateRow(app)
            Toggle(tr("Download updates automatically"), tr("On Wi-Fi, while the app is open. You still choose when to install."), s.autoUpdate) { Library.update(s.copy(autoUpdate = it)) }
            Spacer(Modifier.height(32.dp))
        }
    }
    restoring?.let { uri ->
        ConfirmDialog(tr("Restore this backup?"), tr("It replaces all {0} guides now on this device.", Library.guides.size), tr("Restore"), { restoring = null }) {
            app.lifecycleScope.launch {
                busy = tr("Restoring…")
                app.say(try {
                    val index = withContext(Dispatchers.IO) { (app.contentResolver.openInputStream(uri) ?: throw IOException()).use { Library.unpack(it) } }
                    Library.adopt(index)
                    Lang.use(app, Library.settings.language)
                    tr("Library restored")
                } catch (e: IOException) { tr("The backup could not be read") }
                catch (e: IllegalArgumentException) { e.message ?: tr("This file is not a Dux Ludi backup") }
                catch (e: org.json.JSONException) { tr("This backup is damaged") })
                busy = null
            }
        }
    }
}

@Composable
private fun UpdateRow(app: MainActivity) {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var found by remember { mutableStateOf<Release?>(null) }
    var busy by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Dux Ludi ${BuildConfig.VERSION_NAME}")
            status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        OutlinedButton({
            scope.launch {
                busy = true
                status = tr("Checking…")
                var release: Release? = null
                status = tryOnline { release = withContext(Dispatchers.IO) { Updates.check() } } ?: if (release == null) tr("This is the latest version") else null
                found = release
                busy = false
            }
        }, enabled = !busy) { Text(tr("Check for updates")) }
    }
    found?.let { release ->
        ConfirmDialog(tr("Update to {0}?", release.version), release.notes.ifEmpty { tr("Your guides and settings stay.") }, tr("Update"), { found = null }) {
            app.lifecycleScope.launch {
                busy = true
                status = tryOnline {
                    val file = Updates.fetch(app, release) { status = tr("Downloading, {0}%", (it * 100).toInt()) }
                    status = tr("Waiting for Android")
                    Updates.install(app, file)?.let { throw IOException(it) }
                }
                busy = false
            }
        }
    }
}

@Composable
private fun DetectionSettings(app: MainActivity) {
    val s = Library.settings
    val scope = rememberCoroutineScope()
    var sees by remember { mutableStateOf(Watcher.canSeeFront(app)) }
    LifecycleResumeEffect(Unit) {
        sees = Watcher.canSeeFront(app)
        onPauseOrDispose {}
    }
    @Composable
    fun Folder(name: String, linked: String?, files: List<String>, last: () -> Started?, save: (String?) -> Unit) {
        val found by produceState<Started?>(null, linked) { value = withContext(Dispatchers.IO) { last() } }
        val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) scope.launch {
                if (withContext(Dispatchers.IO) { Watcher.has(app, uri.toString(), files) }) {
                    Watcher.keepAccess(app, uri)
                    save(uri.toString())
                } else app.say(tr("{0}'s record of games isn't in that folder. Pick the folder called {1}.", name, name))
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (linked != null) tr("{0} is linked", name) else tr("{0} folder", name))
                found?.let {
                    // RetroArch doesn't record when, but an old date shows that the wrong copy of Cocoon's folder is linked.
                    val date = if (name == "Cocoon") ", " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(it.time) else ""
                    Text(tr("Last game: {0}{1}", Detect.title(it.title), date), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (linked != null) TextButton({ save(null) }) { Text(tr("Unlink")) } else Button({ pick.launch(Watcher.pickerStart(name)) }) { Text(tr("Link folder")) }
        }
    }
    Text(tr("Link RetroArch to detect the games it runs, also when Avalon or another launcher starts them. If you use Cocoon, link it too, for games in other emulators. The records stay on this device."), color = MaterialTheme.colorScheme.onSurfaceVariant)
    Folder("RetroArch", s.retroArchFolder, Watcher.RETROARCH, { Watcher.retroArch(app, Library.settings) }) { Library.update(Library.settings.copy(retroArchFolder = it)) }
    Folder("Cocoon", s.cocoonFolder, Watcher.COCOON, { Watcher.cocoon(app, Library.settings) }) { Library.update(Library.settings.copy(cocoonFolder = it)) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(tr("See which app is open"))
            Text(
                if (sees) tr("Allowed") else tr("Detects Android games, and notices when you quit. In the list, turn on Dux Ludi."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OutlinedButton({
            try {
                app.startActivity(Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS))
            } catch (e: ActivityNotFoundException) {
                app.say(tr("This device has no usage access settings"))
            }
        }) { Text(if (sees) tr("Change") else tr("Allow")) }
    }
    Toggle(tr("Go to the game by itself"), tr("When the library is showing and a new game starts"), s.follow) { Library.update(s.copy(follow = it)) }
}

@Composable
private fun Title(text: String) = Text(text, Modifier.padding(top = 16.dp), color = MaterialTheme.colorScheme.primary, fontFamily = FontFamily.Serif, fontSize = 18.sp)

@Composable
fun NameDialog(
    title: String, label: String, start: String, onClose: () -> Unit, action: String = if (start.isEmpty()) tr("Add") else tr("Rename"), web: Boolean = false,
    more: (@Composable () -> Unit)? = null, onDone: (String) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(start) }
    fun finish() { if (text.isNotBlank()) { onClose(); onDone(text.trim()) } }
    AlertDialog(
        onClose, modifier = Modifier.dialogEdge(), title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    text, { text = it }, label = { Text(label) }, singleLine = true,
                    keyboardOptions = if (web) KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done) else KeyboardOptions(KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { finish() }),
                )
                more?.invoke()
            }
        },
        confirmButton = { TextButton({ finish() }, enabled = text.isNotBlank()) { Text(action) } },
        dismissButton = { TextButton(onClose) { Text(tr("Cancel")) } },
    )
}

@Composable
fun ConfirmDialog(title: String, text: String, action: String, onClose: () -> Unit, onDone: () -> Unit) = AlertDialog(
    onClose, modifier = Modifier.dialogEdge(), title = { Text(title) }, text = { Text(text) },
    confirmButton = { TextButton({ onClose(); onDone() }) { Text(action) } },
    dismissButton = { TextButton(onClose) { Text(tr("Cancel")) } },
)
