package app.duxludi

import org.json.JSONObject
import java.io.File
import java.io.IOException

data class ManualHit(val id: String, val title: String, val bytes: Long)

/** Finds scanned game manuals at the Internet Archive, which needs no account. */
object Manuals {
    private const val SITE = "https://archive.org"

    fun search(name: String): List<ManualHit> {
        val words = words(name)
        if (words.isEmpty()) return emptyList()
        val query = "title:($words) AND title:(manual OR manuals OR instruction OR instructions OR booklet) AND mediatype:texts AND NOT collection:inlibrary"
        return parse(Net.get("$SITE/advancedsearch.php?q=${Net.encode(query)}&fl%5B%5D=identifier&fl%5B%5D=title&fl%5B%5D=item_size&sort%5B%5D=downloads+desc&rows=40&output=json"))
    }

    /** The search language gives most symbols a meaning, so send only words. "and", "or" and "not" are part of it too. */
    fun words(name: String) = Detect.title(name).lowercase().replace(Regex("""['’]s\b"""), "").split(Regex("""[^\p{L}\p{N}]+"""))
        .filter { it.isNotEmpty() && it !in setOf("and", "or", "not", "the", "to") }.joinToString(" ")

    fun parse(text: String): List<ManualHit> = JSONObject(text).getJSONObject("response").getJSONArray("docs").let { a ->
        List(a.length()) { a.getJSONObject(it) }.map { ManualHit(it.getString("identifier"), it.optString("title"), it.optLong("item_size")) }
    }

    /** The scan to download from an item: its name and size. Items also hold text-only copies, which look worse. */
    fun pick(metadata: String): Pair<String, Long>? {
        val files = JSONObject(metadata).optJSONArray("files") ?: return null
        return List(files.length()) { files.getJSONObject(it) }
            .filter { it.optString("private") != "true" }
            .mapNotNull { f ->
                val name = f.getString("name")
                val rank = when {
                    name.endsWith("_text.pdf", true) -> 3
                    name.endsWith(".pdf", true) -> if (f.optString("source") == "original") 0 else 1
                    name.endsWith(".cbz", true) -> 2
                    else -> return@mapNotNull null
                }
                Triple(rank, name, f.optString("size").toLongOrNull() ?: 0)
            }.minWithOrNull(compareBy({ it.first }, { it.third }))?.let { it.second to it.third }
    }

    /** Blocks until the manual is saved. [progress] gets a 0..1 fraction, and throws to stop. */
    fun download(hit: ManualHit, gameId: String, progress: (Float) -> Unit): Guide {
        val (name, size) = pick(Net.get("$SITE/metadata/${hit.id}")) ?: throw IOException(tr("This one has no file to read"))
        val id = Library.newId()
        val dir = Library.guideDir(id)
        try {
            val raw = File(dir, "import")
            val path = name.split('/').joinToString("/") { Net.encode(it).replace("+", "%20") }
            Net.download("$SITE/download/${hit.id}/$path", raw) { if (size > 0) progress(it.toFloat() / size) }
            return Importer.fromFile(raw, name.substringAfterLast('/'), null, id, gameId).copy(title = hit.title, source = "$SITE/details/${hit.id}")
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw e
        }
    }
}
