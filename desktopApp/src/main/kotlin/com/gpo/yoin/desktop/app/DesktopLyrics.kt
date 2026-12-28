package com.gpo.yoin.desktop.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.LyricTranslator
import com.gpo.yoin.desktop.data.LyricsPick
import com.gpo.yoin.desktop.data.LyricsProviders
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.data.TrackLyrics
import com.gpo.yoin.desktop.data.TranslationOutcome
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.lyrics_already_language
import com.gpo.yoin.desktop.res.lyrics_applied
import com.gpo.yoin.desktop.res.lyrics_applied_from
import com.gpo.yoin.desktop.res.lyrics_apply_failed
import com.gpo.yoin.desktop.res.lyrics_copied
import com.gpo.yoin.desktop.res.lyrics_no_translation
import com.gpo.yoin.desktop.res.lyrics_switch
import com.gpo.yoin.desktop.res.lyrics_translated
import com.gpo.yoin.desktop.res.lyrics_translated_from
import com.gpo.yoin.desktop.res.lyrics_translation_available
import com.gpo.yoin.desktop.res.lyrics_translation_failed
import com.gpo.yoin.shared.data.lyrics.LrcParser
import com.gpo.yoin.shared.data.lyrics.LyricsSearchSong
import com.gpo.yoin.shared.data.lyrics.ProviderSection
import com.gpo.yoin.shared.data.model.LyricLine
import com.gpo.yoin.shared.data.model.Lyrics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString

/**
 * The playing song's lyrics and the lyric tools (Android `NowPlayingLyricsController` + `LyricsSelection`, the desktop's
 * share of them): loading (your pick → the server's → the providers'), the next songs' lyrics fetched ahead (YOI-48),
 * Translate, Find lyrics (search, apply, kept per song), Edit lyrics, picking lines and copying them, whether the list
 * follows the playhead (Back to current line), and the progress bar's drag preview (YOI-70).
 */
class DesktopLyrics(
    private val scope: CoroutineScope,
    private val store: LocalStore,
    private val providers: () -> LyricsProviders,
    /** The server's own lyrics for a song (Subsonic's `getLyricsBySongId`), null when it has none. */
    private val serverLyrics: suspend (TrackItem) -> Lyrics?,
    /** The song playing now. */
    private val playing: () -> DesktopTrack?,
    /** The key of a song ([com.gpo.yoin.desktop.data.trackKey]). */
    private val keyOf: (DesktopTrack) -> String,
    /** Settings › Lyrics › Translate lyrics into. */
    private val translationLanguage: () -> String,
    private val snack: (text: String, action: String?, holdMs: Long?, onAction: (() -> Unit)?) -> Unit,
    private val copyText: (String) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    /** How long the queue must hold still before the next songs' lyrics are fetched (Android's 2 s settle). */
    private val prefetchSettleMs: Long = 2_000L,
) {
    private val cache = java.util.concurrent.ConcurrentHashMap<String, TrackLyrics>()
    private val inFlight = HashMap<String, Deferred<TrackLyrics?>>()
    private val _lyrics = MutableStateFlow<Pair<String, TrackLyrics?>?>(null)

    /** (track key, lyrics or null while loading) for the playing song. */
    val lyrics: StateFlow<Pair<String, TrackLyrics?>?> = _lyrics.asStateFlow()

    /** The translation shows under each line (Android `showLyricsTranslation`): off at every song change. */
    var showTranslation by mutableStateOf(false)

    /** Translate is fetching (the key's symbol turns; a second press waits). */
    var translating by mutableStateOf(false)
        private set

    // ------------------------------------------------------------------ picking lines

    /** Select mode (the ✓ key, a shift-click or a drag across lines): clicks pick lines instead of seeking. */
    var selecting by mutableStateOf(false)
        private set

    /** The picked lines (indices into the playing song's lines). */
    var selected by mutableStateOf<Set<Int>>(emptySet())
        private set

    /** Where shift-click and a drag measure from: the line clicked last. */
    var anchor: Int? = null
        private set

    /** The last step was refused by the cap (the count reads "15 / 15" until the next step). */
    var hitLimit by mutableStateOf(false)
        private set

    // ------------------------------------------------------------------ following the playhead

    /** The list keeps the sung line in place; a scroll by hand lets go until Back to current line (Android `lyricsAutoScroll`). */
    var following by mutableStateOf(true)
        private set

    /** Bumped by Back to current line: the list seats the sung line again even if it hasn't changed. */
    var recenterTick by mutableIntStateOf(0)
        private set

    /** Where the progress bar is being dragged (ms), for the lyrics to show that moment; null when no drag runs (YOI-70). */
    var previewMs by mutableStateOf<Long?>(null)

    private var prefetchJob: Job? = null

    // ------------------------------------------------------------------ loading

    /** A new song: its lyrics (from memory at once, else loaded), the translation hidden, the pick and the scroll reset. */
    fun onSongChanged(item: TrackItem?) {
        showTranslation = false
        exitSelect()
        following = true
        previewMs = null
        if (item == null) return
        val key = item.key
        cache[key]?.let { _lyrics.value = key to it; return }
        _lyrics.value = key to null
        scope.launch {
            val found = fetch(item)
            if (_lyrics.value?.first == key) _lyrics.value = key to found
        }
    }

    /**
     * The next songs' lyrics, fetched ahead one after another once the queue has held still for [prefetchSettleMs]
     * (Android's `LyricsLoadCoordinator.prefetch`): a song that starts while its prefetch runs joins it. A new plan
     * cancels the waiting one.
     */
    fun prefetch(upcoming: List<TrackItem>) {
        prefetchJob?.cancel()
        val wanted = upcoming.filter { !cache.containsKey(it.key) }
        if (wanted.isEmpty()) return
        prefetchJob = scope.launch {
            delay(prefetchSettleMs)
            for (item in wanted) {
                if (!cache.containsKey(item.key)) fetch(item)
            }
        }
    }

    /** The lyrics kept or being fetched for [key] (tests). */
    fun cached(key: String): TrackLyrics? = cache[key]

    /** One lookup per song: later callers join the one running. One that couldn't be made isn't kept: it runs again next time. */
    private suspend fun fetch(item: TrackItem): TrackLyrics {
        cache[item.key]?.let { return it }
        val running = synchronized(inFlight) {
            inFlight.getOrPut(item.key) {
                scope.async {
                    try {
                        lookUp(item)?.also { cache[item.key] = it }
                    } finally {
                        synchronized(inFlight) { inFlight.remove(item.key) }
                    }
                }
            }
        }
        return running.await() ?: cache[item.key] ?: TrackLyrics(null, null)
    }

    /**
     * Your pick first, then the server's own lyrics, then the providers (Android `LyricsRepository.getLoadedLyrics`);
     * null when none were found and someone couldn't be asked (no network), so nobody knows yet whether there are any.
     */
    private suspend fun lookUp(item: TrackItem): TrackLyrics? {
        var unanswered = false
        store.data.value.lyricsPicks[item.key]?.let { pick ->
            return TrackLyrics(LrcParser.parse(pick.lrc), pick.provider, pick.providerSongId)
        }
        val own = try {
            serverLyrics(item)?.takeIf { it.lines.isNotEmpty() }
        } catch (_: Exception) {
            // A connection closed by an account switch also ends in a CancellationException: the providers are still asked.
            currentCoroutineContext().ensureActive()
            unanswered = true
            null
        }
        if (own != null) return TrackLyrics(own, "server")
        val hit = try {
            withContext(io) { providers().autoFetch(item.track.title, item.track.artist, item.track.durationMs) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            unanswered = true
            null
        }
        if (hit == null && unanswered) return null
        return TrackLyrics(hit?.lyrics, hit?.providerName, hit?.providerSongId)
    }

    private fun playingKey(): String? = playing()?.let(keyOf)

    /** The playing song's lyrics, when they are in. */
    fun current(): Pair<String, TrackLyrics>? {
        val key = playingKey() ?: return null
        return _lyrics.value?.takeIf { it.first == key }?.second?.let { key to it }
    }

    /** The playing song's lines (empty while loading or without lyrics). */
    fun currentLines(): List<LyricLine> = current()?.second?.lyrics?.lines.orEmpty()

    /** [key]'s lyrics become [lyrics]: kept, shown if it plays, the pick and the translation reset. */
    private fun replace(key: String, lyrics: TrackLyrics, translated: Boolean = false) {
        cache[key] = lyrics
        if (_lyrics.value?.first == key) {
            _lyrics.value = key to lyrics
            exitSelect()
            showTranslation = translated
        }
    }

    // ------------------------------------------------------------------ Translate (Mac 0.8 WP11)

    /** Translate can run: lyrics with lines, nothing fetching. */
    val canTranslate: Boolean get() = !translating && current()?.second?.lyrics?.lines?.isNotEmpty() == true

    /** The playing song's lyrics have their translation in (Translate only shows / hides it). */
    val translated: Boolean get() = current()?.second?.hasTranslation == true

    /**
     * Translate (Android `NowPlayingLyricsController.translateLyrics`): with a translation in, show / hide it; otherwise ask
     * the provider for one and show it with "Lyrics translated", offer another provider's lyrics + translation in a toast
     * (Switch), or say why there is none.
     */
    fun translate() {
        val (key, now) = current() ?: return
        if (now.lyrics?.lines.isNullOrEmpty() || translating) return
        if (now.hasTranslation) {
            showTranslation = !showTranslation
            return
        }
        val t = playing() ?: return
        val target = translationLanguage()
        translating = true
        scope.launch {
            val outcome = try {
                withContext(io) { LyricTranslator.translate(providers(), now, t.title, t.artist, target) }
            } finally {
                translating = false
            }
            if (playingKey() != key) return@launch
            when (outcome) {
                is TranslationOutcome.Translated -> {
                    replace(key, TrackLyrics(outcome.lyrics, outcome.provider, outcome.providerSongId, outcome.translations), translated = true)
                    say(Res.string.lyrics_translated)
                }
                is TranslationOutcome.SwitchOffered -> {
                    val offered = TrackLyrics(outcome.lyrics, outcome.provider, outcome.providerSongId, outcome.translations)
                    val name = getString(providerName(outcome.provider))
                    // Android's snackbar is SnackbarDuration.Long (10 s): the offer waits for a decision.
                    snack(getString(Res.string.lyrics_translation_available, name), getString(Res.string.lyrics_switch), 10_000L) {
                        if (playingKey() == key) {
                            replace(key, offered, translated = true)
                            scope.launch { say(Res.string.lyrics_translated_from, name) }
                        }
                    }
                }
                is TranslationOutcome.AlreadyTarget -> say(Res.string.lyrics_already_language, getString(languageName(outcome.language)))
                is TranslationOutcome.Unavailable -> say(Res.string.lyrics_no_translation, getString(languageName(outcome.language)))
                TranslationOutcome.Failed -> say(Res.string.lyrics_translation_failed)
            }
        }
    }

    private suspend fun say(r: StringResource, vararg args: Any) = snack(getString(r, *args), null, null, null)

    // ------------------------------------------------------------------ Find lyrics / Edit lyrics

    /** The providers Find lyrics shows, in order. */
    val providerNames: List<String> get() = providers().providerNames

    /** Find lyrics' query for [item] (Android `openLyricsSearch`): its title and artist; blank without either. */
    fun searchQueryFor(item: TrackItem): String = searchSong(item).query

    private fun searchSong(item: TrackItem) = LyricsSearchSong(item.track.title, item.track.artist, item.track.durationMs)

    /** Every provider asked for [query] to find [item]'s lyrics; a failure of the whole search is a failed [Result] (one provider's is in its section). */
    suspend fun search(query: String, item: TrackItem): Result<List<ProviderSection>> = try {
        Result.success(withContext(io) { providers().search(query.trim(), searchSong(item)) })
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    /** What [item] shows now: the provider and its song id (Find lyrics marks that result "In use"). */
    fun inUse(item: TrackItem): Pair<String?, String?>? = cache[item.key]?.let { it.provider to it.providerSongId }

    /**
     * A search result applied to [item] (Android `applyLyricsSearchResult`): its lyrics fetched, kept as your pick for the
     * song (they win over the server's and the providers' from now on), shown if it plays; "Lyrics applied from …".
     * False (and a toast) when the provider had none or couldn't be reached.
     */
    suspend fun apply(item: TrackItem, providerName: String, songId: String): Boolean {
        val hit = try {
            withContext(io) { providers().fetchSelected(providerName, songId) }?.takeIf { it.lyrics.lines.isNotEmpty() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (hit == null) {
            say(Res.string.lyrics_apply_failed)
            return false
        }
        store.putLyricsPick(item.key, LyricsPick(hit.lrc, hit.providerName, hit.providerSongId, clock()))
        replace(item.key, TrackLyrics(hit.lyrics, hit.providerName, hit.providerSongId))
        say(Res.string.lyrics_applied_from, getString(providerName(hit.providerName)))
        return true
    }

    /** Lyrics pasted or edited by hand for [item] (Android `applyLyrics`), kept as your pick; false when blank. */
    suspend fun applyText(item: TrackItem, raw: String): Boolean {
        val text = raw.trim()
        if (text.isEmpty()) return false
        val parsed = LrcParser.parse(text)
        if (parsed.lines.isEmpty()) {
            say(Res.string.lyrics_apply_failed)
            return false
        }
        store.putLyricsPick(item.key, LyricsPick(text, LyricsPick.MANUAL, null, clock()))
        replace(item.key, TrackLyrics(parsed, LyricsPick.MANUAL))
        say(Res.string.lyrics_applied)
        return true
    }

    /** Edit lyrics' starting text for [item]: what it shows now, as LRC when synced. */
    fun editableText(item: TrackItem): String {
        store.data.value.lyricsPicks[item.key]?.takeIf { it.provider == LyricsPick.MANUAL }?.let { return it.lrc }
        val l = cache[item.key]?.lyrics ?: return ""
        return editableLyricsText(l.lines, l.synced)
    }

    // ------------------------------------------------------------------ picking lines

    fun enterSelect(first: Int? = null) {
        if (currentLines().isEmpty()) return
        selecting = true
        following = false
        selected = first?.let { setOf(it) } ?: emptySet()
        anchor = first
        hitLimit = false
    }

    fun exitSelect() {
        selecting = false
        selected = emptySet()
        anchor = null
        hitLimit = false
    }

    /** A click on [line] in select mode: in or out of the pick ([toggleLyricLine]). */
    fun toggle(line: Int) {
        if (!selecting) enterSelect()
        val step = toggleLyricLine(selected, line)
        selected = step.selected
        hitLimit = step.hitLimit
        anchor = line
    }

    /** Shift-click on [line]: the lines from the anchor to it join the pick ([lyricRange]). */
    fun extend(line: Int) {
        val from = anchor
        if (from == null) {
            toggle(line)
            return
        }
        if (!selecting) enterSelect()
        val step = lyricRange(from, line, selected)
        selected = step.selected
        hitLimit = step.hitLimit
    }

    private var dragBase: Set<Int> = emptySet()

    /**
     * A drag from line [from] to [to] ([starting]: its first step): the lines it crosses join what was picked when it
     * started (nothing, outside select mode), capped; dragging back lets go of the ones it left.
     */
    fun dragPick(from: Int, to: Int, starting: Boolean) {
        if (starting) dragBase = if (selecting) selected else emptySet()
        if (!selecting) enterSelect()
        val step = lyricRange(from, to, dragBase)
        selected = step.selected
        hitLimit = step.hitLimit
        anchor = from
    }

    /** ⌘C, the Copy key and a line's Copy: the pick as text with the song's credit; the toast says how many; select mode ends. */
    fun copy(lines: Set<Int> = selected) {
        val (_, now) = current() ?: return
        val all = now.lyrics?.lines.orEmpty()
        val picked = pickedInOrder(lines, all.size)
        if (picked.isEmpty()) return
        val t = playing()
        copyText(lyricsClipboardText(all, lines, now.translations, showTranslation, t?.title, t?.artist))
        exitSelect()
        scope.launch { snack(getPluralString(Res.plurals.lyrics_copied, picked.size, picked.size), null, null, null) }
    }

    // ------------------------------------------------------------------ following

    /** The list was scrolled by hand: stop following the playhead (synced lyrics only; a pick already stopped it). */
    fun userScrolled() {
        if (current()?.second?.lyrics?.synced == true) following = false
    }

    /** Back to current line: follow again, the sung line seated at once. */
    fun recenter() {
        following = true
        recenterTick++
    }

    /** Follow again without moving (a line clicked to seek there seats itself). */
    fun follow() {
        following = true
    }
}
