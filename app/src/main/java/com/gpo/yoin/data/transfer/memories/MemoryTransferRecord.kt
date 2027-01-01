package com.gpo.yoin.data.transfer.memories

import com.gpo.yoin.shared.portability.memories.LeftChoice
import com.gpo.yoin.shared.portability.memories.LeftItem
import com.gpo.yoin.shared.portability.memories.LeftKind
import com.gpo.yoin.shared.portability.memories.MatchStatus
import com.gpo.yoin.shared.portability.memories.PauseReason
import com.gpo.yoin.shared.portability.memories.SourceRef
import com.gpo.yoin.shared.portability.memories.TargetRef
import com.gpo.yoin.shared.portability.memories.TransferAccount
import com.gpo.yoin.shared.portability.memories.TransferProgress
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class TransferPhase {
    Running,

    /** Gave up for now, or stopped by the person: goes on with one tap. */
    Stopped,
    Done,
}

/** One side of a transfer, enough to name it and to open it again. */
@Serializable
data class TransferParty(
    val scope: String,
    val provider: String,
    val name: String,
    val profileId: String? = null,
) {
    /** Where its Memories are read from: this device's profile, or the cloud copy. */
    val memories: MemorySource get() = profileId?.let(MemorySource::LocalProfile) ?: MemorySource.CloudAccount(scope)

    companion object {
        fun of(account: TransferAccount) = TransferParty(account.scope, account.provider, account.displayName, account.localProfileId)
    }
}

/**
 * The last transfer as it stands, kept in a file so the page, the notification and the next start of the app find
 * it again. What was copied is in the ledger and the target account; this holds the count and what stayed behind.
 */
@Serializable
data class TransferRecord(
    val source: TransferParty,
    val target: TransferParty,
    val phase: TransferPhase = TransferPhase.Running,
    /** Why it [stopped][TransferPhase.Stopped]; null when the person stopped it. */
    val stoppedBy: PauseReason? = null,
    val total: Int = 0,
    val moved: Int = 0,
    val unsure: Int = 0,
    val notFound: Int = 0,
    val left: List<LeftRecord> = emptyList(),
) {
    val done: Int get() = moved + unsure + notFound

    /** What stays in the source account. */
    val stays: Int get() = total - moved

    fun with(progress: TransferProgress): TransferRecord = copy(
        total = progress.total,
        moved = progress.moved,
        unsure = progress.unsure,
        notFound = progress.notFound,
        left = progress.left.map(LeftRecord::of),
    )
}

/** A [LeftItem] as the file keeps it. */
@Serializable
data class LeftRecord(
    val album: Boolean,
    val provider: String,
    val id: String,
    val title: String? = null,
    val artist: String? = null,
    val durationSec: Int? = null,
    /** None: not found. */
    val choices: List<ChoiceRecord> = emptyList(),
) {
    val key: String get() = (if (album) "album:" else "track:") + "$provider:$id"

    fun toItem() = LeftItem(
        kind = if (album) LeftKind.Album else LeftKind.Track,
        ref = SourceRef(provider, id),
        status = if (choices.isEmpty()) MatchStatus.Unmatched else MatchStatus.Uncertain,
        title = title,
        artist = artist,
        durationSec = durationSec,
        choices = choices.map(ChoiceRecord::toChoice),
    )

    companion object {
        fun of(item: LeftItem) = LeftRecord(
            album = item.kind == LeftKind.Album,
            provider = item.ref.provider,
            id = item.ref.id,
            title = item.title,
            artist = item.artist,
            durationSec = item.durationSec,
            choices = item.choices.map {
                ChoiceRecord(it.ref.provider, it.ref.id, it.title, it.artist, it.album, it.albumId, it.durationSec)
            },
        )
    }
}

@Serializable
data class ChoiceRecord(
    val provider: String,
    val id: String,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val albumId: String? = null,
    val durationSec: Int? = null,
) {
    fun toChoice() = LeftChoice(TargetRef(provider, id), title, artist, album, albumId, durationSec)
}

/** The [TransferRecord]'s file (in no_backup: it names accounts of this device). An unreadable one is none. */
class TransferRecordStore(private val file: () -> File) {
    fun read(): TransferRecord? = runCatching { json.decodeFromString<TransferRecord>(file().readText()) }.getOrNull()

    fun write(record: TransferRecord?) {
        runCatching {
            val to = file()
            if (record == null) {
                to.delete()
            } else {
                val fresh = File(to.path + ".new")
                fresh.writeText(json.encodeToString(TransferRecord.serializer(), record))
                fresh.renameTo(to)
            }
        }
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}
