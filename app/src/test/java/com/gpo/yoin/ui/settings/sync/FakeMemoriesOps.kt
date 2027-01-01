package com.gpo.yoin.ui.settings.sync

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.transfer.memories.ChoiceRecord
import com.gpo.yoin.data.transfer.memories.LeftRecord
import com.gpo.yoin.data.transfer.memories.MemorySource
import com.gpo.yoin.data.transfer.memories.MemoryTransfers
import com.gpo.yoin.data.transfer.memories.TransferParty
import com.gpo.yoin.data.transfer.memories.TransferPhase
import com.gpo.yoin.data.transfer.memories.TransferRecord
import com.gpo.yoin.data.transfer.memories.TransferRunState
import com.gpo.yoin.shared.portability.BackupAccount
import com.gpo.yoin.shared.portability.BackupManifest
import com.gpo.yoin.shared.portability.BackupSnapshotInfo
import com.gpo.yoin.shared.portability.BackupSource
import com.gpo.yoin.shared.portability.ExportSummary
import com.gpo.yoin.shared.portability.ImportAccountPlan
import com.gpo.yoin.shared.portability.ImportPlan
import com.gpo.yoin.shared.portability.ImportProfileOption
import com.gpo.yoin.shared.portability.ImportResult
import com.gpo.yoin.shared.portability.ImportTarget
import com.gpo.yoin.shared.portability.ParsedBackup
import com.gpo.yoin.shared.portability.memories.TransferAccount
import com.gpo.yoin.shared.sync.SyncEnvelope
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.flow.MutableStateFlow

/** In-memory [MemoriesOps]: answers what each test sets, records what was asked. */
class FakeMemoriesOps : MemoriesOps {
    val calls = mutableListOf<String>()

    var exportResult: Result<ExportSummary> = Result.success(TransferSamples.exportSummary())
    var readResult: Result<ImportPlan> = Result.success(TransferSamples.importPlan())
    var importResult: Result<ImportResult> = Result.success(ImportResult(emptyMap(), com.gpo.yoin.shared.portability.ImportCounts(), 0))
    var importedWith: Map<String, ImportTarget>? = null

    var sources: List<Pair<MemorySource, TransferAccount>> = TransferSamples.sources
    var activeProfile: String? = "am"
    val removedProfiles = mutableListOf<String>()

    override fun backupFileName(): String = "yoin-backup-2026-11-23.zip"

    override suspend fun export(out: OutputStream): ExportSummary {
        calls += "export"
        return exportResult.getOrThrow()
    }

    override suspend fun readBackup(input: InputStream): ImportPlan {
        calls += "readBackup"
        return readResult.getOrThrow()
    }

    override suspend fun import(plan: ImportPlan, choices: Map<String, ImportTarget>): ImportResult {
        calls += "import"
        importedWith = choices
        return importResult.getOrThrow()
    }

    override suspend fun transferSources(): List<Pair<MemorySource, TransferAccount>> = sources

    override fun activeProfileId(): String? = activeProfile

    override suspend fun removeProfile(profileId: String) {
        removedProfiles += profileId
    }
}

/** [MemoryTransfers] that does nothing but remember what was asked; tests set [state]. */
class FakeMemoryTransfers(initial: TransferRunState? = null) : MemoryTransfers {
    override val state = MutableStateFlow(initial)
    val calls = mutableListOf<String>()
    var settled: Map<String, ChoiceRecord>? = null

    override suspend fun restore() {
        calls += "restore"
    }

    override fun start(source: TransferAccount, target: TransferAccount) {
        calls += "start ${source.scope} ${target.scope}"
        state.value = TransferRunState(TransferRecord(TransferParty.of(source), TransferParty.of(target)))
    }

    override fun resume() {
        calls += "resume"
    }

    override fun stop() {
        calls += "stop"
    }

    override fun settle(picks: Map<String, ChoiceRecord>) {
        settled = picks
        state.value = state.value?.copy(settling = true)
    }

    override fun dismiss() {
        calls += "dismiss"
        state.value = null
    }
}

object TransferSamples {
    val navidrome = TransferAccount("s-nav", MediaId.PROVIDER_SUBSONIC, "mika", "music.home.arpa", "nav")
    val apple = TransferAccount("am-cn", MediaId.PROVIDER_APPLE_MUSIC, "Apple Music", null, "am")
    val spotifyOld = TransferAccount("sp-old", MediaId.PROVIDER_SPOTIFY, "mika.old", null, null)
    val spotify = TransferAccount("sp-mika", MediaId.PROVIDER_SPOTIFY, "Mika", null, "sp")

    val sources: List<Pair<MemorySource, TransferAccount>> = listOf(
        MemorySource.LocalProfile("nav") to navidrome,
        MemorySource.LocalProfile("am") to apple,
        MemorySource.LocalProfile("sp") to spotify,
        MemorySource.CloudAccount("sp-old") to spotifyOld,
    )

    /** A finished transfer from Spotify to Apple Music: one unsure between two, one not found. */
    fun done(vararg left: LeftRecord = arrayOf(unsure, missing), source: TransferAccount = spotify) = TransferRecord(
        source = TransferParty.of(source),
        target = TransferParty.of(apple),
        phase = TransferPhase.Done,
        total = 10,
        moved = 10 - left.size,
        unsure = left.count { it.choices.isNotEmpty() },
        notFound = left.count { it.choices.isEmpty() },
        left = left.toList(),
    )

    val missing = LeftRecord(album = false, provider = MediaId.PROVIDER_SPOTIFY, id = "t3", title = "Andromeda", artist = "Weyes Blood")

    val unsure = LeftRecord(
        album = false,
        provider = MediaId.PROVIDER_SPOTIFY,
        id = "t2",
        title = "Everyday",
        artist = "Weyes Blood",
        choices = listOf(
            ChoiceRecord(MediaId.PROVIDER_APPLE_MUSIC, "a2", "Everyday", "Weyes Blood"),
            ChoiceRecord(MediaId.PROVIDER_APPLE_MUSIC, "a3", "Everyday (Live)", "Weyes Blood"),
        ),
    )

    private val manifest = BackupManifest(
        exportedAt = 1_763_800_000_000L,
        source = BackupSource("google-drive", "d1", "Pixel 9 Pro", "0.6.3", 28),
        accounts = listOf(
            BackupAccount("s-nav", MediaId.PROVIDER_SUBSONIC, "mika", onDevice = true, counts = mapOf("song_note" to 3)),
            BackupAccount("sp-old", MediaId.PROVIDER_SPOTIFY, "mika.old", onDevice = false, counts = mapOf("song_note" to 5)),
            BackupAccount("am-gone", MediaId.PROVIDER_APPLE_MUSIC, "Apple Music", onDevice = false),
        ),
        snapshot = BackupSnapshotInfo(sha256 = "00", bytes = 10, records = 8, tombstones = 0),
    )

    fun exportSummary() = ExportSummary(manifest, readableFiles = 3, readFailures = emptyList())

    fun importPlan(): ImportPlan {
        val backup = ParsedBackup(
            manifest,
            SyncEnvelope(deviceId = "d1", deviceName = "Pixel 9 Pro", fileClass = "backup", writtenAt = 1L, appVersionCode = 28, records = emptyList()),
            readableFiles = 3,
        )
        return ImportPlan(
            backup = backup,
            accounts = listOf(
                ImportAccountPlan(
                    account = manifest.accounts[0],
                    counts = mapOf("song_note" to 3),
                    target = ImportTarget.IntoProfile("nav"),
                    sameAccount = true,
                    options = listOf(ImportProfileOption("nav", MediaId.PROVIDER_SUBSONIC, "mika")),
                    cloudOnlyPossible = true,
                ),
                ImportAccountPlan(
                    account = manifest.accounts[1],
                    counts = mapOf("song_note" to 5),
                    target = ImportTarget.CloudOnly,
                    sameAccount = false,
                    options = listOf(ImportProfileOption("sp", MediaId.PROVIDER_SPOTIFY, "Mika")),
                    cloudOnlyPossible = true,
                ),
                ImportAccountPlan(
                    account = manifest.accounts[2],
                    counts = emptyMap(),
                    target = ImportTarget.Skip,
                    sameAccount = false,
                    options = listOf(ImportProfileOption("am", MediaId.PROVIDER_APPLE_MUSIC, "Apple Music")),
                    cloudOnlyPossible = false,
                    wasPurged = true,
                ),
            ),
            globalCounts = mapOf("lyrics_translation" to 2),
        )
    }
}
