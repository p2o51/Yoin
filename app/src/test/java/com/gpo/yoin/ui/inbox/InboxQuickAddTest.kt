package com.gpo.yoin.ui.inbox

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxAccounts
import com.gpo.yoin.data.inbox.InboxCoordinator
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxLibraryWriter
import com.gpo.yoin.data.inbox.InboxMatch
import com.gpo.yoin.data.inbox.InboxMatcher
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.InboxRepository
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.ArtistDetail
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.WebLinkKind
import com.gpo.yoin.testutil.testTrack
import com.gpo.yoin.ui.common.AppNotice
import com.gpo.yoin.ui.common.AppNotices
import com.gpo.yoin.ui.common.UiText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 加入收件箱 from the song, album and artist menus (YOI-63): the item goes in as it is (no read), a second add only
 * moves it to the top, the notice says which and its Undo takes the add back.
 */
@RunWith(RobolectricTestRunner::class)
class InboxQuickAddTest {
    private lateinit var database: YoinDatabase
    private lateinit var repository: InboxRepository
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val notices = AppNotices()
    private val loads = mutableListOf<MediaId>()

    private val album = Album(
        id = MediaId.spotify("al-blue-rev"),
        name = "Blue Rev",
        artist = "Alvvays",
        artistId = MediaId.spotify("ar-alvvays"),
        coverArt = CoverRef.Url("https://example.invalid/blue-rev.jpg"),
        songCount = 14,
        durationSec = null,
        year = 2022,
        genre = null,
    )

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), YoinDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = InboxRepository(database)
    }

    @After
    fun tearDown() {
        scope.cancel()
        database.close()
    }

    private fun quickAdd(): InboxQuickAdd {
        val coordinator = InboxCoordinator(
            scope = scope,
            repository = repository,
            accounts = object : InboxAccounts {
                override suspend fun profiles(): List<Profile> = emptyList()
                override fun activeProfileId(): String = "sp"
                override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? = null
            },
            matcher = InboxMatcher(),
            writer = InboxLibraryWriter { _, _, _ -> Result.success(Unit) },
        )
        return InboxQuickAdd(
            scope = scope,
            coordinator = coordinator,
            notices = notices,
            activeProfileId = { "sp" },
            webUrl = { kind, id -> "https://open.spotify.com/${kind.name.lowercase()}/${id.rawId}".takeIf { kind == WebLinkKind.Artist } },
            loadAlbum = { id ->
                loads += id
                album.takeIf { it.id == id }
            },
            loadArtist = { id ->
                loads += id
                ArtistDetail(id, "Alvvays", albumCount = 3, coverArt = null)
            },
        )
    }

    private fun nextNotice(): AppNotice = runBlocking { withTimeout(5_000) { notices.notices.first() } }

    private fun <T> eventually(read: suspend () -> T, ok: (T) -> Boolean): T = runBlocking {
        withTimeout(5_000) {
            var value = read()
            while (!ok(value)) {
                delay(20)
                value = read()
            }
            value
        }
    }

    @Test
    fun should_addTheSongAsItIs_and_moveItToTheTop_when_addedAgain() {
        val add = quickAdd()
        val song = testTrack(id = MediaId.spotify("t-ajala"), title = "Ajala", artist = "Ezra Collective", album = "Where I'm Meant to Be")

        add.song(song)
        assertEquals(UiText.Res(R.string.inbox_quick_add_added), nextNotice().message)
        val item = eventually({ repository.items.first() }) { it.size == 1 }.single()
        assertEquals(InboxKind.Song, item.entry.kind)
        assertEquals(InboxOrigin.Searched, item.entry.origin)
        // The account it came from already has it: its match is known, nothing searched.
        assertTrue(item.matches.getValue("sp").state is InboxMatch.State.Found)

        add.album(album)
        nextNotice()
        eventually({ repository.items.first() }) { it.size == 2 }
        add.song(song)
        assertEquals(UiText.Res(R.string.inbox_quick_add_moved), nextNotice().message)
        val titles = eventually({ repository.items.first().map { it.entry.title } }) { it.first() == "Ajala" }
        assertEquals(listOf("Ajala", "Blue Rev"), titles)
    }

    @Test
    fun should_takeTheAddBack_when_undone() {
        val add = quickAdd()
        add.album(album)
        val notice = nextNotice()
        eventually({ repository.items.first() }) { it.size == 1 }

        notice.action!!.onClick()
        eventually({ repository.items.first() }) { it.isEmpty() }
    }

    @Test
    fun should_addThePagesAlbum_and_anArtistWithItsLink() {
        val add = quickAdd()
        add.album(album.id)
        nextNotice()
        val entry = eventually({ repository.items.first() }) { it.size == 1 }.single().entry
        assertEquals("Blue Rev", entry.title)
        assertEquals("Alvvays", entry.artist)
        assertEquals(listOf(album.id), loads)

        add.artist(MediaId.spotify("ar-alvvays"), "Alvvays", coverArt = null)
        nextNotice()
        val artist = eventually({ repository.items.first() }) { it.size == 2 }.first().entry
        assertEquals(InboxKind.Artist, artist.kind)
        assertEquals("Alvvays", artist.title)
        assertEquals("https://open.spotify.com/artist/ar-alvvays", artist.linkUrl)
    }

    @Test
    fun should_addNothing_when_thePageHasNoAlbum() {
        val add = quickAdd()
        add.album(MediaId.spotify("missing"))
        add.song(testTrack(title = null))
        runBlocking { delay(300) }
        assertTrue(runBlocking { repository.items.first() }.isEmpty())
        assertNull(runBlocking { kotlinx.coroutines.withTimeoutOrNull(100) { notices.notices.first() } })
    }
}
