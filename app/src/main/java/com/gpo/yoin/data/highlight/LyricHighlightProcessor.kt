package com.gpo.yoin.data.highlight

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.util.Log
import androidx.core.content.edit
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.gpo.yoin.data.local.AlbumRatingDao
import com.gpo.yoin.data.local.LyricHighlight
import com.gpo.yoin.data.local.LyricHighlightDao
import com.gpo.yoin.data.local.PlayHistoryDao
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.player.PlayTrace
import com.gpo.yoin.shared.ondevice.HomeGreetingSchedule
import com.gpo.yoin.util.runSuspendCatching
import java.util.TimeZone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Picks lyric highlights with Gemini Nano, a few songs at a time, only while Yoin is open.
 *
 * AICore refuses inference unless the app is the top foreground app (a WorkManager job or a foreground
 * service gets BACKGROUND_USE_BLOCKED), so this follows the process lifecycle: [START_DELAY_MS] after Yoin
 * comes to the foreground (or another account comes into use) it works through up to [NanoBudget.PER_VISIT_LIMIT] songs, [NanoBudget.GAP_MS]
 * apart, and stops the moment Yoin leaves the foreground. The song playing now goes first (its lyrics are
 * usually loaded already), then the [LyricHighlightSelector] queue. Nothing runs while the phone is warm, on
 * battery saver, or below [MIN_BATTERY_PERCENT] and not charging; [NanoBudget] caps the day and backs off
 * when AICore says it's busy.
 *
 * Each song costs one short inference: a few hundred to ~1,500 tokens in, ~15 out.
 */
class LyricHighlightProcessor(
    private val context: Context,
    private val repository: YoinRepository,
    private val dao: LyricHighlightDao,
    private val albumRatingDao: AlbumRatingDao,
    private val model: LyricHighlightModel,
    private val currentTrack: () -> Track?,
    private val profileStartupDone: StateFlow<Boolean>,
    private val clock: () -> Long = System::currentTimeMillis,
    /**
     * The Gemini Nano test copy (BuildConfig.NANO_TEST): a short start delay, more songs per visit, no daily
     * cap (AICore's own BUSY and quota still apply), and every step written to [events] for Home to show.
     */
    private val testMode: Boolean = false,
    private val playHistoryDao: PlayHistoryDao? = null,
    private val homeGreetingStore: HomeGreetingStore? = null,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val trace: (String) -> Unit = PlayTrace::log,
) {
    private val scope = CoroutineScope(
        SupervisorJob() + dispatcher + CoroutineExceptionHandler { _, error ->
            Log.w(TAG, "Lyric highlight visit stopped", error)
        },
    )
    private val prefs: SharedPreferences by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    private val visitLock = Any()
    private var visit: Job? = null
    private var accountWatch: Job? = null

    private fun startVisitIfIdle() {
        synchronized(visitLock) {
            if (visit?.isActive != true) launchVisit()
        }
    }

    /** Ends the visit under way, if any, and starts one from the beginning (start delay and all). */
    private fun restartVisit() {
        synchronized(visitLock) { launchVisit() }
    }

    /** Only one visit works at a time: the new one waits until the last has let go of the model. */
    private fun launchVisit() {
        val last = visit
        last?.cancel()
        visit = scope.launch {
            // Waited for even when this visit is cancelled meanwhile, so the next one never overtakes the last.
            withContext(NonCancellable) { last?.join() }
            runVisit()
        }
    }

    private fun cancelVisit() {
        synchronized(visitLock) { visit }?.cancel()
    }

    /**
     * Another account in use while Yoin stays in front: its greetings and songs get a visit of their own, and the
     * old account's ends. What the old visit had already stored stays with the old account.
     */
    private fun watchAccount() {
        synchronized(visitLock) {
            if (accountWatch?.isActive == true) return
            val seen = repository.currentProfileId() to repository.currentProviderId()
            accountWatch = scope.launch {
                combine(repository.currentProfileIdFlow, repository.activeProviderId) { id, provider -> id to provider }
                    .distinctUntilChanged()
                    .dropWhile { it == seen }
                    .collect { (id, provider) ->
                        when {
                            id == null || provider == null -> cancelVisit()
                            _optedIn.value || _greetingsEnabled.value -> restartVisit()
                        }
                    }
            }
        }
    }

    private fun stopWatchingAccount() {
        synchronized(visitLock) { accountWatch.also { accountWatch = null } }?.cancel()
    }

    private val _status = MutableStateFlow(cachedStatus())

    /**
     * Nano on this device: the last answer (kept across launches, so Home knows before this launch's check),
     * null before the first check ever. Display surfaces show only when AVAILABLE.
     */
    val status: StateFlow<NanoStatus?> = _status.asStateFlow()

    private fun cachedStatus(): NanoStatus? =
        prefs.getString(KEY_STATUS, null)?.let { name -> NanoStatus.entries.firstOrNull { it.name == name } }

    private val _events = MutableStateFlow<List<String>>(emptyList())

    /** The latest steps, newest first (test mode only; always empty otherwise). */
    val events: StateFlow<List<String>> = _events.asStateFlow()

    private fun note(message: String) {
        if (!testMode) return
        Log.i(TAG, message)
        _events.value = (listOf(message) + _events.value).take(EVENT_LIMIT)
    }

    /**
     * Why Home has a line or not, once a visit (in the evening once more for the next day): in the exported log
     * ([PlayTrace]) and the system log on every build (no names, no account id, no text), so a phone can tell.
     */
    private fun noteGreetings(outcome: String, store: HomeGreetingStore, passed: Int? = null) {
        val line = HomeGreetingSchedule.traceLine(outcome, store.slotNow(), repository.currentProviderId(), passed)
        trace(line)
        if (testMode) note(line) else Log.i(TAG, line)
    }

    /** Runs [step]; a visit ended meanwhile (Yoin left the front, another account) is noted as [stopped]. */
    private suspend fun <T> notingAStop(stopped: String, store: HomeGreetingStore?, step: suspend () -> T): T = try {
        step()
    } catch (e: CancellationException) {
        if (store != null) noteGreetings(stopped, store)
        throw e
    }

    private val _optedIn by lazy { MutableStateFlow(prefs.getBoolean(KEY_OPTED_IN, false)) }
    private val _introSeen by lazy { MutableStateFlow(prefs.getBoolean(KEY_INTRO_SEEN, false)) }
    private val _greetingsEnabled by lazy {
        MutableStateFlow(
            if (prefs.contains(KEY_GREETINGS_ENABLED)) {
                prefs.getBoolean(KEY_GREETINGS_ENABLED, false)
            } else {
                prefs.getBoolean(KEY_OPTED_IN, false)
            },
        )
    }
    private val _aboutFollowUpsEnabled by lazy {
        MutableStateFlow(
            if (prefs.contains(KEY_ABOUT_FOLLOWUPS_ENABLED)) {
                prefs.getBoolean(KEY_ABOUT_FOLLOWUPS_ENABLED, false)
            } else {
                prefs.getBoolean(KEY_OPTED_IN, false)
            },
        )
    }

    /**
     * The user turned the beta on (owner 2026-11-08: Nano only runs after an opt-in from the section's intro).
     * Lines the user shares or saves are kept either way.
     */
    val optedIn: StateFlow<Boolean> by lazy { _optedIn.asStateFlow() }

    /** On-device pre-generated 3-slot Home greetings (owner 2026-11-22). */
    val greetingsEnabled: StateFlow<Boolean> by lazy { _greetingsEnabled.asStateFlow() }

    /** On-device About -> Ask Gemini suggested follow-up questions (owner 2026-11-22). */
    val aboutFollowUpsEnabled: StateFlow<Boolean> by lazy { _aboutFollowUpsEnabled.asStateFlow() }

    /** The section's first-use intro has been answered (turned on, or put away). */
    val introSeen: StateFlow<Boolean> by lazy { _introSeen.asStateFlow() }

    /** From the intro: turn the beta on and start on this visit. */
    fun optIn() {
        prefs.edit {
            putBoolean(KEY_OPTED_IN, true)
            putBoolean(KEY_INTRO_SEEN, true)
            if (!prefs.contains(KEY_GREETINGS_ENABLED)) putBoolean(KEY_GREETINGS_ENABLED, true)
            if (!prefs.contains(KEY_ABOUT_FOLLOWUPS_ENABLED)) putBoolean(KEY_ABOUT_FOLLOWUPS_ENABLED, true)
        }
        _optedIn.value = true
        _introSeen.value = true
        if (!prefs.contains(KEY_GREETINGS_ENABLED) || prefs.getBoolean(KEY_GREETINGS_ENABLED, true)) {
            _greetingsEnabled.value = true
        }
        if (!prefs.contains(KEY_ABOUT_FOLLOWUPS_ENABLED) || prefs.getBoolean(KEY_ABOUT_FOLLOWUPS_ENABLED, true)) {
            _aboutFollowUpsEnabled.value = true
        }
        startVisitIfIdle()
    }

    /** Yoin Labs' switch: on starts a visit now (as [optIn]); off stops Nano at once. Kept lines stay. */
    fun setOptedIn(on: Boolean) {
        if (on) {
            prefs.edit {
                putBoolean(KEY_OPTED_IN, true)
                putBoolean(KEY_INTRO_SEEN, true)
            }
            _optedIn.value = true
            _introSeen.value = true
            if (inForeground()) startVisitIfIdle()
            return
        }
        prefs.edit {
            putBoolean(KEY_OPTED_IN, false)
            putBoolean(KEY_INTRO_SEEN, true)
        }
        _optedIn.value = false
        _introSeen.value = true
        if (!_greetingsEnabled.value) {
            cancelVisit()
        }
    }

    /** Yoin Labs' switch for pre-generated 3-slot Home greetings. */
    fun setGreetingsEnabled(on: Boolean) {
        prefs.edit { putBoolean(KEY_GREETINGS_ENABLED, on) }
        _greetingsEnabled.value = on
        if (on && inForeground()) {
            // Not startVisitIfIdle: a lyric visit under way is past the greetings and would skip them.
            restartVisit()
        } else if (!on && !_optedIn.value) {
            cancelVisit()
        }
    }

    /** Yoin Labs' switch for About -> Ask Gemini on-device follow-up questions. */
    fun setAboutFollowUpsEnabled(on: Boolean) {
        prefs.edit { putBoolean(KEY_ABOUT_FOLLOWUPS_ENABLED, on) }
        _aboutFollowUpsEnabled.value = on
    }

    private val _unavailableReason = MutableStateFlow<String?>(null)

    /** AICore's reason for the last UNAVAILABLE, if it gave one (Yoin Labs shows it small, for bug reports). */
    val unavailableReason: StateFlow<String?> = _unavailableReason.asStateFlow()

    private val _downloading = MutableStateFlow(false)

    /** A download started from Yoin Labs is running. */
    val downloading: StateFlow<Boolean> = _downloading.asStateFlow()

    private val _downloadFailure = MutableStateFlow<String?>(null)

    /**
     * Why the last model download ended without the model, in AICore's words (the diagnostics page shows it under
     * Download model and copies it). Gone when the next download from Labs starts, and once the model is ready.
     */
    val downloadFailure: StateFlow<String?> = _downloadFailure.asStateFlow()

    private var check: Job? = null

    /** Ask AICore again now (Yoin Labs opening, or its "Check again"); a check already running is left to finish. */
    fun checkNow() {
        if (check?.isActive == true || _downloading.value) return
        check = scope.launch { checkStatus() }
    }

    /**
     * Yoin Labs' download button: fetch Nano now on any network (the user asked; the automatic fetch waits for
     * Wi-Fi). AICore keeps going on its side if Yoin closes.
     */
    fun downloadNow() {
        if (_downloading.value) return
        _downloading.value = true
        _downloadFailure.value = null
        scope.launch {
            try {
                publishStatus(NanoStatus.DOWNLOADING)
                note("Downloading the model (from Labs)…")
                download()
            } finally {
                _downloading.value = false
            }
            val nano = checkStatus()
            note("Nano after download: $nano")
            // Only while Yoin is still in front; otherwise the next onStart picks it up.
            if (nano == NanoStatus.AVAILABLE && (_optedIn.value || _greetingsEnabled.value) && inForeground()) {
                startVisitIfIdle()
            }
        }
    }

    private fun inForeground(): Boolean =
        ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    /** Fetches the model, keeping AICore's reason when it doesn't arrive. */
    private suspend fun download(): Boolean {
        val fetched = model.download()
        _downloadFailure.value = if (fetched) null else model.downloadFailure
        return fetched
    }

    private suspend fun checkStatus(): NanoStatus {
        val nano = model.status()
        _unavailableReason.value = if (nano == NanoStatus.UNAVAILABLE) model.unavailableReason else null
        // The model is here after all (AICore carried on by itself): the old failure explains nothing now.
        if (nano == NanoStatus.AVAILABLE) _downloadFailure.value = null
        publishStatus(nano)
        return nano
    }

    /** From the intro: not now (or, on a phone without Nano, understood). */
    fun dismissIntro() {
        prefs.edit { putBoolean(KEY_INTRO_SEEN, true) }
        _introSeen.value = true
    }

    /** Bumped after each new highlight, so a display can refresh. */
    private val _revision = MutableStateFlow(0L)
    val revision: StateFlow<Long> = _revision.asStateFlow()

    fun start() {
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) = onForeground()

                override fun onStop(owner: LifecycleOwner) = onBackground()
            },
        )
    }

    internal fun onForeground() {
        startVisitIfIdle()
        watchAccount()
    }

    internal fun onBackground() {
        // Leaving the foreground: AICore would refuse the next call anyway. A pick in flight is
        // dropped, never half-written.
        stopWatchingAccount()
        cancelVisit()
    }

    private suspend fun runVisit() {
        // Nano's status first, before waiting on the account: Home and Yoin Labs need it even when no account is
        // ready yet, and it costs no inference (a Pixel 11 Pro never showed the section, 11-09).
        var nano = checkStatus()
        note("Nano: $nano")
        profileStartupDone.first { it }
        val wantsLyrics = _optedIn.value
        val wantsGreetings = _greetingsEnabled.value && homeGreetingStore != null
        if (!wantsGreetings) homeGreetingStore?.let { noteGreetings("skipped: switch off", it) }
        if (!wantsLyrics && !wantsGreetings) {
            note("Waiting for the opt-in")
            return
        }
        if (nano == NanoStatus.DOWNLOADABLE && onUnmeteredNetwork()) {
            // A supported phone that hasn't fetched Nano yet: ask AICore for it (Wi-Fi only), then look again.
            note("Downloading the model…")
            download()
            nano = checkStatus()
            note("Nano after download: $nano")
        }
        val greetings = homeGreetingStore.takeIf { wantsGreetings }
        if (nano != NanoStatus.AVAILABLE) {
            greetings?.let { noteGreetings("skipped: model ${nano.name.lowercase()}", it) }
            return
        }
        notingAStop("stopped before it began", greetings) {
            delay(if (testMode) TEST_START_DELAY_MS else START_DELAY_MS)
        }

        // Generate today's 3-slot Home greetings once per day before the lyric queue so subsequent opens are instant.
        if (_greetingsEnabled.value && homeGreetingStore != null) {
            if (!runDailyGreetings(homeGreetingStore)) return
            // In the evening the next day's too: its first opening is over before a visit could write a line.
            if (homeGreetingStore.writesNextDay() && _greetingsEnabled.value) {
                if (!runNextDayGreetings(homeGreetingStore)) return
            }
        }

        if (!_optedIn.value) return
        var done = 0
        val queue = buildQueue()
        note("Queue: ${queue.size} songs")
        val perVisit = if (testMode) TEST_PER_VISIT_LIMIT else NanoBudget.PER_VISIT_LIMIT
        for (entry in queue) {
            if (done >= perVisit) break
            if (!deviceIsRelaxed()) {
                note("Paused: phone warm, battery saver or low battery")
                break
            }
            val now = clock()
            if (!testMode && !budget().allowsLyrics(now, today(now))) break
            // Switched accounts mid-visit: the rest of the queue belongs to the old one.
            if (!stillActive(entry)) break
            val started = clock()
            val outcome = process(entry)
            note("${entry.title}: ${outcome.name.lowercase()} (${clock() - started} ms)")
            if (outcome == Outcome.STOP) break
            if (outcome == Outcome.PICKED || outcome == Outcome.UNUSABLE) done++
            delay(if (testMode) TEST_GAP_MS else NanoBudget.GAP_MS)
        }
        note("Visit done: $done")
    }

    private suspend fun runDailyGreetings(store: HomeGreetingStore): Boolean {
        val profileId = repository.currentProfileId()
        val provider = repository.currentProviderId()
        if (profileId == null || provider == null) {
            noteGreetings("skipped: account not ready", store)
            return true
        }
        if (!store.needsGeneration(profileId)) {
            noteGreetings(store.idleReason(profileId), store)
            return true
        }
        return askForGreetings(
            store = store,
            allowed = { now -> budget().allows(now, today(now)) },
            idle = { store.idleReason(profileId) },
        ) { store.generateIfNeeded(profileId, provider, playHistoryDao, model) }
    }

    /** The next day's lines, once today's own are settled ([HomeGreetingSchedule.nextDaySkip]); a log line of its own. */
    private suspend fun runNextDayGreetings(store: HomeGreetingStore): Boolean {
        val profileId = repository.currentProfileId() ?: return true
        val provider = repository.currentProviderId() ?: return true
        store.nextDaySkip(profileId)?.let { reason ->
            noteGreetings(NEXT_DAY + reason, store)
            return true
        }
        return askForGreetings(
            store = store,
            allowed = { now -> budget().allowsNextDay(now, today(now)) },
            idle = { store.nextDaySkip(profileId) ?: "skipped: past midnight" },
            about = NEXT_DAY,
        ) { store.generateNextDay(profileId, provider, playHistoryDao, model) }
    }

    /** One [ask] under the visit's guards, its log line (after [about]) and its cost; false ends the visit. */
    private suspend fun askForGreetings(
        store: HomeGreetingStore,
        allowed: (Long) -> Boolean,
        idle: () -> String,
        about: String = "",
        ask: suspend () -> HomeGreetingStore.GenerationOutcome,
    ): Boolean {
        if (!deviceIsRelaxed()) {
            noteGreetings(about + "skipped: phone warm, battery saver or low battery", store)
            return false
        }
        if (!testMode && !allowed(clock())) {
            noteGreetings(about + "skipped: today's budget is spent or AICore asked to wait", store)
            return false
        }
        val outcome = notingAStop(about + "stopped while the model wrote", store, ask)
        val said = when (outcome) {
            HomeGreetingStore.GenerationOutcome.ALREADY_READY -> idle()
            HomeGreetingStore.GenerationOutcome.FAILED -> "failed (code ${store.lastErrorCode ?: "none"})"
            else -> outcome.name.lowercase().replace('_', ' ')
        }
        noteGreetings(about + said, store, store.lastPassed)
        return when (outcome) {
            HomeGreetingStore.GenerationOutcome.GENERATED,
            HomeGreetingStore.GenerationOutcome.UNUSABLE -> {
                writeBudget(budget().afterSuccess(today(clock())))
                delay(if (testMode) TEST_GAP_MS else NanoBudget.GAP_MS)
                true
            }
            HomeGreetingStore.GenerationOutcome.BUSY -> {
                writeBudget(budget().afterBusy(clock(), today(clock())))
                false
            }
            HomeGreetingStore.GenerationOutcome.QUOTA_EXHAUSTED -> {
                writeBudget(budget().afterQuotaExhausted(today(clock())))
                false
            }
            HomeGreetingStore.GenerationOutcome.NOT_FOREGROUND -> false
            HomeGreetingStore.GenerationOutcome.ALREADY_READY,
            HomeGreetingStore.GenerationOutcome.FAILED -> true
        }
    }

    /** A song to work on, with what's needed to show it later without the network. */
    private data class Entry(
        val profileId: String,
        val provider: String,
        val songId: String,
        val title: String,
        val artist: String,
        val album: String,
        val albumId: String,
        val coverArtId: String?,
        val durationMs: Long,
    )

    private enum class Outcome { PICKED, UNUSABLE, SKIPPED, STOP }

    private suspend fun buildQueue(): List<Entry> {
        val profileId = repository.currentProfileId() ?: return emptyList()
        val provider = repository.currentProviderId() ?: return emptyList()
        val now = clock()
        val settled = dao.settledSongIds(
            profileId,
            provider,
            retryAfter = now - RETRY_UNUSABLE_AFTER_MS,
            fingerprintPrefix = LyricHighlightPrompt.PROMPT_VERSION,
        ).toHashSet()
        val out = ArrayList<Entry>()

        currentTrack()?.takeIf { it.id.provider == provider && it.id.rawId !in settled }?.let { track ->
            out += track.toEntry(profileId)
        }

        val history = LyricHighlightSignals.load(dao, profileId, provider, now)
        val byId = history.rows
        val fresh = freshTracks(profileId, provider, played = byId.keys, settled = settled)
        val pools = LyricHighlightSelector.pools(history.signals.values.toList(), fresh.map { it.first }, now)
        val queue = LyricHighlightSelector.processingQueue(
            pools,
            skip = settled + out.map(Entry::songId),
            limit = NanoBudget.PER_VISIT_LIMIT * 2,
        )
        val freshById = fresh.associate { it.first.songId to it.second }
        for (candidate in queue) {
            val row = byId[candidate.songId]
            out += when {
                row != null -> Entry(
                    profileId, provider, row.songId, row.title, row.artist, row.album, row.albumId,
                    row.coverArtId, row.durationMs,
                )
                else -> freshById[candidate.songId] ?: continue
            }
        }
        // Nothing heard or rated on this phone yet (a new install, or someone who listens elsewhere): start from
        // what the server knows, so the section isn't empty for days.
        if (out.isEmpty()) out += serverSeed(profileId, provider, skip = settled)
        return out
    }

    /**
     * Songs from the server's own lists: its most played and recently played albums (plays from every device
     * count there), a few tracks each, then random songs to fill up. Only when this phone has nothing of its own.
     */
    private suspend fun serverSeed(profileId: String, provider: String, skip: Set<String>): List<Entry> {
        val albums = LinkedHashMap<String, Album>()
        for (type in listOf("frequent", "recent")) {
            val list = withTimeoutOrNull(ALBUM_TIMEOUT_MS) {
                runSuspendCatching { repository.getAlbumList(type = type, size = SEED_ALBUMS) }.getOrNull()
            }.orEmpty()
            list.filter { it.id.provider == provider }.forEach { albums.putIfAbsent(it.id.rawId, it) }
        }
        val out = ArrayList<Entry>()
        val taken = HashSet(skip)
        for (summary in albums.values.take(SEED_ALBUMS)) {
            val album = withTimeoutOrNull(ALBUM_TIMEOUT_MS) {
                runSuspendCatching { repository.getAlbum(summary.id) }.getOrNull()
            } ?: continue
            album.tracks
                .filter { it.id.provider == provider && taken.add(it.id.rawId) }
                .shuffled()
                .take(SEED_TRACKS_PER_ALBUM)
                .forEach { track ->
                    out += track.toEntry(
                        profileId,
                        albumName = album.name,
                        albumCover = CoverRef.toStorageKey(album.coverArt),
                    )
                }
        }
        if (out.size < SEED_MIN) {
            val random = withTimeoutOrNull(ALBUM_TIMEOUT_MS) {
                runSuspendCatching { repository.getRandomSongs(size = SEED_MIN * 2) }.getOrNull()
            }.orEmpty()
            random.filter { it.id.provider == provider && taken.add(it.id.rawId) }
                .take(SEED_MIN - out.size)
                .forEach { out += it.toEntry(profileId) }
        }
        if (out.isNotEmpty()) note("Seeded ${out.size} songs from the server")
        return out
    }

    /**
     * Unplayed tracks from the best-rated albums (7+), a few albums per visit; the album fetch goes through
     * the repository's detail cache, so a repeat visit is cheap.
     */
    private suspend fun freshTracks(
        profileId: String,
        provider: String,
        played: Set<String>,
        settled: Set<String>,
    ): List<Pair<LyricHighlightSelector.FreshTrack, Entry>> {
        val albums = albumRatingDao.getAllForProfile(provider, profileId)
            .filter { it.rating >= FRESH_MIN_ALBUM_RATING }
            .sortedByDescending { it.rating }
            .take(FRESH_ALBUMS_PER_VISIT)
        val out = ArrayList<Pair<LyricHighlightSelector.FreshTrack, Entry>>()
        for (rating in albums) {
            val album = withTimeoutOrNull(ALBUM_TIMEOUT_MS) {
                runSuspendCatching { repository.getAlbum(MediaId(provider, rating.albumId)) }.getOrNull()
            } ?: continue
            album.tracks
                .filter { it.id.provider == provider && it.id.rawId !in played && it.id.rawId !in settled }
                .take(FRESH_TRACKS_PER_ALBUM)
                .forEach { track ->
                    out += LyricHighlightSelector.FreshTrack(track.id.rawId, rating.rating) to
                        track.toEntry(profileId, albumName = album.name, albumCover = CoverRef.toStorageKey(album.coverArt))
                }
        }
        return out
    }

    private suspend fun process(entry: Entry): Outcome {
        // Outer null: timed out or threw (server down, offline). Not the song's fault, so nothing is recorded.
        val fetched = withTimeoutOrNull(LYRICS_TIMEOUT_MS) {
            runSuspendCatching {
                repository.getLoadedLyrics(
                    MediaId(entry.provider, entry.songId),
                    title = entry.title,
                    artist = entry.artist,
                    durationMs = entry.durationMs.takeIf { it > 0 },
                    anyOrder = true,
                )
            }
        }
        // A timeout most likely means the server is unreachable: end the visit rather than wait on each song.
        if (fetched == null) return Outcome.STOP
        if (fetched.isFailure) return Outcome.SKIPPED
        // The lyrics came from the account active now; drop them if that isn't the entry's.
        if (!stillActive(entry)) return Outcome.STOP
        val lyrics = fetched.getOrNull()
        val prepared = lyrics?.lyrics?.let(LyricHighlightPrompt::prepare)
        if (prepared == null) {
            // Lyric providers swallow their own network errors into "none": only offline is told apart.
            if (lyrics == null && !online()) return Outcome.STOP
            // No lyrics found or too little sung: remember it, retry in a month.
            save(entry, pick = null, fingerprint = null, model = null)
            return Outcome.UNUSABLE
        }
        val existing = dao.get(entry.profileId, entry.provider, entry.songId)
        // The user's own pick stands; Nano never second-guesses it.
        if (existing?.model == USER_PICK) return Outcome.SKIPPED
        if (existing?.text != null && existing.lyricsFingerprint == prepared.fingerprint) return Outcome.SKIPPED

        val userPrompt = LyricHighlightPrompt.userPrompt(entry.title, entry.artist, prepared)
        val now = clock()
        val typed = model.answerTyped(
            schema = LyricHighlightSchema::class,
            userPrompt = userPrompt,
            systemInstruction = LyricHighlightPrompt.SYSTEM_INSTRUCTION,
            maxOutputTokens = LyricHighlightPrompt.MAX_OUTPUT_TOKENS,
            temperature = 0.2f,
            topK = 16,
        )
        return when (typed) {
            is NanoTypedAnswer.Value -> {
                writeBudget(budget().afterSuccess(today(now)))
                if (!stillActive(entry)) return Outcome.STOP
                val pick = LyricHighlightPrompt.parseRange(typed.value.start, typed.value.end, prepared)
                save(entry, pick, prepared.fingerprint, model.baseModelName())
                if (pick != null) {
                    _revision.value = _revision.value + 1
                    Outcome.PICKED
                } else {
                    Log.i(TAG, "Unusable structured range for ${entry.songId}: ${typed.value.start}..${typed.value.end}")
                    note("Odd range: ${typed.value.start}..${typed.value.end}")
                    Outcome.UNUSABLE
                }
            }
            NanoTypedAnswer.Unsupported -> {
                val prompt = LyricHighlightPrompt.SYSTEM_INSTRUCTION + "\n\n" + userPrompt
                when (val answer = model.answer(prompt)) {
                    is NanoAnswer.Text -> {
                        writeBudget(budget().afterSuccess(today(now)))
                        if (!stillActive(entry)) return Outcome.STOP
                        val pick = LyricHighlightPrompt.parse(answer.text, prepared)
                        save(entry, pick, prepared.fingerprint, model.baseModelName())
                        if (pick != null) {
                            _revision.value = _revision.value + 1
                            Outcome.PICKED
                        } else {
                            Log.i(TAG, "Unusable answer for ${entry.songId}: ${answer.text.take(80)}")
                            note("Odd answer: ${answer.text.take(40)}")
                            Outcome.UNUSABLE
                        }
                    }
                    NanoAnswer.Busy -> {
                        note("AICore busy: backing off")
                        writeBudget(budget().afterBusy(now, today(now)))
                        Outcome.STOP
                    }
                    NanoAnswer.QuotaExhausted -> {
                        note("Battery quota used up for today")
                        writeBudget(budget().afterQuotaExhausted(today(now)))
                        Outcome.STOP
                    }
                    NanoAnswer.NotForeground -> Outcome.STOP
                    is NanoAnswer.Failed -> {
                        note("Nano failed: code ${answer.code}")
                        Outcome.SKIPPED
                    }
                }
            }
            NanoTypedAnswer.Busy -> {
                note("AICore busy: backing off")
                writeBudget(budget().afterBusy(now, today(now)))
                Outcome.STOP
            }
            NanoTypedAnswer.QuotaExhausted -> {
                note("Battery quota used up for today")
                writeBudget(budget().afterQuotaExhausted(today(now)))
                Outcome.STOP
            }
            NanoTypedAnswer.NotForeground -> Outcome.STOP
            is NanoTypedAnswer.Failed -> {
                note("Nano failed: code ${typed.code}")
                Outcome.SKIPPED
            }
        }
    }

    private suspend fun save(entry: Entry, pick: LyricHighlightPrompt.Pick?, fingerprint: String?, model: String?) {
        val previous = dao.get(entry.profileId, entry.provider, entry.songId)
        // A failed try never replaces a line already picked (a lyric source down, an odd answer), and nothing
        // replaces one the user picked themselves.
        if (pick == null && previous?.text != null) return
        if (previous?.model == USER_PICK) return
        dao.upsert(
            LyricHighlight(
                profileId = entry.profileId,
                provider = entry.provider,
                songId = entry.songId,
                title = entry.title,
                artist = entry.artist,
                album = entry.album,
                albumId = entry.albumId,
                coverArtId = entry.coverArtId,
                durationMs = entry.durationMs,
                text = pick?.text,
                startMs = pick?.startMs,
                lyricsFingerprint = fingerprint,
                model = model,
                attemptedAt = clock(),
                lastShownAt = previous?.lastShownAt,
            ),
        )
    }

    /**
     * Lines the user shared or saved from the lyrics page (owner 2026-11-08: they liked them, so they are
     * candidates too). Kept as this song's highlight, marked [USER_PICK], over whatever Nano picked; the first
     * [MAX_USER_PICK_LINES] lines, from the first one's time. Only for the song playing now, which is where
     * the lyrics page's pick comes from.
     */
    fun keepUserPick(songId: String, lines: List<String>, startMs: Long?) {
        val text = lines.map(String::trim).filter(String::isNotEmpty).take(MAX_USER_PICK_LINES).joinToString("\n")
        if (text.isEmpty()) return
        scope.launch {
            val track = currentTrack()?.takeIf { it.id.toString() == songId || it.id.rawId == songId } ?: return@launch
            val profileId = repository.currentProfileId() ?: return@launch
            if (repository.currentProviderId() != track.id.provider) return@launch
            val entry = track.toEntry(profileId)
            val previous = dao.get(entry.profileId, entry.provider, entry.songId)
            dao.upsert(
                LyricHighlight(
                    profileId = entry.profileId,
                    provider = entry.provider,
                    songId = entry.songId,
                    title = entry.title,
                    artist = entry.artist,
                    album = entry.album,
                    albumId = entry.albumId,
                    coverArtId = entry.coverArtId ?: previous?.coverArtId,
                    durationMs = entry.durationMs,
                    text = text,
                    startMs = startMs,
                    lyricsFingerprint = null,
                    model = USER_PICK,
                    attemptedAt = clock(),
                    lastShownAt = previous?.lastShownAt,
                ),
            )
            note("Kept your pick: ${entry.title}")
            _revision.value = _revision.value + 1
        }
    }

    private fun publishStatus(nano: NanoStatus) {
        if (_status.value == nano) return
        _status.value = nano
        prefs.edit { putString(KEY_STATUS, nano.name) }
    }

    private fun stillActive(entry: Entry): Boolean =
        repository.currentProfileId() == entry.profileId && repository.currentProviderId() == entry.provider

    private fun network(): NetworkCapabilities? {
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return null
        return connectivity.getNetworkCapabilities(connectivity.activeNetwork)
    }

    private fun online(): Boolean = network()?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true

    private fun onUnmeteredNetwork(): Boolean =
        network()?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true

    /** No inference on a warm phone, on battery saver, or on a low battery that isn't charging. */
    private fun deviceIsRelaxed(): Boolean {
        val power = context.getSystemService(PowerManager::class.java)
        if (power != null) {
            if (power.isPowerSaveMode) return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                power.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE
            ) {
                return false
            }
        }
        val battery = context.getSystemService(BatteryManager::class.java) ?: return true
        if (battery.isCharging) return true
        val percent = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        return percent <= 0 || percent >= MIN_BATTERY_PERCENT
    }

    private fun today(now: Long): Long = NanoBudget.dayOf(now, TimeZone.getDefault().getOffset(now))

    private fun budget(): NanoBudget = NanoBudget(
        day = prefs.getLong(KEY_DAY, 0L),
        usedToday = prefs.getInt(KEY_USED, 0),
        pausedUntil = prefs.getLong(KEY_PAUSED_UNTIL, 0L),
        busyStreak = prefs.getInt(KEY_BUSY_STREAK, 0),
        quotaExhaustedDay = prefs.getLong(KEY_QUOTA_DAY, -1L),
    )

    private fun writeBudget(budget: NanoBudget) {
        prefs.edit {
            putLong(KEY_DAY, budget.day)
            putInt(KEY_USED, budget.usedToday)
            putLong(KEY_PAUSED_UNTIL, budget.pausedUntil)
            putInt(KEY_BUSY_STREAK, budget.busyStreak)
            putLong(KEY_QUOTA_DAY, budget.quotaExhaustedDay)
        }
    }

    private fun Track.toEntry(profileId: String, albumName: String? = null, albumCover: String? = null) = Entry(
        profileId = profileId,
        provider = id.provider,
        songId = id.rawId,
        title = title.orEmpty(),
        artist = artist.orEmpty(),
        album = album ?: albumName.orEmpty(),
        albumId = albumId?.rawId.orEmpty(),
        coverArtId = CoverRef.toStorageKey(coverArt) ?: albumCover,
        durationMs = (durationSec ?: 0) * 1000L,
    )

    companion object {
        private const val TAG = "LyricHighlights"
        private const val PREFS = "lyric_highlights"
        private const val KEY_STATUS = "nano_status"
        private const val KEY_OPTED_IN = "opted_in"
        private const val KEY_GREETINGS_ENABLED = "greetings_enabled"
        private const val KEY_ABOUT_FOLLOWUPS_ENABLED = "about_followups_enabled"
        private const val KEY_INTRO_SEEN = "intro_seen"
        private const val KEY_DAY = "budget_day"
        private const val KEY_USED = "budget_used"
        private const val KEY_PAUSED_UNTIL = "budget_paused_until"
        private const val KEY_BUSY_STREAK = "budget_busy_streak"
        private const val KEY_QUOTA_DAY = "budget_quota_day"

        /** After coming to the foreground: launch, Home and the feed go first. */
        /** [LyricHighlight.model] of a line the user picked themselves. */
        const val USER_PICK = "user"
        const val MAX_USER_PICK_LINES = 4
        const val START_DELAY_MS = 10_000L
        private const val TEST_START_DELAY_MS = 2_000L
        private const val TEST_PER_VISIT_LIMIT = 15
        private const val TEST_GAP_MS = 2_000L
        private const val EVENT_LIMIT = 8

        /** Before what came of the next day's greetings, in the log. */
        private const val NEXT_DAY = "next day "
        const val MIN_BATTERY_PERCENT = 30

        /** A song that gave nothing usable is tried again after this (lyrics sources add songs). */
        const val RETRY_UNUSABLE_AFTER_MS = 30L * LyricHighlightSelector.DAY_MS

        const val FRESH_MIN_ALBUM_RATING = 7f
        const val FRESH_ALBUMS_PER_VISIT = 3
        const val FRESH_TRACKS_PER_ALBUM = 4
        const val ALBUM_TIMEOUT_MS = 8_000L

        /** A first visit with no local history: albums from the server's lists, tracks from each, and a floor. */
        const val SEED_ALBUMS = 6
        const val SEED_TRACKS_PER_ALBUM = 2
        const val SEED_MIN = 10
        const val LYRICS_TIMEOUT_MS = 10_000L
    }
}

/**
 * Observes foreground/background transitions on [mainDispatcher] while constructing [T] on
 * [buildDispatcher] upon the first [onStart]. Keeping lifecycle state and [onForeground] /
 * [onBackground] calls strictly ordered on Main ensures a quick [onStart] -> [onStop] before
 * lazy construction finishes never starts background work.
 */
internal class LazyForegroundLifecycleObserver<T : Any>(
    private val scope: CoroutineScope,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val buildDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val factory: () -> T,
    private val onForeground: (T) -> Unit,
    private val onBackground: (T) -> Unit,
) : DefaultLifecycleObserver {
    private var foreground = false
    private var instance: T? = null
    private var initJob: Job? = null

    override fun onStart(owner: LifecycleOwner) {
        foreground = true
        val ready = instance
        if (ready != null) {
            onForeground(ready)
            return
        }
        if (initJob?.isActive == true) return
        initJob = scope.launch(mainDispatcher) {
            val built = withContext(buildDispatcher) { factory() }
            instance = built
            if (foreground) {
                onForeground(built)
            }
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        foreground = false
        instance?.let(onBackground)
    }
}
