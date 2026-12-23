package app.duxludi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextGuideTest {
    private val sample = """
==============================================================================
                       LANTERN QUEST: COMPLETE WALKTHROUGH
==============================================================================

Table of Contents
  1. Introduction
  2. Walkthrough
    2.1 The Mill
  3. Item List

------------------------------------------------------------------------------
1. Introduction
------------------------------------------------------------------------------

Welcome to this guide. It covers everything in the game, from the first door to
the last boss, and it assumes that you have never played before. Read a section
ahead if you like surprises less than I do.

- Bring a lantern and a rope before you leave the village, or you will have to
  walk all the way back.
- Save often.

------------------------------------------------------------------------------
2. Walkthrough
------------------------------------------------------------------------------

2.1 The Mill

Go north and talk to the miller.
He gives you the rusty key.

  +------+------+
  | Mill | Barn |
  +--||--+------+

3. Item List

Potion        50 gold     Restores 20 HP
Rope          15 gold     Lets you climb
""".trimStart()

    private val guide = TextGuide(sample)

    @Test fun findsRealSectionsNotTheContentsList() {
        val titles = guide.sections.map { it.title }
        assertTrue(titles.toString(), titles.containsAll(listOf("1. Introduction", "2. Walkthrough", "2.1 The Mill", "3. Item List")))
        assertEquals("1. Introduction", guide.lines[guide.sections.first { it.title == "1. Introduction" }.line].trim())
        assertTrue(guide.sections.first { it.title == "1. Introduction" }.line > 8)
        assertEquals(1, titles.count { it == "2. Walkthrough" })
        assertEquals(1, guide.sections.first { it.title == "2.1 The Mill" }.level)
    }

    @Test fun joinsWrappedLinesIntoParagraphs() {
        val intro = guide.reflowed.first { it.text.startsWith("Welcome") }
        assertEquals(Block.Type.PARAGRAPH, intro.type)
        assertFalse(intro.text.contains('\n'))
        assertTrue(intro.text.endsWith("less than I do."))
    }

    @Test fun keepsBulletsApart() {
        val bullets = guide.reflowed.filter { it.text.startsWith("- ") }.map { it.text }
        assertEquals(2, bullets.size)
        assertTrue(bullets[0].endsWith("walk all the way back."))
    }

    @Test fun keepsMapsAndTablesFixed() {
        assertEquals(Block.Type.FIXED, guide.reflowed.first { "Mill | Barn" in it.text }.type)
        assertEquals(Block.Type.FIXED, guide.reflowed.first { "Potion" in it.text }.type)
    }

    @Test fun losesNoWords() {
        fun words(s: String) = Regex("[A-Za-z0-9]+").findAll(s).map { it.value }.toList()
        assertEquals(words(sample), guide.reflowed.flatMap { words(it.text) })
    }

    @Test fun blocksPointAtTheirSourceLines() {
        guide.reflowed.forEach { b ->
            val firstWord = Regex("[A-Za-z]+").find(b.text)?.value ?: return@forEach
            assertTrue(b.toString(), guide.lines.subList(b.line, b.line + b.lineCount).any { firstWord in it })
        }
    }

    @Test fun decodesOldEncodings() {
        assertEquals("Pokémon", TextGuide.decode("Pokémon".toByteArray(Charsets.UTF_8)))
        assertEquals("Pokémon", TextGuide.decode("Pokémon".toByteArray(Charsets.ISO_8859_1)))
    }

    @Test fun survivesEmptyAndOddInput() {
        TextGuide("").reflowed
        TextGuide("\r\n\r\n\t\n===\n").reflowed
        assertEquals(listOf("a", "b"), TextGuide("a\rb\r\n").lines)
    }
}
