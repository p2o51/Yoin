package com.gpo.yoin.ui.home

import android.content.Context
import android.os.SystemClock
import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gpo.yoin.AppContainer
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.data.source.MadeForYouSource
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.spotify.MadeForYouKind
import com.gpo.yoin.data.source.spotify.MadeForYouPlaylist
import com.gpo.yoin.data.source.spotify.SpotifyContentBridge
import com.gpo.yoin.data.source.spotify.SpotifyContentBrowser
import com.gpo.yoin.data.source.spotify.SpotifyPlayingContext
import com.gpo.yoin.data.source.spotify.firstSongCover
import com.gpo.yoin.data.source.spotify.forHomeShelf
import com.gpo.yoin.data.source.spotify.madeForYou
import com.gpo.yoin.data.source.spotify.madeForYouKind
import com.gpo.yoin.data.source.spotify.madeForYouShelf
import com.gpo.yoin.data.source.spotify.radioPlaying
import com.gpo.yoin.data.source.spotify.rememberRadio
import com.gpo.yoin.data.source.spotify.spotifyRadios
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/*
 * Home's "Made For You" (owner 2026-11-15,「为你推荐」): the playlists the service
 * makes for this account. Spotify's — daylist, Discover Weekly, Release Radar,
 * On Repeat, the Daily Mixes — are read from the Spotify app over App Remote
 * (data/source/spotify/SpotifyMadeForYou.kt), since the Web API won't serve
 * them, and after them its artist and song radios (owner 2026-12-05,
 * data/source/spotify/SpotifyRadios.kt): the one Spotify plays now first,
 * then those played before, then Recommended Stations. Apple Music's personal
 * mixes come from its recommendations ([MadeForYouSource]). Other services
 * have none. The last list is kept per account so the shelf shows at once,
 * and read again each time Home comes up with the shelf on after a while
 * (daylist changes several times a day). A tap opens the playlist's page.
 * Every Spotify read is a ContentApi read: nothing here plays, queues or skips.
 */
class MadeForYouViewModel internal constructor(
    private val profiles: ProfileManager,
    private val store: MadeForYouStore,
    private val elapsedRealtimeMs: () -> Long = SystemClock::elapsedRealtime,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val spotifyPlaying: StateFlow<SpotifyPlayingContext?> = SpotifyContentBridge.playing,
) : ViewModel() {

    private val _items = MutableStateFlow<List<MadeForYouPlaylist>>(emptyList())
    val items: StateFlow<List<MadeForYouPlaylist>> = _items.asStateFlow()

    private var refresh: Job? = null
    private var readAt = 0L
    private var readFor: String? = null
    private var reader: (suspend () -> Result<ShelfRead>)? = null
    private var spotify = false
    private var shelfOn = true

    // The shelf's parts: the account's own playlists, the radios Spotify recommends, those played in
    // Spotify (kept per account, latest first), and the one it plays now.
    private var own: List<MadeForYouPlaylist> = emptyList()
    private var recommendedRadios: List<MadeForYouPlaylist> = emptyList()
    private var rememberedRadios: List<MadeForYouPlaylist> = emptyList()
    private var playingRadio: MadeForYouPlaylist? = null

    init {
        viewModelScope.launch {
            combine(profiles.activeProfileId, profiles.activeSource) { id, source ->
                // The source itself, not only its id: a rebuilt source (new credentials) is read anew.
                id?.takeIf { madeForYouReader(source) != null }?.let { it to source }
            }.distinctUntilChanged().collect { active ->
                refresh?.cancel()
                readAt = 0L
                readFor = active?.first
                reader = active?.second?.let(::madeForYouReader)
                spotify = active?.second?.id == MediaId.PROVIDER_SPOTIFY
                val (shelf, remembered) = active?.let {
                    withContext(ioDispatcher) { store.load(it.first) to store.loadRadios(it.first) }
                } ?: (emptyList<MadeForYouPlaylist>() to emptyList())
                own = shelf.filter { it.kind != MadeForYouKind.Radio }
                recommendedRadios = shelf.filter { it.kind == MadeForYouKind.Radio }
                rememberedRadios = remembered
                playingRadio = null
                _items.value = madeForYouShelf(own, null, rememberedRadios, recommendedRadios)
                if (spotify) SpotifyContentBridge.remember(_items.value)
                if (spotify) onSpotifyPlaying(spotifyPlaying.value)
                if (active != null) onHomeShown()
            }
        }
        // What Spotify plays comes from the player's own subscription: no read, nothing played.
        viewModelScope.launch {
            spotifyPlaying.collect { if (spotify) onSpotifyPlaying(it) }
        }
    }

    /** Whether Home shows the shelf; while it doesn't, nothing is read for it. Turning it on reads. */
    fun setShelfOn(on: Boolean) {
        if (shelfOn == on) return
        shelfOn = on
        if (on) onHomeShown()
    }

    /** Home came up: read the list again when the shelf is on and the last read is old enough. */
    fun onHomeShown() {
        if (!shelfOn) return
        val profileId = readFor ?: return
        val read = reader ?: return
        if (refresh?.isActive == true) return
        if (readAt != 0L && elapsedRealtimeMs() - readAt < REFRESH_AFTER_MS) return
        refresh = viewModelScope.launch {
            // App Remote's first connect after a cold start can take half a minute (tablet,
            // 2026-11-15: a timeout, then a retry that connected), longer than one read waits:
            // try again a few times rather than leave the shelf empty until Home's next start.
            for (wait in RETRY_DELAYS_MS) {
                delay(wait)
                if (readFor != profileId) return@launch
                val shelf = read().getOrNull() ?: continue
                if (readFor != profileId) return@launch
                readAt = elapsedRealtimeMs()
                own = shelf.own
                // Radios that couldn't be read this time: the last ones stay.
                shelf.radios?.let { recommendedRadios = it }
                if (shelf.covers.isNotEmpty()) {
                    rememberedRadios = rememberedRadios.map { it.withCover(shelf.covers) }
                    playingRadio = playingRadio?.withCover(shelf.covers)
                    recommendedRadios = recommendedRadios.map { it.withCover(shelf.covers) }
                    val remembered = rememberedRadios
                    withContext(ioDispatcher) { store.saveRadios(profileId, remembered) }
                }
                publish(profileId)
                return@launch
            }
        }
    }

    /** Spotify reported what it plays: a radio goes first among the radios, and is remembered. */
    private suspend fun onSpotifyPlaying(context: SpotifyPlayingContext?) {
        val profileId = readFor ?: return
        val radio = radioPlaying(context)
        if (radio?.rawId == playingRadio?.rawId) return
        playingRadio = radio
        if (radio != null) {
            val remembered = rememberRadio(rememberedRadios, radio)
            rememberedRadios = remembered
            withContext(ioDispatcher) { store.saveRadios(profileId, remembered) }
            if (readFor != profileId) return
        }
        publish(profileId)
    }

    private suspend fun publish(profileId: String) {
        val shelf = madeForYouShelf(own, playingRadio, rememberedRadios, recommendedRadios)
        if (spotify) SpotifyContentBridge.remember(shelf)
        _items.value = shelf
        withContext(ioDispatcher) { store.save(profileId, shelf) }
    }

    /**
     * How [source]'s account lists its Made For You, or null when it has none: Spotify's hub
     * and radios through App Remote (the player's connection, so it waits until the player is
     * built), a [MadeForYouSource]'s own list, nothing for the rest.
     */
    private fun madeForYouReader(source: MusicSource?): (suspend () -> Result<ShelfRead>)? = when {
        source == null -> null
        source.id == MediaId.PROVIDER_SPOTIFY -> {
            {
                SpotifyContentBridge.browser?.let { browser -> readSpotifyShelf(browser) }
                    ?: Result.failure(IllegalStateException("App Remote isn't ready"))
            }
        }
        source is MadeForYouSource -> {
            {
                withContext(ioDispatcher) {
                    try {
                        Result.success(ShelfRead(own = source.madeForYou(), radios = emptyList()))
                    } catch (failure: CancellationException) {
                        throw failure
                    } catch (failure: Exception) {
                        Result.failure(failure)
                    }
                }
            }
        }
        else -> null
    }

    /**
     * Spotify's shelf: the hub (its failure fails the read), then the radios in Spotify's Home (null
     * when they couldn't be read), then a cover for each radio on the shelf that has none (one song's).
     */
    private suspend fun readSpotifyShelf(browser: SpotifyContentBrowser): Result<ShelfRead> {
        val hub = browser.madeForYou().getOrElse { return Result.failure(it) }
        val sectionRadios = browser.spotifyRadios().getOrNull()
        val radios = sectionRadios?.let { hub.filter { it.kind == MadeForYouKind.Radio } + it }
        val shown = madeForYouShelf(hub.forHomeShelf(), playingRadio, rememberedRadios, radios ?: recommendedRadios)
        val covers = shown.filter { it.kind == MadeForYouKind.Radio && it.imageUrl == null }
            .mapNotNull { radio -> browser.firstSongCover(radio.rawId)?.let { radio.rawId to it } }
            .toMap()
        return Result.success(ShelfRead(own = hub.forHomeShelf(), radios = radios, covers = covers))
    }

    /** One read: the account's own playlists, its radios (null: not read this time), covers found for radios. */
    internal data class ShelfRead(
        val own: List<MadeForYouPlaylist>,
        val radios: List<MadeForYouPlaylist>?,
        val covers: Map<String, String> = emptyMap(),
    )

    class Factory(private val container: AppContainer, private val context: Context) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = MadeForYouViewModel(
            profiles = container.profileManager,
            store = MadeForYouStore(context),
        ) as T
    }

    private companion object {
        const val REFRESH_AFTER_MS = 10L * 60 * 1_000
        val RETRY_DELAYS_MS = listOf(0L, 5_000L, 10_000L, 20_000L, 30_000L)
    }
}

private fun MadeForYouPlaylist.withCover(covers: Map<String, String>): MadeForYouPlaylist =
    if (imageUrl != null) this else covers[rawId]?.let { copy(imageUrl = it) } ?: this

/** The last Made For You shelf read, per account, so Home has it before App Remote is up. */
internal class MadeForYouStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(profileId: String): List<MadeForYouPlaylist> = runCatching {
        val array = JSONArray(prefs.getString(profileId, null) ?: return emptyList())
        (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            val rawId = item.getString("id")
            val provider = item.optString("provider").ifBlank { MediaId.PROVIDER_SPOTIFY }
            MadeForYouPlaylist(
                rawId = rawId,
                title = item.getString("title"),
                subtitle = item.optString("subtitle"),
                imageUrl = item.optString("image").takeIf { it.isNotBlank() },
                kind = when {
                    provider == MediaId.PROVIDER_APPLE_MUSIC -> MadeForYouKind.AppleMix
                    // A radio told by its title has no radio id prefix: its kind is kept.
                    item.optString("kind") == MadeForYouKind.Radio.name -> MadeForYouKind.Radio
                    else -> madeForYouKind(rawId)
                },
                provider = provider,
            )
        }
    }.getOrDefault(emptyList())

    fun save(profileId: String, playlists: List<MadeForYouPlaylist>) {
        prefs.edit { putString(profileId, playlists.toJson()) }
    }

    /** The radios played in Spotify on [profileId]'s account, latest first. */
    fun loadRadios(profileId: String): List<MadeForYouPlaylist> = load(RADIOS_KEY_PREFIX + profileId)
        .filter { it.kind == MadeForYouKind.Radio }

    fun saveRadios(profileId: String, radios: List<MadeForYouPlaylist>) {
        prefs.edit { putString(RADIOS_KEY_PREFIX + profileId, radios.toJson()) }
    }

    private fun List<MadeForYouPlaylist>.toJson(): String {
        val array = JSONArray()
        forEach { playlist ->
            array.put(
                JSONObject()
                    .put("id", playlist.rawId)
                    .put("title", playlist.title)
                    .put("subtitle", playlist.subtitle)
                    .put("image", playlist.imageUrl.orEmpty())
                    .put("provider", playlist.provider)
                    .put("kind", playlist.kind.name)
            )
        }
        return array.toString()
    }

    private companion object {
        const val PREFS_NAME = "home_made_for_you"
        const val RADIOS_KEY_PREFIX = "radios:"
    }
}

/**
 * The card's second line: who a Daily Mix, a Blend or a radio is made of (Spotify's own subtitle);
 * for the rest, whose it is — their long descriptions don't fit a card.
 */
internal fun MadeForYouPlaylist.cardSubtitle(): String = when (kind) {
    MadeForYouKind.Daylist -> "daylist"
    MadeForYouKind.DailyMix, MadeForYouKind.Blend, MadeForYouKind.Mix -> subtitle
    // Five of its artists; one Spotify plays gives none.
    MadeForYouKind.Radio -> subtitle.ifBlank { "Spotify" }
    MadeForYouKind.AppleMix -> "Apple Music"
    else -> "Spotify"
}
