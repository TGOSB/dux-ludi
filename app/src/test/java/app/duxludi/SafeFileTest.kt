package app.duxludi

import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

class SafeFileTest {
    private val folder = Files.createTempDirectory("dux").toFile()

    @Test fun replacesAFile() {
        val file = File(folder, "a.json").apply { writeText("old") }
        SafeFile.write(file, "new")
        assertEquals("new", file.readText())
        assertEquals(listOf("a.json"), folder.list()!!.toList())
    }

    @Test fun keepsTheOldFileWhenTheNewOneCannotBeWritten() {
        val file = File(folder, "b.json").apply { writeText("old") }
        File(folder, "b.json.new/in-the-way").mkdirs()
        assertThrows(IOException::class.java) { SafeFile.write(file, "new") }
        assertEquals("old", file.readText())
    }

    @Test fun reportsMarksItDoesNotKnow() {
        // An unchecked exception here used to close the app each time the guide was opened.
        assertThrows(JSONException::class.java) { Mark.read("""[{"page":0,"shape":"STAR","color":1,"points":[0,0],"text":""}]""") }
        assertFalse(Mark.read("""[{"page":0,"shape":"PEN","color":1,"points":[0,0],"text":""}]""").isEmpty())
    }
}
