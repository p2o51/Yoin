package com.gpo.yoin.debug

import android.content.Context
import android.content.Intent
import androidx.room.Room
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.transfer.memories.RoomTransferSink
import com.gpo.yoin.shared.portability.memories.FileTransferRecordStore
import com.gpo.yoin.shared.portability.memories.FoundAlbum
import com.gpo.yoin.shared.portability.memories.FoundTrack
import com.gpo.yoin.shared.portability.memories.MemoryItems
import com.gpo.yoin.shared.portability.memories.MemorySource
import com.gpo.yoin.shared.portability.memories.MemoryTransferRunner
import com.gpo.yoin.shared.portability.memories.PauseReason
import com.gpo.yoin.shared.portability.memories.SourceNote
import com.gpo.yoin.shared.portability.memories.SourceRef
import com.gpo.yoin.shared.portability.memories.SourceTrackRating
import com.gpo.yoin.shared.portability.memories.TargetRef
import com.gpo.yoin.shared.portability.memories.TransferBackend
import com.gpo.yoin.shared.portability.memories.TransferCatalog
import com.gpo.yoin.shared.portability.memories.TransferInput
import com.gpo.yoin.shared.portability.memories.TransferLedger
import com.gpo.yoin.shared.portability.memories.TransferPause
import com.gpo.yoin.ui.settings.sync.MemoryTransferService
import com.gpo.yoin.ui.settings.sync.SyncRedoSamples
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay

/**
 * Debug-only: the real 转移 Memories run, service and Live Update over made-up Memories, a made-up catalogue that
 * answers slowly (and limits searches once), and a database in memory. Its record and ledger are files of their own,
 * so a killed run can be gone on with. No account, no service, none of the app's data.
 */
internal object DemoMemoryTransfers {
    private const val SONGS = 240
    private const val ANSWER_MS = 900L
    private const val LIMIT_AT = 110
    private const val LIMIT_MS = 9_000L

    private var made: MemoryTransferRunner? = null

    fun runner(context: Context): MemoryTransferRunner = made ?: make(context.applicationContext).also { made = it }

    private fun make(app: Context): MemoryTransferRunner {
        val page = Intent(app, CloudSyncScreenshotActivity::class.java).putExtra("screen", "xfer")
        lateinit var runner: MemoryTransferRunner
        runner = MemoryTransferRunner(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            backend = { Backend(app) },
            store = FileTransferRecordStore { File(app.cacheDir, "demo_transfer.json") },
            onRunning = { MemoryTransferService.start(app, runner, page) },
            io = Dispatchers.IO,
        )
        return runner
    }

    private fun ref(i: Int) = SourceRef("spotify", "s$i")

    private fun unsure(i: Int) = i % 23 == 7

    private fun missing(i: Int) = i % 31 == 11

    private fun title(i: Int) = "Song %03d".format(i)

    private fun items() = MemoryItems(
        songNotes = (0 until SONGS).map { i -> SourceNote("n$i", ref(i), "Note $i", 1_000L + i, 1_000L + i, title(i), "Artist", null) },
        trackRatings = (0 until SONGS step 2).map { i -> SourceTrackRating(ref(i), 8f, 1_000L + i) },
    )

    private class Backend(private val app: Context) : TransferBackend {
        override suspend fun open(source: MemorySource, targetProfileId: String, sourceScope: String?): TransferInput {
            val from = SyncRedoSamples.sources.first { it.first == source }.second
            val to = SyncRedoSamples.sources.first { it.second.localProfileId == targetProfileId }.second
            val db = Room.inMemoryDatabaseBuilder(app, YoinDatabase::class.java).build()
            db.profileDao().upsert(Profile(targetProfileId, to.provider, to.displayName, credentialsJson = "{}", createdAt = 1))
            val ledger = FileLedger(File(app.cacheDir, "demo_transfer_ledger_${from.scope}_${to.scope}.txt"))
            return TransferInput(
                source = from,
                target = to,
                items = items(),
                sourceKey = null,
                ledger = ledger.read(from.scope, targetProfileId),
                sink = RoomTransferSink(db, from, to, locked = { block -> block(ledger) }, clock = System::currentTimeMillis),
            )
        }

        override suspend fun <T> withCatalog(source: MemorySource, targetProfileId: String, block: suspend (TransferCatalog) -> T): T =
            block(Catalog())

        override fun onWritten() = Unit
    }

    private class Catalog : TransferCatalog {
        private var asked = 0

        override suspend fun searchTracks(query: String): List<FoundTrack> {
            delay(ANSWER_MS)
            if (++asked == LIMIT_AT) throw TransferPause(PauseReason.Limited, LIMIT_MS)
            val i = query.substringAfter("Song ").substringBefore(' ').toIntOrNull() ?: return emptyList()
            val name = title(i) + if (unsure(i)) " (Live)" else ""
            return if (missing(i)) emptyList() else listOf(FoundTrack(TargetRef(MediaId.PROVIDER_APPLE_MUSIC, "a$i"), name, "Artist"))
        }

        override suspend fun searchAlbums(query: String): List<FoundAlbum> = emptyList()
    }

    private class FileLedger(private val file: File) : TransferLedger {
        override suspend fun read(srcScope: String, dstProfileId: String): Map<String, String> =
            if (!file.exists()) emptyMap() else file.readLines().associate { it.substringBefore('\t') to it.substringAfter('\t') }

        override suspend fun write(srcScope: String, dstProfileId: String, entries: Map<String, String>) =
            file.appendText(entries.entries.joinToString("") { "${it.key}\t${it.value}\n" })
    }

    /** Forgets what earlier demos transferred. */
    fun reset(context: Context) {
        context.cacheDir.listFiles { f -> f.name.startsWith("demo_transfer") }?.forEach { it.delete() }
    }
}
