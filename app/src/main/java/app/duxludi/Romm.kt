package app.duxludi

import java.net.URL
import android.content.Context
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** A manual or walkthrough kept on the RomM server. [path] is where the server has it. */
data class RommDocument(val title: String, val author: String, val walkthrough: Boolean, val fileName: String, val path: String, val bytes: Long) {
    /** Marks a saved guide as this document. It leaves out the server's address, because guides go into backups. */
    val source get() = (if (walkthrough) "romm:walkthrough:" else MANUAL) + path.substringBefore('?')

    companion object {
        /** What the source of every saved RomM manual starts with. */
        const val MANUAL = "romm:manual:"
    }
}

/** What a RomM server knows about a game. Paths are the server's own. */
data class RommGame(
    val id: Int, val name: String, val platform: String,
    /** The keys this game can be recognized by. The file's own name is among them. */
    val keys: Set<String>, val fileKey: String,
    val cover: String, val summary: String, /** Milliseconds, as in Java. */ val released: Long?,
    val genres: List<String>, val makers: List<String>, val players: String,
    /** Hours to finish the story, and to finish everything. */
    val storyHours: Int?, val allHours: Int?,
    val screenshots: List<String>, val retroId: Int?, val documents: List<RommDocument>,
)

/** Reads game information from the person's own RomM server. It never asks the server for the games themselves. */
object Romm {
    /** The last answers, by the game's number on the server. Also kept in files for offline use. */
    val info = mutableStateMapOf<Int, RommGame>()

    fun address(c: Context) = Accounts.get(c, Accounts.ROMM_ADDRESS)
    fun connected(c: Context) = Accounts.get(c, Accounts.ROMM_TOKEN).isNotEmpty()

    /** Finds the server and signs in with [secret], which is a pairing code or a whole token. Keeps both if they work. */
    suspend fun connect(c: Context, typed: String, secret: String) = withContext(Dispatchers.IO) {
        val address = findServer(typed)
        // Without https, anyone on the way could read the code and the token.
        if (address.startsWith("http://", true) && !Ask.isLocal(URL(address).host)) throw IOException(tr("Use an https address for a server on the internet"))
        val token = if (secret.trim().startsWith("rmm_")) secret.trim() else exchange(address, secret)
        call(address, token, "/api/roms?limit=1&$SHORT")
        Accounts.set(c, Accounts.ROMM_ADDRESS to address, Accounts.ROMM_TOKEN to token)
        withContext(Dispatchers.Main) { forgetNumbers() } // A restored backup can hold another server's.
    }

    /** Another server numbers its games differently. */
    private fun forgetNumbers() = Library.games.filter { it.rommId != null || it.rommAsk }.forEach { Library.update(it.copy(rommId = null, rommAsk = false)) }

    fun disconnect(c: Context) {
        Accounts.set(c, Accounts.ROMM_ADDRESS to "", Accounts.ROMM_TOKEN to "")
        forgetNumbers()
        info.clear()
        folder(c).deleteRecursively()
    }

    /** The addresses to try for what the person typed. Home servers often have no https. */
    fun candidates(typed: String): List<String> {
        val bare = typed.trim().trimEnd('/')
        return when {
            bare.isEmpty() -> emptyList()
            bare.startsWith("http://", true) || bare.startsWith("https://", true) -> listOf(bare)
            else -> listOf("https://$bare", "http://$bare")
        }
    }

    private fun findServer(typed: String): String {
        var problem: IOException? = null
        for (address in candidates(typed)) {
            try {
                // Anything can answer at an address, so check that it is RomM before sending it a code.
                if (JSONObject(Net.get("$address/api/heartbeat")).has("SYSTEM")) return address
            } catch (e: HttpProblem) {
                continue // Something else is there.
            } catch (e: UnknownHostException) {
                continue
            } catch (e: IOException) {
                problem = problem ?: e
            } catch (e: JSONException) {
                continue
            } catch (e: IllegalArgumentException) { // Not an address at all.
                continue
            }
        }
        throw problem ?: IOException(tr("There is no RomM server at that address"))
    }

    private fun exchange(address: String, code: String): String = try {
        JSONObject(Net.post("$address/api/client-tokens/exchange", emptyMap(), JSONObject().put("code", code.trim()).toString())).getString("raw_token")
    } catch (e: HttpProblem) {
        throw IOException(when (e.code) {
            404 -> tr("RomM doesn't know that code. Codes work once and only for a short time, so make a new one.")
            429 -> tr("Too many tries. Wait a minute, then use a new code.")
            else -> tr("RomM answered with error {0}", e.code)
        })
    }

    // ---- Games ----

    /** Finds games by name, the likeliest first. Blocks. */
    fun search(c: Context, words: String): List<RommGame> {
        fun ask(term: String, limit: Int) = parseList(call(c, "/api/roms?search_term=${Net.encode(term)}&limit=$limit&$SHORT"))
        // RomM reads "|" as "or".
        val term = words.replace('|', ' ').trim()
        if (term.isEmpty()) return emptyList()
        val wanted = Detect.key(term)
        val found = ask(term, 50)
        if (found.any { wanted in it.keys }) return sorted(found, wanted)
        // RomM compares letter by letter, so "Links Awakening" misses "Link's Awakening". One long word finds both.
        val word = longWord(term) ?: return found
        val more = ask(word, 200).filter { g -> wanted in g.keys || wanted.split(' ').all { w -> g.keys.any { w in it.split(' ') } } }
        return sorted((found + more).distinctBy { it.id }, wanted)
    }

    private fun sorted(games: List<RommGame>, wanted: String) = games.sortedByDescending { wanted in it.keys }

    /** The longest word that is written the same everywhere, or null if [title] has none but itself. A final s goes, because it may stand for 's. */
    fun longWord(title: String): String? = title.split(Regex("""[^\p{L}\p{N}]+""")).map { it.removeSuffix("s") }.filter { it.length > 3 }.maxByOrNull { it.length }?.takeIf { it != title }

    /** The one game on the server that this is. Null if there is none, or if it is there for several systems. */
    fun match(game: Game, found: List<RommGame>): RommGame? {
        val keys = game.roms + Detect.key(game.name)
        val same = found.filter { g -> g.keys.any { it in keys } }
        // Several copies on one system, such as two regions, hold the same information.
        return same.takeIf { it.map { g -> g.platform }.distinct().size == 1 }?.first()
    }

    /**
     * Looks up [gameId] on the server if that hasn't been done, and gets what the server knows about it.
     * Fills in only what is missing from the game.
     */
    suspend fun load(c: Context, gameId: String) {
        val game = Library.game(gameId) ?: return
        val id = game.rommId ?: run {
            if (game.rommAsk) return
            val found = withContext(Dispatchers.IO) { match(game, search(c, game.name)) } ?: return
            link(gameId, found)
            found.id
        }
        val file = File(folder(c), "$id.json")
        if (id !in info) withContext(Dispatchers.IO) { if (file.exists()) readOrNull(file) else null }?.let { info[id] = it }
        val fresh = try {
            withContext(Dispatchers.IO) {
                val text = call(c, "/api/roms/$id")
                parse(JSONObject(text)).also {
                    file.parentFile?.mkdirs()
                    file.writeText(text)
                }
            }
        } catch (e: Gone) {
            if (game.rommId == null) throw e
            // The number changes when a game is removed from RomM and added again, so look it up anew.
            info.remove(id)
            withContext(Dispatchers.IO) { file.delete() }
            Library.game(gameId)?.takeIf { it.rommId == id }?.let { Library.update(it.copy(rommId = null)) }
            return load(c, gameId)
        }
        info[id] = fresh
        val now = Library.game(gameId)?.takeIf { it.rommId == id } ?: return
        if (now.retroId == null && !now.retroAsk && fresh.retroId != null) Library.update(now.copy(retroId = fresh.retroId))
        if (now.cover == null && fresh.cover.isNotEmpty()) try {
            saveCover(c, gameId, fresh)
        } catch (e: IOException) {
            // A missing picture shouldn't keep the information or the manual away. "Use this cover" says what is wrong.
        }
    }

    /** Remembers that [gameId] is [found], and recognizes it by the name of its file from now on. */
    fun link(gameId: String, found: RommGame) {
        val game = Library.game(gameId) ?: return
        val taken = Library.games.any { it.id != gameId && (found.fileKey in it.roms || Detect.key(it.name) == found.fileKey) }
        val roms = if (taken || found.fileKey.isEmpty()) game.roms else (game.roms + found.fileKey).distinct()
        Library.update(game.copy(rommId = found.id, rommAsk = false, roms = roms))
    }

    /** Takes back a wrong match, with what it filled in. */
    fun unlink(gameId: String) {
        val game = Library.game(gameId) ?: return
        val wrong = game.rommId?.let { info[it] }
        Library.update(game.copy(
            rommId = null, rommAsk = true, roms = if (wrong == null) game.roms else game.roms - wrong.fileKey,
            retroId = game.retroId.takeIf { it != wrong?.retroId },
        ))
    }

    suspend fun saveCover(c: Context, gameId: String, from: RommGame) {
        val file = File(c.cacheDir, "cover-" + Library.newId())
        try {
            withContext(Dispatchers.IO) { Net.download(url(address(c), from.cover), file) }
            Library.game(gameId)?.let { game -> file.inputStream().use { Library.setCover(game, it) } }
        } finally {
            file.delete()
        }
    }

    // ---- Manuals and walkthroughs ----

    /**
     * Saves the server's manual for [game]. The caller adds the returned guide to the library.
     * Null if RomM isn't set up, doesn't have the game or has no manual for it. [progress] gets a 0..1 fraction, and throws to stop.
     */
    suspend fun manual(c: Context, game: Game, progress: (Float) -> Unit): Guide? {
        if (!connected(c)) return null
        load(c, game.id)
        val manual = manualOf(game.id) ?: return null
        return withContext(Dispatchers.IO) { download(c, manual, game.id, progress) }
    }

    /** The manual that the server is known to have for a game. */
    fun manualOf(gameId: String) = Library.game(gameId)?.rommId?.let { info[it] }?.documents?.firstOrNull { !it.walkthrough }

    /** Blocks until [document] is saved. */
    fun download(c: Context, document: RommDocument, gameId: String, progress: (Float) -> Unit): Guide {
        val id = Library.newId()
        val dir = Library.guideDir(id)
        try {
            val raw = File(dir, "import")
            explained {
                Net.download(url(address(c), document.path), raw, bearer(Accounts.get(c, Accounts.ROMM_TOKEN))) { if (document.bytes > 0) progress(it.toFloat() / document.bytes) }
            }
            return Importer.fromFile(raw, document.fileName, null, id, gameId, document.source).copy(title = document.title)
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw e
        }
    }

    // ---- The server's answers ----

    /** Leaves out the parts of a list that only a gallery needs. */
    private const val SHORT = "with_char_index=false&with_filter_values=false&with_rom_id_index=false&with_files=false"
    private const val RESOURCES = "/assets/romm/resources/"
    /** RomM also keeps CBR comics, which this app can't open. */
    private val READABLE = setOf("pdf", "txt", "md", "html", "htm", "cbz")

    private fun folder(c: Context) = File(c.filesDir, "romm")
    private fun readOrNull(file: File) = try { parse(JSONObject(file.readText())) } catch (e: JSONException) { null }
    private fun bearer(token: String) = mapOf("Authorization" to "Bearer $token")
    private fun call(c: Context, path: String) = call(address(c), Accounts.get(c, Accounts.ROMM_TOKEN), path)
    private fun call(address: String, token: String, path: String): String = explained { Net.get(address + path, bearer(token)) }

    private class Gone : IOException(tr("RomM doesn't have that any more"))

    private fun <T> explained(work: () -> T): T = try {
        work()
    } catch (e: HttpProblem) {
        throw IOException(when (e.code) {
            401 -> tr("RomM didn't accept the sign-in. Disconnect in Settings, then connect again.")
            403 -> tr("The token may not read games. Give it the roms.read permission in RomM.")
            404 -> throw Gone()
            else -> tr("RomM answered with error {0}", e.code)
        })
    } catch (e: SocketException) {
        throw IOException(tr("Your RomM server can't be reached"))
    } catch (e: SocketTimeoutException) {
        throw IOException(tr("Your RomM server can't be reached"))
    } catch (e: UnknownHostException) {
        throw IOException(tr("Your RomM server can't be reached"))
    }

    /** The full address of one of the server's paths, which can hold spaces. */
    fun url(address: String, path: String) = address + path.replace(" ", "%20").replace("#", "%23")

    fun parseList(text: String): List<RommGame> = JSONObject(text).getJSONArray("items").objects().map { parse(it) }

    fun parse(o: JSONObject): RommGame {
        val more = o.optJSONObject("metadatum") ?: JSONObject()
        val length = o.optJSONObject("hltb_metadata") ?: JSONObject()
        val file = o.text("fs_name_no_tags")
        val name = o.text("name").ifEmpty { file }
        val names = listOf(name, file, o.text("fs_name")) + more(o, "alternative_names")
        return RommGame(
            o.getInt("id"), name, o.text("platform_display_name"),
            names.map { Detect.key(it) }.filter { it.isNotEmpty() }.toSet(), Detect.key(file),
            o.text("path_cover_large").ifEmpty { o.text("path_cover_small") }.takeIf { it.startsWith("/") }.orEmpty(),
            o.text("summary"), if (more.isNull("first_release_date")) null else more.getLong("first_release_date"),
            more(more, "genres"), more(more, "developers").ifEmpty { more(more, "companies") }, more.text("player_count"),
            hours(length, "main_story"), hours(length, "completionist"),
            more(o, "merged_screenshots").filter { it.startsWith("/") }, if (o.isNull("ra_id")) null else o.getInt("ra_id"), documents(o, name),
        )
    }

    /** The manual that RomM found online, and the documents in the game's own folder. The game's files are left out. */
    private fun documents(o: JSONObject, name: String): List<RommDocument> {
        val scraped = o.text("path_manual").takeIf { it.isNotEmpty() && o.optBoolean("has_manual") }?.let {
            RommDocument(tr("{0} manual", name), "", false, it.substringAfterLast('/'), "$RESOURCES$it?v=${Net.encode(o.text("updated_at"))}", 0)
        }
        val own = o.optJSONArray("files")?.objects().orEmpty().filter { it.text("category") in setOf("manual", "walkthrough") && !it.optBoolean("missing_from_fs") }.map {
            val file = it.text("file_name")
            val about = it.optJSONObject("doc_meta") ?: JSONObject()
            RommDocument(
                about.text("title").ifEmpty { file.substringBeforeLast('.').replace('_', ' ') }, about.text("author"), it.text("category") == "walkthrough",
                file, "/api/roms/${it.getInt("id")}/files/content/${Net.encode(file).replace("+", "%20")}", it.optLong("file_size_bytes"),
            )
        }
        return (listOfNotNull(scraped) + own).filter { it.fileName.substringAfterLast('.', "").lowercase() in READABLE }
    }

    private fun hours(o: JSONObject, key: String) = o.optInt(key).takeIf { it > 0 }?.let { ((it + 1800) / 3600).coerceAtLeast(1) }
    private fun JSONObject.text(key: String): String = if (isNull(key)) "" else optString(key)
    private fun JSONArray.objects() = List(length()) { getJSONObject(it) }
    private fun more(o: JSONObject, key: String): List<String> = o.optJSONArray(key)?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty().filter { it.isNotBlank() }
}
