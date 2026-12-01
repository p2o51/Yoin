package com.gpo.yoin.ui.echoes

import com.gpo.yoin.shared.echoes.EchoDate
import com.gpo.yoin.shared.echoes.EchoListen
import com.gpo.yoin.shared.echoes.EchoRelease
import com.gpo.yoin.shared.echoes.EchoWriting
import com.gpo.yoin.shared.echoes.EchoWritingKind
import com.gpo.yoin.shared.echoes.EchoesDay
import com.gpo.yoin.shared.echoes.YoinEchoes

/**
 * A sample 回响 day (the proposal's October 25) for Compose previews and the review renders. The writings are
 * examples; The Great Impersonator really came out on 2024-10-25, the other anniversaries' days are only there
 * to show the layout. Cover keys are `sample:<name>` (the renders load yoin-site's files by name).
 */
object EchoesSamples {
    val today = EchoDate(2026, 10, 25)

    private fun writing(
        id: String,
        kind: EchoWritingKind,
        year: Int,
        cover: String,
        album: String,
        artist: String,
        text: String? = null,
        track: String? = null,
        score: Float? = null,
        positionMs: Long? = null,
    ) = EchoWriting(
        id = id,
        kind = kind,
        date = EchoDate(year, 10, 25),
        at = year * 1000L,
        albumKey = "sample|sample|$cover",
        albumName = album,
        artist = artist,
        coverKey = "sample:$cover",
        songKey = track?.let { "sample|sample|$it" },
        trackTitle = track,
        text = text,
        score = score,
        positionMs = positionMs,
    )

    private fun release(cover: String, album: String, artist: String, year: Int, month: Int = 10, day: Int = 25) =
        EchoRelease("sample|sample|$cover", album, artist, "sample:$cover", EchoDate(year, month, day))

    /** The proposal's day: three things written (a pager of three big cards) over the row of the rest. */
    fun day(zh: Boolean): EchoesDay = YoinEchoes.day(
        today = today,
        writings = listOf(
            writing(
                "n1", EchoWritingKind.SongNote, 2025, "clairo", "Charm", "Clairo",
                text = if (zh) {
                    "副歌那段贝斯像在慢慢走路，一步一步，不着急。听着听着，就想把这一天也走慢一点。"
                } else {
                    "The bass in the chorus walks, one slow step at a time. Listening, I wanted the whole day to walk that slowly too."
                },
                track = "Slow Dance", positionMs = 153_000,
            ),
            writing(
                "r1", EchoWritingKind.Review, 2024, "weyes", "Titanic Rising", "Weyes Blood",
                text = if (zh) "一张关于末日的专辑，却温柔得像一场很长的拥抱。" else "An album about the end of the world, gentle as a long embrace.",
            ),
            writing("s1", EchoWritingKind.AlbumRating, 2024, "weyes", "Titanic Rising", "Weyes Blood", score = 8.6f),
            writing(
                "n2", EchoWritingKind.AlbumNote, 2021, "sophie", "Oil of Every Pearl's Un-Insides", "SOPHIE",
                text = if (zh) "第一次听到 Immaterial，整个人都亮了一下。" else "The first time Immaterial came on, everything lit up for a second.",
            ),
        ),
        releases = anniversaries,
        listens = listOf(
            EchoListen(EchoDate(2023, 10, 25), "sample|sample|cocteau", "Heaven or Las Vegas", "Cocteau Twins", "sample:cocteau", 12, 0),
        ),
    )

    /** A day with nothing written in past years: only albums released on it (the row alone). */
    fun anniversariesOnly(): EchoesDay = YoinEchoes.day(today = today, writings = emptyList(), releases = anniversaries, listens = emptyList())

    /** A day with nothing at all (Home falls back to Rediscover's picks). */
    fun empty(): EchoesDay = YoinEchoes.day(today = today, writings = emptyList(), releases = emptyList(), listens = emptyList())

    private val anniversaries = listOf(
        release("halsey", "The Great Impersonator", "Halsey", 2024),
        release("soda", "夏 / 狂熱", "苏打绿", 2009),
        release("annie", "关不住", "伊能静", 2001),
        release("tuno", "南北", "Tuno", 2016),
    )
}
