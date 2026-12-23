package app.duxludi

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** One piece of a plain-text guide. [line] is where it starts in the original file. */
data class Block(val line: Int, val lineCount: Int, val text: String, val type: Type) {
    enum class Type { PARAGRAPH, FIXED, HEADING }
}

data class Section(val line: Int, val title: String, val level: Int)

/** Parses the fixed-width text files that classic game guides come as. */
class TextGuide(raw: String) {
    val lines: List<String> = raw.replace("\r\n", "\n").replace('\r', '\n').trimEnd().split('\n').map { expandTabs(it).trimEnd() }

    /** Characters per line needed to show nearly every line without wrapping. */
    val columns: Int = lines.map { it.length }.filter { it > 0 }.sorted()
        .let { if (it.isEmpty()) 80 else it[((it.size - 1) * 0.995).toInt()] }.coerceIn(40, 132)

    private val proseWidth: Int = lines.map { it.length }.filter { it > 20 }.sorted()
        .let { if (it.isEmpty()) 75 else it[((it.size - 1) * 0.85).toInt()] }

    val sections: List<Section> = findSections()

    /** Text joined into paragraphs that can wrap at any width. Tables, maps and ASCII art stay fixed. */
    val reflowed: List<Block> by lazy { reflow() }

    /** The original layout, one block per line. */
    val original: List<Block> by lazy { lines.mapIndexed { i, s -> Block(i, 1, s, Block.Type.FIXED) } }

    private fun reflow(): List<Block> {
        val headings = sections.associateBy { it.line }
        val out = mutableListOf<Block>()
        var i = 0
        while (i < lines.size) {
            if (lines[i].isBlank()) { i++; continue }
            var end = i
            while (end < lines.size && lines[end].isNotBlank()) end++
            val inside = (i until end).filter { it in headings }
            if (inside.isEmpty()) {
                addGroup(i, end, out)
            } else {
                var from = i
                for (h in inside) {
                    addGroup(from, h, out)
                    out += Block(h, 1, headings.getValue(h).title, Block.Type.HEADING)
                    from = h + 1
                }
                addGroup(from, end, out)
            }
            i = end
        }
        return out
    }

    private fun addGroup(from: Int, to: Int, out: MutableList<Block>) {
        var start = from
        var end = to
        // Rules around headings add nothing once the heading is styled.
        while (start < end && isRule(lines[start])) start++
        while (end > start && isRule(lines[end - 1])) end--
        if (start >= end) return
        val group = lines.subList(start, end)
        if (isFixedLayout(group)) {
            out += Block(start, end - start, group.joinToString("\n"), Block.Type.FIXED)
            return
        }
        var paraStart = start
        val sb = StringBuilder()
        fun flush(next: Int) {
            if (sb.isNotEmpty()) out += Block(paraStart, next - paraStart, sb.toString(), Block.Type.PARAGRAPH)
            sb.clear()
            paraStart = next
        }
        for (n in start until end) {
            val line = lines[n].trim()
            val previous = if (n > start) lines[n - 1] else null
            val previousEndedEarly = previous != null && previous.length < proseWidth * 0.72
            if (previous != null && (BULLET.containsMatchIn(line) || previousEndedEarly)) flush(n)
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(line)
        }
        flush(end)
    }

    private fun findSections(): List<Section> {
        val found = mutableListOf<Section>()
        for (i in lines.indices) {
            val title = headingText(lines[i]) ?: continue
            val above = lines.getOrElse(i - 1) { "" }
            val below = lines.getOrElse(i + 1) { "" }
            val ruled = isRule(above) && (isRule(below) || below.isBlank()) || isRule(below) && above.isBlank()
            val alone = above.isBlank() && below.isBlank()
            val numbered = NUMBERED.containsMatchIn(title)
            val coded = CODE.containsMatchIn(title)
            val capitals = title.count { it.isLetter() } >= 4 && title.none { it.isLowerCase() }
            if (ruled || alone && (numbered || coded || capitals)) {
                val number = NUMBERED.find(title)?.groupValues?.get(1)?.trimEnd('.', ')', ':')
                val level = number?.count { it == '.' } ?: if (ruled || coded) 0 else 1
                found += Section(i, title, level.coerceAtMost(3))
            }
        }
        // A title that also appears in the guide's own contents list should point at the later, real section.
        val lastAt = found.associate { it.title.lowercase() to it.line }
        return found.filter { lastAt[it.title.lowercase()] == it.line }
    }

    private fun headingText(line: String): String? {
        if (line.length > 90 || isRule(line)) return null
        val t = line.trim().trim('=', '*', '#', '~', '|', '+', '_', '<', '>', ':', '-', ' ')
        if (t.length !in 3..70 || t.count { it.isLetterOrDigit() } < t.length * 0.55) return null
        if ('|' in t || t.contains(WIDE_GAP) && !CODE.containsMatchIn(t)) return null
        return t.replace(WIDE_GAP, "  ")
    }

    companion object {
        private val BULLET = Regex("""^([-*•+>o]\s+|\(?\d{1,3}[.):]\s*|\(?[a-zA-Z][.)]\s+|\[[ xX]?]\s*)\S""")
        private val NUMBERED = Regex("""^((?:\d{1,2}(?:\.\d{1,2})*[.):]?|[IVXLC]{1,6}[.):]))\s+\S""")
        private val CODE = Regex("""[\[({]\s*[A-Za-z0-9.#_-]{2,10}\s*[])}]\s*$""")
        private val WIDE_GAP = Regex("""\s{3,}""")
        private val INNER_GAP = Regex("""\S\s{3,}\S""")

        fun isRule(line: String): Boolean {
            val t = line.filterNot { it.isWhitespace() }
            return t.length >= 5 && t.none { it.isLetterOrDigit() } && t.toSet().size <= 4
        }

        private fun expandTabs(line: String): String {
            if ('\t' !in line) return line
            val sb = StringBuilder()
            for (c in line) if (c == '\t') repeat(8 - sb.length % 8) { sb.append(' ') } else sb.append(c)
            return sb.toString()
        }

        /** Tables, maps, menus and ASCII art fall apart when their lines are joined. */
        fun isFixedLayout(group: List<String>): Boolean {
            val drawn = group.count { line ->
                val t = line.filterNot { it.isWhitespace() }
                val symbols = t.count { !it.isLetterOrDigit() && it !in ".,'\"!?()-:;" }
                INNER_GAP.containsMatchIn(line.trim()) || symbols > t.length * 0.25 ||
                    t.count { it == '|' } >= 2 || t.contains("....")
            }
            return drawn * 3 >= group.size
        }

        /** Older Japanese guides use one of these. Kana in quantity shows the guess is right. */
        private fun japanese(bytes: ByteArray): String? = listOf("windows-31j", "EUC-JP").firstNotNullOfOrNull { name ->
            try {
                Charset.forName(name).newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString().takeIf { t -> t.count { it in '\u3041'..'\u30FC' } * 10 > t.count { it > '\u007F' } }
            } catch (e: java.nio.charset.CharacterCodingException) {
                null
            }
        }

        /** Old guides are often Windows-1252, so fall back to it when the bytes are not valid UTF-8. */
        fun decode(bytes: ByteArray): String {
            if (bytes.size >= 2 && (bytes[0].toInt() and 0xFF) + (bytes[1].toInt() and 0xFF) == 0x1FD) {
                return bytes.toString(Charsets.UTF_16)
            }
            return try {
                Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
            } catch (e: java.nio.charset.CharacterCodingException) {
                japanese(bytes) ?: bytes.toString(Charset.forName("windows-1252"))
            }.removePrefix("\uFEFF")
        }
    }
}
