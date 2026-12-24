package app.duxludi

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * Box art from ScreenScraper, which gives every app its own ID and password on request.
 * This app's source is public, so they are not part of it: the person types them in, and they stay on the device like other accounts.
 */
object ScreenScraper {
    private const val SITE = "https://api.screenscraper.fr/api2/"
    const val APP_ID = "screenId"
    const val APP_PASSWORD = "screenPassword"
    const val USER = "screenUser"
    const val USER_PASSWORD = "screenUserPassword"

    /** [address] holds the passwords, so it must never be shown or stored. [id] names the picture without them. */
    class Cover(val id: String, val name: String, val system: String, val address: String)

    fun ready(c: Context) = Accounts.get(c, APP_ID).isNotEmpty()

    private fun url(page: String, id: String, password: String, user: String, userPassword: String, more: String = ""): String {
        val member = if (user.isEmpty()) "" else "&ssid=${Net.encode(user)}&sspassword=${Net.encode(userPassword)}"
        return "$SITE$page.php?devid=${Net.encode(id)}&devpassword=${Net.encode(password)}&softname=DuxLudi&output=json$member$more"
    }

    /** Asks for something small, which fails when an ID or password is wrong. */
    fun check(id: String, password: String, user: String, userPassword: String) {
        ask(url(if (user.isEmpty()) "ssinfraInfos" else "ssuserInfos", id.trim(), password.trim(), user.trim(), userPassword.trim()))
    }

    fun search(c: Context, name: String): List<Cover> {
        fun saved(key: String) = Accounts.get(c, key)
        val address = url("jeuRecherche", saved(APP_ID), saved(APP_PASSWORD), saved(USER), saved(USER_PASSWORD), "&recherche=" + Net.encode(Detect.title(name)))
        return try {
            parse(ask(address))
        } catch (e: HttpProblem) {
            if (e.code == 404) emptyList() else throw e
        }
    }

    private fun ask(address: String): JSONObject = try {
        val text = Net.get(address)
        try { JSONObject(text) } catch (e: JSONException) { throw IOException(tr("ScreenScraper's answer made no sense")) }
    } catch (e: HttpProblem) {
        throw when (e.code) {
            403 -> IOException(tr("ScreenScraper didn't accept the ID or password"))
            401, 423 -> IOException(tr("ScreenScraper is too busy right now. Try again later."))
            429 -> IOException(tr("ScreenScraper asks for a break. Try again in a minute."))
            430, 431 -> IOException(tr("You've used up today's searches on ScreenScraper"))
            426 -> IOException(tr("ScreenScraper no longer accepts this version of Dux Ludi"))
            else -> e
        }
    }

    private val REGIONS = listOf("us", "wor", "eu", "uk", "ss", "jp")

    /** One front cover for each game that has one. A search without results gives a list with one empty game. */
    fun parse(answer: JSONObject): List<Cover> {
        val games = answer.optJSONObject("response")?.optJSONArray("jeux") ?: return emptyList()
        return (0 until games.length()).mapNotNull { games.optJSONObject(it) }.mapNotNull { game ->
            val pictures = game.optJSONArray("medias")?.let { all -> List(all.length()) { all.getJSONObject(it) } }.orEmpty().filter { it.optString("type") == "box-2D" }
            val picture = pictures.minByOrNull { rank(it.optString("region")) } ?: return@mapNotNull null
            val names = game.optJSONArray("noms")?.let { all -> List(all.length()) { all.getJSONObject(it) } }.orEmpty()
            val name = names.minByOrNull { rank(it.optString("region")) }?.optString("text").orEmpty()
            val address = picture.optString("url")
            if (!address.startsWith("https://") || name.startsWith("ZZZ(notgame)")) return@mapNotNull null
            Cover(game.optString("id") + "-" + picture.optString("region"), name, game.optJSONObject("systeme")?.optString("text").orEmpty(), address)
        }.distinctBy { it.id } // A list on screen can't hold the same one twice.
    }

    private fun rank(region: String) = REGIONS.indexOf(region).let { if (it < 0) REGIONS.size else it }

    /** People without a paid membership get one connection, so the pictures wait for each other. */
    private val line = Mutex()

    suspend fun picture(c: Context, cover: Cover): File = line.withLock {
        withContext(Dispatchers.IO) {
            File(c.cacheDir, "pictures/screenscraper-" + cover.id.replace(Regex("[^A-Za-z0-9-]"), "_")).also { file ->
                if (!file.exists()) {
                    file.parentFile?.mkdirs()
                    val part = File(file.path + Library.newId())
                    try {
                        Net.download(cover.address, part)
                        part.renameTo(file)
                    } finally {
                        part.delete()
                    }
                }
            }
        }
    }
}

@Composable
fun ScreenScraperPicture(cover: ScreenScraper.Cover, modifier: Modifier) {
    val context = LocalContext.current
    val picture by produceState<Bitmap?>(null, cover.id) {
        value = try {
            val file = ScreenScraper.picture(context, cover)
            withContext(Dispatchers.IO) { BitmapFactory.decodeFile(file.path) }
        } catch (e: IOException) {
            null // The name below it is enough.
        }
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant)) { picture?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) } }
}

/** The line under Accounts in the settings. */
@Composable
fun ScreenScraperRow(app: MainActivity) {
    var on by remember { mutableStateOf(ScreenScraper.ready(app)) }
    var asking by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(if (on) tr("ScreenScraper covers are on") else tr("Covers from ScreenScraper"), Modifier.weight(1f))
        if (on) TextButton({
            Accounts.set(app, ScreenScraper.APP_ID to "", ScreenScraper.APP_PASSWORD to "", ScreenScraper.USER to "", ScreenScraper.USER_PASSWORD to "")
            on = false
        }) { Text(tr("Disconnect")) } else TextButton({ asking = true }) { Text(tr("Set up")) }
    }
    if (!asking) return
    val scope = rememberCoroutineScope()
    val typed = remember { List(4) { mutableStateOf("") } }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val (id, password, user, userPassword) = typed.map { it.value }
    AlertDialog(
        { asking = false }, modifier = Modifier.dialogEdge(), title = { Text("ScreenScraper") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
                Text(tr("ScreenScraper gives developers an ID and password on its forum. What you type stays on this device."), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                listOf(tr("Developer ID"), tr("Developer password"), tr("Your user name, if you have one"), tr("Your password")).forEachIndexed { i, label ->
                    OutlinedTextField(
                        typed[i].value, { typed[i].value = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(label) },
                        visualTransformation = if (i % 2 == 1) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
                        keyboardOptions = KeyboardOptions(keyboardType = if (i % 2 == 1) KeyboardType.Password else KeyboardType.Text, autoCorrectEnabled = false),
                    )
                }
                problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton({
                busy = true
                scope.launch {
                    problem = tryOnline { withContext(Dispatchers.IO) { ScreenScraper.check(id, password, user, userPassword) } }
                    if (problem == null) {
                        Accounts.set(app, ScreenScraper.APP_ID to id, ScreenScraper.APP_PASSWORD to password, ScreenScraper.USER to user, ScreenScraper.USER_PASSWORD to userPassword)
                        on = true
                        asking = false
                    }
                    busy = false
                }
            }, enabled = !busy && id.isNotBlank() && password.isNotBlank()) { Text(if (busy) tr("Checking…") else tr("Connect")) }
        },
        dismissButton = { TextButton({ asking = false }) { Text(tr("Cancel")) } },
    )
}
