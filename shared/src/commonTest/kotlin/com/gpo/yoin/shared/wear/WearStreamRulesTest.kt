package com.gpo.yoin.shared.wear

import com.gpo.yoin.shared.scrobble.ScrobbleSnapshot
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WearStreamRulesTest {

    // ── Sign-in grant ────────────────────────────────────────────────

    @Test
    fun should_matchTheSubsonicSpecVector_when_makingAToken() {
        // Golden vector from the Subsonic API docs ("Authentication"): password sesame, salt c19b2d.
        assertEquals("26719a1196d2a940705a59634eb18eab", WearLoginRules.token("sesame", "c19b2d"))
    }

    @Test
    fun should_stampServerAndUser_when_normalisingTheUrl() {
        // Golden: md5("yoin-wear-login\nhttps://music.example.net\ngpo").take(16)
        assertEquals("71e54c98cdd21385", WearLoginRules.stamp("https://music.example.net", "gpo"))
        assertEquals(
            WearLoginRules.stamp("https://music.example.net", "gpo"),
            WearLoginRules.stamp("  https://music.example.net/ ", "gpo"),
        )
        assertFalse(WearLoginRules.stamp("https://music.example.net", "gpo") == WearLoginRules.stamp("https://music.example.net", "chen"))
    }

    @Test
    fun should_carryOnlyTokenAndSalt_when_grantingTheWatch() {
        val grant = WearLoginRules.grant("p1", "https://music.example.net/", "gpo", "hunter2", nowMs = 7L, random = Random(51))
        assertEquals(16, grant.salt.length)
        assertTrue(grant.salt.all { it in "abcdef0123456789" })
        assertEquals(WearLoginRules.token("hunter2", grant.salt), grant.token)
        assertEquals("https://music.example.net", grant.serverUrl)
        assertEquals(WearLoginRules.stamp("https://music.example.net", "gpo"), grant.stamp)
        val wire = WearJson.encodeToString(WearLoginGrant.serializer(), WearLoginGrant(ok = true, login = grant))
        assertFalse("hunter2" in wire, "the password must never be on the wire")
        assertFalse(grant.token in grant.toString() || grant.salt in grant.toString(), "toString leaks the token")
    }

    @Test
    fun should_useFreshSalts_when_grantingTwice() {
        val a = WearLoginRules.grant("p1", "https://h", "u", "pw", 0L)
        val b = WearLoginRules.grant("p1", "https://h", "u", "pw", 0L)
        assertFalse(a.salt == b.salt && a.token == b.token)
    }

    @Test
    fun should_keepTheWireNames_when_encodingTheGrant() {
        val login = WearSubsonicLogin("p1", "https://h", "u", "t0k", "s4lt", "st", 9L)
        assertEquals(
            """{"ok":true,"login":{"profileId":"p1","serverUrl":"https://h","username":"u","token":"t0k","salt":"s4lt",""" +
                """"stamp":"st","grantedAtMs":9},"error":null}""",
            WearJson.encodeToString(WearLoginGrant.serializer(), WearLoginGrant(ok = true, login = login)),
        )
        assertEquals(
            """{"profileId":"p2"}""",
            WearJson.encodeToString(WearLoginRequest.serializer(), WearLoginRequest("p2")),
        )
    }

    @Test
    fun should_forgetTheGrant_when_theAccountGoesOrChanges() {
        val stamp = WearLoginRules.stamp("https://h", "u")
        val login = WearSubsonicLogin("p1", "https://h", "u", "t", "s", stamp)
        val profile = WearProfile("p1", "u", "h", "subsonic", watchPlayable = true, loginStamp = stamp)
        assertTrue(WearLoginRules.keep(login, listOf(profile), listKnown = true))
        // Removed on the phone.
        assertFalse(WearLoginRules.keep(login, listOf(profile.copy(id = "p9")), listKnown = true))
        assertFalse(WearLoginRules.keep(login, emptyList(), listKnown = true))
        // Signed in to another server or as another user.
        assertFalse(WearLoginRules.keep(login, listOf(profile.copy(loginStamp = "other")), listKnown = true))
        // No longer streamable (credentials unreadable on the phone).
        assertFalse(WearLoginRules.keep(login, listOf(profile.copy(watchPlayable = false)), listKnown = true))
        // Nothing published yet: never wipe on missing data.
        assertTrue(WearLoginRules.keep(login, emptyList(), listKnown = false))
    }

    // ── Where a start plays ──────────────────────────────────────────

    private val subsonic = WearProfile("p1", "gpo", "h", "subsonic", active = true, watchPlayable = true, loginStamp = "s")
    private val spotify = WearProfile("p2", "Chen", null, "spotify", active = true)

    @Test
    fun should_explainWhyNot_when_theWatchCantStream() {
        assertEquals(WatchReadiness.UNSUPPORTED, WearPlayRules.readiness(spotify, signedIn = false, phoneConnected = true, online = true))
        assertEquals(WatchReadiness.UNSUPPORTED, WearPlayRules.readiness(null, signedIn = true, phoneConnected = true, online = true))
        assertEquals(WatchReadiness.NEEDS_PHONE, WearPlayRules.readiness(subsonic, signedIn = false, phoneConnected = false, online = true))
        assertEquals(WatchReadiness.OFFLINE, WearPlayRules.readiness(subsonic, signedIn = true, phoneConnected = true, online = false))
        assertEquals(WatchReadiness.NEEDS_GRANT, WearPlayRules.readiness(subsonic, signedIn = false, phoneConnected = true, online = true))
        assertEquals(WatchReadiness.READY, WearPlayRules.readiness(subsonic, signedIn = true, phoneConnected = false, online = true))
    }

    @Test
    fun should_defaultToThePhone_when_nothingPlaysOnTheWatch() {
        assertEquals(WearPlace.PHONE, WearPlayRules.place(null, watchSession = false, readiness = WatchReadiness.READY))
        assertEquals(WearPlace.WATCH, WearPlayRules.place(null, watchSession = true, readiness = WatchReadiness.READY))
        assertEquals(WearPlace.WATCH, WearPlayRules.place(WearPlace.WATCH, watchSession = false, readiness = WatchReadiness.NEEDS_GRANT))
        assertEquals(WearPlace.PHONE, WearPlayRules.place(WearPlace.PHONE, watchSession = true, readiness = WatchReadiness.READY))
        // Spotify / Apple Music: always the phone.
        assertEquals(WearPlace.PHONE, WearPlayRules.place(WearPlace.WATCH, watchSession = true, readiness = WatchReadiness.UNSUPPORTED))
    }

    @Test
    fun should_startAtTheSong_when_movingItAcross() {
        assertEquals(2, WearPlayRules.startIndex(listOf("subsonic:a", "subsonic:b", "subsonic:c"), "subsonic:c"))
        assertEquals(0, WearPlayRules.startIndex(listOf("subsonic:a"), "subsonic:zz"))
        assertEquals(0, WearPlayRules.startIndex(listOf("subsonic:a"), null))
    }

    // ── Counting the watch's plays ───────────────────────────────────

    private class Clock {
        var mono = 0L
        var wall = 1_000_000L

        fun advance(ms: Long) {
            mono += ms
            wall += ms
        }
    }

    private fun snap(key: String, song: String, playing: Boolean, pos: Long, dur: Long = 200_000L) =
        ScrobbleSnapshot(profileId = "p1", songId = song, playKey = key, isPlaying = playing, positionMs = pos, durationMs = dur)

    @Test
    fun should_reportOneCountedPlay_when_listenedPastHalf() {
        val clock = Clock()
        val log = WearPlayLog(monotonicMs = { clock.mono }, wallMs = { clock.wall })
        assertTrue(log.update(snap("e1", "a", true, 0)).isEmpty())
        val startedAt = clock.wall
        clock.advance(100_000)
        val records = log.update(snap("e1", "a", true, 100_000))
        assertEquals(listOf(WearPlayLog.Record("p1", "a", startedAt, counted = true)), records)
        // The song ending afterwards adds nothing: one play, one record.
        clock.advance(100_000)
        assertTrue(log.update(snap("e2", "b", true, 0)).isEmpty())
    }

    @Test
    fun should_reportAHistoryOnlyPlay_when_skippedEarly() {
        val clock = Clock()
        val log = WearPlayLog(monotonicMs = { clock.mono }, wallMs = { clock.wall })
        log.update(snap("e1", "a", true, 0))
        val startedAt = clock.wall
        clock.advance(20_000)
        val records = log.update(snap("e2", "b", true, 0))
        assertEquals(listOf(WearPlayLog.Record("p1", "a", startedAt, counted = false)), records)
        assertEquals(100_000L, log.msUntilCount())
    }

    @Test
    fun should_leaveHistoryToThePhone_when_theSongCameFromOrWentToIt() {
        val clock = Clock()
        val log = WearPlayLog(monotonicMs = { clock.mono }, wallMs = { clock.wall })
        log.continued("e1")
        log.update(snap("e1", "a", true, 120_000))
        clock.advance(10_000)
        assertTrue(log.update(snap("e2", "b", true, 0)).isEmpty(), "the phone already filed song a")
        clock.advance(5_000)
        log.handOff()
        assertTrue(log.update(null).isEmpty(), "the phone files song b once it plays there")
    }

    @Test
    fun should_notCountPausedTime_when_pausedHalfway() {
        val clock = Clock()
        val log = WearPlayLog(monotonicMs = { clock.mono }, wallMs = { clock.wall })
        log.update(snap("e1", "a", true, 0))
        clock.advance(50_000)
        log.update(snap("e1", "a", false, 50_000))
        clock.advance(600_000)
        assertNull(log.msUntilCount())
        assertTrue(log.update(snap("e1", "a", false, 50_000)).isEmpty())
    }
}
