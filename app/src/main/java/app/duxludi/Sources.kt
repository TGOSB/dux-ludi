package app.duxludi

import android.content.Context
import android.net.ConnectivityManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import java.io.IOException

/** A place to look for guides. [saves] says whether the app may save a guide there as soon as the person opens it. */
class Source(val id: String, val name: String, val about: String, val saves: Boolean = false, val search: (String) -> String)

object Sources {
    /** Found and downloaded without a browser. */
    const val MANUALS = "manuals"
    const val CUSTOM = "custom"

    /** IGN's terms forbid automatic downloads, so the app never saves its pages by itself. */
    val SITES = listOf(
        Source("gamefaqs", "GameFAQs", "Walkthroughs, FAQs and maps", saves = true) { "https://gamefaqs.gamespot.com/search?game=$it" },
        Source("strategywiki", "StrategyWiki", "Community walkthroughs", saves = true) { "https://strategywiki.org/w/index.php?search=$it" },
        Source("neoseeker", "Neoseeker", "Guides and wikis", saves = true) { "https://duckduckgo.com/?q=site%3Aneoseeker.com+$it+guide" },
        Source("ign", "IGN", "Wiki guides") { "https://www.ign.com/search?q=$it" },
        Source("zeldadungeon", "Zelda Dungeon", "Zelda walkthroughs and maps", saves = true) { "https://www.zeldadungeon.net/?s=$it" },
        Source("vgmaps", "VGMaps", "Maps for classic games") { "https://duckduckgo.com/?q=site%3Avgmaps.com+$it" },
        Source("web", "Web search", "Anything else") { "https://duckduckgo.com/?q=$it+walkthrough" },
    )

    /** More places with manuals. They show a check or hand out pages one by one, so the person browses them. */
    val MANUAL_SITES = listOf(
        Source("vimm", "Vimm's Lair", "Manuals to read page by page") { "https://vimm.net/manual/?p=list&q=$it" },
        Source("gamesdatabase", "Games Database", "Manuals for old consoles and computers") { "https://www.gamesdatabase.org/list.aspx?in=1&searchtype=1&searchtext=$it" },
        Source("replacementdocs", "replacementdocs", "Manuals for PC and console games") { "https://www.replacementdocs.com/search.php?q=$it&r=0" },
        Source("segaretro", "Sega Retro", "Manuals for Sega games") { "https://segaretro.org/index.php?search=$it" },
        Source("websearch", "Web search", "Anything else") { "https://duckduckgo.com/?q=$it+manual+pdf" },
    )

    /** Where the preferred source looks for [game], or null when none is set or it needs no browser. */
    fun address(s: Settings, game: String): String? {
        val name = Net.encode(game).replace("+", "%20")
        return if (s.guideSource == CUSTOM) custom(s.guideAddress, name) else SITES.firstOrNull { it.id == s.guideSource }?.search?.invoke(name)
    }

    private fun custom(typed: String, name: String): String? {
        val address = typed.trim().replace("{game}", name)
        return when {
            address.isEmpty() -> null
            address.startsWith("http://") || address.startsWith("https://") -> address
            else -> "https://$address"
        }
    }

    /** Whether opening [url] should save it, given the person's settings. */
    fun savesItself(s: Settings, url: String) = s.autoGuides && GuideAddress.isGuide(url) && SITES.firstOrNull { it.id == s.guideSource }?.saves != false

    /** The manual that is surely this game's, or null. Another game's manual is worse than none, so an unknown word in the title rules it out. */
    fun sureManual(game: String, hits: List<ManualHit>): ManualHit? {
        val wanted = titleWords(game)
        return if (wanted.isEmpty()) null else hits.firstOrNull { hit ->
            val words = titleWords(hit.title.replace(SERIAL, " "))
            words.containsAll(wanted) && (words - wanted).all { it in FILLER || YEAR.matches(it) } && hit.bytes < 300_000_000
        }
    }

    private fun titleWords(title: String) = Manuals.words(title.lowercase().replace(CONSOLE, " ")).split(' ').filter { it.isNotEmpty() }.toSet()

    /** Nintendo's and Sony's product codes, such as NUS-NSME-USA and SLUS-00067. */
    private val SERIAL = Regex("""\b[A-Z]{3,4}-[A-Z0-9]{3,5}(-[A-Z0-9]{3})?\b""")
    private val CONSOLE = Regex("""nintendo 64|play ?station ?\d|xbox 360|atari \d{4}|sega (genesis|saturn|cd)|(super )?nintendo( entertainment system)?|game ?boy( advance| color)?|nintendo ds|\b(ps\d|3ds|n64)\b""")
    private val YEAR = Regex("""(19|20)\d\d""")
    private val FILLER = ("a an of for in by game games video manual manuals instruction instructions booklet booklets book user users owner owners official complete scan scans scanned pdf hd hq " +
        "nes snes famicom super gba gbc gb ds wii gamecube switch sega genesis mega drive megadrive dreamcast saturn atari playstation psx psp vita xbox pc dos colecovision intellivision turbografx neo geo " +
        "usa us na eur eu europe european uk pal ntsc jp jpn japan japanese english spanish french german italian en es fr de it").split(' ').toSet()

    /** Games already tried since the app started, so that nothing is looked for over and over. */
    private val tried = mutableSetOf<String>()

    /** Starts getting a guide for a game that has none, if the person turned that on. */
    fun fetch(app: MainActivity, game: Game) {
        val s = Library.settings
        if (!s.autoGuides || s.guideSource == null || Library.guidesOf(game.id).isNotEmpty()) return
        val metered = app.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered
        if (s.guideSource == MANUALS && metered || !tried.add(game.id)) return
        if (s.guideSource != MANUALS) {
            address(s, game.name)?.let { app.go(Place.Web(game.id, preferred = true)) }
            return
        }
        app.lifecycleScope.launch {
            tryOnline {
                // The person's own server knows best. If it can't be reached, the archive may still have one.
                val own = try { Romm.manual(app, game) {} } catch (e: IOException) { null } catch (e: JSONException) { null }
                if (own != null) {
                    if (Library.game(game.id) != null) Library.add(own)
                    return@tryOnline app.say(tr("Saved \"{0}\"", own.title))
                }
                val hits = withContext(Dispatchers.IO) { ManualIndex.find(app, game, Lang.locale.language) }
                if (hits.size > 1) return@tryOnline app.say(tr("{0} came out on several consoles. Choose its manual with Find manual.", game.name))
                val guide = withContext(Dispatchers.IO) { (hits.firstOrNull() ?: sureManual(game.name, Manuals.search(game.name)))?.let { Manuals.download(it, game.id) {} } }
                if (guide != null && Library.game(game.id) != null) Library.add(guide)
                app.say(if (guide != null) tr("Saved \"{0}\"", guide.title) else tr("No manual was found for {0}. Try Find manual.", game.name))
            }?.let(app::say)
        }
    }
}

@Composable
fun SourceSettings(app: MainActivity) {
    val s = Library.settings
    var choosing by remember { mutableStateOf(false) }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    fun name(id: String?) = when (id) {
        null -> tr("Ask each time")
        Sources.MANUALS -> tr("Manuals")
        Sources.CUSTOM -> tr("My own site")
        else -> Sources.SITES.firstOrNull { it.id == id }?.let { tr(it.name) } ?: tr("Ask each time")
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(tr("Preferred source"), Modifier.weight(1f))
        TextButton({ choosing = true }) { Text(name(s.guideSource)) }
    }
    if (s.guideSource == Sources.CUSTOM) {
        var typed by rememberSaveable { mutableStateOf(s.guideAddress) }
        OutlinedTextField(
            typed, { typed = it; Library.update(Library.settings.copy(guideAddress = it.trim())) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Web address")) },
            supportingText = { Text(tr("Type {game} where the game's name goes, as in example.com/search?q={game}")) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
        )
    }
    if (s.guideSource != null) Toggle(
        tr("Get guides automatically"),
        when {
            s.guideSource == Sources.MANUALS -> tr("Downloads the manual when a game has no guides. On Wi-Fi only.")
            Sources.SITES.firstOrNull { it.id == s.guideSource }?.saves == true -> tr("Opens this site when a game has no guides, and saves the guide you open there. If the site shows a check, pass it yourself.")
            s.guideSource == Sources.CUSTOM -> tr("Opens this site when a game has no guides. Guides are saved by themselves only on sites Dux Ludi knows.")
            else -> tr("Opens this site when a game has no guides. You save the page yourself.")
        }, s.autoGuides,
    ) { Library.update(s.copy(autoGuides = it)) }
    if (Library.games.isNotEmpty()) TextButton({ app.go(Place.AllManuals) }) { Text(tr("Get manuals for all games")) }
    if (choosing) AlertDialog(
        { choosing = false }, modifier = Modifier.dialogEdge(), title = { Text(tr("Preferred source")) },
        text = {
            LazyColumn {
                items(listOf(null) + Sources.SITES.map { it.id } + Sources.MANUALS + Sources.CUSTOM) { id ->
                    Column(Modifier.fillMaxWidth().clickable { choosing = false; Library.update(s.copy(guideSource = id)) }.padding(vertical = 10.dp)) {
                        Text(name(id))
                        val about = if (id == Sources.MANUALS) tr("27,000 scans at the Internet Archive") else Sources.SITES.firstOrNull { it.id == id }?.let { tr(it.about) }
                        about?.let { Text(it, color = quiet, fontSize = 13.sp) }
                    }
                }
            }
        },
        confirmButton = { TextButton({ choosing = false }) { Text(tr("Cancel")) } },
    )
}
