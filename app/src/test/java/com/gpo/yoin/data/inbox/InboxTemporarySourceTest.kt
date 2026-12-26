package com.gpo.yoin.data.inbox

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.local.InboxEntryRow
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.PlaybackHandle
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.openin.MusicLinkLookup
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.openin.SharedPlaylist
import com.gpo.yoin.data.openin.SharedPlaylistTrack
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.testutil.FakeMusicSource
import com.gpo.yoin.testutil.testProfile
import com.gpo.yoin.ui.common.AppNotice
import com.gpo.yoin.ui.common.AppNotices
import com.gpo.yoin.ui.inbox.InboxPlayback
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Inbox phase 2, the temporary source: a friend's Navidrome public share (read from canned pages, as Navidrome
 * serves them) kept with its own audio, refused when it is the listener's own server, needs a login or is gone;
 * its audio played as temporary tracks; audio files copied in, renamed, and their copies gone once archived.
 */
@RunWith(RobolectricTestRunner::class)
class InboxTemporarySourceTest {

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var database: YoinDatabase
    private lateinit var repository: InboxRepository
    private lateinit var scope: CoroutineScope
    private val now = AtomicLong(1_000_000L)
    private val subsonic = FakeMusicSource(id = MediaId.PROVIDER_SUBSONIC, capabilities = ServiceFeatureCatalog.subsonic.capabilities)
    private val profiles = listOf(testProfile(id = "nd", provider = MediaId.PROVIDER_SUBSONIC, displayName = "My Navidrome"))
    private val pages = HashMap<String, NavidromeShareReader.Page>()
    private val fetched = ArrayList<String>()
    private var offline = false

    private val reader = NavidromeShareReader { url ->
        fetched += url
        if (offline) throw java.io.IOException("offline")
        pages[url] ?: NavidromeShareReader.Page(404, "404 page not found")
    }

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), YoinDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        var n = 0
        repository = InboxRepository(database, clock = { now.incrementAndGet() }, newId = { "e${++n}" })
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @After
    fun tearDown() {
        runBlocking { scope.coroutineContext.job.cancelAndJoin() }
        database.close()
    }

    private fun coordinator() = InboxCoordinator(
        scope = scope,
        repository = repository,
        accounts = object : InboxAccounts {
            override suspend fun profiles(): List<Profile> = profiles
            override fun activeProfileId(): String = "nd"
            override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? = block(subsonic)
        },
        matcher = InboxMatcher(),
        writer = InboxLibraryWriter { _, _, _ -> Result.success(Unit) },
    )

    private fun share(ownHosts: Set<String> = emptySet(), files: InboxAudioFiles? = null) = ShareToInbox(
        scope = scope,
        repository = repository,
        coordinator = coordinator(),
        lookup = object : MusicLinkLookup {
            override suspend fun resolve(link: YoinMusicLink): YoinMusicLink? = link
            override suspend fun metadata(link: YoinMusicLink): MusicLinkMetadata? = null
        },
        serviceName = { it.name },
        navidrome = reader,
        ownHosts = { ownHosts },
        audioFiles = files,
    )

    private suspend fun StateFlow<ShareToInboxState>.settled(): ShareToInboxState = withTimeout(5_000) {
        first { it is ShareToInboxState.NoLink || it is ShareToInboxState.Refused || (it is ShareToInboxState.Kept && !it.resolving) }
    }

    // ── Navidrome public shares ──────────────────────────────────────────────────────────────────────

    @Test
    fun should_keepASongWithTheSharesOwnAudio_when_aOneTrackShareIsShared() = runBlocking {
        pages[SONG_URL] = page(SONG_SHARE_INFO, title = "Ajala", image = "$BASE/share/img/eyJ.cover?size=300")

        val kept = share().share("听这个 $SONG_URL 好听").settled() as ShareToInboxState.Kept

        assertEquals("Ajala", kept.title)
        assertEquals("Ezra Collective", kept.artist)
        assertEquals(InboxKind.Song, kept.kind)
        assertNull(kept.link)
        assertEquals(NavidromeShares.SERVICE, kept.serviceLabel)
        val entry = repository.entry(kept.entryId)!!
        assertEquals(SONG_URL, entry.linkUrl)
        assertEquals(NavidromeShares.SERVICE, entry.originService)
        assertTrue(entry.matchable)
        assertTrue(entry.fromNavidromeShare)
        val original = repository.original(kept.entryId)!!
        assertEquals(InboxOriginal.Type.NavidromeShare, original.type)
        assertFalse(original.downloadable)
        assertTrue(original.playable)
        assertEquals("$BASE/share/s/eyJ.s1", original.streamOf(0))

        // Its audio plays as a temporary track: provider "inbox", the share's own stream.
        val tracks = InboxTemporaryTracks.of(entry, original, "Navidrome 分享")
        assertEquals(1, tracks.size)
        val track = tracks.single()
        assertTrue(track.isTemporary)
        assertEquals(MediaId(MediaId.PROVIDER_INBOX, "${entry.id}:0"), track.id)
        assertEquals(kept.entryId, InboxTemporaryTracks.entryIdOf(track))
        assertEquals("Navidrome 分享", track.extras[Track.EXTRA_INBOX_FROM])
        val handle = InboxTemporarySource.playback().handleFor(track) as PlaybackHandle.DirectStream
        assertEquals("$BASE/share/s/eyJ.s1", handle.uri)
        assertTrue(InboxTemporarySource.capabilities.isEmpty())
    }

    @Test
    fun should_keepAnAlbumOrAPlaylistWithItsSongs_when_aShareHoldsSeveralTracks() = runBlocking {
        pages[ALBUM_URL] = page(ALBUM_SHARE_INFO, title = "周末听的", image = "$BASE/share/img/eyJ.cover?size=300")
        pages[PLAYLIST_URL] = page(PLAYLIST_SHARE_INFO, title = "给你的歌", image = "$BASE/share/img/eyJ.p?size=300")

        val album = share().share(ALBUM_URL).settled() as ShareToInboxState.Kept
        val playlist = share().share(PLAYLIST_URL).settled() as ShareToInboxState.Kept

        assertEquals(InboxKind.Album, album.kind)
        assertEquals("叶惠美", album.title)
        assertEquals("周杰伦", album.artist)
        assertEquals(2, repository.playlist(album.entryId)?.tracks?.size)
        assertTrue(repository.original(album.entryId)!!.downloadable)
        assertEquals(InboxKind.Playlist, playlist.kind)
        assertEquals("给你的歌", playlist.title)
        val entry = repository.entry(playlist.entryId)!!
        // A playlist share keeps its songs and is matched per song in every account.
        assertTrue(entry.keepsSongs)
        assertEquals(listOf("One", "Two", "Three"), repository.playlist(playlist.entryId)?.tracks?.map { it.title })
        assertEquals(3, repository.original(playlist.entryId)?.tracks?.size)
    }

    @Test
    fun should_keepNothing_when_theShareIsGone() = runBlocking {
        pages[SONG_URL] = NavidromeShareReader.Page(410, "Share not available anymore\n")

        val refused = share().share(SONG_URL).settled() as ShareToInboxState.Refused

        assertEquals(ShareToInboxState.Refused.Reason.ShareExpired, refused.reason)
        assertTrue(repository.items.first().isEmpty())
    }

    @Test
    fun should_sayExpiredAndKeepNothing_when_aNewShareLinkAnswers404WithAPlainPage() = runBlocking {
        // A link of a share's shape on a host and port, its page a plain 404 (a proxy's, not Navidrome's words).
        val url = "http://192.168.1.20:4533/share/Ab12Cd34Ef"
        pages[url] = NavidromeShareReader.Page(404, "404 page not found\n")

        val refused = share().share("听这个 $url").settled() as ShareToInboxState.Refused

        assertEquals(ShareToInboxState.Refused.Reason.ShareExpired, refused.reason)
        assertEquals(listOf(url), fetched)
        assertTrue(repository.items.first().isEmpty())
        assertTrue(database.inboxDao().all().isEmpty())
    }

    @Test
    fun should_keepNothingAndNotAsk_when_theShareIsOnTheListenersOwnServer() = runBlocking {
        val refused = share(ownHosts = setOf("music.example.com")).share(SONG_URL).settled() as ShareToInboxState.Refused

        assertEquals(ShareToInboxState.Refused.Reason.OwnServer, refused.reason)
        assertTrue(fetched.isEmpty())
        assertTrue(repository.items.first().isEmpty())
    }

    @Test
    fun should_askForAPublicShareLink_when_theLinkNeedsALogin() = runBlocking {
        val login = "https://friend.example.net/app/#/album/7f3a/show"

        val refused = share().share(login).settled() as ShareToInboxState.Refused
        val own = share(ownHosts = setOf("friend.example.net")).share(login).settled() as ShareToInboxState.Refused

        assertEquals(ShareToInboxState.Refused.Reason.NeedsPublicShare, refused.reason)
        assertEquals(ShareToInboxState.Refused.Reason.OwnServer, own.reason)
        assertTrue(repository.items.first().isEmpty())
    }

    @Test
    fun should_sayNoLink_when_aSharePathIsNotANavidromePage() = runBlocking {
        pages["https://blog.example.org/share/AbCdEf1234"] = NavidromeShareReader.Page(200, "<html><body>a blog post</body></html>")

        val state = share().share("https://blog.example.org/share/AbCdEf1234").settled()

        assertTrue(state is ShareToInboxState.NoLink)
        assertTrue(repository.items.first().isEmpty())
    }

    @Test
    fun should_keepTheLinkAndReadItLater_when_theServerCantBeReached() = runBlocking {
        offline = true
        val share = share()
        val kept = share.share(SONG_URL).settled() as ShareToInboxState.Kept
        assertTrue(repository.entry(kept.entryId)!!.pending)
        assertNull(repository.original(kept.entryId))

        offline = false
        pages[SONG_URL] = page(SONG_SHARE_INFO, title = "Ajala", image = "$BASE/share/img/eyJ.cover?size=300")
        share.enrichPendingNow()

        val entry = repository.entry(kept.entryId)!!
        assertEquals("Ajala", entry.title)
        assertFalse(entry.pending)
        assertEquals("$BASE/share/s/eyJ.s1", repository.original(kept.entryId)?.streamOf(0))
    }

    @Test
    fun should_sayExpiredAndOfferTheMatchedVersion_when_aKeptShareIsGoneAtPlay() = runBlocking {
        pages[SONG_URL] = page(SONG_SHARE_INFO, title = "Ajala", image = null)
        val kept = share().share(SONG_URL).settled() as ShareToInboxState.Kept
        // The background search in the account lands first (the fake finds nothing); then it is found there.
        withTimeout(5_000) { while (repository.matches(kept.entryId).isEmpty()) kotlinx.coroutines.delay(10) }
        repository.saveMatch(kept.entryId, "nd", InboxMatch(MediaId.PROVIDER_SUBSONIC, InboxMatch.State.Found("nd-song", "Ajala", "Where I'm Meant to Be")))
        pages[SONG_URL] = NavidromeShareReader.Page(404, "Share not found\n")
        val notices = AppNotices()
        val played = ArrayList<List<Track>>()
        val playedOn = ArrayList<String>()
        val playback = playback(notices, played, playedOn)

        assertFalse(playback.playOriginal(kept.entryId))

        assertTrue(played.isEmpty())
        assertTrue(repository.original(kept.entryId)!!.expired)
        assertFalse(repository.original(kept.entryId)!!.playable)
        val notice = withTimeout(2_000) { notices.notices.first() }
        val action = notice.action
        assertNotNull(action)
        action!!.onClick()
        withTimeout(2_000) { while (playedOn.isEmpty()) kotlinx.coroutines.delay(10) }
        assertEquals(listOf("nd:subsonic:nd-song"), playedOn)
    }

    @Test
    fun should_playFreshTokens_when_aKeptShareIsReadAgainAtPlay() = runBlocking {
        pages[SONG_URL] = page(SONG_SHARE_INFO, title = "Ajala", image = null)
        val kept = share().share(SONG_URL).settled() as ShareToInboxState.Kept
        pages[SONG_URL] = page(SONG_SHARE_INFO.replace("eyJ.s1", "eyJ.fresh"), title = "Ajala", image = null)
        val played = ArrayList<List<Track>>()

        assertTrue(playback(AppNotices(), played, ArrayList()).playOriginal(kept.entryId))

        assertEquals("$BASE/share/s/eyJ.fresh", played.single().single().extras[Track.EXTRA_INBOX_STREAM])
    }

    private fun playback(notices: AppNotices, played: MutableList<List<Track>>, playedOn: MutableList<String>) = InboxPlayback(
        repository = repository,
        shares = reader,
        notices = notices,
        fromLabel = { "Navidrome 分享" },
        playTemporary = { tracks, _ -> played += tracks },
        playMatch = { profileId, _, mediaId, _ ->
            playedOn += "$profileId:$mediaId"
            true
        },
        profileName = { "My Navidrome" },
        togglePlayer = {},
        scope = scope,
    )

    // ── Audio files shared in ────────────────────────────────────────────────────────────────────────

    private fun files(
        tags: InboxAudioTags = InboxAudioTags(),
        graceMs: Long = InboxAudioFiles.GRACE_MS,
        held: InboxHeldStore = InboxHeldStore.None,
    ) = InboxAudioFiles(
        dir = File(folder.root, "inbox-audio"),
        repository = repository,
        tags = { tags },
        clock = { now.get() },
        graceMs = { graceMs },
        held = held,
    )

    private fun audio(name: String, mime: String? = "audio/flac", bytes: ByteArray = ByteArray(2048) { it.toByte() }) =
        InboxAudioFiles.SharedAudio(name = name, mimeType = mime, sizeBytes = bytes.size.toLong(), open = { ByteArrayInputStream(bytes) })

    @Test
    fun should_copyTheFileInAndKeepItsTags_when_anAudioFileIsSharedFromWeChat() = runBlocking {
        val files = files(InboxAudioTags(title = "晴天", artist = "周杰伦", album = "叶惠美", durationSec = 270, picture = byteArrayOf(1, 2, 3)))

        val state = share(files = files).shareFiles(listOf(audio("wx_camera_123.flac")), appName = "微信", label = "微信文件").settled()

        val kept = state as ShareToInboxState.Kept
        assertEquals("晴天", kept.title)
        assertEquals("微信文件", kept.serviceLabel)
        val entry = repository.entry(kept.entryId)!!
        assertEquals(InboxOrigin.File, entry.origin)
        assertEquals("微信", entry.originService)
        assertEquals("叶惠美", entry.album)
        val original = repository.original(kept.entryId)!!
        assertEquals(InboxOriginal.Type.File, original.type)
        assertEquals("flac", original.format)
        assertEquals("微信", original.appName)
        assertTrue(File(original.filePath!!).exists())
        assertEquals(2048L, File(original.filePath!!).length())
        assertTrue(original.playable)
        assertTrue(original.streamOf(0)!!.startsWith("file:"))
        assertNotNull(entry.artworkUrl)
        val track = InboxTemporaryTracks.of(entry, original, "微信文件").single()
        assertEquals("晴天", track.title)
        assertEquals(270, track.durationSec)
    }

    @Test
    fun should_nameItByTheFile_when_itHasNoTags() = runBlocking {
        val result = files().import(audio("02_后来 live.m4a", mime = null), appName = null) as InboxAudioFiles.Imported.Kept
        assertEquals("02 后来 live", result.title)
        assertEquals("m4a", result.format)
        assertEquals("", repository.entry(result.entryId)?.artist)
    }

    @Test
    fun should_refuseIt_when_itIsNotAudio() = runBlocking {
        val state = share(files = files()).shareFiles(listOf(audio("notes.pdf", mime = "application/pdf")), appName = "微信", label = null).settled()
        assertEquals(ShareToInboxState.Refused.Reason.NotAudio, (state as ShareToInboxState.Refused).reason)
        assertTrue(repository.items.first().isEmpty())
        assertTrue(File(folder.root, "inbox-audio").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun should_renameTitleAndArtistAndPlayUnderThem_when_renamed() = runBlocking {
        val kept = files().import(audio("track01.mp3"), appName = null) as InboxAudioFiles.Imported.Kept
        repository.saveMatch(kept.entryId, "nd", InboxMatch(MediaId.PROVIDER_SUBSONIC, InboxMatch.State.NotFound))

        assertTrue(coordinator().rename(kept.entryId, " 夜曲 ", "周杰伦"))

        val entry = repository.entry(kept.entryId)!!
        assertEquals("夜曲", entry.title)
        assertEquals("周杰伦", entry.artist)
        assertEquals(InboxDedupe.key(InboxKind.Song, "夜曲", "周杰伦"), database.inboxDao().byId(kept.entryId)?.dedupeKey)
        val track = InboxTemporaryTracks.of(entry, repository.original(kept.entryId)!!, null).single()
        assertEquals("夜曲", track.title)
        assertEquals("周杰伦", track.artist)
        assertFalse(coordinator().rename(kept.entryId, "  ", "x"))
    }

    @Test
    fun should_keepItsOwnKey_when_renamedToAnotherEntrysName() = runBlocking {
        repository.add(InboxDraft(kind = InboxKind.Song, title = "夜曲", artist = "周杰伦", origin = InboxOrigin.Searched))
        val kept = files().import(audio("track01.mp3"), appName = null) as InboxAudioFiles.Imported.Kept

        assertTrue(repository.rename(kept.entryId, "夜曲", "周杰伦"))

        assertEquals(2, repository.items.first().size)
    }

    @Test
    fun should_deleteTheCopy_when_archivedAndUndoHasHadItsTime() = runBlocking {
        val files = files(InboxAudioTags(picture = byteArrayOf(9)))
        val kept = files.import(audio("a.ogg"), appName = "微信") as InboxAudioFiles.Imported.Kept
        val copy = File(repository.original(kept.entryId)!!.filePath!!)
        val dir = copy.parentFile!!
        assertEquals(2, dir.listFiles()!!.size) // the audio and its cover

        repository.archive(kept.entryId)
        // Within the archive's Undo: the copy stays.
        files.sweep()
        assertTrue(copy.exists())

        // Undo has had its time: the copy, its cover and the entry's audio go.
        now.addAndGet(InboxAudioFiles.GRACE_MS + 1)
        files.sweep()
        assertFalse(copy.exists())
        assertTrue(dir.listFiles()!!.isEmpty())
        assertNull(repository.original(kept.entryId))
    }

    @Test
    fun should_keepTheCopyAsLongAsUndoIsOffered_when_theListenerAskedForMoreTime() = runBlocking {
        val files = files(graceMs = 121_000L)
        val kept = files.import(audio("a.ogg"), appName = "微信") as InboxAudioFiles.Imported.Kept
        val copy = File(repository.original(kept.entryId)!!.filePath!!)
        val archived = repository.archive(kept.entryId)!!

        now.addAndGet(119_000L)
        files.sweep()
        repository.undoArchive(archived)

        assertTrue(copy.exists())
        assertTrue(repository.original(kept.entryId)!!.playable)
    }

    @Test
    fun should_keepTheCopy_when_itsAddWasHeldAsYoinWent() = runBlocking {
        var ids = emptySet<String>()
        val held = object : InboxHeldStore {
            override fun ids() = ids
            override fun keep(id: String) = Unit
            override fun drop(id: String) = Unit
        }
        val files = files(held = held)
        val kept = files.import(audio("a.ogg"), appName = "微信") as InboxAudioFiles.Imported.Kept
        val copy = File(repository.original(kept.entryId)!!.filePath!!)
        ids = setOf(kept.entryId)
        repository.markInLibrary(kept.entryId)
        now.addAndGet(InboxAudioFiles.GRACE_MS + 1)

        // The first sweep of the next start, before the entry is back in the list.
        files.sweep()
        assertTrue(copy.exists())
        assertNotNull(repository.original(kept.entryId))

        // Added for good: it goes as any other.
        ids = emptySet()
        files.sweep()
        assertFalse(copy.exists())
    }

    /** Codex review on #559: a copy goes whichever way its entry left, without the Inbox page being opened. */
    @Test
    fun should_deleteTheCopy_when_itsEntryLeaves_withoutTheInboxOpen() = runBlocking {
        val files = InboxAudioFiles(
            dir = File(folder.root, "inbox-audio"),
            repository = repository,
            tags = { InboxAudioTags() },
            clock = { now.get() },
            sweepDelayMs = 50,
        )
        val watcher = files.watch(scope)
        val kept = files.import(audio("b.flac"), appName = "微信") as InboxAudioFiles.Imported.Kept
        val copy = File(repository.original(kept.entryId)!!.filePath!!)
        withTimeout(5_000) { while (repository.originals.first().isEmpty()) kotlinx.coroutines.delay(10) }

        // It leaves (as Add to library or a roll-off would), and its Undo has had its time.
        repository.archive(kept.entryId)
        now.addAndGet(InboxAudioFiles.GRACE_MS + 1)
        withTimeout(5_000) { while (copy.exists()) kotlinx.coroutines.delay(20) }
        assertNull(repository.original(kept.entryId))
        watcher.cancelAndJoin()
    }

    /** Codex review on #559: another share with the same title and artist replaces the songs, so old matches go. */
    @Test
    fun should_dropPlaylistMatches_when_aShareReplacesTheSongs() = runBlocking {
        val draft = InboxDraft(kind = InboxKind.Playlist, title = "给你的歌", artist = "林间", origin = InboxOrigin.Shared, linkUrl = PLAYLIST_URL)
        fun original(entryId: String, at: Long) = InboxOriginal(
            entryId = entryId, type = InboxOriginal.Type.NavidromeShare, pageUrl = PLAYLIST_URL, tracks = emptyList(), coverUrl = null,
            downloadable = false, format = null, appName = null, filePath = null, sizeBytes = null, expired = false, readAt = at,
        )
        val first = repository.keepWithOriginal(draft, ::original, songs = listOf(InboxPlaylistTrack("One"), InboxPlaylistTrack("Two")))
        repository.savePlaylistMatch(
            InboxPlaylistMatch(first.entryId, "p1", "subsonic", checkedCount = 2, totalTracks = 2, tracks = emptyList(), completed = true, updatedAt = 0),
        )

        // The same songs again: the matches stay.
        repository.keepWithOriginal(draft, ::original, songs = listOf(InboxPlaylistTrack("One"), InboxPlaylistTrack("Two")))
        assertNotNull(repository.playlistMatch(first.entryId, "p1"))

        // Other songs under the same name: the old matches go, to be matched again.
        val second = repository.keepWithOriginal(draft, ::original, songs = listOf(InboxPlaylistTrack("Three")))
        assertEquals(first.entryId, second.entryId)
        assertNull(repository.playlistMatch(first.entryId, "p1"))
        assertEquals(listOf("Three"), repository.playlist(first.entryId)?.tracks?.map { it.title })
    }

    @Test
    fun should_keepTheCopy_when_theArchiveIsUndone() = runBlocking {
        val files = files()
        val kept = files.import(audio("a.opus"), appName = null) as InboxAudioFiles.Imported.Kept
        val copy = File(repository.original(kept.entryId)!!.filePath!!)

        val archived = repository.archive(kept.entryId)!!
        repository.undoArchive(archived)
        now.addAndGet(InboxAudioFiles.GRACE_MS + 1)
        files.sweep()

        assertTrue(copy.exists())
        assertTrue(repository.original(kept.entryId)!!.playable)
        assertEquals(InboxEntryRow.STATE_INBOX, database.inboxDao().byId(kept.entryId)?.state)
    }

    @Test
    fun should_deleteTheCopy_when_theAddIsUndone() = runBlocking {
        val files = files()
        val kept = files.import(audio("a.wav"), appName = null) as InboxAudioFiles.Imported.Kept
        val copy = File(repository.original(kept.entryId)!!.filePath!!)
        copy.setLastModified(now.get() - InboxAudioFiles.GRACE_MS - 1)

        database.inboxDao().delete(kept.entryId)
        files.sweep()

        assertFalse(copy.exists())
        assertNull(repository.original(kept.entryId))
    }

    @Test
    fun should_readTheFormat_when_onlyTheNameOrTheTypeSaysIt() {
        assertEquals("flac", InboxAudioFiles.formatOf("song.FLAC", null))
        assertEquals("m4a", InboxAudioFiles.formatOf(null, "audio/mp4"))
        assertEquals("ogg", InboxAudioFiles.formatOf("voice", "application/ogg"))
        assertNull(InboxAudioFiles.formatOf("clip.mp4", "video/mp4"))
    }

    private companion object {
        const val BASE = "https://music.example.com"
        const val SONG_URL = "$BASE/share/SoNg000001"
        const val ALBUM_URL = "$BASE/share/AbC123xyz0"
        const val PLAYLIST_URL = "$BASE/share/PlAy000001"

        /** The share's JSON as Navidrome injects it (`addShareData`), before html/template escapes it. */
        val SONG_SHARE_INFO = """{"id":"SoNg000001","description":"","downloadable":false,"tracks":[""" +
            """{"id":"eyJ.s1","title":"Ajala","artist":"Ezra Collective","album":"Where I'm Meant to Be",""" +
            """"updatedAt":"2024-01-01T00:00:00Z","duration":301.2}]}"""
        val ALBUM_SHARE_INFO = """{"id":"AbC123xyz0","description":"周末听的","downloadable":true,"tracks":[""" +
            """{"id":"eyJ.t1","title":"晴天","artist":"周杰伦","album":"叶惠美","duration":269.6},""" +
            """{"id":"eyJ.t2","title":"东风破","artist":"周杰伦","album":"叶惠美","duration":313}]}"""
        val PLAYLIST_SHARE_INFO = """{"id":"PlAy000001","description":"给你的歌","downloadable":true,"tracks":[""" +
            """{"id":"a","title":"One","artist":"A","album":"X","duration":100},""" +
            """{"id":"b","title":"Two","artist":"B","album":"Y","duration":200},""" +
            """{"id":"c","title":"Three","artist":"C","album":"Z"}]}"""

        /** Navidrome's index.html with the share injected (`window.__SHARE_INFO__ = {{ .ShareInfo }}`). */
        fun page(shareInfo: String, title: String, image: String?): NavidromeShareReader.Page {
            val js = "\"" + shareInfo.replace("\\", "\\\\").replace("\"", "\\\"").replace("'", "\\u0027") + "\""
            val html = """
                <!doctype html><html lang="en"><head><meta charset="utf-8"/>
                <meta property="og:site_name" content="Navidrome">
                <meta property="og:title" content="$title">
                ${image?.let { "<meta property=\"og:image\" content=\"$it\">" }.orEmpty()}
                <script>window.__APP_CONFIG__ = "{\"version\":\"0.58.0\"}"</script>
                <script>window.__SHARE_INFO__ = $js</script>
                </head><body><div id="root"></div></body></html>
            """.trimIndent()
            return NavidromeShareReader.Page(200, html)
        }
    }

    @Test
    fun should_deleteTheCopyAndEverythingElse_when_theEntryIsDeleted() = runBlocking {
        val files = files(InboxAudioTags(picture = byteArrayOf(9)))
        val inbox = InboxCoordinator(
            scope = scope,
            repository = repository,
            accounts = object : InboxAccounts {
                override suspend fun profiles(): List<Profile> = emptyList()
                override fun activeProfileId(): String? = null
                override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? = null
            },
            matcher = InboxMatcher(),
            writer = InboxLibraryWriter { _, _, _ -> Result.success(Unit) },
            dropFiles = { files.sweep() },
        )
        val kept = files.import(audio("a.ogg"), appName = null) as InboxAudioFiles.Imported.Kept
        val dir = File(repository.original(kept.entryId)!!.filePath!!).parentFile!!
        repository.savePlaylist(
            kept.entryId,
            SharedPlaylist(YoinMusicLinkService.NetEaseMusic, "List", null, null, null, 1, listOf(SharedPlaylistTrack("Alpha", listOf("A"), null, 210))),
        )
        repository.savePlaylistMatch(InboxPlaylistMatch(kept.entryId, "nd", MediaId.PROVIDER_SUBSONIC, 1, 1, emptyList(), completed = true, updatedAt = 0))

        inbox.delete(kept.entryId)
        assertEquals("there for the Undo", 2, dir.listFiles()!!.size)
        inbox.purge(kept.entryId).join()

        assertEquals(0, dir.listFiles()!!.size)
        val dao = database.inboxDao()
        assertNull(dao.byId(kept.entryId))
        assertNull(dao.original(kept.entryId))
        assertNull(dao.playlist(kept.entryId))
        assertTrue(dao.playlistMatches(kept.entryId).isEmpty())
    }
}
