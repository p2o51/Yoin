package com.gpo.yoin.widget

import com.gpo.yoin.data.memory.AlbumMemoryCandidate
import com.gpo.yoin.data.profile.ProviderKind
import com.gpo.yoin.ui.memories.MemoryOtherProfile
import com.gpo.yoin.ui.memories.MemoryProfileSource
import com.gpo.yoin.ui.memories.OtherMemoryProfiles
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The Memories widget's pool is the Memories deck's: every account's memories, not only the account in use's
 * (a Spotify account in use with the memories written on a Subsonic account showed "No memories yet").
 */
class MemoryWidgetPoolTest {

    private fun candidate(profileId: String, provider: String, albumId: String) = AlbumMemoryCandidate(
        profileId = profileId,
        provider = provider,
        albumId = albumId,
        albumName = albumId,
        artistName = null,
        totalTracks = 10,
        ratedTrackCount = 10,
        ratingCoverage = 1f,
        averageSongRating = 8f,
        albumRating = null,
        hasAlbumReview = true,
        noteCount = 2,
        askAiCount = 0,
        firstPlayedAt = null,
        lastPlayedAt = null,
        playCount = 0,
        neoDbSynced = false,
        isMemoryEligible = true,
        year = null,
        durationSeconds = null,
        coverArtUrl = null,
    )

    private fun source(id: String, provider: String) =
        MemoryProfileSource(MemoryOtherProfile(id, id, kind = ProviderKind.SUBSONIC), provider) { _, _ -> null }

    @Test
    fun should_includeAnotherAccountsMemories_when_theAccountInUseHasNone() = runTest {
        val navidrome = source("navidrome", "subsonic")
        val written = listOf(candidate("navidrome", "subsonic", "a1"), candidate("navidrome", "subsonic", "a2"))

        val pool = memoryWidgetCandidates(
            own = { emptyList() },
            others = OtherMemoryProfiles { listOf(navidrome) },
            otherCandidates = { if (it.profile.id == "navidrome") written else emptyList() },
        )

        assertEquals(written.map { it.sessionId }, pool?.map { it.sessionId })
    }

    @Test
    fun should_keepTheAccountInUseFirst_andSkipAFailingAccount() = runTest {
        val mine = listOf(candidate("spotify-1", "spotify", "s1"))
        val theirs = listOf(candidate("navidrome", "subsonic", "a1"))

        val pool = memoryWidgetCandidates(
            own = { mine },
            others = OtherMemoryProfiles { listOf(source("broken", "subsonic"), source("navidrome", "subsonic")) },
            otherCandidates = { if (it.profile.id == "broken") error("unreachable") else theirs },
        )

        assertEquals((mine + theirs).map { it.sessionId }, pool?.map { it.sessionId })
    }

    @Test
    fun should_beUnread_notEmpty_when_theAccountInUseCannotBeRead() = runTest {
        val pool = memoryWidgetCandidates(
            own = { error("source not up") },
            others = OtherMemoryProfiles { listOf(source("navidrome", "subsonic")) },
            otherCandidates = { listOf(candidate("navidrome", "subsonic", "a1")) },
        )

        assertNull(pool)
    }
}
