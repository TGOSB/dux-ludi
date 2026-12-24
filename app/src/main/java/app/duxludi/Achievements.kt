package app.duxludi

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException

data class Achievement(
    val id: Int, val title: String, val description: String, val points: Int, val badge: String, val earned: Boolean,
    /** "progression", "win_condition", "missable" or empty. */
    val type: String,
    /** How many of the game's players have it. */
    val winners: Int = 0,
    /** When it was first earned, as "2026-12-24 01:57:02", or empty. */
    val earnedAt: String = "",
)

/** A game on RetroAchievements that the person has played there. */
data class RetroGame(val id: Int, val title: String, val console: String, val earned: Int, val total: Int)

data class Progress(val title: String, val console: String, val achievements: List<Achievement>, /** Web address of the box art, or empty. */ val boxArt: String = "") {
    val earned get() = achievements.count { it.earned }
}

/** Reads the person's progress from RetroAchievements. The last answers are kept for offline use. */
object Retro {
    private const val API = "https://retroachievements.org/API/"

    val progress = mutableStateMapOf<Int, Progress>()
    var played by mutableStateOf<List<RetroGame>>(emptyList())
        private set

    fun connected(c: Context) = Accounts.get(c, Accounts.RETRO_KEY).isNotEmpty()

    /** Checks the name and key, and keeps them if they work. */
    suspend fun connect(c: Context, name: String, key: String) = withContext(Dispatchers.IO) {
        call(name.trim(), key.trim(), "API_GetUserProfile.php", "")
        Accounts.set(c, Accounts.RETRO_NAME to name, Accounts.RETRO_KEY to key)
    }

    fun disconnect(c: Context) {
        Accounts.set(c, Accounts.RETRO_NAME to "", Accounts.RETRO_KEY to "")
        progress.clear()
        played = emptyList()
        folder(c).deleteRecursively()
    }

    /** Finds the games played with RetroAchievements on, the latest first. */
    suspend fun loadPlayed(c: Context) {
        played = withContext(Dispatchers.IO) {
            val recent = parseRecent(call(c, "API_GetUserRecentlyPlayedGames.php", "&c=50"))
            val all = mutableListOf<RetroGame>()
            while (true) {
                val page = JSONObject(call(c, "API_GetUserCompletionProgress.php", "&c=500&o=${all.size}"))
                val games = parseCompletion(page)
                all += games
                if (games.isEmpty() || all.size >= page.optInt("Total")) break
            }
            (recent + all).distinctBy { it.id }
        }
    }

    suspend fun load(c: Context, id: Int) {
        val file = File(folder(c), "$id.json")
        if (id !in progress) withContext(Dispatchers.IO) { if (file.exists()) readOrNull(file) else null }?.let { progress[id] = it }
        val fresh = withContext(Dispatchers.IO) {
            val text = call(c, "API_GetGameInfoAndUserProgress.php", "&g=$id")
            parse(text).also {
                file.parentFile?.mkdirs()
                file.writeText(text)
            }
        }
        progress[id] = fresh
    }

    /** What the game last said about where the person is, such as "Desert Palace, 5 hearts". Null if they last played another game. */
    suspend fun status(c: Context, id: Int): String? = withContext(Dispatchers.IO) { parseStatus(call(c, "API_GetUserProfile.php", ""), id) }

    private fun readOrNull(file: File) = try { parse(file.readText()) } catch (e: JSONException) { null }
    private fun folder(c: Context) = File(c.filesDir, "achievements")
    private fun call(c: Context, page: String, query: String) = call(Accounts.get(c, Accounts.RETRO_NAME), Accounts.get(c, Accounts.RETRO_KEY), page, query)

    private fun call(name: String, key: String, page: String, query: String): String = try {
        Net.get("$API$page?u=${Net.encode(name)}&y=${Net.encode(key)}$query")
    } catch (e: HttpProblem) {
        throw IOException(when (e.code) {
            401, 403, 419 -> tr("RetroAchievements didn't accept that name and key")
            404 -> tr("RetroAchievements doesn't know that name or game")
            429 -> tr("RetroAchievements is limiting requests. Try again in a minute.")
            else -> tr("RetroAchievements answered with error {0}", e.code)
        })
    }

    fun parse(text: String): Progress {
        val o = JSONObject(text)
        // With no achievements this is an empty list instead of an object.
        val all = o.optJSONObject("Achievements") ?: JSONObject()
        val list = all.keys().asSequence().map { all.getJSONObject(it) }.sortedWith(compareBy({ it.optInt("DisplayOrder") }, { it.optInt("ID") })).map {
            Achievement(
                it.getInt("ID"), it.getString("Title"), it.optString("Description"), it.optInt("Points"), it.optString("BadgeName"),
                !it.isNull("DateEarned") || !it.isNull("DateEarnedHardcore"), if (it.isNull("type")) "" else it.getString("type"), it.optInt("NumAwarded"),
                listOf("DateEarned", "DateEarnedHardcore").filterNot { key -> it.isNull(key) }.minOfOrNull { key -> it.getString(key) }.orEmpty(),
            )
        }.toList()
        return Progress(o.getString("Title"), o.optString("ConsoleName"), list, o.optString("ImageBoxArt").let { if (it.startsWith("/")) "https://media.retroachievements.org$it" else "" })
    }

    fun parseStatus(text: String, id: Int): String? {
        val o = JSONObject(text)
        if (o.optInt("LastGameID") != id || o.isNull("RichPresenceMsg")) return null
        return o.getString("RichPresenceMsg").trim().ifEmpty { null }
    }

    fun parseRecent(text: String): List<RetroGame> = JSONArray(text).let { a ->
        List(a.length()) { a.getJSONObject(it) }.map {
            RetroGame(it.getInt("GameID"), it.getString("Title"), it.optString("ConsoleName"), it.optInt("NumAchieved"), it.optInt("AchievementsTotal"))
        }
    }

    fun parseCompletion(page: JSONObject): List<RetroGame> = page.getJSONArray("Results").let { a ->
        List(a.length()) { a.getJSONObject(it) }.map {
            RetroGame(it.getInt("GameID"), it.getString("Title"), it.optString("ConsoleName"), it.optInt("NumAwarded"), it.optInt("MaxPossible"))
        }
    }

    /** The one played game that this is. Null if there is none, or if it was played on several systems. */
    fun match(game: Game, played: List<RetroGame>): RetroGame? {
        val keys = game.roms + Detect.key(game.name)
        // Regional names are written "Mega Man | Rockman".
        return played.filter { p -> p.title.split(" | ").any { Detect.key(it) in keys } }.singleOrNull()
    }
}
