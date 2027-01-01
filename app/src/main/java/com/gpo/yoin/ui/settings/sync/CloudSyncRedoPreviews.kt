package com.gpo.yoin.ui.settings.sync

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.transfer.memories.ChoiceRecord
import com.gpo.yoin.data.transfer.memories.LeftRecord
import com.gpo.yoin.data.transfer.memories.MemorySource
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
import com.gpo.yoin.shared.portability.ImportCounts
import com.gpo.yoin.shared.portability.ImportPlan
import com.gpo.yoin.shared.portability.ImportProfileOption
import com.gpo.yoin.shared.portability.ImportResult
import com.gpo.yoin.shared.portability.ImportTarget
import com.gpo.yoin.shared.portability.ParsedBackup
import com.gpo.yoin.shared.portability.memories.PauseReason
import com.gpo.yoin.shared.portability.memories.TransferAccount
import com.gpo.yoin.shared.sync.SyncEnvelope
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.delay

/*
 * Sample states for the redone Cloud sync pages (the prototype's fictional library: artifacts/sync-proto/data.js),
 * shared by the @Preview functions below, the debug screenshot harness and [PreviewMemoriesOps].
 */
object SyncRedoSamples {
    private const val Day = 24 * 60 * 60 * 1000L

    val navidrome = TransferAccount("s-nav", MediaId.PROVIDER_SUBSONIC, "mika", "music.home.arpa", "nav")
    val spotify = TransferAccount("sp-mika", MediaId.PROVIDER_SPOTIFY, "Mika", null, "sp")
    val apple = TransferAccount("am-cn", MediaId.PROVIDER_APPLE_MUSIC, "Apple Music", null, "am")
    val spotifyOld = TransferAccount("sp-old", MediaId.PROVIDER_SPOTIFY, "mika.old", null, null)
    val appleUs = TransferAccount("am-us", MediaId.PROVIDER_APPLE_MUSIC, "Apple Music", null, null)

    val sources: List<Pair<MemorySource, TransferAccount>> = listOf(
        MemorySource.LocalProfile("nav") to navidrome,
        MemorySource.LocalProfile("sp") to spotify,
        MemorySource.LocalProfile("am") to apple,
        MemorySource.CloudAccount("sp-old") to spotifyOld,
        MemorySource.CloudAccount("am-us") to appleUs,
    )

    fun accounts(): List<TransferAccountUi> = sources.map { (source, account) ->
        TransferAccountUi(
            key = TransferViewModel.keyOf(source),
            source = source,
            account = account,
            counts = CloudSyncSamples.summary.scopes[account.scope],
            cloudOnly = source is MemorySource.CloudAccount,
            fromDevice = CloudSyncSamples.protoCloudOnly.firstOrNull { it.syncProfileId == account.scope }?.fromDeviceName,
        )
    }

    private fun choice(id: String, title: String, artist: String, album: String, seconds: Int) =
        ChoiceRecord(MediaId.PROVIDER_APPLE_MUSIC, id, title, artist, album, null, seconds)

    private fun left(id: String, title: String, artist: String, vararg choices: ChoiceRecord, album: Boolean = false) =
        LeftRecord(album, MediaId.PROVIDER_SPOTIFY, id, title, artist, null, choices.toList())

    /** What the sample run couldn't settle: three unsure songs, an unsure album, two not found. */
    private val leftBehind = listOf(
        left("t4", "关不住", "伊能静", choice("c41", "关不住", "伊能静", "关不住", 246), choice("c42", "关不住 (Live)", "伊能静", "2003 演唱会", 271)), // i18n-allow: sample data or a symbol around data
        left(
            "t5",
            "Heaven or Las Vegas",
            "Cocteau Twins",
            choice("c51", "Heaven or Las Vegas (Remastered 2014)", "Cocteau Twins", "Heaven or Las Vegas", 298),
            choice("c52", "Heaven or Las Vegas", "Cocteau Twins", "Stars and Topsoil", 297),
        ),
        left("t6", "当我醒来", "Tuno桐音", choice("c61", "当我醒来", "Tuno桐音", "南北寻光", 241)), // i18n-allow: sample data or a symbol around data
        left(
            "al2",
            "Titanic Rising",
            "Weyes Blood",
            ChoiceRecord(MediaId.PROVIDER_APPLE_MUSIC, "cal2", "Titanic Rising", "Weyes Blood"),
            ChoiceRecord(MediaId.PROVIDER_APPLE_MUSIC, "cal3", "Titanic Rising (Deluxe)", "Weyes Blood"),
            album = true,
        ),
        left("t7", "蜉蝣玉響嗚呼哀哉 (demo)", "PostmodernHippie"), // i18n-allow: sample data or a symbol around data
        left("t8", "南北寻光 (Live at 家里)", "Tuno桐音"), // i18n-allow: sample data or a symbol around data
    )

    /** The page on [step], from [sourceKey] to [targetKey], with [done] of the sample's 428 Memories through. */
    fun transfer(
        step: TransferStep,
        sourceKey: String? = "local:sp",
        targetKey: String? = "local:am",
        done: Int = 263,
        waiting: PauseReason? = null,
        stoppedBy: PauseReason? = PauseReason.Limited,
        allMoved: Boolean = false,
    ): TransferUiState {
        val accounts = accounts().filterNot { it.cloudOnly }
        val source = accounts.firstOrNull { it.key == sourceKey }?.account ?: spotify
        val target = accounts.firstOrNull { it.key == targetKey }?.account ?: apple
        val finished = step == TransferStep.Done || step == TransferStep.Review
        val left = if (finished && !allMoved) leftBehind else emptyList()
        val record = TransferRecord(
            source = TransferParty.of(source),
            target = TransferParty.of(target),
            phase = when (step) {
                TransferStep.Stopped -> TransferPhase.Stopped
                TransferStep.Done, TransferStep.Review -> TransferPhase.Done
                else -> TransferPhase.Running
            },
            stoppedBy = stoppedBy.takeIf { step == TransferStep.Stopped },
            total = SampleTotal,
            moved = if (finished) SampleTotal - left.size else done - done / 24 - done / 40,
            unsure = if (finished) left.count { it.choices.isNotEmpty() } else done / 24,
            notFound = if (finished) left.count { it.choices.isEmpty() } else done / 40,
            left = left,
        )
        return TransferUiState(
            step = step,
            accounts = accounts,
            sourceKey = sourceKey,
            targetKey = targetKey,
            paired = sourceKey != null && targetKey != null,
            run = TransferRunState(record, waiting).takeIf { step != TransferStep.Choose && step != TransferStep.Loading },
            rows = leftRowsOf(left),
            cloudSyncOn = true,
        )
    }

    private const val SampleTotal = 428

    private val manifest = BackupManifest(
        exportedAt = 1_763_818_800_000L,
        source = BackupSource("google-drive", "d1", "Pixel 9 Pro", "0.6.3", 28),
        accounts = listOf(
            BackupAccount("s-nav", MediaId.PROVIDER_SUBSONIC, "mika", hint = "mika @ music.home.arpa", onDevice = true,
                counts = mapOf("song_note" to 128, "album_rating" to 43, "track_rating" to 89), readableDir = "readable/subsonic-mika@music.home.arpa/"),
            BackupAccount("sp-old", MediaId.PROVIDER_SPOTIFY, "mika.old", onDevice = false,
                counts = mapOf("song_note" to 212, "album_rating" to 58, "track_rating" to 176), readableDir = "readable/spotify-mika.old/"),
            BackupAccount("am-us", MediaId.PROVIDER_APPLE_MUSIC, "Apple Music", onDevice = false,
                counts = mapOf("song_note" to 18, "album_review" to 9), readableDir = "readable/applemusic-us/"),
        ),
        globalCounts = mapOf("playlist_backup" to 4, "lyrics_translation" to 212, "song_about" to 37),
        snapshot = BackupSnapshotInfo(sha256 = "3b7c0d5e", bytes = 1_148_213, records = 900, tombstones = 3),
    )

    fun exportSummary() = ExportSummary(manifest, readableFiles = 136, readFailures = emptyList())

    fun importPlan(): ImportPlan = ImportPlan(
        backup = ParsedBackup(
            manifest,
            SyncEnvelope(deviceId = "d1", deviceName = "Pixel 9 Pro", fileClass = "backup", writtenAt = 1L, appVersionCode = 28, records = emptyList()),
            readableFiles = 136,
        ),
        accounts = listOf(
            ImportAccountPlan(manifest.accounts[0], manifest.accounts[0].counts, ImportTarget.IntoProfile("nav"), true,
                listOf(ImportProfileOption("nav", MediaId.PROVIDER_SUBSONIC, "mika")), cloudOnlyPossible = true),
            ImportAccountPlan(manifest.accounts[1], manifest.accounts[1].counts, ImportTarget.CloudOnly, false,
                listOf(ImportProfileOption("sp", MediaId.PROVIDER_SPOTIFY, "Mika")), cloudOnlyPossible = true),
            ImportAccountPlan(manifest.accounts[2], manifest.accounts[2].counts, ImportTarget.Skip, false,
                listOf(ImportProfileOption("am", MediaId.PROVIDER_APPLE_MUSIC, "Apple Music")), cloudOnlyPossible = false, wasPurged = true),
        ),
        globalCounts = manifest.globalCounts,
    )

    fun importReview() = BackupUiState.Review(
        fileName = "yoin-backup-2026-11-22.zip",
        plan = importPlan(),
        choices = importPlan().accounts.associate { it.account.scope to it.target },
        intoCloud = true,
    )

    fun imported() = BackupUiState.Imported(
        importReview(),
        ImportResult(
            byScope = mapOf("s-nav" to ImportCounts(written = 14, unchanged = 240)),
            global = ImportCounts(written = 3, unchanged = 250),
            cloudOnlyMerged = 0,
        ),
    )
}

/** [MemoriesOps] over [SyncRedoSamples] with short pauses, for the debug harness's live flow. Writes nothing. */
class PreviewMemoriesOps : MemoriesOps {
    override fun backupFileName(): String = "yoin-backup-2026-11-22.zip"

    override suspend fun export(out: OutputStream) = SyncRedoSamples.exportSummary().also { delay(1200) }

    override suspend fun readBackup(input: InputStream) = SyncRedoSamples.importPlan().also { delay(900) }

    override suspend fun import(plan: ImportPlan, choices: Map<String, ImportTarget>) =
        SyncRedoSamples.imported().result.also { delay(1200) }

    override suspend fun transferSources() = SyncRedoSamples.sources

    override fun activeProfileId(): String = "am"

    override suspend fun removeProfile(profileId: String) = Unit
}

// ── Previews ─────────────────────────────────────────────────────────

private const val PreviewNow = 1_791_115_200_000L

@Preview(name = "Cloud sync (redo)", showBackground = true, heightDp = 2000)
@Composable
private fun CloudSyncRedoPreview() {
    YoinTheme {
        CloudSyncContent(
            state = CloudSyncSamples.proto(PreviewNow),
            onBackClick = {},
            now = PreviewNow,
            summary = CloudSyncSamples.summary,
            files = CloudSyncSamples.files(PreviewNow),
        )
    }
}

@Preview(name = "All files", showBackground = true, heightDp = 1100)
@Composable
private fun CloudFilesPreview() {
    YoinTheme { CloudFilesPage(CloudDataLoad.Ready(CloudSyncSamples.files(PreviewNow)), PreviewNow, {}, {}, {}) }
}

@Preview(name = "Account cloud data", showBackground = true, heightDp = 1300)
@Composable
private fun CloudAccountPreview() {
    YoinTheme {
        CloudAccountPage(
            account = CloudSyncSamples.protoCloudOnly.first().toRef(),
            content = CloudDataLoad.Ready(CloudSyncSamples.accountContent(PreviewNow)),
            counts = CloudSyncSamples.summary.scopes["sp-old"],
            removing = false,
            now = PreviewNow,
            onBack = {},
            onTransfer = {},
            onRemove = {},
        )
    }
}

@Preview(name = "Global data", showBackground = true, heightDp = 1000)
@Composable
private fun CloudGlobalPreview() {
    YoinTheme { CloudGlobalPage(CloudDataLoad.Ready(CloudSyncSamples.globalContent(PreviewNow)), PreviewNow, {}) }
}

@Preview(name = "Sync location", showBackground = true, heightDp = 1300)
@Composable
private fun SyncLocationPreview() {
    YoinTheme { SyncLocationPage(account = "mika.demo@gmail.com", onBack = {}) }
}

@Preview(name = "Export done", showBackground = true, heightDp = 1500)
@Composable
private fun ExportDonePreview() {
    YoinTheme {
        BackupPage(
            BackupUiState.Exported("yoin-backup-2026-11-22.zip", SyncRedoSamples.exportSummary(), 486 * 1024L),
            {},
            { _, _ -> },
            {},
            {},
        )
    }
}

@Preview(name = "Import review", showBackground = true, heightDp = 1800)
@Composable
private fun ImportReviewPreview() {
    YoinTheme { BackupPage(SyncRedoSamples.importReview(), {}, { _, _ -> }, {}, {}) }
}

@Preview(name = "Import done", showBackground = true, heightDp = 900)
@Composable
private fun ImportDonePreview() {
    YoinTheme { BackupPage(SyncRedoSamples.imported(), {}, { _, _ -> }, {}, {}) }
}

@Preview(name = "Transfer: pair", showBackground = true, heightDp = 900)
@Composable
private fun TransferPairPreview() {
    YoinTheme { TransferFlow(SyncRedoSamples.transfer(TransferStep.Choose), {}, TransferActions()) }
}

@Preview(name = "Transfer: lists", showBackground = true, heightDp = 1500)
@Composable
private fun TransferListsPreview() {
    YoinTheme { TransferFlow(SyncRedoSamples.transfer(TransferStep.Choose, sourceKey = null), {}, TransferActions()) }
}

@Preview(name = "Transfer: running", showBackground = true, heightDp = 900)
@Composable
private fun TransferRunningPreview() {
    YoinTheme { TransferFlow(SyncRedoSamples.transfer(TransferStep.Running, waiting = PauseReason.Limited), {}, TransferActions()) }
}

@Preview(name = "Transfer: stopped", showBackground = true, heightDp = 900)
@Composable
private fun TransferStoppedPreview() {
    YoinTheme { TransferFlow(SyncRedoSamples.transfer(TransferStep.Stopped), {}, TransferActions()) }
}

@Preview(name = "Transfer: done", showBackground = true, heightDp = 1000)
@Composable
private fun TransferDonePreview() {
    YoinTheme { TransferFlow(SyncRedoSamples.transfer(TransferStep.Done), {}, TransferActions()) }
}

@Preview(name = "Transfer: review", showBackground = true, heightDp = 1400)
@Composable
private fun TransferReviewPreview() {
    YoinTheme { TransferFlow(SyncRedoSamples.transfer(TransferStep.Review), {}, TransferActions()) }
}
