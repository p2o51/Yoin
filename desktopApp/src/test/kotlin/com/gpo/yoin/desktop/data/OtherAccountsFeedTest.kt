package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.player.DesktopSource
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Home's On Your Other Accounts (Android `otherProfilePicks`): the other accounts' albums of the last 90 days, most
 * played first then the latest, six from each, taken in turn up to twelve; never the account in use, an account that
 * must sign in again, or a play older than 90 days.
 */
class OtherAccountsFeedTest {
    private val day = 86_400_000L
    private val now = 400 * day
    private val me = Account("me", AccountKind.SUBSONIC, "Navidrome")
    private val spotify = Account("sp", AccountKind.SPOTIFY, "Spotify")
    private val apple = Account("am", AccountKind.APPLE_MUSIC, "Apple Music")
    private val gone = Account("old", AccountKind.SPOTIFY, "Old Spotify", needsReconnect = true)

    private fun play(account: Account, album: String, daysAgo: Int, source: DesktopSource = DesktopSource.SPOTIFY_CONNECT) = PlayRecord(
        TrackSnapshot("t-$album-$daysAgo", source, "Song", "Artist", album = "Album $album", albumId = album, coverRef = "https://img/$album"),
        account.id, now - daysAgo * day,
    )

    @Test
    fun mostPlayedFirstTakenInTurnAcrossAccounts() {
        val plays = listOf(
            play(spotify, "a", 1), play(spotify, "b", 2), play(spotify, "b", 3), play(spotify, "c", 4),
            play(apple, "x", 5, DesktopSource.APPLE_MUSIC), play(apple, "y", 1, DesktopSource.APPLE_MUSIC),
            play(me, "mine", 1, DesktopSource.SUBSONIC), play(gone, "g", 1), play(spotify, "ancient", 120),
        )
        val picks = HomeFeed.otherAccounts(plays, listOf(me, spotify, apple, gone), "me", now, { it })
        assertEquals(listOf("b", "y", "a", "x", "c"), picks.map { it.item.id })
        assertEquals(listOf("sp", "am", "sp", "am", "sp"), picks.map { it.account.id })
        assertEquals(2, picks.first().playCount)
        assertEquals("Album b", picks.first().item.title)
        assertEquals("https://img/b", picks.first().item.coverUrl)
    }

    @Test
    fun sixAnAccountTwelveInAll() {
        val many = (1..9).map { play(spotify, "s$it", it) } + (1..9).map { play(apple, "a$it", it, DesktopSource.APPLE_MUSIC) } +
            (1..9).map { play(me, "m$it", it, DesktopSource.SUBSONIC) }
        val picks = HomeFeed.otherAccounts(many, listOf(me, spotify, apple), "spare", now, { it })
        assertEquals(12, picks.size)
        assertEquals(mapOf("me" to 4, "sp" to 4, "am" to 4), picks.groupingBy { it.account.id }.eachCount())
        val two = HomeFeed.otherAccounts(many, listOf(me, spotify, apple), "me", now, { it })
        assertEquals(mapOf("sp" to 6, "am" to 6), two.groupingBy { it.account.id }.eachCount())
    }
}
