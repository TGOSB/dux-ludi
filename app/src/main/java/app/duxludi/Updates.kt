package app.duxludi

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.net.ConnectivityManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** A published version of the app. [sha256] is empty if GitHub didn't give one. */
data class Release(val version: String, val notes: String, val url: String, val bytes: Long, val sha256: String)

/** Finds new versions on the project's GitHub page. Android itself refuses an update that isn't signed with the same key. */
object Updates {
    private const val HOUR = 60 * 60 * 1000L
    private const val LATEST = "https://api.github.com/repos/TGOSB/dux-ludi/releases/latest"

    /** The latest release if it is newer than this one, or null. */
    fun check(): Release? = try {
        parse(Net.get(LATEST))?.takeIf { newer(it.version, BuildConfig.VERSION_NAME) }
    } catch (e: HttpProblem) {
        // GitHub answers 404 when nothing has been released yet.
        if (e.code == 404) null else throw e
    }

    /** A release has a small file for arm64, which nearly every device is, and may have one named "universal" for all others. */
    fun parse(text: String, arm64: Boolean = "arm64-v8a" in Build.SUPPORTED_ABIS): Release? {
        val o = JSONObject(text)
        val files = o.getJSONArray("assets")
        val apks = List(files.length()) { files.getJSONObject(it) }.filter { it.getString("name").endsWith(".apk") }
        val (universal, small) = apks.partition { "universal" in it.getString("name") }
        val apk = (if (arm64) small + universal else universal).firstOrNull() ?: return null
        return Release(
            o.getString("tag_name").removePrefix("v"), if (o.isNull("body")) "" else o.optString("body").trim(), apk.getString("browser_download_url"), apk.optLong("size"),
            if (apk.isNull("digest")) "" else apk.optString("digest").removePrefix("sha256:"),
        )
    }

    fun newer(a: String, b: String): Boolean {
        fun parts(v: String) = v.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val x = parts(a)
        val y = parts(b)
        for (i in 0 until maxOf(x.size, y.size)) (x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }).let { if (it != 0) return it > 0 }
        return false
    }

    /** A new version that is downloaded and only needs the person's yes. */
    var ready by mutableStateOf<Release?>(null)
        private set
    private val busy = Mutex()
    private fun memory(c: Context) = c.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private fun kept(c: Context) = File(c.cacheDir, "update.apk")

    /** Looks for a new version twice a day and downloads it on Wi-Fi. Runs until cancelled. */
    suspend fun follow(c: Context) {
        while (true) {
            ready = withContext(Dispatchers.IO) { saved(c) }
            val wait = memory(c).getLong("checked", 0) + 12 * HOUR - System.currentTimeMillis()
            if (wait in 1..12 * HOUR) { delay(wait); continue }
            val metered = c.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered
            val problem = if (metered) "" else tryOnline {
                withContext(Dispatchers.IO) { check()?.let { fetch(c, it) {} } }
                memory(c).edit().putLong("checked", System.currentTimeMillis()).apply()
            }
            if (problem != null) delay(HOUR) // Offline, or GitHub is busy.
        }
    }

    fun forget(c: Context) {
        ready = null
        kept(c).delete()
        memory(c).edit().clear().apply()
    }

    /** The downloaded version, if it is still there and newer than this one. */
    private fun saved(c: Context): Release? {
        val version = memory(c).getString("version", null) ?: return null
        if (kept(c).exists() && newer(version, BuildConfig.VERSION_NAME)) return Release(version, memory(c).getString("notes", "").orEmpty(), "", kept(c).length(), "")
        kept(c).delete()
        return null
    }

    /** Downloads [release], or finds the copy that is already here. */
    suspend fun fetch(c: Context, release: Release, progress: (Float) -> Unit): File = busy.withLock {
        withContext(Dispatchers.IO) {
            if (saved(c)?.version != release.version) {
                // Android may clear the cache at any time. Then only a new check knows where the file is.
                if (release.url.isEmpty()) {
                    ready = null
                    memory(c).edit().remove("checked").apply()
                    throw IOException(tr("The download was damaged. Try again."))
                }
                memory(c).edit().remove("version").commit()
                if (!download(c, release, progress).renameTo(kept(c))) throw IOException(tr("The download was damaged. Try again."))
                memory(c).edit().putString("version", release.version).putString("notes", release.notes).commit()
            }
            kept(c)
        }
    }

    private fun download(c: Context, release: Release, progress: (Float) -> Unit): File {
        val file = File(c.cacheDir, "update.part")
        Net.download(release.url, file) { progress(if (release.bytes > 0) it.toFloat() / release.bytes else 0f) }
        if (release.sha256.isNotEmpty()) {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
            }
            if (digest.digest().joinToString("") { "%02x".format(it) } != release.sha256) {
                file.delete()
                throw IOException(tr("The download was damaged. Try again."))
            }
        }
        return file
    }

    /** Hands the file to Android, which asks the person first. Returns what went wrong, or null if they said no. On success the app restarts. */
    suspend fun install(app: MainActivity, apk: File): String? {
        val done = CompletableDeferred<String?>()
        val action = "${app.packageName}.INSTALLED"
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)?.let(app::startActivity)
                    PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> done.complete(null)
                    else -> done.complete(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: tr("Android refused the update"))
                }
            }
        }
        ContextCompat.registerReceiver(app, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        try {
            withContext(Dispatchers.IO) {
                val installer = app.packageManager.packageInstaller
                val id = installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(app.packageName) })
                try { installer.openSession(id).use { session ->
                    session.openWrite("app", 0, apk.length()).use { out ->
                        apk.inputStream().use { it.copyTo(out) }
                        session.fsync(out)
                    }
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                    session.commit(PendingIntent.getBroadcast(app, id, Intent(action).setPackage(app.packageName), flags).intentSender)
                } } catch (e: IOException) {
                    installer.abandonSession(id) // Or the half-copied file stays on the device.
                    throw e
                }
            }
            return done.await()
        } finally {
            app.unregisterReceiver(receiver)
        }
    }
}
