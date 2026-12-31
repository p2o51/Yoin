package com.gpo.yoin.ui.inbox.image

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.snapshots.Snapshot
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxAccounts
import com.gpo.yoin.data.inbox.InboxNewPicture
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.InboxRepository
import com.gpo.yoin.data.inbox.image.ImageMatch
import com.gpo.yoin.data.inbox.image.ImageSong
import com.gpo.yoin.data.inbox.image.ImageSongFinder
import com.gpo.yoin.data.inbox.image.InboxImages
import com.gpo.yoin.data.inbox.image.InboxTextRead
import com.gpo.yoin.data.inbox.image.InboxTextReader
import com.gpo.yoin.data.inbox.image.withAnswer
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
import com.gpo.yoin.ui.inbox.InboxImageReading
import com.gpo.yoin.ui.inbox.InboxNowPlaying
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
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
    private val opened = mutableListOf<InboxImageViewModel>()
    private val appJobs = mutableSetOf<Job>()

    /** Every state the page had, in order: the test clock runs ahead while a test waits. */
    private val seen = CopyOnWriteArrayList<InboxImageScreenState>()
    private var archivedHere = 0
    private val player = FakePlayer()
    private val played get() = player.lists
    private val added = mutableListOf<Pair<String, String>>()
    private var addWorks = true
    private val notices = mutableListOf<AppNotice>()
    private val said: List<UiText> get() = notices.map { it.message }
    private var online = true

    /** The app's player: what it was asked for, and what it then says is playing. */
    private class FakePlayer : ImagePlayer {
        override val now = MutableStateFlow<InboxNowPlaying?>(null)
        var fromHere = false
        var at = 0L
        var toggled = 0
        val lists = mutableListOf<Triple<String, List<String>, Int>>()
        val from = mutableListOf<Pair<Long, Boolean>>()
        val heard = mutableListOf<String>()
        val replaced = mutableListOf<Pair<String, String>>()

        private fun plays(track: Track, playing: Boolean = true) {
            now.value = InboxNowPlaying(null, track.id.provider, track.id.rawId, playing)
        }

        override fun hasList() = fromHere
        override fun positionMs() = at
        override suspend fun playList(profileId: String, tracks: List<Track>, start: Int, positionMs: Long, paused: Boolean): Boolean {
            lists += Triple(profileId, tracks.map { it.id.rawId }, start)
            from += positionMs to paused
            fromHere = true
            plays(tracks[start], !paused)
            return true
        }

        override suspend fun hear(profileId: String, track: Track): Boolean {
            heard += track.id.rawId
            fromHere = false
            plays(track)
            return true
        }

        override fun replace(old: MediaId, track: Track): Boolean {
            replaced += old.rawId to track.id.rawId
            if (now.value?.rawId == old.rawId) plays(track, now.value!!.isPlaying)
            return true
        }

        override fun togglePause() {
            toggled++
            now.value = now.value?.let { it.copy(isPlaying = !it.isPlaying) }
        }
    }
    private val reconnect = MutableStateFlow(false)
    private var reconnected = false

    private val nav = FakeMusicSource(id = MediaId.PROVIDER_SUBSONIC, profileId = "nav")
    private val spot = FakeMusicSource(id = MediaId.PROVIDER_SPOTIFY, profileId = "spot")
    private val active = MutableStateFlow<String?>("nav")
    private var reached = true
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
    fun tearDown() {
        // A page still reading, and what it left to the app, must be gone before its database is: being cancelled isn't
        // enough, what runs off the test scheduler goes on until it notices.
        opened.forEach { it.viewModelScope.cancel() }
        val going = opened.map { it.viewModelScope.coroutineContext.job } + appJobs
        runBlocking {
            withTimeoutOrNull(10_000) {
                while (going.any { !it.isCompleted }) {
                    mainDispatcherRule.dispatcher.scheduler.runCurrent()
                    delay(1)
                }
            }
        }
        database.close()
    }

    /** The picture's words: two songs and a line of talk. */
    private var lines = listOf(
        OcrLine("Citron - 水野ハル", 40, 100, 600, 140),
        OcrLine("夜明けの自転車 ミナトノオト", 40, 200, 600, 240),
        OcrLine("Blue Rev, Half Lantern again", 40, 300, 600, 340),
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

    private val lemon = song("lemon", "Citron", "水野ハル", 0)
    private val idol = song("idol", "夜明けの自転車", "ミナトノオト", 1)

    private val unasked = ImageSong("lemon", "Citron", "水野ハル", ImageSong.UNLOOKED, listOf(0))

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
            override fun activeProfileId(): String? = active.value
            override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? =
                if (reached) block(if (profileId == "spot") spot else nav) else null
        }
        val images = InboxImages(
            dir = folder.newFolder("inbox"),
            repository = repository,
            reader = object : InboxTextReader {
                override suspend fun read(file: File): InboxTextRead = error("not read here")
            },
            finder = ImageSongFinder(accounts),
        )
        val posted = AppNotices()
        val main = mainDispatcherRule.dispatcher
        val vm = InboxImageViewModel(
            entryId = entryId,
            repository = repository,
            images = images,
            profiles = profiles,
            activeProfileId = active,
            activeSource = MutableStateFlow(nav.takeIf { profiles.value.isNotEmpty() }),
            addSong = { profile, id ->
                added += profile to id.rawId
                if (addWorks) Result.success(Unit) else Result.failure(IllegalStateException("refused"))
            },
            player = player,
            useAccount = {
                active.value = it
                true
            },
            archiveEntry = {
                archivedHere++
                repository.archive(entryId)?.let { gone -> { repository.undoArchive(gone) } }
            },
            notices = posted,
            needsReconnect = reconnect,
            retryAccount = { reconnected },
            pickerBackend = backend,
            appScope = backgroundScope,
            archiveOnWall = archiveOnWall,
            online = { online },
        )
        opened += vm
        appJobs += backgroundScope.coroutineContext.job
        backgroundScope.launch(main) { vm.state.collect { seen += it } }
        backgroundScope.launch(main) { posted.notices.collect { notices += it } }
        until { vm.state.value.loaded && !vm.state.value.gone }
        return vm
    }

    /**
     * Room answers off the test scheduler: waits on the clock until [ok]. The page's due work is run by [runTest]
     * meanwhile, and by it alone: a second thread running it would skip what shows for a beat only.
     */
    private suspend fun until(ok: () -> Boolean) = withContext(Dispatchers.Default) {
        withTimeout(20_000) { while (!ok()) delay(5) }
    }

    private fun plays(song: ImageSong, playing: Boolean = true) {
        player.now.value = InboxNowPlaying(null, MediaId.PROVIDER_SUBSONIC, song.mediaId!!, playing)
    }

    private fun finds(vararg tracks: Track) {
        nav.fakeLibrary.searchResults = SearchResults(tracks = tracks.toList())
    }

    private val blueRev = testTrack(id = MediaId.subsonic("bluerev"), title = "Blue Rev", artist = "Half Lantern")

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
    fun should_playWhatTheListShowsAsFound_fromTheTop() = runTest(UnconfinedTestDispatcher()) {
        val vm = page(lemon.copy(state = ImageSong.REVIEW), idol)
        vm.playAll()
        until { played.isNotEmpty() }
        assertEquals("one that hangs under the list isn't in it", Triple("nav", listOf("idol"), 0), played.single())
    }

    @Test
    fun should_pauseAndGoOn_when_itsListIsWhatPlays() = runTest(UnconfinedTestDispatcher()) {
        val vm = page(lemon, idol)
        vm.playAll()
        until { vm.state.value.playing && vm.state.value.fromHere }
        vm.playAll()
        until { !vm.state.value.playing }
        vm.play("lemon")
        until { vm.state.value.playing }
        assertEquals(2, player.toggled)
        assertEquals(1, played.size)
        // Another of its songs is not a pause.
        vm.play("idol")
        until { played.size == 2 }
        assertEquals(2, player.toggled)
    }

    @Test
    fun should_startItsOwnList_when_theSongPlaysFromElsewhere() = runTest(UnconfinedTestDispatcher()) {
        val vm = page(lemon, idol)
        plays(lemon)
        until { vm.state.value.nowKey == "lemon" }
        vm.playAll()
        until { played.isNotEmpty() }
        assertEquals(0, player.toggled)
    }

    // ---- Which account ----

    private fun twoAccounts() {
        profiles.value = listOf(testProfile(id = "nav", provider = MediaId.PROVIDER_SUBSONIC), testProfile(id = "spot", provider = MediaId.PROVIDER_SPOTIFY))
    }

    private fun onSpotify(vararg titles: Pair<String, String>) {
        spot.fakeLibrary.searchResults = SearchResults(tracks = titles.mapIndexed { i, (title, artist) -> testTrack(id = MediaId(MediaId.PROVIDER_SPOTIFY, "s$i"), title = title, artist = artist) })
    }

    @Test
    fun should_takeATitleBrokenOverTwoLines_asOneWord() = runTest(UnconfinedTestDispatcher()) {
        lines = listOf(OcrLine("昨日聴いた「また明日の駅", 40, 100, 1000, 140), OcrLine("で」がよかった", 40, 150, 400, 190), OcrLine("水野ハル", 40, 300, 300, 340))
        val vm = page()
        vm.openWords()
        until { vm.state.value.words != null }
        vm.byLetter(true)
        until { vm.state.value.words!!.letters }
        val tiles = vm.state.value.words!!.tiles
        val name = tiles.filter { it.line == 0 }.dropWhile { it.text != "ま" }.map { it.index } + tiles.first { it.line == 1 }.index
        vm.pickWords(name.toSet(), on = true)
        until { vm.state.value.words!!.picked.size == name.size }
        assertEquals("また明日の駅で", vm.state.value.words!!.query)
        vm.pickWords(tiles.filter { it.line == 2 }.map { it.index }.toSet(), on = true)
        until { vm.state.value.words!!.picked.size > name.size }
        assertEquals("the artist is a word of its own", "また明日の駅で 水野ハル", vm.state.value.words!!.query)
        vm.drop()
        until { vm.state.value.songs.isNotEmpty() }
        val song = ImageSong.decode(repository.image(entryId)!!.songsJson).single()
        assertEquals(listOf(1, 1), song.wordsPerLine)
        assertEquals("marked where it stands", 3, song.spans.size)
    }

    @Test
    fun should_showAndPlayTheSongs_asTheAccountChosenHasThem() = runTest(UnconfinedTestDispatcher()) {
        twoAccounts()
        onSpotify("Citron" to "水野ハル")
        val vm = page(lemon, idol)
        assertEquals("the one in use, as it has them", "nav", vm.state.value.source)
        vm.openSources()
        until { vm.state.value.sources.map { it.songs to it.asking } == listOf(2 to false, 1 to false) }
        vm.chooseSource("spot")
        until { vm.state.value.source == "spot" }
        assertEquals(listOf("lemon"), vm.state.value.found.map { it.key })
        assertEquals("the other hangs under the list", listOf("idol"), vm.state.value.hanging.map { it.key })
        vm.playAll()
        until { played.isNotEmpty() }
        assertEquals(Triple("spot", listOf("s0"), 0), played.single())
        vm.chooseSource("nav")
        until { vm.state.value.found.size == 2 }
        assertEquals("and back at once, nothing asked again", emptyList<ImageSongUi>(), vm.state.value.hanging)
    }

    @Test
    fun should_leaveTheListAlone_when_anotherAccountOfTheServiceNumbersItsSongsTheSame() = runTest(UnconfinedTestDispatcher()) {
        profiles.value = listOf(testProfile(id = "nav", provider = MediaId.PROVIDER_SUBSONIC), testProfile(id = "nav2", provider = MediaId.PROVIDER_SUBSONIC))
        val theirs = ImageMatch.of(testTrack(id = MediaId.subsonic("lemon"), title = "Citron", artist = "水野ハル"), ImageSong.FOUND)
        val vm = page(lemon.withAnswer("nav2", theirs))
        vm.playAll()
        until { vm.state.value.nowKey == "lemon" }

        vm.chooseSource("nav2")
        until { vm.state.value.source == "nav2" }
        assertNull("another song than the one heard", vm.state.value.nowKey)
        finds(blueRev)
        vm.openWords("lemon")
        until { vm.state.value.words?.hits.orEmpty().any { it.title == "Blue Rev" } }
        vm.pickHit(vm.state.value.words!!.hits.first { it.title == "Blue Rev" })
        until { vm.state.value.words == null }
        assertEquals(emptyList<Pair<String, String>>(), player.replaced)
        vm.playAll()
        until { played.size == 2 }
        assertEquals(Triple("nav2", listOf("bluerev"), 0), played.last())
    }

    @Test
    fun should_beginWithTheAccountThatHasTheSongs_when_theOneInUseHasNone() = runTest(UnconfinedTestDispatcher()) {
        twoAccounts()
        active.value = "spot"
        val vm = page(lemon, idol)
        until { vm.state.value.source == "nav" }
        assertEquals(2, vm.state.value.found.size)
    }

    @Test
    fun should_stayWithTheAccountInUse_when_itWasNotAskedYet_andHasThem() = runTest(UnconfinedTestDispatcher()) {
        twoAccounts()
        onSpotify("Citron" to "水野ハル")
        active.value = "spot"
        val vm = page(lemon)
        until { vm.state.value.found.isNotEmpty() }
        assertEquals("spot", vm.state.value.source)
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

    // ---- 分词: words for more songs ----

    @Test
    fun should_putTheChosenWordsOnTheList_andLookForThemAtOnce_andGoOn() = runTest(UnconfinedTestDispatcher()) {
        finds(blueRev)
        val vm = page(lemon)
        vm.openWords()
        until { vm.state.value.words != null }
        vm.pickWords(setOf(vm.tile("Blue"), vm.tile("Rev")), on = true)
        until { vm.state.value.words!!.query == "Blue Rev" }
        assertTrue("nothing is looked for before it is on the list", nav.fakeLibrary.searchQueries.isEmpty())
        vm.drop()
        until { vm.state.value.songs.size == 2 && vm.state.value.songs.first().found }
        val made = vm.state.value.songs.first()
        assertEquals("marked where it was chosen", listOf(2), made.places.values.single().single().lines)
        assertEquals(made.key, vm.state.value.dropped?.key)
        assertEquals("ready for the next", ImageMode.Words, vm.state.value.mode)
        assertEquals("", vm.state.value.words!!.query)
        assertTrue(vm.state.value.words!!.picked.isEmpty())
    }

    @Test
    fun should_showItsWords_whileItIsLookedFor() = runTest(UnconfinedTestDispatcher()) {
        val vm = page(ImageSong.added("Blue Rev"), lemon, songsState = InboxImageRow.SONGS_PENDING)
        val waiting = vm.state.value.list.first()
        assertEquals(ImageSongState.Looking to "Blue Rev", waiting.state to waiting.title)
        assertNull(waiting.artist)
    }

    @Test
    fun should_takeTheWordsStillChosen_when_done() = runTest(UnconfinedTestDispatcher()) {
        finds(blueRev)
        val vm = page()
        vm.openWords()
        until { vm.state.value.words != null }
        vm.pickWords(setOf(vm.tile("Blue"), vm.tile("Rev")), on = true)
        vm.done()
        until { vm.state.value.mode == ImageMode.Songs && vm.state.value.found.size == 1 }
        vm.openWords()
        until { vm.state.value.mode == ImageMode.Words }
        vm.done()
        until { vm.state.value.mode == ImageMode.Songs }
        assertEquals("nothing chosen, nothing added", 1, vm.state.value.songs.size)
    }

    @Test
    fun should_stirTheSongThatIsThere_when_itsWordsComeAgain() = runTest(UnconfinedTestDispatcher()) {
        finds(blueRev)
        val vm = page()
        vm.openWords()
        until { vm.state.value.words != null }
        vm.setQuery("Blue Rev")
        vm.drop()
        until { vm.state.value.found.size == 1 }
        vm.setQuery("blue rev")
        vm.drop()
        until { vm.state.value.nudged?.key == vm.state.value.songs.single().key }
    }

    @Test
    fun should_hangIt_when_theAccountHasNoSuchSong_andSayWhy_when_itCouldNotBeAsked() = runTest(UnconfinedTestDispatcher()) {
        val vm = page(lemon)
        vm.openWords()
        until { vm.state.value.words != null }
        vm.setQuery("片道切符")
        vm.drop()
        until { vm.state.value.hanging.singleOrNull()?.state == ImageSongState.NotFound }
        reached = false
        online = false
        vm.setQuery("満ちる潮 柊そら")
        vm.drop()
        until { vm.state.value.lookupTrouble == ImageLookupTrouble.Offline }
        assertEquals("満ちる潮 柊そら", vm.state.value.list.first { it.state == ImageSongState.Unlooked }.title)
        reached = true
        online = true
        finds(testTrack(id = MediaId.subsonic("tide"), title = "満ちる潮", artist = "柊そら"))
        vm.lookAgain()
        until { vm.state.value.list.any { it.found && it.artist == "柊そら" } }
        assertNull(vm.state.value.lookupTrouble)
    }

    // ---- Back from Google Lens (YOI-226) ----

    private val copiedList = "Here are some songs:\n1. Glass Harbour / Half Lantern\n2. 夜を渡る傘 / 柊そら\n3. Slow Ferry / Marlow Pines"
    private val albumLink = "https://open.spotify.com/album/1a2B3c4D5e6F7g8H9i0JkL"

    private suspend fun undo() = notices.last().action!!.onClick()

    @Test
    fun should_putTheOneNameOnTheList_when_backFromLens() = runTest(UnconfinedTestDispatcher()) {
        finds(blueRev)
        val vm = page()
        vm.onClipboard("  Blue\n Rev ")
        until { vm.state.value.found.size == 1 }
        assertEquals("Blue Rev", vm.state.value.found.single().title)
        until { notices.isNotEmpty() }
        undo()
        until { vm.state.value.songs.isEmpty() }
    }

    @Test
    fun should_sayItIsOnTheList_when_theNameCopiedIsThereAlready() = runTest(UnconfinedTestDispatcher()) {
        finds(blueRev)
        val vm = page()
        vm.onClipboard("Blue Rev")
        until { vm.state.value.found.size == 1 && said.size == 1 }
        vm.onClipboard("Blue Rev")
        until { said.size == 2 }
        assertEquals(UiText.Res(R.string.inbox_image_there), said.last())
        assertEquals(1, vm.state.value.songs.size)
    }

    @Test
    fun should_sayThereIsNoSong_andPutNothingIn_when_theTextHasNone() = runTest(UnconfinedTestDispatcher()) {
        val vm = page(lemon)
        vm.onClipboard("I couldn't tell you much about this picture, but it looks like a quiet evening street somewhere near the coast.")
        until { said.isNotEmpty() }
        assertEquals(listOf<UiText>(UiText.Res(R.string.inbox_image_no_song)), said)
        assertEquals(listOf("lemon"), vm.state.value.songs.map { it.key })
        vm.onClipboard(null)
        until { said.size == 2 }
    }

    @Test
    fun should_putEverySongOfTheTextOnTheList_andTakeAllOfItBackAtOnce() = runTest(UnconfinedTestDispatcher()) {
        val vm = page(lemon)
        vm.onClipboard(copiedList)
        until { vm.state.value.songs.size == 4 && vm.state.value.copied.isNotEmpty() }
        assertEquals(listOf("Glass Harbour" to "Half Lantern", "夜を渡る傘" to "柊そら", "Slow Ferry" to "Marlow Pines"), vm.state.value.songs.take(3).map { it.title to it.artist })
        assertEquals(3, vm.state.value.dropped!!.keys.size)
        assertEquals(listOf(ImageCopiedKind.Text to 3), vm.state.value.copied.map { it.kind to it.songs })
        until { notices.isNotEmpty() }
        assertEquals(UiText.Plural(R.plurals.inbox_image_text_came, 3, listOf(3)), said.single())
        undo()
        until { vm.state.value.songs.map { it.key } == listOf("lemon") && vm.state.value.copied.isEmpty() }
    }

    @Test
    fun should_sayItIsThere_andAddNothing_when_aTextWithALineLeftOutIsCopiedAgain() = runTest(UnconfinedTestDispatcher()) {
        val vm = page(lemon)
        vm.onClipboard(copiedList)
        until { vm.state.value.copied.isNotEmpty() }
        val text = vm.state.value.copied.single().id
        vm.openText(text)
        until { vm.state.value.split != null }
        vm.changeText(vm.state.value.split!!.text.toggled(3))
        vm.saveText()
        until { vm.state.value.songs.size == 3 && vm.state.value.copied.single().songs == 2 }
        vm.onClipboard(copiedList)
        until { said.last() == UiText.Res(R.string.inbox_image_there) && vm.state.value.nudged?.key == text }
        assertEquals(listOf("Glass Harbour", "夜を渡る傘"), vm.state.value.songs.take(2).map { it.title })
        assertEquals(3, vm.state.value.songs.size)
        assertEquals(listOf(text to 2), vm.state.value.copied.map { it.id to it.songs })
    }

    @Test
    fun should_keepALinkBesideTheSongs_andNotTwice() = runTest(UnconfinedTestDispatcher()) {
        val vm = page(lemon)
        vm.onClipboard("Have a look: $albumLink?si=abc")
        until { vm.state.value.copied.isNotEmpty() }
        val album = vm.state.value.copied.single()
        assertEquals(ImageCopiedKind.Album to "open.spotify.com", album.kind to album.name)
        assertEquals("no account on its service", null, album.saveIn)
        assertEquals(listOf("lemon"), vm.state.value.songs.map { it.key })
        vm.onClipboard(albumLink)
        until { vm.state.value.nudged?.key == album.id }
        assertEquals(1, vm.state.value.copied.size)
        vm.removeCopied(album.id)
        until { vm.state.value.copied.isEmpty() }
        until { said.last() == UiText.Res(R.string.inbox_image_removed) }
        undo()
        until { vm.state.value.copied.size == 1 }
    }

    @Test
    fun should_putANameIntoTheField_andAListOnTheList_while_wordsAreChosen() = runTest(UnconfinedTestDispatcher()) {
        val vm = page(lemon)
        vm.openWords()
        vm.onClipboard("Blue Rev")
        until { vm.state.value.words?.query == "Blue Rev" }
        assertEquals(1, vm.state.value.songs.size)
        vm.onClipboard(copiedList)
        until { vm.state.value.added.size == 3 }
        assertEquals("the field is left as it is", "Blue Rev", vm.state.value.words?.query)
        vm.openWords("lemon")
        until { vm.state.value.mode == ImageMode.Fix }
        vm.onClipboard("$copiedList\n4. Cedar Smoke / June Alder")
        until { vm.state.value.mode == ImageMode.Songs && vm.state.value.songs.size == 5 }
    }

    @Test
    fun should_followTheText_when_itIsSplitAgain() = runTest(UnconfinedTestDispatcher()) {
        val vm = page(lemon)
        vm.onClipboard(copiedList)
        until { vm.state.value.copied.isNotEmpty() }
        vm.openText(vm.state.value.copied.single().id)
        until { vm.state.value.split != null }
        val text = vm.state.value.split!!.text
        assertEquals("its lines, the one about the list too", 4, text.lines.size)
        vm.changeText(text.swapped(1).toggled(3))
        vm.saveText()
        until { vm.state.value.songs.size == 3 }
        assertEquals(listOf("Half Lantern" to "Glass Harbour", "夜を渡る傘" to "柊そら"), vm.state.value.songs.take(2).map { it.title to it.artist })
        assertNull(vm.state.value.split)
        until { vm.state.value.copied.single().songs == 2 }
        // One of its songs torn off by itself: the text knows.
        vm.remove(vm.state.value.songs.first().key)
        until { vm.state.value.copied.single().songs == 1 }
        // None taken: the text goes.
        vm.openText(vm.state.value.copied.single().id)
        until { vm.state.value.split != null }
        vm.changeText(vm.state.value.split!!.text.toggled(2))
        vm.saveText()
        until { vm.state.value.copied.isEmpty() && vm.state.value.songs.map { it.key } == listOf("lemon") }
        until { said.last() == UiText.Res(R.string.inbox_image_removed) }
        undo()
        until { vm.state.value.copied.isNotEmpty() && vm.state.value.songs.size == 2 }
    }

    // ---- 换一首: one song put right ----

    @Test
    fun should_openWithItsOwnWords_whatItIsNow_andWhatElseItMayBe() = runTest(UnconfinedTestDispatcher()) {
        finds(testTrack(id = MediaId.subsonic("lemon"), title = "Citron", artist = "水野ハル"), blueRev)
        val vm = page(lemon, idol)
        vm.playAll()
        until { vm.state.value.playing }
        vm.openWords("lemon")
        until { vm.state.value.words?.hits.orEmpty().size == 2 }
        val words = vm.state.value.words!!
        assertEquals("lemon", words.target)
        assertTrue(words.given)
        assertTrue("its words: ${words.query}", words.query.contains("Citron") && words.query.contains("水野ハル"))
        assertEquals("what it is now leads, once", listOf("Citron" to true, "Blue Rev" to false), words.hits.map { it.title to it.current })
        assertFalse("the ears are wanted: the list waits", vm.state.value.playing)
        vm.showSongs()
        until { vm.state.value.playing }
    }

    @Test
    fun should_openWithTheNameAsRead_when_thePictureSpellsItOtherwise() = runTest(UnconfinedTestDispatcher()) {
        val vm = page(song("tide", "満ちる潮", "柊そら", 2))
        vm.openWords("tide")
        until { vm.state.value.words != null }
        val words = vm.state.value.words!!
        assertEquals("not the whole line it was read from", emptySet<Int>(), words.picked)
        assertTrue("its name: ${words.query}", "満ちる潮" in words.query && "Blue" !in words.query)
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
    fun should_putTheRightSongInTheWrongOnesPlace_inTheQueueToo() = runTest(UnconfinedTestDispatcher()) {
        finds(blueRev)
        val vm = page(lemon.copy(saved = true), idol)
        vm.playAll()
        until { vm.state.value.playing }
        vm.openWords("lemon")
        until { vm.state.value.words?.hits.orEmpty().size == 2 }
        vm.pickHit(vm.state.value.words!!.hits.last())
        until { vm.state.value.mode == ImageMode.Songs && vm.state.value.songs.any { it.title == "Blue Rev" } }
        val songs = vm.state.value.songs
        assertEquals(listOf("Blue Rev", "夜明けの自転車"), songs.map { it.title })
        assertEquals("the words on the picture stay", "Citron", songs.first().readTitle)
        assertFalse("another song: not the one kept", songs.first().saved)
        assertEquals("lemon", vm.state.value.landed)
        assertEquals(listOf("lemon" to "bluerev"), player.replaced)
        until { vm.state.value.playing && vm.state.value.nowKey == "lemon" }
        assertEquals("the queue was not started over", 1, played.size)
    }

    @Test
    fun should_beFound_when_oneThatWasNotIsPutRight() = runTest(UnconfinedTestDispatcher()) {
        val vm = page(lemon, ImageSong("idol", "夜明けの自転車", "ミナトノオト", ImageSong.NOT_FOUND, listOf(1)))
        finds(blueRev)
        vm.openWords("idol")
        until { vm.state.value.words?.hits.orEmpty().isNotEmpty() }
        vm.pickHit(vm.state.value.words!!.hits.last())
        until { vm.state.value.found.size == 2 }
        assertEquals(listOf("lemon", "idol"), vm.state.value.songs.map { it.key })
    }

    @Test
    fun should_goBackToWhereTheListWas_when_oneWasOnlyListenedTo() = runTest(UnconfinedTestDispatcher()) {
        finds(blueRev)
        val vm = page(lemon, idol)
        vm.play("idol")
        until { vm.state.value.nowKey == "idol" }
        player.at = 42_000L
        vm.openWords("idol")
        until { vm.state.value.words?.hits.orEmpty().size == 2 }
        vm.hear(vm.state.value.words!!.hits.last())
        until { vm.state.value.words!!.hits.last().heard }
        assertEquals(listOf("bluerev"), player.heard)
        vm.showSongs()
        until { played.size == 2 }
        assertEquals(Triple("nav", listOf("lemon", "idol"), 1), played.last())
        assertEquals("where it was, going on", 42_000L to false, player.from.last())
    }

    @Test
    fun should_goOnWithTheSongHeard_when_itIsTaken() = runTest(UnconfinedTestDispatcher()) {
        finds(blueRev)
        val vm = page(lemon, idol)
        vm.play("idol")
        until { vm.state.value.nowKey == "idol" }
        vm.openWords("idol")
        until { vm.state.value.words?.hits.orEmpty().size == 2 }
        vm.hear(vm.state.value.words!!.hits.last())
        until { vm.state.value.words!!.hits.last().heard }
        player.at = 7_000L
        vm.pickHit(vm.state.value.words!!.hits.last())
        until { played.size == 2 }
        assertEquals(Triple("nav", listOf("lemon", "bluerev"), 1), played.last())
        assertEquals(7_000L to false, player.from.last())
    }

    @Test
    fun should_lookOnce_when_theWordsChangeOneAfterAnother() = runTest(UnconfinedTestDispatcher()) {
        finds(blueRev)
        val vm = page(lemon)
        vm.openWords("lemon")
        until { vm.state.value.words?.running == false }
        nav.fakeLibrary.searchQueries.clear()
        vm.pickWords(setOf(vm.tile("Blue")), on = true)
        vm.pickWords(setOf(vm.tile("Rev")), on = true)
        until { vm.state.value.words!!.let { !it.running && it.query == "Blue Rev" } }
        assertEquals(listOf("Blue Rev"), nav.fakeLibrary.searchQueries.distinct())
    }

    @Test
    fun should_takeItOffThePicture_withAWayBack() = runTest(UnconfinedTestDispatcher()) {
        val vm = page(lemon, idol)
        vm.remove("lemon")
        until { vm.state.value.songs.map { it.key } == listOf("idol") && notices.isNotEmpty() }
        assertEquals(UiText.Res(R.string.inbox_image_removed), said.single())
        notices.single().action!!.onClick()
        until { vm.state.value.songs.map { it.key } == listOf("lemon", "idol") }
    }

    @Test
    fun should_giveTheSongsMenuTheSong_asTheAccountHasIt() = runTest(UnconfinedTestDispatcher()) {
        val vm = page(lemon, idol.copy(state = ImageSong.REVIEW))
        assertEquals(MediaId.subsonic("lemon"), vm.trackOf("lemon")?.id)
        assertNull("not for sure: no menu", vm.trackOf("idol"))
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
    fun should_addTheOneSong_when_itsMenuAsks() = runTest(UnconfinedTestDispatcher()) {
        backend.playlist("p1", "Night Drive")
        val vm = page(lemon, idol)
        vm.openPlaylists("idol")
        until { vm.state.value.playlists?.lists.orEmpty().isNotEmpty() }
        vm.addToPlaylist(vm.state.value.playlists!!.lists.single().key)
        until { vm.state.value.mode == ImageMode.Songs }
        until { backend.calls.isNotEmpty() }
        assertEquals(listOf(FakePlaylistBackend.Call("add", "p1", listOf("idol"))), backend.calls)
    }

    @Test
    fun should_putTheAccountInUse_when_itsPlaylistsAreOpened() = runTest(UnconfinedTestDispatcher()) {
        twoAccounts()
        backend.playlist("p1", "Night Drive")
        onSpotify("Citron" to "水野ハル")
        val vm = page(lemon)
        vm.chooseSource("spot")
        until { vm.state.value.source == "spot" && vm.state.value.found.isNotEmpty() }
        vm.openPlaylists()
        until { active.value == "spot" }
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
        active.value = null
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
        until { left > 0 && notices.isNotEmpty() }
        assertEquals(1, archivedHere)
        assertFalse(entryId in repository.images.first())

        // The page is gone, the way back is not.
        assertTrue(vm.archived)
        notices.last().action!!.onClick()
        assertFalse("brought back: a page still there stays", vm.archived)
        repository.images.first { entryId in it }
    }

    @Test
    fun should_waitForItsUndo_when_noOtherWindowWouldShowIt() = runTest {
        val shown = SnackbarHostState()
        var archived = true
        var left = 0
        suspend fun leave() = leaveOnceRead(shown, archived = { archived }) { left++ }

        // Left alone, it goes with its notice.
        val notice = launch { shown.showSnackbar("Archived", "Undo", duration = SnackbarDuration.Indefinite) }
        val page = launch { leave() }
        advanceTimeBy(5_000)
        Snapshot.sendApplyNotifications()
        assertEquals(0, left)
        shown.currentSnackbarData!!.dismiss()
        runCurrent()
        Snapshot.sendApplyNotifications()
        advanceUntilIdle()
        assertEquals(1, left)
        assertTrue(notice.isCompleted && page.isCompleted)

        // Undone, it stays.
        launch { if (shown.showSnackbar("Archived", "Undo", duration = SnackbarDuration.Indefinite) == SnackbarResult.ActionPerformed) archived = false }
        launch { leave() }
        advanceTimeBy(1_000)
        shown.currentSnackbarData!!.performAction()
        runCurrent()
        Snapshot.sendApplyNotifications()
        advanceUntilIdle()
        assertEquals(1, left)
    }

    @Test
    fun should_notBringBackAnEntryWithoutItsPicture_when_theUndoComesLate() = runTest(UnconfinedTestDispatcher()) {
        val vm = page()
        vm.archive()
        until { notices.isNotEmpty() }
        repository.pictures(entryId).rows.forEach { repository.deleteImage(it.id) }

        notices.last().action!!.onClick()
        until { notices.size == 2 }
        assertEquals(UiText.Res(R.string.inbox_image_gone), notices.last().message)
        assertFalse(entryId in repository.images.first())
    }

    // ---- Several pictures (YOI-226) ----

    private val also = listOf(OcrLine("Citron", 40, 100, 600, 140), OcrLine("Half Lantern", 40, 200, 600, 240))

    /** One more picture of the entry, read, with [songs] on it; its id. */
    private suspend fun InboxImageViewModel.another(name: String, lines: List<OcrLine>, vararg songs: ImageSong): String {
        val row = InboxImageRow(
            entryId = entryId, filePath = File(folder.root, "$name.png").path, mimeType = "image/png", width = 1080, height = 2400,
            sizeBytes = 1L, contentHash = name, screenshot = true, appName = null, textState = InboxImageRow.TEXT_READ,
            text = OcrText(lines).text, linesJson = OcrText.encode(lines), readAt = 1L, songsState = InboxImageRow.SONGS_CHECKED,
            songsJson = ImageSong.encode(songs.toList()), checkedAt = 1L, id = name,
        )
        val before = state.value.pictures.size
        repository.addImages(entryId, listOf(InboxNewPicture(name) { row }), copyExists = { true })
        until { state.value.pictures.size == before + 1 }
        return name
    }

    @Test
    fun should_putTogetherASong_fromWordsOfTwoPictures() = runTest(UnconfinedTestDispatcher()) {
        finds(blueRev)
        val vm = page(lemon)
        val second = vm.another("second", also)
        vm.openWords()
        until { vm.state.value.words != null }
        vm.pickWords(setOf(vm.tile("Blue"), vm.tile("Rev")), on = true)
        until { vm.state.value.words!!.query == "Blue Rev" }

        vm.turnTo(1)
        until { vm.state.value.at == 1 }
        assertEquals("what is chosen stays, and shows in the field", "Blue Rev", vm.state.value.words!!.query)
        assertTrue("none of this picture's words are", vm.state.value.words!!.picked.isEmpty())
        vm.pickWords(setOf(vm.tile("Half"), vm.tile("Lantern")), on = true)
        until { vm.state.value.words!!.query == "Blue Rev Half Lantern" }
        vm.turnTo(0)
        until { vm.state.value.at == 0 }
        assertEquals("chosen here still", 2, vm.state.value.words!!.picked.size)

        vm.drop()
        until { vm.state.value.songs.size == 2 && vm.state.value.added.size == 1 }
        assertEquals("", vm.state.value.words!!.query)
        val made = vm.state.value.songs.first()
        assertEquals("marked on both", listOf(entryId, second), made.places.keys.toList())
    }

    @Test
    fun should_countTheSongsOfThisGo_andBeginAgainWithTheNext() = runTest(UnconfinedTestDispatcher()) {
        val vm = page(lemon)
        vm.openWords()
        until { vm.state.value.words != null }
        vm.setQuery("Blue Rev")
        vm.drop()
        until { vm.state.value.added.size == 1 }
        vm.setQuery("Paper Moonrise")
        vm.drop()
        until { vm.state.value.added.size == 2 }
        // One that is there already isn't one more.
        vm.setQuery("Citron 水野ハル")
        vm.drop()
        until { vm.state.value.nudged != null }
        assertEquals(2, vm.state.value.added.size)
        vm.done()
        until { vm.state.value.words == null }
        assertEquals("the list shows them once it is back", 2, vm.state.value.added.size)
        vm.openWords()
        until { vm.state.value.words != null }
        assertTrue(vm.state.value.added.isEmpty())
    }

    @Test
    fun should_showThePictureThatNamesIt_when_aSongIsTapped() = runTest(UnconfinedTestDispatcher()) {
        val vm = page(lemon)
        vm.another("second", also, idol, lemon)
        until { vm.state.value.songs.size == 2 }
        vm.play("idol")
        until { vm.state.value.at == 1 }
        // This one names it too: nothing moves.
        vm.play("lemon")
        until { player.heard.isEmpty() && played.size == 2 }
        assertEquals(1, vm.state.value.at)
    }

    @Test
    fun should_takeThePictureInViewOut_withOneUndo() = runTest(UnconfinedTestDispatcher()) {
        val vm = page(lemon)
        vm.another("second", also, lemon, idol)
        until { vm.state.value.songs.size == 2 }
        vm.turnTo(1)
        until { vm.state.value.at == 1 }
        vm.takeOut()
        until { vm.state.value.pictures.size == 1 && notices.isNotEmpty() }
        assertEquals(listOf("lemon"), vm.state.value.songs.map { it.key })
        assertEquals(0, vm.state.value.at)
        assertEquals(UiText.Res(R.string.inbox_image_taken_out), said.single())
        notices.single().action!!.onClick()
        until { vm.state.value.pictures.size == 2 && vm.state.value.at == 1 }
        assertEquals(2, vm.state.value.songs.size)
        assertEquals(0, archivedHere)
    }

    @Test
    fun should_archiveTheEntry_when_itsOnlyPictureIsTakenOut() = runTest(UnconfinedTestDispatcher()) {
        val vm = page(lemon)
        vm.takeOut()
        until { archivedHere == 1 && vm.archived }
        assertEquals(1, repository.pictures(entryId).shown.size)
    }

    @Test
    fun should_clearOnlyThePictureInView() = runTest(UnconfinedTestDispatcher()) {
        val vm = page(lemon)
        vm.another("second", also, idol)
        until { vm.state.value.songs.size == 2 }
        vm.turnTo(1)
        until { vm.state.value.at == 1 }
        vm.clearReading()
        until { vm.state.value.songs.size == 1 }
        assertEquals(listOf("lemon"), vm.state.value.songs.map { it.key })
        assertEquals(listOf(InboxImageReading.Done, InboxImageReading.NotRead), vm.state.value.pictures.map { it.reading })
    }

    /** Turning the device makes a new window over the same page: another collector of the same state. */
    @Test
    fun should_goOnWhereItWas_when_theWindowIsMadeAnew_whileWordsArePicked() = runTest(UnconfinedTestDispatcher()) {
        val vm = page(lemon)
        vm.another("second", also)
        vm.openWords()
        until { vm.state.value.words != null }
        vm.turnTo(1)
        until { vm.state.value.at == 1 }
        vm.pickWords(setOf(vm.tile("Half")), on = true)
        until { vm.state.value.words!!.query == "Half" }
        val again = vm.state.first()
        assertEquals(1, again.at)
        assertEquals(ImageMode.Words, again.mode)
        assertEquals("Half", again.words!!.query)
        assertEquals(1, again.words.picked.size)
    }
}
