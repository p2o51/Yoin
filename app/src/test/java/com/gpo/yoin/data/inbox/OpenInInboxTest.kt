package com.gpo.yoin.data.inbox

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.openin.MusicLinkLookup
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.openin.OpenInPrompt
import com.gpo.yoin.data.openin.OpenInTarget
import com.gpo.yoin.data.openin.OpenInWay
import com.gpo.yoin.data.openin.SharedPlaylist
import com.gpo.yoin.data.openin.SharedPlaylistTrack
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 加入收件箱 on the card for a playlist or an artist (YOI-233): what sharing its link keeps, with an Undo. */
@RunWith(RobolectricTestRunner::class)
class OpenInInboxTest {

    private lateinit var database: YoinDatabase
    private lateinit var repository: InboxRepository
    private lateinit var scope: CoroutineScope
    private lateinit var share: ShareToInbox
    private lateinit var inbox: OpenInInbox

    private val songs = SharedPlaylist(
        YoinMusicLinkService.QQMusic, "Late Trains", "Mira Sol", "https://i.example/c.jpg", null, 1,
        listOf(SharedPlaylistTrack("Harbour", listOf("Mira Sol"))),
    )

    /** What the service answers, once [gate] is open; null: it doesn't. */
    private var answer: SharedPlaylist? = songs
    private var gate = CompletableDeferred(Unit)

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), YoinDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        var n = 0
        val tick = AtomicLong(1_000L)
        repository = InboxRepository(database, clock = { tick.incrementAndGet() }, newId = { "e${++n}" })
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val coordinator = InboxCoordinator(
            scope = scope,
            repository = repository,
            accounts = object : InboxAccounts {
                override suspend fun profiles() = emptyList<com.gpo.yoin.data.local.Profile>()
                override fun activeProfileId(): String? = null
                override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? = null
            },
            matcher = InboxMatcher(),
            writer = InboxLibraryWriter { _, _, _ -> Result.success(Unit) },
        )
        share = ShareToInbox(
            scope = scope,
            repository = repository,
            coordinator = coordinator,
            lookup = object : MusicLinkLookup {
                override suspend fun resolve(link: YoinMusicLink) = link

                override suspend fun metadata(link: YoinMusicLink): MusicLinkMetadata? {
                    gate.await()
                    return answer?.toMetadata()?.copy(kind = link.kind)
                }

                override suspend fun playlist(link: YoinMusicLink): SharedPlaylist? {
                    gate.await()
                    return answer
                }
            },
            serviceName = { it.name },
        )
        inbox = OpenInInbox(scope, coordinator, share::share)
    }

    @After
    fun tearDown() {
        runBlocking { scope.coroutineContext.job.cancelAndJoin() }
        database.close()
    }

    private fun prompt(url: String = QQ_PLAYLIST, serial: Long = 1, metadata: MusicLinkMetadata? = null) = OpenInPrompt(
        serial = serial,
        link = YoinMusicLinkParser.parse(url)!!,
        target = OpenInTarget.Found("nav", "Navidrome", MediaId.PROVIDER_SUBSONIC),
        way = OpenInWay.SharedPlaylist,
        metadata = metadata,
    )

    private suspend fun listed(): List<InboxEntry> = repository.items.first().map { it.entry }

    private suspend fun added(matching: (OpenInInbox.Added) -> Boolean = { true }): OpenInInbox.Added =
        withTimeout(10_000) { inbox.added.first { it != null && matching(it) }!! }

    /** Waits for the read that follows the keep, its songs kept. */
    private suspend fun settled(entryId: String) =
        withTimeout(10_000) { while (repository.playlist(entryId) == null) delay(5) }

    private suspend fun until(condition: suspend () -> Boolean) = withTimeout(10_000) { while (!condition()) delay(5) }

    /** Everything begun has ended: what hasn't changed by now stays as it is. */
    private suspend fun allDone() = until {
        scope.coroutineContext.job.children.toList().onEach { it.join() }.isEmpty()
    }

    @Test
    fun should_keepWhatSharingTheLinkKeeps() = runBlocking {
        inbox.add(prompt(), "QQ Music")
        val receipt = added { it.title.isNotEmpty() }
        assertEquals("Late Trains", receipt.title)
        assertEquals("Mira Sol", receipt.artist)
        val entry = listed().single()
        settled(entry.id)
        assertEquals(InboxKind.Playlist, entry.kind)
        assertEquals("https://y.qq.com/n/ryqq/playlist/7326220501", entry.linkUrl)
        assertEquals(listOf("Harbour"), repository.playlist(entry.id)?.tracks?.map { it.title })

        // The same link shared in: the same entry, as the share alone would have made it.
        val shared = withTimeout(10_000) {
            share.share("看看这个 $QQ_PLAYLIST").first { it is ShareToInboxState.Kept && !it.resolving } as ShareToInboxState.Kept
        }
        assertTrue(shared.alreadyListed)
        assertEquals(entry.id, shared.entryId)
        fun InboxEntry.still() = copy(listedAt = 0)
        assertEquals(entry.still(), listed().single().still())
    }

    @Test
    fun should_beKeptBeforeTheTitleIsRead_andTheReceiptTakesItLater() = runBlocking {
        gate = CompletableDeferred()
        val unread = prompt()
        assertTrue(inbox.canAdd(unread))

        inbox.add(unread, "QQ Music")
        assertEquals("", added().title)
        assertTrue(listed().single().pending)

        gate.complete(Unit)
        assertEquals("Late Trains", added { it.title.isNotEmpty() }.title)
        assertFalse(listed().single().pending)
    }

    @Test
    fun should_stayAsALink_when_theServiceDoesNotAnswer() = runBlocking {
        answer = null
        inbox.add(prompt(), "QQ Music")
        assertEquals("", added().title)
        assertTrue(listed().single().pending)
        // What the card itself had read stands on the receipt.
        inbox.undo(1)
        until { listed().isEmpty() }
        inbox.add(prompt(serial = 2, metadata = songs.toMetadata()), "QQ Music")
        assertEquals("Late Trains", added { it.serial == 2L }.title)
    }

    @Test
    fun should_takeItBack_songsToo_when_undone() = runBlocking {
        inbox.add(prompt(), "QQ Music")
        val id = added().result.entryId
        settled(id)

        inbox.undo(1)

        assertNull(inbox.added.value)
        until { listed().isEmpty() }
        assertNull(repository.entry(id))
        assertNull(repository.playlist(id))
    }

    @Test
    fun should_leaveNothingBehind_when_undoneWhileItIsRead() = runBlocking {
        gate = CompletableDeferred()
        inbox.add(prompt(), "QQ Music")
        val id = added().result.entryId
        inbox.undo(1)
        until { listed().isEmpty() }

        gate.complete(Unit)
        allDone()

        assertNull(inbox.added.value)
        assertTrue(listed().isEmpty())
        assertNull(repository.playlist(id))
    }

    @Test
    fun should_addOnce_when_tappedTwice() = runBlocking {
        inbox.add(prompt(), "QQ Music")
        inbox.add(prompt(), "QQ Music")
        settled(added().result.entryId)
        assertTrue(added().result.created)
        inbox.undo(1)
        until { listed().isEmpty() }
        // Undone, it can be added again.
        inbox.add(prompt(), "QQ Music")
        added()
        until { listed().size == 1 }
    }

    @Test
    fun should_makeNoSecondEntry_when_openedAfterItWasAdded() = runBlocking {
        inbox.add(prompt(), "QQ Music")
        val id = added().result.entryId
        // 打开 on the same link copied again keeps it, then opens its page.
        assertEquals(id, share.keep(YoinMusicLinkParser.parse(QQ_PLAYLIST)!!))
        assertEquals(1, listed().size)
    }

    @Test
    fun should_goBackToItsPlace_notAway_when_undoneAfterItWasOpened() = runBlocking {
        val opened = share.keep(YoinMusicLinkParser.parse(QQ_PLAYLIST)!!)!!
        settled(opened)
        repository.add(InboxDraft(InboxKind.Song, "Ajala", "Ezra Collective", origin = InboxOrigin.Searched))
        assertEquals(listOf("Ajala", "Late Trains"), listed().map { it.title })

        inbox.add(prompt(), "QQ Music")
        added()
        until { listed().first().title == "Late Trains" }
        inbox.undo(1)

        until { listed().map { it.title } == listOf("Ajala", "Late Trains") }
        assertEquals(1, repository.playlist(opened)?.tracks?.size)
    }

    @Test
    fun should_keepTheTitleReadSince_when_theUndoneLinkWasListedUnread() = runBlocking {
        answer = null
        val id = share.keep(YoinMusicLinkParser.parse(QQ_PLAYLIST)!!)!!
        // Read to its end: an add while the link is being read waits for that read, and takes its answer.
        allDone()
        assertTrue(listed().single().pending)
        answer = songs
        inbox.add(prompt(), "QQ Music")
        settled(id)
        val receipt = added { it.title.isNotEmpty() }
        assertFalse(receipt.result.created)

        inbox.undo(1)
        allDone()

        assertEquals("Late Trains", listed().single().title)
    }

    @Test
    fun should_putTheOtherEntryBack_when_theLinkJoinedIt() = runBlocking {
        // The same playlist by another way in, gone from the list since.
        val other = repository.add(InboxDraft(InboxKind.Playlist, "Late Trains", "Mira Sol", origin = InboxOrigin.Searched)).entryId
        repository.archive(other)
        val before = repository.entry(other)

        inbox.add(prompt(), "QQ Music")
        added { it.result.entryId == other }
        assertEquals(listOf(other), listed().map { it.id })

        inbox.undo(1)

        until { listed().isEmpty() }
        assertEquals(before, repository.entry(other)?.copy(songsKept = before!!.songsKept))
    }

    @Test
    fun should_keepAnArtist_asSharingItDoes_andNoShortLinkNotFollowedYet() = runBlocking {
        val artist = prompt(url = "https://open.spotify.com/artist/1Xyo4u8uXC1ZmMpatF05PJ")
        assertTrue(inbox.canAdd(artist))
        inbox.add(artist, "Spotify")
        added()
        assertEquals(InboxKind.Artist, listed().single().kind)

        assertFalse(inbox.canAdd(prompt(url = "https://spotify.link/ZbMi8QkTZDb")))
        // A song or album waits for its title, as before.
        val song = "https://open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b"
        assertFalse(inbox.canAdd(prompt(url = song)))
        assertTrue(inbox.canAdd(prompt(url = song, metadata = MusicLinkMetadata(YoinMusicLinkKind.Track, "Blinding Lights", "The Weeknd"))))
    }

    private companion object {
        const val QQ_PLAYLIST = "https://i2.y.qq.com/n3/other/pages/share/personalized_playlist_v2/index.html?" +
            "platform=11&appshare=android_qq&hosteuin=oSynthetic0000**&id=7326220501&ADTAG=h5_share_personalized_playlist"
    }
}
