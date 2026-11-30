package com.gpo.yoin.data.echoes

import com.gpo.yoin.shared.echoes.EchoesDay
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private data class EchoesSnapshot(val day: EchoesDay, val computedAt: Long)

/**
 * 回响 / Echoes' day, precomputed: a minute past midnight (EchoesWork) and whenever what it reads changes, and
 * kept in a small file so Home shows today's echoes at once on a cold start, before the ledger and the library
 * are read again. Covers are kept as their storage keys; their URLs (a Subsonic one carries the server's auth)
 * are made when drawn, never written down.
 */
class EchoesSnapshotStore(
    private val file: File,
    private val repository: EchoesRepository,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()

    /** Today's day as kept, or null when the kept one isn't today's (or there is none). */
    suspend fun kept(): EchoesDay? = withContext(Dispatchers.IO) {
        val today = repository.today().toEchoDate()
        runCatching {
            file.takeIf { it.isFile }?.readText()?.let { json.decodeFromString(EchoesSnapshot.serializer(), it) }
        }.getOrNull()?.day?.takeIf { it.today == today }
    }

    /** Today's day computed again (local reads only) and kept. */
    suspend fun refresh(): EchoesDay = mutex.withLock {
        withContext(Dispatchers.IO) {
            val day = repository.day()
            runCatching {
                file.parentFile?.mkdirs()
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeText(json.encodeToString(EchoesSnapshot.serializer(), EchoesSnapshot(day, clock())))
                tmp.renameTo(file)
            }
            day
        }
    }
}
