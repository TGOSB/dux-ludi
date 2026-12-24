package app.duxludi

import android.annotation.SuppressLint
import android.graphics.Color
import android.view.GestureDetector
import android.view.MotionEvent
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import kotlin.math.roundToInt

private const val HOST = "guide.invalid"

/** Shows a saved web page. Nothing in it can run scripts, reach the internet or read other files. */
@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
fun HtmlReader(guide: Guide, state: ReaderState, app: MainActivity, onTap: () -> Unit) {
    val context = LocalContext.current
    var ready by remember(guide.id) { mutableStateOf(false) }
    var gone by remember(guide.id) { mutableStateOf(false) }
    val look = Look.of(Library.settings.theme)
    val css = pageStyle(look, guide.textSize ?: Library.settings.textSize, guide.font ?: Library.settings.font)

    /** The match the web view stands on. */
    val shownMatch = remember(guide.id) { intArrayOf(0) }

    val web = remember(guide.id) {
        val folder = Library.guideDir(guide.id)
        WebView(context).apply {
            setBackgroundColor(Color.TRANSPARENT)
            settings.apply {
                javaScriptEnabled = true // For our own calls. The page's scripts are refused by the policy below.
                allowFileAccess = false
                allowContentAccess = false
                builtInZoomControls = true
                displayZoomControls = false
                cacheMode = WebSettings.LOAD_NO_CACHE
            }
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) = serve(folder, request)

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    // Another page of this site would come up empty, with no way back.
                    if (request.url.host == HOST && request.url.path == "/" + guide.file) return false
                    app.say(tr("That link goes to the web and isn't saved in this guide"))
                    return true
                }

                override fun onPageFinished(view: WebView, url: String) { ready = true }

                // Without this, a crash or an out-of-memory kill in the web view takes the whole app down.
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    ready = false
                    gone = true
                    state.error = tr("This page stopped responding. Go back and open the guide again.")
                    return true
                }
            }
            val taps = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                    when (hitTestResult.type) {
                        WebView.HitTestResult.SRC_ANCHOR_TYPE, WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> state.remember()
                        WebView.HitTestResult.IMAGE_TYPE -> hitTestResult.extra?.substringAfter("https://$HOST/", "")?.takeIf { it.isNotEmpty() }
                            ?.let { state.picture = File(folder, it.substringBefore('?')) } ?: onTap()
                        else -> onTap()
                    }
                    return false
                }
            })
            setOnTouchListener { _, event -> taps.onTouchEvent(event); false }
            setFindListener { active, count, done ->
                if (done) { state.matches = count; state.match = active; shownMatch[0] = active }
            }
            loadUrl("https://$HOST/${guide.file}")
        }
    }

    // The scale changes with a pinch, and a page that is zoomed in scrolls further.
    @Suppress("DEPRECATION")
    fun range() = (web.contentHeight * web.scale - web.height).coerceAtLeast(1f)

    LaunchedEffect(ready, css) {
        if (!ready) return@LaunchedEffect
        val place = state.position
        web.evaluateJavascript(
            """(() => { let s = document.getElementById('dux-style');
                if (!s) { s = document.createElement('style'); s.id = 'dux-style'; document.head.appendChild(s); }
                s.textContent = ${JSONObject.quote(css)};
                if (!document.querySelector('meta[name=viewport]')) {
                    const m = document.createElement('meta'); m.name = 'viewport'; m.content = 'width=device-width'; document.head.appendChild(m); }
                const range = document.documentElement.scrollHeight - innerHeight;
                scrollTo(0, $place * range);
                return JSON.stringify([...document.querySelectorAll('h1,h2,h3,h4')].filter(h => h.textContent.trim()).slice(0, 800).map(h => ({
                    t: h.textContent.trim().replace(/\s+/g, ' ').slice(0, 90), l: +h.tagName[1],
                    p: range > 0 ? Math.min(1, (h.getBoundingClientRect().top + scrollY) / range) : 0 }))); })()""",
        ) { result ->
            val found = JSONArray(Saver.answer(result) ?: "[]")
            val all = List(found.length()) { found.getJSONObject(it) }
            val top = all.minOfOrNull { it.getInt("l") } ?: 1
            state.contents = all.map { Entry(it.getString("t"), it.getInt("l") - top, it.getDouble("p").toFloat()) }
        }
        state.passages = { Ask.split(readParts(web)) }
        state.scroll = { part -> web.evaluateJavascript("scrollBy({top: innerHeight * $part, behavior: 'smooth'})", null) }
        state.drift = { part -> web.scrollBy(0, (part * web.height).roundToInt().let { if (it == 0) (if (part > 0) 1 else -1) else it }.coerceIn(-web.scrollY, (range() - web.scrollY).toInt().coerceAtLeast(0))) }
        state.goTo = { to -> web.evaluateJavascript("scrollTo(0, $to * (document.documentElement.scrollHeight - innerHeight) + 1)", null) }
        state.search = { q ->
            state.matches = 0
            if (q.isEmpty()) web.clearMatches() else web.findAllAsync(q)
        }
        state.showMatch = { wanted ->
            // The web view only steps one at a time, and wraps at both ends.
            web.findNext(wanted == (shownMatch[0] + 1) % state.matches.coerceAtLeast(1))
        }
        web.setOnScrollChangeListener { _, _, y, _, _ ->
            state.position = (y / range()).coerceIn(0f, 1f)
            state.progress = state.position
        }
    }
    var sample by remember(guide.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(ready, guide.translateTo) { if (ready && guide.translateTo != null) sample = readParts(web).joinToString(" ") { it.text }.take(4000) }
    val interpreter = rememberInterpreter(guide, state, sample)
    LaunchedEffect(interpreter) {
        if (interpreter == null) return@LaunchedEffect
        try {
            val texts = JSONArray(web.run(PAGE_TEXTS) ?: "[]")
            val first = web.run(PAGE_FIRST_VISIBLE)?.toIntOrNull() ?: 0
            // From the spot being read to the end, then the part above it.
            val finished = kotlinx.coroutines.CompletableDeferred<Unit>()
            var done = 0
            state.saveCopy = {
                while (!finished.isCompleted) {
                    state.notice = tr("Translating, {0}%", done * 100 / texts.length().coerceAtLeast(1))
                    kotlinx.coroutines.delay(500)
                }
                val page = web.run(PAGE_WHOLE).orEmpty()
                if (page.isEmpty()) throw java.io.IOException(tr("This page could not be read"))
                Library.addCopy(guide, Lang.nameOf(interpreter.to), guide.file) { it.writeText(page) }
            }
            for (group in ((first until texts.length()) + (0 until first)).chunked(12)) {
                val put = JSONArray(group.map { JSONArray().put(it).put(interpreter.translate(texts.getString(it))) })
                web.run("duxPut($put)")
                done += group.size
            }
            finished.complete(Unit)
            kotlinx.coroutines.awaitCancellation()
        } finally {
            state.saveCopy = null
            if (!gone) web.evaluateJavascript("window.duxNodes && duxNodes.forEach(x => { x.n.textContent = x.o })", null)
        }
    }
    if (!gone) AndroidView({ web }, Modifier.fillMaxSize(), onRelease = { it.destroy() })
}

/** Finds the page's pieces of text, keeps them at hand for [duxPut], and returns them. */
const val PAGE_TEXTS = """(() => {
    const walk = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, n =>
        /\p{L}{2}/u.test(n.textContent) && !n.parentElement.closest('pre, code, script, style') ? 1 : 2);
    window.duxNodes = [];
    while (walk.nextNode()) duxNodes.push({ n: walk.currentNode, o: walk.currentNode.textContent });
    window.duxPut = all => all.forEach(([i, t]) => {
        const x = duxNodes[i]; x.n.textContent = x.o.match(/^\s*/)[0] + t.trim() + x.o.match(/\s*${'$'}/)[0]; });
    return JSON.stringify(duxNodes.map(x => x.o.trim().replace(/\s+/g, ' '))); })()"""

/** The page as it stands, without the style this app adds. */
const val PAGE_WHOLE = """(() => {
    const page = document.documentElement.cloneNode(true);
    page.querySelector('#dux-style')?.remove();
    return '<!doctype html>' + page.outerHTML; })()"""

const val PAGE_FIRST_VISIBLE = """String(Math.max(0, duxNodes.findIndex(x => x.n.parentElement.getBoundingClientRect().bottom > 0)))"""

/** The page's text by section: heading, text, and 0..1 position. */
const val PAGE_PARTS = """(() => {
    const range = Math.max(1, document.documentElement.scrollHeight - innerHeight), parts = [];
    let now = { t: 'Start', x: '', p: 0 }; parts.push(now);
    const walk = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, n => n.parentElement.closest('script, style') ? 2 : 1);
    let heading = null;
    while (walk.nextNode()) {
        const n = walk.currentNode, h = n.parentElement.closest('h1,h2,h3,h4');
        if (h) { if (h !== heading) { heading = h;
            now = { t: h.textContent.trim().replace(/\s+/g, ' ').slice(0, 90), x: '', p: Math.min(1, (h.getBoundingClientRect().top + scrollY) / range) }; parts.push(now); } }
        else now.x += n.textContent.replace(/[ \t]+/g, ' ') + ' ';
    }
    return JSON.stringify(parts.filter(p => p.x.trim())); })()"""

private suspend fun WebView.run(script: String): String? = kotlinx.coroutines.suspendCancellableCoroutine { c ->
    evaluateJavascript(script) { r -> if (c.isActive) c.resumeWith(Result.success(JSONArray("[$r]").let { if (it.isNull(0)) null else it.optString(0) })) }
}

private suspend fun readParts(web: WebView): List<Passage> = JSONArray(web.run(PAGE_PARTS) ?: "[]").let { a ->
    List(a.length()) { a.getJSONObject(it) }.map { Passage(it.getString("t"), it.getString("x").trim(), it.getDouble("p").toFloat()) }
}

private fun serve(folder: File, request: WebResourceRequest): WebResourceResponse {
    val name = request.url.path.orEmpty().trimStart('/')
    val file = File(folder, name)
    val allowed = request.url.host == HOST && file.isFile && file.canonicalPath.startsWith(folder.canonicalPath + File.separator)
    if (!allowed) return WebResourceResponse("text/plain", "utf-8", 404, "Not saved", emptyMap(), ByteArrayInputStream(ByteArray(0)))
    val type = when (file.extension.lowercase()) {
        "html" -> "text/html"
        "svg" -> "image/svg+xml"
        else -> "image/*"
    }
    val headers = mapOf("Content-Security-Policy" to "default-src 'none'; img-src 'self' data:; style-src 'unsafe-inline'; font-src data:")
    return WebResourceResponse(type, if (type == "text/html") "utf-8" else null, 200, "OK", headers, file.inputStream())
}

private fun pageStyle(look: Look, size: Int, font: String): String {
    fun hex(c: androidx.compose.ui.graphics.Color) =
        "rgba(%d,%d,%d,%.2f)".format(java.util.Locale.ROOT, (c.red * 255).toInt(), (c.green * 255).toInt(), (c.blue * 255).toInt(), c.alpha)
    val family = mapOf("Serif" to "serif", "Sans" to "sans-serif", "Mono" to "monospace")[font] ?: "serif"
    val justify = if (Library.settings.justify) "p, li { text-align: justify; }" else ""
    return """
        html, body { background: ${hex(look.bg)} !important; margin: 0; }
        body { padding: 12px 14px 40px !important; font-size: ${size}px !important; line-height: 1.5; overflow-wrap: break-word; }
        body, body * { color: ${hex(look.ink)} !important; background-color: transparent !important; font-family: $family !important; max-width: 100%; }
        h1, h1 *, h2, h2 *, h3, h3 *, h4, h4 *, a, a * { color: ${hex(look.rubric)} !important; }
        h1 { font-size: 1.45em; } h2 { font-size: 1.3em; } h3 { font-size: 1.15em; } h4 { font-size: 1em; } h1, h2, h3, h4 { line-height: 1.25; }
        pre, code, pre * { font-family: monospace !important; } pre { overflow-x: auto; }
        img { height: auto; }
        table { display: block; overflow-x: auto; border-collapse: collapse; margin: 1em 0; }
        td, th { border: 1px solid ${hex(look.ink.copy(alpha = 0.25f))}; padding: 4px 8px; text-align: left; max-width: none; }
        $justify
    """.trimIndent()
}
