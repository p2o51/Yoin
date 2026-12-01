package com.gpo.yoin.shared.wear

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WearProtocolTest {

    @Test
    fun should_roundTripEveryCommand_when_encodedAsTheSealedInterface() {
        val commands = listOf(
            WearCommand.SetPlaying(playing = true),
            WearCommand.Next,
            WearCommand.Previous,
            WearCommand.AdjustVolume(steps = -3),
            WearCommand.Start(WearEntity.ALBUM, "subsonic:al-1", "Titanic Rising", "Weyes Blood"),
            WearCommand.SwitchProfile("p2"),
            WearCommand.Refresh,
            WearCommand.Start(WearEntity.PLAYLIST, "subsonic:pl-1", startTrackId = "subsonic:tr-3", positionMs = 61_000),
            WearCommand.DescribeTrack("subsonic:tr-3"),
        )
        commands.forEach { command ->
            val json = WearJson.encodeToString(WearCommand.serializer(), command)
            assertEquals(command, WearJson.decodeFromString(WearCommand.serializer(), json))
        }
    }

    @Test
    fun should_keepNullRating_when_aClearIsWritten() {
        val write = WearWrite("w1", "p1", "spotify:abc", WearChange.Rating(null), atMs = 5L)
        val back = WearJson.decodeFromString(
            WearWrite.serializer(),
            WearJson.encodeToString(WearWrite.serializer(), write)
        )
        assertEquals(WearChange.Rating(null), back.change)
    }

    @Test
    fun should_roundTripANote_when_dictatedOnTheWatch() {
        val write =
            WearWrite("w2", "p1", "subsonic:1", WearChange.Note("像雾", 61_000, "Satellites", "The Meridians"), 9L)
        val back = WearJson.decodeFromString(
            WearWrite.serializer(),
            WearJson.encodeToString(WearWrite.serializer(), write)
        )
        assertEquals(write, back)
    }

    @Test
    fun should_roundTripAWatchPlay_when_filedForThePhone() {
        val write = WearWrite(
            "w3",
            "p1",
            "subsonic:tr-3",
            WearChange.Played(1_000L, 214_000L, counted = true, "Satellites", "The Meridians", "Glass Orchard", "al-1", "co-1"),
            atMs = 2_000L,
        )
        val json = WearJson.encodeToString(WearWrite.serializer(), write)
        assertTrue(json.contains("\"type\":\"played\""))
        assertEquals(write, WearJson.decodeFromString(WearWrite.serializer(), json))
    }

    @Test
    fun should_readP1Copies_when_P2FieldsAreMissing() {
        // A P1 phone's account list and start command: the P2 fields take their defaults.
        val profile = WearJson.decodeFromString(WearProfile.serializer(), """{"id":"p1","title":"gpo","provider":"subsonic"}""")
        assertFalse(profile.watchPlayable)
        assertNull(profile.loginStamp)
        val start = WearJson.decodeFromString(
            WearCommand.serializer(),
            """{"type":"start","entity":"ALBUM","id":"subsonic:al-1"}""",
        ) as WearCommand.Start
        assertNull(start.startTrackId)
        assertEquals(0L, start.positionMs)
    }

    @Test
    fun should_skipUnknownKeys_when_aNewerPhonePublishesMoreFields() {
        val json = """{"trackId":"subsonic:1","title":"Andromeda","playing":true,"lyrics":"not on the watch"}"""
        val nowPlaying = WearJson.decodeFromString(WearNowPlaying.serializer(), json)
        assertEquals("Andromeda", nowPlaying.title)
        assertTrue(nowPlaying.playing)
    }

    @Test
    fun should_startAtTheMiddle_when_steppingFromUnrated() {
        assertEquals(50, WearRatingSteps.step(WearRatingSteps.UNRATED, 1))
        assertEquals(50, WearRatingSteps.step(WearRatingSteps.UNRATED, -1))
        assertEquals(52, WearRatingSteps.step(WearRatingSteps.UNRATED, 3))
    }

    @Test
    fun should_clearBelowZero_and_stopAtTen_when_stepping() {
        assertEquals(0, WearRatingSteps.step(1, -1))
        assertEquals(WearRatingSteps.UNRATED, WearRatingSteps.step(0, -1))
        assertEquals(WearRatingSteps.UNRATED, WearRatingSteps.step(3, -20))
        assertEquals(100, WearRatingSteps.step(99, 5))
        assertNull(WearRatingSteps.ratingOf(WearRatingSteps.UNRATED))
        assertEquals(0f, WearRatingSteps.ratingOf(0))
    }

    @Test
    fun should_readTenthsWithoutDrift_when_convertingFloats() {
        assertEquals(86, WearRatingSteps.tenthsOf(8.6f))
        assertEquals(100, WearRatingSteps.tenthsOf(9.96f))
        assertEquals("8.6", WearRatingSteps.label(8.6f))
        assertEquals("0.0", WearRatingSteps.label(0f))
        assertEquals("10.0", WearRatingSteps.label(10f))
        assertEquals("–", WearRatingSteps.label(null as Float?))
    }

    @Test
    fun should_runTheClockOnlyWhilePlaying_when_extrapolating() {
        val playing = WearNowPlaying(playing = true, positionMs = 10_000, durationMs = 60_000, snapshotAtMs = 1_000)
        assertEquals(15_000, WearClock.positionAt(playing, nowMs = 6_000))
        assertEquals(60_000, WearClock.positionAt(playing, nowMs = 500_000))
        assertEquals(10_000, WearClock.positionAt(playing.copy(playing = false), nowMs = 6_000))
        assertEquals(10_000, WearClock.positionAt(playing.copy(connecting = true), nowMs = 6_000))
        // A watch clock behind the phone's never runs the position backwards.
        assertEquals(10_000, WearClock.positionAt(playing, nowMs = 0))
    }

    @Test
    fun should_reportAJump_when_thePositionLeavesTheClock() {
        val last = WearNowPlaying(playing = true, positionMs = 10_000, durationMs = 200_000, snapshotAtMs = 0)
        assertFalse(WearClock.jumped(last, reportedMs = 20_500, nowMs = 10_000))
        assertTrue(WearClock.jumped(last, reportedMs = 90_000, nowMs = 10_000))
        assertTrue(WearClock.jumped(last, reportedMs = 0, nowMs = 10_000))
    }

    @Test
    fun should_bucketAges_like_theMemoryWidget() {
        val day = 86_400_000L
        assertNull(WearAge.of(null, 0))
        assertEquals(WearAge.Today, WearAge.of(10 * day, 10 * day + 5))
        assertEquals(WearAge.Days(5), WearAge.of(0, 5 * day))
        assertEquals(WearAge.Months(3), WearAge.of(0, 95 * day))
        assertEquals(WearAge.Years(2), WearAge.of(0, 800 * day))
    }

    @Test
    fun should_giveAPercentage_when_theVolumeHasSteps() {
        assertEquals(60, WearVolume.percent(9, 15))
        assertEquals(0, WearVolume.percent(3, 0))
        assertEquals(100, WearVolume.percent(20, 15))
    }
}
