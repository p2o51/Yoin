package com.gpo.yoin.ui.inbox.image

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxRepository
import com.gpo.yoin.data.inbox.image.ImageSong
import com.gpo.yoin.data.inbox.image.ImageSongChoice
import com.gpo.yoin.data.inbox.image.InboxImages
import com.gpo.yoin.data.inbox.image.NamesBy
import com.gpo.yoin.data.local.InboxImageRow
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.playlist.PlaylistPickerBackend
import com.gpo.yoin.data.playlist.RepositoryPlaylistPickerBackend
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.shared.inbox.image.OcrLine
import com.gpo.yoin.shared.inbox.image.OcrText
import com.gpo.yoin.shared.inbox.image.WordTile
import com.gpo.yoin.shared.inbox.image.WordTiles
import com.gpo.yoin.ui.common.AppNotice
import com.gpo.yoin.ui.common.AppNotices
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.inbox.InboxImageReading
import com.gpo.yoin.ui.inbox.InboxNowPlaying
import com.gpo.yoin.ui.inbox.InboxPlayback
import com.gpo.yoin.ui.inbox.imageReadingOf
import com.gpo.yoin.ui.inbox.inboxNowPlaying
import com.gpo.yoin.ui.nowplaying.NowPlayingPlaylistPickerController
import com.gpo.yoin.ui.nowplaying.PlaylistNotice
import com.gpo.yoin.ui.nowplaying.PlaylistPickerUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Everything the opened picture's page can ask for; each does nothing by default. */
interface InboxImageActions {
    /** The song's row: play the picture's songs from it, or pause and go on when it is what plays. */
    fun play(key: String) = Unit

    /** The first key: all the songs from the start, or pause and go on. */
    fun playAll() = Unit
    fun save(key: String) = Unit
    fun saveAll() = Unit
    fun confirm(key: String) = Unit

    /** 选词, or 换一首 for the name [target]. */
    fun openWords(target: String? = null) = Unit

    /** The words [indices] taken, or let go. */
    fun pickWords(indices: Set<Int>, on: Boolean) = Unit
    fun setQuery(query: String) = Unit
    fun pickHit(hit: ImageHitUi) = Unit

    /** The account's playlists in the songs' place. */
    fun openPlaylists() = Unit
    fun addToPlaylist(key: String) = Unit
    fun newPlaylist(name: String) = Unit

    /** Back to the songs. */
    fun showSongs() = Unit
    fun clearReading() = Unit
    fun reread() = Unit
    fun lookAgain() = Unit
    fun reconnect() = Unit
    fun addAccount() = Unit
    fun archive() = Unit
}

/**
 * An Inbox picture opened (YOI-97, its page of 2026-12): the songs found on it, to listen to, to keep and to put into a
 * playlist; words picked right on the picture for a song it missed or got wrong, looked for as they are picked. The
 * reading itself is [InboxImages]'.
 */
class InboxImageViewModel internal constructor(
    private val entryId: String,
    repository: InboxRepository,
    private val images: InboxImages,
    profiles: Flow<List<Profile>>,
    private val activeProfileId: StateFlow<String?>,
    private val activeSource: StateFlow<MusicSource?>,
    private val addSong: suspend (profileId: String, id: MediaId) -> Result<Unit>,
    /** Plays tracks of [profileId]'s account from one of them on. */
    private val playTracks: suspend (profileId: String, tracks: List<Track>, start: Int) -> Boolean,
    private val togglePause: () -> Unit = {},
    nowPlaying: Flow<InboxNowPlaying?> = flowOf(null),
    private val archiveEntry: suspend () -> Boolean,
    private val notices: AppNotices,
    /** The account in use needs signing in again (Home's Reconnect). */
    needsReconnect: StateFlow<Boolean> = MutableStateFlow(false),
    /** One more try at the account in use (Home's Reconnect); true when it works now. */
    private val retryAccount: suspend () -> Boolean = { false },
    /** The account in use's playlists; null: none here. */
    pickerBackend: PlaylistPickerBackend? = null,
    /** Where the playlist writes and their Undo run: outlives this page (the app's scope). */
    playlistWriteScope: CoroutineScope? = null,
    onPlaylistMutated: () -> Unit = {},
    /** 归档 left to the wall this page grew out of; null where there is none under it. */
    private val archiveOnWall: (() -> Unit)? = null,
) : ViewModel(), InboxImageActions {

    internal constructor(container: AppContainer, entryId: String, overWall: Boolean = false) : this(
        entryId = entryId,
        repository = container.inboxCoordinator.repository,
        images = container.inboxImages,
        profiles = container.profileManager.profiles,
        activeProfileId = container.profileManager.activeProfileId,
        activeSource = container.profileManager.activeSource,
        addSong = container.inboxCoordinator::addSong,
        playTracks = { profileId, tracks, start -> InboxPlayback.playTracks(container, profileId, tracks, start) },
        togglePause = { InboxPlayback.togglePause(container) },
        nowPlaying = inboxNowPlaying(container.playbackManager.playbackState),
        archiveEntry = { container.inboxCoordinator.archive(entryId) != null },
        notices = container.appNotices,
        needsReconnect = container.profileManager.activeNeedsReconnect,
        retryAccount = container.profileManager::retryActiveSource,
        pickerBackend = RepositoryPlaylistPickerBackend(container.repository),
        playlistWriteScope = container.backgroundScope,
        onPlaylistMutated = container::notifyPlaylistMutation,
        archiveOnWall = if (overWall) ({ container.inboxCoordinator.archivedOnPage.value = entryId }) else null,
    )

    private data class Local(
        val words: ImageWordsUi? = null,
        val playlists: ImageListsUi? = null,
        val listed: Boolean = false,
        val landed: String? = null,
    )

    private val local = MutableStateFlow(Local())
    private var row: InboxImageRow? = null

    private val _leave = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** The page goes: archived here. */
    val leave: SharedFlow<Unit> = _leave.asSharedFlow()

    private data class Account(val active: String?, val source: MusicSource?, val reconnect: Boolean)

    val state: StateFlow<InboxImageScreenState> = combine(
        repository.observeImage(entryId),
        profiles,
        combine(activeProfileId, activeSource, needsReconnect, ::Account),
        nowPlaying,
        local,
    ) { image, accounts, account, now, l ->
        row = image
        if (image == null) return@combine InboxImageScreenState(loaded = true, gone = true)
        val names = accounts.associate { it.id to it.displayName }
        val many = accounts.size > 1
        val kept = ImageSong.decode(image.songsJson).filterNot { it.dismissed }
        val reading = imageReadingOf(image)
        val playing = now?.takeIf { it.entryId == null }?.let { n -> kept.firstOrNull { it.provider == n.provider && it.mediaId == n.rawId } }
        val unasked = reading == InboxImageReading.Unreached || !reading.working && kept.any { it.state == ImageSong.UNLOOKED }
        InboxImageScreenState(
            loaded = true,
            filePath = image.filePath,
            mimeType = image.mimeType,
            width = image.width,
            height = image.height,
            screenshot = image.screenshot,
            appName = image.appName,
            reading = reading,
            text = image.text,
            lines = OcrText.decode(image.linesJson),
            songs = kept.map { song ->
                ImageSongUi(
                    key = song.key,
                    state = stateOf(song),
                    readTitle = song.candidateTitle,
                    readArtist = song.candidateArtist,
                    title = song.title ?: song.candidateTitle,
                    artist = if (song.mediaId == null) song.candidateArtist else song.artist,
                    coverUrl = coverOf(song.coverKey, song.profileId, account.active, account.source),
                    accountName = song.profileId?.takeIf { many }?.let(names::get),
                    saved = song.saved,
                    lines = song.lines,
                )
            },
            nowKey = playing?.key,
            playing = playing != null && now.isPlaying,
            words = l.words,
            playlists = l.playlists,
            listed = l.listed,
            landed = l.landed,
            namesBy = NamesBy.of(image.namesBy),
            lookupTrouble = if (unasked) lookupTrouble(accounts.isEmpty(), account.reconnect) else null,
            canAddAll = canAddAll(pickerBackend != null, account.source),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InboxImageScreenState())

    private fun coverOf(key: String?, profileId: String?, active: String?, source: MusicSource?): String? =
        when (val ref = key?.let(CoverRef::fromStorageKey)) {
            is CoverRef.Url -> ref.url
            null -> null
            else -> ref.takeIf { profileId == active }?.let { source?.resolveCoverUrl(it, COVER_PX) }
        }

    private var profilesNow: List<Profile> = emptyList()

    init {
        viewModelScope.launch { profiles.collect { profilesNow = it } }
        // A read that failed or waited for the text reader is tried again as the page opens.
        viewModelScope.launch { images.opened(entryId) }
    }

    private fun songs(): List<ImageSong> = ImageSong.decode(row?.songsJson).filterNot { it.dismissed }

    private fun song(key: String): ImageSong? = songs().firstOrNull { it.key == key }

    private fun say(text: UiText) = notices.post(AppNotice(text))

    // ---- Listening ----

    override fun play(key: String) {
        if (state.value.nowKey == key) togglePause() else start(key)
    }

    override fun playAll() {
        if (state.value.nowKey != null) togglePause() else start(null)
    }

    /**
     * The picture's songs from [key] on, in the order they are listed; null: from the start. One account plays at a
     * time: the tapped song's, else the one in use when it has any of them; how many are left out is said.
     */
    private fun start(key: String?) {
        val all = queueOf(songs())
        val first = all.firstOrNull { it.key == key } ?: all.firstOrNull { it.profileId == activeProfileId.value } ?: all.firstOrNull() ?: return
        val profileId = first.profileId ?: return
        val mine = all.filter { it.profileId == profileId }
        val from = if (key == null) 0 else mine.indexOf(first)
        viewModelScope.launch {
            if (!playTracks(profileId, mine.mapNotNull { it.toTrack() }, from)) {
                say(UiText.Res(R.string.inbox_original_play_failed))
            } else if (key == null && mine.size < all.size) {
                val missing = all.size - mine.size
                say(UiText.Plural(R.plurals.inbox_image_play_left_out, missing, listOf(missing)))
            }
        }
    }

    // ---- Keeping ----

    /** 加入资料库: the song into its account's library; the picture stays in the Inbox (it may hold more). */
    override fun save(key: String) {
        viewModelScope.launch { if (!keep(key)) say(UiText.Res(R.string.inbox_image_save_failed)) }
    }

    private var savingAll: Job? = null

    /** 全部加入资料库: every song found for sure. Those to check wait until they are. */
    override fun saveAll() {
        if (savingAll?.isActive == true) return
        savingAll = viewModelScope.launch {
            val failed = songs().filter { it.found && !it.saved }.count { !keep(it.key) }
            if (failed > 0) say(UiText.Res(R.string.inbox_image_save_failed))
        }
    }

    private suspend fun keep(key: String): Boolean {
        val song = song(key) ?: return true
        val id = MediaId(song.provider ?: return true, song.mediaId ?: return true)
        val done = addSong(song.profileId ?: return true, id).isSuccess
        // Keeping a likely one says it's the one.
        if (done) images.updateSong(entryId, key) { it?.copy(saved = true, state = ImageSong.FOUND, fixed = true) }
        return done
    }

    /** 就是这首. */
    override fun confirm(key: String) {
        viewModelScope.launch { images.updateSong(entryId, key) { it?.copy(state = ImageSong.FOUND, fixed = true) } }
    }

    // ---- Words picked on the picture ----

    /**
     * For a name that is wrong its own words are taken already (its song's, when the picture doesn't spell it out). A
     * song of the picture that plays pauses: it is what is being swapped, or the ears are wanted for the next one.
     */
    override fun openWords(target: String?) {
        val lines = OcrText.decode(row?.linesJson)
        val tiles = WordTiles.words(row?.text.orEmpty()).filter { it.line in lines.indices }
        val song = target?.let(::song)
        val picked = song?.let { tilesIn(lines, tiles, nameSpans(lines, it.lines, it.candidateTitle, it.candidateArtist)) }.orEmpty()
        val query = if (picked.isNotEmpty()) join(tiles, picked) else song?.fixQuery.orEmpty()
        if (state.value.playing) togglePause()
        playlists?.commit()
        choices.clear()
        local.update { it.copy(words = ImageWordsUi(target = song?.key, given = picked.isNotEmpty(), tiles = tiles, picked = picked, query = query), playlists = null) }
        look(query, at = 0L)
    }

    private fun join(tiles: List<WordTile>, picked: Set<Int>): String = WordTiles.join(row?.text.orEmpty(), tiles, picked)

    override fun pickWords(indices: Set<Int>, on: Boolean) {
        val words = local.value.words ?: return
        val lines = words.tiles.filter { it.index in indices }.map { it.line }
        val elsewhere = words.given && words.tiles.none { it.index in words.picked && it.line in lines }
        val picked = if (on) (if (elsewhere) emptySet() else words.picked) + indices else words.picked - indices
        if (picked == words.picked) return
        val query = join(words.tiles, picked)
        local.update { it.copy(words = it.words?.copy(given = false, picked = picked, query = query)) }
        look(query)
    }

    /** Typed, pasted or cleared: the words on the picture are no longer what is looked for. */
    override fun setQuery(query: String) {
        if (local.value.words?.query == query) return
        local.update { it.copy(words = it.words?.copy(given = false, picked = emptySet(), query = query)) }
        look(query)
    }

    private val choices = HashMap<String, ImageSongChoice>()
    private var looking: Job? = null

    /** What [query] is, as soon as it stands still for a moment. */
    private fun look(query: String, at: Long = SEARCH_PAUSE_MS) {
        looking?.cancel()
        val blank = query.isBlank()
        local.update { it.copy(words = it.words?.copy(running = !blank, hits = if (blank) emptyList() else it.words.hits)) }
        if (blank) return
        looking = viewModelScope.launch {
            delay(at)
            val hits = search(query.trim())
            local.update { l ->
                val words = l.words?.takeIf { it.query == query } ?: return@update l
                l.copy(words = words.copy(running = false, hits = hits))
            }
        }
    }

    private suspend fun search(query: String): List<ImageHitUi> {
        val found = runCatching { images.choices(query) }.getOrElse {
            if (it is kotlinx.coroutines.CancellationException) throw it
            emptyList()
        }
        val active = activeProfileId.value
        val names = profilesNow.associate { it.id to it.displayName }
        // Swapped for itself it would still be wrong.
        val wrong = local.value.words?.target?.let(::song)?.takeIf { it.found }
        return found
            .filterNot { wrong != null && it.track.id.rawId == wrong.mediaId && it.track.id.provider == wrong.provider }
            .sortedBy { it.profileId != active }
            .take(HITS)
            .map { choice ->
                val key = "${choice.profileId}|${choice.track.id}"
                choices[key] = choice
                ImageHitUi(
                    key = key,
                    title = choice.track.title.orEmpty(),
                    artist = choice.track.artist,
                    coverUrl = coverOf(CoverRef.toStorageKey(choice.track.coverArt), choice.profileId, active, activeSource.value),
                    accountName = names[choice.profileId]?.takeIf { profilesNow.size > 1 },
                )
            }
    }

    /**
     * The right song: it takes the place of the name it was looked for, or of the one its words are part of; else it is
     * one more of the picture's songs.
     */
    override fun pickHit(hit: ImageHitUi) {
        val choice = choices[hit.key] ?: return
        val words = local.value.words ?: return
        val lines = OcrText.decode(row?.linesJson)
        looking?.cancel()
        viewModelScope.launch {
            val listed = songs()
            val same = listed.firstOrNull { it.mediaId == choice.track.id.rawId && it.provider == choice.track.id.provider }
            val key = words.target
                ?: same?.key
                ?: listed.firstOrNull { it.wears(words, lines) }?.key
                ?: ImageSong.handKey(choice.track.id)
            images.updateSong(entryId, key) { song -> choice.into(song ?: made(key, words, choice)) }
            local.update { it.copy(words = null, landed = key) }
        }
    }

    /** Whether [words] were picked out of this name. */
    private fun ImageSong.wears(words: ImageWordsUi, lines: List<OcrLine>): Boolean =
        words.picked.isNotEmpty() && tilesIn(lines, words.tiles, nameSpans(lines, this.lines, candidateTitle, candidateArtist)).any { it in words.picked }

    private fun made(key: String, words: ImageWordsUi, choice: ImageSongChoice): ImageSong = ImageSong(
        key = key,
        candidateTitle = words.query.trim().takeIf { words.picked.isNotEmpty() && it.isNotEmpty() } ?: choice.track.title.orEmpty(),
        state = ImageSong.FOUND,
        lines = words.tiles.filter { it.index in words.picked }.map { it.line }.distinct(),
    )

    private fun ImageSongChoice.into(song: ImageSong): ImageSong = song.copy(
        state = ImageSong.FOUND,
        profileId = profileId,
        provider = track.id.provider,
        mediaId = track.id.rawId,
        title = track.title,
        artist = track.artist,
        album = track.album,
        coverKey = CoverRef.toStorageKey(track.coverArt),
        durationSec = track.durationSec,
        saved = song.saved && song.mediaId == track.id.rawId,
        fixed = true,
        dismissed = false,
    )

    /** Back from Google Lens with [text] copied there: looked for at once, as words picked are. */
    fun onClipboard(text: String?) {
        val words = text?.trim()?.replace(Regex("\\s+"), " ")?.take(MAX_CLIP)?.takeIf(String::isNotEmpty) ?: return
        if (local.value.words == null) openWords(null)
        setQuery(words)
    }

    // ---- 全部添加到播放列表 ----

    private val playlists: NowPlayingPlaylistPickerController? = pickerBackend?.let { backend ->
        NowPlayingPlaylistPickerController(
            scope = viewModelScope,
            writeScope = playlistWriteScope ?: viewModelScope,
            currentSongId = MutableStateFlow(null),
            currentTrack = { null },
            backend = backend,
            onPlaylistMutated = onPlaylistMutated,
        )
    }

    /** What went where (with Undo), and any playlist that couldn't be written. */
    val playlistNotices: SharedFlow<PlaylistNotice> = playlists?.playlistNotices ?: MutableSharedFlow()

    private var listing: Job? = null

    /**
     * Every song found on the picture into a playlist of the account in use. A song found in another account is looked
     * for in this one; how many it hasn't is said over the playlists.
     */
    override fun openPlaylists() {
        val picker = playlists ?: return
        val profileId = activeProfileId.value
        if (!canAddAll(true, activeSource.value) || profileId == null) return
        listing?.cancel()
        local.update { it.copy(playlists = ImageListsUi(), words = null) }
        listing = viewModelScope.launch {
            val found = images.foundIn(entryId, profileId)
            if (found.ids.isEmpty()) {
                say(UiText.Res(R.string.inbox_image_add_all_none))
                showSongs()
                return@launch
            }
            picker.requestAddTracksToPlaylist(found.ids, note = leftOutNote(found.missing))
            picker.picker.collect { sheet ->
                if (sheet != null) local.update { l -> if (l.playlists == null) l else l.copy(playlists = listsOf(sheet)) }
            }
        }
    }

    override fun addToPlaylist(key: String) {
        val picker = playlists ?: return
        val list = local.value.playlists?.lists?.firstOrNull { it.key == key } ?: return
        if (writing) return
        // It holds the one song already: there is nothing to write.
        write(key) { if (!list.on) picker.toggle(key) }
    }

    override fun newPlaylist(name: String) {
        val picker = playlists ?: return
        val called = name.trim()
        if (called.isEmpty() || writing || local.value.playlists?.canCreate != true) return
        local.update { l -> l.copy(playlists = l.playlists?.let { it.copy(lists = listOf(ImageListUi(NEW_LIST, called, null)) + it.lists) }) }
        write(NEW_LIST) { picker.stageNewPlaylist(called) }
    }

    private var writing = false

    /** Written at once (its notice has Undo); the row says so for a beat, and the songs are back. */
    private fun write(key: String, stage: () -> Unit) {
        val picker = playlists ?: return
        writing = true
        listing?.cancel()
        stage()
        picker.commit()
        local.update { l ->
            l.copy(listed = true, playlists = l.playlists?.let { p -> p.copy(lists = p.lists.map { if (it.key == key) it.copy(on = true) else it }) })
        }
        viewModelScope.launch {
            delay(LISTED_ROW_MS)
            writing = false
            if (local.value.playlists != null) showSongs()
            delay(LISTED_KEY_MS)
            local.update { it.copy(listed = false) }
        }
    }

    override fun showSongs() {
        looking?.cancel()
        listing?.cancel()
        playlists?.commit()
        local.update { it.copy(words = null, playlists = null, landed = null) }
    }

    // ---- The picture ----

    /** 清除结果: the words read and the songs found go (the picture stays); read again only when asked. */
    override fun clearReading() {
        showSongs()
        viewModelScope.launch { images.clear(entryId) }
    }

    override fun reread() {
        showSongs()
        viewModelScope.launch { images.reread(entryId) }
    }

    override fun lookAgain() {
        viewModelScope.launch { images.recheck(entryId) }
    }

    private val _openAccount = MutableSharedFlow<Profile?>(extraBufferCapacity = 1)

    /** Reconnect didn't fix the account in use: its own page opens (as Home's Reconnect does). Null: there is none yet. */
    val openAccount: SharedFlow<Profile?> = _openAccount.asSharedFlow()

    override fun addAccount() {
        _openAccount.tryEmit(null)
    }

    override fun reconnect() {
        viewModelScope.launch {
            if (retryAccount()) {
                images.recheck(entryId)
            } else {
                val active = activeProfileId.value
                profilesNow.firstOrNull { it.id == active }?.let(_openAccount::tryEmit)
            }
        }
    }

    override fun archive() {
        if (archiveOnWall != null) {
            archiveOnWall()
            _leave.tryEmit(Unit)
            return
        }
        viewModelScope.launch {
            if (archiveEntry()) {
                say(UiText.Res(R.string.inbox_archived))
                _leave.tryEmit(Unit)
            }
        }
    }

    class Factory(private val container: AppContainer, private val entryId: String, private val overWall: Boolean = false) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = InboxImageViewModel(container, entryId, overWall) as T
    }

    internal companion object {
        const val COVER_PX = 256
        const val HITS = 3
        const val MAX_CLIP = 60
        const val NEW_LIST = "new"

        /** A word picked or typed, before it is looked for: the next one may be on its way. */
        const val SEARCH_PAUSE_MS = 250L

        /** The check in its row, then on the bar's key. */
        const val LISTED_ROW_MS = 620L
        const val LISTED_KEY_MS = 2_000L

        private fun stateOf(song: ImageSong): ImageSongState = when (song.state) {
            ImageSong.FOUND -> ImageSongState.Found
            ImageSong.REVIEW -> ImageSongState.Review
            ImageSong.UNLOOKED -> ImageSongState.Unlooked
            else -> ImageSongState.NotFound
        }

        /** What can be played, as the page lists it: the songs found for sure, then those to check. */
        fun queueOf(songs: List<ImageSong>): List<ImageSong> = songs.filter { it.mediaId != null && !it.dismissed }.sortedBy { it.state != ImageSong.FOUND }

        fun listsOf(sheet: PlaylistPickerUiState): ImageListsUi = ImageListsUi(
            loading = sheet.list == PlaylistPickerUiState.ListState.Loading,
            failed = sheet.list == PlaylistPickerUiState.ListState.Failed,
            lists = sheet.order.mapNotNull { key -> sheet.rows[key]?.let { ImageListUi(key, it.name, it.coverUrl, on = sheet.picks.isOn(key)) } },
            canCreate = sheet.canCreate,
            note = sheet.note,
        )

        /** Why the names couldn't be looked for: no account here, the one in use needs signing in again, or else. */
        fun lookupTrouble(noAccount: Boolean, needsReconnect: Boolean): ImageLookupTrouble = when {
            noAccount -> ImageLookupTrouble.NoAccount
            needsReconnect -> ImageLookupTrouble.Reconnect
            else -> ImageLookupTrouble.Unreachable
        }

        /**
         * Shown only where the account in use writes playlists — the rule every Add to playlist uses (DetailMenu, the
         * song sheet, the player bar): Apple Music here reads playlists but can't add to them.
         */
        fun canAddAll(hasPicker: Boolean, source: MusicSource?): Boolean =
            hasPicker && source != null && Capability.PLAYLISTS_WRITE in source.capabilities

        /** The line over the playlists when [missing] songs aren't in the account in use. */
        fun leftOutNote(missing: Int): UiText? =
            missing.takeIf { it > 0 }?.let { UiText.Plural(R.plurals.inbox_image_add_all_left_out, it, listOf(it)) }
    }
}
