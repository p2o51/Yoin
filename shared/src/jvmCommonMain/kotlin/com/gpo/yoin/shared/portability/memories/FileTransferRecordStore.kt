package com.gpo.yoin.shared.portability.memories

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** The [TransferRecord]'s file (on Android in no_backup: it names accounts of this device). An unreadable one is none. */
class FileTransferRecordStore(private val file: () -> File) : TransferRecordStore {
    override fun read(): TransferRecord? = runCatching { TransferRecord.fromJson(file().readText()) }.getOrNull()

    override fun write(record: TransferRecord?) {
        runCatching {
            val to = file()
            if (record == null) {
                to.delete()
            } else {
                val fresh = File(to.path + ".new")
                fresh.writeText(record.toJson())
                // File.renameTo does not replace an existing file on Windows.
                Files.move(fresh.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        }
    }
}
