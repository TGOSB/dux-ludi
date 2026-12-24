package app.duxludi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.nio.charset.Charset

class ImporterTest {
    @Test fun readsPagesInTheirOwnEncoding() {
        fun page(name: String, text: String) = "<html><head><meta charset=\"$name\"></head><p>$text</p>"
        val russian = page("windows-1251", "Прохождение")
        assertEquals(russian, Importer.decodePage(russian.toByteArray(Charset.forName("windows-1251"))))
        val utf = page("utf-8", "Pokémon ゼルダ")
        assertEquals(utf, Importer.decodePage(utf.toByteArray()))
        // Pages saved again as UTF-8 often still name the old encoding.
        val moved = page("windows-1252", "Pokémon")
        assertEquals(moved, Importer.decodePage(moved.toByteArray()))
        val odd = page("no-such-thing", "Pokémon")
        assertEquals(odd, Importer.decodePage(odd.toByteArray(Charsets.ISO_8859_1)))
    }

    @Test fun knowsHomeNetworks() {
        assertTrue(Ask.isHomeIpv6(InetAddress.getByName("fd12:3456::1").address))
        assertFalse(Ask.isHomeIpv6(InetAddress.getByName("2606:4700::1").address))
        assertFalse(Ask.isHomeIpv6(InetAddress.getByName("192.168.1.2").address))
    }

    @Test fun countsTailscaleAsHome() {
        assertTrue(Ask.isLocal("100.101.2.3"))
        assertTrue(Ask.isLocal("192.168.0.10"))
        assertFalse(Ask.isLocal("100.20.2.3"))
        assertFalse(Ask.isLocal("8.8.8.8"))
    }
}
