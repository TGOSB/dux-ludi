package app.duxludi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DetectTest {
    private val log = """
[2026-12-15 20:00:00.000] [----] ══════ Launch: Old Game ══════
[2026-12-15 20:00:00.002] [INFO] Player: Dolphin (org.dolphinemu.dolphinemu/org.dolphinemu.Main)
[2026-12-15 20:00:01.000] [INFO] Launch SUCCESS — taskId=null
[2026-12-16 00:30:53.511] [----] ══════ Launch: Final Fantasy Adventure ══════
[2026-12-16 00:30:53.513] [INFO] Game: Final Fantasy Adventure | File: Final Fantasy Adventure (USA).zip
[2026-12-16 00:30:53.516] [INFO] Player: RetroArch (64 bits) - mgba (com.retroarch.aarch64/com.retroarch.browser.retroactivity.RetroActivityFuture)
[2026-12-16 00:30:53.571] [INFO] Launch SUCCESS — taskId=null
"""
    private val now = 1_000_000_000L
    private val retro = Front("com.retroarch.aarch64", "RetroArch", true)

    @Test fun readsCocoonsLastLaunch() {
        val s = Detect.cocoon(log)!!
        assertEquals("Final Fantasy Adventure", s.title)
        assertEquals("com.retroarch.aarch64", s.app)
        assertNull(Detect.cocoon("nothing here"))
    }

    @Test fun skipsFailedLaunches() = assertEquals("Old Game", Detect.cocoon(log.replaceAfterLast("Launch ", "FAILED"))!!.title)

    @Test fun readsRetroArchHistory() {
        val json = """{"version":"1.5","items":[{"path":"/storage/X/ROMs/GBA/Castlevania - Circle of the Moon (USA).zip","label":""},{"path":"/b.gb","label":"B"}]}"""
        assertEquals(Started("Castlevania - Circle of the Moon", 5, "com.retroarch"), Detect.retroArch(json, 5))
        assertNull(Detect.retroArch("""{"items":[]}""", 5))
        assertNull(Detect.retroArch("""{"items":[{"pa""", 5))
    }

    @Test fun cleansFileNames() {
        assertEquals("The Legend of Zelda - A Link to the Past", Detect.title("/r/Legend of Zelda, The - A Link to the Past (USA) (Rev 1).sfc"))
        assertEquals("Mega Man X", Detect.title("Mega Man X [!].zip#Mega Man X.sfc"))
        assertEquals("Dr. Mario", Detect.title("Dr. Mario"))
    }

    @Test fun matchesTitlesWrittenDifferently() {
        val zelda = Game("1", "The Legend of Zelda: A Link to the Past")
        val ff2 = Game("2", "Final Fantasy II")
        assertEquals(zelda, Detect.match("Legend of Zelda, The - A Link to the Past (USA)", listOf(ff2, zelda)))
        assertNull(Detect.match("Final Fantasy", listOf(ff2, zelda)))
        assertEquals("pokemon red", Detect.key("Pokémon Red"))
        assertEquals("b", Detect.match("Akumajou Dracula", listOf(Game("b", "Castlevania", roms = listOf("akumajou dracula"))))!!.id)
        assertNotEquals(Detect.key("Mega Man 2"), Detect.key("Mega Man 3"))
    }

    @Test fun picksTheNewestRecordForTheOpenEmulator() {
        val started = listOf(Started("Cocoon game", now - 50, "com.retroarch.aarch64"), Started("Newer game", now - 10, "com.retroarch"), Started("Disc", now - 5, "org.ppsspp.ppsspp"))
        assertEquals("Newer game", Detect.decide(now, true, retro, started)!!.title)
        assertEquals("Disc", Detect.decide(now, true, Front("org.ppsspp.ppsspp", "PPSSPP", true), started)!!.title)
        assertEquals(Playing(null, "Dolphin"), Detect.decide(now, true, Front("com.joeyos.dolphinemu", "Dolphin", true), started))
    }

    @Test fun trustsRetroArchsHistoryHoweverOldItsFileLooks() {
        val stuck = Started("Adventure", now - 500_000_000, "com.retroarch")
        val oldLaunch = Started("Old launch", now - 400_000_000, "com.retroarch.aarch64")
        assertEquals("Adventure", Detect.decide(now, true, retro, listOf(stuck, oldLaunch))!!.title)
        assertNull(Detect.decide(now, false, null, listOf(stuck)))
    }

    @Test fun handlesAndroidGamesAndOtherApps() {
        assertEquals("Stardew Valley", Detect.decide(now, true, Front("com.chucklefish.stardewvalley", "Stardew Valley", true), emptyList())!!.title)
        val old = listOf(Started("Quit game", now - 10, "com.retroarch"))
        assertNull(Detect.decide(now, true, Front("com.android.settings", "Settings", false), old))
        assertNull(Detect.decide(now, true, null, old))
        assertEquals("Quit game", Detect.decide(now, false, null, old)!!.title)
        assertNull(Detect.decide(now + 100_000_000, false, null, old))
    }

    @Test fun keepsNamesThatOnlyLookLikeFiles() {
        assertNotEquals(Detect.key("Game Vol.1"), Detect.key("Game Vol.2"))
        assertEquals("Pokemon Red/Blue", Detect.title("Pokemon Red/Blue"))
        assertEquals("Puyo #2", Detect.title("/roms/Puyo #2 (Japan).sfc"))
        assertEquals("Mario Kart 7", Detect.title("/roms/Mario Kart 7.3ds"))
    }

    @Test fun tellsGamesInOtherAlphabetsApart() {
        assertNotEquals(Detect.key("ゼルダの伝説"), Detect.key("星のカービィ"))
        assertNull(Detect.match("ゼルダの伝説", listOf(Game("1", "星のカービィ"))))
        assertNull(Detect.match("!!!", listOf(Game("1", "???"))))
    }

    @Test fun seesTheWindowInFront() {
        val w = Windows()
        w.resumed("launcher", "Home")
        w.paused("launcher", "Home")
        w.resumed("com.retroarch", "Retro")
        w.resumed("app.duxludi", "Main")
        assertEquals("com.retroarch", w.front("app.duxludi"))
        w.paused("com.retroarch", "Retro")
        assertNull(w.front("app.duxludi"))
    }
}
