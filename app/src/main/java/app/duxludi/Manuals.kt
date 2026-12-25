package app.duxludi

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * A manual at the Internet Archive. [id] is the archive's item, and [file] the path inside it, or null when the item has to be asked for one.
 * [bytes] is 0 when unknown, and [console] is empty for manuals that are not in the app's own list.
 */
data class ManualHit(val id: String, val title: String, val bytes: Long, val console: String = "", val languages: List<String> = emptyList(), val file: String? = null)

/** The list of manuals that comes with the app, made by tools/manual_index.py. Reading it takes a moment, so use it off the main thread. */
object ManualIndex {
    private var names: Map<String, List<ManualHit>>? = null

    /** Systems whose games mostly share names with console games. They only count when no console has the game. */
    private val LAST = setOf("Arcade", "PC (DOS)", "Amiga", "Commodore 64")
    private val SKIPPED = setOf("the", "and", "a", "an", "disneys")
    private val ROMAN = mapOf("ii" to "2", "iii" to "3", "iv" to "4", "vi" to "6", "vii" to "7", "viii" to "8", "ix" to "9")

    @Synchronized
    private fun names(c: Context) = names ?: c.assets.open("manuals.txt").bufferedReader().useLines(::read).also { names = it }

    fun read(lines: Sequence<String>): Map<String, List<ManualHit>> {
        val found = HashMap<String, MutableList<ManualHit>>()
        var console = ""
        var item = ""
        var folder = ""
        for (line in lines) {
            val part = line.split('\t')
            if (line.startsWith("@")) {
                console = part[0].drop(1)
                item = part[1]
                folder = part[2]
                continue
            }
            if (part.size < 4) continue
            val (title, languages, size, name) = part
            val file = when {
                item == "-" -> null
                folder.isEmpty() -> name
                else -> "$folder/" + name.ifEmpty { "$title ($languages).pdf" }
            }
            val hit = ManualHit(if (item == "-") name else item, title, size.toLong() * 1024, console, languages.split(','), file)
            // Some games are listed under two names, as in "Flying Power Disc ~ Windjammers".
            (title.split(" ~ ") + title).map(::key).distinct().forEach { found.getOrPut(it) { ArrayList(1) } += hit }
        }
        return found
    }

    /** The words that tell games apart. "Legend of Zelda, The" and "The Legend of Zelda" are the same, and so are "II" and "2". */
    fun words(title: String): List<String> {
        val plain = if (title.all { it.code < 128 }) title else java.text.Normalizer.normalize(title, java.text.Normalizer.Form.NFD).filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
        val all = ArrayList<String>()
        val word = StringBuilder()
        for (c in plain) when {
            c.isLetterOrDigit() -> word.append(c.lowercaseChar())
            c == '\'' || c == '’' -> {}
            word.isNotEmpty() -> { all += word.toString(); word.clear() }
        }
        if (word.isNotEmpty()) all += word.toString()
        return all.filter { it !in SKIPPED }.ifEmpty { all }.map { ROMAN[it] ?: it }
    }

    fun key(title: String) = words(title).joinToString("")

    /** The manuals for exactly this game, the best one for each console. */
    fun find(c: Context, game: Game, language: String) = find(names(c), listOf(game.name) + game.roms, language)

    fun find(names: Map<String, List<ManualHit>>, called: List<String>, language: String): List<ManualHit> {
        val hits = called.map { key(Detect.title(it)) }.distinct().filter { it.isNotEmpty() }.firstNotNullOfOrNull { names[it] } ?: return emptyList()
        val best = hits.groupBy { it.console }.map { (_, same) -> same.minBy { rank(it, language) } }
        return best.filter { it.console !in LAST }.ifEmpty { best }
    }

    /** Manuals whose title has all the words in [name], the closest titles first. */
    fun like(c: Context, name: String, language: String): List<ManualHit> = like(names(c), name, language)

    fun like(names: Map<String, List<ManualHit>>, name: String, language: String): List<ManualHit> {
        val wanted = words(Detect.title(name))
        if (wanted.isEmpty()) return emptyList()
        val joined = wanted.joinToString("")
        val longest = wanted.maxBy { it.length }
        return names.entries.asSequence().filter { longest in it.key }.flatMap { it.value }.distinct()
            .map { it to words(it.title) }.filter { (_, words) -> words.containsAll(wanted) || words.joinToString("") == joined }
            .sortedWith(compareBy({ it.second.size }, { it.first.console in LAST }, { rank(it.first, language) }, { it.first.title })).map { it.first }.take(80).toList()
    }

    private fun rank(hit: ManualHit, language: String): Int {
        fun speaks(code: String) = hit.languages.any { it == code || it.startsWith("$code-") }
        return if (speaks(language)) 0 else if (speaks("en")) 1 else 2
    }
}

/** Finds scanned game manuals at the Internet Archive, which needs no account. */
object Manuals {
    private const val SITE = "https://archive.org"

    fun search(name: String): List<ManualHit> {
        val words = words(name)
        if (words.isEmpty()) return emptyList()
        val query = "title:($words) AND title:(manual OR manuals OR instruction OR instructions OR booklet) AND mediatype:texts AND NOT collection:inlibrary"
        return parse(Net.get("$SITE/advancedsearch.php?q=${Net.encode(query)}&fl%5B%5D=identifier&fl%5B%5D=title&fl%5B%5D=item_size&sort%5B%5D=downloads+desc&rows=40&output=json"))
    }

    /** The search language gives most symbols a meaning, so send only words. "and", "or" and "not" are part of it too. */
    fun words(name: String) = Detect.title(name).lowercase().replace(Regex("""['’]s\b"""), "").split(Regex("""[^\p{L}\p{N}]+"""))
        .filter { it.isNotEmpty() && it !in setOf("and", "or", "not", "the", "to") }.joinToString(" ")

    fun parse(text: String): List<ManualHit> = JSONObject(text).getJSONObject("response").getJSONArray("docs").let { a ->
        List(a.length()) { a.getJSONObject(it) }.map { ManualHit(it.getString("identifier"), it.optString("title"), it.optLong("item_size")) }
    }

    /** The scan to download from an item: its name and size. Items also hold text-only copies, which look worse. */
    fun pick(metadata: String): Pair<String, Long>? {
        val files = JSONObject(metadata).optJSONArray("files") ?: return null
        return List(files.length()) { files.getJSONObject(it) }
            .filter { it.optString("private") != "true" }
            .mapNotNull { f ->
                val name = f.getString("name")
                val rank = when {
                    name.endsWith("_text.pdf", true) -> 3
                    name.endsWith(".pdf", true) -> if (f.optString("source") == "original") 0 else 1
                    name.endsWith(".cbz", true) -> 2
                    else -> return@mapNotNull null
                }
                Triple(rank, name, f.optString("size").toLongOrNull() ?: 0)
            }.minWithOrNull(compareBy({ it.first }, { it.third }))?.let { it.second to it.third }
    }

    /** Whether [guide] is a manual that this app got, or one that says so itself. */
    fun isManual(guide: Guide) = guide.source?.startsWith("$SITE/") == true || guide.source?.startsWith(RommDocument.MANUAL) == true || "manual" in guide.title.lowercase() || guide.title.startsWith(tr("Manual"))

    /** Blocks until the manual is saved. [progress] gets a 0..1 fraction, and throws to stop. */
    fun download(hit: ManualHit, gameId: String, progress: (Float) -> Unit): Guide {
        val (name, size) = hit.file?.let { it to hit.bytes } ?: pick(Net.get("$SITE/metadata/${hit.id}")) ?: throw Unreadable(tr("This one has no file to read"))
        val id = Library.newId()
        val dir = Library.guideDir(id)
        try {
            val raw = File(dir, "import")
            val path = name.split('/').joinToString("/") { Net.encode(it).replace("+", "%20") }
            Net.download("$SITE/download/${hit.id}/$path", raw) { if (size > 0) progress(it.toFloat() / size) }
            return Importer.fromFile(raw, name.substringAfterLast('/'), null, id, gameId) { progress(1f) }.copy(
                title = if (hit.console.isEmpty()) hit.title else tr("Manual") + " · " + hit.console, source = "$SITE/details/${hit.id}",
            )
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw e
        }
    }
}
