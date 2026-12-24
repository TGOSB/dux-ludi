package app.duxludi

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import android.provider.DocumentsContract
import org.json.JSONException
import org.json.JSONObject
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Locale

/** A game some app says it started. [app] is the package that runs it. */
data class Started(val title: String, val time: Long, val app: String)

/** The app in front on the other screen. */
data class Front(val app: String, val label: String, val isGame: Boolean)

/** What is being played. [title] is null when an emulator is open but nothing says which game it runs. */
data class Playing(val title: String?, val appLabel: String?)

/** Reads the records that launchers and emulators leave, and works out the current game from them. */
object Detect {
    private val EMULATORS = listOf(
        "com.retroarch", "duckstation", "dolphin", "azahar", "citra", "lime3ds", "ppsspp", "aethersx2", "nethersx2", "mupen64", "yabasanshiro",
        "yabasanshioro", "rpcsx", "melonds", "drastic", "yuzu", "eden", "citron", "sudachi", "skyline", "vita3k", "flycast", "redream", "epsxe",
        "pizzaboy", "myboy", "myoldboy", "snes9x", "nostalgiaemulator", "scummvm", "winlator", "gamehub", "gamenative", "cemu", "emulator",
    )
    private const val DAY = 24 * 60 * 60 * 1000L
    private const val RETROARCH = "com.retroarch"

    fun isEmulator(app: String) = EMULATORS.any { it in app.lowercase() }
    private fun sameApp(a: String, b: String) = a == b || a.startsWith("com.retroarch") && b.startsWith("com.retroarch")

    /**
     * [front] is null when no app is in front, and [canSeeFront] is false when Android has not been asked to tell.
     * RetroArch's record covers every game it opens, so its last one counts however old it looks.
     */
    fun decide(now: Long, canSeeFront: Boolean, front: Front?, started: List<Started>): Playing? {
        val recent = started.filter { now - it.time < DAY }
        if (!canSeeFront) return recent.maxByOrNull { it.time }?.let { Playing(it.title, null) }
        if (front == null) return null
        if (isEmulator(front.app)) {
            val known = started.filter { sameApp(it.app, front.app) && (it in recent || it.app == RETROARCH) }
            return Playing(known.maxByOrNull { it.time }?.title, front.label)
        }
        return if (front.isGame) Playing(front.label, front.label) else null
    }

    /** Finds the last game in Cocoon's launch log. */
    fun cocoon(log: String): Started? {
        val block = log.split("══ Launch: ").drop(1).lastOrNull { !it.contains("Launch FAIL", ignoreCase = true) } ?: return null
        val title = block.substringBefore(" ══").trim()
        // The title line's own time comes before the split, so take the next one.
        val stamp = Regex("""\[(\d{4}-\d\d-\d\d \d\d:\d\d:\d\d\.\d{3})]""").find(block)?.groupValues?.get(1) ?: return null
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT).parse(stamp, ParsePosition(0))?.time ?: return null
        val app = Regex("""Player: .*\(([\w.]+)/""").find(block)?.groupValues?.get(1).orEmpty()
        return if (title.isEmpty()) null else Started(title, time, app)
    }

    /** RetroArch puts the latest game first in its history. The entries have no time, so [time] says when it was noticed. */
    fun retroArch(history: String, time: Long): Started? {
        val item = try {
            JSONObject(history).getJSONArray("items").optJSONObject(0) ?: return null
        } catch (e: JSONException) {
            return null // Being written right now, or an old format.
        }
        val title = item.optString("label").ifBlank { title(item.optString("path")) }
        return if (title.isBlank()) null else Started(title, time, RETROARCH)
    }

    /** "/roms/GBA/Castlevania - Circle of the Moon (USA).zip" becomes "Castlevania - Circle of the Moon". */
    fun title(path: String): String {
        // Inside archives, RetroArch writes "game.zip#game.gba". A name can hold a "#" of its own.
        val file = path.replace(Regex("""(\.(zip|7z|apk))#.*$""", RegexOption.IGNORE_CASE), "$1")
        // Only an address has folders. "Pokemon Red/Blue" is a name.
        val last = when {
            "://" in file -> Uri.decode(file).substringAfterLast('/')
            file.startsWith("/") -> file.substringAfterLast('/')
            else -> file
        }
        // The ".2" of "Vol.2" isn't a file type.
        val name = last.replace(Regex("""\.(?!\d+$)[A-Za-z0-9]{1,5}$"""), "")
        val bare = name.replace(Regex("""\s*[(\[][^)\]]*[)\]]"""), "").replace('_', ' ').trim().ifEmpty { name }
        return Regex("""^(.+?), (The|A|An)\b(.*)$""").find(bare)?.let { "${it.groupValues[2]} ${it.groupValues[1]}${it.groupValues[3]}" } ?: bare
    }

    /** Two titles with the same key are the same game. */
    fun key(title: String): String = java.text.Normalizer.normalize(title(title), java.text.Normalizer.Form.NFD).lowercase()
        .replace(Regex("""\p{M}"""), "").replace("&", " and ").replace(Regex("""['’.]"""), "").replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()
        .removePrefix("the ")

    fun match(title: String, games: List<Game>): Game? {
        val key = key(title).ifEmpty { return null }
        return games.firstOrNull { key in it.roms } ?: games.firstOrNull { key(it.name) == key }
    }
}

/** The windows in front, the latest last. With two screens there are two. */
class Windows {
    private val open = linkedSetOf<Pair<String, String?>>()

    fun resumed(app: String, window: String?) { paused(app, window); open += app to window }
    fun paused(app: String, window: String?) { open -= app to window }
    fun clear() = open.clear()

    /** The app opened last, other than [own]. */
    fun front(own: String): String? = open.lastOrNull { it.first != own }?.first
}

/** The parts that ask Android. All of it runs off the main thread. */
object Watcher {
    val COCOON = listOf("launch_debug.log")
    val RETROARCH = listOf("playlists/builtin/content_history.lpl", "content_history.lpl", "playlists/content_history.lpl")

    fun canSeeFront(c: Context): Boolean {
        val ops = c.getSystemService(AppOpsManager::class.java)
        @Suppress("DEPRECATION")
        return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName) == AppOpsManager.MODE_ALLOWED
    }

    fun look(c: Context, s: Settings): Playing? {
        val started = listOfNotNull(cocoon(c, s), retroArch(c, s))
        val sees = canSeeFront(c)
        return Detect.decide(System.currentTimeMillis(), sees, if (sees) front(c) else null, started)
    }

    fun cocoon(c: Context, s: Settings) = s.cocoonFolder?.let { read(c, it, COCOON) }?.let { (text, _) -> Detect.cocoon(text) }

    /**
     * On some devices, the Thor among them, RetroArch rewrites its history without the file's date changing.
     * So remember the last game seen, and take a different one as started now.
     */
    fun retroArch(c: Context, s: Settings): Started? {
        val (text, modified) = s.retroArchFolder?.let { read(c, it, RETROARCH) } ?: return null
        val last = Detect.retroArch(text, modified) ?: return null
        val memory = c.getSharedPreferences("detection", Context.MODE_PRIVATE)
        val seen = memory.getString("title", null)
        if (seen == last.title) return last.copy(time = maxOf(modified, memory.getLong("time", 0)))
        val time = if (seen == null) modified else System.currentTimeMillis()
        memory.edit().putString("title", last.title).putLong("time", time).apply()
        return last.copy(time = time)
    }

    /** Whether a folder the person picked holds the file we need. */
    fun has(c: Context, folder: String, files: List<String>) = read(c, folder, files) != null

    private fun read(c: Context, folder: String, files: List<String>): Pair<String, Long>? {
        val tree = Uri.parse(folder)
        for (file in files) {
            val uri = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree).trimEnd('/') + "/" + file)
            try {
                val time = c.contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)
                    ?.use { if (it.moveToFirst()) it.getLong(0) else null } ?: continue
                // This runs every few seconds, and launch logs grow, so read only the end. RetroArch's history fits whole.
                val bytes = c.contentResolver.openFileDescriptor(uri, "r")?.use { d ->
                    FileInputStream(d.fileDescriptor).use { s ->
                        if (files === COCOON) s.channel.position((s.channel.size() - 200_000).coerceAtLeast(0))
                        s.readBytes()
                    }
                } ?: continue
                return bytes.toString(Charsets.UTF_8) to time
            } catch (e: FileNotFoundException) {
                continue
            } catch (e: IllegalArgumentException) { // How the storage provider reports a missing file.
                continue
            } catch (e: IOException) {
                continue
            } catch (e: SecurityException) { // The folder's permission was taken back.
                return null
            }
        }
        return null
    }

    private val open = Windows()
    private var readUpTo = 0L

    @Synchronized
    private fun front(c: Context): Front? {
        val now = System.currentTimeMillis()
        if (readUpTo > now) { open.clear(); readUpTo = 0 } // The clock was set back.
        // Half a day of events takes a while to read, so after the first time only read the new ones.
        val events = c.getSystemService(UsageStatsManager::class.java).queryEvents(maxOf(readUpTo, now - 12 * 60 * 60 * 1000L), now) ?: return null
        val event = UsageEvents.Event()
        while (events.getNextEvent(event)) {
            readUpTo = maxOf(readUpTo, event.timeStamp)
            when (event.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> open.resumed(event.packageName, event.className)
                // "Stopped" always follows a pause. It can come after the same game was started again, and would hide it.
                UsageEvents.Event.ACTIVITY_PAUSED -> open.paused(event.packageName, event.className)
                UsageEvents.Event.DEVICE_SHUTDOWN, UsageEvents.Event.DEVICE_STARTUP -> open.clear()
            }
        }
        val app = open.front(c.packageName) ?: return null
        val pm = c.packageManager
        return try {
            val info = pm.getApplicationInfo(app, 0)
            Front(app, pm.getApplicationLabel(info).toString(), info.category == ApplicationInfo.CATEGORY_GAME)
        } catch (e: PackageManager.NameNotFoundException) {
            Front(app, app, false)
        }
    }

    fun pickerStart(folder: String): Uri = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:$folder")

    fun keepAccess(c: Context, uri: Uri) = c.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
}
