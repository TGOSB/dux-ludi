package app.duxludi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SaverTest {
    private fun page(url: String, body: String, title: String = "T", images: List<String> = emptyList()) =
        Capture(url, title, "html", body, images, emptyList())

    @Test fun findsThePagesOfAGuide() {
        val here = "https://gamefaqs.gamespot.com/snes/1-game/faqs/123"
        val links = listOf(
            "$here?page=0", "$here?page=1#section4", "$here?page=1", "$here?page=2", "$here?print=1",
            "https://gamefaqs.gamespot.com/snes/1-game/faqs/456", "https://gamefaqs.gamespot.com/snes/1-game", "https://example.com/",
        )
        assertEquals(listOf("$here?page=0", "$here?page=1", "$here?page=2"), GuideAddress.parts(here, links))
    }

    @Test fun followsWikiSubpagesButNotOtherGames() {
        val here = "https://strategywiki.org/wiki/Game_A"
        val links = listOf("$here/Walkthrough", "$here/Items#Swords", "https://strategywiki.org/wiki/Game_Around", "$here?action=edit")
        assertEquals(listOf(here, "$here/Walkthrough", "$here/Items"), GuideAddress.parts(here, links))
    }

    @Test fun unknownSitesDoNotPullInTheWholeSite() {
        val links = listOf("https://blog.example/post/other", "https://blog.example/post?page=2", "https://blog.example/")
        assertEquals(listOf("https://blog.example/post", "https://blog.example/post?page=2"), GuideAddress.parts("https://blog.example/post", links))
        assertEquals(1, GuideAddress.parts("https://blog.example/", listOf("https://blog.example/a", "https://blog.example/b")).size)
    }

    @Test fun joinsPagesAndKeepsLinksWorking() {
        val a = "https://x.test/g?page=1"
        val b = "https://x.test/g?page=2"
        val (html, images) = Saver.combine(listOf(
            page(a, "<h2>One</h2><a href=\"$b#boss\">Boss</a><a href=\"$b\">Next</a><img src=\"dux-img:0\">", images = listOf("https://x.test/i.png")),
            page(b, "<p id=\"boss\">Hi</p><img src=\"dux-img:0\"><a href=\"https://else.test/\">out</a>", "Two & more", listOf("https://x.test/i.png")),
        ))
        assertTrue(html.contains("href=\"#boss\"") && html.contains("href=\"#dux-page-1\""))
        assertTrue(html.contains("<h1>Two &amp; more</h1>"))
        assertTrue(html.contains("href=\"https://else.test/\""))
        assertFalse(html.contains("dux-img"))
        assertEquals(1, images.size)
    }

    @Test fun ordersComicPagesNaturally() {
        assertEquals(listOf("p1.png", "p2.png", "p10.png"), listOf("p10.png", "p2.png", "p1.png").sortedWith(PicturePages::naturalOrder))
    }

    @Test fun ignoresShareAndReplyLinks() {
        val here = "https://blog.example/post"
        assertEquals(listOf(here), GuideAddress.parts(here, listOf("$here?share=twitter", "$here/?replytocom=12", "$here/")))
        assertTrue(GuideAddress.same("https://www.x.test/g?page=0#a", "https://x.test/g/"))
        assertFalse(GuideAddress.same("https://x.test/g?page=1", "https://x.test/g"))
    }

    @Test fun keepsAnchorsOfDifferentChaptersApart() {
        val a = "https://x.test/a"
        val b = "https://x.test/b"
        val (html, _) = Saver.combine(listOf(
            page(a, "<h2 id=\"Items\">1</h2><a href=\"$b#Items\">b</a><a href=\"#Items\">a</a>"),
            page(b, "<h2 id=\"Items\">2</h2><a href=\"#Items\">own</a><a href=\"$a#Items\">back</a>"),
        ))
        assertTrue(html.contains("<a href=\"#Items-dux-1\">b</a><a href=\"#Items\">a</a>"))
        assertTrue(html.contains("<h2 id=\"Items-dux-1\">2</h2><a href=\"#Items-dux-1\">own</a><a href=\"#Items\">back</a>"))
        val (later, _) = Saver.combine(listOf(page(b, "<h2 id=\"Items\">3</h2>")), 2, "p2-", setOf("Items"))
        assertTrue(later.contains("id=\"Items-dux-2\""))
    }

    @Test fun readsWhatScriptsReturn() {
        assertEquals("[]", Saver.answer("\"[]\""))
        assertEquals(null, Saver.answer("null"))
        assertEquals(null, Saver.answer(null))
    }
}
