package app.duxludi

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException

private val AD_HOSTS = listOf(
    "doubleclick.net", "googlesyndication.com", "googletagservices.com", "google-analytics.com", "amazon-adsystem.com", "adnxs.com",
    "taboola.com", "outbrain.com", "criteo.com", "criteo.net", "pubmatic.com", "rubiconproject.com", "openx.net", "scorecardresearch.com",
    "moatads.com", "casalemedia.com", "adsrvr.org", "smartadserver.com", "teads.tv", "sharethrough.com", "33across.com", "indexww.com",
)

/** Browses guide sites and saves what is on the page into the game's library. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebScreen(app: MainActivity, gameId: String, link: String? = null, preferred: Boolean = false) {
    val game = Library.game(gameId) ?: return
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf("") }
    var started by remember { mutableStateOf(false) }
    var loading by remember { mutableIntStateOf(100) }
    var parts by remember { mutableStateOf<List<String>>(emptyList()) }
    var saving by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    /** The guide saved last on this visit. More pages can be added to it. */
    var latest by remember { mutableStateOf<String?>(null) }
    val memory = remember { app.getSharedPreferences("web", android.content.Context.MODE_PRIVATE) }
    /** Set when a page opens that should be saved without a tap. */
    var wanted by remember { mutableStateOf<String?>(null) }
    /** True while the site asks the person to show that they're human. */
    var checking by remember { mutableStateOf(false) }

    val web = remember {
        WebView(app).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    val host = request.url.host ?: return null
                    val ad = AD_HOSTS.any { host == it || host.endsWith(".$it") }
                    return if (ad) WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0))) else null
                }

                // Stay on web pages. Links that open other apps are ignored.
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                    request.url.scheme != "https" && request.url.scheme != "http"

                // Without this, a crash or an out-of-memory kill in the web view takes the whole app down.
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    job?.cancel()
                    app.say(tr("The web page stopped responding"))
                    app.back()
                    return true
                }

                override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                    address = url
                    if (url.startsWith("http")) memory.edit().putString(gameId, url).apply()
                }

                override fun onPageFinished(view: WebView, url: String) {
                    view.evaluateJavascript(Saver.LINKS) { r ->
                        val links = JSONArray(Saver.answer(r) ?: "[]")
                        parts = GuideAddress.parts(url, List(links.length()) { links.getString(it) })
                        if (job == null && Sources.savesItself(Library.settings, url)) view.evaluateJavascript(Saver.STATE) { s ->
                            // A missing page, a refusal or "You're offline" isn't a guide, and neither is a check.
                            val state = Saver.answer(s)?.let(::JSONObject)
                            if (state != null && !state.getBoolean("checking") && !state.getBoolean("failed")) wanted = url
                        }
                    }
                }
            }
            webChromeClient = object : android.webkit.WebChromeClient() {
                override fun onProgressChanged(view: WebView, progress: Int) { loading = progress }
            }
            setDownloadListener { url, agent, disposition, type, _ ->
                val name = android.webkit.URLUtil.guessFileName(url, disposition, type)
                scope.launch { saveFile(app, url, name, agent, gameId) { saving = it } }
            }
        }
    }
    DisposableEffect(Unit) { onDispose { web.destroy() } }

    fun open(url: String) { started = true; address = url; web.loadUrl(url) }

    LaunchedEffect(link) { (link ?: if (preferred) Sources.address(Library.settings, game.name) else null)?.let(::open) }

    suspend fun capture(): Capture {
        val result = CompletableDeferred<String>()
        web.evaluateJavascript(Saver.CAPTURE) { result.complete(it) }
        return Capture.parse(Saver.answer(result.await()) ?: "")
    }

    suspend fun state(): JSONObject? {
        val result = CompletableDeferred<String>()
        web.evaluateJavascript(Saver.STATE) { result.complete(it) }
        return Saver.answer(result.await())?.let(::JSONObject)
    }

    /**
     * Waits until the page is there, and as long as the site checks for a person. The page stays free to tap during a check.
     * While [leaving] is still the address, the new page hasn't come yet. Returns what went wrong, or null.
     */
    suspend fun settle(number: Int, leaving: String? = null): String? {
        val status = saving
        var waited = 0
        var readable = 0
        while (waited < 45_000) {
            val now = state()
            val here = now?.optString("url").orEmpty()
            if (now?.optBoolean("checking") == true) {
                checking = true
                saving = tr("Pass the check on this page to go on")
                waited = 0 // People take their time.
                readable = 0
                delay(1000)
                continue
            }
            if (checking) {
                checking = false
                saving = status
                delay(1500) // The real page is loading.
                continue
            }
            if (now != null && here != "about:blank" && (leaving == null || !GuideAddress.same(here, leaving))) {
                // Adverts can keep a page "loading" for minutes, so a page that has been readable for a while will do.
                if (now.optString("loaded") == "complete") readable += 2_500 else if (now.optString("loaded") == "interactive") readable += 500
                if (readable >= 5_000) return if (now.optBoolean("failed")) tr("Page {0} was empty or blocked by the site.", number) else null
            }
            delay(300)
            waited += 300
        }
        return tr("Page {0} took too long to load.", number)
    }

    fun save(all: List<String>, byItself: Boolean = false) {
        job = scope.launch {
            val agent = web.settings.userAgentString
            val pages = mutableListOf<Capture>()
            var stopped: String? = null
            try {
                for ((n, url) in all.withIndex()) {
                    if (all.size > 1) {
                        saving = tr("Reading page {0} of {1}", n + 1, all.size)
                        val before = web.url ?: ""
                        if (!GuideAddress.same(before, url)) {
                            if (n > 0) delay(1200) // Go easy on the site.
                            web.loadUrl(url)
                            stopped = settle(n + 1, leaving = before)
                        } else stopped = settle(n + 1)
                    } else {
                        saving = tr("Saving")
                        stopped = settle(1)
                    }
                    if (stopped != null) break
                    val page = capture()
                    // Some links lead back to a page that is saved already.
                    if (pages.any { GuideAddress.same(it.url, page.url) }) continue
                    if (page.kind == "file") {
                        saveFile(app, page.url, Uri.parse(page.url).lastPathSegment ?: "file", agent, gameId) { saving = it }
                        return@launch
                    }
                    if (page.body.length < 40) { stopped = tr("Page {0} was empty or blocked by the site.", n + 1); break }
                    pages += page
                }
                if (pages.isEmpty()) { app.say(stopped ?: tr("There was nothing to save on this page")); return@launch }
                saving = tr("Downloading pictures")
                val id = Library.newId()
                val (guide, missed) = try {
                    runInterruptible(Dispatchers.IO) { Saver.save(pages, gameId, agent, id) }
                } catch (e: CancellationException) {
                    Library.guideDir(id).deleteRecursively()
                    throw e
                }
                Library.add(guide)
                latest = guide.id
                val done = byItself && stopped == null
                app.say(listOfNotNull(
                    if (stopped == null) tr("Saved \"{0}\"", guide.title) else tr("{0} Saved the first {1} pages.", stopped, pages.size),
                    if (missed > 0) tr("{0} pictures could not be downloaded.", missed) else null,
                ).joinToString(" "))
                if (done) app.goToGuide(guide.id)
            } catch (e: IOException) {
                app.say(tr("The guide could not be saved: {0}", e.message))
            } catch (e: org.json.JSONException) {
                app.say(tr("This page could not be read"))
            } finally {
                saving = null
                checking = false
                job = null
            }
        }
    }

    LaunchedEffect(wanted) {
        val url = wanted ?: return@LaunchedEffect
        val base = GuideAddress.base(url)
        // Leave alone what is saved already, and what the person stopped a moment ago.
        if (job == null && Library.guidesOf(gameId).none { it.kind != Kind.LINK && GuideAddress.base(it.source.orEmpty()) == base }) save(parts.ifEmpty { listOf(GuideAddress.clean(url)) }.take(200), byItself = true)
    }

    fun addPage(to: Guide) {
        job = scope.launch {
            saving = tr("Adding this page")
            try {
                settle(1)?.let { app.say(it); return@launch }
                val page = capture()
                if (page.kind == "file" || page.body.length < 40) { app.say(tr("There was nothing to save on this page")); return@launch }
                val agent = web.settings.userAgentString
                val missed = withContext(Dispatchers.IO) { Saver.append(to, page, agent) }
                app.say(tr("Added to \"{0}\".", to.title) + if (missed > 0) " " + tr("{0} pictures could not be downloaded.", missed) else "")
            } catch (e: IOException) {
                app.say(tr("The page could not be added: {0}", e.message))
            } catch (e: org.json.JSONException) {
                app.say(tr("This page could not be read"))
            } finally {
                saving = null
                checking = false
                job = null
            }
        }
    }

    BackHandler {
        when {
            job != null -> job?.cancel()
            started && web.canGoBack() -> web.goBack()
            started && link == null -> { started = false; parts = emptyList() }
            else -> app.back()
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Tool(Icons.Back, tr("Back")) { app.onBackPressedDispatcher.onBackPressed() }
            var typed by remember(address) { mutableStateOf(address) }
            OutlinedTextField(
                typed, { typed = it }, Modifier.weight(1f).padding(vertical = 2.dp), singleLine = true, placeholder = { Text(tr("Address or search")) },
                textStyle = MaterialTheme.typography.bodyMedium,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = {
                    val t = typed.trim()
                    if (t.isNotEmpty()) open(when {
                        t.startsWith("http://") || t.startsWith("https://") -> t
                        '.' in t && ' ' !in t -> "https://$t"
                        else -> "https://duckduckgo.com/?q=${Uri.encode(t)}"
                    })
                }),
            )
            Tool(Icons.Close, tr("Leave the web")) { job?.cancel(); app.back() }
        }
        if (loading < 100 && started) Box(Modifier.fillMaxWidth(loading / 100f).background(MaterialTheme.colorScheme.primary).padding(top = 2.dp))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (started) {
                AndroidView({ web }, Modifier.fillMaxSize())
                // Block taps while pages load by themselves.
                if (saving != null && !checking) Box(Modifier.fillMaxSize().clickable(enabled = true, indication = null, interactionSource = null) {})
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    memory.getString(gameId, null)?.let { last ->
                        item {
                            Column(Modifier.fillMaxWidth().clickable { open(last) }.padding(20.dp, 11.dp)) {
                                Text(tr("Where you left off"), fontSize = 17.sp, color = MaterialTheme.colorScheme.primary)
                                Text(last.substringAfter("://").removePrefix("www."), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    items(Sources.SITES) { site ->
                        Column(Modifier.fillMaxWidth().clickable { open(site.search(Uri.encode(game.name))) }.padding(20.dp, 11.dp)) {
                            Text(tr(site.name), fontSize = 17.sp)
                            Text(tr(site.about), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
        if (started) Row(
            Modifier.fillMaxWidth().raised().padding(12.dp, 2.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(saving ?: tr("Save to {0}", game.name), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (saving != null) {
                TextButton({ job?.cancel() }) { Text(tr("Stop")) }
            } else {
                Tool(Icons.Link, tr("Save as a link")) {
                    Library.addLink(gameId, web.title?.ifBlank { null } ?: address, web.url ?: address)
                    app.say(tr("Link saved to {0}", game.name))
                }
                latest?.let(Library::guide)?.let { g -> if (web.url != g.source) TextButton({ addPage(g) }) { Text(tr("Add to last")) } }
                if (parts.size > 1) TextButton({ save(parts.take(200)) }) { Text(tr("All {0} pages", parts.size.coerceAtMost(200))) }
                Button({ save(listOf(GuideAddress.clean(web.url ?: address))) }) { Text(tr("This page")) }
            }
        }
    }
}

private suspend fun saveFile(app: MainActivity, url: String, name: String, agent: String, gameId: String, status: (String?) -> Unit) {
    status(tr("Downloading {0}", name))
    val id = Library.newId()
    try {
        val guide = withContext(Dispatchers.IO) {
            val raw = File(Library.guideDir(id), "import")
            val type = Saver.download(url, raw, agent, null)
            Importer.fromFile(raw, Uri.decode(name), type, id, gameId, url) { ensureActive() }
        }
        Library.add(guide)
        app.say(tr("Saved \"{0}\"", guide.title))
    } catch (e: CancellationException) {
        Library.guideDir(id).deleteRecursively()
        throw e
    } catch (e: IOException) {
        withContext(Dispatchers.IO) { Library.guideDir(id).deleteRecursively() }
        app.say(tr("{0} could not be downloaded: {1}", name, e.reason))
    } finally {
        status(null)
    }
}
