package app.duxludi

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OnlineTest {
    private val progress = """{"ID":1,"Title":"Sonic","ConsoleName":"Mega Drive","Achievements":{
        "9":{"ID":9,"Title":"Second","Description":"d","Points":3,"BadgeName":"250336","DisplayOrder":2,"type":"progression","DateEarned":"2016-03-12 17:47:29"},
        "10":{"ID":10,"Title":"First","Description":"d","Points":5,"BadgeName":"1","DisplayOrder":1,"type":null}}}"""

    @Test fun readsProgressInOrder() {
        val p = Retro.parse(progress)
        assertEquals(listOf("First", "Second"), p.achievements.map { it.title })
        assertEquals(1, p.earned)
        assertEquals("", p.achievements[0].type)
        assertEquals(listOf("", "2016-03-12 17:47:29"), p.achievements.map { it.earnedAt })
        assertEquals(0, Retro.parse("""{"Title":"X","Achievements":[]}""").achievements.size)
    }

    @Test fun readsTheStatusOfTheRightGameOnly() {
        assertEquals("Desert Palace, 5 hearts", Retro.parseStatus("""{"LastGameID":7,"RichPresenceMsg":"Desert Palace, 5 hearts"}""", 7))
        assertNull(Retro.parseStatus("""{"LastGameID":8,"RichPresenceMsg":"Desert Palace, 5 hearts"}""", 7))
        assertNull(Retro.parseStatus("""{"LastGameID":7,"RichPresenceMsg":null}""", 7))
    }

    @Test fun readsPlayedGames() {
        val recent = Retro.parseRecent("""[{"GameID":11332,"ConsoleName":"PlayStation","Title":"Final Fantasy Origins","NumPossibleAchievements":119,"AchievementsTotal":119,"NumAchieved":38}]""")
        assertEquals(RetroGame(11332, "Final Fantasy Origins", "PlayStation", 38, 119), recent.single())
        val done = Retro.parseCompletion(JSONObject("""{"Total":1,"Results":[{"GameID":5,"Title":"A","ConsoleName":"NES","MaxPossible":10,"NumAwarded":2}]}"""))
        assertEquals(RetroGame(5, "A", "NES", 2, 10), done.single())
    }

    @Test fun matchesPlayedGamesOnlyWhenSure() {
        val a = RetroGame(1, "Legend of Zelda, The: A Link to the Past", "SNES", 0, 1)
        val b = RetroGame(2, "Mega Man | Rockman", "NES", 0, 1)
        val c = RetroGame(3, "Mega Man", "Game Gear", 0, 1)
        assertEquals(a, Retro.match(Game("", "The Legend of Zelda - A Link to the Past"), listOf(a, b)))
        assertEquals(b, Retro.match(Game("", "Rockman"), listOf(a, b, c)))
        assertNull(Retro.match(Game("", "Mega Man"), listOf(a, b, c)))
    }

    @Test fun picksTheScanFromAnItem() {
        val files = """{"files":[{"name":"m_text.pdf","size":"5","source":"derivative"},{"name":"m.pdf","size":"900","source":"original"},{"name":"m_jp2.zip","size":"1"}]}"""
        assertEquals("m.pdf" to 900L, Manuals.pick(files))
        assertNull(Manuals.pick("""{"files":[{"name":"a.jpg"}]}"""))
        assertNull(Manuals.pick("{}"))
    }

    @Test fun searchesWithPlainWords() = assertEquals("legend of zelda link awakening dx", Manuals.words("The Legend of Zelda: Link's Awakening DX (USA)"))
}
