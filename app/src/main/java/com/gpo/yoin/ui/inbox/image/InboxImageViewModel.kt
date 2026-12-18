package com.gpo.yoin.ui.inbox.image

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxRepository
import com.gpo.yoin.data.inbox.image.ImageSong
import com.gpo.yoin.data.inbox.image.ImageSongChoice
import com.gpo.yoin.data.inbox.image.InboxImages
import com.gpo.yoin.data.inbox.image.NamesBy
import com.gpo.yoin.data.local.InboxImageRow
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.playlist.PlaylistPickerBackend
import com.gpo.yoin.data.playlist.RepositoryPlaylistPickerBackend
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.shared.inbox.image.ImageNoise
import com.gpo.yoin.shared.inbox.image.OcrText
import com.gpo.yoin.shared.inbox.image.WordTiles
import com.gpo.yoin.ui.common.AppNotice
import com.gpo.yoin.ui.common.AppNotices
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.inbox.InboxImageReading
import com.gpo.yoin.ui.inbox.InboxPlayback
import com.gpo.yoin.ui.inbox.imageReadingOf
import com.gpo.yoin.ui.nowplaying.NowPlayingPlaylistPickerController
import com.gpo.yoin.ui.nowplaying.PlaylistNotice
import com.gpo.yoin.ui.nowplaying.PlaylistPickerActions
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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * An Inbox picture opened (YOI-97): the workbench. Its songs in three groups (found, to check, not found), each
 * with play, save, ✕ and 改; 选词搜索 over its words; Google Lens for what has none; a light search field. All
 * reading happened on the device ([InboxImages]); a search goes to the listener's own accounts only on their tap.
 */
class InboxImageViewModel internal constructor(
    private val entryId: String,
    repository: InboxRepository,
    private val images: InboxImages,
    profiles: Flow<List<Profile>>,
    private val activeProfileId: StateFlow<String?>,
    private val activeSource: StateFlow<MusicSource?>,
    private val addSong: suspend (profileId: String, id: MediaId) -> Result<Unit>,
    private val playSong: suspend (profileId: String, id: MediaId, title: String) -> Boolean,
    private val searchInYoin: (String) -> Unit,
    private val archiveEntry: suspend () -> Boolean,
    private val notices: AppNotices,
    /** The account in use needs signing in again (Home's Reconnect). */
    needsReconnect: StateFlow<Boolean> = MutableStateFlow(false),
    /** One more try at the account in use (Home's Reconnect); true when it works now. */
    private val retryAccount: suspend () -> Boolean = { false },
    /** The account in use's playlists (全部收进歌单 opens the app's Add to playlist sheet); null: none here. */
    pickerBackend: PlaylistPickerBackend? = null,
    /** Where the sheet's writes and Undo run: outlives this page (the app's scope). */
    playlistWriteScope: CoroutineScope? = null,
    onPlaylistMutated: () -> Unit = {},
) : ViewModel(), InboxImageActions {

    internal constructor(container: AppContainer, entryId: String) : this(
        entryId = entryId,
        repository = container.inboxCoordinator.repository,
        images = container.inboxImages,
        profiles = container.profileManager.profiles,
        activeProfileId = container.profileManager.activeProfileId,
        activeSource = container.profileManager.activeSource,
        addSong = container.inboxCoordinator::addSong,
        playSong = { profileId, id, title -> InboxPlayback.playMatch(container, profileId, InboxKind.Song, id, title) },
        searchInYoin = container.openInCoordinator::searchLibrary,
        archiveEntry = { container.inboxCoordinator.archive(entryId) != null },
        notices = container.appNotices,
        needsReconnect = container.profileManager.activeNeedsReconnect,
        retryAccount = container.profileManager::retryActiveSource,
        pickerBackend = RepositoryPlaylistPickerBackend(container.repository),
        playlistWriteScope = container.backgroundScope,
        onPlaylistMutated = container::notifyPlaylistMutation,
    )

    private data class Local(
        val highlight: String? = null,
        val search: ImageSearchUi = ImageSearchUi(),
        val bigBang: BigBangUi? = null,
        val fix: ImageFixUi? = null,
        val clipboardPrompt: String? = null,
        val savedHits: Set<String> = emptySet(),
        val addingAll: Boolean = false,
    )

    private val local = MutableStateFlow(Local())
    private var row: InboxImageRow? = null

    private val _leave = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** The page goes: archived here, or handed to Yoin's search. */
    val leave: SharedFlow<Unit> = _leave.asSharedFlow()

    val state: StateFlow<InboxImageScreenState> = combine(
        repository.observeImage(entryId),
        profiles,
        activeProfileId,
        combine(activeSource, needsReconnect, ::Pair),
        local,
    ) { image, accounts, active, (source, reconnect), l ->
        row = image
        if (image == null) return@combine InboxImageScreenState(loaded = true, gone = true)
        val names = accounts.associate { it.id to it.displayName }
        val many = accounts.size > 1
        val songs = ImageSong.decode(image.songsJson).filterNot { it.dismissed }.map { song ->
            ImageSongUi(
                key = song.key,
                state = when (song.state) {
                    ImageSong.FOUND -> ImageSongState.Found
                    ImageSong.REVIEW -> ImageSongState.Review
                    ImageSong.UNLOOKED -> ImageSongState.Unlooked
                    else -> ImageSongState.NotFound
                },
                candidate = song.query,
                title = song.title ?: song.candidateTitle,
                artist = if (song.state == ImageSong.NOT_FOUND) song.candidateArtist else song.artist,
                album = song.album,
                coverUrl = coverOf(song.coverKey, song.profileId, active, source),
                accountName = song.profileId?.takeIf { many }?.let(names::get),
                saved = song.saved,
                fixed = song.fixed,
                lines = song.lines,
            )
        }
        val reading = imageReadingOf(image)
        fun ImageSearchUi.marked() = copy(hits = hits.map { it.copy(saved = it.key in l.savedHits) })
        InboxImageScreenState(
            loaded = true,
            filePath = image.filePath,
            mimeType = image.mimeType,
            width = image.width,
            height = image.height,
            screenshot = image.screenshot,
            appName = image.appName,
            reading = reading,
            cleared = image.textState == InboxImageRow.TEXT_CLEARED,
            failed = image.textState == InboxImageRow.TEXT_FAILED,
            text = image.text,
            lines = OcrText.decode(image.linesJson),
            songs = songs,
            highlight = l.highlight,
            search = l.search.marked(),
            bigBang = l.bigBang,
            fix = l.fix?.let { it.copy(search = it.search.marked()) },
            clipboardPrompt = l.clipboardPrompt,
            namesBy = NamesBy.of(image.namesBy),
            lookupTrouble = if (reading == InboxImageReading.Unreached) lookupTrouble(accounts.isEmpty(), reconnect) else null,
            addingAll = l.addingAll,
            canAddAll = canAddAll(pickerBackend != null, source),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InboxImageScreenState())

    private fun coverOf(key: String?, profileId: String?, active: String?, source: MusicSource?): String? =
        when (val ref = key?.let(CoverRef::fromStorageKey)) {
            is CoverRef.Url -> ref.url
            null -> null
            else -> ref.takeIf { profileId == active }?.let { source?.resolveCoverUrl(it, COVER_PX) }
        }

    // ---- The songs ----

    private fun song(key: String): ImageSong? = ImageSong.decode(row?.songsJson).firstOrNull { it.key == key }

    private var highlightJob: Job? = null

    /** A song tapped: its words glow on the picture for a moment. */
    override fun highlight(key: String) {
        highlightJob?.cancel()
        local.update { it.copy(highlight = key) }
        highlightJob = viewModelScope.launch {
            delay(HIGHLIGHT_MS)
            local.update { if (it.highlight == key) it.copy(highlight = null) else it }
        }
    }

    override fun play(key: String) {
        val song = song(key) ?: return
        val profileId = song.profileId ?: return
        val provider = song.provider ?: return
        val id = song.mediaId ?: return
        viewModelScope.launch {
            if (!playSong(profileId, MediaId(provider, id), song.title ?: song.candidateTitle)) {
                notices.post(AppNotice(UiText.Res(R.string.inbox_original_play_failed)))
            }
        }
    }

    /** 收进资料库: the song into its account's library; the picture stays in the Inbox (it may hold more). */
    override fun save(key: String) {
        val song = song(key) ?: return
        val profileId = song.profileId ?: return
        val provider = song.provider ?: return
        val id = song.mediaId ?: return
        viewModelScope.launch {
            val done = addSong(profileId, MediaId(provider, id))
            if (done.isSuccess) {
                // Saving a likely one says it's the one.
                images.updateSong(entryId, key) { it?.copy(saved = true, state = ImageSong.FOUND) }
            } else {
                notices.post(AppNotice(UiText.Res(R.string.inbox_image_save_failed)))
            }
        }
    }

    /** 就是这首: a likely song confirmed; it goes on the wall. */
    override fun confirm(key: String) {
        viewModelScope.launch { images.updateSong(entryId, key) { it?.copy(state = ImageSong.FOUND, fixed = true) } }
    }

    /** ✕: the sticker torn off (kept, so it isn't looked for again), with Undo. */
    override fun tearOff(key: String) {
        viewModelScope.launch {
            images.updateSong(entryId, key) { it?.copy(dismissed = true) }
            notices.post(
                AppNotice(
                    message = UiText.Res(R.string.inbox_image_torn),
                    action = AppNotice.Action(UiText.Res(R.string.inbox_card_undo)) {
                        viewModelScope.launch { images.updateSong(entryId, key) { it?.copy(dismissed = false) } }
                    },
                ),
            )
        }
    }

    /** 在 Yoin 里搜 (换一首): the words read, in Yoin's own search; the page goes. */
    override fun searchElsewhere(query: String) {
        searchInYoin(query)
        _leave.tryEmit(Unit)
    }

    // ---- 全部收进歌单 (YOI-97) ----

    /** The app's Add to playlist sheet, as every song menu opens it, here for the picture's songs. */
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

    val playlistPicker: StateFlow<PlaylistPickerUiState?> = playlists?.picker ?: MutableStateFlow(null)

    /** Done's line (with Undo) and any playlist that couldn't be written. */
    val playlistNotices: SharedFlow<PlaylistNotice> = playlists?.playlistNotices ?: MutableSharedFlow()

    val playlistPickerActions: PlaylistPickerActions? = playlists?.let { c ->
        PlaylistPickerActions(
            onToggle = c::toggle,
            onToggleLiked = c::toggleLiked,
            onNewPlaylist = c::stageNewPlaylist,
            onUnstageNew = c::unstageNewPlaylist,
            onQuery = c::setQuery,
            onSort = c::setSort,
            onDismiss = c::commit,
        )
    }

    /**
     * 全部收进歌单: every song found on the picture, into a playlist of the account in use (picked, or made, in the
     * Add to playlist sheet). A song found in another account is looked for in this one; those it hasn't are left
     * out, and the sheet says how many.
     */
    override fun addAllToPlaylist() {
        val picker = playlists ?: return
        if (local.value.addingAll || !canAddAll(true, activeSource.value)) return
        val profileId = activeProfileId.value
        if (profileId == null) {
            notices.post(AppNotice(UiText.Res(R.string.inbox_image_add_all_none)))
            return
        }
        local.update { it.copy(addingAll = true) }
        viewModelScope.launch {
            try {
                val found = images.foundIn(entryId, profileId)
                if (found.ids.isEmpty()) {
                    notices.post(AppNotice(UiText.Res(R.string.inbox_image_add_all_none)))
                    return@launch
                }
                // What's left out is said in the sheet, under its title: a snackbar now would sit behind it.
                picker.requestAddTracksToPlaylist(found.ids, note = leftOutNote(found.missing))
            } finally {
                local.update { it.copy(addingAll = false) }
            }
        }
    }

    // ---- 改 ----

    override fun openFix(key: String) {
        val song = song(key) ?: return
        local.update { it.copy(fix = ImageFixUi(key, ImageSearchUi(query = song.query))) }
        runFix()
    }

    override fun fixQuery(query: String) = local.update { l -> l.copy(fix = l.fix?.copy(search = l.fix.search.copy(query = query))) }

    override fun runFix() {
        val fix = local.value.fix ?: return
        val query = fix.search.query.trim()
        if (query.isEmpty()) return
        local.update { l -> l.copy(fix = l.fix?.copy(search = l.fix.search.copy(running = true))) }
        viewModelScope.launch {
            val found = search(query, FIX_HITS)
            local.update { l ->
                val current = l.fix?.takeIf { it.key == fix.key } ?: return@update l
                l.copy(fix = current.copy(search = found.copy(query = current.search.query)))
            }
        }
    }

    override fun closeFix() = local.update { it.copy(fix = null) }

    /** The right song picked: the candidate becomes it, found by hand. */
    override fun pickFix(hit: ImageHitUi) {
        val key = local.value.fix?.key ?: return
        val choice = choices[hit.key] ?: return
        local.update { it.copy(fix = null) }
        viewModelScope.launch {
            images.updateSong(entryId, key) { song -> song?.let { choice.into(it) } }
        }
    }

    // ---- Search (the field, 选词搜索, 改) ----

    private val choices = HashMap<String, ImageSongChoice>()

    private suspend fun search(query: String, limit: Int): ImageSearchUi {
        val found = runCatching { images.choices(query) }.getOrDefault(emptyList())
        if (found.isEmpty() && noAccounts()) return ImageSearchUi(query = query, searched = true, noAccount = true)
        val active = activeProfileId.value
        val source = activeSource.value
        val names = profilesNow.associate { it.id to it.displayName }
        val many = profilesNow.size > 1
        val hits = found
            .sortedBy { it.profileId != active }
            .take(limit)
            .map { choice ->
                val key = "${choice.profileId}|${choice.track.id}"
                choices[key] = choice
                ImageHitUi(
                    key = key,
                    profileId = choice.profileId,
                    title = choice.track.title.orEmpty(),
                    artist = choice.track.artist,
                    album = choice.track.album,
                    coverUrl = coverOf(CoverRef.toStorageKey(choice.track.coverArt), choice.profileId, active, source),
                    accountName = names[choice.profileId]?.takeIf { many },
                    tags = tagsOf(choice.versionTags),
                )
            }
        return ImageSearchUi(query = query, searched = true, hits = hits)
    }

    private var profilesNow: List<Profile> = emptyList()

    init {
        viewModelScope.launch { profiles.collect { profilesNow = it } }
        // A read that failed or waited for the text reader is tried again as the page opens.
        viewModelScope.launch { images.opened(entryId) }
    }

    private fun noAccounts(): Boolean = profilesNow.isEmpty()

    override fun setQuery(query: String) = local.update { it.copy(search = it.search.copy(query = query)) }

    private var searchJob: Job? = null

    /** Searches [query] (the field's words when null) in the listener's accounts: the top few, in place. */
    override fun search(query: String?) {
        val words = (query ?: local.value.search.query).trim()
        if (words.isEmpty()) return
        searchJob?.cancel()
        local.update { it.copy(search = it.search.copy(query = words, running = true), clipboardPrompt = null) }
        searchJob = viewModelScope.launch {
            val found = search(words, MAX_HITS)
            local.update { it.copy(search = found) }
        }
    }

    override fun playHit(hit: ImageHitUi) {
        val choice = choices[hit.key] ?: return
        viewModelScope.launch {
            if (!playSong(choice.profileId, choice.track.id, choice.track.title.orEmpty())) {
                notices.post(AppNotice(UiText.Res(R.string.inbox_original_play_failed)))
            }
        }
    }

    /** A song found by hand, saved: into the library, and onto the picture as found (it shows on the wall). */
    override fun saveHit(hit: ImageHitUi) {
        val choice = choices[hit.key] ?: return
        val query = local.value.bigBang?.query?.takeIf(String::isNotBlank) ?: local.value.search.query
        viewModelScope.launch {
            val done = addSong(choice.profileId, choice.track.id)
            if (done.isFailure) {
                notices.post(AppNotice(UiText.Res(R.string.inbox_image_save_failed)))
                return@launch
            }
            local.update { it.copy(savedHits = it.savedHits + hit.key) }
            val key = "hand|" + ImageNoise.fold(choice.track.title.orEmpty())
            images.updateSong(entryId, key) { existing ->
                choice.into(existing ?: ImageSong(key = key, candidateTitle = query, state = ImageSong.FOUND)).copy(saved = true)
            }
        }
    }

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
        fixed = true,
        dismissed = false,
    )

    // ---- 选词搜索 (大爆炸) ----

    override fun openBigBang() {
        val text = row?.text.orEmpty()
        local.update { it.copy(bigBang = BigBangUi(characters = false, tiles = WordTiles.words(text), picked = emptySet(), query = "")) }
    }

    override fun closeBigBang() = local.update { it.copy(bigBang = null) }

    /** 逐字: every character its own tile (kana split too finely, a name run together), or words again. */
    override fun setCharacters(characters: Boolean) {
        val text = row?.text.orEmpty()
        local.update { l ->
            l.copy(bigBang = l.bigBang?.copy(characters = characters, tiles = WordTiles.words(text, characters), picked = emptySet(), query = ""))
        }
    }

    override fun toggleTile(index: Int) = pick { picked -> if (index in picked) picked - index else picked + index }

    /** A slide across tiles [from]..[to]: all picked ([adding]) or all let go. */
    override fun pickRange(from: Int, to: Int, adding: Boolean) =
        pick { picked -> if (adding) picked + WordTiles.range(from, to) else picked - WordTiles.range(from, to).toSet() }

    override fun pickAll() = pick { picked ->
        val all = local.value.bigBang?.tiles?.map { it.index }?.toSet().orEmpty()
        if (picked.containsAll(all)) emptySet() else all
    }

    private fun pick(change: (Set<Int>) -> Set<Int>) {
        val text = row?.text.orEmpty()
        local.update { l ->
            val bang = l.bigBang ?: return@update l
            val picked = change(bang.picked)
            l.copy(bigBang = bang.copy(picked = picked, query = WordTiles.join(text, bang.tiles, picked)))
        }
    }

    override fun setBigBangQuery(query: String) = local.update { l -> l.copy(bigBang = l.bigBang?.copy(query = query)) }

    override fun searchBigBang() {
        val query = local.value.bigBang?.query?.trim().orEmpty()
        if (query.isNotEmpty()) search(query)
    }

    // ---- Google Lens, and back ----

    /** Back from Lens with [text] on the clipboard: offered as a search, once. */
    fun onClipboard(text: String?) {
        val words = text?.trim()?.replace(Regex("\\s+"), " ")?.take(MAX_CLIP)?.takeIf(String::isNotEmpty) ?: return
        local.update { it.copy(clipboardPrompt = words) }
    }

    override fun dismissClipboard() = local.update { it.copy(clipboardPrompt = null) }

    // ---- The picture ----

    /** 清除识别结果: the words read and the songs found go (the picture stays); read again only when asked. */
    override fun clearReading() {
        viewModelScope.launch { images.clear(entryId) }
        local.update { it.copy(bigBang = null, fix = null, highlight = null) }
    }

    override fun reread() {
        viewModelScope.launch { images.reread(entryId) }
    }

    override fun lookAgain() {
        viewModelScope.launch { images.recheck(entryId) }
    }

    private val _openAccount = MutableSharedFlow<Profile>(extraBufferCapacity = 1)

    /** Reconnect didn't fix the account in use: its own page opens (as Home's Reconnect does). */
    val openAccount: SharedFlow<Profile> = _openAccount.asSharedFlow()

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
        viewModelScope.launch {
            if (archiveEntry()) {
                notices.post(AppNotice(UiText.Res(R.string.inbox_archived)))
                _leave.tryEmit(Unit)
            }
        }
    }

    class Factory(private val container: AppContainer, private val entryId: String) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = InboxImageViewModel(container, entryId) as T
    }

    internal companion object {
        const val COVER_PX = 256
        const val HIGHLIGHT_MS = 1_800L
        const val MAX_HITS = 3
        const val FIX_HITS = 8
        const val MAX_CLIP = 60

        /**
         * 全部收进歌单 shows only where the account in use writes playlists — the rule every Add to playlist uses
         * (DetailMenu, the song sheet, the player bar): Apple Music here reads playlists but can't add to them.
         */
        /** Why the names couldn't be looked for: no account here, the one in use needs signing in again, or else. */
        fun lookupTrouble(noAccount: Boolean, needsReconnect: Boolean): ImageLookupTrouble = when {
            noAccount -> ImageLookupTrouble.NoAccount
            needsReconnect -> ImageLookupTrouble.Reconnect
            else -> ImageLookupTrouble.Unreachable
        }

        fun canAddAll(hasPicker: Boolean, source: MusicSource?): Boolean =
            hasPicker && source != null && Capability.PLAYLISTS_WRITE in source.capabilities

        /** The sheet's line under its title when [missing] songs aren't in the account in use. */
        fun leftOutNote(missing: Int): UiText? =
            missing.takeIf { it > 0 }?.let { UiText.Plural(R.plurals.inbox_image_add_all_left_out, it, listOf(it)) }

        // Version words as catalogues spell them, matched, never shown.
        fun tagsOf(tags: Set<String>): List<ImageVersionTag> = buildList {
            if (tags.any { "live" in it || "现场" in it || "ライブ" in it }) add(ImageVersionTag.Live) // i18n-allow
            if (tags.any { "cover" in it || "翻唱" in it || "カバー" in it }) add(ImageVersionTag.Cover) // i18n-allow
            if (tags.any { "remix" in it || "mix" in it }) add(ImageVersionTag.Remix)
        }
    }
}
