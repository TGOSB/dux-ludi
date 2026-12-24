package app.duxludi

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** A server answered, but not with what was asked for. */
class HttpProblem(val code: Int, val body: String) : IOException(tr("The server answered with error {0}", code))

/** Plain web requests. All of these block, so call them off the main thread. */
object Net {
    fun encode(s: String): String = URLEncoder.encode(s, "UTF-8")

    fun get(url: String, headers: Map<String, String> = emptyMap()): String = open(url, headers).read()

    fun post(url: String, headers: Map<String, String>, body: String): String = open(url, headers).run {
        requestMethod = "POST"
        doOutput = true
        readTimeout = 180_000 // Written answers take a while.
        setRequestProperty("Content-Type", "application/json")
        instanceFollowRedirects = false // What is sent is for this server only.
        outputStream.use { it.write(body.toByteArray()) }
        read()
    }

    /** Saves [url] to [to]. [progress] gets the bytes so far, and throws to stop. */
    fun download(url: String, to: File, headers: Map<String, String> = emptyMap(), progress: (Long) -> Unit = {}) = open(url, headers).let { c ->
        try {
            if (c.responseCode !in 200..299) throw HttpProblem(c.responseCode, "")
            c.inputStream.use { input ->
                to.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        total += n
                        progress(total)
                    }
                }
            }
        } finally {
            c.disconnect()
        }
    }

    private fun open(url: String, headers: Map<String, String> = emptyMap()) = (URL(url).openConnection() as? HttpURLConnection ?: throw IOException(tr("Unsupported address"))).apply {
        connectTimeout = 15_000
        readTimeout = 30_000
        setRequestProperty("User-Agent", "DuxLudi/${BuildConfig.VERSION_NAME} (Android)")
        if (headers.isNotEmpty()) instanceFollowRedirects = false // The key is for this server only.
        try {
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        } catch (e: IllegalArgumentException) { // A pasted key can hold signs that no request may carry.
            throw IOException(tr("That key has characters that can't be in a key"))
        }
    }

    private fun HttpURLConnection.read(): String = try {
        if (responseCode !in 200..299) throw HttpProblem(responseCode, errorStream?.use { it.readBytes().decodeToString() }.orEmpty())
        inputStream.use { it.readBytes().decodeToString() }
    } finally {
        disconnect()
    }
}

/** Names and keys the person typed in. They stay out of the library file, so they never end up in a backup. */
object Accounts {
    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("accounts", Context.MODE_PRIVATE)
    fun get(c: Context, key: String): String = prefs(c).getString(key, "").orEmpty()
    fun set(c: Context, vararg values: Pair<String, String>) = prefs(c).edit().apply { values.forEach { (k, v) -> putString(k, v.trim()) } }.apply()

    const val RETRO_NAME = "retroName"
    const val RETRO_KEY = "retroKey"
    const val ROMM_ADDRESS = "rommAddress"
    const val ROMM_TOKEN = "rommToken"
}

/** A small picture from the web, kept in the cache after the first time. */
@Composable
fun WebPicture(url: String, modifier: Modifier) {
    val cache = LocalContext.current.cacheDir
    val picture by produceState<Bitmap?>(null, url) {
        value = withContext(Dispatchers.IO) {
            val file = File(cache, "pictures/" + url.substringAfter("//").replace(Regex("[^A-Za-z0-9.]"), "_"))
            try {
                if (!file.exists()) {
                    file.parentFile?.mkdirs()
                    val part = File(file.path + Library.newId())
                    Net.download(url, part)
                    part.renameTo(file)
                }
                BitmapFactory.decodeFile(file.path)
            } catch (e: IOException) {
                null // Offline. The empty frame is enough.
            }
        }
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
        picture?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) }
    }
}
