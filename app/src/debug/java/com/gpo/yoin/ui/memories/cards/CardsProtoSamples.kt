package com.gpo.yoin.ui.memories.cards

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.gpo.yoin.data.memory.REDISCOVER_COVERAGE_GATE
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.memory.MemoryLedgerAlbum
import com.gpo.yoin.shared.memory.MemoryLedgerEntry
import com.gpo.yoin.shared.memory.MemoryLedgerKind
import com.gpo.yoin.ui.memories.emblem.GrooveKind
import com.gpo.yoin.ui.memories.showcase.MemoryPalette
import com.gpo.yoin.ui.memories.showcase.memoryCoverColors
import com.gpo.yoin.ui.theme.CoverSeedExtractor
import com.gpo.yoin.ui.theme.YoinSerifTitle
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

/*
 * YOI-96 round 2 prototype data. The same listener as round 1 (LedgerProtoSamples on
 * claude/yoi-96-memories-ledger): five months of 2026 in Chinese, Japanese and English, plus three older albums
 * (one kept a year ago today) so the stream reaches back past this year. Each album becomes ONE card (one
 * memory): its title, its score, the words worth showing, and when it was last touched.
 */

internal enum class CardTitleSource { Listener, Yoin, None }

/** What a card quotes: the listener's review of the album, else their newest song note. */
internal data class CardExcerpt(val text: String, val track: String?, val positionMs: Long?, val review: Boolean)

internal data class CardSong(val title: String, val score: Float)

/** One album memory, everything the card shows. */
internal data class CardMemory(
    val album: MemoryLedgerAlbum,
    /** A single: a song scored on an album that has no memory of its own. Its card is the song's. */
    val song: String? = null,
    val title: String?,
    val titleSource: CardTitleSource,
    /** The listener's album score, else the songs' average once enough of the album is scored ([cardScore]). */
    val score: Float?,
    val scoreKind: GrooveKind,
    /** One per track, album order: the groove emblem's rings. */
    val trackRated: List<Boolean>,
    val excerpt: CardExcerpt?,
    /** Best first. */
    val songs: List<CardSong>,
    val writings: Int,
    /** Newest mark. */
    val at: Long,
) {
    val key: String get() = song?.let { "${album.key}|$it" } ?: album.key
    val isSingle: Boolean get() = song != null
    /**
     * The card's title: the song (a single), else the listener's title, else Yoin's, else the album name. A
     * candidate that is blank or only dashes and dots is skipped, so a card never shows a placeholder.
     */
    val headline: String get() = listOfNotNull(song, title, album.name).firstOrNull(::isRealTitle) ?: album.name
}

/**
 * What an album card scores: the listener's own album score ([GrooveKind.Album]); else, once at least
 * [REDISCOVER_COVERAGE_GATE] (60%) of its tracks are scored, their average ([GrooveKind.Average], marked 平均 / Avg on
 * the card); else nothing ([GrooveKind.Unrated]: the card lists the songs scored instead). The same gate as the
 * Memory pool and Rediscover use.
 */
internal fun cardScore(albumScore: Float?, songScores: List<Float>, trackCount: Int): Pair<Float?, GrooveKind> = when {
    albumScore != null -> albumScore to GrooveKind.Album
    songScores.isNotEmpty() && trackCount > 0 && coverage(songScores.size, trackCount) >= REDISCOVER_COVERAGE_GATE ->
        songScores.average().toFloat() to GrooveKind.Average
    else -> null to GrooveKind.Unrated
}

/** Has at least one letter or digit (any script): not blank, not a dash or dot placeholder. */
internal fun isRealTitle(text: String): Boolean = text.any(Char::isLetterOrDigit)

internal fun coverage(rated: Int, trackCount: Int): Float = if (trackCount <= 0) 0f else rated.toFloat() / trackCount

/** A cover as it is drawn and the palette every Memories colour is lerped from. */
internal class CardArt(val cover: ImageBitmap?, val palette: MemoryPalette)

internal class CardsDeck(
    val memories: List<CardMemory>,
    val art: Map<String, CardArt>,
    val today: LocalDate,
    val zone: ZoneId,
    /** The serif the device has for CJK titles (Noto Serif CJK); the JVM has none, so the test loads one. */
    val serif: FontFamily,
) {
    fun art(memory: CardMemory): CardArt = art[memory.album.key] ?: CardArt(null, FallbackPalette)

    private companion object {
        val FallbackPalette = MemoryPalette.fromBackdrop(
            androidx.compose.ui.graphics.Color(0xFF5B4E9A),
            androidx.compose.ui.graphics.Color(0xFFC9BEF2),
        )
    }
}

internal object CardsProtoSamples {
    val zone: ZoneId = ZoneId.of("Asia/Tokyo")
    val today: LocalDate = LocalDate.of(2026, 12, 17)

    private class Sample(val cover: String, val name: String, val artist: String, val tracks: Int) {
        val album = MemoryLedgerAlbum(
            profileId = "me",
            provider = MediaId.PROVIDER_SUBSONIC,
            albumId = "al-$cover",
            name = name,
            artist = artist,
            coverKey = null,
        )
    }

    private val illit = Sample("illit", "MAMIHLAPINATAPAI", "ILLIT", 6)
    private val tuno = Sample("tuno", "南北寻光", "Tuno桐音", 10)
    private val hakushi = Sample("hakushi", "魔法学校", "長谷川白紙", 13)
    private val aoba = Sample("aoba", "Windswept Adan", "青葉市子", 12)
    private val charli = Sample("charli", "BRAT", "Charli xcx", 15)
    private val weyes = Sample("weyes", "Titanic Rising", "Weyes Blood", 10)
    private val ringo = Sample("ringo", "無罪モラトリアム", "椎名林檎", 11)
    private val deserts = Sample("deserts", "城市", "張懸", 13)
    private val hyukoh = Sample("hyukoh", "AAA", "HYUKOH & 落日飛車", 12)
    private val nujabes = Sample("nujabes", "Modal Soul", "Nujabes", 14)
    private val cocteau = Sample("cocteau", "Heaven or Las Vegas", "Cocteau Twins", 10)
    private val joni = Sample("joni", "Blue", "Joni Mitchell", 10)
    private val soda = Sample("soda", "夏 / 狂熱", "苏打绿", 12)
    private val newjeans = Sample("newjeans", "NewJeans 2nd EP ‘Get Up’", "NewJeans", 6)
    private val clairo = Sample("clairo", "Charm", "Clairo", 11)
    private val anri = Sample("anri", "Timely!!", "杏里", 10)
    private val bjork = Sample("bjork", "Post", "Björk", 11)
    private val radiohead = Sample("radiohead", "Amnesiac", "Radiohead", 11)
    private val katebush = Sample("katebush", "Hounds Of Love", "Kate Bush", 12)
    private val tianyi = Sample("tianyi", "残月", "洛天依", 9)
    private val yeule = Sample("yeule", "softscars", "yeule", 12)
    private val wachi = Sample("wachi", "wachi 2020-2021", "蛙池", 10)
    private val oklou = Sample("oklou", "choke enough", "Oklou", 13)

    private val samples = listOf(
        illit, tuno, hakushi, aoba, charli, weyes, ringo, deserts, hyukoh, nujabes, cocteau, joni, soda,
        newjeans, clairo, anri, bjork, radiohead, katebush, tianyi, yeule, wachi, oklou,
    )

    /** Yoin's own titles (memory_copy_cache), shown when the listener never named the memory. */
    private val aiTitles: Map<String, String> = mapOf(
        illit.album.key to "在神户走去宜家的路上",
        hakushi.album.key to "拆开的八音盒",
        hyukoh.album.key to "风筝在两座城市之间",
        nujabes.album.key to "羽毛落地前的四分钟",
        soda.album.key to "那年夏天的蝉",
        radiohead.album.key to "金字塔下的雨",
        wachi.album.key to "河流经过的两年",
    )

    /** Which tracks each album's scored songs are (1-based), for the groove's cut rings. */
    private val ratedTracks: Map<String, Set<Int>> = mapOf(
        illit.album.key to setOf(2),
        newjeans.album.key to setOf(2, 3, 4, 5),
        tuno.album.key to setOf(1),
        aoba.album.key to setOf(1, 4, 7),
        hyukoh.album.key to setOf(3),
        cocteau.album.key to setOf(1, 2, 5, 9),
        joni.album.key to setOf(3, 4),
    )

    private var serial = 0

    private fun on(year: Int, month: Int, day: Int, hour: Int = 21): Long =
        LocalDate.of(year, month, day).atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    private fun at(month: Int, day: Int, hour: Int = 21): Long = on(2026, month, day, hour)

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
        // a song scored on an album with nothing else on it: a single
        entry(MemoryLedgerKind.TrackRating, at(12, 11), oklou, track = "family and friends", score = 8.2f),
        // four of six songs scored and no album score: the card shows their average, marked as one
        entry(MemoryLedgerKind.TrackRating, at(12, 10), newjeans, track = "ETA", score = 8.6f),
        entry(MemoryLedgerKind.TrackRating, at(12, 10, 20), newjeans, track = "Super Shy", score = 8.9f),
        entry(MemoryLedgerKind.TrackRating, at(12, 10, 19), newjeans, track = "Cool With You", score = 8.2f),
        entry(MemoryLedgerKind.TrackRating, at(12, 10, 18), newjeans, track = "Get Up", score = 7.4f),
        // one of ten scored (under the gate) and a note: no score on the card, the song scored listed
        entry(MemoryLedgerKind.SongNote, at(12, 9), tuno, text = "适合下雨天，开着窗听。", track = "南北寻光", positionMs = 64_000),
        entry(MemoryLedgerKind.TrackRating, at(12, 9, 20), tuno, track = "南北寻光", score = 8.0f),
        entry(
            MemoryLedgerKind.Review, at(12, 6), hakushi,
            text = "每一首都像在拆一台八音盒，零件掉了一地，旋律还在转。第三首副歌进来的时候我在地铁上笑出了声。",
        ),
        entry(MemoryLedgerKind.AlbumRating, at(12, 6, 20), hakushi, score = 8.4f),
        entry(MemoryLedgerKind.AlbumRating, at(12, 3), illit, score = 7.8f),
        entry(MemoryLedgerKind.Title, at(12, 2), illit, text = "小城女孩的笨拙勇气"),
        // November, October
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
            MemoryLedgerKind.SongNote, at(10, 14), weyes,
            text = "Played this on the last train home from Kyoto. The slide guitar comes in right as the tunnel ends, " +
                "and I keep waiting for that moment every time.",
            track = "Andromeda", positionMs = 107_000,
        ),
        entry(MemoryLedgerKind.Review, at(9, 28), charli, text = "就是要吵。"),
        entry(MemoryLedgerKind.AlbumRating, at(9, 28, 20), charli, score = 8.5f),
        entry(MemoryLedgerKind.Title, at(9, 28, 19), charli, text = "Summer of lime green"),
        entry(
            MemoryLedgerKind.SongNote, at(9, 26), ringo,
            text = "十七岁听不懂，现在听懂了一半。",
            track = "歌舞伎町の女王", positionMs = 58_000,
        ),
        // September
        entry(MemoryLedgerKind.Review, at(9, 22), deserts, text = "城市里的人都很累，这张专辑让我觉得累也没关系。"),
        entry(MemoryLedgerKind.AlbumRating, at(9, 22, 20), deserts, score = 8.0f),
        entry(MemoryLedgerKind.TrackRating, at(9, 10, 20), hyukoh, track = "Kite War", score = 8.2f),
        entry(MemoryLedgerKind.TrackRating, at(9, 12), clairo, track = "Sexy to Someone", score = 7.9f),
        entry(MemoryLedgerKind.SongNote, at(9, 24), anri, text = "城市流行的夏天永远不会结束。", track = "CAT'S EYE", positionMs = 33_000),
        entry(MemoryLedgerKind.AlbumRating, at(9, 24, 20), anri, score = 8.1f),
        entry(MemoryLedgerKind.AlbumRating, at(9, 19), bjork, score = 9.2f),
        entry(MemoryLedgerKind.TrackRating, at(9, 19, 20), bjork, track = "Hyperballad", score = 9.7f),
        entry(MemoryLedgerKind.Review, at(9, 17), radiohead, text = "比 Kid A 更冷，也更像梦。Pyramid Song 的钢琴一直在下沉。"),
        entry(MemoryLedgerKind.AlbumRating, at(9, 17, 20), radiohead, score = 8.7f),
        entry(MemoryLedgerKind.Title, at(9, 15), katebush, text = "跑上那座山"),
        entry(MemoryLedgerKind.AlbumRating, at(9, 15, 20), katebush, score = 9.3f),
        entry(MemoryLedgerKind.SongNote, at(9, 13), tianyi, text = "残月那段合成器像是从很远的地方传过来。", track = "残月", positionMs = 95_000),
        entry(MemoryLedgerKind.Review, at(9, 30), yeule, text = "Soft and scarred. 失真的吉他底下是很温柔的声音。"),
        entry(MemoryLedgerKind.AlbumRating, at(9, 30, 20), yeule, score = 8.3f),
        entry(MemoryLedgerKind.SongNote, at(9, 6), wachi, text = "河流那首，在多摩川边上听完了一整遍。", track = "河流 The River", positionMs = 120_000),
        entry(MemoryLedgerKind.AlbumRating, at(9, 6, 20), wachi, score = 8.0f),
        entry(
            MemoryLedgerKind.SongNote, at(9, 3), nujabes,
            text = "那年夏天每天骑车上学都在听。",
            track = "Feather", positionMs = 151_000,
        ),
        entry(MemoryLedgerKind.AlbumRating, at(9, 3, 20), nujabes, score = 9.0f),
        // 2025: a year ago today, and a June
        entry(
            MemoryLedgerKind.Review, on(2025, 12, 17, 23), cocteau,
            text = "下了今年第一场雪。听不清她在唱什么，但每一句都像在说「没关系」。",
        ),
        entry(MemoryLedgerKind.Title, on(2025, 12, 17, 22), cocteau, text = "雪落在拉斯维加斯"),
        entry(MemoryLedgerKind.AlbumRating, on(2025, 12, 17, 21), cocteau, score = 9.6f),
        entry(MemoryLedgerKind.TrackRating, on(2025, 12, 17, 20), cocteau, track = "Cherry-coloured Funk", score = 9.8f),
        entry(MemoryLedgerKind.TrackRating, on(2025, 12, 17, 20), cocteau, track = "Heaven or Las Vegas", score = 9.5f),
        entry(MemoryLedgerKind.TrackRating, on(2025, 12, 17, 20), cocteau, track = "Iceblink Luck", score = 9.1f),
        entry(MemoryLedgerKind.TrackRating, on(2025, 12, 17, 20), cocteau, track = "Frou-frou Foxes in Midsummer Fires", score = 9.3f),
        entry(MemoryLedgerKind.TrackRating, on(2025, 6, 2), joni, track = "Little Green", score = 9.0f),
        entry(MemoryLedgerKind.TrackRating, on(2025, 6, 2, 20), joni, track = "Carey", score = 8.6f),
        entry(MemoryLedgerKind.SongNote, on(2025, 6, 2, 22), joni, text = "I could drink a case of you and still be on my feet.", track = "A Case of You", positionMs = 70_000),
        // 2024
        entry(
            MemoryLedgerKind.SongNote, on(2024, 7, 21), soda,
            text = "毕业那天在操场边上循环到手机没电。",
            track = "他夏了夏天", positionMs = 41_000,
        ),
    ).sortedByDescending { it.at }

    /** The entries as cards: one per album, newest first; notes and scores Yoin can't place on an album stay out. */
    fun memories(): List<CardMemory> {
        val tracks = samples.associate { it.album.key to it.tracks }
        val grouped = entries.filter { it.album != null }.groupBy { it.album!!.key }
        // an album with nothing on it but a few song scores has no memory: each song scored is a single of its own
        // (scored past the gate, the album is a memory of its own, as in the Memory pool)
        fun scoresOnly(group: List<MemoryLedgerEntry>) = group.all { it.kind == MemoryLedgerKind.TrackRating } &&
            coverage(group.distinctBy { it.trackTitle }.size, tracks[group.first().album!!.key] ?: 10) <
            REDISCOVER_COVERAGE_GATE
        val singles = grouped.values
            .filter(::scoresOnly)
            .flatMap { group ->
                group.filter { it.score != null }.distinctBy { it.trackTitle }.map { song ->
                    CardMemory(
                        album = song.album!!,
                        song = song.trackTitle.orEmpty(),
                        title = null,
                        titleSource = CardTitleSource.None,
                        score = song.score,
                        scoreKind = GrooveKind.Album,
                        trackRated = listOf(true),
                        excerpt = null,
                        songs = emptyList(),
                        writings = 0,
                        at = song.at,
                    )
                }
            }
        return grouped.filterValues { group -> !scoresOnly(group) }
            .map { (key, group) ->
                val sorted = group.sortedByDescending { it.at }
                fun newest(kind: MemoryLedgerKind) = sorted.firstOrNull { it.kind == kind }
                val listener = newest(MemoryLedgerKind.Title)?.text?.takeIf(String::isNotBlank)
                val yoin = aiTitles[key]
                val songs = sorted.filter { it.kind == MemoryLedgerKind.TrackRating && it.score != null }
                    .distinctBy { it.trackTitle }
                    .map { CardSong(it.trackTitle.orEmpty(), it.score!!) }
                    .sortedByDescending { it.score }
                val albumScore = newest(MemoryLedgerKind.AlbumRating)?.score
                val review = newest(MemoryLedgerKind.Review) ?: newest(MemoryLedgerKind.AlbumNote)
                val note = newest(MemoryLedgerKind.SongNote)
                val count = tracks[key] ?: 10
                val rated = ratedTracks[key].orEmpty()
                val (score, kind) = cardScore(albumScore, songs.map { it.score }, count)
                CardMemory(
                    album = sorted.first().album!!,
                    title = listener ?: yoin,
                    titleSource = when {
                        listener != null -> CardTitleSource.Listener
                        yoin != null -> CardTitleSource.Yoin
                        else -> CardTitleSource.None
                    },
                    score = score,
                    scoreKind = kind,
                    trackRated = List(count) { (it + 1) in rated },
                    excerpt = when {
                        review != null -> CardExcerpt(review.text.orEmpty(), null, null, review = true)
                        note != null -> CardExcerpt(note.text.orEmpty(), note.trackTitle, note.positionMs, review = false)
                        else -> null
                    },
                    songs = songs,
                    writings = sorted.count { it.kind.wrote && it.kind != MemoryLedgerKind.Title },
                    at = sorted.first().at,
                )
            }
            .plus(singles)
            .sortedByDescending { it.at }
    }

    /**
     * Covers read on the test thread straight into bitmaps (no image loader), and each cover's palette read
     * the way the deck reads it ([memoryCoverColors] over the playback theme's 200px pass, then
     * [MemoryPalette.fromBackdrop]).
     */
    fun deck(coversDir: File?, serifDir: File?): CardsDeck {
        val art = samples.mapNotNull { sample ->
            val file = coversDir?.let { File(it, "${sample.cover}-512.png") }?.takeIf { it.isFile } ?: return@mapNotNull null
            val bitmap = BitmapFactory.decodeFile(file.path) ?: return@mapNotNull null
            val small = Bitmap.createScaledBitmap(
                bitmap,
                CoverSeedExtractor.BitmapSizePx,
                CoverSeedExtractor.BitmapSizePx,
                true,
            )
            val colors = memoryCoverColors(CoverSeedExtractor.palette(small)) ?: return@mapNotNull null
            sample.album.key to CardArt(bitmap.asImageBitmap(), MemoryPalette.fromBackdrop(colors.seed, colors.accent))
        }.toMap()
        return CardsDeck(memories(), art, today, zone, serif(serifDir))
    }

    /** Source Han Serif (the same glyphs as the device's Noto Serif CJK) when [dir] has it, else the app's serif. */
    private fun serif(dir: File?): FontFamily {
        val weights = listOf(
            "Regular" to FontWeight.Normal,
            "Medium" to FontWeight.Medium,
            "SemiBold" to FontWeight.SemiBold,
            "Bold" to FontWeight.Bold,
        )
        val fonts = weights.mapNotNull { (name, weight) ->
            dir?.let { File(it, "SourceHanSerifCN-$name.otf") }?.takeIf { it.isFile }?.let { Font(it, weight) }
        }
        return if (fonts.isEmpty()) YoinSerifTitle else FontFamily(fonts)
    }
}
