package app.duxludi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.nio.charset.Charset

class AskTest {
    private val filler = List(60) { Passage("Part $it", "You walk along the road and fight some enemies near house number $it. ".repeat(12), it * 10f) }

    @Test fun findsThePassageThatAnswers() {
        val all = filler + Passage("Water Temple", "The hidden key lies under the central block.", 900f)
        val picked = Ask.choose("Where is the hidden key in the water temple?", all, 0f, 5000)
        assertTrue(picked.any { it.title == "Water Temple" })
        assertTrue(picked.sumOf { it.text.length } <= 5000)
        assertEquals(picked.sortedBy { it.position }, picked)
    }

    @Test fun includesTheSpotBeingRead() = assertTrue(Ask.choose("What do I do now?", filler, 305f, 3000).any { it.title == "Part 30" })

    @Test fun sendsShortGuidesWhole() = assertEquals(filler.take(3), Ask.choose("anything", filler.take(3), 0f))

    @Test fun splitsTextGuidesBySection() {
        val text = "INTRODUCTION\n============\n\nHello there reader of this guide.\n\nBOSS FIGHTS\n===========\n\nHit it with the sword three times.\n"
        val parts = Ask.passages(TextGuide(text))
        assertEquals(listOf("INTRODUCTION", "BOSS FIGHTS"), parts.map { it.title })
        assertEquals("Hit it with the sword three times.", parts[1].text)
    }

    @Test fun linksCitations() {
        val p = filler.take(3)
        assertEquals(listOf(p[1], p[0]), Ask.cited("Go left [2]. Then up [1, 2]. Ignore [9].", p))
    }

    private fun parts(json: String) = org.json.JSONArray(json).let { a -> List(a.length()) { a.getJSONObject(it) } }

    @Test fun readsClaudesAnswer() {
        assertEquals(Reply("Go left [1]."), Ask.readClaude(parts("""[{"type":"thinking","thinking":""},{"type":"text","text":"Go left [1]."}]""")))
        assertThrows(IOException::class.java) { Ask.readClaude(emptyList()) }
    }

    @Test fun readsAnswersFromTheWeb() {
        val reply = Ask.readClaude(parts("""[{"type":"text","text":"I'll search."},{"type":"server_tool_use","id":"a","name":"web_search","input":{"query":"x"}},
            {"type":"web_search_tool_result","tool_use_id":"a","content":[]},{"type":"text","text":"From the web: "},
            {"type":"text","text":"use the hookshot.","citations":[{"type":"web_search_result_location","url":"https://e.org/a","title":"A guide"},
            {"type":"web_search_result_location","url":"https://e.org/a","title":"A guide"},{"type":"web_search_result_location","url":"javascript:x","title":"No"}]}]"""))
        assertEquals(Reply("From the web: use the hookshot.", listOf(WebLink("A guide", "https://e.org/a"))), reply)
    }

    @Test fun readsGeminisAnswer() {
        fun read(json: String) = Ask.readGemini(org.json.JSONObject(json))
        assertEquals("Go left [1].", read("""{"candidates":[{"content":{"parts":[{"text":"Hmm","thought":true},{"text":"Go left "},{"text":"[1]."}],"role":"model"},"finishReason":"STOP"}]}"""))
        assertThrows(IOException::class.java) { read("""{"promptFeedback":{"blockReason":"SAFETY"}}""") }
        assertThrows(IOException::class.java) { read("""{"candidates":[{"finishReason":"MAX_TOKENS","content":{}}]}""") }
    }

    @Test fun completesServerAddresses() {
        assertEquals("http://pc:11434/v1/chat/completions", Ask.chatUrl("pc:11434"))
        assertEquals("https://x.example/api/v1/chat/completions", Ask.chatUrl("https://x.example/api/v1/"))
    }

    @Test fun readsJapaneseFiles() {
        val text = "攻略ガイドへようこそ。まず北の村に行きましょう。"
        for (name in listOf("windows-31j", "EUC-JP", "UTF-8")) assertEquals(text, TextGuide.decode(text.toByteArray(Charset.forName(name))))
        assertEquals("Pokémon café", TextGuide.decode("Pokémon café".toByteArray(Charset.forName("windows-1252"))))
    }
}
