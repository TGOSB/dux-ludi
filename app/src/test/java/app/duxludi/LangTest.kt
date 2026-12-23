package app.duxludi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LangTest {
    private val folder = File("src/main/assets/languages")
    private val marks = Regex("""\{\d\}""")

    /** Every text the code asks for, taken from its tr("…") calls. */
    private val asked = File("src/main/java/app/duxludi").listFiles()!!.flatMap { f ->
        Regex("""\btr\("((?:[^"\\]|\\.)*)"""").findAll(f.readText()).map { it.groupValues[1].replace("\\\"", "\"") }
    }.toSet()

    @Test fun everyLanguageHasEveryText() {
        assertTrue(asked.size > 250)
        for (code in Lang.ALL - "en") {
            val words = Lang.read(File(folder, "$code.json").readText())
            assertEquals(code, emptySet<String>(), asked - words.keys)
            val tables = Look.entries.map { it.label } + listOf(Kind.HTML.label, Kind.IMAGE.label, Kind.LINK.label)
            assertEquals(code, emptyList<String>(), tables - words.keys)
        }
    }

    @Test fun translationsKeepThePlacesForValues() {
        for (file in folder.listFiles()!!) for ((english, other) in Lang.read(file.readText())) {
            assertEquals("${file.name}: $english", marks.findAll(english).map { it.value }.sorted().toList(), marks.findAll(other).map { it.value }.sorted().toList())
        }
    }

    @Test fun fillsInValuesOnce() {
        assertEquals("Delete A {1} game?", tr("Delete {0}?", "A {1} game"))
        assertEquals("2 of 5 done", tr("{0} of {1} done", 2, 5))
    }
}
