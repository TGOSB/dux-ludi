package app.duxludi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ManualIndexTest {
    private val names = File("src/main/assets/manuals.txt").useLines { ManualIndex.read(it) }
    private fun consoles(vararg called: String) = ManualIndex.find(names, called.toList(), "en").map { it.console }

    @Test fun readsEveryLine() {
        val all = names.values.flatten().distinct()
        assertTrue("${all.size}", all.size > 26_000)
        assertTrue(all.all { it.console.isNotEmpty() && it.title.isNotEmpty() && it.languages.all { l -> l.length in 2..5 } })
    }

    @Test fun findsGamesUnderTheirUsualNames() {
        assertEquals(listOf("SNES"), consoles("The Legend of Zelda: A Link to the Past"))
        assertEquals(listOf("SNES"), consoles("Legend of Zelda, The - A Link to the Past (USA).sfc"))
        assertEquals(listOf("Nintendo 64"), consoles("Super Mario 64"))
        assertEquals(listOf("Atari 2600"), consoles("Adventure"))
        assertEquals(listOf("PlayStation"), consoles("Final Fantasy 7"))
        assertEquals(listOf("Nintendo 3DS"), consoles("The Legend of Zelda: A Link Between Worlds"))
        assertEquals(listOf("Arcade"), consoles("mslug"))
        assertTrue(consoles("Tetris").size > 1)
        assertEquals(emptyList<String>(), consoles("Mega Man 99"))
        assertEquals(emptyList<String>(), consoles(""))
    }

    @Test fun usesTheNameTheEmulatorGave() = assertEquals(listOf("SNES"), consoles("My favourite", "super metroid"))

    @Test fun keepsNumbersApart() {
        assertEquals(ManualIndex.key("Final Fantasy VII"), ManualIndex.key("Final Fantasy 7"))
        assertTrue(ManualIndex.key("Mega Man X") != ManualIndex.key("Mega Man 10"))
        assertEquals(ManualIndex.key("Pokémon - Édition"), ManualIndex.key("pokemon edition"))
    }

    @Test fun prefersTheReadersLanguage() {
        val list = ManualIndex.read(sequenceOf("@SNES\tretrokit-manuals\tsnes/snes.zip", "Game, The\tja\t10\t", "Game, The\ten\t20\t", "Game, The\ten-gb,de\t30\t", "@Xbox\t-\t", "The Game\ten\t0\txboxmanual_Game"))
        val german = ManualIndex.find(list, listOf("The Game"), "de")
        assertEquals(listOf("snes/snes.zip/Game, The (en-gb,de).pdf", null), german.map { it.file })
        assertEquals("xboxmanual_Game", german[1].id)
        assertEquals("snes/snes.zip/Game, The (en).pdf", ManualIndex.find(list, listOf("The Game"), "pl")[0].file)
        assertNull(german[1].file)
    }

    @Test fun offersSimilarNames() {
        val zelda = ManualIndex.like(names, "Zelda", "en")
        assertTrue(zelda.size > 10 && zelda.all { "zelda" in ManualIndex.key(it.title) })
        assertTrue(ManualIndex.like(names, "zelda link past", "en").any { it.title == "Legend of Zelda, The - A Link to the Past" })
    }
}
