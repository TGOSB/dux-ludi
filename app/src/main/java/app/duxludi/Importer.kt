package app.duxludi

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Xml
import me.zhanghai.android.libarchive.ArchiveException
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.File
import java.io.IOException
import java.util.zip.ZipException
import java.util.zip.ZipFile

/** The file arrived but can't be opened, so trying again won't help. */
class Unreadable(message: String, cause: Throwable? = null) : IOException(message, cause)

class NoRoom : IOException(tr("There is no room left on this device"))

/** Whether the device is full. Android only says so inside its own message. */
val IOException.isFull get() = this is NoRoom || "ENOSPC" in message.orEmpty()

/** What to tell the person, or null if nothing is known. */
val IOException.reason get() = if (isFull) tr("There is no room left on this device") else message

/** Copies files into the library and works out what kind of guide they are. */
object Importer {
    /** Runs off the main thread. The caller adds the returned guide to the library. */
    fun fromUri(context: Context, uri: Uri, gameId: String): Guide {
        val name = try { displayName(context, uri) } catch (e: RuntimeException) { "Guide" }
        val id = Library.newId()
        val dir = Library.guideDir(id)
        val raw = File(dir, "import")
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException(tr("Could not open {0}", name))
            input.use { i -> raw.outputStream().use { i.copyTo(it) } }
            return fromFile(raw, name, context.contentResolver.getType(uri), id, gameId)
        } catch (e: Exception) {
            dir.deleteRecursively()
            // Other apps' files fail in many ways, and none of them should close this one.
            throw if (e is IOException || e is SecurityException) e else IOException(tr("Could not open {0}", name), e)
        } catch (e: OutOfMemoryError) {
            dir.deleteRecursively()
            throw IOException(tr("Could not open {0}", name), e)
        }
    }

    /** [raw] must already be inside the guide's folder. It is renamed to its final name. Converting a comic can take a while: [alive] is called all along, and throws to stop. */
    fun fromFile(raw: File, name: String, mime: String?, id: String, gameId: String, source: String? = null, alive: () -> Unit = {}): Guide {
        val head = raw.inputStream().use { s -> ByteArray(512).let { b -> b.copyOf(s.read(b).coerceAtLeast(0)) } }
        val extension = name.substringAfterLast('.', "").lowercase()
        val title = name.substringBeforeLast('.').replace('_', ' ').ifBlank { "Guide" }
        val text = head.toString(Charsets.ISO_8859_1).trimStart().lowercase()
        val isZip = text.startsWith("pk\u0003\u0004")
        val (kind, file) = when {
            text.startsWith("%pdf") -> Kind.PDF to "guide.pdf"
            isZip && (extension == "xlsx" || mime?.contains("spreadsheetml") == true) -> {
                val html = try {
                    ZipFile(raw).use { Spreadsheet.toHtml(it) }
                } catch (e: XmlPullParserException) {
                    throw Unreadable(tr("{0} is damaged", name), e)
                } catch (e: ZipException) {
                    throw Unreadable(tr("{0} is damaged", name), e)
                }
                File(raw.parentFile, "index.html").writeText(html)
                raw.delete()
                return Guide(id, gameId, title, Kind.HTML, "index.html", source)
            }
            isZip -> {
                // Word files and e-books are ZIP files too, but they aren't books of pictures.
                val pictures = try { PicturePages.hasPictures(raw) } catch (e: ZipException) { throw Unreadable(tr("{0} is damaged", name), e) }
                if (extension in setOf("docx", "pptx", "odt", "epub", "apk", "jar") || !pictures) throw Unreadable(tr("{0} is not a kind of file Dux Ludi can read", name))
                Kind.COMIC to "guide.cbz"
            }
            Comics.packed(head) || extension == "cbt" -> { // Old TAR files have no mark.
                val comic = File(raw.parentFile, "repacked")
                val pages = try {
                    Comics.repack(raw, comic, alive)
                } catch (e: ArchiveException) {
                    if ("solid archive support" in e.message.orEmpty()) throw Unreadable(tr("This is an old kind of RAR file that Dux Ludi can't open. Convert it to CBZ first."), e)
                    throw Unreadable(tr("This file could not be opened. It may be damaged or need a password."), e)
                }
                if (pages == 0) throw Unreadable(tr("{0} is not a kind of file Dux Ludi can read", name))
                if (!comic.renameTo(raw)) throw IOException(tr("Could not save {0}", name))
                Kind.COMIC to "guide.cbz"
            }
            isImage(head) -> Kind.IMAGE to "guide.img"
            extension in setOf("html", "htm", "xhtml") || mime == "text/html" ||
                text.startsWith("<!doctype html") || text.startsWith("<html") -> Kind.HTML to "index.html"
            head.any { it == 0.toByte() } && !(head.size > 1 && head[0] in listOf<Byte>(-1, -2)) ->
                throw Unreadable(tr("{0} is not a kind of file Dux Ludi can read", name))
            else -> Kind.TEXT to "guide.txt"
        }
        val target = File(raw.parentFile, file)
        if (kind == Kind.HTML) toUtf8(raw)
        if (!raw.renameTo(target)) throw IOException(tr("Could not save {0}", name))
        return Guide(id, gameId, title, kind, file, source)
    }

    /** The reader takes every page as UTF-8, and old pages often aren't. */
    private fun toUtf8(page: File) {
        val bytes = page.readBytes()
        val text = decodePage(bytes)
        if (!text.toByteArray().contentEquals(bytes)) page.writeText(text)
    }

    fun decodePage(bytes: ByteArray): String {
        val plain = TextGuide.decode(bytes)
        // Text that is valid UTF-8 surely is UTF-8. For the rest, believe what the page says.
        if (bytes.contentEquals(plain.toByteArray())) return plain
        val named = Regex("""charset\s*=\s*["']?([\w-]+)""", RegexOption.IGNORE_CASE).find(bytes.copyOf(minOf(bytes.size, 4096)).toString(Charsets.ISO_8859_1))?.groupValues?.get(1) ?: return plain
        if (named.startsWith("utf", true) || bytes.size > 1 && bytes[0] in listOf<Byte>(-1, -2) && bytes[1] in listOf<Byte>(-1, -2)) return plain
        return try { bytes.toString(java.nio.charset.Charset.forName(named)) } catch (e: IllegalArgumentException) { plain }
    }

    private fun isImage(b: ByteArray): Boolean {
        fun at(i: Int) = b.getOrElse(i) { 0 }.toInt() and 0xFF
        return at(0) == 0xFF && at(1) == 0xD8 || at(0) == 0x89 && at(1) == 0x50 || at(0) == 0x47 && at(1) == 0x49 && at(2) == 0x46 ||
            at(0) == 0x52 && at(1) == 0x49 && at(8) == 0x57 && at(9) == 0x45 || at(0) == 0x42 && at(1) == 0x4D
    }

    fun displayName(context: Context, uri: Uri): String =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: uri.lastPathSegment ?: "Guide"
}

/** Turns an XLSX workbook into one web page with a heading and a table per sheet. */
object Spreadsheet {
    fun toHtml(zip: ZipFile): String {
        val shared = mutableListOf<String>()
        parse(zip, "xl/sharedStrings.xml") { p ->
            if (p.eventType == XmlPullParser.START_TAG && p.name == "si") shared += collectText(p, "si")
        }
        val names = mutableListOf<Pair<String, String>>()
        parse(zip, "xl/workbook.xml") { p ->
            if (p.eventType == XmlPullParser.START_TAG && p.name == "sheet") {
                val link = (0 until p.attributeCount).firstOrNull { p.getAttributeName(it).substringAfter(':') == "id" }
                names += (p.getAttributeValue(null, "name") ?: "Sheet") to (link?.let { p.getAttributeValue(it) } ?: "")
            }
        }
        val targets = mutableMapOf<String, String>()
        parse(zip, "xl/_rels/workbook.xml.rels") { p ->
            if (p.eventType == XmlPullParser.START_TAG && p.name == "Relationship") {
                targets[p.getAttributeValue(null, "Id")] = p.getAttributeValue(null, "Target")
            }
        }
        val html = StringBuilder("<!doctype html><meta charset=utf-8>")
        for ((name, link) in names) {
            val target = targets[link] ?: continue
            html.append("<h2>").append(escape(name)).append("</h2><table>")
            var column = 0
            var type: String? = null
            parse(zip, if (target.startsWith("/")) target.drop(1) else "xl/$target") { p ->
                when {
                    p.eventType == XmlPullParser.START_TAG && p.name == "row" -> { html.append("<tr>"); column = 0 }
                    p.eventType == XmlPullParser.END_TAG && p.name == "row" -> html.append("</tr>")
                    p.eventType == XmlPullParser.START_TAG && p.name == "c" -> {
                        type = p.getAttributeValue(null, "t")
                        val wanted = p.getAttributeValue(null, "r")?.let(::columnOf) ?: column
                        while (column < wanted && column < 500) { html.append("<td></td>"); column++ }
                        val value = cell(p)
                        val text = if (type == "s") value.toIntOrNull()?.let(shared::getOrNull).orEmpty() else value
                        html.append("<td>").append(escape(text)).append("</td>")
                        column++
                    }
                }
            }
            html.append("</table>")
        }
        return html.toString()
    }

    private fun columnOf(ref: String) = ref.takeWhile { it.isLetter() }.fold(0) { n, c -> n * 26 + (c.uppercaseChar() - 'A' + 1) } - 1

    /** Reads a cell's value, leaving out the formula that produced it. */
    private fun cell(p: XmlPullParser): String {
        val sb = StringBuilder()
        while (!(p.next() == XmlPullParser.END_TAG && p.name == "c") && p.eventType != XmlPullParser.END_DOCUMENT) {
            if (p.eventType == XmlPullParser.START_TAG && (p.name == "v" || p.name == "t")) sb.append(p.nextText())
        }
        return sb.toString()
    }

    private fun collectText(p: XmlPullParser, end: String): String {
        val sb = StringBuilder()
        while (!(p.next() == XmlPullParser.END_TAG && p.name == end) && p.eventType != XmlPullParser.END_DOCUMENT) {
            if (p.eventType == XmlPullParser.START_TAG && p.name == "t") sb.append(p.nextText())
        }
        return sb.toString()
    }

    private fun parse(zip: ZipFile, path: String, each: (XmlPullParser) -> Unit) {
        val entry = zip.getEntry(path) ?: return
        zip.getInputStream(entry).use { s ->
            val p = Xml.newPullParser().apply { setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true); setInput(s, null) }
            while (p.eventType != XmlPullParser.END_DOCUMENT) { each(p); p.next() }
        }
    }

    fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
