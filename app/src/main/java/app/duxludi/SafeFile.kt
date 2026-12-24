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

    /** Removes downloads that were cut off when the app was closed. Until a file is complete it is called "import", and no guide points to it. */
    fun clearLeftovers(folder: File, before: Long) {
        folder.listFiles().orEmpty().filter { File(it, "import").let { f -> f.exists() && f.lastModified() < before } }.forEach { it.deleteRecursively() }
    }
}
