package com.gpo.yoin.ui.memories

import com.gpo.yoin.data.local.LocalRating
import com.gpo.yoin.data.memory.AlbumMemoryCandidate
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.ui.memories.copy.MemoryTitleKind
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryEntryFormattingTest {

    @Test
    fun should_formatScoresWithSharedRoundingAndFallback_when_valuePresentOrNull() {
        assertEquals("N/A", (null as Float?).formatScore())
        assertEquals("0.0", 0f.formatScore())
        assertEquals("8.4", 8.4f.formatScore())
        assertEquals("10.0", 9.95f.formatScore())
    }

    @Test
    fun should_formatAverageScoreAndRatedSummary_when_ratingsVary() {
        val empty = emptyList<LocalRating>()
        val ratings = listOf(
            LocalRating(songId = "s1", rating = 8.0f, serverRating = 4),
            LocalRating(songId = "s2", rating = null, serverRating = 0),
            LocalRating(songId = "s3", rating = 9.0f, serverRating = 5),
        )

        assertEquals("N/A", empty.averageScoreText())
        assertEquals("8.5", ratings.averageScoreText())
        assertNull(ratedSummaryText(0, 0))
        assertEquals("Based on 1/1 song", ratedSummaryText(1, 1))
        assertEquals("Based on 2/10 songs", ratedSummaryText(2, 10))
    }

    @Test
    fun should_formatDurationsAndCollectionFooter_when_countsAndDurationsVary() {
        assertEquals("45 Sec", formatDurationSeconds(45))
        assertEquals("3 Min 09 Sec", formatDurationSeconds(189))
        assertEquals("1 H 01 Min 05 Sec", formatDurationSeconds(3665))
        assertNull(buildCollectionFooter(songCount = 0, durationSeconds = 0))
        assertEquals("12 Songs", buildCollectionFooter(songCount = 12, durationSeconds = null))
        assertEquals("45 Sec", buildCollectionFooter(songCount = null, durationSeconds = 45))
        assertEquals("10 Songs, 3 Min 09 Sec", buildCollectionFooter(songCount = 10, durationSeconds = 189))
    }

    @Test
    fun should_buildExpectedAlbumReasonChips_when_candidateSignalsVary() {
        val synced = candidate(
            hasAlbumReview = true,
            albumRating = 9.0f,
            ratedTrackCount = 3,
            totalTracks = 10,
            noteCount = 1,
            askAiCount = 2,
            lastPlayedAt = 1_000L,
            neoDbSynced = true,
        )
        val ready = candidate(
            hasAlbumReview = true,
            albumRating = 8.5f,
            noteCount = 3,
            neoDbSynced = false,
        )

        assertEquals(
            listOf(
                "Album review",
                "3/10 songs rated",
                "1 note",
                "Ask AI references",
                "Recently revisited",
                "Synced to NeoDB",
            ),
            buildAlbumReasonChips(synced),
        )
        assertEquals(
            listOf("Album review", "3 notes", "NeoDB ready"),
            buildAlbumReasonChips(ready),
        )
    }

    @Test
    fun should_overlayAndRestoreGeneratedTitles_when_applyingUserMemoryTitle() {
        val withAi = albumEntry(
            title = "In Rainbows",
            memoryTitle = "Late night static",
            memoryTitleKind = MemoryTitleKind.AI,
            generatedMemoryTitle = "Late night static",
            generatedMemoryTitleKind = MemoryTitleKind.AI,
        )
        val userTitled = withAi.withUserMemoryTitle("My October loop")
        val restored = userTitled.withUserMemoryTitle(null)

        assertEquals("My October loop", userTitled.memoryTitle)
        assertEquals(MemoryTitleKind.USER, userTitled.memoryTitleKind)
        assertTrue(userTitled.canRestoreGeneratedTitle())
        assertEquals("Late night static", restored.memoryTitle)
        assertEquals(MemoryTitleKind.AI, restored.memoryTitleKind)
        assertFalse(restored.canRestoreGeneratedTitle())

        val songEntry = withAi.copy(entityType = MemoryEntityType.SONG)
        assertEquals(songEntry, songEntry.withUserMemoryTitle("Ignored"))
    }

    @Test
    fun should_filterAndOrderDiaryTracksAndAttachNotesOnce_when_duplicateTrackIdsExist() {
        val tracks = listOf(
            MemoryTrack(stableId = "1", trackId = "t1", title = "First", artist = "A", durationSeconds = 180, rating = null),
            MemoryTrack(stableId = "2", trackId = "t2", title = "Second", artist = "A", durationSeconds = 200, rating = 9.0f),
            MemoryTrack(stableId = "3", trackId = "t2", title = "Second (dup)", artist = "A", durationSeconds = 200, rating = null),
            MemoryTrack(stableId = "4", trackId = "t3", title = "Third", artist = "A", durationSeconds = 210, rating = null),
        )
        val writings = listOf(
            MemoryWriting(MemoryWriting.Kind.SONG_NOTE, "Unanchored later", 200L, trackId = "t2", positionMs = null),
            MemoryWriting(MemoryWriting.Kind.SONG_NOTE, "At 0:30", 300L, trackId = "t2", positionMs = 30_000L),
            MemoryWriting(MemoryWriting.Kind.SONG_NOTE, "At 0:10", 400L, trackId = "t2", positionMs = 10_000L),
            MemoryWriting(MemoryWriting.Kind.SONG_NOTE, "Unanchored earlier", 100L, trackId = "t2", positionMs = null),
            MemoryWriting(MemoryWriting.Kind.ALBUM_NOTE, "Album thought", 50L),
        )

        val rows = diaryTracks(tracks, writings)

        assertEquals(1, rows.size)
        assertEquals("2", rows.single().track.stableId)
        assertEquals(
            listOf("At 0:10", "At 0:30", "Unanchored earlier", "Unanchored later"),
            rows.single().notes.map(MemoryWriting::text),
        )
    }

    @Test
    fun should_clampFirstHeardAndRejectUnplayedAlbums_when_buildingMemoryPlayHistory() {
        assertNull(memoryPlayHistory(plays = 0, firstPlayedAt = 100L, lastPlayedAt = 200L))
        assertNull(memoryPlayHistory(plays = 4, firstPlayedAt = 100L, lastPlayedAt = null))
        assertEquals(
            MemoryPlayHistory(plays = 4, firstHeardAt = 200L, lastHeardAt = 200L),
            memoryPlayHistory(plays = 4, firstPlayedAt = 300L, lastPlayedAt = 200L),
        )
        assertEquals(
            MemoryPlayHistory(plays = 2, firstHeardAt = 500L, lastHeardAt = 500L),
            memoryPlayHistory(plays = 2, firstPlayedAt = null, lastPlayedAt = 500L),
        )
    }

    @Test
    fun should_projectPlainTextAndUnmatchedTrackNotes_when_buildingMemoryCopyInput() {
        val day1 = Instant.parse("2026-05-01T12:00:00Z").toEpochMilli()
        val day2 = Instant.parse("2026-05-02T12:00:00Z").toEpochMilli()
        val review = MemoryWriting(MemoryWriting.Kind.REVIEW, "**Warm** synth", day2)
        val albumNote = MemoryWriting(MemoryWriting.Kind.ALBUM_NOTE, "*Quiet* opener", day1)
        val orphanSongNote = MemoryWriting(
            kind = MemoryWriting.Kind.SONG_NOTE,
            text = "Fadeout",
            writtenAt = day2,
            trackId = "missing",
            trackTitle = "Bonus Track",
            positionMs = 45_000L,
        )

        val input = memoryCopyInput(
            albumName = "Ambient 1",
            aiTitle = "Airport glow",
            review = review,
            writings = listOf(review, orphanSongNote, albumNote),
            tracks = listOf(
                MemoryTrack(
                    stableId = "1",
                    title = "1/1",
                    artist = "Eno",
                    durationSeconds = 990,
                    rating = 9.5f,
                    number = 1,
                    trackId = "t1",
                ),
            ),
            ratedTracks = 1,
            totalTracks = 4,
            albumScore = 9.0f,
            history = MemoryPlayHistory(plays = 5, firstHeardAt = day1, lastHeardAt = day2),
            zone = ZoneOffset.UTC,
        )

        assertEquals("Warm synth", input.review)
        assertEquals(LocalDate.of(2026, 5, 2), input.reviewWrittenOn)
        assertEquals(2, input.notes.size)
        assertEquals("Quiet opener", input.notes[0].text)
        assertNull(input.notes[0].track)
        assertEquals("Fadeout", input.notes[1].text)
        assertEquals(Int.MAX_VALUE, input.notes[1].track?.number)
        assertEquals("Bonus Track", input.notes[1].track?.title)
        assertEquals(5, input.listening?.plays)
        assertEquals(LocalDate.of(2026, 5, 1), input.listening?.firstHeard)
    }

    private fun candidate(
        hasAlbumReview: Boolean = false,
        albumRating: Float? = null,
        ratedTrackCount: Int = 0,
        totalTracks: Int = 0,
        noteCount: Int = 0,
        askAiCount: Int = 0,
        lastPlayedAt: Long? = null,
        neoDbSynced: Boolean = false,
    ) = AlbumMemoryCandidate(
        profileId = "p1",
        provider = MediaId.PROVIDER_SUBSONIC,
        albumId = "a1",
        albumName = "Album",
        artistName = "Artist",
        totalTracks = totalTracks,
        ratedTrackCount = ratedTrackCount,
        ratingCoverage = 0f,
        averageSongRating = null,
        albumRating = albumRating,
        hasAlbumReview = hasAlbumReview,
        noteCount = noteCount,
        askAiCount = askAiCount,
        firstPlayedAt = null,
        lastPlayedAt = lastPlayedAt,
        playCount = 0,
        neoDbSynced = neoDbSynced,
        isMemoryEligible = true,
        year = 2020,
        durationSeconds = null,
        coverArtUrl = null,
    )

    private fun albumEntry(
        title: String,
        memoryTitle: String?,
        memoryTitleKind: MemoryTitleKind,
        generatedMemoryTitle: String?,
        generatedMemoryTitleKind: MemoryTitleKind?,
    ) = MemoryEntry(
        stableId = "album:a1",
        sourceActivityId = 1L,
        entityType = MemoryEntityType.ALBUM,
        entityId = "a1",
        entityProvider = MediaId.PROVIDER_SUBSONIC,
        title = title,
        supportingText = "Artist",
        metaText = null,
        coverArtUrl = null,
        timestamp = 0L,
        scoreText = "9.0",
        scoreSupportingText = null,
        footerText = null,
        memoryTitle = memoryTitle,
        memoryTitleKind = memoryTitleKind,
        generatedMemoryTitle = generatedMemoryTitle,
        generatedMemoryTitleKind = generatedMemoryTitleKind,
        playbackSongs = emptyList(),
        tracks = emptyList(),
    )
}
