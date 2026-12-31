package com.gpo.yoin.ui.inbox.image

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.InboxRepository
import com.gpo.yoin.data.inbox.image.CopiedLink
import com.gpo.yoin.data.inbox.image.CopiedText
import com.gpo.yoin.data.inbox.image.ImageSong
import com.gpo.yoin.data.inbox.image.ImageSpan
import com.gpo.yoin.data.inbox.image.InboxImages
import com.gpo.yoin.data.inbox.image.InboxPictures
import com.gpo.yoin.data.inbox.image.ItemSong
import com.gpo.yoin.data.inbox.image.NamesBy
import com.gpo.yoin.data.inbox.image.answers
import com.gpo.yoin.data.inbox.image.changed
import com.gpo.yoin.data.inbox.image.corrected
import com.gpo.yoin.data.inbox.image.id
import com.gpo.yoin.data.inbox.image.inAccount
import com.gpo.yoin.data.local.InboxCopiedRow
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.openin.OpenInRouting
import com.gpo.yoin.data.playlist.PlaylistPickerBackend
import com.gpo.yoin.data.playlist.RepositoryPlaylistPickerBackend
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.shared.inbox.image.OcrLine
import com.gpo.yoin.shared.inbox.image.OcrText
import com.gpo.yoin.shared.inbox.image.WordTile
import com.gpo.yoin.shared.inbox.image.WordTiles
import com.gpo.yoin.shared.openin.YoinCopiedKind
import com.gpo.yoin.shared.openin.YoinCopiedText
import com.gpo.yoin.shared.openin.YoinCopiedTextReader
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.ui.common.AppNotice
import com.gpo.yoin.ui.common.AppNotices
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.component.formatTrackDuration
import com.gpo.yoin.ui.inbox.InboxAccountCovers
import com.gpo.yoin.ui.inbox.InboxAccountFace
import com.gpo.yoin.ui.inbox.InboxImageReading
import com.gpo.yoin.ui.inbox.InboxNowPlaying
import com.gpo.yoin.ui.inbox.InboxPlayback
import com.gpo.yoin.ui.inbox.InboxTextListDraft
import com.gpo.yoin.ui.inbox.imageReadingOf
import com.gpo.yoin.ui.inbox.inboxAccountFaces
import com.gpo.yoin.ui.inbox.playlistAccountTab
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Everything the opened picture's page can ask for; each does nothing by default. */
internal interface InboxImageActions {
    /** The song's row: play the picture's songs from it, or pause and go on when it is what plays. */
    fun play(key: String) = Unit

    /** 聆听: all the songs found, from the first; or pause and go on. */
    fun playAll() = Unit

    /** The accounts are shown: each is asked for the songs it wasn't yet. */
    fun openSources() = Unit

    /** The songs as [profileId]'s account has them. */
    fun chooseSource(profileId: String) = Unit
    fun save(key: String) = Unit
    fun saveAll() = Unit
    fun confirm(key: String) = Unit

    /** The picture [index] is the one in view. */
    fun turnTo(index: Int) = Unit

    /** 移除这张图片: the one in view, its songs with it, with Undo. The only one: the entry is archived. */
    fun takeOut() = Unit

    /** 从图片中移除, with Undo. */
    fun remove(key: String) = Unit

    /** 分词; or, for the song [target], its own words and what they turn up. */
    fun openWords(target: String? = null) = Unit

    /** The words [indices] taken, or let go. */
    fun pickWords(indices: Set<Int>, on: Boolean) = Unit
    fun setQuery(query: String) = Unit

    /** 逐字选: a tile for each character, or the words again. */
    fun byLetter(on: Boolean) = Unit

    /** ↓: the words chosen are a song of the list; the next ones can be chosen. */
    fun drop() = Unit

    /** 完成: the words still chosen are the last song. */
    fun done() = Unit

    /** The text [id] line by line, to be split another way. */
    fun openText(id: String) = Unit
    fun changeText(text: CopiedText) = Unit

    /** The list follows the text as it is now; with no song taken from it, it goes. */
    fun saveText() = Unit
    fun closeText() = Unit

    /** A text with its songs, or a link, taken off the page, with Undo. */
    fun removeCopied(id: String) = Unit

    /** The album a link leads to, into its account's library. */
    fun saveAlbum(id: String) = Unit

    /** This is the song. */
    fun pickHit(hit: ImageHitUi) = Unit

    /** Is this the song? Heard first, or paused. */
    fun hear(hit: ImageHitUi) = Unit

    /** The account's playlists in the songs' place, for all of them or for [key] alone. */
    fun openPlaylists(key: String? = null) = Unit
    fun addToPlaylist(key: String) = Unit
    fun newPlaylist(name: String) = Unit

    /** Back to the songs. */
    fun showSongs() = Unit
    fun clearReading() = Unit
    fun reread() = Unit

    /** The pictures that weren't read (any more) are. */
    fun readUnread() = Unit
    fun lookAgain() = Unit
    fun reconnect() = Unit
    fun addAccount() = Unit
    fun archive() = Unit
}

/**
 * An Inbox picture opened (YOI-97; YOI-226): the songs on it, as one account has them, to listen to as one list, to keep
 * and to put into a playlist; words chosen right on the picture for more songs, each looked for as soon as it is on the
 * list; and any of them put right here. The reading itself is [InboxImages]'.
 */
internal class InboxImageViewModel(
    private val entryId: String,
    private val repository: InboxRepository,
    private val images: InboxImages,
    profiles: Flow<List<Profile>>,
    private val activeProfileId: StateFlow<String?>,
    private val activeSource: StateFlow<MusicSource?>,
    private val addSong: suspend (profileId: String, id: MediaId) -> Result<Unit>,
    private val addAlbum: suspend (profileId: String, id: MediaId) -> Result<Unit> = { _, _ -> Result.success(Unit) },
    private val player: ImagePlayer,
    /** Puts an account in use, as playing from it does; false: it didn't come up. */
    private val useAccount: suspend (profileId: String) -> Boolean = { false },
    /** Archives the entry; what brings it back, null when it wasn't listed. */
    private val archiveEntry: suspend () -> (suspend () -> Unit)?,
    private val notices: AppNotices,
    /** The account in use needs signing in again (Home's Reconnect). */
    needsReconnect: StateFlow<Boolean> = MutableStateFlow(false),
    /** One more try at the account in use (Home's Reconnect); true when it works now. */
    private val retryAccount: suspend () -> Boolean = { false },
    /** The account in use's playlists; null: none here. */
    pickerBackend: PlaylistPickerBackend? = null,
    /** Where writes, their Undo and the look-ups run: outlives this page (the app's scope). */
    appScope: CoroutineScope? = null,
    onPlaylistMutated: () -> Unit = {},
    /** 归档 left to the wall this page grew out of; null where there is none under it. */
    private val archiveOnWall: (() -> Unit)? = null,
    faces: Flow<Map<String, InboxAccountFace>> = flowOf(emptyMap()),
    /** The addresses of another account's covers. */
    askCovers: suspend (profileId: String, covers: Map<String, CoverRef>) -> Map<String, String>? = { _, _ -> null },
    private val online: () -> Boolean = { true },
) : ViewModel(), InboxImageActions {

    constructor(container: AppContainer, entryId: String, overWall: Boolean = false) : this(
        entryId = entryId,
        repository = container.inboxCoordinator.repository,
        images = container.inboxImages,
        profiles = container.profileManager.profiles,
        activeProfileId = container.profileManager.activeProfileId,
        activeSource = container.profileManager.activeSource,
        addSong = container.inboxCoordinator::addSong,
        addAlbum = container.inboxCoordinator::addAlbum,
        player = AppImagePlayer(container, entryId),
        useAccount = { InboxPlayback.use(container, it) != null },
        archiveEntry = { container.inboxCoordinator.archive(entryId)?.let { gone -> { container.inboxCoordinator.undoArchive(gone) } } },
        notices = container.appNotices,
        needsReconnect = container.profileManager.activeNeedsReconnect,
        retryAccount = container.profileManager::retryActiveSource,
        pickerBackend = RepositoryPlaylistPickerBackend(container.repository),
        appScope = container.backgroundScope,
        onPlaylistMutated = container::notifyPlaylistMutation,
        archiveOnWall = if (overWall) ({ container.inboxCoordinator.archivedOnPage.value = entryId }) else null,
        faces = inboxAccountFaces(container),
        askCovers = { profileId, wanted ->
            container.profileManager.withSourceFor(profileId) { source ->
                wanted.mapValues { (_, ref) -> source.resolveCoverUrl(ref, COVER_PX).orEmpty() }
            }
        },
        online = { container.appContext.hasNetwork() },
    )

    private val scope = appScope ?: viewModelScope

    private data class Local(
        /** The account chosen here; null: [pinned]. */
        val source: String? = null,
        val words: ImageWordsUi? = null,
        /** The words picked for [words], by picture, in the order they were first picked from: the state has them with its tiles. */
        val picks: Map<String, Set<Int>> = emptyMap(),
        val added: Set<String> = emptySet(),
        /** The picture in view; null: the first. */
        val at: String? = null,
        val playlists: ImageListsUi? = null,
        val listed: Boolean = false,
        val split: InboxTextListDraft? = null,
        val landed: String? = null,
        val dropped: ImageBeat? = null,
        val nudged: ImageBeat? = null,
    )

    private val local = MutableStateFlow(Local())
    private var pictures = InboxPictures(emptyList())

    private val _leave = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** The page goes: archived here. */
    val leave: SharedFlow<Unit> = _leave.asSharedFlow()

    /** Archived here, and not brought back since. */
    var archived = false
        private set

    private val covers = InboxAccountCovers(viewModelScope, askCovers)

    private data class Accounts(
        val all: List<Profile>,
        val active: String?,
        val source: MusicSource?,
        val reconnect: Boolean,
        val faces: Map<String, InboxAccountFace>,
    )

    private data class Asked(val now: Set<InboxImages.LookUp>, val unanswered: Set<InboxImages.LookUp>, val covers: Map<String, String>)

    /** The account the songs were first looked at in: it stays, whatever else is found since. */
    private var pinned: String? = null

    private class Own(val pictures: InboxPictures, val copied: List<InboxCopiedRow>)

    val state: StateFlow<InboxImageScreenState> = combine(
        combine(repository.observePictures(entryId), repository.observeCopied(entryId), ::Own),
        combine(profiles, activeProfileId, activeSource, needsReconnect, faces.onStart { emit(emptyMap()) }, ::Accounts),
        combine(images.looking, images.unanswered, covers.known, ::Asked),
        player.now,
        local,
    ) { own, accounts, asked, now, l ->
        pictures = own.pictures
        if (own.pictures.shown.isEmpty()) {
            InboxImageScreenState(loaded = true, gone = true)
        } else {
            shown(own.pictures, accounts, asked, now, l).let { it.copy(copied = copied(own.copied, accounts, it.source)) }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InboxImageScreenState())

    private fun shown(own: InboxPictures, accounts: Accounts, asked: Asked, now: InboxNowPlaying?, l: Local): InboxImageScreenState {
        val rows = own.songs
        val kept = rows.map { it.song }
        val each = own.shown.map(::imageReadingOf)
        val reading = imageReadingOf(each, kept.isNotEmpty())
        val unreached = own.shown.filterIndexed { i, _ -> each[i] == InboxImageReading.Unreached }.mapTo(HashSet()) { it.id }
        val at = placeOf(own, l.at)
        val source = sourceOf(l.source, accounts, kept, asked.unanswered)
        val here = kept.map { song -> source?.let(song::inAccount) ?: song }
        fun ask(key: String, profileId: String) = InboxImages.LookUp(entryId, key, profileId)
        val songs = here.mapIndexed { i, song ->
            val unasked = source == null || !song.byHand && rows[i].copies.any { it.picture in unreached } || ask(song.key, source) in asked.unanswered
            val state = when {
                source != null && ask(song.key, source) in asked.now -> ImageSongState.Looking
                song.state == ImageSong.UNLOOKED -> if (unasked) ImageSongState.Unlooked else ImageSongState.Looking
                else -> stateOf(song)
            }
            songUi(rows[i], song, state, source, accounts, asked.covers)
        }
        // What plays is the account in use's: another one of the same service may have a song of its own under that id.
        val playing = now?.takeIf { it.entryId == null && source == accounts.active }?.let { n -> here.firstOrNull { it.found && it.provider == n.provider && it.mediaId == n.rawId } }
        val lost = unreached.isNotEmpty() || songs.any { it.state == ImageSongState.Unlooked }
        return InboxImageScreenState(
            loaded = true,
            pictures = own.shown.mapIndexed { i, image ->
                ImagePictureUi(
                    id = image.id,
                    filePath = image.filePath,
                    width = image.width,
                    height = image.height,
                    mimeType = image.mimeType,
                    screenshot = image.screenshot,
                    appName = image.appName,
                    reading = each[i],
                    text = image.text,
                    lines = linesOf(image.id, image.linesJson),
                    namesBy = NamesBy.of(image.namesBy),
                )
            },
            at = at,
            reading = reading,
            songs = songs,
            sources = accounts.all.sortedByDescending { it.id == accounts.active }.map { profile ->
                ImageSourceUi(
                    account = playlistAccountTab(profile, accounts.active, accounts.faces[profile.id]),
                    songs = kept.count { it.answers[profile.id]?.found == true },
                    asking = asked.now.any { it.entryId == entryId && it.profileId == profile.id },
                )
            },
            source = source,
            nowKey = playing?.key,
            playing = playing != null && now.isPlaying,
            fromHere = player.hasList(),
            words = l.words?.let { words ->
                val near = own.shown.filterIndexed { i, _ -> i in at - 1..at + 1 }.associate { it.id to ImagePicks(tiles(it.id, words.letters), l.picks[it.id].orEmpty()) }
                val here = near.getValue(own.shown[at].id)
                words.copy(
                    tiles = here.tiles,
                    picked = here.picked,
                    beside = near - own.shown[at].id,
                    hits = words.hits.map { it.copy(heard = now?.isPlaying == true && heard(it, now)) },
                )
            },
            playlists = l.playlists,
            listed = l.listed,
            split = l.split,
            landed = l.landed,
            dropped = l.dropped,
            nudged = l.nudged,
            added = l.added.filterTo(HashSet()) { key -> kept.any { it.key == key } },
            lookupTrouble = if (lost) {
                lookupTrouble(accounts.all.isEmpty(), accounts.reconnect && (source == null || source == accounts.active), offline = !online())
            } else {
                null
            },
            canAddAll = accounts.all.firstOrNull { it.id == source }?.let { profile ->
                if (profile.id == accounts.active) canAddAll(playlists != null, accounts.source) else playlists != null && canAddAll(profile.provider)
            } == true,
        )
    }

    private fun songUi(row: ItemSong, song: ImageSong, state: ImageSongState, source: String?, accounts: Accounts, known: Map<String, String>) = ImageSongUi(
        key = song.key,
        state = state,
        readTitle = song.candidateTitle,
        readArtist = song.candidateArtist,
        title = song.title ?: song.calledTitle,
        artist = if (song.mediaId != null) song.artist else song.calledArtist,
        coverUrl = source?.let { coverOf(song.coverKey, it, accounts.active, accounts.source, known) } ?: song.link?.coverUrl,
        saved = song.saved,
        places = row.copies.filter { it.shown }.map { it.picture }.distinct().associateWith(row::placesOn),
        words = song.query,
    )

    // ---- What came back from another app, beside the songs ----

    /** Each row read once: a text may be long. */
    private val decoded = HashMap<String, Pair<String, Any?>>()

    private fun copied(rows: List<InboxCopiedRow>, accounts: Accounts, source: String?): List<ImageCopiedUi> =
        rows.sortedWith(compareByDescending<InboxCopiedRow> { it.at }.thenBy { it.position }).mapNotNull { row ->
            val content = decoded[row.id]?.takeIf { it.first == row.contentJson }?.second
                ?: (if (row.kind == InboxCopiedRow.TEXT) CopiedText.decode(row) else CopiedLink.decode(row)).also { decoded[row.id] = row.contentJson to it }
            when (content) {
                is CopiedText -> ImageCopiedUi(row.id, ImageCopiedKind.Text, songs = content.picked)
                is CopiedLink -> linkUi(row.id, content, accounts.all, source)
                else -> null
            }
        }

    private fun linkUi(id: String, link: CopiedLink, all: List<Profile>, source: String?): ImageCopiedUi {
        val kind = when (link.music?.kind) {
            YoinMusicLinkKind.Album -> ImageCopiedKind.Album
            YoinMusicLinkKind.Artist -> ImageCopiedKind.Artist
            YoinMusicLinkKind.Playlist -> ImageCopiedKind.Playlist
            else -> ImageCopiedKind.Other
        }
        val own = link.music?.takeIf { kind == ImageCopiedKind.Album && !it.needsRedirectResolution }?.let { OpenInRouting.providerOf(it.service) }
        val accounts = all.filter { own != null && it.provider == own }
        return ImageCopiedUi(
            id = id,
            kind = kind,
            name = link.title ?: link.host,
            artist = link.artist,
            coverUrl = link.coverUrl,
            url = link.url,
            saveIn = (accounts.firstOrNull { it.id == source } ?: accounts.firstOrNull())?.id,
        )
    }

    override fun removeCopied(id: String) {
        val text = state.value.copied.firstOrNull { it.id == id }?.kind == ImageCopiedKind.Text
        scope.launch {
            val back: suspend () -> Unit = if (text) {
                val again = images.copied.removeText(id) ?: return@launch
                { lookUp(again()) }
            } else {
                images.copied.removeLink(id) ?: return@launch
            }
            notices.post(AppNotice(UiText.Res(R.string.inbox_image_removed), undo(back)))
        }
    }

    override fun saveAlbum(id: String) {
        val album = state.value.copied.firstOrNull { it.id == id } ?: return
        val profileId = album.saveIn ?: return
        val link = album.url?.let(YoinMusicLinkParser::parse) ?: return
        val provider = OpenInRouting.providerOf(link.service) ?: return
        scope.launch {
            val saved = addAlbum(profileId, MediaId(provider, link.id)).isSuccess
            say(UiText.Res(if (saved) R.string.inbox_image_saved else R.string.inbox_image_save_failed))
        }
    }

    override fun openText(id: String) {
        scope.launch {
            val text = repository.copied(id)?.let(CopiedText::decode) ?: return@launch
            local.update { it.copy(split = InboxTextListDraft(name = null, text = text, id = id)) }
        }
    }

    override fun changeText(text: CopiedText) = local.update { it.copy(split = it.split?.copy(text = text)) }

    override fun closeText() = local.update { it.copy(split = null) }

    override fun saveText() {
        val draft = local.value.split ?: return
        val id = draft.id ?: return
        closeText()
        if (draft.picked == 0) {
            removeCopied(id)
        } else {
            scope.launch { lookUp(images.copied.split(id, draft.text)) }
        }
    }

    private suspend fun lookUp(keys: List<String>) {
        val profileId = sourceId ?: return
        images.lookUp(keys.map { InboxImages.LookUp(entryId, it, profileId) }, justAdded = true)
    }

    private fun undo(does: suspend () -> Unit) = AppNotice.Action(UiText.Res(R.string.np_msg_playlist_undo)) { scope.launch { does() } }

    // ---- The pictures, side by side ----

    /** Where the picture in view was last: another comes into its place when it goes. */
    private var lastPlace = 0

    private fun placeOf(own: InboxPictures, id: String?): Int {
        val at = if (id == null) 0 else own.shown.indexOfFirst { it.id == id }.takeIf { it >= 0 } ?: lastPlace.coerceIn(own.shown.indices)
        return at.also { lastPlace = it }
    }

    /** The id of the picture in view. */
    private val here: String? get() = pictures.shown.getOrNull(placeOf(pictures, local.value.at))?.id

    /** Read once: they change only when a picture is read again. */
    private val read = HashMap<String, Pair<String?, List<OcrLine>>>()

    private fun linesOf(id: String, json: String?): List<OcrLine> {
        read[id]?.takeIf { it.first == json }?.let { return it.second }
        return OcrText.decode(json).also { read[id] = json to it }
    }

    override fun turnTo(index: Int) {
        val id = pictures.shown.getOrNull(index)?.id ?: return
        local.update { it.copy(at = id) }
    }

    /** The picture in view, or the first one that names the song [key] when that one doesn't. */
    private fun turnTo(key: String) {
        val on = pictures.songs.firstOrNull { it.key == key }?.copies?.filter { it.shown }?.map { it.picture } ?: return
        val first = pictures.shown.firstOrNull { it.id in on }?.id ?: return
        if (here !in on) local.update { it.copy(at = first) }
    }

    /** 添加图片: [picked] after the ones that are there; the first new one comes in view. */
    fun addPictures(picked: List<InboxImages.SharedImage>) {
        if (picked.isEmpty()) return
        scope.launch {
            val kept = images.importTogether(picked.take(InboxImages.MAX_PER_SHARE), InboxOrigin.Picked, appName = null, into = entryId)
                .filterIsInstance<InboxImages.Imported.Kept>()
            val shows = kept.firstOrNull { it.isNew } ?: kept.firstOrNull()
            if (shows == null) say(UiText.Res(R.string.inbox_drop_kept_failed)) else local.update { it.copy(at = shows.picture) }
        }
    }

    override fun takeOut() {
        val id = here ?: return
        if (pictures.shown.size < 2) {
            archive()
            return
        }
        scope.launch {
            if (!images.takePictureOut(id)) return@launch
            val back = AppNotice.Action(UiText.Res(R.string.np_msg_playlist_undo)) {
                scope.launch {
                    if (images.putPictureBack(id)) local.update { it.copy(at = id) } else say(UiText.Res(R.string.inbox_image_gone))
                }
            }
            notices.post(AppNotice(UiText.Res(R.string.inbox_image_taken_out), back))
        }
    }

    /** The account chosen; else the one in use, unless it has none of the songs and another has. Not asked yet isn't none. */
    private fun sourceOf(chosen: String?, accounts: Accounts, kept: List<ImageSong>, unanswered: Set<InboxImages.LookUp>): String? {
        val ids = accounts.all.map { it.id }
        (chosen ?: pinned)?.takeIf { it in ids }?.let { return it }
        val has = ids.associateWith { id -> kept.count { it.answers[id]?.found == true } }
        val active = accounts.active?.takeIf { it in ids }
        val untold = active != null && has.getValue(active) == 0 &&
            kept.any { it.answers[active] == null && InboxImages.LookUp(entryId, it.key, active) !in unanswered }
        if (untold) return active
        val best = active?.takeIf { has.getValue(it) > 0 } ?: has.filterValues { it > 0 }.maxByOrNull { it.value }?.key
        if (best != null) pinned = best
        return best ?: active ?: ids.firstOrNull()
    }

    private fun coverOf(key: String?, profileId: String, active: String?, source: MusicSource?, known: Map<String, String>): String? = when {
        key == null -> null
        profileId == active && source != null -> CoverRef.fromStorageKey(key)?.let { (it as? CoverRef.Url)?.url ?: source.resolveCoverUrl(it, COVER_PX) }
        else -> covers.of(profileId, listOf(key), known)[key]
    }

    private var profilesNow: List<Profile> = emptyList()

    /** The account the page looks at now. */
    private val sourceId: String? get() = state.value.source

    /** The songs as [profileId]'s account has them, as they are kept now. */
    private suspend fun songsIn(profileId: String): List<ImageSong> =
        repository.pictures(entryId).songs.map { it.song.inAccount(profileId) }

    private fun songOf(key: String?): ImageSong? = pictures.songs.firstOrNull { it.key == key }?.song

    /** The song [key] as the account looked at has it, for its menu. */
    fun trackOf(key: String): Track? = sourceId?.let { id ->
        songOf(key)?.inAccount(id)?.takeIf { it.found }?.toTrack()
    }

    private fun say(text: UiText) = notices.post(AppNotice(text))

    private var beats = 0

    private fun nudge(key: String) = local.update { it.copy(nudged = ImageBeat(key, ++beats)) }

    // ---- Listening ----

    override fun play(key: String) {
        turnTo(key)
        when (state.value.songs.firstOrNull { it.key == key }?.state) {
            ImageSongState.Found -> if (state.value.nowKey == key) player.togglePause() else startList(key)
            ImageSongState.Unlooked -> sourceId?.let { id -> scope.launch { images.lookUp(entryId, key, id) } }
            else -> Unit
        }
    }

    override fun playAll() {
        val now = state.value
        if (now.fromHere && now.nowKey != null) player.togglePause() else startList(null)
    }

    private fun startList(key: String?) {
        viewModelScope.launch {
            if (!list(key)) say(UiText.Res(R.string.inbox_original_play_failed))
        }
    }

    /** What the page shows as found, as one list, from [key] on (null: from the first). */
    private suspend fun list(key: String?, positionMs: Long = 0L, paused: Boolean = false): Boolean {
        val profileId = sourceId ?: return false
        val songs = songsIn(profileId).filter { it.found }
        val from = if (key == null) 0 else songs.indexOfFirst { it.key == key }
        if (from !in songs.indices) return false
        return player.playList(profileId, songs.mapNotNull { it.toTrack() }, from, positionMs, paused)
    }

    /** The accounts, each with how many of the songs it has. */
    override fun openSources() {
        profilesNow.forEach { profile -> scope.launch { images.lookIn(entryId, profile.id) } }
    }

    override fun chooseSource(profileId: String) = local.update { it.copy(source = profileId) }

    // ---- Keeping ----

    /** 加入资料库: the song into its account's library; the picture stays in the Inbox (it may hold more). */
    override fun save(key: String) {
        val profileId = sourceId ?: return
        scope.launch { if (!keep(key, profileId)) say(UiText.Res(R.string.inbox_image_save_failed)) }
    }

    private var savingAll: Job? = null

    /** 全部加入资料库: every song found for sure. Those to check wait until they are. */
    override fun saveAll() {
        if (savingAll?.isActive == true) return
        val profileId = sourceId ?: return
        savingAll = scope.launch {
            val failed = songsIn(profileId).filter { it.found && !it.saved }.count { !keep(it.key, profileId) }
            if (failed > 0) say(UiText.Res(R.string.inbox_image_save_failed))
        }
    }

    private suspend fun keep(key: String, profileId: String): Boolean {
        val id = songsIn(profileId).firstOrNull { it.key == key }?.id ?: return true
        val done = addSong(profileId, id).isSuccess
        // Only if it is still that song: it may have been put right meanwhile.
        if (done) {
            images.updateSong(entryId, key) { song ->
                song.changed(profileId) { if (it.mediaId == id.rawId) it.copy(saved = true, state = ImageSong.FOUND, fixed = true) else it }
            }
        }
        return done
    }

    /** 就是这首. */
    override fun confirm(key: String) {
        val profileId = sourceId ?: return
        viewModelScope.launch { images.updateSong(entryId, key) { song -> song.changed(profileId) { it.copy(state = ImageSong.FOUND, fixed = true) } } }
    }

    override fun remove(key: String) {
        val from = songOf(key)?.from
        scope.launch {
            val song = images.remove(entryId, key) ?: return@launch
            if (from != null) images.copied.tick(from, key, on = false)
            val back = undo {
                images.putBack(entryId, song)
                if (from != null) images.copied.tick(from, key, on = true)
            }
            notices.post(AppNotice(UiText.Res(R.string.inbox_image_removed), back))
        }
    }

    // ---- 分词: words chosen on the picture, each time one more song ----

    /**
     * Words for more songs; or [target]'s own, taken already (its song's, when the picture doesn't spell it out), with what
     * they turn up. The list pauses then: the ears are wanted.
     */
    override fun openWords(target: String?) {
        val song = target?.let { key -> state.value.songs.firstOrNull { it.key == key } }
        if (target != null && song == null) return
        if (target != null) turnTo(target)
        val picks = song?.let(::ownWords).orEmpty()
        val query = song?.words.orEmpty()
        playlists?.commit()
        listing?.cancel()
        heard = null
        place = null
        paused = song != null && state.value.playing && state.value.fromHere
        if (paused) player.togglePause()
        hits.clear()
        local.update { it.copy(words = ImageWordsUi(target = song?.key, given = picks.isNotEmpty(), query = query), picks = picks, added = emptySet(), playlists = null) }
        if (song != null) look(query, at = 0L)
    }

    /** The words of [song] on the picture in view; one put together from several pictures has them on each. */
    private fun ownWords(song: ImageSongUi): Map<String, Set<Int>> {
        val row = pictures.songs.firstOrNull { it.key == song.key } ?: return emptyMap()
        val parts = row.copies.filter { it.shown && it.song.added && it.song.spans.isNotEmpty() }.map { it.picture }
        val on = if (parts.size > 1) parts else listOfNotNull(here)
        return on.associateWith { id ->
            val lines = linesOf(id)
            tilesIn(lines, tiles(id, letters = false), ownSpans(lines, song.places[id].orEmpty()))
        }.filterValues { it.isNotEmpty() }
    }

    private fun linesOf(id: String): List<OcrLine> = linesOf(id, pictures.shown.firstOrNull { it.id == id }?.linesJson)

    private fun textOf(id: String): String = pictures.shown.firstOrNull { it.id == id }?.text.orEmpty()

    private class Tiled(val text: String, val letters: Boolean, val tiles: List<WordTile>)

    /** A picture's words, cut out once. */
    private val tiled = HashMap<String, Tiled>()

    private fun tiles(id: String, letters: Boolean): List<WordTile> {
        val text = textOf(id)
        tiled[id]?.takeIf { it.text == text && it.letters == letters }?.let { return it.tiles }
        val lines = linesOf(id)
        return WordTiles.words(text, characters = letters).filter { it.line in lines.indices }.also { tiled[id] = Tiled(text, letters, it) }
    }

    override fun byLetter(on: Boolean) {
        val words = local.value.words?.takeIf { it.letters != on } ?: return
        val picks = local.value.picks.mapValues { (id, picked) ->
            val before = tiles(id, words.letters).filter { it.index in picked }
            tiles(id, on).filter { t -> before.any { it.start < t.end && it.end > t.start } }.mapTo(LinkedHashSet()) { it.index }
        }
        local.update { it.copy(words = words.copy(letters = on), picks = picks) }
    }

    override fun pickWords(indices: Set<Int>, on: Boolean) {
        val words = local.value.words ?: return
        val id = here ?: return
        val tiles = tiles(id, words.letters)
        val before = local.value.picks[id].orEmpty()
        val lines = tiles.filter { it.index in indices }.map { it.line }
        val elsewhere = words.given && tiles.none { it.index in before && it.line in lines }
        val picked = if (on) (if (elsewhere) emptySet() else before) + indices else before - indices
        if (picked == before) return
        // One picture's words after the other's, in the order they were begun on.
        val picks = (if (on && elsewhere) emptyMap() else local.value.picks) + (id to picked)
        chosen(words.copy(given = false), picks.filterValues { it.isNotEmpty() })
    }

    /** What [picks] say together is what is meant. */
    private fun chosen(words: ImageWordsUi, picks: Map<String, Set<Int>>) =
        asked(words.copy(query = picks.flatMap { (id, picked) -> partsOf(id, words.letters, picked) }.joinToString(" ") { it.said }), picks)

    /** Typed, pasted or cleared: the words on the picture are no longer what is meant. */
    override fun setQuery(query: String) {
        val words = local.value.words?.takeIf { it.query != query } ?: return
        asked(words.copy(given = false, query = query), emptyMap())
    }

    private fun asked(words: ImageWordsUi, picks: Map<String, Set<Int>>) {
        local.update { it.copy(words = words, picks = picks) }
        if (words.target != null) look(words.query)
    }

    /** What was chosen in one line of the picture: a name may go on in the next line, or the next line be the artist. */
    private class ChosenLine(val said: String, val spans: List<ImageSpan>)

    private fun linesOf(text: String, tiles: List<WordTile>, picked: Set<Int>): List<ChosenLine> {
        val starts = text.split('\n').runningFold(0) { at, line -> at + line.length + 1 }
        return tiles.filter { it.index in picked }.groupBy { it.line }.toSortedMap().map { (line, own) ->
            val at = starts.getOrElse(line) { 0 }
            ChosenLine(WordTiles.join(text, tiles, own.mapTo(HashSet()) { it.index }), runsOf(line, own, at))
        }
    }

    /** [linesOf], with one name where running text only breaks it ("…「また明日の駅" / "で」…" is one word). */
    private fun partsOf(id: String, letters: Boolean, picked: Set<Int>): List<ChosenLine> {
        val tiles = tiles(id, letters)
        val lines = linesOf(id)
        val text = textOf(id)
        val on = tiles.filter { it.index in picked }.groupBy({ it.line }, { it.index }).toSortedMap().values.toList()
        val parts = ArrayList<ChosenLine>()
        linesOf(text, tiles, picked).forEachIndexed { i, line ->
            if (i > 0 && WordTiles.goesOn(lines, text, tiles, on[i - 1].toSet(), on[i].toSet())) {
                parts[parts.lastIndex] = parts.last().let { ChosenLine(it.said + line.said, it.spans + line.spans) }
            } else {
                parts += line
            }
        }
        return parts
    }

    /** Words side by side are one place on the picture. */
    private fun runsOf(line: Int, own: List<WordTile>, at: Int): List<ImageSpan> {
        val runs = ArrayList<ImageSpan>()
        var last = -2
        own.sortedBy { it.start }.forEach { tile ->
            if (tile.index == last + 1) {
                runs[runs.lastIndex] = runs.last().copy(end = tile.end - at)
            } else {
                runs += ImageSpan(line, tile.start - at, tile.end - at)
            }
            last = tile.index
        }
        return runs
    }

    override fun drop() {
        val words = local.value.words?.takeIf { it.target == null && it.query.isNotBlank() } ?: return
        val parts = local.value.picks.mapValues { (id, picked) -> partsOf(id, words.letters, picked) }
        local.update { it.copy(words = words.copy(query = ""), picks = emptyMap()) }
        // It is named on every picture its words are from; typed, it goes with the one in view.
        val on = parts.mapValues { (_, lines) -> lines.flatMap { it.spans } }.ifEmpty { here?.let { mapOf(it to emptyList()) } }
        put(ImageSong.added(words.query, parts.values.flatten().map { l -> l.said.split(' ').size }), on)
    }

    /** On top of the list, and looked for at once; what is there already stirs instead. */
    private fun put(song: ImageSong, on: Map<String, List<ImageSpan>>? = here?.let { mapOf(it to emptyList()) }, onThere: () -> Unit = {}, onNew: () -> Unit = {}) {
        local.update { it.copy(dropped = ImageBeat(song.key, ++beats, song.query), landed = null) }
        val profileId = sourceId
        scope.launch {
            val added = images.add(entryId, song, on)
            if (added.isNew) {
                local.update { it.copy(added = it.added + added.key) }
                onNew()
                profileId?.let { images.lookUp(entryId, added.key, it, justAdded = true) }
            } else {
                nudge(added.key)
                onThere()
            }
        }
    }

    override fun done() {
        drop()
        showSongs()
    }

    /**
     * Back from Google Lens with [text] copied there. What it is Yoin sees by itself ([YoinCopiedTextReader]) and puts it
     * where that belongs, with one Undo for all of it; a name goes into the field while that is open.
     */
    fun onClipboard(text: String?) {
        val copied = YoinCopiedTextReader.read(text.orEmpty())
        when (copied.kind) {
            YoinCopiedKind.Songs, YoinCopiedKind.Links -> bring(copied, text.orEmpty())
            YoinCopiedKind.Name -> {
                val name = copied.name.joinToString(" ")
                if (local.value.words != null) {
                    setQuery(name)
                } else {
                    val song = ImageSong.added(name, copied.name.map { it.split(' ').size })
                    // Said too: a row that stirs while the page is still coming back isn't seen.
                    put(song, onThere = { say(UiText.Res(R.string.inbox_image_there)) }) {
                        notices.post(AppNotice(UiText.Res(R.string.inbox_image_in_list), undo { images.remove(entryId, song.key) }))
                    }
                }
            }
            YoinCopiedKind.Nothing -> say(UiText.Res(R.string.inbox_image_no_song))
        }
    }

    private fun bring(copied: YoinCopiedText, text: String) {
        // One song put right, or the playlists: the list is wanted now.
        if (local.value.words?.target != null || local.value.playlists != null) showSongs()
        val on = here
        val keys = images.copied.songKeys(copied)
        if (keys.isNotEmpty()) {
            val first = copied.list.songs.firstOrNull()?.title ?: copied.links.first().host
            local.update { it.copy(dropped = ImageBeat(keys.first(), ++beats, first, keys), landed = null) }
        }
        scope.launch {
            val arrival = images.copied.bring(entryId, copied, text, on)
            if (!arrival.isNew) {
                arrival.there.firstOrNull()?.let(::nudge)
                say(UiText.Res(R.string.inbox_image_there))
                return@launch
            }
            local.update { it.copy(added = it.added + arrival.songs) }
            val songs = copied.list.songs.size
            val came = if (copied.kind == YoinCopiedKind.Songs) UiText.Plural(R.plurals.inbox_image_text_came, songs, listOf(songs)) else UiText.Res(R.string.inbox_image_in_list)
            notices.post(AppNotice(came, undo { images.copied.takeBack(arrival) }))
            launch { images.copied.read(entryId) }
            lookUp(arrival.songs)
        }
    }

    // ---- 换一首: one song put right ----

    private val hits = HashMap<String, Track>()
    private var looking: Job? = null

    /** What [query] is, as soon as it stands still for a moment. */
    private fun look(query: String, at: Long = SEARCH_PAUSE_MS) {
        looking?.cancel()
        val blank = query.isBlank()
        local.update { it.copy(words = it.words?.copy(running = !blank, unreached = false, hits = if (blank) listOfNotNull(currentHit()) else it.words.hits)) }
        if (blank) return
        looking = viewModelScope.launch {
            delay(at)
            val found = search(query.trim())
            local.update { l ->
                val words = l.words?.takeIf { it.query == query } ?: return@update l
                l.copy(words = words.copy(running = false, unreached = found == null, hits = listOfNotNull(currentHit()) + found.orEmpty()))
            }
        }
    }

    /** What the song is now, or may be: it leads what else it could be. */
    private fun currentHit(): ImageHitUi? {
        val profileId = sourceId ?: return null
        val song = songOf(local.value.words?.target)?.inAccount(profileId) ?: return null
        return song.toTrack()?.let { hit(it, profileId, current = true) }
    }

    /** Null: the account couldn't be asked. */
    private suspend fun search(query: String): List<ImageHitUi>? {
        val profileId = sourceId ?: return null
        val now = currentHit()?.key
        return images.choices(profileId, query)?.map { hit(it.track, profileId, current = false) }?.filter { it.key != now }?.distinctBy { it.key }
    }

    private fun hit(track: Track, profileId: String, current: Boolean): ImageHitUi {
        val key = track.id.toString()
        hits[key] = track
        return ImageHitUi(
            key = key,
            title = track.title.orEmpty(),
            line = listOfNotNull(track.artist, track.album).filter(String::isNotBlank).distinct().joinToString(" · "),
            coverUrl = coverOf(CoverRef.toStorageKey(track.coverArt), profileId, activeProfileId.value, activeSource.value, covers.known.value),
            length = track.durationSec?.takeIf { it > 0 }?.let { formatTrackDuration(it) },
            current = current,
        )
    }

    /** The list paused for [openWords]. */
    private var paused = false

    /** The song last listened to on its cover. */
    private var heard: MediaId? = null

    /** Where the list was when another song was listened to first; null: there was none. */
    private var place: Pair<String, Long>? = null

    private fun heard(hit: ImageHitUi, now: InboxNowPlaying): Boolean =
        heard != null && hits[hit.key]?.id?.let { it == heard && it.provider == now.provider && it.rawId == now.rawId } == true

    override fun hear(hit: ImageHitUi) {
        val track = hits[hit.key] ?: return
        val profileId = sourceId ?: return
        if (heard == track.id) {
            player.togglePause()
            return
        }
        if (heard == null && state.value.fromHere) place = state.value.nowKey?.let { it to player.positionMs() }
        heard = track.id
        viewModelScope.launch {
            if (!player.hear(profileId, track)) say(UiText.Res(R.string.inbox_original_play_failed))
        }
    }

    override fun pickHit(hit: ImageHitUi) {
        val track = hits[hit.key] ?: return
        val key = local.value.words?.target ?: return
        val profileId = sourceId ?: return
        looking?.cancel()
        viewModelScope.launch {
            val old = songsIn(profileId).firstOrNull { it.key == key }?.takeIf { it.found }?.id
            images.updateSong(entryId, key) { it.corrected(profileId, track) }
            if (heard == null && old != null && old != track.id && profileId == activeProfileId.value) player.replace(old, track)
            local.update { it.copy(words = null, picks = emptyMap(), landed = key) }
            backToList(key, track.id)
        }
    }

    /**
     * The list is what is heard again. [taken] was chosen for [key]: the list has it now, and goes on with it if it is what
     * was being listened to. Else it goes on where it was.
     */
    private suspend fun backToList(key: String?, taken: MediaId?) {
        val was = place
        val hearing = heard
        val resume = paused
        place = null
        heard = null
        paused = false
        val on = hearing != null && hearing == lastPlaying
        when {
            hearing == null -> if (resume) player.togglePause()
            taken != null && hearing == taken && on -> list(key, player.positionMs())
            was != null -> list(was.first, if (was.first == key) 0L else was.second, paused = !resume)
            on -> player.togglePause()
        }
    }

    /** The song in the player while it plays. */
    private var lastPlaying: MediaId? = null

    // ---- 全部添加到播放列表 ----

    private val playlists: NowPlayingPlaylistPickerController? = pickerBackend?.let { backend ->
        NowPlayingPlaylistPickerController(
            scope = viewModelScope,
            writeScope = scope,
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
     * Every song found on the picture (or [key] alone) into a playlist of the account looked at, which is put in use as playing from it
     * does. How many it hasn't is said over the playlists.
     */
    override fun openPlaylists(key: String?) {
        val picker = playlists ?: return
        val profileId = sourceId ?: return
        if (!state.value.canAddAll) return
        listing?.cancel()
        local.update { it.copy(playlists = ImageListsUi(), words = null, picks = emptyMap()) }
        listing = viewModelScope.launch {
            if (activeProfileId.value != profileId && !useAccount(profileId)) {
                local.update { l -> l.copy(playlists = l.playlists?.copy(loading = false, failed = true)) }
                return@launch
            }
            val one = key?.let { k -> songsIn(profileId).firstOrNull { it.key == k }?.id }
            if (one != null) {
                picker.requestAddTracksToPlaylist(listOf(one))
                collectLists(picker)
                return@launch
            }
            val found = images.foundIn(entryId, profileId)
            if (found.ids.isEmpty()) {
                say(UiText.Res(R.string.inbox_image_add_all_none))
                showSongs()
                return@launch
            }
            picker.requestAddTracksToPlaylist(found.ids, note = leftOutNote(found.missing))
            collectLists(picker)
        }
    }

    private suspend fun collectLists(picker: NowPlayingPlaylistPickerController) {
        picker.picker.collect { sheet ->
            if (sheet != null) local.update { l -> if (l.playlists == null) l else l.copy(playlists = listsOf(sheet)) }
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
        local.update { it.copy(words = null, picks = emptyMap(), playlists = null, landed = null) }
        viewModelScope.launch { backToList(null, null) }
    }

    // ---- The picture ----

    /** 清除结果: the words read and the songs found go (the picture stays); read again only when asked. */
    override fun clearReading() {
        showSongs()
        val id = here ?: return
        viewModelScope.launch { images.clear(id) }
    }

    override fun reread() {
        showSongs()
        val id = here ?: return
        viewModelScope.launch { images.reread(id) }
    }

    override fun readUnread() {
        val unread = state.value.pictures.filter { it.reading == InboxImageReading.NotRead }.map { it.id }
        viewModelScope.launch { unread.forEach { images.reread(it) } }
    }

    override fun lookAgain() {
        val profileId = sourceId
        if (state.value.pictures.any { it.reading == InboxImageReading.Unreached }) scope.launch { images.recheck(entryId) }
        if (profileId != null) scope.launch { images.lookIn(entryId, profileId) }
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
                lookAgain()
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
            val bringBack = archiveEntry() ?: return@launch
            archived = true
            val undo = AppNotice.Action(UiText.Res(R.string.np_msg_playlist_undo)) {
                archived = false
                scope.launch {
                    // The notice may have waited for a window longer than the picture is kept.
                    if (repository.pictures(entryId).rows.isNotEmpty()) bringBack() else say(UiText.Res(R.string.inbox_image_gone))
                }
            }
            notices.post(AppNotice(UiText.Res(R.string.inbox_archived), undo))
            _leave.tryEmit(Unit)
        }
    }

    // Last: what these start reads everything above.
    init {
        viewModelScope.launch {
            player.now.collect { now ->
                val provider = now?.provider
                val rawId = now?.rawId
                lastPlaying = if (provider != null && rawId != null && now.isPlaying && now.entryId == null) MediaId(provider, rawId) else null
            }
        }
        viewModelScope.launch { profiles.collect { profilesNow = it } }
        // A read that failed or waited for the text reader is tried again as the page opens.
        viewModelScope.launch { images.opened(entryId) }
        scope.launch { images.copied.read(entryId) }
        // The account looked at is asked for every song it hasn't answered for: chosen just now, or the names just read
        // (of one more picture).
        viewModelScope.launch {
            state.map { s -> s.source?.takeIf { s.loaded && !s.gone && !s.busy }?.let { id -> id to s.pictures.filterNot { it.reading.working }.map { it.id } } }
                .distinctUntilChanged().filterNotNull().collect { (id, _) -> scope.launch { images.lookIn(entryId, id) } }
        }
        viewModelScope.launch {
            images.same.collect { if (it.entryId == entryId) nudge(it.key) }
        }
    }

    class Factory(private val container: AppContainer, private val entryId: String, private val overWall: Boolean = false) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = InboxImageViewModel(container, entryId, overWall) as T
    }

    internal companion object {
        const val COVER_PX = 256
        const val NEW_LIST = "new"

        /** A word picked or typed, before it is looked for: the next one may be on its way. */
        const val SEARCH_PAUSE_MS = 250L

        /** The check in its row, then on the bar's key. */
        const val LISTED_ROW_MS = 620L
        const val LISTED_KEY_MS = 2_000L

        private fun stateOf(song: ImageSong): ImageSongState = when (song.state) {
            ImageSong.FOUND -> ImageSongState.Found
            ImageSong.REVIEW -> ImageSongState.Review
            else -> ImageSongState.NotFound
        }

        fun listsOf(sheet: PlaylistPickerUiState): ImageListsUi = ImageListsUi(
            loading = sheet.list == PlaylistPickerUiState.ListState.Loading,
            failed = sheet.list == PlaylistPickerUiState.ListState.Failed,
            lists = sheet.order.mapNotNull { key -> sheet.rows[key]?.let { ImageListUi(key, it.name, it.coverUrl, on = sheet.picks.isOn(key)) } },
            canCreate = sheet.canCreate,
            note = sheet.note,
        )

        /** Why songs couldn't be looked for: no account here, the one in use needs signing in again, no network, or else. */
        fun lookupTrouble(noAccount: Boolean, needsReconnect: Boolean, offline: Boolean = false): ImageLookupTrouble = when {
            noAccount -> ImageLookupTrouble.NoAccount
            offline -> ImageLookupTrouble.Offline
            needsReconnect -> ImageLookupTrouble.Reconnect
            else -> ImageLookupTrouble.Unreachable
        }

        /**
         * Shown only where the account in use writes playlists — the rule every Add to playlist uses (DetailMenu, the
         * song sheet, the player bar): Apple Music here reads playlists but can't add to them.
         */
        fun canAddAll(hasPicker: Boolean, source: MusicSource?): Boolean =
            hasPicker && source != null && Capability.PLAYLISTS_WRITE in source.capabilities

        /** The same rule for an account that isn't in use yet: what its service can do. */
        private fun canAddAll(provider: String): Boolean = Capability.PLAYLISTS_WRITE in ServiceFeatureCatalog.forProvider(provider).capabilities

        /** The line over the playlists when [missing] songs aren't in the account in use. */
        fun leftOutNote(missing: Int): UiText? =
            missing.takeIf { it > 0 }?.let { UiText.Plural(R.plurals.inbox_image_add_all_left_out, it, listOf(it)) }
    }
}
