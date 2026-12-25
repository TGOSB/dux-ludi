package app.duxludi

import android.os.ParcelFileDescriptor
import me.zhanghai.android.libarchive.Archive
import me.zhanghai.android.libarchive.ArchiveEntry
import me.zhanghai.android.libarchive.ArchiveException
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

    /** Copies the pictures in [from] to the CBZ file [to], and returns how many there were. [alive] is called all along, and throws to stop. */
    fun repack(from: File, to: File, alive: () -> Unit): Int = ParcelFileDescriptor.open(from, ParcelFileDescriptor.MODE_READ_ONLY).use { input ->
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
                copy(archive, zip, Room(from.length(), { to.usableSpace }, alive))
            }
        } finally {
            Archive.readFree(archive)
        }
    }

    /** Names are only used to sort the pages, so a wrong guess about the letters does no harm. */
    private fun name(bytes: ByteArray) = bytes.toString(Charsets.UTF_8).let { if ('\uFFFD' in it) bytes.toString(Charsets.ISO_8859_1) else it }

    private fun copy(archive: Long, zip: ZipOutputStream, room: Room): Int {
        val names = HashSet<String>()
        val buffer = ByteBuffer.allocateDirect(128 * 1024)
        val bytes = ByteArray(buffer.capacity())
        val entry = ArchiveEntry.new1()
        try {
            while (true) {
                // libarchive also complains about small oddities, such as a name it can't convert. The page itself can still be fine.
                var complaint: ArchiveException? = null
                try {
                    if (Archive.readNextHeader2(archive, entry) == 0L) return names.size
                } catch (e: ArchiveException) {
                    complaint = e
                }
                val path = ArchiveEntry.pathnameUtf8(entry) ?: ArchiveEntry.pathname(entry)?.let(::name) ?: if (complaint == null) continue else throw complaint
                if (ArchiveEntry.filetype(entry) != ArchiveEntry.AE_IFREG || !PicturePages.isPicture(path) || path in names) {
                    room.skip(ArchiveEntry.size(entry))
                    // After a real failure this throws. Without it, the same failure would come back forever.
                    if (complaint != null) Archive.readDataSkip(archive)
                    continue
                }
                if (ArchiveEntry.isEncrypted(entry) || path.length > LONGEST_NAME) throw Unreadable(tr("This file could not be opened. It may be damaged or need a password."))
                names.add(path)
                zip.putNextEntry(ZipEntry(path))
                while (true) {
                    buffer.clear()
                    try {
                        Archive.readData(archive, buffer)
                    } catch (e: ArchiveException) {
                        throw complaint ?: e
                    }
                    buffer.flip()
                    val count = buffer.remaining()
                    if (count == 0) break
                    room.take(count)
                    buffer.get(bytes, 0, count)
                    zip.write(bytes, 0, count)
                }
                zip.closeEntry()
            }
        } finally {
            ArchiveEntry.free(entry)
        }
    }

    /** A ZIP file can't hold names of more than 65,535 bytes. */
    private const val LONGEST_NAME = 4096

    /** Stops an archive of [size] bytes that unpacks to something enormous before it fills the device. [free] tells how many bytes are left there. */
    class Room(size: Long, private val free: () -> Long, private val alive: () -> Unit) {
        /** Pictures hardly get smaller in an archive, so even 100 times its size is no real comic. */
        private val most = minOf(MOST, SMALL + size * 100)
        private var total = 0L
        private var unchecked = STEP

        /** Call before writing [count] bytes. */
        fun take(count: Int) {
            alive()
            add(count.toLong())
            unchecked += count
            if (unchecked < STEP) return
            unchecked = 0
            if (free() < KEEP) throw NoRoom()
        }

        /** Unpacking takes time even when nothing is written. */
        fun skip(size: Long) {
            alive()
            add(size.coerceAtLeast(0))
        }

        private fun add(size: Long) {
            if (size > most - total) throw Unreadable(tr("This file is too big to open"))
            total += size
        }

        companion object {
            const val MOST = 8L shl 30
            const val SMALL = 256L shl 20
            /** Android and other apps need some room too. */
            const val KEEP = 200L shl 20
            const val STEP = 16L shl 20
        }
    }
}
