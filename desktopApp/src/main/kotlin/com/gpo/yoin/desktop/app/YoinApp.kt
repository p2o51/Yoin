package com.gpo.yoin.desktop.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gpo.yoin.desktop.data.provider
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.AppleMusicLibrary
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.data.Heart
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.StoreOpen
import com.gpo.yoin.desktop.data.MarkConnection
import com.gpo.yoin.desktop.data.MarkEvent
import com.gpo.yoin.desktop.data.TrackMarks
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.MusicLibrary
import com.gpo.yoin.desktop.data.Note
import com.gpo.yoin.desktop.data.PlayRecord
import com.gpo.yoin.desktop.data.SecretStore
import com.gpo.yoin.desktop.data.StoreData
import com.gpo.yoin.desktop.data.SubsonicLibrary
import com.gpo.yoin.desktop.data.SubsonicSecret
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.data.TrackLyrics
import com.gpo.yoin.desktop.data.snapshot
import com.gpo.yoin.desktop.data.subsonicAccount
import com.gpo.yoin.desktop.data.trackKey
import com.gpo.yoin.desktop.notes.NoteDraft
import com.gpo.yoin.desktop.notes.NoteEditDraft
import com.gpo.yoin.desktop.notes.NoteFieldState
import com.gpo.yoin.desktop.notes.NotePin
import com.gpo.yoin.desktop.player.DesktopPlaybackState
import com.gpo.yoin.desktop.player.DesktopPlayer
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.PlayContext
import com.gpo.yoin.desktop.player.PlayMode
import com.gpo.yoin.desktop.player.RoutingDesktopPlayer
import com.gpo.yoin.desktop.spotify.JdkSpotifyHttp
import com.gpo.yoin.desktop.spotify.SpotifyApi
import com.gpo.yoin.desktop.spotify.SpotifyAuthConfig
import com.gpo.yoin.desktop.spotify.SpotifyAuthService
import com.gpo.yoin.desktop.spotify.SpotifyConnectPlayer
import com.gpo.yoin.desktop.spotify.SpotifyEvent
import com.gpo.yoin.desktop.spotify.SpotifyHttp
import com.gpo.yoin.desktop.spotify.SpotifyLibrary
import com.gpo.yoin.desktop.spotify.SpotifySignIn
import com.gpo.yoin.desktop.spotify.SpotifyTokens
import com.gpo.yoin.desktop.spotify.SpotifyTransport
import com.gpo.yoin.shared.data.subsonic.SubsonicClient
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import org.jetbrains.compose.resources.getString
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.dlna_error_playback
import com.gpo.yoin.desktop.res.store_show_file_win
import com.gpo.yoin.desktop.res.store_read_only
import com.gpo.yoin.desktop.res.store_reset
import com.gpo.yoin.desktop.res.store_restored
import com.gpo.yoin.desktop.res.store_save_failed
import com.gpo.yoin.desktop.res.store_show_file
import com.gpo.yoin.desktop.res.heart_remove_failed
import com.gpo.yoin.desktop.res.heart_save_failed
import com.gpo.yoin.desktop.res.library_add_failed
import com.gpo.yoin.desktop.res.library_added
import com.gpo.yoin.desktop.res.library_pending
import com.gpo.yoin.desktop.res.playlist_added_to
import com.gpo.yoin.desktop.res.playlist_couldnt_add_to
import com.gpo.yoin.desktop.res.playlist_couldnt_create
import com.gpo.yoin.desktop.res.playlist_created_but_failed
import com.gpo.yoin.desktop.res.playlist_added_to_more
import com.gpo.yoin.desktop.res.playlist_couldnt_remove_from
import com.gpo.yoin.desktop.res.playlist_liked_songs
import com.gpo.yoin.desktop.res.playlist_removed_from
import com.gpo.yoin.desktop.res.playlist_removed_from_more
import com.gpo.yoin.desktop.res.playlist_undone
import com.gpo.yoin.desktop.res.playlist_song_count
import com.gpo.yoin.desktop.res.link_copied
import com.gpo.yoin.desktop.res.link_failed
import com.gpo.yoin.desktop.res.playlist_renamed
import com.gpo.yoin.desktop.res.playlist_rename_failed
import com.gpo.yoin.desktop.res.playlist_delete_title
import com.gpo.yoin.desktop.res.playlist_delete_body
import com.gpo.yoin.desktop.res.playlist_delete
import com.gpo.yoin.desktop.res.playlist_deleted
import com.gpo.yoin.desktop.res.playlist_delete_failed
import com.gpo.yoin.desktop.res.playlist_remove_failed
import com.gpo.yoin.desktop.res.playlist_updated_n
import com.gpo.yoin.desktop.res.snack_undo
import com.gpo.yoin.desktop.res.note_deleted
import com.gpo.yoin.desktop.res.note_sticky_deleted
import com.gpo.yoin.desktop.res.snack_rating_restored
import com.gpo.yoin.desktop.res.snack_score_cleared_title
import com.gpo.yoin.desktop.res.album_scores_none
import com.gpo.yoin.desktop.res.album_scores_facts
import com.gpo.yoin.desktop.res.album_scores_clear_title
import com.gpo.yoin.desktop.res.album_scores_clear_body
import com.gpo.yoin.desktop.res.album_scores_clear_confirm
import com.gpo.yoin.desktop.res.album_scores_cleared
import com.gpo.yoin.desktop.res.dialog_cancel
import com.gpo.yoin.desktop.res.queue_added
import com.gpo.yoin.desktop.res.queue_play_next_count
import com.gpo.yoin.desktop.res.spotify_busy
import com.gpo.yoin.desktop.res.spotify_devices_permission
import com.gpo.yoin.desktop.res.spotify_no_device
import com.gpo.yoin.desktop.res.spotify_open
import com.gpo.yoin.desktop.res.spotify_pick_device
import com.gpo.yoin.desktop.res.spotify_premium_required
import com.gpo.yoin.desktop.res.spotify_reconnect
import com.gpo.yoin.desktop.res.spotify_unavailable
import com.gpo.yoin.desktop.res.spotify_starting_background
import com.gpo.yoin.desktop.res.spotify_background_failed
import com.gpo.yoin.desktop.res.bar_devices
import com.gpo.yoin.desktop.res.settings
import com.gpo.yoin.desktop.res.playback_reconnecting
import com.gpo.yoin.desktop.res.playback_restricted
import com.gpo.yoin.desktop.res.playback_skipped
import com.gpo.yoin.desktop.res.playback_unavailable_region
import com.gpo.yoin.desktop.res.playback_stopped
import com.gpo.yoin.desktop.res.playback_stopped_one
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.offline.wireDownloads
import com.gpo.yoin.desktop.player.MacScrobbler
import com.gpo.yoin.desktop.player.PendingScrobble
import com.gpo.yoin.desktop.player.PlayerNotice
import com.gpo.yoin.desktop.player.ScrobbleRejectedException
import com.gpo.yoin.desktop.player.ScrobbleTarget
import com.gpo.yoin.shared.data.StreamQuality
import com.gpo.yoin.shared.scrobble.ScrobbleSnapshot
import com.gpo.yoin.shared.playlist.PickerPlaylist
import com.gpo.yoin.shared.playlist.PlaylistEditSummary
import com.gpo.yoin.shared.playlist.PlaylistPickerOrder
import com.gpo.yoin.shared.playlist.PlaylistPickerSort

enum class PanelTab { LYRICS, ABOUT, NOTE }

/** One note: a song's ([key] = its track key) or an album's ([album]; [key] = the album's item key). */
data class NoteRef(val key: String, val id: String, val album: Boolean = false)

/** Where a note card opens: the Note panel, or the album page's scrapbook (both can show the same note). */
enum class NotePlace { PANEL, SCRAPBOOK }

/**
 * Centred surfaces over the whole window, on a scrim: the ? sheet (an overlay sheet: Esc, ? or a scrim click close it)
 * and the large dialogs (Edit Home, Add Spotify, Cloud sync: the close key or Esc).
 */
sealed interface Overlay {
    data object Shortcuts : Overlay
    data object EditHome : Overlay

    /** Add (or sign in again to) a Spotify account: Client ID + "Continue with Spotify" (Android's service setup). */
    data class AddSpotify(val reuseId: String? = null) : Overlay

    /** Settings › Cloud sync (Android's Cloud sync page): Google Drive sync with Android. */
    data object CloudSync : Overlay

    /** Settings › Backup and migration: Download all data / Import from backup, after the file dialog. */
    data class Backup(val flow: com.gpo.yoin.desktop.portability.BackupFlow) : Overlay

    /** Settings › Backup and migration › Transfer Memories. */
    data class Transfer(val flow: com.gpo.yoin.desktop.portability.TransferFlow) : Overlay
}

/**
 * The desktop app's state holder: accounts and the active library, the player and its queue's rich
 * rows, the local store (scores, hearts, notes, plays, settings), lyrics, and the window's UI state
 * (rail, right panel, Focus, overlays). One instance per process; Compose reads its snapshot state.
 */
class YoinApp(
    val store: LocalStore,
    private val secrets: SecretStore,
    private val appleTokens: AppleMusicTokenSource,
    val player: DesktopPlayer,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    /** Spotify's HTTP (the real Web API, or a fake server in tests). */
    private val spotifyHttp: SpotifyHttp = JdkSpotifyHttp(),
    /** Opens Spotify's sign-in page in the browser. */
    private val openUrl: (String) -> Unit = {},
    /** Opens the Spotify app — only ever when the user clicks Open Spotify. */
    private val launchSpotify: () -> Unit = {},
    /** Opens macOS's Sound settings (the Devices popover's AirPlay & Bluetooth hand-off) — only on that click. */
    private val openSoundSettings: () -> Unit = {},
    private val spotifyAuthBase: String = SpotifyAuthConfig.authBase(),
    private val spotifyApiBase: String = SpotifyAuthConfig.apiBase(),
    /** Cloud sync with Android over Google Drive ([com.gpo.yoin.desktop.sync.MacCloudSync]); null in tests that don't need it. */
    val cloudSync: com.gpo.yoin.desktop.sync.MacCloudSync? = null,
    /** Shows a file selected in Finder (the store notice's Show in Finder) — only on that click. */
    private val revealFile: (java.nio.file.Path) -> Unit = {},
    /** Downloads and the audio cache (Navidrome / Subsonic; `offline/`): null folders keep nothing, as in tests. */
    val downloads: com.gpo.yoin.desktop.offline.DesktopDownloads = com.gpo.yoin.desktop.offline.DesktopDownloads(null, null),
    /** Library's kept lists (memory + a snapshot per account on disk; null dir = memory only, as in tests). */
    private val libraryCache: com.gpo.yoin.desktop.data.LibraryCache = com.gpo.yoin.desktop.data.LibraryCache(null),
    /** The lyrics providers (:shared's registry; tests pass a fake that never reaches the network). */
    lyricsProviders: com.gpo.yoin.desktop.data.LyricsProviders? = null,
    /** Opens a service's page (Open in Spotify / Apple Music) — only on that click; Main opens the app when it can. */
    private val openExternal: (String) -> Unit = {},
    /** Puts text on the clipboard (Copy link); tests read it back. */
    private val copyText: (String) -> Unit = ::copyToClipboard,
    /** Reads the clipboard's text (the Inbox's Paste); tests hand it text. */
    val readClipboard: () -> String? = ::readClipboardText,
    /** Reads the clipboard's files or picture (the Inbox's Paste, YOI-97), before its text; tests hand one. */
    val readClipboardThing: () -> ClipboardThing? = ::readSystemClipboardThing,
    /** Now, for what depends on the day (Home's 回响, Rediscover's 90 days); tests fix it. */
    val clock: () -> Long = System::currentTimeMillis,
    /** The time zone days are counted in (回响's "this day in years past"); tests fix it. */
    val zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
    /** The Inbox's reads of pasted links and Navidrome shares (public pages, no account); tests pass a fake. */
    val inboxHttp: com.gpo.yoin.desktop.data.InboxHttp = com.gpo.yoin.desktop.data.JdkInboxHttp(),
    /** Apple Music's public catalogue for tide codes (YOI-246): null looks nothing up and reads no code, as in tests. */
    tideCatalog: com.gpo.yoin.shared.tidecode.TideCatalog? = null,
    /** Where audio files put in the Inbox are kept (null: none kept, as in tests that don't need it). */
    inboxAudioDir: java.nio.file.Path? = null,
    /** Where pictures put in the Inbox are kept (YOI-97; null: none kept). */
    inboxImageDir: java.nio.file.Path? = null,
    /** Reads the words in an Inbox picture: Vision on a Mac, none elsewhere (YOI-97); tests hand one. */
    val pictureText: PictureTextReader? = PictureTextReader.platform(),
    /** Where 选词 cuts the words read: macOS's tokenizer on a Mac, the JDK's elsewhere. */
    val wordBreaker: com.gpo.yoin.shared.inbox.image.WordBreaker =
        com.gpo.yoin.desktop.mac.MacPictures.instance?.wordBreaker ?: com.gpo.yoin.shared.inbox.image.platformWordBreaker,
    /** Turns a picture Skia can't open (HEIC) into a JPEG: ImageIO on a Mac, none elsewhere. */
    pictureConverter: ((java.nio.file.Path, java.nio.file.Path) -> Boolean)? =
        com.gpo.yoin.desktop.mac.MacPictures.instance?.let { mac -> { from, to -> mac.toJpeg(from, to) } },
    /** Sing (karaoke, `player/sing/`): the Mac's Swift player only; null on Windows, in tests, or without the library. */
    val sing: com.gpo.yoin.desktop.player.sing.DesktopSingController? = null,
    /** Apple Music's library behind its tokens, named after the account; tests hand one that never reaches Apple. */
    private val appleLibrary: (AppleMusicTokenSource, String) -> MusicLibrary = { tokens, label -> AppleMusicLibrary(tokens, label) },
) {
    /** Audio files from this computer kept in the Inbox (Inbox phase 2). */
    val inboxAudio = com.gpo.yoin.desktop.data.InboxAudioFiles(inboxAudioDir)

    /** Screenshots and photos kept in the Inbox (YOI-97). */
    val inboxImages = com.gpo.yoin.desktop.data.InboxImageFiles(inboxImageDir, pictureConverter)

    /** Pictures whose words are being read, and whose names are being looked up (YOI-97). */
    val inboxReadingIds: MutableSet<String> = androidx.compose.runtime.mutableStateSetOf()
    val inboxLookingIds: MutableSet<String> = androidx.compose.runtime.mutableStateSetOf()

    /** An entry Search found, to be opened in the Inbox ([revealInInbox]); the Inbox clears it once shown. */
    var inboxReveal by androidx.compose.runtime.mutableStateOf<String?>(null)

    /** Pictures whose songs are being gathered for 全部收进歌单 (YOI-97). */
    val inboxAddingAllIds: MutableSet<String> = androidx.compose.runtime.mutableStateSetOf()

    /** Brings the window to the front (a second launch of Yoin asks for it); set by the window. */
    @Volatile
    var bringToFront: () -> Unit = {}

    /** The windows (Main.kt): the menu bar's and the window shortcuts' commands. */
    var windows: WindowCommands = NoWindowCommands

    /** The About window and its licenses view (separate windows, so they open with the main one closed too). */
    var aboutOpen by mutableStateOf(false)
    var licensesOpen by mutableStateOf(false)

    /** The component the licenses view opens on (null: the first). */
    var licensesInitial by mutableStateOf<String?>(null)

    /** Spotify Connect, when the player routes to it ([RoutingDesktopPlayer]); null in tests that use a plain player. */
    val spotifyPlayer: SpotifyConnectPlayer? get() = (player as? RoutingDesktopPlayer)?.spotify

    /** DLNA output for Navidrome / Subsonic songs ([RoutingDesktopPlayer.cast]); null without one (tests, a plain player). */
    val dlna: com.gpo.yoin.desktop.dlna.DlnaCast? get() = (player as? RoutingDesktopPlayer)?.cast

    /** The account in use when the renderer was chosen ([connectActiveAccount] stops it when that changes). */
    private var castAccountId: String? = null

    /** A DLNA renderer plays now. */
    val onDlna: Boolean get() = (player as? RoutingDesktopPlayer)?.onDlna == true

    /**
     * Play on: [device] takes the queue, the song and its place from this computer (or the renderer in use), as
     * Android's Devices sheet does; a failure leaves the music where it was and says why in the popover.
     */
    fun castTo(device: com.gpo.yoin.shared.dlna.DlnaDevice) {
        val routing = player as? RoutingDesktopPlayer ?: return
        val cast = routing.cast ?: return
        scope.launch { cast.transferTo(device, routing.local) }
    }

    /** Play on › this Mac / this PC while a renderer plays: it stops (confirmed) and the queue carries on here. */
    fun playOnThisComputer() {
        val routing = player as? RoutingDesktopPlayer ?: return
        val cast = routing.cast ?: return
        scope.launch { cast.transferFrom(routing.local) }
    }

    /** The Spotify sign-in under way, if any. */
    val spotifySignIn = SpotifySignIn(spotifyHttp, openUrl, spotifyAuthBase, spotifyApiBase)

    /** The window is on screen (not minimised): Spotify is read every second only then. */
    @Volatile
    var windowVisible: Boolean = true

    val nav = Navigator()

    /**
     * Settings › Backup and migration (Download all data, Import from backup, Transfer Memories): :shared's portability over
     * this computer's store and Cloud sync's replica ([com.gpo.yoin.desktop.portability.DesktopPortability]).
     */
    val portability: com.gpo.yoin.desktop.portability.DesktopPortability by lazy {
        com.gpo.yoin.desktop.portability.DesktopPortability(store, cloudSync, catalogFor = { id -> memoryCatalogFor(id) }, removeAccount = ::signOut)
    }

    /** A transfer's matching catalog for an account here (its service's search); tests hand a fake one. */
    internal var memoryCatalogFor: (accountId: String) -> com.gpo.yoin.desktop.portability.MemoryCatalog? = { id ->
        store.data.value.accounts.firstOrNull { it.id == id }?.let { openLibrary(it) }?.let { com.gpo.yoin.desktop.portability.LibraryMemoryCatalog(it) }
    }

    /** The scope work that outlives a page runs in (a backup being written, a transfer's copy). */
    internal val backgroundScope: CoroutineScope get() = scope

    /** Inbox entries being looked for in the account in use (Mac 0.8 WP17). */
    val inboxSearchingIds: MutableSet<String> = androidx.compose.runtime.mutableStateSetOf()

    /** A pasted link or share is being read (the Inbox's field shows Reading the link…). */
    var inboxPasting by mutableStateOf(false)

    /** Memories' pool, deck and page (Mac 0.8 WP16). */
    val memories = MemoriesState(this)

    private val _library = MutableStateFlow<MusicLibrary?>(null)
    val library: StateFlow<MusicLibrary?> = _library.asStateFlow()

    /** The account [library] belongs to: scores and hearts are written there only. */
    @Volatile
    private var connected: MarkConnection? = null

    /** Home's lists as last read, with the [libraryEpoch] they belong to: Home draws them at once, then reads again. */
    @Volatile
    var keptHome: Any? = null

    /** Home's last computed Echoes & Memory Ledger (YOI-61 phase 4): Back to Home paints them on frame 0 without disk I/O. */
    @Volatile
    var keptHomeEchoes: Pair<Any, Any>? = null

    @Volatile
    var keptMemoryLedger: Pair<Any, Any>? = null

    /** The album / playlist / artist pages read this session, for the account in use ([com.gpo.yoin.desktop.data.DetailCache]; declared before anything that connects an account). */
    val details = com.gpo.yoin.desktop.data.DetailCache(scope)

    /** Library's lists for the active account, kept and read again in the background ([LibraryFeed]). */
    val libraryFeed = LibraryFeed(scope, libraryCache)

    /** Scores and hearts, written back as Android does ([TrackMarks]). */
    val marks = TrackMarks(store, { connected }, scope, onEvent = ::markMessage)

    /**
     * Home shows two columns at the window's current width (set by Home): Edit Home edits the layout as shown there
     * (Android's edit session: two columns remember the pairs they show).
     */
    var homeTwoColumns by mutableStateOf(false)

    /** The account in use's Home layout (Android's, per account; the default without a row). */
    fun homeLayout(): com.gpo.yoin.shared.home.HomeLayout =
        com.gpo.yoin.desktop.data.HomeLayouts.of(store.data.value, store.data.value.activeAccount?.id)

    /** One Edit Home change, kept for the account in use (and synced): Android's edit step at Home's width. */
    fun editHome(change: (com.gpo.yoin.shared.home.HomeLayout) -> com.gpo.yoin.shared.home.HomeLayout) {
        val account = store.data.value.activeAccount ?: return
        val next = com.gpo.yoin.desktop.data.HomeLayouts.edit(homeLayout(), homeTwoColumns, change) ?: return
        store.putHomeLayout(account.id, next, clock())
    }

    /** Edit Home's Restore default: the row goes ("never customized"), which syncs as a delete. */
    fun resetHome() {
        val account = store.data.value.activeAccount ?: return
        store.putHomeLayout(account.id, com.gpo.yoin.desktop.data.HomeLayouts.reset(homeLayout(), homeTwoColumns), clock())
    }

    /**
     * Each account's library albums for 回响's anniversaries, the one in use first: its lists as Library last read them
     * (this run's or the snapshot on disk), the others' snapshots (without cover URLs, which only the account's own
     * library can build).
     */
    fun echoAlbums(): Map<String, List<com.gpo.yoin.desktop.data.LibraryItem>> {
        val d = store.data.value
        val active = d.activeAccount?.id
        val out = LinkedHashMap<String, List<com.gpo.yoin.desktop.data.LibraryItem>>()
        if (active != null) out[active] = libraryFeed.state.value.contents?.albums ?: libraryCache.keptAlbums(active)
        d.accounts.filter { it.id != active }.forEach { out[it.id] = libraryCache.keptAlbums(it.id) }
        return out
    }

    /** Plays one song this Mac played before (a Rediscover song card), rebuilt by the account's library. */
    fun playSnapshot(s: com.gpo.yoin.desktop.data.TrackSnapshot) {
        val lib = library.value ?: return
        if (lib.source != s.source) return
        val track = lib.restoreTrack(
            com.gpo.yoin.desktop.player.DesktopTrack(s.id, s.source, s.title, s.artist, s.album, lib.coverUrl(s.coverRef), s.durationMs),
        )
        play(listOf(TrackItem(track, albumId = s.albumId, artistId = s.artistId, coverRef = s.coverRef)))
    }

    /** Bumped when the library changes or the user asks to reload: pages key their loads on it. */
    var libraryEpoch by mutableStateOf(0)
        private set

    // Window UI state.
    /** YOI-93: the Library panel is open (names, filters, its search) rather than the rail of covers. Kept in settings. */
    var libraryOpen by mutableStateOf(store.data.value.settings.railExpanded)
        private set

    /** The open Library panel's width (dp) as last dragged. Kept in settings. */
    var libraryWidth by mutableStateOf(store.data.value.settings.libraryWidth)
        private set

    /** The width the gap is being dragged to (null: no drag under way); the shell shows it live, [endLibraryDrag] keeps it. */
    var libraryDragWidth by mutableStateOf<Float?>(null)
        private set

    /** The Library fills the content area over the current place (its full screen; a state of the place, YOI-93). */
    val libraryFullScreen: Boolean get() = nav.libraryFullScreen
    var panelOpen by mutableStateOf(store.data.value.settings.panelOpen)
        private set
    var panelTab by mutableStateOf(runCatching { PanelTab.valueOf(store.data.value.settings.panelTab.uppercase()) }.getOrDefault(PanelTab.LYRICS))
        private set
    var focusMode by mutableStateOf(false)

    /** The ? sheet or a large dialog. */
    var overlay by mutableStateOf<Overlay?>(null)

    /** The context / account menu; opening one closes a popover (one transient surface at a time). */
    var menu by mutableStateOf<com.gpo.yoin.desktop.shell.MenuSpec?>(null)

    /** What the library has of each album as last known (album key → state), for the menus' library row ([refreshAlbumSaved]). */
    val albumSaved = androidx.compose.runtime.mutableStateMapOf<String, com.gpo.yoin.desktop.data.LibraryMembership>()

    /** Whole albums on their way into a library that says later whether it has them ([addAlbumToLibrary]). */
    internal val albumAdds = AlbumAdds()

    /** Bumped when a kept detail page has changed on its service ([com.gpo.yoin.desktop.data.DetailCache.expire]). */
    var detailRevision by mutableStateOf(0)

    /** Bumped each time the window comes forward: the listener may be back from the service's own app. */
    var forwardEpoch by mutableStateOf(0)

    /** The open popover (Add to playlist, Queue, Devices); opening one closes the menu. */
    var popover by mutableStateOf<Popover?>(null)

    /** A confirm dialog over everything (clear album scores, sign out, cloud sync's start fresh). */
    var dialog by mutableStateOf<ConfirmSpec?>(null)

    /** Toasts, oldest first; at most three show (newest at the bottom). */
    val toasts = androidx.compose.runtime.mutableStateListOf<Snack>()

    /** The newest toast, if any. */
    val snack: Snack? get() = toasts.lastOrNull()

    fun showSnack(
        text: String,
        action: String? = null,
        coverUrl: String? = null,
        holdMs: Long? = null,
        badge: ScoreBadge? = null,
        onAction: (() -> Unit)? = null,
    ) {
        toasts += Snack(text, action, onAction, coverUrl, holdMs = holdMs, badge = badge)
        while (toasts.size > MAX_TOASTS) toasts.removeAt(0)
    }

    fun dismissToast(id: Long) {
        toasts.removeAll { it.id == id }
    }

    /** Opens [p], closing the menu (only one transient surface at a time); the same popover again closes it. */
    fun togglePopover(p: Popover) {
        menu = null
        popover = if (popover?.let { it::class == p::class && it.anchor == p.anchor } == true) null else p
    }

    fun openMenu(spec: com.gpo.yoin.desktop.shell.MenuSpec) {
        popover = null
        menu = spec
    }

    /** Where the shell's anchors are now, in window pixels (bar keys, the avatar, the album list). */
    val anchors = androidx.compose.runtime.mutableStateMapOf<String, androidx.compose.ui.geometry.Rect>()

    /** The anchors' focus, so a closing surface gives focus back to the control that opened it. */
    val anchorFocus = HashMap<String, androidx.compose.ui.focus.FocusRequester>()

    /** The open surfaces' keyboards, topmost last ([com.gpo.yoin.desktop.shell.handleShortcut] asks the last first). */
    val keyLayers = java.util.concurrent.CopyOnWriteArrayList<KeyLayer>()

    /** Runs [block] on the app's scope (writes that outlive the surface that started them). */
    fun launch(block: suspend CoroutineScope.() -> Unit) = scope.launch(block = block)

    /** Opens macOS's Sound settings (only from the Devices popover's hand-off row). */
    fun soundSettings() = openSoundSettings()

    /** The top row's search text; typing in it shows the Search page. */
    var searchQuery by mutableStateOf("")

    /** Focus for the top row's search field (⌘F). */
    val searchFocus = androidx.compose.ui.focus.FocusRequester()

    /** ⌘F while the field isn't on screen yet (the Library covers Search): the Search page takes it up. */
    var searchFocusWanted = false

    /** True while a text field has focus: Space and the arrows then type instead of controlling playback. */
    var typing by mutableStateOf(false)

    /** Set by the bar's Note button / ⌘N: the Note tab opens with its field focused at this second. */
    var noteRequestAtMs by mutableStateOf<Long?>(null)

    /** The queue card's row under the pointer (its entry id): Delete removes it. */
    var queueHover by mutableStateOf<Long?>(null)

    /** Takes the entry with [entryId] out of the queue (the queue card's ✕, menu and Delete); never the current song. */
    fun removeQueueEntry(entryId: Long) {
        val s = player.state.value
        val i = s.entryIds.indexOf(entryId)
        if (i >= 0 && i != s.index) player.removeAt(i)
    }

    /** Rich rows for the queue the player holds (the player only knows [DesktopTrack]). */
    private val queueItems = java.util.concurrent.ConcurrentHashMap<String, TrackItem>()

    /** What queued songs lack (an Inbox song's cover or length), looked up once they play. */
    private val songDetails = SongDetails(scope, player, { connected }, ::itemFor) { accountId, known ->
        queueItems.putAll(known)
        store.fillPlays(accountId, known)
    }

    /** The tide codes a song's share images print, and what a code read off a picture names (YOI-246). */
    val shareTideCodes = tideCatalog?.let { com.gpo.yoin.desktop.data.songTideCodes(it) { key -> queueItems[key] } }
    val tideCodePages = tideCatalog?.let { com.gpo.yoin.shared.tidecode.TideCodePages(it, { com.gpo.yoin.desktop.data.regionStorefront() }) }

    private val lyricsProviders: com.gpo.yoin.desktop.data.LyricsProviders by lazy {
        lyricsProviders ?: com.gpo.yoin.desktop.data.RegistryLyricsProviders()
    }
    /** The playing song's lyrics and the lyric tools ([DesktopLyrics]). */
    val lyricTools = DesktopLyrics(
        scope, store, { this.lyricsProviders },
        serverLyrics = { item -> _library.value?.lyrics(item) },
        playing = { player.state.value.current },
        keyOf = ::trackKey,
        translationLanguage = { translationLanguage },
        snack = { text, action, holdMs, onAction -> showSnack(text, action, holdMs = holdMs, onAction = onAction) },
        copyText = { copyText(it) },
        clock = clock,
    )

    /** (track key, lyrics or null while loading) for the playing track. */
    val lyrics: StateFlow<Pair<String, TrackLyrics?>?> get() = lyricTools.lyrics

    /**
     * Whether the lyrics show their translation under each line (Android `showLyricsTranslation`): off at every song
     * change; Translate turns it on once it has one, then flips it.
     */
    var showTranslation: Boolean
        get() = lyricTools.showTranslation
        set(value) { lyricTools.showTranslation = value }

    /** Translate is fetching (the key's symbol turns while it does; a second press waits). */
    val translating: Boolean get() = lyricTools.translating


    /**
     * Play reporting to the Subsonic server (Android's scrobbling): "now playing" as a song starts, the play once it
     * counts; plays heard offline wait in the store and go later ([MacScrobbler]).
     */
    private val scrobbler = MacScrobbler(
        scope,
        loadPending = { store.data.value.pendingScrobbles },
        savePending = { list -> store.update { it.copy(pendingScrobbles = list) } },
        target = ::scrobbleTarget,
        monotonicMs = { System.nanoTime() / 1_000_000 },
        wallMs = System::currentTimeMillis,
        log = { CrashLog.warn("scrobble", it) },
    )

    init {
        store.data.value.settings.let { st ->
            player.setPlayMode(runCatching { PlayMode.valueOf(st.playMode) }.getOrDefault(PlayMode.REPEAT_ALL))
            player.setVolume(st.volume.coerceIn(0f, 1f))
            player.setStreamQuality(StreamQuality.fromKey(st.streamQuality) ?: StreamQuality.Original)
            player.setReplayGainMode(com.gpo.yoin.desktop.player.ReplayGainMode.fromKey(st.volumeLeveling) ?: com.gpo.yoin.desktop.player.ReplayGainMode.DEFAULT)
        }
        storeNotices()
        connectActiveAccount()
        wireDownloads()
        sing?.onFailure = { reason -> launch { showSnack(getString(com.gpo.yoin.desktop.shell.singFailureText(reason))) } }
        spotifyPlayer?.events?.onEach(::spotifyMessage)?.launchIn(scope)
        // A renderer that stops answering while the popover is closed: a toast says so (the popover says it inline).
        dlna?.error?.onEach { e ->
            if (e == com.gpo.yoin.desktop.dlna.DlnaError.Playback && onDlna && popover !is Popover.Devices) {
                showSnack(getString(Res.string.dlna_error_playback))
            }
        }?.launchIn(scope)
        player.notices.onEach(::playerNotice).launchIn(scope)
        player.state.onEach { scrobbler.onState(scrobbleSnapshot(it)) }.launchIn(scope)
        // Each new current track: a recent play, its lyrics, and pre-warming the next track's cover & palette seed.
        // The same song with its cover or length filled in ([songDetails]) is no new one; with its name, its lyrics are asked for.
        player.state.map { it.current }
            .distinctUntilChangedBy { t -> t?.let { Triple(trackKey(it), it.title.isBlank(), it.artist.isBlank()) } }.onEach { t ->
            // Android resets the translation on every song change: each song starts with its lines alone.
            lyricTools.onSongChanged(t?.let(::itemFor))
            if (t != null) {
                val item = itemFor(t)
                store.recordPlay(PlayRecord(item.snapshot(), store.data.value.activeAccount?.id))
                // The heart from the service as the song starts (it may have changed on the phone).
                marks.refresh(item)
                // Pre-warm the next song's cover and theme seed so skipping or auto-advancing paints frame 0.
                val s = player.state.value
                val nextCover = s.queue.getOrNull(s.index + 1)?.coverUrl
                if (nextCover != null) com.gpo.yoin.desktop.image.CoverImages.prefetch(nextCover, sizePx = 512, withSeed = true)
            }
        }.launchIn(scope)
        player.state.map { it.entryIds to it.index }.distinctUntilChanged().onEach { songDetails.lookUp() }.launchIn(scope)
        // Another translation language, picked here or synced: with no Translate key to hide it, a translation shown goes.
        store.data.map { translatesLyrics }.distinctUntilChanged().onEach { if (!it) showTranslation = false }.launchIn(scope)
        // YOI-48: the next two songs' lyrics, fetched ahead once the queue holds still.
        player.state.map { s -> s.queue.drop(s.index + 1).take(2).map(::trackKey) to s.index }.distinctUntilChanged().onEach {
            val s = player.state.value
            lyricTools.prefetch(s.queue.drop(s.index + 1).take(2).map(::itemFor))
        }.launchIn(scope)
    }

    fun itemFor(t: DesktopTrack): TrackItem = queueItems[trackKey(t)] ?: TrackItem(t)

    /** Rich rows for tracks the player already holds (a queue handed over elsewhere; tests). */
    fun knowItems(items: List<TrackItem>) = items.forEach { queueItems[it.key] = it }

    val playback: StateFlow<DesktopPlaybackState> get() = player.state

    // ---------------------------------------------------------------- playback

    /** Plays [items] from [start]; [from] names the album, playlist or Liked Songs it came from (Spotify starts that context). */
    fun play(items: List<TrackItem>, start: Int = 0, from: PlayContext? = null) {
        if (items.isEmpty()) return
        items.forEach { queueItems[it.key] = it }
        queueFrom = com.gpo.yoin.desktop.shell.QueueFrom.of(from, items) { queueSourceName(it, items) }
        player.play(items.map { it.track }, start, 0, from)
    }

    /** What the queue was started from (Android `ActivityContext`), for the queue's "Next from: …"; null = no album or playlist. */
    var queueFrom by mutableStateOf<com.gpo.yoin.desktop.shell.QueueFrom?>(null)
        private set

    /** The name of the album or playlist [from] names, as the pages read it (a renamed playlist's new name). */
    private fun queueSourceName(from: PlayContext): String? {
        val (kind, id) = when (from) {
            is PlayContext.Album -> com.gpo.yoin.desktop.data.ItemKind.ALBUM to from.id
            is PlayContext.Playlist -> com.gpo.yoin.desktop.data.ItemKind.PLAYLIST to from.id
            PlayContext.LikedSongs -> return null
        }
        val head = details.peek<com.gpo.yoin.desktop.data.TrackCollection>(com.gpo.yoin.desktop.data.DetailCache.Key(kind, id))?.head
            ?: library.value?.source?.let { details.item(it, kind, id) }
            ?: libraryFeed.state.value.contents?.let { c -> (c.playlists + c.albums).firstOrNull { it.kind == kind && it.id == id } }
        return head?.let { if (kind == com.gpo.yoin.desktop.data.ItemKind.PLAYLIST) shownPlaylist(it).title else it.title }
    }

    /** [from]'s name: as the pages read it, else (an album) the album its songs name. */
    private fun queueSourceName(from: PlayContext, items: List<TrackItem>): String? =
        queueSourceName(from) ?: (from as? PlayContext.Album)?.let { items.firstNotNullOfOrNull { t -> t.track.album?.takeIf(String::isNotBlank) } }

    fun togglePlay() = player.togglePlayPause()

    /** The bar's shuffle key and the menu bar's Shuffle: shuffle on / off, repeat kept (shuffle always loops, so off comes back as all). */
    fun toggleShuffle() {
        val mode = player.state.value.playMode
        setPlayMode(playModeOf(!mode.shuffle, mode.repeatChoice))
    }

    /**
     * The bar's repeat key (YOI-153): off → all → one → off. Shuffle always loops (the phone's modes), so while
     * shuffled it steps all → one → all.
     */
    fun cycleRepeat() {
        val mode = player.state.value.playMode
        val next = when (mode.repeatChoice) {
            RepeatChoice.OFF -> RepeatChoice.ALL
            RepeatChoice.ALL -> RepeatChoice.ONE
            RepeatChoice.ONE -> RepeatChoice.OFF
        }
        setPlayMode(playModeOf(mode.shuffle, next))
    }

    /** A play mode from the menu bar's Shuffle / Repeat (or the bar's key), kept in settings. */
    fun setPlayMode(mode: PlayMode) {
        player.setPlayMode(mode)
        store.settings { it.copy(playMode = mode.name) }
    }

    /** Settings › Streaming quality (Subsonic): kept, and used from the next song that loads. */
    fun setStreamQuality(quality: StreamQuality) {
        store.settings { it.copy(streamQuality = quality.key) }
        player.setStreamQuality(quality)
    }

    /** Settings › Volume leveling (Subsonic ReplayGain): kept, and applied at once — to the song playing too. */
    fun setVolumeLeveling(mode: com.gpo.yoin.desktop.player.ReplayGainMode) {
        store.settings { it.copy(volumeLeveling = mode.key) }
        player.setReplayGainMode(mode)
    }

    val volumeLeveling: com.gpo.yoin.desktop.player.ReplayGainMode get() =
        com.gpo.yoin.desktop.player.ReplayGainMode.fromKey(store.data.value.settings.volumeLeveling) ?: com.gpo.yoin.desktop.player.ReplayGainMode.DEFAULT

    val streamQuality: StreamQuality get() = StreamQuality.fromKey(store.data.value.settings.streamQuality) ?: StreamQuality.Original

    /**
     * The player's own notices as toasts: a song skipped after an error, playback stopped, a stream reconnecting. A
     * song the Apple account's content restrictions held back names them (Android player_apple_music_content_restricted).
     */
    private fun playerNotice(notice: PlayerNotice) {
        scope.launch {
            when (notice) {
                is PlayerNotice.Skipped -> showSnack(
                    when {
                        notice.unavailableIn != null -> getString(Res.string.playback_unavailable_region, notice.track.title, notice.unavailableIn)
                        notice.restricted -> getString(Res.string.playback_restricted, notice.track.title)
                        else -> getString(Res.string.playback_skipped, notice.track.title)
                    },
                    coverUrl = notice.track.coverUrl,
                )
                is PlayerNotice.Stopped -> showSnack(
                    if (notice.unavailableIn != null) getString(Res.string.playback_unavailable_region, notice.track.title, notice.unavailableIn)
                    else if (notice.restricted) getString(Res.string.playback_restricted, notice.track.title)
                    else if (notice.failures > 1) getString(Res.string.playback_stopped, notice.failures)
                    else getString(Res.string.playback_stopped_one, notice.track.title),
                    coverUrl = notice.track.coverUrl,
                )
                is PlayerNotice.Reconnecting -> showSnack(getString(Res.string.playback_reconnecting, notice.track.title), coverUrl = notice.track.coverUrl)
            }
        }
    }

    /** What the Subsonic server should hear about now: the playing Subsonic song, under its service's account. */
    private fun scrobbleSnapshot(s: DesktopPlaybackState): ScrobbleSnapshot? {
        // An Inbox entry's own audio (a friend's share, a file) is no song of the server's.
        val track = s.current?.takeIf { it.source == DesktopSource.SUBSONIC && !com.gpo.yoin.desktop.data.InboxAudio.isInbox(it.id) } ?: return null
        if ((player as? RoutingDesktopPlayer)?.onSpotify == true) return null
        val account = store.data.value.accountFor(DesktopSource.SUBSONIC) ?: return null
        val position = s.positionMs + if (s.isPlaying) (System.nanoTime() / 1_000_000 - s.positionSampledAtMs).coerceAtLeast(0) else 0
        return ScrobbleSnapshot(
            profileId = account.id,
            songId = track.id,
            playKey = "${s.entryId(s.index)}:${s.playSerial}",
            // Only once the engine reports the song moving: a song that fails at once was never "now playing".
            isPlaying = s.isPlaying && s.positionMs > 0,
            positionMs = position,
            durationMs = s.durationMs ?: track.durationMs ?: 0L,
        )
    }

    /** The connected Subsonic account, for play reports; null when the active library isn't one. */
    private fun scrobbleTarget(): ScrobbleTarget? {
        val c = connected ?: return null
        val lib = c.library as? SubsonicLibrary ?: return null
        return object : ScrobbleTarget {
            override val profileId = c.accountId
            override suspend fun nowPlaying(songId: String) = lib.scrobble(songId, submission = false, timeMs = null)
            override suspend fun submit(play: PendingScrobble) = try {
                lib.scrobble(play.songId, submission = true, timeMs = play.timeMs)
            } catch (e: com.gpo.yoin.desktop.data.LibraryException) {
                if (e.reason == com.gpo.yoin.desktop.data.LibraryException.Reason.NOT_FOUND) throw ScrobbleRejectedException(e.message, e) else throw e
            }
            override suspend fun supportsPlaybackReport() = lib.supportsPlaybackReport()
            override suspend fun reportPlayback(songId: String, state: com.gpo.yoin.shared.scrobble.PlaybackReportState, positionMs: Long) =
                lib.reportPlayback(songId, state.wire, positionMs)
        }
    }

    /** The bar's volume slider; [persist] once the drag ends. */
    fun setVolume(volume: Float, persist: Boolean = true) {
        player.setVolume(volume)
        // A Spotify device or a DLNA speaker keeps its own volume; the saved one is this Mac's player's.
        val remote = (player as? RoutingDesktopPlayer)?.let { it.onSpotify || it.onDlna } == true
        if (persist && !remote) store.settings { it.copy(volume = volume.coerceIn(0f, 1f)) }
    }

    /** Playback › Volume Up / Down (⌘↑ ⌘↓): a step of [delta], kept like the slider's. */
    fun stepVolume(delta: Float) {
        val v = player.state.value.volume
        setVolume(((v + delta) * 10f).let { kotlin.math.round(it) / 10f }.coerceIn(0f, 1f))
    }

    /** Volume before the speaker key muted it. */
    private var unmutedVolume = 1f

    fun toggleMute() {
        val v = player.state.value.volume
        if (v > 0f) {
            unmutedVolume = v
            setVolume(0f)
        } else {
            setVolume(unmutedVolume.takeIf { it > 0f } ?: 1f)
        }
    }

    /** The position now (the player samples it; extrapolate while playing). */
    fun positionNow(): Long {
        val s = player.state.value
        return s.positionMs + if (s.isPlaying) (System.nanoTime() / 1_000_000 - s.positionSampledAtMs) else 0
    }

    /**
     * Play next (Android's rules, [com.gpo.yoin.desktop.player.PlayQueue]): right after the current song, the
     * song playing goes on; several in a row, the last one added plays first. With nothing playing the songs
     * become the queue, paused. A snackbar says how many, as on Android.
     */
    fun playNext(items: List<TrackItem>) = queue(items, next = true)

    /** Add to queue: after the songs already added (Next in queue), before the rest of the album or playlist. */
    fun addToQueue(items: List<TrackItem>) = queue(items, next = false)

    fun playNext(item: TrackItem) = playNext(listOf(item))

    fun addToQueue(item: TrackItem) = addToQueue(listOf(item))

    private fun queue(items: List<TrackItem>, next: Boolean) {
        if (items.isEmpty()) return
        items.forEach { queueItems[it.key] = it }
        if (next) player.playNext(items.map { it.track }) else player.addToQueue(items.map { it.track })
        scope.launch {
            val n = items.size
            showSnack(
                org.jetbrains.compose.resources.getPluralString(
                    if (next) Res.plurals.queue_play_next_count else Res.plurals.queue_added, n, n,
                ),
            )
        }
    }

    /** An album's, playlist's or artist's songs, Play next or Add to queue (Android's detail menu). */
    suspend fun queueItem(item: com.gpo.yoin.desktop.data.LibraryItem, next: Boolean) {
        val tracks = tracksOf(item)
        if (tracks.isNotEmpty()) queue(tracks, next)
    }

    // ------------------------------------------------------------- detail pages (YOI-61 phase 2)


    /**
     * The read of an album / playlist ([com.gpo.yoin.desktop.data.TrackCollection]) or artist
     * ([com.gpo.yoin.desktop.data.ArtistPage]) page: kept, under way, or started now. [refresh] reads a kept one again.
     */
    fun <T : Any> loadDetail(kind: com.gpo.yoin.desktop.data.ItemKind, id: String, refresh: Boolean = false): kotlinx.coroutines.Deferred<T> {
        val lib = library.value ?: throw IllegalStateException("no library")
        return details.load(com.gpo.yoin.desktop.data.DetailCache.Key(kind, id), refresh) {
            @Suppress("UNCHECKED_CAST")
            when (kind) {
                com.gpo.yoin.desktop.data.ItemKind.ALBUM -> lib.album(id)
                com.gpo.yoin.desktop.data.ItemKind.PLAYLIST -> lib.playlist(id)
                com.gpo.yoin.desktop.data.ItemKind.ARTIST -> lib.artist(id)
                com.gpo.yoin.desktop.data.ItemKind.SONG -> throw IllegalArgumentException("a song has no page")
            } as T
        }
    }

    init {
        // The latency probe's navigation run starts each round cold (development only).
        LatencyProbe.resetCaches = {
            details.clear()
            keptHome = null
            keptHomeEchoes = null
            keptMemoryLedger = null
        }
    }

    /** Cards and rail rows read their page (plus cover bitmap & seed) while the pointer rests on them ([HoverPrefetch]). */
    val hoverPrefetch = HoverPrefetch(
        scope,
        wanted = { item ->
            item.kind != com.gpo.yoin.desktop.data.ItemKind.SONG && library.value?.source == item.source &&
                !details.has(com.gpo.yoin.desktop.data.DetailCache.Key(item.kind, item.id))
        },
        prefetch = { item ->
            details.rememberItem(item)
            com.gpo.yoin.desktop.image.CoverImages.prefetch(item.coverUrl, sizePx = 512, withSeed = true)
            loadDetail<Any>(item.kind, item.id).await()
        },
        lastScrollAt = { ScrollActivity.lastAt },
    )

    /** Go to a song's album, its head drawn at once from the song (title, artist, cover) while the page loads. */
    fun openAlbumOf(item: TrackItem) {
        val id = item.albumId ?: return
        val t = item.track
        t.album?.takeIf { it.isNotBlank() }?.let { title ->
            details.rememberItem(
                LibraryItem(id, com.gpo.yoin.desktop.data.ItemKind.ALBUM, t.source, title, subtitle = t.artist, coverUrl = t.coverUrl, coverRef = item.coverRef, year = item.year),
            )
        }
        nav.go(Route.Album(id, t.source, t.id))
    }

    fun open(item: com.gpo.yoin.desktop.data.LibraryItem) {
        // The page draws its head from the item at once (YOI-61 phase 2).
        details.rememberItem(item)
        // Library's Recents counts what was opened here (Android `LibraryRecents`).
        if (item.kind != com.gpo.yoin.desktop.data.ItemKind.SONG) {
            val now = clock()
            store.update { d ->
                val opens = d.libraryOpens + (item.key to now)
                d.copy(libraryOpens = if (opens.size > 300) opens.entries.sortedByDescending { it.value }.take(300).associate { it.key to it.value } else opens)
            }
        }
        when (item.kind) {
            com.gpo.yoin.desktop.data.ItemKind.ALBUM -> nav.go(Route.Album(item.id, item.source))
            com.gpo.yoin.desktop.data.ItemKind.PLAYLIST -> nav.go(Route.Playlist(item.id, item.source))
            com.gpo.yoin.desktop.data.ItemKind.ARTIST -> nav.go(Route.Artist(item.id, item.source))
            com.gpo.yoin.desktop.data.ItemKind.SONG -> Unit
        }
    }

    /** Play an album, playlist or artist from the start (or shuffled). */
    suspend fun playItem(item: com.gpo.yoin.desktop.data.LibraryItem, shuffle: Boolean = false) {
        val tracks = tracksOf(item)
        val from = when (item.kind) {
            com.gpo.yoin.desktop.data.ItemKind.ALBUM -> PlayContext.Album(item.id)
            com.gpo.yoin.desktop.data.ItemKind.PLAYLIST -> PlayContext.Playlist(item.id)
            else -> null
        }
        if (shuffle) play(tracks.shuffled()) else play(tracks, 0, from)
        // An artist's songs: "Next from: <artist>" as on Android (no Spotify context for them).
        if (item.kind == com.gpo.yoin.desktop.data.ItemKind.ARTIST && tracks.isNotEmpty()) {
            queueFrom = com.gpo.yoin.desktop.shell.QueueFrom(item.title, tracks.mapTo(HashSet()) { it.track.id })
        }
    }

    /** An album's, playlist's or artist's songs (the menus' Add to playlist ›). */
    suspend fun tracksFor(item: com.gpo.yoin.desktop.data.LibraryItem): List<TrackItem> = tracksOf(item)

    private suspend fun tracksOf(item: com.gpo.yoin.desktop.data.LibraryItem): List<TrackItem> {
        if (library.value == null) return emptyList()
        // Through the page cache (YOI-61 phase 2): a page read this session (or hovered) plays at once; a stale one is
        // read again first, so Play never starts an old list.
        suspend fun <T : Any> read(kind: com.gpo.yoin.desktop.data.ItemKind, id: String): T =
            loadDetail<T>(kind, id, refresh = details.isStale(com.gpo.yoin.desktop.data.DetailCache.Key(kind, id))).await()
        return runCatching {
            when (item.kind) {
                com.gpo.yoin.desktop.data.ItemKind.ALBUM -> read<com.gpo.yoin.desktop.data.TrackCollection>(item.kind, item.id).tracks
                com.gpo.yoin.desktop.data.ItemKind.PLAYLIST -> read<com.gpo.yoin.desktop.data.TrackCollection>(item.kind, item.id).tracks
                com.gpo.yoin.desktop.data.ItemKind.ARTIST -> read<com.gpo.yoin.desktop.data.ArtistPage>(item.kind, item.id).let { a ->
                    a.topTracks.ifEmpty {
                        a.albums.firstOrNull()?.let { read<com.gpo.yoin.desktop.data.TrackCollection>(com.gpo.yoin.desktop.data.ItemKind.ALBUM, it.id).tracks }.orEmpty()
                    }
                }
                com.gpo.yoin.desktop.data.ItemKind.SONG -> emptyList()
            }
        }.getOrDefault(emptyList())
    }

    fun seekBy(deltaMs: Long) {
        val s = player.state.value
        val pos = s.positionMs + if (s.isPlaying) (System.nanoTime() / 1_000_000 - s.positionSampledAtMs) else 0
        player.seekTo((pos + deltaMs).coerceAtLeast(0))
    }

    // --------------------------------------------------------------- the window

    /** ⌘B, the panel's collapse key, the rail's handle, a double-click on the gap: the panel opens or folds to the rail. */
    fun toggleLibrary() {
        if (nav.libraryFullScreen) {
            nav.setLibraryFullScreen(false)
            return
        }
        openLibrary(!libraryOpen)
    }

    fun openLibrary(open: Boolean) {
        if (libraryOpen == open) return
        libraryOpen = open
        store.settings { it.copy(railExpanded = open) }
    }

    /** The gap is being dragged: the panel follows [width] (already held to the rail or the open range). */
    fun dragLibrary(width: Float) {
        libraryDragWidth = width
    }

    /** The drag ends: under the snap the panel is the rail (its open width kept for next time), else that width, kept. */
    fun endLibraryDrag() {
        val w = libraryDragWidth ?: return
        libraryDragWidth = null
        if (w <= com.gpo.yoin.desktop.shell.ShellLayout.RAIL_COLLAPSED) {
            openLibrary(false)
        } else {
            libraryWidth = w
            libraryOpen = true
            store.settings { it.copy(railExpanded = true, libraryWidth = w) }
        }
    }

    /** The panel's full-screen key (and ⌘2): the Library fills the content area, or gives it back. */
    fun toggleLibraryFullScreen() = nav.setLibraryFullScreen(!nav.libraryFullScreen)

    /** ⌘2, View › Library: the Library full screen (the one Library: there is no Library page). */
    fun showLibrary() = nav.setLibraryFullScreen(true)

    /** The Library panel's Inbox chip: the Library full screen on its Inbox (the panel is too narrow for the scrapbook). */
    fun showInbox() {
        store.settings { it.copy(libraryFilter = com.gpo.yoin.desktop.pages.LibraryFilter.INBOX.name) }
        nav.setLibraryFullScreen(true)
    }

    /** ⌘1, the Home key, View › Home: Home — on Home under the full-screen Library, the Library steps back (no new place). */
    fun showHome() {
        if (nav.current == Route.Home) nav.setLibraryFullScreen(false) else nav.root(Route.Home)
    }

    fun togglePanel(tab: PanelTab? = null) {
        if (tab != null && panelOpen && panelTab != tab) {
            selectTab(tab)
            return
        }
        panelOpen = !panelOpen
        if (tab != null) selectTab(tab)
        store.settings { it.copy(panelOpen = panelOpen) }
    }

    /**
     * Playback › Sing: on or off for the playing song. Turning it on also brings up the Lyrics tab (Android opens its lyrics
     * page on Sing), so the capsule — the state and the vocal level — is on screen; Focus already shows it.
     */
    fun toggleSing() {
        val s = sing ?: return
        if (s.enabled) {
            s.exit()
            return
        }
        if (s.enter() && !focusMode) openPanel(PanelTab.LYRICS)
    }

    fun openPanel(tab: PanelTab) {
        selectTab(tab)
        if (!panelOpen) {
            panelOpen = true
            store.settings { it.copy(panelOpen = true) }
        }
    }

    fun selectTab(tab: PanelTab) {
        panelTab = tab
        store.settings { it.copy(panelTab = tab.name.lowercase()) }
    }

    /** The bar's Note button: open the Note tab, its field ready at the current second; words put away with the panel keep theirs. */
    fun writeNoteNow() {
        val s = player.state.value
        val pos = s.positionMs + if (s.isPlaying) (System.nanoTime() / 1_000_000 - s.positionSampledAtMs) else 0
        val putAway = !(panelOpen && panelTab == PanelTab.NOTE) && noteDraft.field.text.isNotEmpty()
        noteRequestAtMs = noteDraft.pin?.atMs?.takeIf { putAway } ?: pos
        openPanel(PanelTab.NOTE)
    }

    // --------------------------------------------------------------- the store

    /**
     * Score [item] (0…10), or clear it with null: kept locally per account and sent to the song's server
     * (Subsonic: 0–5 stars), as on Android ([TrackMarks]).
     */
    fun rate(item: TrackItem, score: Float?) {
        if (score == null) marks.clearRating(item.track) else marks.setRating(item.track, score)
    }

    fun ratingOf(item: TrackItem): Float? = store.data.value.ratings[item.key]

    /** The heart: like / unlike on Subsonic (`star` / `unstar`), add to the library on Apple Music. */
    fun toggleLike(item: TrackItem) {
        marks.toggle(item)
    }

    fun heartOf(item: TrackItem): Heart = marks.heartOf(item)

    // ------------------------------------------------------------- playlists

    private var playlistsEpochState by mutableStateOf(0)

    /** Bumped after a playlist write: playlist pages reload, and no kept playlist page is shown again ([details]). */
    var playlistsEpoch: Int
        get() = playlistsEpochState
        private set(value) {
            details.invalidate(com.gpo.yoin.desktop.data.ItemKind.PLAYLIST)
            playlistsEpochState = value
        }

    /** The library [item] belongs to, if it is the connected one. */
    private fun libraryFor(item: TrackItem): MusicLibrary? = library.value?.takeIf { it.source == item.track.source }

    /** Whether [item] can go into playlists here (Subsonic, Spotify; not Apple Music, as Android). */
    fun canAddToPlaylist(item: TrackItem): Boolean = libraryFor(item)?.playlistWrites == true

    /** Whether the connected library's playlists take songs (the album / playlist menu's Add to playlist). */
    val playlistWritesHere: Boolean get() = library.value?.playlistWrites == true

    /**
     * ⇧⌘D and the menus' Add to playlist › submenu (the heart's right-click menu too): the Add to playlist popover for [item]
     * (Android `requestAddCurrentToPlaylist`), anchored to [anchor].
     */
    fun requestAddToPlaylist(item: TrackItem, anchor: String = Anchors.HEART) {
        if (canAddToPlaylist(item)) {
            menu = null
            popover = Popover.AddToPlaylist(PlaylistTarget.of(item), anchor)
        }
    }

    /** The playlists the user may add to, most recently changed first when the service tells (Android `fetchWritablePlaylists`). */
    suspend fun writablePlaylists(source: com.gpo.yoin.desktop.player.DesktopSource): List<LibraryItem> {
        val lib = library.value?.takeIf { it.source == source } ?: return emptyList()
        val all = lib.writablePlaylists()
        // :shared's Recent order (Android's PlaylistPickerSheet): newest change first, the undated after in the service's order.
        val picker = all.mapIndexed { i, p ->
            PickerPlaylist(
                id = p.id, name = p.title, libraryIndex = i,
                updatedAtMs = p.updatedAt?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() },
            )
        }
        if (!PlaylistPickerOrder.hasTimes(picker)) return all
        return PlaylistPickerOrder.sort(picker, PlaylistPickerSort.Recent).map { all[it.libraryIndex] }
    }

    suspend fun writablePlaylists(item: TrackItem): List<LibraryItem> = writablePlaylists(item.track.source)

    /** The ids of [playlists] that hold [item] now (the popover's checks); read a few at a time, unknown ones left out. */
    suspend fun playlistsHolding(item: TrackItem, playlists: List<LibraryItem>): Set<String> {
        val lib = libraryFor(item) ?: return emptySet()
        val gate = kotlinx.coroutines.sync.Semaphore(4)
        return kotlinx.coroutines.coroutineScope {
            playlists.map { p ->
                async {
                    gate.acquire()
                    try {
                        p.id.takeIf { runCatching { lib.playlistContains(p.id, item.track.id) }.getOrDefault(false) }
                    } finally {
                        gate.release()
                    }
                }
            }.mapNotNull { it.await() }.toSet()
        }
    }

    /** One staged change from the playlist popover. */
    sealed interface PlaylistEdit {
        data class Add(val playlist: LibraryItem) : PlaylistEdit
        data class Remove(val playlist: LibraryItem) : PlaylistEdit
        data class Create(val name: String) : PlaylistEdit
    }

    /**
     * Commits the popover's staged changes for [items] (Done, ⌘↩ or a click outside it): adds, removals, new playlists
     * (created, then filled, as Android) and Liked Songs ([like]: the heart's new state, null = unchanged). One toast
     * says how it went, with Undo for what went through (removes what was added — the last copy —, adds back what was
     * removed, deletes a playlist just made, flips the heart back).
     */
    fun commitPlaylistEdits(items: List<TrackItem>, edits: List<PlaylistEdit>, like: Boolean? = null, coverUrl: String? = null) {
        val first = items.firstOrNull() ?: return
        val lib = libraryFor(first) ?: return
        val ids = items.map { it.track.id }
        scope.launch {
            suspend fun s(r: org.jetbrains.compose.resources.StringResource, vararg a: Any) = org.jetbrains.compose.resources.getString(r, *a)
            val undo = mutableListOf<suspend () -> Unit>()
            val added = mutableListOf<Pair<String, String?>>()
            val removed = mutableListOf<Pair<String, String?>>()
            var failure: String? = null
            for (e in edits) {
                val r = runCatching {
                    when (e) {
                        is PlaylistEdit.Add -> {
                            lib.addToPlaylist(e.playlist.id, ids)
                            added += e.playlist.title to e.playlist.coverUrl
                            undo += { lib.removeFromPlaylist(e.playlist.id, ids, lastCopyOnly = true) }
                        }
                        is PlaylistEdit.Remove -> {
                            lib.removeFromPlaylist(e.playlist.id, ids)
                            removed += e.playlist.title to e.playlist.coverUrl
                            undo += { lib.addToPlaylist(e.playlist.id, ids) }
                        }
                        is PlaylistEdit.Create -> {
                            val id = lib.createPlaylist(e.name.trim(), ids)
                            added += e.name.trim() to null
                            undo += { lib.deletePlaylist(id) }
                        }
                    }
                }
                r.exceptionOrNull()?.let { t ->
                    if (t is kotlinx.coroutines.CancellationException) throw t
                    if (failure == null) {
                        failure = when (e) {
                            is PlaylistEdit.Add -> s(Res.string.playlist_couldnt_add_to, e.playlist.title)
                            is PlaylistEdit.Remove -> s(Res.string.playlist_couldnt_remove_from, e.playlist.title)
                            is PlaylistEdit.Create -> if (t is com.gpo.yoin.desktop.data.PlaylistCreatedButNotFilled) {
                                s(Res.string.playlist_created_but_failed, e.name.trim())
                            } else {
                                s(Res.string.playlist_couldnt_create, e.name.trim())
                            }
                        }
                    }
                }
            }
            if (like != null && items.size == 1 && heartOf(first).on != like) {
                marks.toggle(first)
                val liked = s(Res.string.playlist_liked_songs)
                if (like) added += liked to null else removed += liked to null
                undo += { marks.toggle(first) }
            }
            if (added.isNotEmpty() || removed.isNotEmpty()) playlistsEpoch++
            failure?.let { showSnack(it) }
            // The line after Done: :shared's rule, the same as Android's PlaylistPickerSheet.
            val text = when (val summary = PlaylistEditSummary.of(added.map { it.first }, removed.map { it.first })) {
                null -> null
                is PlaylistEditSummary.Added ->
                    if (summary.more == 0) s(Res.string.playlist_added_to, summary.first) else s(Res.string.playlist_added_to_more, summary.first, summary.more)
                is PlaylistEditSummary.Removed ->
                    if (summary.more == 0) s(Res.string.playlist_removed_from, summary.first) else s(Res.string.playlist_removed_from_more, summary.first, summary.more)
                is PlaylistEditSummary.Updated -> s(Res.string.playlist_updated_n, summary.count)
            } ?: return@launch
            val undone = s(Res.string.playlist_undone)
            showSnack(text, s(Res.string.snack_undo), coverUrl = (added + removed).firstNotNullOfOrNull { it.second } ?: coverUrl ?: first.track.coverUrl) {
                scope.launch {
                    undo.asReversed().forEach { u -> runCatching { u() }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it } }
                    playlistsEpoch++
                    showSnack(undone)
                }
            }
        }
    }

    // ------------------------------------------------- links and playlist editing (Mac 0.8 WP12)

    /** The connected library, when [source] is its service. */
    private fun libraryOf(source: com.gpo.yoin.desktop.player.DesktopSource): MusicLibrary? = library.value?.takeIf { it.source == source }

    /** Where Open in … goes for it (Spotify, Apple Music), or null (Android `openInLabel`). */
    fun webService(kind: com.gpo.yoin.desktop.data.ItemKind, id: String, source: com.gpo.yoin.desktop.player.DesktopSource): com.gpo.yoin.desktop.data.WebService? =
        libraryOf(source)?.webService(kind, id)

    /** Whether Copy link has a link to copy: the service's page, or a share the server makes (Subsonic). */
    fun canCopyLink(kind: com.gpo.yoin.desktop.data.ItemKind, id: String, source: com.gpo.yoin.desktop.player.DesktopSource): Boolean =
        libraryOf(source)?.let { it.webService(kind, id) != null || it.canShareLink(kind) } == true

    /** A Copy link under way (Android ignores a second tap while a share link is being made). */
    @Volatile
    private var linking = false

    /**
     * Copy link (Android's Share, as the Mac's clipboard): the service's page (Spotify, Apple Music), or a share made on
     * the server, named [title] (Subsonic `createShare`; each copy makes a new one). "Link copied"; when the server
     * refuses, the name is copied instead with Android's notice.
     */
    fun copyLink(kind: com.gpo.yoin.desktop.data.ItemKind, id: String, source: com.gpo.yoin.desktop.player.DesktopSource, title: String) {
        val lib = libraryOf(source) ?: return
        if (linking) return
        linking = true
        scope.launch {
            suspend fun s(r: org.jetbrains.compose.resources.StringResource) = org.jetbrains.compose.resources.getString(r)
            try {
                val page = if (lib.webService(kind, id) != null) runCatching { lib.webUrl(kind, id) }.getOrNull() else null
                val link = page ?: if (lib.canShareLink(kind)) {
                    try {
                        lib.createShareLink(kind, id, title)
                    } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        CrashLog.warn("share", "createShare failed: ${e::class.java.simpleName}")
                        null
                    }
                } else {
                    null
                }
                if (link != null) {
                    copyText(link)
                    showSnack(s(Res.string.link_copied))
                } else {
                    copyText(title)
                    showSnack(s(Res.string.link_failed))
                }
            } finally {
                linking = false
            }
        }
    }

    /** A service's or a share's web page (an Inbox link entry's Open link), the app when it's there. */
    fun openWebPage(url: String) = openExternal(url)

    /** Open in Spotify / Apple Music: the item's page on the service (the app when it's there). */
    fun openIn(kind: com.gpo.yoin.desktop.data.ItemKind, id: String, source: com.gpo.yoin.desktop.player.DesktopSource) {
        val lib = libraryOf(source) ?: return
        scope.launch {
            val url = runCatching { lib.webUrl(kind, id) }.getOrNull() ?: return@launch
            openExternal(url)
        }
    }

    /** The item's page on its service (Spotify, Apple Music), or null; song.link is built on it (share/SharePopover). */
    suspend fun webUrlOf(kind: com.gpo.yoin.desktop.data.ItemKind, id: String, source: com.gpo.yoin.desktop.player.DesktopSource): String? {
        val lib = libraryOf(source)?.takeIf { it.webService(kind, id) != null } ?: return null
        return runCatching { lib.webUrl(kind, id) }.getOrNull()
    }

    /** Titles renamed this session (the page shows the new name at once; Android's optimistic rename). */
    val renamedPlaylists = androidx.compose.runtime.mutableStateMapOf<String, String>()

    /** Playlists being deleted or deleted: hidden from the lists at once (Android `PlaylistDeletions`). */
    val hiddenPlaylists = androidx.compose.runtime.mutableStateListOf<String>()

    /** Rows taken out of a playlist page and not yet read back (playlist id → row indexes), hidden at once. */
    val hiddenPlaylistRows = androidx.compose.runtime.mutableStateMapOf<String, Set<Int>>()

    /** [item] as shown now (its new name while a rename is in). */
    fun shownPlaylist(item: LibraryItem): LibraryItem = renamedPlaylists[item.id]?.let { item.copy(title = it) } ?: item

    /** Rename… (the playlist menu, the page's ⋯): the popover with the name field, under the page title or the menu. */
    fun requestRenamePlaylist(item: LibraryItem, anchor: String = Anchors.PAGE_TITLE) {
        if (!item.editable) return
        menu = null
        popover = Popover.RenamePlaylist(shownPlaylist(item), anchor)
    }

    /**
     * Android `PlaylistDetailViewModel.rename`: the new name shows at once; "Renamed" when the service took it, else the
     * old name comes back with "Couldn't rename playlist". Dropped when the account changed meanwhile.
     */
    fun renamePlaylist(item: LibraryItem, name: String) {
        val newName = name.trim()
        val before = shownPlaylist(item).title
        if (newName.isEmpty() || newName == before) return
        val lib = libraryOf(item.source) ?: return
        val hadOverride = renamedPlaylists[item.id]
        renamedPlaylists[item.id] = newName
        scope.launch {
            suspend fun s(r: org.jetbrains.compose.resources.StringResource) = org.jetbrains.compose.resources.getString(r)
            val ok = runCatching { lib.renamePlaylist(item.id, newName) }.isSuccess
            if (library.value !== lib) return@launch
            if (ok) {
                libraryFeed.editPlaylists { list -> list.map { if (it.id == item.id) it.copy(title = newName) else it } }
                playlistsEpoch++
                showSnack(s(Res.string.playlist_renamed))
            } else {
                if (hadOverride != null) renamedPlaylists[item.id] = hadOverride else renamedPlaylists.remove(item.id)
                showSnack(s(Res.string.playlist_rename_failed))
            }
        }
    }

    /** Delete playlist… : Android's confirm (“Delete playlist?”, the name, Delete in the error colour), then [deletePlaylist]. */
    fun requestDeletePlaylist(item: LibraryItem) {
        if (!item.editable) return
        val shown = shownPlaylist(item)
        scope.launch {
            suspend fun s(r: org.jetbrains.compose.resources.StringResource, vararg a: Any) = org.jetbrains.compose.resources.getString(r, *a)
            dialog = ConfirmSpec(
                title = s(Res.string.playlist_delete_title),
                body = s(Res.string.playlist_delete_body, shown.title),
                confirm = s(Res.string.playlist_delete),
                cancel = s(Res.string.dialog_cancel),
                icon = com.gpo.yoin.symbols.YoinSymbols.Delete,
                objectTitle = shown.title,
                objectSubtitle = shown.songCount?.let { s(Res.string.playlist_song_count, it) },
                objectCover = shown.coverUrl,
                objectLetterName = shown.letterName,
                onConfirm = { deletePlaylist(item) },
            )
        }
    }

    /**
     * Android `PlaylistDeletions`: the page closes at once and the playlist leaves the lists while the request runs;
     * "Playlist deleted", or it comes back with "Couldn't delete playlist". Spotify unfollows it (Android's delete).
     */
    fun deletePlaylist(item: LibraryItem) {
        val lib = libraryOf(item.source) ?: return
        (nav.current as? Route.Playlist)?.takeIf { it.id == item.id }?.let { if (!nav.back()) nav.root(Route.Home) }
        if (item.id !in hiddenPlaylists) hiddenPlaylists += item.id
        scope.launch {
            suspend fun s(r: org.jetbrains.compose.resources.StringResource) = org.jetbrains.compose.resources.getString(r)
            val ok = runCatching { lib.deletePlaylist(item.id) }.isSuccess
            if (library.value !== lib) return@launch
            if (ok) {
                libraryFeed.editPlaylists { list -> list.filterNot { it.id == item.id } }
                playlistsEpoch++
                showSnack(s(Res.string.playlist_deleted))
            } else {
                hiddenPlaylists -= item.id
                showSnack(s(Res.string.playlist_delete_failed))
            }
        }
    }

    /**
     * Remove from playlist (the playlist page's track menu, Android's TrackMenu row): the row leaves at once, the page
     * reads the playlist again; "Removed from <playlist>" with Undo (the song goes back where it was), or the row comes
     * back with "Couldn't remove track". Keyed by row, so one copy of a song listed twice goes.
     */
    fun removeFromPlaylist(playlist: LibraryItem, index: Int, item: TrackItem) {
        val lib = libraryOf(playlist.source) ?: return
        if (!playlist.editable) return
        hiddenPlaylistRows[playlist.id] = hiddenPlaylistRows[playlist.id].orEmpty() + index
        scope.launch {
            suspend fun s(r: org.jetbrains.compose.resources.StringResource, vararg a: Any) = org.jetbrains.compose.resources.getString(r, *a)
            val position = try {
                lib.removePlaylistRow(playlist.id, index, item.track.id)
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (library.value !== lib) return@launch
            if (position == null) {
                hiddenPlaylistRows[playlist.id] = hiddenPlaylistRows[playlist.id].orEmpty() - index
                showSnack(s(Res.string.playlist_remove_failed))
                return@launch
            }
            playlistsEpoch++
            val title = shownPlaylist(playlist).title
            val text = s(Res.string.playlist_removed_from, title)
            if (position < 0) {
                showSnack(text, coverUrl = item.track.coverUrl)
                return@launch
            }
            showSnack(text, s(Res.string.snack_undo), item.track.coverUrl) {
                scope.launch {
                    val back = runCatching { lib.restorePlaylistRow(playlist.id, item.track.id, position) }.isSuccess
                    if (library.value !== lib) return@launch
                    playlistsEpoch++
                    showSnack(if (back) s(Res.string.playlist_undone) else s(Res.string.playlist_couldnt_add_to, title))
                }
            }
        }
    }

    /** The track menu's Clear score: cleared at once, Undo in the toast (no dialog: a toast can undo it). */
    fun clearScore(item: TrackItem) {
        val prev = ratingOf(item) ?: return
        rate(item, null)
        scope.launch {
            val g = org.jetbrains.compose.resources.getString(Res.string.snack_score_cleared_title, item.track.title)
            val undo = org.jetbrains.compose.resources.getString(Res.string.snack_undo)
            val restored = org.jetbrains.compose.resources.getString(Res.string.snack_rating_restored)
            showSnack(g, undo, item.track.coverUrl) { rate(item, prev); showSnack(restored) }
        }
    }

    /**
     * The album menu's Clear album scores…: loads the songs, then a confirm dialog (it spans many songs and devices);
     * confirmed, every song score goes back to unrated, with Undo in the toast.
     */
    fun requestClearAlbumScores(album: LibraryItem) {
        scope.launch {
            suspend fun s(r: org.jetbrains.compose.resources.StringResource, vararg a: Any) = org.jetbrains.compose.resources.getString(r, *a)
            val tracks = tracksOf(album)
            val rated = tracks.mapNotNull { t -> ratingOf(t)?.let { t to it } }
            if (rated.isEmpty()) {
                showSnack(s(Res.string.album_scores_none))
                return@launch
            }
            val avg = rated.map { it.second }.average()
            val facts = listOfNotNull(
                album.subtitle,
                s(Res.string.album_scores_facts, rated.size, tracks.size, com.gpo.yoin.ui.component.ratingLabel(avg.toFloat()).orEmpty()),
            ).joinToString(" · ")
            val n = rated.size
            dialog = ConfirmSpec(
                title = s(Res.string.album_scores_clear_title),
                body = org.jetbrains.compose.resources.getPluralString(Res.plurals.album_scores_clear_body, n, n),
                confirm = org.jetbrains.compose.resources.getPluralString(Res.plurals.album_scores_clear_confirm, n, n),
                cancel = s(Res.string.dialog_cancel),
                icon = com.gpo.yoin.symbols.YoinSymbols.Delete,
                objectTitle = album.title, objectSubtitle = facts, objectCover = album.coverUrl,
                onConfirm = {
                    rated.forEach { (t, _) -> rate(t, null) }
                    scope.launch {
                        val text = org.jetbrains.compose.resources.getPluralString(Res.plurals.album_scores_cleared, n, n, album.title)
                        showSnack(text, s(Res.string.snack_undo), album.coverUrl) {
                            rated.forEach { (t, v) -> rate(t, v) }
                        }
                    }
                },
            )
        }
    }

    /**
     * The store's trouble, as toasts that don't block: a damaged store.json recovered from a backup (or started empty,
     * or left untouched and read-only), and a save that failed (once per failure, not per retry).
     */
    private fun storeNotices() {
        (store.opened as? StoreOpen.Recovered)?.let { r ->
            scope.launch {
                val text = getString(
                    when {
                        r.corruptCopy == null -> Res.string.store_read_only
                        r.backup != null -> Res.string.store_restored
                        else -> Res.string.store_reset
                    },
                )
                val file = r.corruptCopy
                if (file != null) {
                    showSnack(text, action = getString(if (com.gpo.yoin.desktop.DesktopOs.isMac) Res.string.store_show_file else Res.string.store_show_file_win), holdMs = NOTICE_MS) { revealFile(file) }
                } else {
                    showSnack(text, holdMs = NOTICE_MS)
                }
            }
        }
        store.saveError.map { it != null }.distinctUntilChanged().onEach { failing ->
            if (failing && !store.readOnly) showSnack(getString(Res.string.store_save_failed), holdMs = NOTICE_MS)
        }.launchIn(scope)
    }

    private fun markMessage(event: MarkEvent) {
        scope.launch {
            val text = org.jetbrains.compose.resources.getString(
                when (event) {
                    MarkEvent.FAVORITE_SAVE_FAILED -> Res.string.heart_save_failed
                    MarkEvent.FAVORITE_REMOVE_FAILED -> Res.string.heart_remove_failed
                    MarkEvent.LIBRARY_ADDED -> Res.string.library_added
                    MarkEvent.LIBRARY_PENDING -> Res.string.library_pending
                    MarkEvent.LIBRARY_ADD_FAILED -> Res.string.library_add_failed
                },
            )
            showSnack(text)
        }
    }
    /** The Note panel's new note as written so far. */
    val noteDraft = NoteDraft()

    /** [item] at [atMs] as a note's place, under its service's account now. */
    fun notePin(item: TrackItem, atMs: Long) = NotePin(item, store.data.value.accountFor(item.track.source)?.id, atMs)

    /** A note on [item], under [accountId] (null, or an account signed out since: its service's account now). */
    fun addNote(item: TrackItem, atMs: Long?, text: String, accountId: String? = null) {
        if (text.isBlank()) return
        val d = store.data.value
        val account = accountId?.takeIf { id -> d.accounts.any { it.id == id } } ?: d.accountFor(item.track.source)?.id
        store.addNote(item.key, Note(atMs = atMs, text = text.trim(), accountId = account, title = item.track.title, artist = item.track.artist))
    }

    private val albumNoteDrafts = HashMap<String, NoteFieldState>()

    /**
     * The new album note as written so far on [album]'s scrapbook, per account and album. Words started under an account
     * signed out since go on under the one there now, as a song's do ([addNote]).
     */
    fun albumNoteDraft(album: com.gpo.yoin.desktop.data.LibraryItem): NoteFieldState {
        val d = store.data.value
        val key = "${d.accountFor(album.source)?.id}|${album.key}"
        albumNoteDrafts[key]?.takeIf { it.text.isNotEmpty() }?.let { return it }
        val left = albumNoteDrafts.entries.firstOrNull { (k, v) ->
            v.text.isNotEmpty() && k.substringAfter('|') == album.key && d.accounts.none { it.id == k.substringBefore('|') }
        }?.key
        if (left != null) albumNoteDrafts.remove(left)?.let { albumNoteDrafts[key] = it }
        return albumNoteDrafts.getOrPut(key) { NoteFieldState("") }
    }

    /** A note on a whole album (the scrapbook's paper; Android `album_notes`), under the album's service's account. */
    fun addAlbumNote(album: com.gpo.yoin.desktop.data.LibraryItem, text: String) {
        if (text.isBlank()) return
        val account = store.data.value.accountFor(album.source)
        store.addAlbumNote(album.key, Note(text = text.trim(), accountId = account?.id, title = album.title, artist = album.subtitle))
    }

    // ------------------------------------------------------------- album score and review (Mac 0.8 WP14)

    /** The album open in Rate and comment (the popover under the album page's score), or null. */
    var ratingAlbum by mutableStateOf<com.gpo.yoin.desktop.data.LibraryItem?>(null)

    /** Your score / review row for [album] (its service's account), or null. */
    fun albumRatingOf(album: com.gpo.yoin.desktop.data.LibraryItem): com.gpo.yoin.desktop.data.AlbumRatingRecord? =
        store.data.value.albumRatingOf(album.source, album.id)

    /**
     * Your score for [album] (Android `AlbumDetailViewModel.setUserRating`): 0..10 in 0.1 steps, 0 clears it; kept
     * under the album's service's account and synced with the phone (`album_rating`). Never sent to a server (Android
     * keeps album scores local; NeoDB isn't on the Mac).
     */
    fun setAlbumRating(album: com.gpo.yoin.desktop.data.LibraryItem, rating: Float) {
        val account = store.data.value.accountFor(album.source) ?: return
        store.setAlbumRating(account.id, album.source.provider(), com.gpo.yoin.desktop.data.androidAlbumId(album.source, album.id), rating, clock())
    }

    /** Your review of [album] (Android `setAlbumReview`, when Rate and comment closes with changed words): blank = none. */
    fun setAlbumReview(album: com.gpo.yoin.desktop.data.LibraryItem, review: String?) {
        val account = store.data.value.accountFor(album.source) ?: return
        store.setAlbumReview(account.id, album.source.provider(), com.gpo.yoin.desktop.data.androidAlbumId(album.source, album.id), review, clock())
    }

    /** The note open in an editor: one at a time, in one place ([editingIn]) even when both show it. */
    var editingNote by mutableStateOf<NoteRef?>(null)

    /** Where [editingNote] is open: the Note panel or the album scrapbook. */
    var editingIn by mutableStateOf(NotePlace.PANEL)

    /** Notes' unsaved words by note id: they survive a song change, the panel closing and another note's card opening. */
    private val noteEdits = java.util.concurrent.ConcurrentHashMap<String, NoteEditDraft>()

    init {
        scope.launch {
            var before = store.data.value
            store.data.collect { now ->
                if (noteEdits.isNotEmpty() && (now.notes !== before.notes || now.albumNotes !== before.albumNotes)) keepEditsOfDeleted(before, now)
                before = now
            }
        }
    }

    /** Notes deleted on the phone while their cards hold unsaved words: those words become a note of their own in the same place. */
    private fun keepEditsOfDeleted(before: StoreData, now: StoreData) {
        fun StoreData.place(id: String): Triple<Boolean, String, Note>? = listOf(false to notes, true to albumNotes).firstNotNullOfOrNull { (album, all) ->
            all.firstNotNullOfOrNull { (key, list) -> list.firstOrNull { it.id == id }?.let { Triple(album, key, it) } }
        }
        noteEdits.forEach { (id, draft) ->
            if (!draft.changed || now.place(id) != null) return@forEach
            val (album, key, gone) = before.place(id) ?: return@forEach
            // Closed here meanwhile (Delete, Done): nothing to keep.
            if (!noteEdits.remove(id, draft)) return@forEach
            val mine = draft.field.text.trim()
            val open = editingNote?.takeIf { it.id == id }
            // Nothing new written: the note stays deleted.
            if (mine.isEmpty() || mine == draft.saved.trim() || mine == gone.text.trim()) {
                if (open != null) editingNote = null
                return@forEach
            }
            val note = Note(atMs = gone.atMs, text = mine, accountId = gone.accountId, title = gone.title, artist = gone.artist)
            if (album) store.addAlbumNote(key, note) else store.addNote(key, note)
            // Still being written: its card stays open on the new note, under the key it was opened with (a linked album's).
            if (open != null) startEditing(open.copy(id = note.id), editingIn)
        }
    }

    /** [ref]'s words in its card: the ones left unsaved, else [text] as stored. */
    fun noteEdit(ref: NoteRef, text: String): NoteEditDraft =
        noteEdits[ref.id]?.takeIf { it.changed || it.saved == text } ?: NoteEditDraft(text).also { noteEdits[ref.id] = it }

    /**
     * Done (or, with [atMs], Align to now) on [ref]'s card: [text] takes the place of the words the card was opened with.
     * Words changed elsewhere meanwhile (the phone, by cloud sync) stay, and [text] becomes a second note beside them.
     */
    fun finishEditing(ref: NoteRef, draft: NoteEditDraft, text: String, atMs: Long? = null) {
        val d = store.data.value
        val found = (if (ref.album) d.albumNotes else d.notes).firstNotNullOfOrNull { (key, notes) ->
            notes.firstOrNull { it.id == ref.id }?.let { key to it }
        }
        if (found == null) {
            // Deleted on the phone this moment: the words are left to keepEditsOfDeleted.
            if (editingNote == ref) editingNote = null
            return
        }
        val (key, now) = found
        val mine = text.trim()
        stopEditing(ref)
        when {
            now.text == draft.saved -> if (atMs != null) editNote(ref, text.ifBlank { now.text }, atMs) else if (mine != now.text.trim()) editNote(ref, text)
            // Nothing written here: the newer words stand.
            mine.isEmpty() || mine == draft.saved.trim() || mine == now.text.trim() -> if (atMs != null) editNote(ref, now.text, atMs)
            else -> {
                val second = Note(atMs = atMs ?: now.atMs, text = mine, accountId = now.accountId, title = now.title, artist = now.artist)
                if (ref.album) store.addAlbumNote(key, second) else store.addNote(key, second)
            }
        }
    }

    /** A to-do ticked on [ref]'s note while its card is put away with unsaved words: those get the tick too. */
    fun rebaseEdit(ref: NoteRef, from: String, line: Int, to: String) {
        noteEdits[ref.id]?.takeIf { it.saved == from }?.let { noteEdits[ref.id] = it.ticked(line, to) }
    }

    /** [ref]'s card closes for good (Done, Cancel, Align to now): nothing unsaved is kept. */
    fun stopEditing(ref: NoteRef) {
        noteEdits.remove(ref.id)
        if (editingNote == ref) editingNote = null
    }

    /** Opens [ref]'s note card in [place] (closing any other). */
    fun startEditing(ref: NoteRef, place: NotePlace) {
        noteEdits[ref.id]?.takeFocus = true
        editingIn = place
        editingNote = ref
    }

    /**
     * New words for a note (Android `editNoteById` / `editAlbumNoteById`): trimmed, `updatedAt` now so cloud sync
     * carries the edit to the phone; [atMs] re-files a song note at that second (Align to now). Blank words delete it,
     * with Undo, as Android's emptied note.
     */
    fun editNote(ref: NoteRef, text: String, atMs: Long? = null) {
        val change = if (ref.album) store.editAlbumNote(ref.key, ref.id, text) else store.editNote(ref.key, ref.id, text, atMs)
        if (change?.deleted == true) noteDeleted(ref.copy(key = change.key ?: ref.key), change.before)
    }

    /** A song note re-filed at the playhead's second (Align to now), its words kept. */
    fun alignNoteToNow(ref: NoteRef) {
        // A linked album copy's note shown here lives under its own song (pages/AlbumLinks.kt).
        val note = store.data.value.notes.values.asSequence().flatten().firstOrNull { it.id == ref.id } ?: return
        store.editNote(ref.key, ref.id, note.text, atMs = positionNow() / 1_000L * 1_000L)
    }

    /** Deletes a note (cloud sync sends a tombstone, as Android's delete) and offers Undo in a toast. */
    fun deleteNote(ref: NoteRef) {
        stopEditing(ref)
        val change = if (ref.album) store.deleteAlbumNote(ref.key, ref.id) else store.deleteNote(ref.key, ref.id)
        change?.let { noteDeleted(ref.copy(key = it.key ?: ref.key), it.before) }
    }

    private fun noteDeleted(ref: NoteRef, before: Note) {
        scope.launch {
            val text = getString(if (ref.album) Res.string.note_sticky_deleted else Res.string.note_deleted)
            showSnack(text, getString(Res.string.snack_undo)) {
                // Android `restoreNote`: stamped newer than the delete, so it beats a tombstone already in the cloud.
                if (ref.album) store.restoreAlbumNote(ref.key, before) else store.restoreNote(ref.key, before)
            }
        }
    }

    // ---------------------------------------------------------------- accounts

    /**
     * Sign in to a Subsonic / Navidrome server: ping with the password, keep only the token pair
     * (Keychain), make it the active account. Returns null on success, else a reason for the form.
     */
    suspend fun signInSubsonic(serverUrl: String, username: String, password: String, reuseId: String? = null): String? {
        val url = serverUrl.trim().trimEnd('/').let { if (it.startsWith("http")) it else "https://$it" }
        val client = SubsonicClient(url, username.trim(), password)
        return try {
            val info = client.ping()
            // The same account signed in again ([reuseId], or this user on this server) keeps its id: its scores are keyed by it.
            val id = reuseId ?: store.data.value.subsonicAccount(url, username)?.id ?: ("subsonic-" + UUID.randomUUID().toString().take(8))
            if (!secrets.put(id, SubsonicSecret(client.token, client.salt).encode())) {
                client.close()
                return "keychain"
            }
            val server = info.type?.replaceFirstChar { it.uppercase() } ?: "Subsonic"
            val before = store.data.value.accounts.firstOrNull { it.id == id }
            // An account from before the time was kept stays without one (cloud sync reads that as the oldest).
            val created = if (before != null) before.createdAt else System.currentTimeMillis()
            val account = Account(id, AccountKind.SUBSONIC, "$server · ${username.trim()}", url, username.trim(), createdAt = created)
            store.update { d ->
                val known = d.accounts.any { it.id == id }
                d.copy(accounts = if (known) d.accounts.map { if (it.id == id) account else it } else d.accounts + account, activeAccountId = id)
            }
            client.close()
            // Its lists in memory carry the last sign-in's address and token.
            libraryCache.dropMemory(id)
            connectActiveAccount()
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: com.gpo.yoin.shared.data.subsonic.SubsonicException) {
            client.close()
            if (e.isAuthFailure) "credentials" else "unreachable"
        } catch (e: Throwable) {
            client.close()
            "unreachable"
        }
    }

    /**
     * Sign in to Spotify with the user's own Client ID (Android's service setup): the browser opens Spotify's page,
     * the `yoin://auth/spotify/callback` it comes back on ([handleOpenUri]) brings the code, the tokens go to the
     * Keychain. [reuseId]: the same account signed in again. Null on success, else a message for the sheet; "" when
     * the user cancelled.
     */
    suspend fun signInSpotify(clientId: String, reuseId: String? = null): String? {
        val id = clientId.trim()
        store.settings { it.copy(spotifyClientId = id) }
        return when (val r = spotifySignIn.signIn(id)) {
            SpotifySignIn.Result.Cancelled -> ""
            is SpotifySignIn.Result.Failed -> r.message
            is SpotifySignIn.Result.Success -> {
                val accountId = reuseId
                    ?: store.data.value.accounts.firstOrNull { it.kind == AccountKind.SPOTIFY && it.username == r.me.id }?.id
                    ?: ("spotify-" + UUID.randomUUID().toString().take(8))
                if (!secrets.put(accountId, r.tokens.encode())) return "keychain"
                val label = "Spotify · " + (r.me.displayName?.takeIf(String::isNotBlank) ?: r.me.id)
                val created = store.data.value.accounts.firstOrNull { it.id == accountId }?.createdAt ?: System.currentTimeMillis()
                val account = Account(accountId, AccountKind.SPOTIFY, label, username = r.me.id, plan = r.me.product, createdAt = created)
                store.update { it.copy(accounts = it.accounts.filterNot { a -> a.id == accountId } + account, activeAccountId = accountId) }
                connectActiveAccount()
                null
            }
        }
    }

    /**
     * A URL macOS handed the app (the URL-scheme handler in Main): Spotify's `yoin://auth/spotify/callback`, or Google's
     * `com.googleusercontent.apps.…:/oauthredirect` for cloud sync. True when it was used.
     */
    fun handleOpenUri(uri: String): Boolean = cloudSync?.handleCallback(uri) == true || spotifySignIn.handleCallback(uri)

    /**
     * Open Spotify (the user clicked it: no device to play on). Opens the Spotify app, then looks for its device and
     * plays the song that was waiting, as Android's "Open it, come back, and this song plays".
     */
    fun openSpotify() {
        spotifyPlayer?.wakeSpotify(launchSpotify)
    }

    /** Settings' "Play through Spotify in the background" (Mac only): null on Windows or without the Swift library. */
    val spotifyBackground: com.gpo.yoin.desktop.spotify.SpotifyBackground?
        get() = spotifyPlayer?.background?.takeIf { it.supported }

    fun setSpotifyBackground(on: Boolean) {
        store.settings { it.copy(spotifyBackground = on) }
        if (!on) spotifyPlayer?.background?.stopHiding()
    }

    /** Spotify's download page (Settings, when the Spotify app isn't installed) — only on that click. */
    fun getSpotify() = openUrl(SPOTIFY_DOWNLOAD_URL)

    /**
     * Devices › This Mac when the Spotify app isn't a device yet: with background playback on, Spotify starts hidden
     * and plays here; otherwise Open Spotify as before.
     */
    fun playOnThisMac() {
        if (spotifyPlayer?.playOnThisMac() != true) openSpotify()
    }

    private fun spotifyMessage(event: SpotifyEvent) {
        scope.launch {
            suspend fun s(r: org.jetbrains.compose.resources.StringResource) = org.jetbrains.compose.resources.getString(r)
            when (event) {
                SpotifyEvent.PREMIUM_REQUIRED -> showSnack(s(Res.string.spotify_premium_required))
                SpotifyEvent.NO_DEVICE -> showSnack(s(Res.string.spotify_no_device), s(Res.string.spotify_open)) { openSpotify() }
                SpotifyEvent.PICK_DEVICE -> showSnack(s(Res.string.spotify_pick_device), s(Res.string.bar_devices)) { togglePopover(Popover.Devices()) }
                SpotifyEvent.BUSY -> showSnack(s(Res.string.spotify_busy))
                SpotifyEvent.RECONNECT -> showSnack(s(Res.string.spotify_reconnect), s(Res.string.settings)) { nav.go(Route.Settings) }
                SpotifyEvent.DEVICES_NEED_SCOPE -> showSnack(s(Res.string.spotify_devices_permission))
                SpotifyEvent.UNAVAILABLE -> showSnack(s(Res.string.spotify_unavailable))
                SpotifyEvent.STARTING_IN_BACKGROUND -> showSnack(s(Res.string.spotify_starting_background))
                SpotifyEvent.BACKGROUND_FAILED -> showSnack(s(Res.string.spotify_background_failed), s(Res.string.spotify_open)) { openSpotify() }
            }
        }
    }

    fun addAppleMusic() {
        if (store.data.value.accounts.any { it.kind == AccountKind.APPLE_MUSIC }) return
        val account = Account("applemusic", AccountKind.APPLE_MUSIC, "Apple Music", createdAt = System.currentTimeMillis())
        store.update { it.copy(accounts = it.accounts + account, activeAccountId = account.id) }
        connectActiveAccount()
    }

    fun switchAccount(id: String) {
        store.update { it.copy(activeAccountId = id) }
        connectActiveAccount()
        nav.root(Route.Home)
    }

    fun signOut(id: String) {
        secrets.delete(id)
        libraryFeed.forget(id)
        store.update { d ->
            val rest = d.accounts.filterNot { it.id == id }
            d.copy(accounts = rest, activeAccountId = if (d.activeAccountId == id) rest.firstOrNull()?.id else d.activeAccountId)
        }
        connectActiveAccount()
    }

    /** ⌘F / View › Search: the search page with the field focused. */
    fun startSearch() {
        search(searchQuery)
        searchFocusWanted = !runCatching { searchFocus.requestFocus(androidx.compose.ui.focus.FocusDirection.Enter) }.getOrDefault(false)
    }

    private var serviceSearch: com.gpo.yoin.desktop.pages.ServiceSearch? = null

    /** What [library]'s service found for [query], as Search left it (Back from a result), else a new search. */
    internal fun serviceSearch(library: MusicLibrary?, query: String): com.gpo.yoin.desktop.pages.ServiceSearch =
        serviceSearch?.takeIf { it.library === library && it.answer?.query == query }
            ?: com.gpo.yoin.desktop.pages.ServiceSearch(library).also { serviceSearch = it }

    fun search(query: String) {
        searchQuery = query
        nav.go(Route.Search(query))
    }

    fun reload() {
        details.clear()
        keptHome = null
        keptHomeEchoes = null
        keptMemoryLedger = null
        (library.value as? SpotifyLibrary)?.reload()
        libraryFeed.reload()
        libraryEpoch++
    }


    /**
     * A library for [account] as this computer signed in to it (null when its sign-in isn't here): the account in use's,
     * or another's for a moment (the Inbox's "In your accounts"; the caller closes it).
     */
    internal fun openLibrary(account: com.gpo.yoin.desktop.data.Account): MusicLibrary? = when (account.kind) {
        AccountKind.SUBSONIC -> {
            val secret = SubsonicSecret.decode(secrets.get(account.id))
            if (secret != null && account.serverUrl != null && account.username != null) {
                SubsonicLibrary(SubsonicClient(account.serverUrl, account.username, secret.token, secret.salt), account.label)
            } else {
                null
            }
        }
        AccountKind.APPLE_MUSIC -> appleLibrary(appleTokens, account.label)
        AccountKind.SPOTIFY -> SpotifyTokens.decode(secrets.get(account.id))?.takeIf { !account.needsReconnect }?.let { tokens ->
            val accountId = account.id
            val transport = SpotifyTransport(
                spotifyHttp, SpotifyAuthService(spotifyHttp, spotifyAuthBase), tokens,
                // Spotify rotates refresh tokens: each refresh goes back to the Keychain.
                onTokens = { fresh -> secrets.put(accountId, fresh.encode()) },
                onRevoked = {
                    store.update { d -> d.copy(accounts = d.accounts.map { if (it.id == accountId) it.copy(needsReconnect = true) else it }) }
                    spotifyMessage(SpotifyEvent.RECONNECT)
                },
            )
            SpotifyLibrary(SpotifyApi(transport, spotifyApiBase), account.label)
        }
    }

    private fun connectActiveAccount() {
        // Another account: the renderer stops (Android stops DLNA on a profile change); the new account plays here.
        dlna?.takeIf { it.isCasting && store.data.value.activeAccountId != castAccountId }?.let { cast -> scope.launch { cast.stop() } }
        castAccountId = store.data.value.activeAccountId
        _library.value?.close()
        serviceSearch = null
        connected = null
        marks.clearOnAccountSwitch()
        albumSaved.clear()
        val account = store.data.value.activeAccount
        val library = account?.let(::openLibrary)
        val spotify = library as? SpotifyLibrary
        spotifyPlayer?.let { p ->
            p.playlistOffset = { id, i -> spotify?.playlistOffset(id, i) }
            p.attach(spotify?.api)
            if (spotify == null) (player as? RoutingDesktopPlayer)?.leaveSpotify()
        }
        // Pages read under the last account (or the last sign-in of this one) are never shown again.
        details.switchAccount(account?.id?.takeIf { library != null })
        details.clear()
        keptHome = null
        keptHomeEchoes = null
        keptMemoryLedger = null
        _library.value = library
        libraryFeed.attach(account?.id?.takeIf { library != null }, library)
        if (account != null && library != null) {
            val connection = MarkConnection(account.id, library)
            connected = connection
            // Scores given while the server couldn't be reached go now (Android: at start-up), and plays heard offline.
            scope.launch { marks.syncPendingRatings() }
            scrobbler.flush()
        }
        libraryEpoch++
    }

    // ------------------------------------------------------------------ lyrics ([DesktopLyrics])

    /** Settings › Lyrics › Translate lyrics into: the stored choice, else the app language's default. */
    val translationLanguage: String
        get() = store.data.value.settings.translationLanguage?.let(com.gpo.yoin.desktop.data.TranslationLanguages::normalize)
            ?: com.gpo.yoin.desktop.data.TranslationLanguages.defaultFor(java.util.Locale.getDefault())

    /** Lyrics can be translated here: into Chinese only (the providers' own translations; the desktop has no AI). */
    val translatesLyrics: Boolean get() = com.gpo.yoin.desktop.data.TranslationLanguages.isChinese(translationLanguage)

    fun setTranslationLanguage(language: String) {
        store.settings { it.copy(translationLanguage = com.gpo.yoin.desktop.data.TranslationLanguages.normalize(language)) }
    }

    /** Translate can run: lyrics with lines, nothing fetching. */
    val canTranslate: Boolean get() = lyricTools.canTranslate

    /** The playing song's lyrics have their translation in (Translate only shows / hides it). */
    val lyricsTranslated: Boolean get() = lyricTools.translated

    /** The lyrics' Translate key, ⌘T and View › Translate Lyrics ([DesktopLyrics.translate]). */
    fun translateLyrics() = lyricTools.translate()

    /** Find lyrics… for the playing song: the popover on the lyric tools (panel or Focus), or at [anchor]. */
    fun findLyrics(anchor: String? = null) {
        val t = player.state.value.current ?: return
        val at = anchor ?: if (focusMode) Anchors.LYRICS_TOOLS_FOCUS else Anchors.LYRICS_TOOLS_PANEL
        if (!focusMode && anchor == null) openPanel(PanelTab.LYRICS)
        togglePopover(Popover.FindLyrics(itemFor(t), at))
    }

    /** Edit lyrics… for the playing song (paste or fix them by hand). */
    fun editLyrics(anchor: String? = null) {
        val t = player.state.value.current ?: return
        val at = anchor ?: if (focusMode) Anchors.LYRICS_TOOLS_FOCUS else Anchors.LYRICS_TOOLS_PANEL
        if (!focusMode && anchor == null) openPanel(PanelTab.LYRICS)
        menu = null
        popover = Popover.EditLyrics(itemFor(t), at)
    }

    /** Select Lyrics (the menu bar's): picking lines on, where the lyrics show (the panel's Lyrics tab outside Focus); off again. */
    fun selectLyrics() {
        if (lyricTools.selecting) {
            lyricTools.exitSelect()
            return
        }
        if (lyricTools.currentLines().isEmpty()) return
        if (!focusMode) openPanel(PanelTab.LYRICS)
        lyricTools.enterSelect()
    }

    companion object {
        const val MAX_TOASTS = 3

        /** How long the store's notices stay (longer than a toast: they explain something that happened to data). */
        const val NOTICE_MS = 12_000L

        /** Spotify's Mac download page (Settings › background playback, when the app isn't installed). */
        const val SPOTIFY_DOWNLOAD_URL = "https://www.spotify.com/download/mac/"
    }

    /** Shows [path] in Finder / File Explorer (Settings › Downloads and storage) — only on that click. */
    fun reveal(path: java.nio.file.Path) = revealFile(path)

    fun shutdown() {
        store.flush()
        downloads.close()
        // Quitting while a speaker plays stops it (best effort, a few seconds at most): nothing plays on without Yoin.
        dlna?.takeIf { it.isCasting }?.let { cast ->
            runCatching { kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeoutOrNull(3_000) { cast.stop() } } }
        }
        player.release()
    }
}
