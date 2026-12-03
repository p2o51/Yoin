package com.gpo.yoin.data.cache

import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailCacheStoreTest {
    private var now = 1_000L

    @Test
    fun should_trimToLowWatermark_when_overBudget() = runTest {
        val row = rowLength()
        val dao = FakeDetailCacheDao()
        // Three rows fit under the cap; a fourth crosses it, and the trim then goes down to two.
        val store = store(dao, maxBytes = 3 * row + row / 2, trimTargetBytes = 2 * row)

        (1..4).forEach { n -> write(store, n) }

        assertEquals(setOf(id(3), id(4)), dao.entityIds)
        assertEquals(1, dao.evictionScans)

        // The room the trim left: the next write fits without another scan.
        write(store, 5)

        assertEquals(setOf(id(3), id(4), id(5)), dao.entityIds)
        assertEquals(1, dao.evictionScans)
    }

    @Test
    fun should_trimBelowCap_when_onlyMaxBytesIsSet() = runTest {
        val row = rowLength()
        val dao = FakeDetailCacheDao()
        // No trim target given: it follows the cap (5/6 of it, here just under three rows).
        val store = store(dao, maxBytes = 3 * row + row / 2)

        (1..4).forEach { n -> write(store, n) }

        assertEquals(setOf(id(3), id(4)), dao.entityIds)
    }

    @Test
    fun should_rejectTrimTarget_when_aboveCap() {
        assertThrows(IllegalArgumentException::class.java) {
            DetailCacheStore(FakeDetailCacheDao(), maxBytes = 1_000L, trimTargetBytes = 2_000L)
        }
    }

    @Test
    fun should_keepServedRow_when_trimRunsBeforeItsTouchLands() = runTest {
        val row = rowLength()
        val dao = FakeDetailCacheDao()
        val store = store(dao, maxBytes = 3 * row + row / 2, trimTargetBytes = 2 * row)
        (1..3).forEach { n -> write(store, n) }
        // Row 1, the oldest, is served; its LRU touch is still on its way …
        dao.touchGate = CompletableDeferred()
        store.readAlbum(PROFILE, id(1))!!.value()

        // … when a write crosses the cap: the trim takes the next-oldest rows instead.
        write(store, 4)

        assertEquals(setOf(id(1), id(4)), dao.entityIds)
    }

    @Test
    fun should_keepRowJustWritten_when_itAloneIsOverBudget() = runTest {
        val row = rowLength()
        val dao = FakeDetailCacheDao()
        val store = store(dao, maxBytes = row / 2, trimTargetBytes = 0)

        write(store, 1)
        assertEquals(setOf(id(1)), dao.entityIds)

        write(store, 2)
        assertEquals(setOf(id(2)), dao.entityIds)
    }

    @Test
    fun should_skipWrite_when_noLongerCurrent() = runTest {
        val dao = FakeDetailCacheDao()
        val store = store(dao)

        store.writeAlbum(PROFILE, id(1), album(1), stillCurrent = { false })

        assertTrue(dao.entityIds.isEmpty())
    }

    @Test
    fun should_serveDiskRowBeforeTouchCompletes_when_readingHit() = runTest {
        val dao = FakeDetailCacheDao()
        val store = store(dao)
        write(store, 1)
        // The LRU touch never finishes: serving the row must not wait for it.
        dao.touchGate = CompletableDeferred()

        val served = store.readAlbum(PROFILE, id(1))!!.value()

        assertEquals("Album 1", served?.name)
    }

    @Test
    fun should_serveKeptRow_when_pastMaxAge() = runTest {
        val dao = FakeDetailCacheDao()
        val kept = id(1)
        val store = DetailCacheStore(
            dao = dao,
            clock = { now },
            scope = backgroundScope,
            keeps = { _, _, id -> id == kept },
        )
        write(store, 1)
        write(store, 2)
        now += DetailCacheStore.DEFAULT_MAX_AGE_MS + 1

        // A downloaded album's page still opens; the other row ages out as before.
        assertEquals("Album 1", store.readAlbum(PROFILE, id(1))?.value()?.name)
        assertNull(store.readAlbum(PROFILE, id(2)))
        assertEquals(setOf(id(1)), dao.entityIds)
    }

    @Test
    fun should_spareKeptRows_when_purgingExpired() = runTest {
        val dao = FakeDetailCacheDao()
        val kept = id(2)
        val store = DetailCacheStore(
            dao = dao,
            clock = { now },
            scope = backgroundScope,
            keeps = { _, kind, id -> kind == DetailCacheStore.KIND_ALBUM && id == kept },
        )
        (1..3).forEach { n -> write(store, n) }
        now += DetailCacheStore.DEFAULT_MAX_AGE_MS + 10_000L

        store.purgeExpired()

        assertEquals(setOf(id(2)), dao.entityIds)
    }

    @Test
    fun should_skipKeptRows_when_trimming() = runTest {
        val row = rowLength()
        val dao = FakeDetailCacheDao()
        val kept = id(1)
        val store = DetailCacheStore(
            dao = dao,
            clock = { now },
            maxBytes = 3 * row + row / 2,
            trimTargetBytes = 2 * row,
            scope = backgroundScope,
            keeps = { _, _, id -> id == kept },
        )

        (1..4).forEach { n -> write(store, n) }

        // Row 1 is the oldest but downloaded: the trim takes rows 2 and 3 instead.
        assertEquals(setOf(id(1), id(4)), dao.entityIds)
    }

    @Test
    fun should_keepOnlyTheHoldingProfilesRow_when_keepsNamesAProfile() = runTest {
        val dao = FakeDetailCacheDao()
        val store = DetailCacheStore(
            dao = dao,
            clock = { now },
            scope = backgroundScope,
            keeps = { profileId, _, _ -> profileId == PROFILE },
        )
        now += 1_000L
        store.writeAlbum(PROFILE, id(1), album(1))
        store.writeAlbum(OTHER_PROFILE, id(1), album(1))
        now += DetailCacheStore.DEFAULT_MAX_AGE_MS + 1

        store.purgeExpired()

        assertEquals("Album 1", store.readAlbum(PROFILE, id(1))?.value()?.name)
        assertNull(store.readAlbum(OTHER_PROFILE, id(1)))
    }

    @Test
    fun should_chunkDeletesBy200PerProfileAndKind_when_trimmingManyRows() = runTest {
        val dao = FakeDetailCacheDao()
        write(store(dao), 100)
        val threeDigitRow = dao.jsonLength(PROFILE, "ALBUM", id(100))!!
        dao.deleteProfile(PROFILE)

        val trimStore = store(
            dao = dao,
            maxBytes = 460 * threeDigitRow + threeDigitRow / 2,
            trimTargetBytes = 5 * threeDigitRow,
        )
        (100..549).forEach { n -> trimStore.writeAlbum(PROFILE, id(n), album(n)).also { now += 10L } }
        (900..909).forEach { n -> trimStore.writeAlbum(OTHER_PROFILE, id(n), album(n)).also { now += 10L } }
        assertEquals(0, dao.evictionScans)

        // Cross maxBytes: evicts 450 rows from PROFILE (3 chunks of <=200) and 6 from OTHER_PROFILE (1 chunk).
        write(trimStore, 550)

        assertEquals(1, dao.evictionScans)
        assertEquals(4, dao.deleteBatchCalls)
        assertEquals(setOf(id(906), id(907), id(908), id(909), id(550)), dao.entityIds)
    }

    @Test
    fun should_spareRowRefreshedBetweenScanAndDelete_when_purgingExpired() = runTest {
        val dao = FakeDetailCacheDao()
        val store = store(dao)
        write(store, 1)
        write(store, 2)
        now += DetailCacheStore.DEFAULT_MAX_AGE_MS + 10_000L

        // Simulate row 1 being refreshed concurrently right after cachedBefore(cutoff) snapshots victims.
        dao.onCachedBeforeReturned = {
            dao.onCachedBeforeReturned = null
            store.writeAlbum(PROFILE, id(1), album(1))
        }
        store.purgeExpired()

        assertEquals(setOf(id(1)), dao.entityIds)
    }

    @Test
    fun should_readLibrarySongsBackPerAccount_when_keptAndForgottenWithTheProfile() = runTest {
        val dao = FakeDetailCacheDao()
        val store = store(dao)
        val songs = listOf(song("2", "Beta"), song("1", "Alpha"))

        store.writeLibrarySongs(PROFILE, MediaId.PROVIDER_APPLE_MUSIC, songs)

        // In the order written (Library's), each song whole.
        assertEquals(songs, store.readLibrarySongs(PROFILE, MediaId.PROVIDER_APPLE_MUSIC)?.value())
        assertNull(store.readLibrarySongs(OTHER_PROFILE, MediaId.PROVIDER_APPLE_MUSIC))
        // A name-region change forgets the account's rows, the kept songs with them.
        store.removeProfile(PROFILE)
        assertNull(store.readLibrarySongs(PROFILE, MediaId.PROVIDER_APPLE_MUSIC))
    }

    private fun song(id: String, title: String) = Track(
        id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, id),
        title = title,
        artist = "Artist",
        artistId = null,
        album = "Album",
        albumId = null,
        coverArt = CoverRef.Url("https://example.com/$id/600x600bb.jpg"),
        durationSec = 200,
        trackNumber = 1,
        year = 2024,
        genre = null,
        userRating = null,
        extras = mapOf("appleMusicCatalogId" to id),
    )

    /** One album row's stored JSON length (every test album encodes to the same length). */
    private suspend fun TestScope.rowLength(): Long {
        val dao = FakeDetailCacheDao()
        write(store(dao), 1)
        return dao.jsonLength(PROFILE, "ALBUM", id(1))!!
    }

    /** A store on [dao]; without [trimTargetBytes] the store's own default (it follows [maxBytes]). */
    private fun TestScope.store(
        dao: FakeDetailCacheDao,
        maxBytes: Long = DetailCacheStore.DEFAULT_MAX_BYTES,
        trimTargetBytes: Long? = null
    ) = if (trimTargetBytes == null) {
        DetailCacheStore(dao = dao, clock = { now }, maxBytes = maxBytes, scope = backgroundScope)
    } else {
        DetailCacheStore(
            dao = dao,
            clock = { now },
            maxBytes = maxBytes,
            trimTargetBytes = trimTargetBytes,
            scope = backgroundScope
        )
    }

    private suspend fun write(store: DetailCacheStore, n: Int) {
        now += 1_000L
        store.writeAlbum(PROFILE, id(n), album(n))
    }

    private fun id(n: Int) = MediaId(MediaId.PROVIDER_SUBSONIC, "al-$n").toString()

    private fun album(n: Int) = Album(
        id = MediaId(MediaId.PROVIDER_SUBSONIC, "al-$n"),
        name = "Album $n",
        artist = "Artist",
        artistId = null,
        coverArt = null,
        songCount = 0,
        durationSec = 0,
        year = 2020,
        genre = null
    )

    private companion object {
        const val PROFILE = "profile-1"
        const val OTHER_PROFILE = "profile-2"
    }
}
