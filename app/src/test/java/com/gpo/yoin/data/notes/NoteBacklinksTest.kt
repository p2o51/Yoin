package com.gpo.yoin.data.notes

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.gpo.yoin.data.local.AlbumNote
import com.gpo.yoin.data.local.AlbumRating
import com.gpo.yoin.data.local.PlayHistory
import com.gpo.yoin.data.local.SongNote
import com.gpo.yoin.data.local.TrackAlbumLink
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.notes.MentionKind
import com.gpo.yoin.shared.notes.NoteMarkup
import com.gpo.yoin.shared.notes.NoteMention
import com.gpo.yoin.testutil.MainDispatcherRule
import kotlinx.coroutines.flow.MutableStateFlow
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

@RunWith(RobolectricTestRunner::class)
class NoteBacklinksTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val sub = MediaId.PROVIDER_SUBSONIC
    private val titanic = BacklinkTarget.Album(
        id = MediaId.subsonic("al-weyes"),
        title = "Titanic Rising",
        artist = "Weyes Blood",
        tracks = listOf(
            BacklinkTrack(MediaId.subsonic("t-alot"), "A Lot's Gonna Change", "Weyes Blood"),
            BacklinkTrack(MediaId.subsonic("t-andromeda"), "Andromeda", "Weyes Blood"),
        ),
    )

    private fun link(kind: MentionKind, provider: String, id: String, title: String, artist: String? = null, album: String? = null) =
        NoteMarkup.serializeMention(NoteMention(kind, provider, id, title, artist, album))

    // ── pure matching ───────────────────────────────────────────────────

    @Test
    fun should_countAlbumAndTrackMentions_byIdOnTheSameProvider() {
        val writings = listOf(
            songNoteWriting("n1", "t-x", "像 ${link(MentionKind.Album, sub, "al-weyes", "Titanic Rising")} 的白天", at = 3L),
            songNoteWriting("n2", "t-y", "后来在 ${link(MentionKind.Track, sub, "t-andromeda", "Andromeda")} 里", at = 5L),
            songNoteWriting("n3", "t-z", "another ${link(MentionKind.Album, sub, "al-other", "Titanic Rising", "Weyes Blood")}", at = 9L),
        )

        val links = findBacklinks(writings, titanic)

        // newest first; the same-named album with another id on this provider is another album
        assertEquals(listOf("n2", "n1"), links.map { (it.source as BacklinkSource.SongNote).noteId })
        assertEquals("后来在 Andromeda 里", links.first().snippet)
        assertEquals(listOf(4 until 13), links.first().marks)
        assertEquals("t-andromeda", links.first().mentions.single().id)
    }

    @Test
    fun should_matchOtherProvidersByName_includingATracksAlbum() {
        val writings = listOf(
            songNoteWriting("apple-album", "t-x", link(MentionKind.Album, "applemusic", "1", "Titanic Rising", "Weyes Blood"), at = 1L),
            songNoteWriting("spotify-track", "t-y", link(MentionKind.Track, "spotify", "sp", "Movies", "Weyes Blood", "Titanic Rising"), at = 2L),
            songNoteWriting("spotify-listed", "t-z", link(MentionKind.Track, "spotify", "sp2", "Andromeda", "Weyes Blood"), at = 3L),
            songNoteWriting("wrong-artist", "t-w", link(MentionKind.Album, "spotify", "x", "Titanic Rising", "Somebody Else"), at = 4L),
            songNoteWriting("artist", "t-v", link(MentionKind.Artist, "spotify", "ar", "Weyes Blood"), at = 5L),
        )

        val ids = findBacklinks(writings, titanic).map { (it.source as BacklinkSource.SongNote).noteId }

        assertEquals(listOf("spotify-listed", "spotify-track", "apple-album"), ids)
    }

    @Test
    fun should_matchByNameWithinSpotifyAndAppleMusic_butNotWithinSubsonic() {
        val apple = BacklinkTarget.Album(MediaId("applemusic", "1440"), "Titanic Rising", "Weyes Blood")
        val spotifyTrack = BacklinkTarget.Track(MediaId.spotify("sp-andromeda"), "Andromeda", "Weyes Blood")
        val writings = listOf(
            // a library id against the catalogue id
            songNoteWriting("library", "t-1", link(MentionKind.Album, "applemusic", "library:l.x", "Titanic Rising", "Weyes Blood"), at = 1L),
            // a reissue's track id, same song
            songNoteWriting("reissue", "t-2", link(MentionKind.Track, "spotify", "sp-reissue", "Andromeda", "Weyes Blood"), at = 2L),
        )
        assertEquals(listOf("library"), findBacklinks(writings, apple).map { (it.source as BacklinkSource.SongNote).noteId })
        assertEquals(listOf("reissue"), findBacklinks(writings, spotifyTrack).map { (it.source as BacklinkSource.SongNote).noteId })

        // Subsonic: another id on the same server is another item, whatever its name.
        val subsonic = listOf(
            songNoteWriting("same-name", "t-3", link(MentionKind.Album, sub, "al-other", "Titanic Rising", "Weyes Blood"), at = 3L),
        )
        assertTrue(findBacklinks(subsonic, titanic).isEmpty())
    }

    @Test
    fun should_notTakeAnotherServersSongOfTheSameId_forThisOne() {
        fun accLink(id: String, title: String, account: String?) =
            NoteMarkup.serializeMention(NoteMention(MentionKind.Track, sub, id, title, "Someone Else", account = account))
        val writings = listOf(
            songNoteWriting("mine", "t-1", "听 ${accLink("t-andromeda", "Andromeda", "s-home")}", at = 1L),
            songNoteWriting("old", "t-2", "听 ${accLink("t-andromeda", "Andromeda", null)}", at = 2L),
            // picked from the studio server's library (YOI-94): its t-andromeda is another song
            songNoteWriting("studio", "t-3", "听 ${accLink("t-andromeda", "Low Tide", "s-studio")}", at = 3L),
        )

        val ids = findBacklinks(writings, titanic, accountKey = "s-home").map { (it.source as BacklinkSource.SongNote).noteId }
        assertEquals(listOf("old", "mine"), ids)
        // the studio song by its name is this album's song: then it counts
        val named = songNoteWriting("named", "t-4", "听 ${accLink("t-x", "Andromeda", "s-studio").replace("Someone%20Else", "Weyes%20Blood")}", at = 4L)
        assertEquals(listOf("named"), findBacklinks(listOf(named), titanic, accountKey = "s-home").map { (it.source as BacklinkSource.SongNote).noteId })
    }

    @Test
    fun should_markOnlyTheMentionThatPointsHere_notTheSameWordElsewhere() {
        val writing = songNoteWriting(
            "n1",
            "t-x",
            "Andromeda: ${link(MentionKind.Track, sub, "t-andromeda", "Andromeda")} and ${link(MentionKind.Album, sub, "al-x", "Other")}",
            at = 1L,
        )

        val link = findBacklinks(listOf(writing), titanic).single()

        assertEquals("Andromeda: Andromeda and Other", link.snippet)
        assertEquals(listOf(11 until 20), link.marks)
    }

    @Test
    fun should_leaveOutWritingsOnTheAlbumItself() {
        val mention = link(MentionKind.Album, sub, "al-weyes", "Titanic Rising")
        val writings = listOf(
            songNoteWriting("on-track", "t-andromeda", mention, at = 1L),
            songNoteWriting("linked", "t-unlisted", mention, at = 2L, albumId = MediaId.subsonic("al-weyes")),
            BacklinkWriting(BacklinkSource.AlbumNote("an", MediaId.subsonic("al-weyes"), "Titanic Rising", "Weyes Blood"), mention, 3L),
            BacklinkWriting(BacklinkSource.Review(MediaId.subsonic("al-weyes"), null, null), mention, 4L),
            BacklinkWriting(BacklinkSource.Review(MediaId.subsonic("al-charm"), "Charm", "Clairo"), mention, 5L),
        )

        val links = findBacklinks(writings, titanic)

        assertEquals(listOf(BacklinkSource.Review(MediaId.subsonic("al-charm"), "Charm", "Clairo")), links.map { it.source })
    }

    @Test
    fun should_matchTracksAndArtists_andSkipTheTracksOwnNotes() {
        val andromeda = BacklinkTarget.Track(MediaId.subsonic("t-andromeda"), "Andromeda", "Weyes Blood", "Titanic Rising")
        val writings = listOf(
            songNoteWriting("own", "t-andromeda", link(MentionKind.Track, sub, "t-andromeda", "Andromeda"), at = 1L),
            songNoteWriting("other", "t-x", link(MentionKind.Track, sub, "t-andromeda", "Andromeda"), at = 2L),
            songNoteWriting("by-name", "t-y", link(MentionKind.Track, "spotify", "s", "Andromeda", "Weyes Blood"), at = 3L),
            songNoteWriting("album-only", "t-z", link(MentionKind.Album, sub, "al-weyes", "Titanic Rising"), at = 4L),
        )
        assertEquals(
            listOf("by-name", "other"),
            findBacklinks(writings, andromeda).map { (it.source as BacklinkSource.SongNote).noteId },
        )

        val artist = BacklinkTarget.Artist(MediaId.subsonic("ar-weyes"), "Weyes Blood")
        val artistWritings = listOf(
            songNoteWriting("id", "t-x", link(MentionKind.Artist, sub, "ar-weyes", "Weyes Blood"), at = 1L),
            songNoteWriting("name", "t-y", link(MentionKind.Artist, "spotify", "sp", "weyes blood"), at = 2L),
            songNoteWriting("track", "t-z", link(MentionKind.Track, sub, "t-andromeda", "Andromeda", "Weyes Blood"), at = 3L),
        )
        assertEquals(
            listOf("name", "id"),
            findBacklinks(artistWritings, artist).map { (it.source as BacklinkSource.SongNote).noteId },
        )
    }

    // ── Room: the account's writings, pre-filtered and parsed ──────────

    private lateinit var database: YoinDatabase
    private val profileId = MutableStateFlow<String?>("profile-a")

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), YoinDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun should_readEveryKindOfWriting_forTheAccountInUse() = runTest {
        val mention = link(MentionKind.Album, sub, "al-weyes", "Titanic Rising", "Weyes Blood")
        database.songNoteDao().insert(songNote("n1", "t-charm-1", "整张像 $mention", createdAt = 10L))
        database.songNoteDao().insert(songNote("plain", "t-charm-1", "no link here", createdAt = 11L))
        database.songNoteDao().insert(songNote("other-account", "t-charm-1", mention, profile = "profile-b"))
        database.trackAlbumLinkDao().upsert(
            TrackAlbumLink("profile-a", sub, "t-charm-1", "al-charm", TrackAlbumLink.SOURCE_PLAY, 1L),
        )
        database.albumNoteDao().insert(albumNote("an1", "al-charm", "Charm", "Clairo", "周日下午，$mention", createdAt = 20L))
        database.albumRatingDao().upsert(
            AlbumRating(
                profileId = "profile-a",
                albumId = "al-cocteau",
                provider = sub,
                rating = 9f,
                review = "# 天堂\n听到 $mention 的温度",
                neoDbReviewUuid = null,
                updatedAt = 99L,
                reviewUpdatedAt = 30L,
            ),
        )
        database.playHistoryDao().insert(play("t-cocteau-5", "al-cocteau", "Heaven or Las Vegas", "Cocteau Twins"))

        val links = NoteBacklinkRepository(database.noteMentionDao(), profileId).observe(titanic).first()

        assertEquals(3, links.size)
        val review = links[0].source as BacklinkSource.Review
        assertEquals(MediaId.subsonic("al-cocteau"), review.albumId)
        assertEquals("Heaven or Las Vegas", review.albumName)
        assertEquals(30L, links[0].at)
        assertEquals("天堂 · 听到 Titanic Rising 的温度", links[0].snippet)
        assertEquals(BacklinkSource.AlbumNote("an1", MediaId.subsonic("al-charm"), "Charm", "Clairo"), links[1].source)
        val note = links[2].source as BacklinkSource.SongNote
        assertEquals(MediaId.subsonic("al-charm"), note.albumId)
        assertEquals("n1", note.noteId)
    }

    @Test
    fun should_reemit_when_aMentionIsWritten() = runTest {
        NoteBacklinkRepository(database.noteMentionDao(), profileId).observe(titanic).test {
            assertTrue(awaitItem().isEmpty())
            database.songNoteDao().insert(
                songNote("n1", "t-x", link(MentionKind.Track, sub, "t-andromeda", "Andromeda")),
            )
            assertEquals(1, awaitItem().size)
            cancelAndIgnoreRemainingEvents()
        }
    }

    // ── YOI-100: writings from another account ──────────────────────────

    private val charm = BacklinkTarget.Album(
        id = MediaId.spotify("sp-charm"),
        title = "Charm",
        artist = "Clairo",
        tracks = listOf(BacklinkTrack(MediaId.spotify("sp-juna"), "Juna", "Clairo")),
    )

    private fun accLink(kind: MentionKind, provider: String, id: String, title: String, account: String?) =
        NoteMarkup.serializeMention(NoteMention(kind, provider, id, title, "Clairo", account = account))

    private fun elsewhereWriting(id: String, text: String, at: Long, profile: String = "p-navidrome") = BacklinkWriting(
        BacklinkSource.SongNote(id, MediaId.subsonic("t-$id"), "Song", "Artist", null, null, profileId = profile),
        text,
        at,
    )

    @Test
    fun should_countAnotherAccountsNote_thatNamesThisAccountsAlbumOrItsSong() {
        val writings = listOf(
            elsewhereWriting("album", accLink(MentionKind.Album, "spotify", "sp-charm", "Charm", "sp-key"), at = 1L),
            elsewhereWriting("song", accLink(MentionKind.Track, "spotify", "sp-juna", "Juna", "sp-key"), at = 2L),
            // a Spotify id means the same album on every Spotify account, `acc` or not
            elsewhereWriting("other-spotify", accLink(MentionKind.Album, "spotify", "sp-charm", "Charm", "sp-other"), at = 3L),
            elsewhereWriting("no-acc", accLink(MentionKind.Album, "spotify", "sp-charm", "Charm", null), at = 4L),
        )

        val links = findBacklinks(writings, charm, accountKey = "sp-key")

        assertEquals(listOf("no-acc", "other-spotify", "song", "album"), links.map { (it.source as BacklinkSource.SongNote).noteId })
        assertTrue(links.all { it.source.profileId == "p-navidrome" })
        assertEquals(listOf(0 until 5), links.last().marks)
    }

    @Test
    fun should_notCountAnotherAccountsMention_ofItsOwnThings_byName() {
        // the Navidrome account's own Charm (a Subsonic id), and one naming no server: they are not this Spotify album
        val writings = listOf(
            elsewhereWriting("own-album", accLink(MentionKind.Album, sub, "al-charm", "Charm", "nd-key"), at = 1L),
            elsewhereWriting("old", accLink(MentionKind.Album, sub, "al-charm", "Charm", null), at = 2L),
            elsewhereWriting("apple", accLink(MentionKind.Album, "applemusic", "1450", "Charm", null), at = 3L),
        )

        assertTrue(findBacklinks(writings, charm, accountKey = "sp-key").isEmpty())
    }

    @Test
    fun should_countAnotherAccountsMention_ofThisServersSong_onlyWhenItsAccNamesThisServer() {
        val writings = listOf(
            elsewhereWriting("named", accLink(MentionKind.Album, sub, "al-weyes", "Titanic Rising", "s-home"), at = 1L, profile = "p-spotify"),
            elsewhereWriting("studio", accLink(MentionKind.Album, sub, "al-weyes", "Titanic Rising", "s-studio"), at = 2L, profile = "p-spotify"),
            elsewhereWriting("unnamed", accLink(MentionKind.Album, sub, "al-weyes", "Titanic Rising", null), at = 3L, profile = "p-spotify"),
        )

        val ids = findBacklinks(writings, titanic, accountKey = "s-home").map { (it.source as BacklinkSource.SongNote).noteId }

        assertEquals(listOf("named"), ids)
        // without this account's key nothing from another account is taken for a server's id
        assertTrue(findBacklinks(writings, titanic, accountKey = null).isEmpty())
    }

    @Test
    fun should_listANoteWrittenInAnotherAccount_onThisAccountsAlbum() = runTest {
        // Written in the Navidrome account, naming the Spotify account's album; read on the Spotify account.
        val mention = accLink(MentionKind.Album, "spotify", "sp-charm", "Charm", "sp-key")
        database.songNoteDao().insert(songNote("nav-note", "t-1", "像 $mention 的夏天", profile = "p-navidrome", createdAt = 7L))
        database.songNoteDao().insert(songNote("nav-plain", "t-1", "no link", profile = "p-navidrome"))
        database.playHistoryDao().insert(play("t-1", "al-nav", "Navidrome Album", "Artist").copy(profileId = "p-navidrome", coverArtId = "nav-cover"))
        val active = MutableStateFlow<String?>("p-spotify")

        val links = NoteBacklinkRepository(database.noteMentionDao(), active) { if (it == "p-spotify") "sp-key" else null }
            .observe(charm).first()

        val note = links.single().source as BacklinkSource.SongNote
        assertEquals("nav-note", note.noteId)
        assertEquals("p-navidrome", note.profileId)
        assertEquals(MediaId.subsonic("al-nav"), note.albumId)
        assertEquals("nav-cover", note.coverKey)

        // read in the Navidrome account itself, the same note is its own (no account marked)
        active.value = "p-navidrome"
        val own = NoteBacklinkRepository(database.noteMentionDao(), active).observe(
            BacklinkTarget.Album(MediaId.spotify("sp-charm"), "Charm", "Clairo"),
        ).first()
        assertEquals(null, own.single().source.profileId)
    }

    @Test
    fun should_findAnotherAccountsPlayedCover_byStoredOrLegacyId() = runTest {
        val dao = database.noteMentionDao()
        database.playHistoryDao().insert(play("t-1", "al-1", "Charm", "Clairo").copy(profileId = "p-navidrome", coverArtId = "c-1"))
        database.playHistoryDao().insert(
            play("subsonic:t-2", "subsonic:al-2", "Juna", "Clairo").copy(profileId = "p-navidrome", coverArtId = "c-2"),
        )

        assertEquals("c-1", dao.playedTrackCover("p-navidrome", sub, "t-1"))
        assertEquals("c-1", dao.playedAlbumCover("p-navidrome", sub, "al-1"))
        assertEquals("c-2", dao.playedTrackCover("p-navidrome", sub, "t-2"))
        assertEquals("c-2", dao.playedAlbumCover("p-navidrome", sub, "al-2"))
        assertEquals(null, dao.playedTrackCover("p-spotify", sub, "t-1"))
    }

    // ── fixtures ────────────────────────────────────────────────────────

    private fun songNoteWriting(id: String, trackId: String, text: String, at: Long, albumId: MediaId? = null) =
        BacklinkWriting(
            BacklinkSource.SongNote(id, MediaId.subsonic(trackId), "Song", "Artist", null, albumId),
            text,
            at,
        )

    private fun songNote(id: String, trackId: String, content: String, profile: String = "profile-a", createdAt: Long = 1L) =
        SongNote(
            id = id,
            profileId = profile,
            trackId = trackId,
            provider = sub,
            content = content,
            createdAt = createdAt,
            updatedAt = createdAt,
            title = "Song",
            artist = "Artist",
        )

    private fun albumNote(id: String, albumId: String, name: String, artist: String, content: String, createdAt: Long) =
        AlbumNote(
            id = id,
            profileId = "profile-a",
            albumId = albumId,
            provider = sub,
            content = content,
            createdAt = createdAt,
            updatedAt = createdAt,
            albumName = name,
            artist = artist,
        )

    private fun play(songId: String, albumId: String, album: String, artist: String) = PlayHistory(
        songId = songId,
        profileId = "profile-a",
        provider = sub,
        title = "Song",
        artist = artist,
        album = album,
        albumId = albumId,
        coverArtId = null,
        playedAt = 5L,
        durationMs = 200_000L,
        completedPercent = 1f,
    )
}
