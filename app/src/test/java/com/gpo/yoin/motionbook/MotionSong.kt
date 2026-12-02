package com.gpo.yoin.motionbook

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.ui.nowplaying.LyricLine
import com.gpo.yoin.ui.nowplaying.NowPlayingUiState
import com.gpo.yoin.ui.nowplaying.QueueItem
import java.io.File
import org.json.JSONArray

/** One song the motion book plays: real (a fixture) or the book's own. */
internal data class SongFixture(
    val key: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val year: Int? = null,
    /** The song's share link (a fixture's Apple Music / Spotify URL). */
    val link: String? = null,
    /** A fixture's artwork on disk; null for the book's own song (a test resource). */
    val coverFile: File? = null,
) {
    val coverUrl: String get() = "https://motion.book/cover/$key.jpg"

    fun cover(): Bitmap = coverFile?.let { BitmapFactory.decodeFile(it.path) }
        ?: MotionStage.loadBitmap(MotionSong.BookCoverResource)
}

/**
 * The song a take plays. With `YOIN_MOTION_FIXTURES` naming a folder (songs.json + artwork, copied from
 * the owner's demo pack and kept out of the repo) the takes play real songs, the first one
 * leading; otherwise the book's own made-up song. Real songs carry no lyrics (their words are not ours
 * to print): only the book's song has lines, so the lyric takes choose it ([use] [Book]).
 */
internal object MotionSong {
    const val BookCoverResource = "palette/mock-covers/al1.png"

    val Book = SongFixture("book", "Glass Orchard", "The Meridians", "Paper Lanterns", 214_000L)

    /** The fixture songs, in order (empty without YOIN_MOTION_FIXTURES). */
    val fixtures: List<SongFixture> by lazy {
        val dir = System.getenv("YOIN_MOTION_FIXTURES")?.let(::File) ?: return@lazy emptyList()
        val json = JSONArray(File(dir, "songs.json").readText())
        (0 until json.length()).map { i ->
            val s = json.getJSONObject(i)
            SongFixture(
                key = s.getString("key"),
                title = s.getString("title"),
                artist = s.getString("artist"),
                album = s.getString("album"),
                durationMs = s.getLong("durationMs"),
                year = s.optInt("year").takeIf { it > 0 },
                link = s.optString("link").takeIf { it.isNotBlank() },
                coverFile = File(dir, s.getString("cover")),
            )
        }
    }

    /** Every song a take may show, the book's included (served by MotionStage.serveCovers). */
    val all: List<SongFixture> get() = listOf(Book) + fixtures

    var current: SongFixture = fixtures.firstOrNull() ?: Book
        private set

    /** Choose the take's song; every take sets it (the object outlives one test). */
    fun use(song: SongFixture) {
        current = song
    }

    fun useLead() = use(fixtures.firstOrNull() ?: Book)

    val Title get() = current.title
    val Artist get() = current.artist
    val Album get() = current.album
    val CoverUrl get() = current.coverUrl
    val DurationMs get() = current.durationMs

    fun cover(): Bitmap = current.cover()

    private val words = listOf(
        "Morning comes in through the orchard glass" to "晨光穿过果园的玻璃",
        "Every leaf a lantern, every branch a pass" to "每片叶子都是灯笼，每根枝条都是小路",
        "I kept the summer folded in my coat" to "我把夏天折好，收进大衣口袋",
        "Like a letter that I never wrote" to "像一封我从没写过的信",
        "Hold on to the afterglow" to "抓住那一点余晖",
        "Paper lanterns, carry me home" to "纸灯笼，带我回家",
        "Through the quiet streets we used to know" to "穿过我们熟悉的安静街道",
        "Paper lanterns, carry me home" to "纸灯笼，带我回家",
        "The radio hums a song about the sea" to "收音机哼着一首关于海的歌",
        "You turn it up and lean your head on me" to "你把声音调大，靠在我肩上",
        "The city lights are slowly coming on" to "城市的灯一盏一盏亮起",
        "We count them till the evening's gone" to "我们数着，直到夜色散尽",
        "Hold on to the afterglow" to "抓住那一点余晖",
        "Paper lanterns, carry me home" to "纸灯笼，带我回家",
        "If the night forgets our names" to "如果夜晚忘了我们的名字",
        "We will write them in the flame" to "我们就把它写进火光里",
        "Hold on, hold on" to "别放手，别放手",
        "Paper lanterns, carry me home" to "纸灯笼，带我回家",
    )

    /** The book's song: one line every ~4.6 s from 0:12. A real song: none. */
    fun lyrics(withTranslation: Boolean = true): List<LyricLine> = if (current != Book) {
        emptyList()
    } else {
        words.mapIndexed { i, (text, zh) ->
            LyricLine(startMs = LineStartMs(i), text = text, translation = zh.takeIf { withTranslation })
        }
    }

    @Suppress("FunctionName")
    fun LineStartMs(i: Int): Long = 12_000L + i * 4_600L

    fun playing(
        showTranslation: Boolean = false,
        rating: Float? = 8.4f,
        lyrics: List<LyricLine> = lyrics(),
        song: SongFixture = current,
    ): NowPlayingUiState.Playing {
        val next = all.getOrNull(all.indexOf(song) + 1) ?: Book
        return NowPlayingUiState.Playing(
            songTitle = song.title,
            artist = song.artist,
            albumName = song.album,
            coverArtUrl = song.coverUrl,
            isPlaying = true,
            durationMs = song.durationMs,
            songId = "motion-${song.key}",
            rating = rating,
            isStarred = true,
            lyrics = lyrics,
            showLyricsTranslation = showTranslation,
            lyricsActionInFlight = null,
            lyricsLoading = false,
            queue = listOf(
                QueueItem("motion-${song.key}", song.title, song.artist, song.coverUrl),
                QueueItem("motion-${next.key}", next.title, next.artist, next.coverUrl),
            ),
            currentQueueIndex = 0,
            playMode = PlayMode.RepeatAll,
            albumId = "album-${song.key}",
            artistId = "artist-${song.key}",
            activityContext = ActivityContext.None,
            serviceFeatures = ServiceFeatureCatalog.subsonic,
        )
    }
}
