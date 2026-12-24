package app.duxludi

import java.io.File
import java.io.IOException

/** Replaces files so that a crash, a full disk or an empty battery leaves the old version or the new one, never half of one. */
object SafeFile {
    fun write(file: File, text: String) {
        val temp = File(file.path + ".new")
        try {
            temp.outputStream().use { out ->
                out.write(text.toByteArray())
                out.fd.sync()
            }
            if (!temp.renameTo(file)) throw IOException("Could not replace ${file.name}")
        } catch (e: IOException) {
            temp.delete()
            throw e
        }
    }
}
