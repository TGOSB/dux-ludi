package app.duxludi

import android.webkit.CookieManager
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** One web page as the in-app browser saw it. */
data class Capture(
    val url: String, val title: String, val kind: String, val body: String, val images: List<String>, val parts: List<String>,
) {
    companion object {
        fun parse(json: String): Capture {
            val o = JSONObject(json)
            fun list(k: String) = o.getJSONArray(k).let { a -> List(a.length()) { a.getString(it) } }
            return Capture(o.getString("url"), o.getString("title"), o.getString("kind"), o.getString("body"), list("images"), list("parts"))
        }
    }
}

/** Works out which web addresses belong to the same guide. */
object GuideAddress {
    private val PATTERNS = listOf(
        Regex("""^https?://gamefaqs\.gamespot\.com/[^/]+/[^/]+/faqs/\d+"""),
        Regex("""^https?://(www\.)?strategywiki\.org/wiki/[^/?#]+"""),
        Regex("""^https?://(www\.)?neoseeker\.com/[^/]+/faqs/[^/?#]+"""),
        // These guides are a page per chapter in the same folder.
        Regex("""^https?://(www\.)?neoseeker\.com/[^/]+/(guides|walkthrough)(?=[/?#]|$)"""),
        Regex("""^https?://(www\.)?zeldadungeon\.net/[^/?#]*(walkthrough|guide)[^/?#]*"""),
    )
    private val NOT_CONTENT = Regex("""[?&](action|oldid|diff|redlink|print)=|/(Special|Talk|File|User|Category|Template)(%3A|:)|\.(png|jpe?g|gif|webp|pdf|zip)$""", RegexOption.IGNORE_CASE)

    /** The part of the address every page of the guide shares. For unknown sites, only ?page=2 style links count. */
    fun base(url: String): String =
        PATTERNS.firstNotNullOfOrNull { it.find(url)?.value } ?: url.substringBefore('#').substringBefore('?').trimEnd('/')

    /** Whether [url] is a page of a guide, not a list of guides or a site's front page. */
    fun isGuide(url: String) = isKnown(url) && !NOT_CONTENT.containsMatchIn(url) && !Regex("""/wiki/(Main_Page|[A-Za-z_]+:)""").containsMatchIn(url)

    fun isKnown(url: String) = PATTERNS.any { it.containsMatchIn(url) }

    /** The guide's pages in reading order, starting with [current]. */
    fun parts(current: String, links: List<String>): List<String> {
        val base = base(current)
        val start = clean(current)
        val found = links.map(::clean).filter { link ->
            val rest = link.removePrefix(base)
            rest.length < link.length && (rest.isEmpty() || rest[0] == '/' && isKnown(current) || rest[0] == '?') && !NOT_CONTENT.containsMatchIn(link)
        }
        // "?page=0" and the bare address are usually the same first page.
        val pages = (found + start).distinctBy { it.removeSuffix("?page=0").trimEnd('/') }
        return if (found.any { same(it, start) }) pages else listOf(start) + pages.filterNot { same(it, start) }
    }

    fun clean(url: String) = url.substringBefore('#')
    private fun same(a: String, b: String) = a.removeSuffix("?page=0").trimEnd('/') == b.removeSuffix("?page=0").trimEnd('/')
}

object Saver {
    /** Builds a guide from the captured pages and downloads its pictures. Runs off the main thread. Returns it with the number of pictures missed. */
    fun save(pages: List<Capture>, gameId: String, agent: String, id: String = Library.newId()): Pair<Guide, Int> {
        val first = pages.first()
        val dir = Library.guideDir(id)
        try {
            if (pages.all { it.kind == "text" }) {
                File(dir, "guide.txt").writeText(pages.joinToString("\n\n") { it.body })
                return Guide(id, gameId, first.title, Kind.TEXT, "guide.txt", first.url) to 0
            }
            val (html, images) = combine(pages)
            val missed = fetchImages(images, dir, agent)
            File(dir, "index.html").writeText(html)
            return Guide(id, gameId, first.title, Kind.HTML, "index.html", first.url) to missed
        } catch (e: IOException) {
            dir.deleteRecursively()
            throw e
        }
    }

    /** Adds one more page to the end of a saved guide. Runs off the main thread. Returns the number of pictures missed. */
    fun append(guide: Guide, page: Capture, agent: String): Int {
        val file = Library.guideFile(guide)
        if (guide.kind == Kind.TEXT) {
            if (page.kind != "text") throw IOException(tr("this page isn't plain text like the rest of the guide"))
            file.appendText("\n\n" + page.body)
            return 0
        }
        val old = file.readText()
        val number = Regex("id=\"dux-page-\\d+\"").findAll(old).count()
        val (html, images) = combine(listOf(page), number, "p$number-")
        val missed = fetchImages(images, file.parentFile!!, agent)
        file.writeText(old.substringBeforeLast("</body></html>") + html.substringAfter("<body>"))
        return missed
    }

    /** Joins pages into one document whose links between pages still work. Returns it with each picture's file name and address. */
    fun combine(pages: List<Capture>, firstPage: Int = 0, prefix: String = ""): Pair<String, List<Pair<String, Pair<String, String>>>> {
        val images = mutableListOf<Pair<String, Pair<String, String>>>()
        val names = mutableMapOf<String, String>()
        val numbers = pages.withIndex().associate { (i, p) -> GuideAddress.clean(p.url) to i + firstPage }
        val html = StringBuilder("<!doctype html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width\"></head><body>")
        pages.forEachIndexed { n, page ->
            var body = if (page.kind == "text") "<pre>${Spreadsheet.escape(page.body)}</pre>" else page.body
            body = Regex("dux-img:(\\d+)").replace(body) { m ->
                val address = page.images[m.groupValues[1].toInt()]
                names.getOrPut(address) {
                    "${prefix}img${names.size}${if (address.substringBefore('?').endsWith(".svg", true)) ".svg" else ".img"}".also { images += it to (address to page.url) }
                }
            }
            body = Regex("href=\"([^\"#]*)(#[^\"]*)?\"").replace(body) { m ->
                val target = numbers[m.groupValues[1].replace("&amp;", "&")]
                when {
                    target == null -> m.value
                    m.groupValues[2].length > 1 -> "href=\"${m.groupValues[2]}\""
                    else -> "href=\"#dux-page-$target\""
                }
            }
            val heading = if ((pages.size > 1 || firstPage > 0) && !Regex("<h[12][ >]").containsMatchIn(body)) "<h1>${Spreadsheet.escape(page.title)}</h1>" else ""
            html.append("<section id=\"dux-page-${n + firstPage}\">").append(heading).append(body).append("</section>")
        }
        return html.append("</body></html>").toString() to images
    }

    private fun fetchImages(images: List<Pair<String, Pair<String, String>>>, dir: File, agent: String): Int {
        val pool = Executors.newFixedThreadPool(3)
        try {
            return pool.invokeAll(images.map { (name, from) ->
                Callable {
                    try {
                        download(from.first, File(dir, name), agent, from.second)
                        0
                    } catch (e: IOException) {
                        File(dir, name).delete()
                        1
                    }
                }
            }).sumOf { it.get() }
        } finally {
            pool.shutdown()
        }
    }

    /** Fetches a file with the browser's own cookies. Returns its type. */
    fun download(address: String, to: File, agent: String, referer: String?): String? {
        if (!address.startsWith("http")) throw IOException(tr("Unsupported address"))
        val c = URL(address).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", agent)
            CookieManager.getInstance().getCookie(address)?.let { c.setRequestProperty("Cookie", it) }
            referer?.let { c.setRequestProperty("Referer", it) }
            if (c.responseCode !in 200..299) throw IOException(tr("The site answered with error {0}", c.responseCode))
            c.inputStream.use { i -> to.outputStream().use { i.copyTo(it) } }
            return c.contentType?.substringBefore(';')
        } finally {
            c.disconnect()
        }
    }

    /** Runs in the page. True while the site is checking that a person is there. Only the person can answer that. */
    const val CHECKING = """(() => /^(just a moment|attention required|un instant)/i.test(document.title) ||
      !!document.querySelector('#challenge-form,#challenge-running,#challenge-stage,#challenge-error-text,#cf-challenge-running'))()"""

    /** Runs in the page. Finds the guide itself, drops everything around it, and reports what it found as JSON. */
    val CAPTURE = """
(() => {
  const url = location.href;
  const title = (document.title || url).replace(/\s*[-|–]\s*(GameFAQs|IGN|Neoseeker|StrategyWiki.*|Zelda Dungeon.*)\s*$/i, '').trim();
  const out = (kind, body, images) => JSON.stringify({url, title, kind, body, images: images || [],
    parts: [...document.querySelectorAll('a[href]')].map(a => a.href).filter(h => h.startsWith('http')).slice(0, 4000)});
  if (/^(image|application\/pdf)/.test(document.contentType)) return out('file', '');
  const pick = ['#faqtext', '#faqwrap', '.ffaq', '#mw-content-text .mw-parser-output', '#mw-content-text', '.wiki-page-content', '#wiki-content',
    '#guide-content', '.guide_content', '.entry-content', 'article', 'main', '#content', 'body'];
  const root = pick.map(s => document.querySelector(s)).find(e => e && e.innerText.trim().length > 200) || document.body;
  const pres = [...root.querySelectorAll('pre')].filter(p => !p.parentElement.closest('pre'));
  const preLength = pres.reduce((n, p) => n + p.textContent.length, 0);
  if (preLength > root.innerText.length * 0.7) return out('text', pres.map(p => p.textContent).join('\n'));
  const copy = root.cloneNode(true);
  copy.querySelectorAll('script,style,noscript,iframe,ins,form,button,input,select,textarea,svg,video,audio,object,embed,link,meta,template,' +
    'nav.pagination,.mw-editsection,[id*="google_ads"],[class*="advert"],[class*="ad-slot"],[class*="ad-wrap"],[aria-label="Advertisement"]').forEach(e => e.remove());
  const images = [];
  copy.querySelectorAll('img').forEach(i => {
    const src = i.getAttribute('data-src') || i.getAttribute('data-lazy-src') || i.getAttribute('src') || '';
    const alt = i.getAttribute('alt') || '';
    [...i.attributes].forEach(a => i.removeAttribute(a.name));
    i.setAttribute('alt', alt);
    if (/^data:image\//.test(src)) { i.setAttribute('src', src); return; }
    try { images.push(new URL(src, url).href); i.setAttribute('src', 'dux-img:' + (images.length - 1)); } catch (e) { i.remove(); }
  });
  copy.querySelectorAll('source').forEach(e => e.remove());
  copy.querySelectorAll('*').forEach(e => [...e.attributes].forEach(a => {
    if (a.name === 'href') { try { const h = new URL(a.value, url); if (/^https?:$/.test(h.protocol)) e.setAttribute('href', a.value.startsWith('#') ? a.value : h.href); else e.removeAttribute('href'); } catch (x) { e.removeAttribute('href'); } }
    else if (!['id', 'name', 'src', 'alt', 'colspan', 'rowspan', 'start'].includes(a.name)) e.removeAttribute(a.name);
  }));
  return out('html', copy.innerHTML, images);
})()
""".trim()
}
