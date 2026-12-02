package com.gpo.yoin.motionbook

import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.ui.nowplaying.LyricLine
import com.gpo.yoin.ui.nowplaying.NowPlayingUiState
import com.gpo.yoin.ui.nowplaying.QueueItem

/**
 * The motion book's one song (made up: lyrics and their Chinese translation written for the book, no
 * real song's words), as Now Playing receives it from the view model.
 */
internal object MotionSong {
    const val Title = "Glass Orchard"
    const val Artist = "The Meridians"
    const val Album = "Paper Lanterns"
    const val CoverUrl = "https://motion.book/cover.png"
    const val CoverResource = "palette/mock-covers/al1.png"
    const val DurationMs = 214_000L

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

    /** One line every ~4.6 s from 0:12, as a synced LRC would land. */
    fun lyrics(withTranslation: Boolean = true): List<LyricLine> = words.mapIndexed { i, (text, zh) ->
        LyricLine(startMs = LineStartMs(i), text = text, translation = zh.takeIf { withTranslation })
    }

    @Suppress("FunctionName")
    fun LineStartMs(i: Int): Long = 12_000L + i * 4_600L

    fun playing(
        showTranslation: Boolean = false,
        rating: Float? = 8.4f,
        lyrics: List<LyricLine> = lyrics(),
    ) = NowPlayingUiState.Playing(
        songTitle = Title,
        artist = Artist,
        albumName = Album,
        coverArtUrl = CoverUrl,
        isPlaying = true,
        durationMs = DurationMs,
        songId = "motion-1",
        rating = rating,
        isStarred = true,
        lyrics = lyrics,
        showLyricsTranslation = showTranslation,
        lyricsActionInFlight = null,
        lyricsLoading = false,
        queue = listOf(
            QueueItem("motion-1", Title, Artist, CoverUrl),
            QueueItem("motion-2", "Afterglow", Artist, CoverUrl),
        ),
        currentQueueIndex = 0,
        playMode = PlayMode.RepeatAll,
        albumId = "album-1",
        artistId = "artist-1",
        activityContext = ActivityContext.None,
        serviceFeatures = ServiceFeatureCatalog.subsonic,
    )
}
