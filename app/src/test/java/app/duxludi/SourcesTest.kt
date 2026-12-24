package app.duxludi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourcesTest {
    private val on = Settings(guideSource = "gamefaqs", autoGuides = true)

    @Test fun opensThePreferredSource() {
        assertEquals("https://gamefaqs.gamespot.com/search?game=Mega%20Man%20%26%20Bass", Sources.address(on, "Mega Man & Bass"))
        assertEquals("https://example.com/search?q=Tetris%202", Sources.address(Settings(guideSource = "custom", guideAddress = "example.com/search?q={game}"), "Tetris 2"))
        assertNull(Sources.address(Settings(guideSource = "custom"), "Tetris"))
        assertNull(Sources.address(Settings(guideSource = Sources.MANUALS), "Tetris"))
        assertNull(Sources.address(Settings(), "Tetris"))
    }

    @Test fun savesOnlyGuidesAndOnlyWhereAllowed() {
        val guide = "https://gamefaqs.gamespot.com/snes/588436-secret/faqs/1234"
        assertTrue(Sources.savesItself(on, guide))
        assertFalse(Sources.savesItself(on.copy(autoGuides = false), guide))
        assertFalse(Sources.savesItself(on, "https://gamefaqs.gamespot.com/snes/588436-secret/faqs"))
        assertFalse(Sources.savesItself(on, "https://strategywiki.org/wiki/Main_Page"))
        assertFalse(Sources.savesItself(on, "https://strategywiki.org/wiki/Category:NES"))
        assertTrue(Sources.savesItself(on, "https://strategywiki.org/wiki/Adventure"))
        assertFalse(Sources.savesItself(on.copy(guideSource = "ign"), "https://www.ign.com/wikis/tetris/Walkthrough"))
        assertFalse(Sources.savesItself(on, "https://www.ign.com/wikis/tetris/Walkthrough"))
    }

    @Test fun picksOnlyTheRightManual() {
        fun hit(title: String, bytes: Long = 9) = ManualHit(title, title, bytes)
        val hits = listOf(hit("Mega Man 2 (USA) manual"), hit("Mega Man Instruction Booklet"))
        assertEquals("Mega Man Instruction Booklet", Sources.sureManual("Mega Man", hits)?.title)
        assertEquals("Mega Man 2 (USA) manual", Sources.sureManual("Mega Man 2", hits)?.title)
        assertNull(Sources.sureManual("Mega Man 3", hits))
        assertEquals("Star Fox Nintendo 64 Manual", Sources.sureManual("Star Fox", listOf(hit("Star Fox Nintendo 64 Manual")))?.title)
        assertNull(Sources.sureManual("Adventure", listOf(hit("Jojo's Bizarre Adventure: Phantom Blood (2007) Movie Program Booklet"), hit("Adventure Island manual"))))
        assertEquals("Adventure Atari 2600 Manual", Sources.sureManual("Adventure", listOf(hit("Adventure Atari 2600 Manual")))?.title)
        assertEquals("Super Mario 64 NUS-NSME-USA Manual", Sources.sureManual("Super Mario 64", listOf(hit("Super Mario 64 NUS-NSME-USA Manual")))?.title)
        assertEquals("Manual Game Boy Advance Metroid Fusion EN DE FR ES IT", Sources.sureManual("Metroid Fusion", listOf(hit("Manual Game Boy Advance Metroid Fusion EN DE FR ES IT")))?.title)
        assertNull(Sources.sureManual("Tetris", listOf(hit("Tetris manual", 900_000_000))))
    }
}
