package com.gpo.yoin.desktop.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.AppleMusicLibrary
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.data.Heart
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.MarkConnection
import com.gpo.yoin.desktop.data.MarkEvent
import com.gpo.yoin.desktop.data.TrackMarks
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.MusicLibrary
import com.gpo.yoin.desktop.data.Note
import com.gpo.yoin.desktop.data.PlayRecord
import com.gpo.yoin.desktop.data.SecretStore
import com.gpo.yoin.desktop.data.SubsonicLibrary
import com.gpo.yoin.desktop.data.SubsonicSecret
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.data.TrackLyrics
import com.gpo.yoin.desktop.data.snapshot
import com.gpo.yoin.desktop.data.trackKey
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
import com.gpo.yoin.shared.data.lyrics.LyricsRegistry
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.heart_remove_failed
import com.gpo.yoin.desktop.res.heart_save_failed
import com.gpo.yoin.desktop.res.library_add_failed
import com.gpo.yoin.desktop.res.library_added
import com.gpo.yoin.desktop.res.library_pending
import com.gpo.yoin.desktop.res.playlist_added_to
import com.gpo.yoin.desktop.res.playlist_couldnt_add_to
import com.gpo.yoin.desktop.res.playlist_couldnt_create
import com.gpo.yoin.desktop.res.playlist_created_but_failed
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
import com.gpo.yoin.desktop.res.bar_devices
import com.gpo.yoin.desktop.res.settings

enum class PanelTab { LYRICS, ABOUT, NOTE }

/**
 * A message over the bottom bar (prototype dkSnack): [action] (Undo) keeps it up for 5 s, a plain one
 * for 2.6 s. [id] tells two equal messages apart, so a repeat restarts the timer.
 */
data class Snack(val text: String, val action: String? = null, val onAction: (() -> Unit)? = null, val id: Long = System.nanoTime()) {
    val showMs: Long get() = if (action != null) 5_000L else 2_600L
}

/** Overlays over the whole window. */
sealed interface Overlay {
    data object Shortcuts : Overlay
    data object EditHome : Overlay
    data object Queue : Overlay
    data object Devices : Overlay

    /** Add (or sign in again to) a Spotify account: Client ID + "Continue with Spotify" (Android's service setup). */
    data class AddSpotify(val reuseId: String? = null) : Overlay

    /** Settings › Cloud sync (Android's Cloud sync page): Google Drive sync with Android. */
    data object CloudSync : Overlay

    /** Add [item] to a playlist (Android's AddToPlaylistSheet, from the heart's long press). */
    data class AddToPlaylist(val item: TrackItem) : Overlay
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
    private val spotifyAuthBase: String = SpotifyAuthConfig.authBase(),
    private val spotifyApiBase: String = SpotifyAuthConfig.apiBase(),
    /** Cloud sync with Android over Google Drive ([com.gpo.yoin.desktop.sync.MacCloudSync]); null in tests that don't need it. */
    val cloudSync: com.gpo.yoin.desktop.sync.MacCloudSync? = null,
) {
    /** Spotify Connect, when the player routes to it ([RoutingDesktopPlayer]); null in tests that use a plain player. */
    val spotifyPlayer: SpotifyConnectPlayer? get() = (player as? RoutingDesktopPlayer)?.spotify

    /** The Spotify sign-in under way, if any. */
    val spotifySignIn = SpotifySignIn(spotifyHttp, openUrl, spotifyAuthBase, spotifyApiBase)

    /** The window is on screen (not minimised): Spotify is read every second only then. */
    @Volatile
    var windowVisible: Boolean = true

    val nav = Navigator()

    private val _library = MutableStateFlow<MusicLibrary?>(null)
    val library: StateFlow<MusicLibrary?> = _library.asStateFlow()

    /** The account [library] belongs to: scores and hearts are written there only. */
    @Volatile
    private var connected: MarkConnection? = null

    /** Scores and hearts, written back as Android does ([TrackMarks]). */
    val marks = TrackMarks(store, { connected }, scope, onEvent = ::markMessage)

    /** Bumped when the library changes or the user asks to reload: pages key their loads on it. */
    var libraryEpoch by mutableStateOf(0)
        private set

    // Window UI state.
    var railExpanded by mutableStateOf(store.data.value.settings.railExpanded)
        private set
    var panelOpen by mutableStateOf(store.data.value.settings.panelOpen)
        private set
    var panelTab by mutableStateOf(runCatching { PanelTab.valueOf(store.data.value.settings.panelTab.uppercase()) }.getOrDefault(PanelTab.LYRICS))
        private set
    var focusMode by mutableStateOf(false)
    var overlay by mutableStateOf<Overlay?>(null)
    var menu by mutableStateOf<com.gpo.yoin.desktop.shell.MenuSpec?>(null)

    /** The snackbar's message, if one shows ([showSnack]). */
    var snack by mutableStateOf<Snack?>(null)

    fun showSnack(text: String, action: String? = null, onAction: (() -> Unit)? = null) {
        snack = Snack(text, action, onAction)
    }

    /** The top row's search text; typing in it shows the Search page. */
    var searchQuery by mutableStateOf("")

    /** Focus for the top row's search field (⌘F). */
    val searchFocus = androidx.compose.ui.focus.FocusRequester()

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
    private val queueItems = HashMap<String, TrackItem>()

    private val lyricsRegistry by lazy { LyricsRegistry() }
    private val lyricsCache = HashMap<String, TrackLyrics>()
    private val _lyrics = MutableStateFlow<Pair<String, TrackLyrics?>?>(null)

    /** (track key, lyrics or null while loading) for the playing track. */
    val lyrics: StateFlow<Pair<String, TrackLyrics?>?> = _lyrics.asStateFlow()

    init {
        store.data.value.settings.let { st ->
            player.setPlayMode(runCatching { PlayMode.valueOf(st.playMode) }.getOrDefault(PlayMode.REPEAT_ALL))
            player.setVolume(st.volume.coerceIn(0f, 1f))
        }
        connectActiveAccount()
        spotifyPlayer?.events?.onEach(::spotifyMessage)?.launchIn(scope)
        // Each new current track: a recent play, and its lyrics.
        player.state.map { it.current }.distinctUntilChanged().onEach { t ->
            if (t != null) {
                val item = itemFor(t)
                store.recordPlay(PlayRecord(item.snapshot(), store.data.value.activeAccount?.id))
                loadLyrics(item)
                // The heart from the service as the song starts (it may have changed on the phone).
                marks.refresh(item)
            }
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
        player.play(items.map { it.track }, start, 0, from)
    }

    fun togglePlay() = player.togglePlayPause()

    /** The bar's play-mode button: repeat all → shuffle → shuffle + repeat one → repeat one → repeat all. */
    fun cyclePlayMode() {
        val mode = player.state.value.playMode.next()
        player.setPlayMode(mode)
        store.settings { it.copy(playMode = mode.name) }
    }

    /** The bar's volume slider; [persist] once the drag ends. */
    fun setVolume(volume: Float, persist: Boolean = true) {
        player.setVolume(volume)
        // A Spotify device keeps its own volume; the saved one is this Mac's player's.
        val onSpotify = (player as? RoutingDesktopPlayer)?.onSpotify == true
        if (persist && !onSpotify) store.settings { it.copy(volume = volume.coerceIn(0f, 1f)) }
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

    fun open(item: com.gpo.yoin.desktop.data.LibraryItem) {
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
    }

    private suspend fun tracksOf(item: com.gpo.yoin.desktop.data.LibraryItem): List<TrackItem> {
        val lib = library.value ?: return emptyList()
        return runCatching {
            when (item.kind) {
                com.gpo.yoin.desktop.data.ItemKind.ALBUM -> lib.album(item.id).tracks
                com.gpo.yoin.desktop.data.ItemKind.PLAYLIST -> lib.playlist(item.id).tracks
                com.gpo.yoin.desktop.data.ItemKind.ARTIST -> lib.artist(item.id).let { a ->
                    a.topTracks.ifEmpty { a.albums.firstOrNull()?.let { lib.album(it.id).tracks }.orEmpty() }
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

    fun toggleRail() {
        railExpanded = !railExpanded
        store.settings { it.copy(railExpanded = railExpanded) }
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

    /** The bar's Note button: open the Note tab, its field ready at the current second. */
    fun writeNoteNow() {
        val s = player.state.value
        val pos = s.positionMs + if (s.isPlaying) (System.nanoTime() / 1_000_000 - s.positionSampledAtMs) else 0
        noteRequestAtMs = pos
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

    /** Bumped after a playlist write: playlist pages reload. */
    var playlistsEpoch by mutableStateOf(0)
        private set

    /** The library [item] belongs to, if it is the connected one. */
    private fun libraryFor(item: TrackItem): MusicLibrary? = library.value?.takeIf { it.source == item.track.source }

    /** Whether the heart's long press can add [item] to a playlist (Subsonic, Spotify; not Apple Music, as Android). */
    fun canAddToPlaylist(item: TrackItem): Boolean = libraryFor(item)?.playlistWrites == true

    /** The heart's long press: open the playlist picker for [item] (Android `requestAddCurrentToPlaylist`). */
    fun requestAddToPlaylist(item: TrackItem) {
        if (canAddToPlaylist(item)) overlay = Overlay.AddToPlaylist(item)
    }

    /** The playlists [item] can go into, fresh each time the picker opens (Android `fetchWritablePlaylists`). */
    suspend fun writablePlaylists(item: TrackItem): List<LibraryItem> =
        libraryFor(item)?.writablePlaylists().orEmpty()

    /** Adds [item] to [playlist]; the snackbar says how it went (Android `addTargetsToExistingPlaylist`). */
    fun addToPlaylist(item: TrackItem, playlist: LibraryItem) {
        overlay = null
        val lib = libraryFor(item) ?: return
        scope.launch {
            val ok = runCatching { lib.addToPlaylist(playlist.id, listOf(item.track.id)) }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.isSuccess
            if (ok) playlistsEpoch++
            showSnack(
                org.jetbrains.compose.resources.getString(
                    if (ok) Res.string.playlist_added_to else Res.string.playlist_couldnt_add_to, playlist.title,
                ),
            )
        }
    }

    /** Creates a playlist named [name] holding [item] (Android `createPlaylistAndAddTargets`). */
    fun createPlaylistWith(item: TrackItem, name: String) {
        overlay = null
        val trimmed = name.trim()
        val lib = libraryFor(item) ?: return
        if (trimmed.isEmpty()) return
        scope.launch {
            val failure = runCatching { lib.createPlaylist(trimmed, listOf(item.track.id)) }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.exceptionOrNull()
            if (failure == null || failure is com.gpo.yoin.desktop.data.PlaylistCreatedButNotFilled) {
                playlistsEpoch++
            }
            showSnack(
                org.jetbrains.compose.resources.getString(
                    when (failure) {
                        null -> Res.string.playlist_added_to
                        is com.gpo.yoin.desktop.data.PlaylistCreatedButNotFilled -> Res.string.playlist_created_but_failed
                        else -> Res.string.playlist_couldnt_create
                    },
                    trimmed,
                ),
            )
        }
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
    fun addNote(item: TrackItem, atMs: Long?, text: String) {
        if (text.isBlank()) return
        val account = store.data.value.accountFor(item.track.source)
        store.addNote(item.key, Note(atMs = atMs, text = text.trim(), accountId = account?.id, title = item.track.title, artist = item.track.artist))
    }

    /** A note on a whole album (the scrapbook's paper; Android `album_notes`), under the album's service's account. */
    fun addAlbumNote(album: com.gpo.yoin.desktop.data.LibraryItem, text: String) {
        if (text.isBlank()) return
        val account = store.data.value.accountFor(album.source)
        store.addAlbumNote(album.key, Note(text = text.trim(), accountId = account?.id, title = album.title, artist = album.subtitle))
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
            // [reuseId]: the same account signed in again (its scores are keyed by the id).
            val id = reuseId ?: ("subsonic-" + UUID.randomUUID().toString().take(8))
            if (!secrets.put(id, SubsonicSecret(client.token, client.salt).encode())) {
                client.close()
                return "keychain"
            }
            val server = info.type?.replaceFirstChar { it.uppercase() } ?: "Subsonic"
            val created = store.data.value.accounts.firstOrNull { it.id == id }?.createdAt ?: System.currentTimeMillis()
            val account = Account(id, AccountKind.SUBSONIC, "$server · ${username.trim()}", url, username.trim(), createdAt = created)
            store.update { it.copy(accounts = it.accounts.filterNot { a -> a.id == id } + account, activeAccountId = id) }
            client.close()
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

    private fun spotifyMessage(event: SpotifyEvent) {
        scope.launch {
            suspend fun s(r: org.jetbrains.compose.resources.StringResource) = org.jetbrains.compose.resources.getString(r)
            when (event) {
                SpotifyEvent.PREMIUM_REQUIRED -> showSnack(s(Res.string.spotify_premium_required))
                SpotifyEvent.NO_DEVICE -> showSnack(s(Res.string.spotify_no_device), s(Res.string.spotify_open)) { openSpotify() }
                SpotifyEvent.PICK_DEVICE -> showSnack(s(Res.string.spotify_pick_device), s(Res.string.bar_devices)) { overlay = Overlay.Devices }
                SpotifyEvent.BUSY -> showSnack(s(Res.string.spotify_busy))
                SpotifyEvent.RECONNECT -> showSnack(s(Res.string.spotify_reconnect), s(Res.string.settings)) { nav.go(Route.Settings) }
                SpotifyEvent.DEVICES_NEED_SCOPE -> showSnack(s(Res.string.spotify_devices_permission))
                SpotifyEvent.UNAVAILABLE -> showSnack(s(Res.string.spotify_unavailable))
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
        store.update { d ->
            val rest = d.accounts.filterNot { it.id == id }
            d.copy(accounts = rest, activeAccountId = if (d.activeAccountId == id) rest.firstOrNull()?.id else d.activeAccountId)
        }
        connectActiveAccount()
    }

    fun search(query: String) {
        searchQuery = query
        nav.go(Route.Search(query))
    }

    fun reload() {
        (library.value as? SpotifyLibrary)?.reload()
        libraryEpoch++
    }

    private fun connectActiveAccount() {
        _library.value?.close()
        connected = null
        marks.clearOnAccountSwitch()
        val account = store.data.value.activeAccount
        val library = when (account?.kind) {
            AccountKind.SUBSONIC -> {
                val secret = SubsonicSecret.decode(secrets.get(account.id))
                if (secret != null && account.serverUrl != null && account.username != null) {
                    SubsonicLibrary(SubsonicClient(account.serverUrl, account.username, secret.token, secret.salt), account.label)
                } else {
                    null
                }
            }
            AccountKind.APPLE_MUSIC -> AppleMusicLibrary(appleTokens, account.label)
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
            null -> null
        }
        val spotify = library as? SpotifyLibrary
        spotifyPlayer?.let { p ->
            p.playlistOffset = { id, i -> spotify?.playlistOffset(id, i) }
            p.attach(spotify?.api)
            if (spotify == null) (player as? RoutingDesktopPlayer)?.leaveSpotify()
        }
        _library.value = library
        if (account != null && library != null) {
            val connection = MarkConnection(account.id, library)
            connected = connection
            // Scores given while the server couldn't be reached go now (Android: at start-up).
            scope.launch { marks.syncPendingRatings() }
        }
        libraryEpoch++
    }

    // ------------------------------------------------------------------ lyrics

    private fun loadLyrics(item: TrackItem) {
        val key = item.key
        lyricsCache[key]?.let { _lyrics.value = key to it; return }
        _lyrics.value = key to null
        scope.launch {
            val own = runCatching { _library.value?.lyrics(item) }.getOrNull()?.takeIf { it.lines.isNotEmpty() }
            val found = if (own != null) {
                TrackLyrics(own, "server")
            } else {
                val hit = runCatching {
                    withContext(Dispatchers.IO) {
                        lyricsRegistry.autoFetch(item.track.title, item.track.artist, item.track.durationMs)
                    }
                }.getOrNull()
                TrackLyrics(hit?.lyrics, hit?.providerName)
            }
            lyricsCache[key] = found
            if (_lyrics.value?.first == key) _lyrics.value = key to found
        }
    }

    fun shutdown() {
        store.flush()
        player.release()
    }
}
