package app.duxludi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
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

    @Test fun stopsComicsThatWouldFillTheDevice() {
        var free = 1L shl 40
        var active = true
        fun room(size: Long = 1L shl 30) = Comics.Room(size, { free }) { check(active) }
        assertThrows(Unreadable::class.java) { room().skip(Long.MAX_VALUE) }
        val slow = room()
        assertThrows(Unreadable::class.java) { while (true) slow.take(1 shl 30) }
        assertThrows(Unreadable::class.java) { room(600).take(300 shl 20) }
        room(20 shl 20).take(300 shl 20)
        room().skip(-1) // Not every archive says how big its files are.
        val full = room()
        full.take(1)
        free = 0
        assertThrows(NoRoom::class.java) { repeat(200) { full.take(128 * 1024) } }
        active = false
        assertThrows(IllegalStateException::class.java) { full.skip(0) }
    }

    @Test fun skipsHiddenMacFiles() {
        assertTrue(PicturePages.isPicture("Map/Page 1.JPG"))
        assertFalse(PicturePages.isPicture("Map/._Page 1.JPG"))
        assertFalse(PicturePages.isPicture("__MACOSX/Map/Page 1.jpg"))
    }

    @Test fun damagedZipIsUnreadable() {
        val file = java.io.File.createTempFile("guide", null)
        file.writeBytes("PK\u0003\u0004 cut off".toByteArray())
        assertThrows(Unreadable::class.java) { Importer.fromFile(file, "a.cbz", null, "1", "g") }
        file.delete()
    }
}
