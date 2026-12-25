package app.duxludi

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.Executors
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

enum class Kind(val label: String) { TEXT("TXT"), HTML("Web page"), PDF("PDF"), COMIC("Comic"), IMAGE("Image"), /** A web address, opened in the app's browser. */ LINK("Link") }

data class Game(val id: String, val name: String, val cover: String? = null, val opened: Long = 0, /** Keys of other titles this game goes by. */ val roms: List<String> = emptyList(),
    /** This game's number on RetroAchievements. */ val retroId: Int? = null, /** Don't guess the number; the last guess was wrong. */ val retroAsk: Boolean = false,
    /** This game's number on the person's RomM server. */ val rommId: Int? = null, /** Don't guess the number; the last guess was wrong. */ val rommAsk: Boolean = false)

data class CheckItem(val text: String, val done: Boolean)

/**
 * [position] is a source line for text, a page plus fraction for PDFs and comics, and a 0..1 fraction for web pages.
 * Null text settings fall back to the app-wide ones.
 */
data class Guide(
    val id: String,
    val gameId: String,
    val title: String,
    val kind: Kind,
    val file: String,
    val source: String? = null,
    val position: Float = 0f,
    val progress: Float = 0f,
    val opened: Long = 0,
    val textSize: Int? = null,
    val font: String? = null,
    val reflow: Boolean = true,
    val bookmarks: List<Float> = emptyList(),
    val darkPages: Boolean = false,
    /** Language code to translate this guide to. */
    val translateTo: String? = null,
)

data class Settings(
    val theme: String = "Oled",
    val textSize: Int = 17,
    val font: String = "Serif",
    val justify: Boolean = false,
    val keepScreenOn: Boolean = true,
    /** While reading, leave the controller with the game on the other screen. */
    val handsOff: Boolean = true,
    /** Move to the smaller screen on launch. */
    val smallScreenFirst: Boolean = true,
    /** Folders the person linked, as Android's folder addresses. */
    val cocoonFolder: String? = null,
    val retroArchFolder: String? = null,
    /** Go to the detected game's guide without asking. */
    val follow: Boolean = true,
    val detectionHint: Boolean = true,
    /** The language last picked for translating guides. */
    val translateTo: String? = null,
    /** Show games as rows instead of covers. */
    val rows: Boolean = false,
    /** Sort games by name instead of the latest first. */
    val byName: Boolean = false,
    /** How fast the stick scrolls a guide: 0 slow, 1 normal, 2 fast. */
    val stick: Int = 1,
    /** The language of the app itself, or null for the device's. */
    val language: String? = null,
    /** Download new versions of the app as they come out. Installing always asks. */
    val autoUpdate: Boolean = false,
    /** Where to look for guides first: a [Sources] id, or null to ask. */
    val guideSource: String? = null,
    /** The person's own source. "{game}" stands for the game's name. */
    val guideAddress: String = "",
    val autoGuides: Boolean = false,
)

/** All saved data. Every window of the app runs in one process and shares this, so both screens stay in step. */
object Library {
    val games = mutableStateListOf<Game>()
    val guides = mutableStateListOf<Guide>()
    val checklists = mutableStateListOf<Pair<String, List<CheckItem>>>()
    var settings by mutableStateOf(Settings())
        private set

    private lateinit var root: File
    private val writer = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val save = Runnable { writeSoon() }

    fun load(context: Context) {
        if (::root.isInitialized) return
        root = context.applicationContext.filesDir
        read()
        val now = System.currentTimeMillis()
        writer.execute { SafeFile.clearLeftovers(File(root, "guides"), now) }
    }

    fun guideDir(id: String) = File(root, "guides/$id").apply { mkdirs() }
    fun guideDirExists(id: String) = File(root, "guides/$id").isDirectory
    fun inBackground(work: () -> Unit) = writer.execute(work)
    /** How many bytes a guide takes up on this device, with its pictures. */
    fun bytesOf(g: Guide) = File(root, "guides/${g.id}").walk().filter { it.isFile }.sumOf { it.length() }
    fun guideFile(g: Guide) = File(guideDir(g.id), g.file)
    fun cover(g: Game): File? = g.cover?.let { File(root, "covers/$it") }?.takeIf { it.exists() }
    fun game(id: String?) = games.firstOrNull { it.id == id }
    fun guide(id: String?) = guides.firstOrNull { it.id == id }
    fun guidesOf(gameId: String) = guides.filter { it.gameId == gameId }.sortedByDescending { it.opened }
    fun checklist(gameId: String) = checklists.firstOrNull { it.first == gameId }?.second.orEmpty()

    fun addGame(name: String): Game = Game(newId(), name.trim(), opened = System.currentTimeMillis()).also { games += it; changed() }

    fun update(game: Game) {
        val i = games.indexOfFirst { it.id == game.id }
        if (i >= 0) games[i] = game
        changed()
    }

    fun update(guide: Guide) {
        val i = guides.indexOfFirst { it.id == guide.id }
        if (i >= 0) guides[i] = guide
        changed()
    }

    fun add(guide: Guide) { guides += guide; changed() }

    fun update(s: Settings) { settings = s; changed() }

    fun setChecklist(gameId: String, items: List<CheckItem>) {
        checklists.removeAll { it.first == gameId }
        if (items.isNotEmpty()) checklists += gameId to items
        changed()
    }

    fun addLink(gameId: String, title: String, address: String) = add(Guide(newId(), gameId, title, Kind.LINK, "", address))

    /** Keeps a translation of [guide] as a guide of its own, with any pictures. [write] fills in the main file. Blocks. */
    private fun copyOf(guide: Guide, id: String, file: String, write: (File) -> Unit) {
        val to = guideDir(id)
        guideDir(guide.id).walkTopDown().filter { it.isFile && it.name != guide.file }.forEach { it.copyTo(File(to, it.relativeTo(guideDir(guide.id)).path)) }
        write(File(to, file))
    }

    suspend fun addCopy(guide: Guide, language: String, file: String, write: (File) -> Unit): Guide {
        val id = newId()
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { copyOf(guide, id, file, write) }
        return guide.copy(id = id, title = "${guide.title} ($language)", file = file, position = 0f, progress = 0f, opened = 0, bookmarks = emptyList(), translateTo = null).also { add(it) }
    }

    fun setCover(game: Game, input: InputStream) {
        val name = newId()
        val file = File(root, "covers/$name").apply { parentFile?.mkdirs() }
        file.outputStream().use { input.copyTo(it) }
        cover(game)?.delete()
        update(game.copy(cover = name))
    }

    fun delete(guide: Guide) {
        guides.removeAll { it.id == guide.id }
        val dir = guideDir(guide.id)
        writer.execute { dir.deleteRecursively() }
        changed()
    }

    fun delete(game: Game) {
        guidesOf(game.id).forEach { delete(it) }
        checklists.removeAll { it.first == game.id }
        cover(game)?.delete()
        games.removeAll { it.id == game.id }
        changed()
    }

    fun size(guide: Guide): Long = guideDir(guide.id).walk().filter { it.isFile }.sumOf { it.length() }

    fun newId(): String = UUID.randomUUID().toString().take(12)

    // ---- Saving ----

    private fun changed() {
        main.removeCallbacks(save)
        main.postDelayed(save, 400)
    }

    /** Called when a window goes to the background, so nothing waits on the timer. */
    fun flush() {
        main.removeCallbacks(save)
        writeSoon()
    }

    private fun writeSoon() {
        val text = toJson().toString()
        writer.execute { writeIndex(text) }
    }

    private fun writeIndex(text: String) {
        val file = File(root, "library.json")
        try {
            // The one before stays as a spare, in case this one turns out unreadable.
            if (file.length() > 0) file.copyTo(File(root, "library.json.old"), overwrite = true)
            SafeFile.write(file, text)
        } catch (e: IOException) {
            // Usually a full disk. The last good copy is untouched, and the next change tries again.
        }
    }

    private fun read() {
        val file = File(root, "library.json")
        val spare = File(root, "library.json.old")
        if (!file.exists() && !spare.exists()) return
        if (load(file)) return
        // Keep the unreadable file instead of overwriting it with an empty library.
        if (file.exists()) file.copyTo(File(root, "library-damaged-${System.currentTimeMillis()}.json"))
        load(spare)
    }

    private fun load(file: File): Boolean = try {
        fromJson(JSONObject(file.readText()))
        true
    } catch (e: org.json.JSONException) {
        false
    } catch (e: IOException) {
        false
    }

    private fun toJson() = JSONObject().apply {
        put("version", 1)
        put("games", JSONArray(games.map {
            JSONObject().put("id", it.id).put("name", it.name).putOpt("cover", it.cover).put("opened", it.opened)
                .put("roms", JSONArray(it.roms)).putOpt("retroId", it.retroId).put("retroAsk", it.retroAsk)
                .putOpt("rommId", it.rommId).put("rommAsk", it.rommAsk)
        }))
        put("guides", JSONArray(guides.map {
            JSONObject().put("id", it.id).put("game", it.gameId).put("title", it.title).put("kind", it.kind.name)
                .put("file", it.file).putOpt("source", it.source).put("position", it.position.toDouble())
                .put("progress", it.progress.toDouble()).put("opened", it.opened).putOpt("textSize", it.textSize)
                .putOpt("font", it.font).put("reflow", it.reflow).put("darkPages", it.darkPages).putOpt("translateTo", it.translateTo)
                .put("bookmarks", JSONArray(it.bookmarks.map { b -> b.toDouble() }))
        }))
        put("checklists", JSONObject().also { all ->
            checklists.forEach { (id, items) ->
                all.put(id, JSONArray(items.map { JSONObject().put("text", it.text).put("done", it.done) }))
            }
        })
        put("settings", settings.let {
            JSONObject().put("theme", it.theme).put("textSize", it.textSize).put("font", it.font).put("justify", it.justify)
                .put("keepScreenOn", it.keepScreenOn).put("handsOff", it.handsOff).put("smallScreenFirst", it.smallScreenFirst)
                .putOpt("cocoonFolder", it.cocoonFolder).putOpt("retroArchFolder", it.retroArchFolder).put("follow", it.follow)
                .put("detectionHint", it.detectionHint).putOpt("translateTo", it.translateTo)
                .put("rows", it.rows).put("byName", it.byName).put("stick", it.stick).putOpt("language", it.language).put("autoUpdate", it.autoUpdate)
                .putOpt("guideSource", it.guideSource).put("guideAddress", it.guideAddress).put("autoGuides", it.autoGuides)
        })
    }

    private fun fromJson(o: JSONObject) {
        val newGames = o.objects("games").map {
            Game(it.getString("id"), it.getString("name"), it.text("cover"), it.optLong("opened"),
                it.optJSONArray("roms")?.let { a -> List(a.length()) { i -> a.getString(i) } }.orEmpty(),
                if (it.has("retroId")) it.getInt("retroId") else null, it.optBoolean("retroAsk"),
                if (it.has("rommId")) it.getInt("rommId") else null, it.optBoolean("rommAsk"))
        }
        val newGuides = o.objects("guides").map {
            Guide(
                it.getString("id"), it.getString("game"), it.getString("title"), kindOf(it.getString("kind")),
                it.getString("file"), it.text("source"), it.optDouble("position", 0.0).toFloat(),
                it.optDouble("progress", 0.0).toFloat(), it.optLong("opened"),
                if (it.has("textSize")) it.getInt("textSize") else null, it.text("font"), it.optBoolean("reflow", true),
                it.optJSONArray("bookmarks")?.let { a -> List(a.length()) { i -> a.getDouble(i).toFloat() } }.orEmpty(),
                it.optBoolean("darkPages"), it.text("translateTo"),
            )
        }
        val lists = o.optJSONObject("checklists") ?: JSONObject()
        val newLists = lists.keys().asSequence().map { id ->
            id to lists.objects(id).map { CheckItem(it.getString("text"), it.optBoolean("done")) }
        }.toList()
        val d = Settings()
        val newSettings = o.optJSONObject("settings")?.let {
            Settings(
                it.optString("theme", d.theme), it.optInt("textSize", d.textSize), it.optString("font", d.font),
                it.optBoolean("justify", d.justify), it.optBoolean("keepScreenOn", d.keepScreenOn),
                it.optBoolean("handsOff", d.handsOff), it.optBoolean("smallScreenFirst", d.smallScreenFirst),
                it.text("cocoonFolder"), it.text("retroArchFolder"), it.optBoolean("follow", d.follow), it.optBoolean("detectionHint", d.detectionHint), it.text("translateTo"),
                it.optBoolean("rows", d.rows), it.optBoolean("byName", d.byName), it.optInt("stick", d.stick), it.text("language"), it.optBoolean("autoUpdate", d.autoUpdate),
                it.text("guideSource"), it.optString("guideAddress"), it.optBoolean("autoGuides"),
            )
        } ?: d
        games.clear(); games += newGames
        guides.clear(); guides += newGuides
        checklists.clear(); checklists += newLists
        settings = newSettings
    }

    /** A backup from a later version may hold kinds this one doesn't know. */
    private fun kindOf(name: String) = Kind.entries.firstOrNull { it.name == name } ?: throw org.json.JSONException("Unknown kind of guide: $name")

    private fun JSONObject.objects(key: String): List<JSONObject> =
        optJSONArray(key)?.let { a -> List(a.length()) { a.getJSONObject(it) } }.orEmpty()

    private fun JSONObject.text(key: String): String? = if (isNull(key)) null else getString(key)

    // ---- Backup ----

    /** [index] must be made on the main thread with [snapshot]. */
    fun backup(index: String, out: OutputStream) = ZipOutputStream(out.buffered()).use { zip ->
        zip.putNextEntry(ZipEntry("library.json"))
        zip.write(index.toByteArray())
        for (folder in listOf("guides", "covers")) {
            File(root, folder).walk().filter { it.isFile }.forEach { f ->
                zip.putNextEntry(ZipEntry(f.relativeTo(root).invariantSeparatorsPath))
                f.inputStream().use { it.copyTo(zip) }
            }
        }
    }

    fun snapshot(): String = toJson().toString()

    /** Unpacks a backup beside the current files and returns its index. Pass that to [adopt] on the main thread. */
    fun unpack(input: InputStream): String {
        val staging = File(root, "restore").apply { deleteRecursively(); mkdirs() }
        try {
            return unpack(input, staging)
        } catch (e: Exception) {
            staging.deleteRecursively() // Half a library takes up a lot of room.
            throw e
        }
    }

    private fun unpack(input: InputStream, staging: File): String {
        ZipInputStream(input.buffered()).use { zip ->
            generateSequence { zip.nextEntry }.filterNot { it.isDirectory }.forEach { entry ->
                val target = File(staging, entry.name)
                require(target.canonicalPath.startsWith(staging.canonicalPath + File.separator)) { "Unsafe path in backup" }
                target.parentFile?.mkdirs()
                target.outputStream().use { zip.copyTo(it) }
            }
        }
        val index = File(staging, "library.json")
        require(index.exists()) { tr("This file is not a Dux Ludi backup") }
        return index.readText()
    }

    /** Replaces the library with the unpacked backup. */
    fun adopt(index: String) {
        val here = settings
        fromJson(JSONObject(index))
        // Folder permissions belong to this install, not to the backup.
        settings = settings.copy(cocoonFolder = here.cocoonFolder, retroArchFolder = here.retroArchFolder)
        MarkStore.forgetAll()
        val replaced = File(root, "replaced-${newId()}").apply { mkdirs() }
        // Move the old files aside and delete them last, so that no moment has neither the old nor the new ones.
        for (folder in listOf("guides", "covers")) {
            File(root, folder).renameTo(File(replaced, folder))
            File(root, "restore/$folder").renameTo(File(root, folder))
        }
        flush()
        writer.execute {
            replaced.deleteRecursively()
            File(root, "restore").deleteRecursively()
        }
    }
}
