package app.duxludi

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RommTest {
    /** Shortened from what RomM 5.4 sends. */
    private val awakening = """{"id":7,"ra_id":355,"platform_display_name":"Game Boy","fs_name":"Zelda - Awakening (USA).gb","fs_name_no_tags":"Zelda - Awakening",
        "name":"The Legend of Zelda: Link's Awakening","summary":"Washed ashore.","alternative_names":["Zelda 4"],"updated_at":"2026-07-05T12:18:42+00:00",
        "metadatum":{"genres":["Adventure"],"companies":["Nintendo","Capcom"],"developers":["Nintendo"],"player_count":"1","first_release_date":739152000000},
        "hltb_metadata":{"main_story":52200,"completionist":300},"path_cover_small":"","path_cover_large":"/assets/romm/resources/roms/1/7/cover/big.png?ts=2026-07-05 12:18:42",
        "has_manual":true,"path_manual":"roms/1/7/manual/7.pdf","merged_screenshots":["/assets/romm/resources/roms/1/7/screenshots/0.jpg"],
        "files":[{"id":1,"file_name":"Zelda - Awakening (USA).gb","category":"game","file_size_bytes":5},
            {"id":2,"file_name":"full guide #1.txt","category":"walkthrough","file_size_bytes":900,"doc_meta":{"source":"gamefaqs","title":"FAQ/Walkthrough","author":"devin"}},
            {"id":3,"file_name":"map_book.cbr","category":"manual","file_size_bytes":5},
            {"id":4,"file_name":"map_book.pdf","category":"manual","file_size_bytes":5,"doc_meta":null}]}"""
    private fun game(id: Int, name: String, platform: String = "Game Boy", file: String = name) =
        Romm.parse(JSONObject().put("id", id).put("name", name).put("fs_name_no_tags", file).put("platform_display_name", platform))

    @Test fun readsAGame() {
        val g = Romm.parse(JSONObject(awakening))
        assertEquals("Nintendo", g.makers.single())
        assertEquals(739152000000, g.released)
        assertEquals(15, g.storyHours)
        assertEquals(1, g.allHours)
        assertEquals(355, g.retroId)
        assertEquals("http://a/assets/romm/resources/roms/1/7/cover/big.png?ts=2026-07-05%2012:18:42", Romm.url("http://a", g.cover))
    }

    @Test fun listsDocumentsButNeverTheGame() {
        val d = Romm.parse(JSONObject(awakening)).documents
        assertEquals(listOf("7.pdf", "full guide #1.txt", "map_book.cbr", "map_book.pdf"), d.map { it.fileName })
        assertEquals("/assets/romm/resources/roms/1/7/manual/7.pdf?v=2026-07-05T12%3A18%3A42%2B00%3A00", d[0].path)
        assertEquals("romm:manual:/assets/romm/resources/roms/1/7/manual/7.pdf", d[0].source)
        assertEquals("/api/roms/2/files/content/full%20guide%20%231.txt", d[1].path)
        assertEquals("FAQ/Walkthrough" to "devin", d[1].title to d[1].author)
        assertTrue(d[1].walkthrough)
        assertEquals("map book", d[3].title)
    }

    /** A game that no metadata source knows has empty or missing parts everywhere. */
    @Test fun readsAGameWithoutMetadata() {
        val g = Romm.parse(JSONObject("""{"id":1,"name":null,"fs_name_no_tags":"Homebrew","summary":null,"metadatum":{"first_release_date":null,"player_count":null},"hltb_metadata":null,"path_cover_large":null,"ra_id":null}"""))
        assertEquals("Homebrew", g.name)
        assertEquals("", g.cover + g.summary + g.players)
        assertNull(g.released)
        assertNull(g.retroId)
    }

    @Test fun matchesOnlyWhenSure() {
        val a = game(1, "Tetris")
        val b = game(2, "Tetris", "NES")
        val c = game(3, "Tetris", file = "Tetris (Rev 1)")
        assertEquals(a, Romm.match(Game("", "Tetris"), listOf(a, c)))
        assertNull(Romm.match(Game("", "Tetris"), listOf(a, b)))
        assertNull(Romm.match(Game("", "Tetris 2"), listOf(a)))
        assertEquals(7, Romm.match(Game("", "Zelda - Awakening"), listOf(Romm.parse(JSONObject(awakening))))?.id)
    }

    @Test fun picksAWordThatIsWrittenTheSame() {
        assertEquals("Awakening", Romm.longWord("Links Awakening"))
        assertEquals("Descent", Romm.longWord("Dragon's Descent"))
        assertEquals("Dragon", Romm.longWord("Dragons Den"))
        assertNull(Romm.longWord("Elite"))
    }

    @Test fun triesHttpsFirst() {
        assertEquals(listOf("https://10.0.0.2:8080", "http://10.0.0.2:8080"), Romm.candidates(" 10.0.0.2:8080/ "))
        assertEquals(listOf("http://romm.lan"), Romm.candidates("http://romm.lan/"))
    }
}
