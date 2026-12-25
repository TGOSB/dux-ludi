package app.duxludi

import android.os.ParcelFileDescriptor
import me.zhanghai.android.libarchive.Archive
import me.zhanghai.android.libarchive.ArchiveEntry
import java.io.File
import java.nio.ByteBuffer
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Turns comics that aren't ZIP files (CBR, CB7 and CBT) into CBZ, which the reader opens page by page. */
object Comics {
    private val RAR = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07)
    private val SEVEN = byteArrayOf(0x37, 0x7A, 0xBC.toByte(), 0xAF.toByte(), 0x27, 0x1C)

    /** Whether a file that starts with [head] is a RAR, 7z or TAR file. TAR has its mark at byte 257. */
    fun packed(head: ByteArray): Boolean {
        fun has(mark: ByteArray, at: Int) = head.size >= at + mark.size && mark.indices.all { head[at + it] == mark[it] }
        return has(RAR, 0) || has(SEVEN, 0) || has("ustar".toByteArray(), 257)
    }

    /** Copies the pictures in [from] to the CBZ file [to], and returns how many there were. */
    fun repack(from: File, to: File): Int = ParcelFileDescriptor.open(from, ParcelFileDescriptor.MODE_READ_ONLY).use { input ->
        val archive = Archive.readNew()
        try {
            Archive.setCharset(archive, "UTF-8".toByteArray()) // Or names with accents or Japanese letters fail.
            Archive.readSupportFormatRar(archive)
            Archive.readSupportFormatRar5(archive)
            Archive.readSupportFormat7zip(archive)
            Archive.readSupportFormatTar(archive)
            Archive.readSupportFilterNone(archive)
            Archive.readOpenFd(archive, input.fd, 64 * 1024)
            ZipOutputStream(to.outputStream().buffered()).use { zip ->
                zip.setLevel(0) // Pictures don't get smaller, and this is quick.
                copy(archive, zip)
            }
        } finally {
            Archive.readFree(archive)
        }
    }

    /** Names are only used to sort the pages, so a wrong guess about the letters does no harm. */
    private fun name(bytes: ByteArray) = bytes.toString(Charsets.UTF_8).let { if ('\uFFFD' in it) bytes.toString(Charsets.ISO_8859_1) else it }

    private fun copy(archive: Long, zip: ZipOutputStream): Int {
        val names = HashSet<String>()
        val buffer = ByteBuffer.allocateDirect(128 * 1024)
        val bytes = ByteArray(buffer.capacity())
        while (true) {
            val entry = Archive.readNextHeader(archive)
            if (entry == 0L) return names.size
            val path = ArchiveEntry.pathnameUtf8(entry) ?: ArchiveEntry.pathname(entry)?.let(::name) ?: continue
            if (ArchiveEntry.filetype(entry) != ArchiveEntry.AE_IFREG || !PicturePages.isPicture(path) || !names.add(path)) continue
            if (ArchiveEntry.isEncrypted(entry)) throw Unreadable(tr("This file could not be opened. It may be damaged or need a password."))
            zip.putNextEntry(ZipEntry(path))
            while (true) {
                buffer.clear()
                Archive.readData(archive, buffer)
                buffer.flip()
                val count = buffer.remaining()
                if (count == 0) break
                buffer.get(bytes, 0, count)
                zip.write(bytes, 0, count)
            }
            zip.closeEntry()
        }
    }
}
