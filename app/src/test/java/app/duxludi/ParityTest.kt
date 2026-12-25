package app.duxludi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParityTest {
    @Test fun readsGameListsWithoutTheFilesInThem() {
        val list = """clrmamepro (
	name "Atari - 2600"
)

game (
	name "Adventure (USA)"
	rom ( name "Adventure (USA).a26" size 4096 )
)

game (
	name "Air-Sea Battle (USA)"
	region "USA"
)""".lineSequence()
        assertEquals(listOf("Adventure (USA)", "Air-Sea Battle (USA)"), Covers.parse(list))
    }

    @Test fun putsTheLikeliestCoverFirst() {
        val names = listOf("Chrono Trigger (Japan)", "Chrono Trigger (USA) (Beta)", "Chrono Trigger (USA)", "Chrono Trigger - Extras (USA)", "Secret of Mana (USA)").map { Covers.Name(it) }
        assertEquals(listOf("Chrono Trigger (USA)", "Chrono Trigger (Japan)", "Chrono Trigger (USA) (Beta)", "Chrono Trigger - Extras (USA)"), Covers.find(names, "chrono trigger"))
        assertEquals(emptyList<String>(), Covers.find(names, " "))
        assertEquals(listOf("Legend of Zelda, The (USA)"), Covers.find(listOf(Covers.Name("Legend of Zelda, The (USA)")), "The Legend of Zelda"))
    }

    @Test fun writesCoverAddresses() = assertEquals(
        "https://cdn.jsdelivr.net/gh/libretro-thumbnails/Nintendo_-_Game_Boy@master/Named_Boxarts/Q_A%20%28USA%2C%20Europe%29.png",
        Covers.address("Nintendo - Game Boy", "Q&A (USA, Europe)"),
    )

    @Test fun readsReleases() {
        val r = Updates.parse("""{"tag_name":"v0.10.0","body":null,"assets":[{"name":"notes.txt","browser_download_url":"x","size":1},
            {"name":"dux-ludi-0.10.0.apk","browser_download_url":"https://e/d.apk","size":9,"digest":"sha256:ab"}]}""", arm64 = true)!!
        assertEquals(Release("0.10.0", "", "https://e/d.apk", 9, "ab"), r)
        assertNull(Updates.parse("""{"tag_name":"v1","assets":[]}""", arm64 = true))
    }

    @Test fun picksTheFileForTheDevice() {
        val small = """{"name":"dux-ludi-1.apk","browser_download_url":"small","size":1}"""
        val universal = """{"name":"dux-ludi-1-universal.apk","browser_download_url":"universal","size":2}"""
        fun pick(arm64: Boolean, vararg files: String) = Updates.parse("""{"tag_name":"v1","body":null,"assets":[${files.joinToString(",")}]}""", arm64)?.url
        assertEquals("small", pick(true, universal, small))
        assertEquals("universal", pick(false, small, universal))
        assertEquals("universal", pick(true, universal))
        assertNull(pick(false, small))
    }

    @Test fun knowsPackedComics() {
        assertTrue(Comics.packed("Rar!\u001a\u0007".toByteArray()))
        assertTrue(Comics.packed(ByteArray(257) + "ustar".toByteArray()))
        assertFalse(Comics.packed("Rar! A text guide".toByteArray()))
        assertFalse(Comics.packed(ByteArray(0)))
    }

    @Test fun comparesVersionsAsNumbers() {
        assertTrue(Updates.newer("0.10.0", "0.9.9"))
        assertTrue(Updates.newer("0.4.1", "0.4"))
        assertFalse(Updates.newer("0.4", "0.4.0"))
        assertFalse(Updates.newer("0.3.9", "0.4.0"))
    }

    @Test fun findsTheGameOfTheMonthInATitle() {
        assertEquals("Metal Gear Solid", Monthly.game("February 2025 Game of the Month: Metal Gear Solid (PS1) : r/SBCGaming"))
        assertEquals("Super Mario World", Monthly.game("SBCGaming Game of the Month - Super Mario World [SNES]"))
        assertEquals("Game of the Month", Monthly.game("Game of the Month: Game of the Month"))
        assertEquals("", Monthly.game("r/SBCGaming - search results"))
    }

    @Test fun joinsNeoseekerChapters() {
        val at = "https://www.neoseeker.com/some-game/guides/Chapter_1"
        val links = listOf(at, "https://www.neoseeker.com/some-game/guides/Chapter_2", "https://www.neoseeker.com/other/guides/Chapter_1", "https://www.neoseeker.com/some-game/faqs/1-a.html")
        assertEquals(links.take(2), GuideAddress.parts(at, links))
    }

    @Test fun numbersPagesAddedLater() {
        val page = Capture("https://e.com/2", "Two", "html", "<p>x</p><img src=\"dux-img:0\"><a href=\"https://e.com/2#a\">a</a>", listOf("https://e.com/a.png"), emptyList())
        val (html, images) = Saver.combine(listOf(page), 3, "p3-")
        assertTrue("<section id=\"dux-page-3\"><h1>Two</h1>" in html)
        assertEquals("p3-img0.img", images.single().first)
        assertTrue("src=\"p3-img0.img\"" in html)
    }
}
