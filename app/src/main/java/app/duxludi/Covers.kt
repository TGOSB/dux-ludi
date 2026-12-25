package app.duxludi

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Box art from RetroArch's own collection. Its game lists say which names have a picture. */
object Covers {
    private const val LISTS = "https://raw.githubusercontent.com/libretro/libretro-database/master/"
    private const val PICTURES = "https://cdn.jsdelivr.net/gh/libretro-thumbnails/"
    private const val CARTRIDGES = "metadat/no-intro/"
    private const val DISCS = "metadat/redump/"

    /** Collection name to the folder its list is in. */
    val SYSTEMS: Map<String, String> = linkedMapOf(
        "Nintendo - Nintendo Entertainment System" to CARTRIDGES, "Nintendo - Super Nintendo Entertainment System" to CARTRIDGES,
        "Nintendo - Nintendo 64" to CARTRIDGES, "Nintendo - GameCube" to DISCS, "Nintendo - Wii" to DISCS, "Nintendo - Wii U" to "dat/",
        "Nintendo - Game Boy" to CARTRIDGES, "Nintendo - Game Boy Color" to CARTRIDGES, "Nintendo - Game Boy Advance" to CARTRIDGES,
        "Nintendo - Nintendo DS" to CARTRIDGES, "Nintendo - Nintendo 3DS" to CARTRIDGES, "Nintendo - Virtual Boy" to CARTRIDGES,
        "Sony - PlayStation" to DISCS, "Sony - PlayStation 2" to DISCS, "Sony - PlayStation Portable" to CARTRIDGES, "Sony - PlayStation Vita" to CARTRIDGES,
        "Sega - Master System - Mark III" to CARTRIDGES, "Sega - Mega Drive - Genesis" to CARTRIDGES, "Sega - Mega-CD - Sega CD" to DISCS,
        "Sega - 32X" to CARTRIDGES, "Sega - Saturn" to DISCS, "Sega - Dreamcast" to DISCS, "Sega - Game Gear" to CARTRIDGES,
        "NEC - PC Engine - TurboGrafx 16" to CARTRIDGES, "NEC - PC Engine CD - TurboGrafx-CD" to DISCS,
        "SNK - Neo Geo Pocket Color" to CARTRIDGES, "SNK - Neo Geo CD" to DISCS, "FBNeo - Arcade Games" to "metadat/fbneo-split/", "MAME" to "metadat/mame/",
        "Atari - 2600" to CARTRIDGES, "Atari - 5200" to CARTRIDGES, "Atari - 7800" to CARTRIDGES, "Atari - Lynx" to CARTRIDGES, "Atari - Jaguar" to CARTRIDGES,
        "Bandai - WonderSwan" to CARTRIDGES, "Bandai - WonderSwan Color" to CARTRIDGES, "Coleco - ColecoVision" to CARTRIDGES, "Mattel - Intellivision" to CARTRIDGES,
        "Commodore - 64" to CARTRIDGES, "Commodore - Amiga" to CARTRIDGES, "Microsoft - MSX" to CARTRIDGES, "Microsoft - Xbox" to DISCS,
        "The 3DO Company - 3DO" to DISCS, "DOS" to "dat/",
    )

    private val UNFINISHED = Regex("""\((Beta|Proto|Demo|Sample|Unl|Pirate|Aftermarket|Hack)""")

    /** "Nintendo - Super Nintendo Entertainment System" reads better without the maker in front. */
    fun label(system: String) = system.substringAfter(" - ").replace(" - ", ", ")

    fun address(system: String, name: String) =
        PICTURES + system.replace(' ', '_') + "@master/Named_Boxarts/" + Net.encode(name.replace(Regex("""[&*/:`<>?\\|"]"""), "_")).replace("+", "%20") + ".png"

    /** A game name, with the plain words that a search compares. */
    class Name(val full: String) {
        val key = Detect.key(full)
        val words = key.split(' ')
    }

    /** Every game name of a system. Downloaded once, then kept in the cache. Slow for the big systems. */
    fun names(c: Context, system: String): List<Name> {
        val file = File(c.cacheDir, "covers/$system.txt")
        if (!file.exists()) {
            val list = File(file.path + ".dat").apply { parentFile?.mkdirs() }
            Net.download(LISTS + SYSTEMS.getValue(system) + Net.encode(system).replace("+", "%20") + ".dat", list)
            val names = list.useLines { parse(it) }
            list.delete()
            file.writeText(names.joinToString("\n"))
        }
        return file.readLines().map { Name(it) }
    }

    /** Takes the game names out of a list, without the file names further in. */
    fun parse(lines: Sequence<String>): List<String> {
        val names = linkedSetOf<String>()
        var game = false
        for (line in lines) {
            if (line.startsWith("game (")) game = true
            else if (game && line.trimStart().startsWith("name \"")) {
                names += line.substringAfter('"').substringBeforeLast('"')
                game = false
            }
        }
        return names.toList()
    }

    /** The names that hold all of the words asked for, the likeliest first. */
    fun find(names: List<Name>, words: String): List<String> {
        val wanted = Detect.key(words)
        val parts = wanted.split(' ').filter { it.isNotEmpty() }
        if (parts.isEmpty()) return emptyList()
        return names.filter { it.words.containsAll(parts) }.sortedWith(compareBy(
            { it.key != wanted },
            { UNFINISHED.containsMatchIn(it.full) },
            { listOf("USA", "World", "Europe").indexOfFirst { place -> place in it.full }.let { at -> if (at < 0) 9 else at } },
            { it.full.length },
        )).map { it.full }.take(60)
    }
}

@Composable
fun CoverScreen(app: MainActivity, gameId: String) {
    val game = Library.game(gameId) ?: return LaunchedEffect(Unit) { app.back() }
    val memory = remember { app.getSharedPreferences("covers", Context.MODE_PRIVATE) }
    var system by rememberSaveable { mutableStateOf(memory.getString("system", null)) }
    var words by rememberSaveable { mutableStateOf(game.name) }
    var names by remember { mutableStateOf<List<Covers.Name>?>(null) }
    var found by remember { mutableStateOf<List<String>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant

    /** ScreenScraper counts every search, so it is asked once for the game's name and then only when the person presses Search. */
    var asked by rememberSaveable { mutableStateOf(game.name) }
    var scraped by remember { mutableStateOf(emptyList<ScreenScraper.Cover>()) }
    LaunchedEffect(asked) {
        if (ScreenScraper.ready(app)) tryOnline { scraped = withContext(Dispatchers.IO) { ScreenScraper.search(app, asked) } }?.let(app::say)
    }
    LaunchedEffect(gameId) { if (Romm.connected(app)) tryOnline { Romm.load(app, gameId) } }
    val own = game.rommId?.let { Romm.info[it] }?.cover.orEmpty().let { if (it.isEmpty()) "" else Romm.url(Romm.address(app), it) }
    LaunchedEffect(system) {
        names = null
        val s = system ?: return@LaunchedEffect
        problem = tryOnline { names = withContext(Dispatchers.IO) { Covers.names(app, s) } }
    }
    LaunchedEffect(names, words) {
        found = names?.let { withContext(Dispatchers.Default) { Covers.find(it, words) } }
    }
    fun use(get: suspend (File) -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            val file = File(app.cacheDir, "cover-" + Library.newId())
            val wrong = tryOnline { get(file) }
            if (wrong == null) {
                file.inputStream().use { Library.setCover(Library.game(gameId) ?: game, it) }
                app.back()
            } else app.say(if (wrong.endsWith("404")) tr("There is no picture for that version. Try another.") else wrong)
            file.delete()
            busy = false
        }
    }
    fun use(address: String) = use { file -> withContext(Dispatchers.IO) { Net.download(address, file) } }
    fun use(cover: ScreenScraper.Cover) = use { file -> ScreenScraper.picture(app, cover).copyTo(file, overwrite = true) }
    Column(Modifier.fillMaxSize()) {
        Header(tr("Find a cover"), { app.back() }) { if (system != null) TextButton({ system = null }) { Text(tr("Change system")) } }
        val s = system
        if (s == null) {
            if (scraped.isNotEmpty() || own.isNotEmpty()) {
                Text(if (own.isEmpty()) tr("From ScreenScraper") else tr("Found for this game"), Modifier.padding(16.dp, 4.dp), color = quiet)
                LazyRow(contentPadding = PaddingValues(16.dp, 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (own.isNotEmpty()) item { CoverChoice(tr("From your RomM server"), own, Modifier.width(118.dp)) { use(own) } }
                    items(scraped, key = { it.id }) { ScreenScraperChoice(it, Modifier.width(118.dp)) { use(it) } }
                }
            }
            Text(tr("Which system is {0} for?", game.name), Modifier.padding(16.dp, 4.dp), color = quiet)
            LazyColumn {
                items(Covers.SYSTEMS.keys.toList()) { name ->
                    Text(Covers.label(name), Modifier.fillMaxWidth().clickable {
                        memory.edit().putString("system", name).apply()
                        system = name
                    }.padding(16.dp, 13.dp))
                }
            }
            return@Column
        }
        OutlinedTextField(words, { words = it }, Modifier.fillMaxWidth().padding(16.dp, 0.dp), singleLine = true, label = { Text(Covers.label(s)) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { asked = words.trim(); focus.clearFocus() }))
        val covers = found
        val boxArt = game.retroId?.let { Retro.progress[it]?.boxArt }.orEmpty()
        when {
            problem != null -> PanelNote(problem!!)
            covers == null -> PanelNote(tr("Getting the list of games…"))
            covers.isEmpty() && own.isEmpty() && boxArt.isEmpty() && scraped.isEmpty() -> PanelNote(tr("No games with those words. Try fewer, or change the system."))
            else -> LazyVerticalGrid(
                GridCells.Adaptive(118.dp), contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (own.isNotEmpty()) item { CoverChoice(tr("From your RomM server"), own) { use(own) } }
                if (boxArt.isNotEmpty()) item { CoverChoice(tr("From RetroAchievements"), boxArt) { use(boxArt) } }
                items(scraped, key = { "screenscraper " + it.id }) { ScreenScraperChoice(it) { use(it) } }
                items(covers, key = { it }) { name -> Covers.address(s, name).let { CoverChoice(name, it) { use(it) } } }
            }
        }
    }
}

@Composable
private fun ScreenScraperChoice(cover: ScreenScraper.Cover, modifier: Modifier = Modifier, onClick: () -> Unit) = Column(modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick)) {
    ScreenScraperPicture(cover, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(6.dp)))
    Text("ScreenScraper: ${cover.name} (${cover.system})", Modifier.padding(vertical = 6.dp), maxLines = 3, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, lineHeight = 17.sp)
}

@Composable
private fun CoverChoice(name: String, address: String, modifier: Modifier = Modifier, onClick: () -> Unit) = Column(modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick)) {
    WebPicture(address, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(6.dp)))
    Text(name, Modifier.padding(vertical = 6.dp), maxLines = 3, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, lineHeight = 17.sp)
}
