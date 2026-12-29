package com.gpo.yoin.ui.inbox.image

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxAccounts
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.InboxRepository
import com.gpo.yoin.data.inbox.image.ImageSong
import com.gpo.yoin.data.inbox.image.ImageSongFinder
import com.gpo.yoin.data.inbox.image.InboxImages
import com.gpo.yoin.data.inbox.image.InboxTextRead
import com.gpo.yoin.data.inbox.image.InboxTextReader
import com.gpo.yoin.data.local.InboxImageRow
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.playlist.FakePlaylistBackend
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.shared.inbox.image.OcrLine
import com.gpo.yoin.shared.inbox.image.OcrText
import com.gpo.yoin.testutil.FakeMusicSource
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.testutil.testProfile
import com.gpo.yoin.testutil.testTrack
import com.gpo.yoin.ui.common.AppNotice
import com.gpo.yoin.ui.common.AppNotices
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.inbox.InboxNowPlaying
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** An opened Inbox picture: its songs listened to, kept, put into a playlist, swapped and found by its words. */
@RunWith(RobolectricTestRunner::class)
class InboxImageViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var database: YoinDatabase
    private lateinit var repository: InboxRepository
    private lateinit var entryId: String

    /** Every state the page had, in order: the test clock runs ahead while a test waits. */
    private val seen = CopyOnWriteArrayList<InboxImageScreenState>()
    private var archivedHere = 0
    private val played = mutableListOf<Triple<String, List<String>, Int>>()
    private var toggled = 0
    private val added = mutableListOf<Pair<String, String>>()
    private var addWorks = true
    private val said = mutableListOf<UiText>()
    private val now = MutableStateFlow<InboxNowPlaying?>(null)
    private val reconnect = MutableStateFlow(false)
    private var reconnected = false

    private val nav = FakeMusicSource(id = MediaId.PROVIDER_SUBSONIC, profileId = "nav")
    private val backend = FakePlaylistBackend().apply { account = "nav" }
    private val profiles = MutableStateFlow(listOf(testProfile(id = "nav", provider = MediaId.PROVIDER_SUBSONIC)))

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), YoinDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        repository = InboxRepository(database)
    }

    @After
    fun tearDown() = database.close()

    /** The picture's words: two songs and a line of talk. */
    private val lines = listOf(
        OcrLine("Lemon - 米津玄師", 40, 100, 600, 140),
        OcrLine("アイドル YOASOBI", 40, 200, 600, 240),
        OcrLine("tonight Blue Rev again", 40, 300, 600, 340),
    )

    private fun song(id: String, title: String, artist: String, line: Int, state: String = ImageSong.FOUND, profile: String = "nav") = ImageSong(
        key = id,
        candidateTitle = title,
        candidateArtist = artist,
        state = state,
        lines = listOf(line),
        profileId = profile,
        provider = MediaId.PROVIDER_SUBSONIC,
        mediaId = id,
        title = title,
        artist = artist,
    )

    private val lemon = song("lemon", "Lemon", "米津玄師", 0)
    private val idol = song("idol", "アイドル", "YOASOBI", 1)

    private val unasked = ImageSong("lemon", "Lemon", "米津玄師", ImageSong.UNLOOKED, listOf(0))

    private suspend fun keep(songs: List<ImageSong>, songsState: String = InboxImageRow.SONGS_CHECKED) {
        entryId = repository.keepImage(
            hash = "hash-1",
            origin = InboxOrigin.Shared,
            appName = "微博",
            image = { id ->
                InboxImageRow(
                    entryId = id,
                    filePath = File(folder.root, "pic.png").path,
                    mimeType = "image/png",
                    width = 1080,
                    height = 2400,
                    sizeBytes = 1L,
                    contentHash = "hash-1",
                    screenshot = true,
                    appName = "微博",
                    textState = InboxImageRow.TEXT_READ,
                    text = OcrText(lines).text,
                    linesJson = OcrText.encode(lines),
                    readAt = 1L,
                    songsState = songsState,
                    songsJson = ImageSong.encode(songs),
                    checkedAt = 1L,
                )
            },
            copyExists = { true },
        ).result.entryId
    }

    /** The page over a picture with [songs], shown and settled. */
    private suspend fun TestScope.page(
        vararg songs: ImageSong,
        songsState: String = InboxImageRow.SONGS_CHECKED,
        archiveOnWall: (() -> Unit)? = null,
    ): InboxImageViewModel {
        keep(songs.toList(), songsState)
        val accounts = object : InboxAccounts {
            override suspend fun profiles(): List<Profile> = profiles.value
            override fun activeProfileId(): String? = profiles.value.firstOrNull()?.id
            override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? = block(nav)
        }
        val images = InboxImages(
            dir = folder.newFolder("inbox"),
            repository = repository,
            reader = object : InboxTextReader {
                override suspend fun read(file: File): InboxTextRead = error("not read here")
            },
            finder = ImageSongFinder(accounts),
        )
        val notices = AppNotices()
        val main = mainDispatcherRule.dispatcher
        val vm = InboxImageViewModel(
            entryId = entryId,
            repository = repository,
            images = images,
            profiles = profiles,
            activeProfileId = MutableStateFlow(profiles.value.firstOrNull()?.id),
            activeSource = MutableStateFlow(nav.takeIf { profiles.value.isNotEmpty() }),
            addSong = { profile, id ->
                added += profile to id.rawId
                if (addWorks) Result.success(Unit) else Result.failure(IllegalStateException("refused"))
            },
            playTracks = { profile, tracks, start ->
                played += Triple(profile, tracks.map { it.id.rawId }, start)
                true
            },
            togglePause = { toggled++ },
            nowPlaying = now,
            archiveEntry = {
                archivedHere++
                true
            },
            notices = notices,
            needsReconnect = reconnect,
            retryAccount = { reconnected },
            pickerBackend = backend,
            playlistWriteScope = backgroundScope,
            archiveOnWall = archiveOnWall,
        )
        backgroundScope.launch(main) { vm.state.collect { seen += it } }
        backgroundScope.launch(main) { notices.notices.collect { n: AppNotice -> said += n.message } }
        until { vm.state.value.loaded && !vm.state.value.gone }
        return vm
    }

    /** Room answers off the test scheduler: wait on the clock, running the page's due work each turn, until [ok]. */
    private suspend fun until(ok: () -> Boolean) = withContext(Dispatchers.Default) {
        withTimeout(5_000) {
            while (true) {
                mainDispatcherRule.dispatcher.scheduler.advanceTimeBy(20)
                mainDispatcherRule.dispatcher.scheduler.runCurrent()
                if (ok()) break
                delay(5)
            }
        }
    }

    private fun plays(song: ImageSong, playing: Boolean = true) {
        now.value = InboxNowPlaying(null, MediaId.PROVIDER_SUBSONIC, song.mediaId!!, playing)
    }

    private fun finds(vararg tracks: Track) {
        nav.fakeLibrary.searchResults = SearchResults(tracks = tracks.toList())
    }

    private val blueRev = testTrack(id = MediaId.subsonic("bluerev"), title = "Blue Rev", artist = "Alvvays")

    private fun InboxImageViewModel.tile(text: String) = state.value.words!!.tiles.first { it.text.contains(text) }.index

    // ---- Listening ----

    @Test
    fun should_playThePicturesSongsFromTheOneTapped() = runTest(UnconfinedTestDispatcher()) {
        val vm = page(lemon, idol)
        vm.play("idol")
        until { played.isNotEmpty() }
        assertEquals(Triple("nav", listOf("lemon", "idol"), 1), played.single())
    }

    @Test
    fun should_playAllFromTheStart_thoseForSureFirst() = runTest(UnconfinedTestDispatcher()) {
        val vm = page(lemon.copy(state = ImageSong.REVIEW), idol)
        vm.playAll()
        until { played.isNotEmpty() }
        assertEquals(Triple("nav", listOf("idol", "lemon"), 0), played.single())
    }

    @Test
    fun should_pauseAndGoOn_when_itsSongIsTheOnePlaying() = runTest(UnconfinedTestDispatcher()) {
        val vm = page(lemon, idol)
        plays(lemon)
        until { vm.state.value.nowKey == "lemon" }
        vm.play("lemon")
        vm.playAll()
        assertEquals(2, toggled)
        assertTrue(played.isEmpty())
        // Another of its songs is not a pause.
        vm.play("idol")
        until { played.isNotEmpty() }
        assertEquals(2, toggled)
    }

    @Test
    fun should_sayHowManyAreLeftOut_when_songsAreInAnotherAccount() = runTest(UnconfinedTestDispatcher()) {
        val vm = page(lemon, idol.copy(profileId = "other"))
        vm.playAll()
        until { said.isNotEmpty() }
        assertEquals(listOf("lemon"), played.single().second)
        assertEquals(UiText.Plural(R.plurals.inbox_image_play_left_out, 1, listOf(1)), said.single())
    }

    // ---- Keeping ----

    @Test
    fun should_keepEverySongForSure_andLeaveThoseToCheck() = runTest(UnconfinedTestDispatcher()) {
        val vm = page(lemon, idol.copy(state = ImageSong.REVIEW))
        vm.saveAll()
        until { vm.state.value.songs.first { it.key == "lemon" }.saved }
        assertEquals(listOf("nav" to "lemon"), added)
        assertTrue(vm.state.value.allSaved)
        assertFalse(vm.state.value.songs.first { it.key == "idol" }.saved)
    }

    @Test
    fun should_takeALikelySongAsRight_when_itIsKept() = runTest(UnconfinedTestDispatcher()) {
        val vm = page(lemon.copy(state = ImageSong.REVIEW))
        vm.save("lemon")
        until { vm.state.value.songs.single().saved }
        assertEquals(ImageSongState.Found, vm.state.value.songs.single().state)
    }

    @Test
    fun should_sayItOnce_when_someCouldNotBeKept() = runTest(UnconfinedTestDispatcher()) {
        addWorks = false
        val vm = page(lemon, idol)
        vm.saveAll()
        until { said.isNotEmpty() }
        assertEquals(listOf<UiText>(UiText.Res(R.string.inbox_image_save_failed)), said)
        assertFalse(vm.state.value.songs.any { it.saved })
    }

    @Test
    fun should_beSure_when_theTickIsPressed() = runTest(UnconfinedTestDispatcher()) {
        val vm = page(lemon.copy(state = ImageSong.REVIEW))
        vm.confirm("lemon")
        until { vm.state.value.songs.single().state == ImageSongState.Found }
        assertTrue("not kept by that", added.isEmpty())
    }

    // ---- Words ----

    @Test
    fun should_openWithTheNamesOwnWords_andPause_when_swapping() = runTest(UnconfinedTestDispatcher()) {
        finds(testTrack(id = MediaId.subsonic("lemon"), title = "Lemon", artist = "米津玄師"), blueRev)
        val vm = page(lemon, idol)
        plays(lemon)
        until { vm.state.value.playing }
        vm.openWords("lemon")
        until { vm.state.value.words?.hits.orEmpty().isNotEmpty() }
        val words = vm.state.value.words!!
        assertEquals("lemon", words.target)
        assertTrue(words.given)
        assertTrue("its words: ${words.query}", words.query.contains("Lemon") && words.query.contains("米津玄師"))
        assertEquals("the wrong song isn't offered again", listOf("Blue Rev"), words.hits.map { it.title })
        assertEquals(1, toggled)
    }

    @Test
    fun should_letTheNamesWordsGo_when_aWordElsewhereIsPickedFirst() = runTest(UnconfinedTestDispatcher()) {
        val vm = page(lemon, idol)
        vm.openWords("lemon")
        until { vm.state.value.words != null }
        vm.pickWords(setOf(vm.tile("Blue")), on = true)
        until { vm.state.value.words!!.query == "Blue" }
        vm.pickWords(setOf(vm.tile("Rev")), on = true)
        until { vm.state.value.words!!.query == "Blue Rev" }
        vm.pickWords(setOf(vm.tile("Blue")), on = false)
        until { vm.state.value.words!!.query == "Rev" }
    }

    @Test
    fun should_lookOnce_when_wordsArePickedOneAfterAnother() = runTest(UnconfinedTestDispatcher()) {
        finds(blueRev)
        val vm = page()
        vm.openWords()
        until { vm.state.value.words != null }
        assertFalse("nothing picked, nothing looked for", vm.state.value.words!!.running)
        vm.pickWords(setOf(vm.tile("Blue")), on = true)
        vm.pickWords(setOf(vm.tile("Rev")), on = true)
        until { vm.state.value.words!!.hits.isNotEmpty() }
        assertEquals(listOf("Blue Rev"), nav.fakeLibrary.searchQueries)
        assertFalse(vm.state.value.words!!.running)
    }

    @Test
    fun should_putTheRightSongInTheWrongOnesPlace() = runTest(UnconfinedTestDispatcher()) {
        finds(blueRev)
        val vm = page(lemon.copy(saved = true), idol)
        vm.openWords("lemon")
        until { vm.state.value.words?.hits.orEmpty().isNotEmpty() }
        vm.pickHit(vm.state.value.words!!.hits.single())
        until { vm.state.value.mode == ImageMode.Songs && vm.state.value.songs.any { it.title == "Blue Rev" } }
        val songs = vm.state.value.songs
        assertEquals(listOf("Blue Rev", "アイドル"), songs.map { it.title })
        assertEquals("the words on the picture stay", "Lemon", songs.first().readTitle)
        assertFalse("another song: not the one kept", songs.first().saved)
        assertEquals("lemon", vm.state.value.landed)
    }

    @Test
    fun should_addOneMoreSong_when_itsWordsAreNoNamesOwn() = runTest(UnconfinedTestDispatcher()) {
        finds(blueRev)
        val vm = page(lemon)
        vm.openWords()
        until { vm.state.value.words != null }
        vm.pickWords(setOf(vm.tile("Blue"), vm.tile("Rev")), on = true)
        until { vm.state.value.words!!.hits.isNotEmpty() }
        vm.pickHit(vm.state.value.words!!.hits.single())
        until { vm.state.value.songs.size == 2 }
        val made = vm.state.value.songs.first()
        assertEquals("Blue Rev", made.title)
        assertEquals("marked where it was picked", listOf(2), made.lines)
        assertEquals(ImageSongState.Found, made.state)
    }

    @Test
    fun should_replaceTheName_when_theWordsPickedAreItsOwn() = runTest(UnconfinedTestDispatcher()) {
        finds(blueRev)
        val vm = page(lemon, ImageSong("idol", "アイドル", "YOASOBI", ImageSong.NOT_FOUND, listOf(1)))
        vm.openWords()
        until { vm.state.value.words != null }
        vm.pickWords(setOf(vm.tile("YOASOBI")), on = true)
        until { vm.state.value.words!!.hits.isNotEmpty() }
        vm.pickHit(vm.state.value.words!!.hits.single())
        until { vm.state.value.songs.any { it.title == "Blue Rev" } }
        assertEquals(listOf("lemon", "idol"), vm.state.value.songs.map { it.key })
    }

    @Test
    fun should_openWithTheCopiedWords_when_backFromLens() = runTest(UnconfinedTestDispatcher()) {
        finds(blueRev)
        val vm = page()
        vm.onClipboard("   ")
        assertNull(vm.state.value.words)
        vm.onClipboard("  Blue\n Rev ")
        until { vm.state.value.words?.hits.orEmpty().isNotEmpty() }
        assertEquals("Blue Rev", vm.state.value.words!!.query)
    }

    // ---- Into a playlist ----

    @Test
    fun should_addEverySongForSure_sayIt_andComeBack() = runTest(UnconfinedTestDispatcher()) {
        backend.playlist("p1", "Night Drive")
        val vm = page(lemon, idol)
        vm.openPlaylists()
        until { vm.state.value.playlists?.lists.orEmpty().isNotEmpty() }
        vm.addToPlaylist(vm.state.value.playlists!!.lists.single().key)
        until { vm.state.value.mode == ImageMode.Songs && !vm.state.value.listed }
        assertTrue("its row says so", seen.any { s -> s.listed && s.playlists?.lists?.singleOrNull()?.on == true })
        assertEquals(listOf(FakePlaylistBackend.Call("add", "p1", listOf("lemon", "idol"))), backend.calls)
    }

    @Test
    fun should_makeThePlaylist_when_aNewOneIsNamed() = runTest(UnconfinedTestDispatcher()) {
        backend.playlist("p1", "Night Drive")
        val vm = page(lemon)
        vm.openPlaylists()
        until { vm.state.value.playlists?.lists.orEmpty().isNotEmpty() }
        vm.newPlaylist("  ")
        assertTrue(backend.calls.isEmpty())
        vm.newPlaylist(" 冬夜 ")
        until { seen.any { s -> s.playlists?.lists?.map { it.name } == listOf("冬夜", "Night Drive") } }
        until { vm.state.value.mode == ImageMode.Songs }
        until { backend.calls.size == 2 }
        assertEquals(listOf("create", "add"), backend.calls.map { it.kind })
    }

    @Test
    fun should_neverTakeASongOut_when_aPlaylistHasItAlready() = runTest(UnconfinedTestDispatcher()) {
        backend.playlist("p1", "Night Drive", songs = listOf("lemon"))
        val vm = page(lemon)
        vm.openPlaylists()
        until { vm.state.value.playlists?.lists?.singleOrNull()?.on == true }
        vm.addToPlaylist(vm.state.value.playlists!!.lists.single().key)
        until { vm.state.value.mode == ImageMode.Songs }
        assertTrue(backend.calls.isEmpty())
    }

    // ---- No way to look ----

    @Test
    fun should_leadToSettings_when_thereIsNoAccount() = runTest(UnconfinedTestDispatcher()) {
        profiles.value = emptyList()
        val vm = page(unasked, songsState = InboxImageRow.SONGS_UNREACHED)
        // Asked again as the page opened, and no answer again.
        until { vm.state.value.busy }
        repository.setImageUnreached(entryId, ImageSong.encode(listOf(unasked)))
        val opened = mutableListOf<Profile?>()
        backgroundScope.launch(mainDispatcherRule.dispatcher, CoroutineStart.UNDISPATCHED) { vm.openAccount.collect { opened += it } }
        until { vm.state.value.lookupTrouble == ImageLookupTrouble.NoAccount }
        vm.addAccount()
        until { opened.isNotEmpty() }
        assertEquals(listOf<Profile?>(null), opened)
    }

    @Test
    fun should_openTheAccountsPage_when_reconnectingDidNotHelp() = runTest(UnconfinedTestDispatcher()) {
        reconnect.value = true
        val vm = page(unasked, songsState = InboxImageRow.SONGS_UNREACHED)
        // Asked again as the page opened, and no answer again.
        until { vm.state.value.busy }
        repository.setImageUnreached(entryId, ImageSong.encode(listOf(unasked)))
        val opened = mutableListOf<Profile?>()
        backgroundScope.launch(mainDispatcherRule.dispatcher, CoroutineStart.UNDISPATCHED) { vm.openAccount.collect { opened += it } }
        until { vm.state.value.lookupTrouble == ImageLookupTrouble.Reconnect }
        vm.reconnect()
        until { opened.isNotEmpty() }
        assertEquals("nav", opened.single()?.id)
    }

    // ---- Archiving ----

    @Test
    fun should_leaveArchivingToTheWall_when_itLiesUnderThePage() = runTest(UnconfinedTestDispatcher()) {
        var onWall = 0
        val vm = page(archiveOnWall = { onWall++ })
        var left = 0
        backgroundScope.launch(mainDispatcherRule.dispatcher, CoroutineStart.UNDISPATCHED) { vm.leave.collect { left++ } }

        vm.archive()
        until { left > 0 }

        assertEquals(1, onWall)
        assertEquals("the wall does it, with its undo", 0, archivedHere)
    }

    @Test
    fun should_archiveItself_when_thereIsNoWallUnderIt() = runTest(UnconfinedTestDispatcher()) {
        val vm = page()
        var left = 0
        backgroundScope.launch(mainDispatcherRule.dispatcher, CoroutineStart.UNDISPATCHED) { vm.leave.collect { left++ } }

        vm.archive()
        until { left > 0 }

        assertEquals(1, archivedHere)
    }
}
