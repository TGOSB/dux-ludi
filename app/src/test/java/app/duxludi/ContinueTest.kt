package app.duxludi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ContinueTest {
    private val names = listOf("The Lost Kingdom", "Lost Kingdom, The")
    private val contents = listOf(
        Entry("Contents", 0, 1f), Entry("Village", 0, 10f), Entry("Desert Palace", 0, 20f), Entry("Floor 1", 1, 25f), Entry("Ice Palace", 0, 30f), Entry("Floor 1", 1, 35f), Entry("World 1-2", 0, 40f), Entry("World 1-3", 0, 50f),
    )
    private val passages = listOf(
        Passage("Contents", "Village. Desert Palace. Ice Palace. World 1-2. World 1-3.", 1f),
        Passage("Village", "Talk to the king and buy a lamp from the shop.", 10f),
        Passage("Desert Palace", "Read the tablet to open the door.", 21f),
        Passage("Floor 1", "The king of the sand worms waits here. Take the hammer.", 25f),
        Passage("Ice Palace", "Melt the first enemy with fire.", 30f),
        Passage("Floor 1", "The hookshot is in the big chest.", 35f),
        Passage("World 1-2", "Take the pipe at the end.", 40f),
        Passage("World 1-3", "Jump over the mushrooms.", 50f),
    )

    private fun earned(id: Int, title: String, description: String, at: String) = Achievement(id, title, description, 5, "", at.isNotEmpty(), "", 0, at)
    private fun match(status: String?, vararg list: Achievement) = Continue.match(status, list.toList(), names, passages, contents)

    @Test fun usesTheGamesStatusFirst() {
        val found = match("Exploring the Desert Palace, 5 hearts", earned(1, "Cool", "Finish the Ice Palace", "2026-12-24 01:00:00"))!!
        assertEquals("Exploring the Desert Palace, 5 hearts", found.because)
        assertEquals(Lead("Desert Palace", 20f), found.spots[0])
        assertEquals(Lead("Ice Palace", 30f), found.spots[1])
    }

    @Test fun fallsBackToTheLatestAchievement() {
        val found = match("In the menus", earned(1, "Cool", "Finish the Ice Palace", "2026-12-20 01:00:00"), earned(2, "Worm food", "Beat the sand worms", "2026-12-24 01:00:00"), earned(3, "Later", "Reach World 1-3", ""))!!
        assertEquals("Worm food", found.because)
        assertEquals("Desert Palace, Floor 1", found.spots[0].title)
        assertEquals("Ice Palace", found.spots[1].title)
    }

    @Test fun prefersTheSectionNamedInFull() {
        val sections = listOf(Entry("Village", 0, 1f), Entry("The plan laid out", 0, 2f), Entry("Swamp Palace", 0, 3f), Entry("Ice Palace", 0, 4f), Entry("Tower", 0, 5f), Entry("Lake", 0, 6f))
        val texts = sections.map { Passage(it.title, if (it.position == 2f) "Each crystal holds a maiden. Rescue one maiden from every palace. A crystal glows." else "Go on.", it.position) }
        assertEquals("Swamp Palace", Continue.match(null, listOf(earned(1, "Crystal in the Swamp", "Rescue the maiden from the Swamp Palace", "2026-12-24 01:00:00")), names, texts, sections)!!.spots[0].title)
    }

    @Test fun tellsNumberedLevelsApart() {
        assertEquals("World 1-3", match("Mario in 1-3, 4 lives")!!.spots[0].title)
        assertEquals("World 1-2", match("Playing World 1-2")!!.spots[0].title)
    }

    @Test fun leavesCountsOutOfTheClueOnly() {
        assertEquals(listOf("chapter 3", "castle"), Continue.words("Castle, chapter 3, 5 hearts, 1,200 points", clue = true))
        assertEquals(listOf("desert", "palace"), Continue.words("3. Desert Palace"))
    }

    @Test fun saysNothingWhenNothingMatches() {
        assertNull(match(null))
        assertNull(match("Playing Lost Kingdom, The"))
        assertNull(match("The Lost Kingdom, 120 rupees", earned(1, "Shiny", "Collect every gem", "2026-12-24 01:00:00")))
        assertNull(Continue.match("Desert Palace", emptyList(), names, emptyList(), emptyList()))
    }
}
