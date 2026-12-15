package com.gpo.yoin.shared.wear

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WearTrackListTest {

    private fun row(i: Int, title: String = "Song $i") =
        WearTrackRow(id = "spotify:t$i", title = title, artist = "Artist", durationMs = 200_000L + i, number = i + 1)

    // ── Wire (golden) ─────────────────────────────────────────────────

    @Test
    fun should_keepTheWireNames_when_encodingTheRequest() {
        assertEquals(
            """{"profileId":"p1","entity":"PLAYLIST","id":"applemusic:p.Mj4Ab"}""",
            WearJson.encodeToString(
                WearTracksRequest.serializer(),
                WearTracksRequest("p1", WearEntity.PLAYLIST, "applemusic:p.Mj4Ab"),
            ),
        )
    }

    @Test
    fun should_keepTheWireNames_when_encodingTheAnswer() {
        val list = WearTrackList(
            entity = WearEntity.ALBUM,
            id = "subsonic:al-1",
            title = "Glass Orchard",
            subtitle = "The Meridians",
            tracks = listOf(
                WearTrackRow("subsonic:tr-1", "Satellites", "The Meridians", 214_000L, 1, 1, explicit = true, rating = 8.6f),
                WearTrackRow("subsonic:tr-2", "雨天通勤"),
            ),
            total = 2,
        )
        val json = WearJson.encodeToString(WearTracksAnswer.serializer(), WearTracksAnswer(ok = true, list = list))
        assertEquals(
            """{"ok":true,"list":{"entity":"ALBUM","id":"subsonic:al-1","title":"Glass Orchard","subtitle":"The Meridians",""" +
                """"tracks":[{"id":"subsonic:tr-1","title":"Satellites","artist":"The Meridians","durationMs":214000,""" +
                """"number":1,"disc":1,"explicit":true,"rating":8.6},{"id":"subsonic:tr-2","title":"雨天通勤","artist":null,""" +
                """"durationMs":0,"number":null,"disc":null,"explicit":false,"rating":null}],"total":2},"error":null}""",
            json,
        )
        assertEquals(list, WearJson.decodeFromString(WearTracksAnswer.serializer(), json).list)
        assertEquals(
            """{"ok":false,"list":null,"error":"NO_ACCOUNT"}""",
            WearJson.encodeToString(
                WearTracksAnswer.serializer(),
                WearTracksAnswer(ok = false, error = WearTracksError.NO_ACCOUNT),
            ),
        )
    }

    @Test
    fun should_readOlderAndNewerCopies_when_fieldsDiffer() {
        // A P2 phone's start has no shuffle; a newer phone's row may carry more than this watch knows.
        val start = WearJson.decodeFromString(
            WearCommand.serializer(),
            """{"type":"start","entity":"PLAYLIST","id":"spotify:pl","startTrackId":"spotify:t3"}""",
        ) as WearCommand.Start
        assertFalse(start.shuffle)
        assertEquals("spotify:t3", start.startTrackId)
        val row = WearJson.decodeFromString(
            WearTrackRow.serializer(),
            """{"id":"spotify:t1","title":"A","lyrics":"not on the watch"}""",
        )
        assertEquals(WearTrackRow("spotify:t1", "A"), row)
        val shuffled = WearCommand.Start(WearEntity.ALBUM, "subsonic:al-1", shuffle = true)
        assertTrue(""""shuffle":true""" in WearJson.encodeToString(WearCommand.serializer(), shuffled))
    }

    // ── Fitting one message ───────────────────────────────────────────

    @Test
    fun should_keepEverySong_when_theListIsSmall() {
        val list = WearTrackList(WearEntity.ALBUM, "spotify:al", "A", tracks = List(12) { row(it) })
        val fit = WearTrackListRules.fit(list)
        assertEquals(12, fit.tracks.size)
        assertEquals(12, fit.total)
        assertEquals(0, WearTrackListRules.more(fit))
    }

    @Test
    fun should_keepTheFirstSongsAndCountAll_when_thePlaylistIsLong() {
        val list = WearTrackList(WearEntity.PLAYLIST, "spotify:pl", "Long", tracks = List(1_000) { row(it) }, total = 1_000)
        val fit = WearTrackListRules.fit(list)
        assertEquals(WearTrackListRules.MAX_TRACKS, fit.tracks.size)
        assertEquals("spotify:t0", fit.tracks.first().id)
        assertEquals(1_000, fit.total)
        assertEquals(700, WearTrackListRules.more(fit))
    }

    @Test
    fun should_stayUnderTheMessageLimit_when_titlesAreLong() {
        val long = "很长的歌名".repeat(40) // 200 chars, 600 UTF-8 bytes
        val list = WearTrackList(WearEntity.PLAYLIST, "subsonic:pl", tracks = List(250) { row(it, long) })
        val fit = WearTrackListRules.fit(list)
        assertTrue(WearTrackListRules.bytes(fit) <= WearTrackListRules.MAX_BYTES)
        assertTrue(fit.tracks.size in 100 until 250, "kept ${fit.tracks.size}")
        // One more would not fit: the largest prefix.
        val oneMore = fit.copy(tracks = list.tracks.take(fit.tracks.size + 1))
        assertTrue(WearTrackListRules.bytes(oneMore) > WearTrackListRules.MAX_BYTES)
        assertEquals(250, fit.total)
    }

    // ── Numbers, lengths, freshness ───────────────────────────────────

    @Test
    fun should_numberAlbumsByTrackAndPlaylistsByPlace() {
        val third = WearTrackRow("x", "x", number = 7)
        assertEquals(7, WearTrackListRules.number(WearEntity.ALBUM, third, 2))
        assertEquals(3, WearTrackListRules.number(WearEntity.PLAYLIST, third, 2))
        assertEquals(3, WearTrackListRules.number(WearEntity.ALBUM, third.copy(number = null), 2))
        assertEquals(3, WearTrackListRules.number(WearEntity.ALBUM, third.copy(number = 0), 2))
    }

    @Test
    fun should_formatLengths_like_thePhone() {
        assertEquals("", WearTrackListRules.duration(0))
        assertEquals("0:09", WearTrackListRules.duration(9_999))
        assertEquals("3:07", WearTrackListRules.duration(187_000))
        assertEquals("59:59", WearTrackListRules.duration(3_599_000))
        assertEquals("1:02:03", WearTrackListRules.duration(3_723_000))
    }

    @Test
    fun should_reuseAList_onlyForAFewMinutes() {
        assertTrue(WearTrackListRules.fresh(fetchedAtMs = 1_000, nowMs = 1_000))
        assertTrue(WearTrackListRules.fresh(1_000, 1_000 + WearTrackListRules.FRESH_MS - 1))
        assertFalse(WearTrackListRules.fresh(1_000, 1_000 + WearTrackListRules.FRESH_MS))
        // The clock went back: don't trust it.
        assertFalse(WearTrackListRules.fresh(1_000, 999))
    }

    // ── The server's list with the phone's ratings ────────────────────

    @Test
    fun should_takeThePhonesRatings_when_theWatchReadTheServer() {
        val server = WearTrackList(
            WearEntity.ALBUM,
            "subsonic:al-1",
            tracks = listOf(
                WearTrackRow("subsonic:1", "A", number = 1),
                WearTrackRow("subsonic:2", "B", number = 2, explicit = true),
                WearTrackRow("subsonic:3", "C", number = 3),
            ),
            total = 3,
        )
        val phone = server.copy(
            tracks = listOf(
                WearTrackRow("subsonic:2", "B", rating = 0f),
                WearTrackRow("subsonic:1", "A", rating = 9.1f, explicit = true),
            ),
        )
        val merged = WearTrackListRules.withPhone(server, phone)
        assertEquals(listOf("subsonic:1", "subsonic:2", "subsonic:3"), merged.tracks.map { it.id })
        assertEquals(9.1f, merged.tracks[0].rating)
        assertTrue(merged.tracks[0].explicit)
        assertEquals(0f, merged.tracks[1].rating)
        assertTrue(merged.tracks[1].explicit)
        assertNull(merged.tracks[2].rating)
        assertEquals(server, WearTrackListRules.withPhone(server, null))
        assertEquals(server, WearTrackListRules.withPhone(server, phone.copy(id = "subsonic:al-2")))
    }
}
