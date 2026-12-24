package app.duxludi

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenScraperTest {
    private fun covers(json: String) = ScreenScraper.parse(JSONObject(json))

    @Test fun takesTheAmericanFrontCover() {
        val found = covers("""{"response":{"jeux":[
            {"id":"3","noms":[{"region":"jp","text":"Sonic JP"},{"region":"us","text":"Sonic 2"}],"systeme":{"id":"1","text":"Megadrive"},"medias":[
                {"type":"ss","region":"us","url":"https://x/ss"},{"type":"box-2D","region":"jp","url":"https://x/jp"},{"type":"box-2D","region":"us","url":"https://x/us"},{"type":"box-2D-back","region":"us","url":"https://x/back"}]},
            {"id":"4","noms":[],"medias":[{"type":"wheel","region":"us","url":"https://x/w"}]},
            {"id":"5","noms":[{"region":"ss","text":"ZZZ(notgame):BIOS"}],"medias":[{"type":"box-2D","region":"us","url":"https://x/b"}]}]}}""")
        assertEquals(listOf("3-us|Sonic 2|Megadrive|https://x/us"), found.map { "${it.id}|${it.name}|${it.system}|${it.address}" })
    }

    @Test fun findsNothingInEmptyAnswers() {
        assertEquals(0, covers("""{"response":{"jeux":[{}]}}""").size)
        assertEquals(0, covers("""{"header":{}}""").size)
    }
}
