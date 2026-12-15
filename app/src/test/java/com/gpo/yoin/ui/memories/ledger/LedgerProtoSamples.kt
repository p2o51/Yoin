package com.gpo.yoin.ui.memories.ledger

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.gpo.yoin.data.memory.MemoryGridScale
import com.gpo.yoin.data.memory.buildMemoryGrid
import com.gpo.yoin.data.memory.memoryLedgerStats
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.profile.ProviderKind
import com.gpo.yoin.shared.memory.MemoryLedgerAlbum
import com.gpo.yoin.shared.memory.MemoryLedgerEntry
import com.gpo.yoin.shared.memory.MemoryLedgerKind
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

/*
 * YOI-96 prototype data: a listener's last five months of memories, mixed Chinese, English and Japanese, long
 * and short notes, a title the listener gave and titles only Yoin gave, a song note whose album Yoin never
 * learned, scores without an album. Covers are real album art read from [coversDir] (`<name>-512.png`).
 */

internal object LedgerProtoSamples {
    val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    val today: LocalDate = LocalDate.of(2026, 12, 15)

    private class Sample(val cover: String, val name: String, val artist: String) {
        val album = MemoryLedgerAlbum(
            profileId = "me",
            provider = MediaId.PROVIDER_SUBSONIC,
            albumId = "al-$cover",
            name = name,
            artist = artist,
            coverKey = null,
        )
    }

    private val illit = Sample("illit", "MAMIHLAPINATAPAI", "ILLIT")
    private val tuno = Sample("tuno", "南北寻光", "Tuno桐音")
    private val hakushi = Sample("hakushi", "魔法学校", "長谷川白紙")
    private val aoba = Sample("aoba", "Windswept Adan", "青葉市子")
    private val charli = Sample("charli", "BRAT", "Charli xcx")
    private val weyes = Sample("weyes", "Titanic Rising", "Weyes Blood")
    private val ringo = Sample("ringo", "無罪モラトリアム", "椎名林檎")
    private val deserts = Sample("deserts", "城市", "張懸")
    private val hyukoh = Sample("hyukoh", "AAA", "HYUKOH & 落日飛車")
    private val nujabes = Sample("nujabes", "Modal Soul", "Nujabes")

    private val samples = listOf(illit, tuno, hakushi, aoba, charli, weyes, ringo, deserts, hyukoh, nujabes)

    /** Yoin's own titles (memory_copy_cache): what shows when the listener never renamed the memory. */
    val aiTitles: Map<String, String> = mapOf(
        illit.album.key to "在神户走去宜家的路上",
        hakushi.album.key to "拆开的八音盒",
        aoba.album.key to "一座虚构的岛",
        hyukoh.album.key to "风筝在两座城市之间",
        nujabes.album.key to "羽毛落地前的四分钟",
    )

    private var serial = 0

    private fun at(month: Int, day: Int, hour: Int = 21): Long =
        LocalDate.of(2026, month, day).atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    private fun entry(
        kind: MemoryLedgerKind,
        at: Long,
        album: Sample?,
        text: String? = null,
        track: String? = null,
        positionMs: Long? = null,
        score: Float? = null,
    ) = MemoryLedgerEntry(
        id = "${kind.name}-${serial++}",
        kind = kind,
        at = at,
        profileId = "me",
        album = album?.album,
        text = text,
        trackTitle = track,
        songId = track?.let { "song-$it" },
        songProvider = track?.let { MediaId.PROVIDER_SUBSONIC },
        positionMs = positionMs,
        score = score,
    )

    val entries: List<MemoryLedgerEntry> = listOf(
        // December
        entry(
            MemoryLedgerKind.SongNote, at(12, 12), illit,
            text = "有时候想到和海海在神户走去宜家，有时候想到打工的时候包快递(っ'-')",
            track = "GRWM (Get Ready With Me)", positionMs = 132_000,
        ),
        entry(MemoryLedgerKind.TrackRating, at(12, 12, 20), illit, track = "GRWM (Get Ready With Me)", score = 7.3f),
        entry(MemoryLedgerKind.SongNote, at(12, 9), tuno, text = "适合下雨天，开着窗听。", track = "南北寻光", positionMs = 64_000),
        entry(
            MemoryLedgerKind.Review, at(12, 6), hakushi,
            text = "每一首都像在拆一台八音盒，零件掉了一地，旋律还在转。第三首副歌进来的时候我在地铁上笑出了声。",
        ),
        entry(MemoryLedgerKind.AlbumRating, at(12, 6, 20), hakushi, score = 8.4f),
        entry(
            MemoryLedgerKind.SongNote, at(12, 4, 5), null,
            text = "比 New York 更真诚，比 Dade County Dreaming (feat. JT & Yung Miami) 更乡土，比 Only Living Girl in LA 更少女。",
            track = "5:20AM", positionMs = 39_000,
        ),
        entry(MemoryLedgerKind.AlbumRating, at(12, 3), illit, score = 7.8f),
        entry(MemoryLedgerKind.Title, at(12, 2), illit, text = "小城女孩的笨拙勇气"),
        // November
        entry(
            MemoryLedgerKind.Review, at(11, 20), aoba,
            text = "第一次听是在去舟山的船上。整张专辑像一座虚构的岛，弦乐和合成器的水声把人包住。" +
                "青葉市子的声音很轻，但每个字都落得很稳。听完以后在甲板上站了很久，什么也没想。",
        ),
        entry(MemoryLedgerKind.Title, at(11, 20, 20), aoba, text = "風の島で眠る"),
        entry(MemoryLedgerKind.AlbumRating, at(11, 20, 19), aoba, score = 9.4f),
        entry(MemoryLedgerKind.TrackRating, at(11, 19), aoba, track = "Pilgrimage", score = 9.5f),
        entry(MemoryLedgerKind.TrackRating, at(11, 19, 20), aoba, track = "Porcelain", score = 8.8f),
        entry(MemoryLedgerKind.TrackRating, at(11, 19, 19), aoba, track = "Sagu Palm's Song", score = 9.0f),
        entry(
            MemoryLedgerKind.SongNote, at(11, 14), weyes,
            text = "Played this on the last train home from Kyoto. The slide guitar comes in right as the tunnel ends, " +
                "and I keep waiting for that moment every time.",
            track = "Andromeda", positionMs = 107_000,
        ),
        entry(MemoryLedgerKind.Review, at(11, 8), charli, text = "就是要吵。"),
        entry(MemoryLedgerKind.AlbumRating, at(11, 8, 20), charli, score = 8.5f),
        entry(MemoryLedgerKind.Title, at(11, 8, 19), charli, text = "Summer of lime green"),
        entry(
            MemoryLedgerKind.SongNote, at(11, 3), ringo,
            text = "十七岁听不懂，现在听懂了一半。",
            track = "歌舞伎町の女王", positionMs = 58_000,
        ),
        // October: nothing. September
        entry(
            MemoryLedgerKind.Review, at(9, 22), deserts,
            text = "城市里的人都很累，这张专辑让我觉得累也没关系。",
        ),
        entry(MemoryLedgerKind.AlbumRating, at(9, 22, 20), deserts, score = 8.0f),
        entry(MemoryLedgerKind.AlbumRating, at(9, 10), hyukoh, score = 8.6f),
        entry(MemoryLedgerKind.TrackRating, at(9, 10, 20), hyukoh, track = "Kite War", score = 8.2f),
        entry(MemoryLedgerKind.TrackRating, at(9, 6), null, track = "夜に駆ける", score = 8.0f),
        entry(MemoryLedgerKind.TrackRating, at(9, 5), null, track = "Northbound", score = 6.5f),
        // August
        entry(
            MemoryLedgerKind.SongNote, at(8, 18), nujabes,
            text = "那年夏天每天骑车上学都在听。",
            track = "Feather", positionMs = 151_000,
        ),
        entry(MemoryLedgerKind.AlbumRating, at(8, 18, 20), nujabes, score = 9.0f),
    ).sortedByDescending { it.at }

    /**
     * Each album's cover as a file uri: read here, on the test thread, and written again into [cacheDir] by
     * Android's own encoder (the image loader's threads can't be the first to touch the native decoder).
     */
    fun coverUrls(coversDir: File?, cacheDir: File): Map<String, String> = samples.mapNotNull { sample ->
        val source = coversDir?.let { File(it, "${sample.cover}-512.png") }?.takeIf { it.isFile } ?: return@mapNotNull null
        val bitmap = BitmapFactory.decodeFile(source.path) ?: return@mapNotNull null
        val file = File(cacheDir.apply { mkdirs() }, "${sample.cover}.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        sample.album.key to Uri.fromFile(file).toString()
    }.toMap()

    fun state(coverUrls: Map<String, String>): MemoryLedgerState = MemoryLedgerState(
        entries = entries,
        stats = memoryLedgerStats(entries),
        grid = buildMemoryGrid(entries, today, zone, DayOfWeek.MONDAY, scale = MemoryGridScale.Week),
        coverUrls = coverUrls,
        profiles = listOf(LedgerProfile("me", "Yoin", 0, ProviderKind.SUBSONIC, isActive = true)),
        activeProfileId = "me",
        today = today,
        zone = zone,
    )
}
