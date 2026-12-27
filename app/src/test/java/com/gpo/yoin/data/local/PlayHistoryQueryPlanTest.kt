package com.gpo.yoin.data.local

import androidx.room.Room
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.testutil.MainDispatcherRule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The play_history reads behind Home, Echoes, the album page and a song change go through an index that narrows them
 * to the song, the album or the time asked for, not through the whole history. The SQL is what Room runs for the DAO
 * call, so a changed query is checked as changed.
 */
@RunWith(RobolectricTestRunner::class)
class PlayHistoryQueryPlanTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val ran = java.util.concurrent.CopyOnWriteArrayList<Pair<String, List<Any?>>>()
    private lateinit var database: YoinDatabase

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            YoinDatabase::class.java,
        )
            .allowMainThreadQueries()
            .setQueryCallback({ sql, args -> ran += sql to args }, Runnable::run)
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun should_searchBySong_when_readingOneSongsPlays() = runTest {
        val plays = database.playHistoryDao()
        assertSearches(BY_SONG, "songId=? AND playedAt=?") { plays.countAt("s", PROVIDER, PROFILE, 1L) }
        assertSearches(BY_SONG, "songId=?") { plays.getMostRecentPlay("s", PROVIDER, PROFILE) }
        assertSearches(BY_SONG, "songId=?") { plays.getPlayCount("s", PROVIDER, PROFILE).first() }
        assertSearches(BY_SONG, "songId=?") {
            plays.observeSongPlayCounts(listOf("s", "t"), PROVIDER, PROFILE).first()
        }
        assertSearches(BY_SONG, "songId=?") { plays.getRediscoverSongs(PROFILE, PROVIDER, 1L, 10) }
    }

    @Test
    fun should_searchBySong_when_namingTheAlbumsOfNotesAndRatings() = runTest {
        assertSearches(BY_SONG, "songId=?") { database.memoryLedgerDao().songNotes() }
        assertSearches(BY_SONG, "songId=?", times = 2) { database.memoryLedgerDao().trackRatings() }
        assertSearches(BY_SONG, "songId=?") { database.albumLinkDao().notedSongs(PROFILE, PROVIDER) }
        assertSearches(BY_SONG, "songId=?", times = 2) { database.albumLinkDao().ratedSongs(PROFILE, PROVIDER) }
        assertSearches(BY_SONG, "songId=?") { database.trackAlbumLinkDao().getUnlinkedTracks(PROFILE, PROVIDER, 10) }
        assertSearches(BY_SONG, "songId=?", times = 2) {
            database.noteMentionDao().observeSongNotesWithMentions().first()
        }
    }

    @Test
    fun should_searchByAlbum_when_readingOneAlbumsPlays() = runTest {
        val plays = database.playHistoryDao()
        val albums = listOf("a", "b")
        assertSearches(BY_ALBUM, "albumId=?") { plays.getAlbumLastPlayed("a", PROVIDER, PROFILE) }
        assertSearches(BY_ALBUM, "albumId=?") { plays.observeAlbumPlayStats("a", PROVIDER, PROFILE).first() }
        assertSearches(BY_ALBUM, "albumId=?") { plays.getAlbumAggregatesFor(PROFILE, PROVIDER, albums) }
        assertSearches(BY_ALBUM, "albumId=?") { plays.getAlbumPlayCounts(PROFILE, PROVIDER, albums) }
        assertSearches(BY_ALBUM, "albumId=?") {
            database.localRatingDao().getRatedAlbumIds(PROVIDER, PROFILE, albums)
        }
        assertSearches(BY_ALBUM, "albumId=?") { database.noteMentionDao().observeAlbumNotesWithMentions().first() }
        assertSearches(BY_ALBUM, "albumId=?", times = 3) {
            database.noteMentionDao().observeReviewsWithMentions().first()
        }
    }

    /** These read every play of the account (or of all): the index hands them over by album, with nothing to sort. */
    @Test
    fun should_groupWithoutSorting_when_readingEveryAlbumsPlays() = runTest {
        val plays = database.playHistoryDao()
        assertGroups { plays.getAlbumAggregates(PROFILE, PROVIDER, 10) }
        assertGroups { plays.observeAlbumLastPlayed(PROFILE, PROVIDER).first() }
        assertGroups { database.albumLinkDao().playedAlbums(PROFILE, PROVIDER) }
        assertGroups { database.memoryLedgerDao().albumFacts() }
    }

    @Test
    fun should_searchByTime_when_readingPlaysOfADay() = runTest {
        assertSearches(BY_TIME, "playedAt>? AND playedAt<?") { database.echoesDao().albumPlays(1L, 2L) }
        assertSearches(BY_TIME, narrowedTo = null) { database.echoesDao().firstPlayAt() }
        assertSearches(BY_ACCOUNT_TIME, "provider=?") {
            database.playHistoryDao().getRecentHistory(PROFILE, PROVIDER, 10).first()
        }
        assertSearches(BY_ACCOUNT_TIME, "provider=?") {
            database.playHistoryDao().observeMostRecent(PROFILE, PROVIDER).first()
        }
    }

    /**
     * Reads that take one row of several without saying which (LIMIT 1 with no order) took the earliest play, as the
     * account's index is in play order. The song's index keeps that, whatever order the plays were filed in.
     */
    @Test
    fun should_takeTheEarliestPlay_when_theLaterOneWasFiledFirst() = runTest {
        val plays = database.playHistoryDao()
        plays.insert(play(albumId = "later", playedAt = 200L))
        plays.insert(play(albumId = "earlier", playedAt = 100L))
        database.openHelper.writableDatabase.execSQL(
            "INSERT INTO local_ratings (songId, profileId, provider, rating, serverRating, needsSync, updatedAt) " +
                "VALUES ('s', '$PROFILE', '$PROVIDER', 5.0, 0, 0, 1)",
        )

        assertEquals(listOf("earlier"), database.memoryLedgerDao().trackRatings().map { it.linkedAlbumId })
        assertEquals("later", plays.getMostRecentPlay("s", PROVIDER, PROFILE)?.albumId)
    }

    private suspend fun assertSearches(
        index: String,
        narrowedTo: String?,
        times: Int = 1,
        read: suspend () -> Unit,
    ) {
        val plan = planOf(read)
        val reads = plan.filter { "index_play_history" in it || "play_history" in it.split(' ') }
        val message = plan.joinToString("\n")
        assertEquals(message, times, reads.size)
        reads.forEach { step ->
            assertTrue(message, step.startsWith("SEARCH ") && index in step.split(' '))
            if (narrowedTo != null) assertTrue(message, step.endsWith("$narrowedTo)"))
        }
    }

    private suspend fun assertGroups(read: suspend () -> Unit) {
        val plan = planOf(read)
        val message = plan.joinToString("\n")
        assertTrue(message, plan.any { BY_ALBUM in it.split(' ') })
        assertTrue(message, plan.none { "FOR GROUP BY" in it })
    }

    /** SQLite's plan for the play_history query [read] ran. */
    private suspend fun planOf(read: suspend () -> Unit): List<String> {
        ran.clear()
        read()
        val (sql, args) = ran.single { (sql, _) -> sql.startsWith("SELECT") && "play_history" in sql }
        return database.openHelper.readableDatabase
            .query(SimpleSQLiteQuery("EXPLAIN QUERY PLAN $sql", args.toTypedArray()))
            .use { rows ->
                val detail = rows.getColumnIndexOrThrow("detail")
                buildList { while (rows.moveToNext()) add(rows.getString(detail)) }
            }
    }

    private fun play(albumId: String, playedAt: Long) = PlayHistory(
        songId = "s",
        profileId = PROFILE,
        provider = PROVIDER,
        title = "Song",
        artist = "Artist",
        album = "Album",
        albumId = albumId,
        coverArtId = null,
        playedAt = playedAt,
        durationMs = 1000L,
        completedPercent = 1f,
    )

    private companion object {
        const val PROFILE = "profile-a"
        const val PROVIDER = MediaId.PROVIDER_SUBSONIC
        const val BY_ACCOUNT_TIME = "index_play_history_profileId_provider_playedAt"
        const val BY_SONG = "index_play_history_profileId_provider_songId_playedAt"
        const val BY_ALBUM = "index_play_history_profileId_provider_albumId_playedAt"
        const val BY_TIME = "index_play_history_playedAt"
    }
}
