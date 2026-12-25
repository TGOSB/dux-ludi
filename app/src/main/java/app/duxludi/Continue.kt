package app.duxludi

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.ln

/** A section the person may be up to. */
data class Lead(val title: String, val position: Float)

/** Where the game may have got to. [because] is what RetroAchievements said, and [spots] has the likeliest first. */
data class Whereabouts(val because: String, val spots: List<Lead>)

/** Works out which part of a guide matches the person's place in the game. */
object Continue {
    private const val MOST = 3

    /** How many of the latest achievements to look at. Older ones say little about now. */
    private const val LATEST = 3

    /** Asks RetroAchievements, and falls back on what it said last. Null if nothing in the guide matches. */
    suspend fun find(c: Context, game: Game, passages: List<Passage>, contents: List<Entry>): Whereabouts? {
        val id = game.retroId ?: return null
        var status: String? = null
        coroutineScope {
            launch { tryOnline { status = Retro.status(c, id) } }
            launch { tryOnline { Retro.load(c, id) } }
        }
        val progress = Retro.progress[id]
        return withContext(Dispatchers.Default) { match(status, progress?.achievements.orEmpty(), listOf(game.name, progress?.title.orEmpty()), passages, contents) }
    }

    /** The game's own words about the present come first, then the latest achievements. */
    fun match(status: String?, achievements: List<Achievement>, names: List<String>, passages: List<Passage>, contents: List<Entry>): Whereabouts? {
        val finder = Finder(passages.filterNot { it.title == "Start" || ASIDE.containsMatchIn(it.title) }, contents, names)
        val latest = achievements.filter { it.earnedAt.isNotEmpty() }.sortedByDescending { it.earnedAt }.take(LATEST)
        // A game without a status of its own only says "Playing" and its name.
        val clues = listOfNotNull(status?.takeUnless { it.removePrefix("Playing ") in names }?.let { it to it }) + latest.map { it.title to "${it.title} ${it.description}" }
        val found = clues.map { (name, words) -> name to finder.find(words) }.filter { it.second.isNotEmpty() }
        if (found.isEmpty()) return null
        // Every clue's best guess first, then the second guesses.
        val spots = (0 until MOST).flatMap { n -> found.mapNotNull { it.second.getOrNull(n) } }.distinctBy { it.title }.take(MOST)
        return Whereabouts(found.first().first, spots)
    }

    /** Lists and notes name every place in the game, so they would match anything. */
    private val ASIDE = Regex("""\b(contents|index|versions?|history|updates?|credits|copyright|legal|thanks|contact|faq|introduction)\b""", RegexOption.IGNORE_CASE)

    /** "1-2" and "Chapter 3" only mean something whole, and [Ask.words] would split them. */
    private val STAGE = Regex("""\b\d{1,2}-\d{1,2}\b""")
    private val NUMBERED = Regex("""\b(?:world|level|stage|chapter|act|area|floor|mission|round|part|day|zone|episode)\s+\d{1,3}\b(?!-\d)""")

    /** Counts in a status, such as "5 hearts" and "1,200 points". In a guide, a number before a word is often a section's. */
    private val COUNT = Regex("""\d[\d,.%/]*\s*\p{L}*""")

    fun words(s: String, clue: Boolean = false): List<String> {
        val text = s.lowercase()
        val places = (STAGE.findAll(text) + NUMBERED.findAll(text)).map { it.value.replace(Regex("""\s+"""), " ") }.toList()
        val rest = text.replace(STAGE, " ").replace(NUMBERED, " ")
        return places + Ask.words(if (clue) rest.replace(COUNT, " ") else rest)
    }

    private class Finder(private val passages: List<Passage>, private val contents: List<Entry>, names: List<String>) {
        private val bodies = passages.map { p -> words(p.text).groupingBy { it }.eachCount() }
        private val titles = passages.map { words(it.title).toSet() }
        private val headings = passages.map { p -> contents.indexOfLast { it.title == p.title && it.position <= p.position + 0.0005f } }
        private val parents = headings.map { parent(it) }
        private val parentWords = parents.map { words(it.orEmpty()).toSet() }
        private val gameWords = names.flatMap { words(it) }.toSet()

        /** The heading that heading [at] is under, because "Floor 1" alone says too little. */
        private fun parent(at: Int): String? {
            if (at < 0) return null
            return contents.subList(0, at).lastOrNull { it.level < contents[at].level }?.title
        }

        /** A section's first passage starts below its heading, so go to the heading instead. */
        private fun start(i: Int): Float {
            val heading = contents.getOrNull(headings[i]) ?: return passages[i].position
            return if (i == 0 || headings[i - 1] != headings[i]) heading.position else passages[i].position
        }

        fun find(clue: String): List<Lead> {
            val all = words(clue, clue = true).toSet()
            // The game's name is in most statuses and says nothing, unless a place shares a word with it.
            val wanted = all.filter { w -> w !in gameWords || titles.any { w in it } }
            val uses = wanted.associateWith { w -> passages.indices.count { w in bodies[it] || w in titles[it] } }
            val rarity = uses.mapValues { ln((passages.size + 1.0) / (it.value + 0.5)) }
            val rare = uses.filterValues { it <= maxOf(1, passages.size / RARE) }.keys
            val named = passages.indices.filter { i -> titles[i].isNotEmpty() && all.containsAll(titles[i]) && titles[i].any { it in rarity } }.toSet()
            val scores = passages.indices.map { i ->
                // "Rescue the maiden from the Swamp Palace" means the section called that, however often others speak of maidens.
                (if (i in named) NAMED * titles[i].sumOf { rarity[it] ?: 0.0 } else 0.0) + wanted.sumOf { w ->
                    rarity.getValue(w) * ((bodies[i][w] ?: 0).coerceAtMost(3) + (if (w in titles[i]) 3 else 0) + if (w in parentWords[i]) 1 else 0)
                }
            }
            return passages.indices.filter { it in named || convincing(it, rare) }.sortedByDescending { scores[it] }
                .map { i -> Lead(listOfNotNull(parents[i], passages[i].title).distinct().joinToString(", "), start(i)) }.distinctBy { it.title }.take(MOST)
        }

        /** One common word in passing is chance. A heading, or two telling words together, is not. */
        private fun convincing(i: Int, telling: Set<String>): Boolean {
            if (telling.any { it in titles[i] }) return true
            return telling.count { it in bodies[i] || it in parentWords[i] } >= 2
        }
    }

    /** A word tells something if no more than one passage in this many has it. */
    private const val RARE = 5

    /** How much more a heading counts when the clue has all of it. */
    private const val NAMED = 4
}

/** Looks for the person's place when the guide opens, and offers it until they answer. Tapping is the only way to move. */
@Composable
fun ContinueWatch(app: MainActivity, guide: Guide, state: ReaderState) {
    val ready = state.contents.isNotEmpty()
    LaunchedEffect(guide.id, ready) { if (ready && Retro.connected(app)) state.findPlace(app, guide, asked = false) }
}

/** [asked] is true when the person asked for it, so then say so if nothing is found. */
suspend fun ReaderState.findPlace(app: MainActivity, guide: Guide, asked: Boolean) {
    var game = Library.game(guide.gameId) ?: return
    if (game.retroId == null && !game.retroAsk) {
        if (Retro.played.isEmpty()) tryOnline { Retro.loadPlayed(app) }
        val match = Retro.match(game, Retro.played)
        if (match != null) {
            game = (Library.game(guide.gameId) ?: return).copy(retroId = match.id)
            Library.update(game)
        }
    }
    val found = Continue.find(app, game, passages(), contents)
    val first = found?.spots?.first()
    when {
        first == null -> if (asked) app.say(if (game.retroId == null) tr("Pick this game under Achievements first") else tr("Nothing in this guide matches your progress"))
        asked -> whereabouts = found
        // Already there, or already answered.
        contents.getOrNull(current)?.let { first.title == it.title || first.title.endsWith(", ${it.title}") } == true -> {}
        answers(app).getString(guide.id, null) == first.title -> {}
        else -> whereabouts = found
    }
}

/** The first section offered for each guide when the person last tapped one or closed the offer. */
private fun answers(c: Context) = c.getSharedPreferences("continue", Context.MODE_PRIVATE)

@Composable
fun ContinueBar(app: MainActivity, guide: Guide, state: ReaderState) {
    val found = state.whereabouts ?: return
    fun answer() {
        answers(app).edit().putString(guide.id, found.spots.first().title).apply()
        state.whereabouts = null
    }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().raised().padding(bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(start = 16.dp, top = 8.dp)) {
                Text(tr("Continue from"), fontWeight = FontWeight.Bold)
                Text(tr("RetroAchievements: {0}", found.because), color = quiet, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Tool(Icons.Close, tr("Dismiss")) { answer() }
        }
        found.spots.forEach { spot ->
            TextButton({ answer(); state.jump(spot.position) }, Modifier.padding(horizontal = 4.dp)) {
                Text(spot.title, Modifier.fillMaxWidth(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
