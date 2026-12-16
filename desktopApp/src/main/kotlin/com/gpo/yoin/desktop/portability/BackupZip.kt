package com.gpo.yoin.desktop.portability

import com.gpo.yoin.shared.portability.BackupExportFiles
import com.gpo.yoin.shared.portability.BackupFormat
import com.gpo.yoin.shared.portability.BackupParser
import com.gpo.yoin.shared.portability.BackupReadException
import com.gpo.yoin.shared.portability.ParsedBackup
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * The backup zip ([BackupFormat]) on the desktop: Android's `BackupWriter` / `BackupReader` (and iOS `BackupZip`), entry
 * for entry, so a file made on any of them opens on the others. What goes into each entry is :shared's
 * ([com.gpo.yoin.shared.portability.BackupExport]); the checks on what comes out are :shared's ([BackupParser]).
 */
object DesktopBackupZip {
    /** Writes [files] to [out] (finished, not closed): the manifest, the snapshot, then the readable Markdown, UTF-8. */
    fun write(files: BackupExportFiles, out: OutputStream) {
        val zip = ZipOutputStream(out)
        zip.putNextEntry(ZipEntry(BackupFormat.MANIFEST_PATH))
        zip.write(files.manifestBytes)
        zip.closeEntry()
        zip.putNextEntry(ZipEntry(BackupFormat.SNAPSHOT_PATH))
        zip.write(files.snapshotBytes)
        zip.closeEntry()
        for (file in files.readable) {
            zip.putNextEntry(ZipEntry(file.path))
            zip.write(file.text.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        zip.finish()
        zip.flush()
    }

    /** Reads and checks a backup from [input] (the caller closes it). @throws BackupReadException */
    fun read(input: InputStream): ParsedBackup {
        var manifest: ByteArray? = null
        var snapshot: ByteArray? = null
        var readable = 0
        var entries = 0
        try {
            val zip = ZipInputStream(input)
            while (true) {
                val entry = zip.nextEntry ?: break
                entries++
                when {
                    entry.isDirectory -> Unit
                    entry.name == BackupFormat.MANIFEST_PATH -> manifest = zip.readLimited(BackupFormat.MAX_MANIFEST_BYTES)
                    entry.name == BackupFormat.SNAPSHOT_PATH -> snapshot = zip.readLimited(BackupFormat.MAX_SNAPSHOT_BYTES)
                    entry.name.startsWith(BackupFormat.READABLE_DIR) -> readable++
                }
                zip.closeEntry()
            }
        } catch (e: ZipException) {
            throw BackupReadException.NotABackup("Not a zip file")
        } catch (e: IOException) {
            throw BackupReadException.Corrupt("Couldn't read the backup", e)
        }
        // ZipInputStream reads any other file as a zip with no entries: that is "not a backup", not a damaged one.
        if (entries == 0) throw BackupReadException.NotABackup("Not a zip file")
        return BackupParser.parse(manifest, snapshot, readable)
    }

    private fun InputStream.readLimited(limit: Long): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = read(buffer)
            if (n < 0) break
            total += n
            if (total > limit) throw BackupReadException.Corrupt("Backup entry larger than $limit bytes")
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }
}
