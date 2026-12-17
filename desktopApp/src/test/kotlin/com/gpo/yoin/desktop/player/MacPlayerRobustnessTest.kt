package com.gpo.yoin.desktop.player

import com.gpo.yoin.shared.data.StreamQuality
import kotlinx.coroutines.launch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Navidrome playback robustness on [MacDesktopPlayer] over the fake native layer (Mac 0.8 WP5): stream URLs per
 * quality and format ([MacStreams]), a song that fails is skipped with a notice and three in a row stop, a dropped or
 * stalled stream waits and loads again at its position; and gapless play-mode changes (WP6).
 */
class MacPlayerRobustnessTest {
    private var now = 10_000L
    private val native = FakeMacPlayerNative()

    /** The reconnect retries, run by hand: (delay, block). */
    private val scheduled = mutableListOf<Pair<Long, () -> Unit>>()
    private val cancelled = mutableSetOf<Int>()
    private val player = MacDesktopPlayer(native, { now }, kotlin.random.Random(7)) { delay, block ->
        val i = scheduled.size
        scheduled += delay to block
        Cancellable { cancelled += i }
    }
    private val notices = mutableListOf<PlayerNotice>()

    init {
        // The notices flow is hot: collect it from the start, on the caller's thread.
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined).launch { player.notices.collect { notices += it } }
    }

    private fun nd(id: String, suffix: String? = "flac", kbps: Int? = 980, dur: Long = 200_000) = DesktopTrack(
        id, DesktopSource.SUBSONIC, "ND $id", "Artist", durationMs = dur,
        streamUrl = "http://nd/rest/stream.view?u=demo&t=tok&s=salt&id=$id", suffix = suffix, bitRateKbps = kbps,
    )

    private fun am(id: String) = DesktopTrack(id, DesktopSource.APPLE_MUSIC, "AM $id", "Artist", durationMs = 200_000)

    private val s get() = player.state.value
    private fun gen() = native.lastQueue.generation
    private fun state(index: Int, pos: Long, playing: Boolean = true) =
        native.emit(MacPlayerEvent.State(MacEngine.AV, gen(), playing, index, pos, null, ""))
    private fun error(index: Int, message: String = "AVFoundationErrorDomain -11850") =
        native.emit(MacPlayerEvent.Error(MacEngine.AV, gen(), index, message))
    private fun runRetry() = scheduled.withIndex().last { it.index !in cancelled }.value.second()

    // ------------------------------------------------------------------ stream URLs

    @Test
    fun aFlacStreamsAsTheFileAtOriginal() {
        player.play(listOf(nd("a")), 0)
        assertEquals(listOf(nd("a").streamUrl), native.lastQueue.items)
    }

    @Test
    fun anOpusFileIsTranscodedToMp3EvenAtOriginal() {
        player.play(listOf(nd("o", suffix = "opus", kbps = 160)), 0)
        val url = native.lastQueue.items.single()
        assertTrue(url.startsWith("http://nd/rest/stream.view?u=demo&t=tok&s=salt&id=o&"), url)
        assertTrue("maxBitRate=320" in url && "format=mp3" in url && "estimateContentLength=true" in url, url)
    }

    @Test
    fun aCapTranscodesWhatIsOverItAndLeavesWhatIsUnder() {
        player.setStreamQuality(StreamQuality.Kbps192)
        player.play(listOf(nd("f"), nd("m", suffix = "mp3", kbps = 128), nd("w", suffix = "wma", kbps = 128)), 0)
        val (flac, mp3, wma) = native.lastQueue.items
        assertTrue("maxBitRate=192&format=mp3&estimateContentLength=true" in flac, flac)
        assertEquals(nd("m", suffix = "mp3", kbps = 128).streamUrl, mp3)
        assertTrue("maxBitRate=192&format=mp3" in wma, wma)
    }

    @Test
    fun aNewQualityAppliesFromTheNextSongThatLoads() {
        player.play(listOf(nd("a"), nd("b")), 0)
        player.setStreamQuality(StreamQuality.Kbps128)
        assertEquals(nd("a").streamUrl, native.lastQueue.items[0], "what's loaded keeps its stream")
        player.playNext(listOf(nd("c")))
        assertTrue("maxBitRate=128" in native.calls.last(), native.calls.last())
    }

    @Test
    fun streamPlansFollowAndroidAndAvFoundation() {
        assertTrue(MacStreams.avPlayable("FLAC"))
        assertTrue(MacStreams.avPlayable("m4a"))
        assertTrue(MacStreams.avPlayable(null, "audio/mpeg"))
        assertTrue(MacStreams.avPlayable(null, null), "unknown: try the file")
        for (s in listOf("ogg", "oga", "opus", "ape", "wma", "wv", "mpc", "dsf", "dff")) assertFalse(MacStreams.avPlayable(s), s)
        assertFalse(MacStreams.avPlayable(null, "audio/ogg"))
        assertNull(MacStreams.plan(StreamQuality.Original, "flac", 980).maxBitRateKbps)
        assertEquals(320, MacStreams.plan(StreamQuality.Original, "ogg", 192).maxBitRateKbps)
        assertEquals(192, MacStreams.plan(StreamQuality.Kbps192, "flac", null).maxBitRateKbps, "unknown rate: capped")
        assertNull(MacStreams.plan(StreamQuality.Kbps320, "mp3", 320).maxBitRateKbps, "at the cap: the file")
        // An old transcode on the URL is replaced, not doubled.
        val again = MacStreams.urlFor("http://x/rest/stream?id=1&maxBitRate=128&format=opus&t=a", MacStreams.plan(StreamQuality.Kbps192, "flac", null), null)
        assertEquals("http://x/rest/stream?id=1&t=a&maxBitRate=192&format=mp3", again)
    }

    // ------------------------------------------------------------------ errors skip

    @Test
    fun aSongThatFailsIsSkippedWithANotice() {
        player.play(listOf(nd("a"), nd("b"), nd("c")), 0)
        val queues = native.queues.size
        error(0)
        assertEquals(1, s.index)
        assertTrue(s.isPlaying)
        assertEquals(queues + 1, native.queues.size, "the next song loads afresh")
        assertEquals(1, native.lastQueue.start)
        assertEquals(listOf<PlayerNotice>(PlayerNotice.Skipped(nd("a"))), notices)
    }

    @Test
    fun threeFailuresInARowStopWithANotice() {
        player.setPlayMode(PlayMode.REPEAT_ALL)
        player.play((0 until 6).map { nd("$it") }, 0)
        error(0)
        error(native.lastQueue.start)
        val queues = native.queues.size
        error(native.lastQueue.start)
        assertEquals(queues, native.queues.size, "nothing more loads")
        assertFalse(s.isPlaying)
        assertEquals(2, s.index)
        assertTrue(s.error != null)
        assertTrue("stop(AV)" in native.calls)
        assertEquals(listOf(PlayerNotice.Skipped(nd("0")), PlayerNotice.Skipped(nd("1")), PlayerNotice.Stopped(nd("2"), 3)), notices)
        // Play again tries the song once more.
        player.resume()
        assertEquals(queues + 1, native.queues.size)
        assertTrue(s.isPlaying)
    }

    @Test
    fun aSongThatPlaysEndsTheRunOfFailures() {
        player.play((0 until 6).map { nd("$it") }, 0)
        error(0)
        error(native.lastQueue.start)
        state(native.lastQueue.start, 5_000) // song 2 plays
        error(native.lastQueue.start)
        error(native.lastQueue.start)
        assertTrue(s.isPlaying, "only two in a row since song 2 played")
        assertEquals(4, s.index)
    }

    @Test
    fun theLastSongFailingStopsWithoutRepeat() {
        player.play(listOf(nd("a"), nd("b")), 1)
        error(1)
        assertFalse(s.isPlaying)
        assertEquals(listOf<PlayerNotice>(PlayerNotice.Stopped(nd("b"), 1)), notices)
    }

    @Test
    fun aSongAheadThatFailedIsSkippedWhenReached() {
        player.play(listOf(nd("a"), nd("b"), nd("c")), 0)
        error(1) // b failed while preloading
        assertEquals(0, s.index)
        assertTrue(notices.isEmpty())
        state(1, 0) // the engine reached it
        assertEquals(2, s.index)
        assertEquals(listOf<PlayerNotice>(PlayerNotice.Skipped(nd("b"))), notices)
    }

    // ------------------------------------------------------------------ failures are logged

    @Test
    fun anAppleMusicSingleThatCantPlayStopsAndLogsWhy() {
        // A single's cover clicked: a one-song queue; MusicKit can't find the song.
        val lines = mutableListOf<String>()
        player.log = { lines += it }
        player.play(listOf(am("1440000001")), 0)
        native.emit(
            MacPlayerEvent.Error(MacEngine.MUSIC_KIT, gen(), 0, "Apple Music song 1440000001 not found (catalog, storefront us)"),
        )
        assertEquals(listOf<PlayerNotice>(PlayerNotice.Stopped(am("1440000001"), 1)), notices)
        assertEquals(1, lines.size, lines.toString())
        val line = lines.single()
        assertTrue("MUSIC_KIT can't play 0 (APPLE_MUSIC 1440000001 \"AM 1440000001\")" in line, line)
        assertTrue("not found (catalog, storefront us)" in line, line)
        assertTrue("stopped" in line, line)
    }

    @Test
    fun aSongTheAccountsContentRestrictionsBlockSaysSo() {
        val lines = mutableListOf<String>()
        player.log = { lines += it }
        player.play(listOf(am("1440000001")), 0)
        native.emit(
            MacPlayerEvent.Error(
                MacEngine.MUSIC_KIT, gen(), 0,
                "${MacPlayerEvent.RESTRICTED_PREFIX}prepareToPlay: NSError ICErrorDomain 3082 [song 1440000001 explicit, storefront jp]",
            ),
        )
        assertEquals(listOf<PlayerNotice>(PlayerNotice.Stopped(am("1440000001"), 1, restricted = true)), notices)
        assertTrue("restricted: prepareToPlay" in lines.single() && "explicit" in lines.single(), lines.toString())
    }

    @Test
    fun aSongMissingFromTheStorefrontsCatalogNamesTheRegion() {
        // Build 4242's log: the library single's catalog id answered 404 in the jp storefront.
        val lines = mutableListOf<String>()
        player.log = { lines += it }
        player.play(listOf(am("1824309845")), 0)
        native.emit(
            MacPlayerEvent.Error(
                MacEngine.MUSIC_KIT, gen(), 0,
                "unavailable(jp): Apple Music song 1824309845 isn't in the jp catalog (404, no equivalent)",
            ),
        )
        assertEquals(listOf<PlayerNotice>(PlayerNotice.Stopped(am("1824309845"), 1, unavailableIn = "jp")), notices)
        assertTrue("unavailable(jp)" in lines.single() && "1824309845" in lines.single(), lines.toString())
    }

    @Test
    fun onlyTheUnavailablePrefixNamesARegion() {
        assertEquals("jp", MacPlayerEvent.unavailableIn("unavailable(jp): x"))
        assertNull(MacPlayerEvent.unavailableIn("resolve: unavailable(jp): x"))
        assertNull(MacPlayerEvent.unavailableIn("Apple Music song 1 not found (library)"))
    }

    @Test
    fun aRestrictedSongAheadIsSkippedSayingSoWhenReached() {
        player.play(listOf(am("a"), am("b"), am("c")), 0)
        native.emit(MacPlayerEvent.Error(MacEngine.MUSIC_KIT, gen(), 1, "${MacPlayerEvent.RESTRICTED_PREFIX}play: 3082"))
        native.emit(MacPlayerEvent.State(MacEngine.MUSIC_KIT, gen(), true, 1, 0, null, "b"))
        assertEquals(listOf<PlayerNotice>(PlayerNotice.Skipped(am("b"), restricted = true)), notices)
        assertEquals(2, s.index)
    }

    // ------------------------------------------------------------------ requests MusicKit dropped for newer ones

    private fun mkError(index: Int, message: String) =
        native.emit(MacPlayerEvent.Error(MacEngine.MUSIC_KIT, gen(), index, message))

    private fun interrupted(step: String) =
        "${MacPlayerEvent.SUPERSEDED_PREFIX}$step: NSError: Error Domain=MPMusicPlayerControllerErrorDomain Code=2 " +
            "\"Queue was interrupted by another queue\" [song 6823102258, storefront jp]"

    @Test
    fun aRequestMusicKitDroppedForANewerOneIsNotASongThatCantPlay() {
        // YOI-138: next and previous clicked fast; MusicKit failed the older request ("Queue was interrupted by another
        // queue", MPMusicPlayerControllerErrorDomain 2) for song 0 while the player was already on song 1.
        val lines = mutableListOf<String>()
        player.log = { lines += it }
        player.play(listOf(am("a"), am("b"), am("c")), 0)
        player.next()
        mkError(0, interrupted("prepareToPlay"))
        player.previous()
        val queues = native.queues.size
        native.emit(MacPlayerEvent.State(MacEngine.MUSIC_KIT, gen(), true, 0, 0, null, "a"))
        assertEquals(0, s.index, "the latest click wins: no skip")
        assertTrue(s.isPlaying)
        assertNull(s.error)
        assertEquals(queues, native.queues.size, "nothing loads again")
        assertTrue(notices.isEmpty(), notices.toString())
        assertTrue(lines.none { "can't play" in it }, lines.toString())
    }

    @Test
    fun theLatestRequestDroppedLoadsItsSongAgainOnce() {
        player.play(listOf(am("a"), am("b"), am("c")), 0)
        player.next()
        val queues = native.queues.size
        mkError(1, interrupted("next"))
        assertEquals(queues + 1, native.queues.size, "song 1 asked for again")
        assertEquals(1, native.lastQueue.start)
        assertTrue(native.lastQueue.autoplay)
        assertEquals(1, s.index)
        assertTrue(s.isPlaying)
        // Dropped again: not retried forever, and still no skip or notice.
        mkError(1, interrupted("prepareToPlay"))
        assertEquals(queues + 1, native.queues.size)
        assertEquals(1, s.index)
        assertFalse(s.isPlaying)
        assertTrue(notices.isEmpty(), notices.toString())
        // A song that really can't play still says why.
        mkError(1, "unavailable(jp): Apple Music song b isn't in the jp catalog (404, no equivalent)")
        assertEquals(listOf<PlayerNotice>(PlayerNotice.Skipped(am("b"), unavailableIn = "jp")), notices)
        assertEquals(2, s.index)
    }

    @Test
    fun aNewClickMayRetryADroppedRequestAgain() {
        player.play(listOf(am("a"), am("b"), am("c")), 0)
        player.next()
        mkError(1, interrupted("next"))
        mkError(1, interrupted("next"))
        player.next()
        val queues = native.queues.size
        mkError(2, interrupted("skip"))
        assertEquals(queues + 1, native.queues.size, "the user's new request gets its own retry")
        assertEquals(2, native.lastQueue.start)
        assertTrue(notices.isEmpty(), notices.toString())
    }

    // ------------------------------------------------------------------ next / previous fast: the last click wins

    /** "BREAK EVEN - EP", in order; the test starts on "Super in Love" with repeat all on (the YOI-138 retest). */
    private val ep = listOf("Pop", "Super in Love", "More", "You're Under Arrest").mapIndexed { i, title ->
        DesktopTrack(
            id = "68231022${50 + i}",
            source = DesktopSource.APPLE_MUSIC,
            title = title,
            artist = "ILLIT",
            album = "BREAK EVEN - EP",
            durationMs = 180_000
        )
    }

    /** MusicKit's state tick, as it arrives at the JVM: possibly late, about an item from before the last click. */
    private fun mkState(index: Int, pos: Long, playing: Boolean = true) =
        native.emit(MacPlayerEvent.State(MacEngine.MUSIC_KIT, gen(), playing, index, pos, 180_000, ep[index].id))

    private fun skips() = native.calls.filter { it.startsWith("skipTo(") || it.startsWith("seek(") }

    @Test
    fun nextPreviousNextClickedFastEndsOnTheLastClickEvenWithLateAndOutOfOrderStates() {
        player.setPlayMode(PlayMode.REPEAT_ALL)
        player.play(ep, 1)
        mkState(1, 4_000) // 0:04 into "Super in Love", as in the retest
        val shown = mutableListOf<String>()
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined).launch {
            player.state.collect { st -> st.current?.title?.let { if (shown.lastOrNull() != it) shown += it } }
        }
        val queues = native.queues.size

        player.next()
        // MusicKit is still on "Super in Love" (its skip is in flight): a tick from before the click arrives.
        mkState(1, 4_500)
        assertEquals(2, s.index, "a tick from before the click doesn't move the queue back")
        player.previous()
        // Its first request lands only now, after the second click: "More", then "Super in Love" again.
        mkState(2, 100)
        mkState(1, 100)
        assertEquals(1, s.index)
        player.next()
        mkState(1, 0)
        mkState(1, 300)
        // The song before ran out as the click went in: the click decides where to go, not the end.
        native.emit(MacPlayerEvent.Ended(MacEngine.MUSIC_KIT, gen()))
        assertEquals(2, s.index)
        // The engine gets there.
        now += 800
        mkState(2, 400)
        now += 500
        mkState(2, 900)

        assertEquals("More", s.current?.title, "the last click wins")
        assertTrue(s.isPlaying)
        assertEquals(400L + 500, s.positionMs)
        assertEquals(
            listOf("skipTo(MUSIC_KIT,2)", "skipTo(MUSIC_KIT,1)", "skipTo(MUSIC_KIT,2)"),
            skips(),
            "steps from each click's own target"
        )
        assertEquals(listOf("Super in Love", "More", "Super in Love", "More"), shown, "no song in between, no flicker")
        assertEquals(queues, native.queues.size, "nothing reloaded")
        assertTrue(notices.isEmpty(), notices.toString())
    }

    @Test
    fun anEngineThatSettlesOnTheWrongSongIsAskedOnceMoreThenFollowed() {
        player.setPlayMode(PlayMode.REPEAT_ALL)
        player.play(ep, 1)
        mkState(1, 1_000)
        player.next()
        player.previous()
        player.next()
        // MusicKit ends up back on "Super in Love" (an older request finished last). Within the settle time: held.
        mkState(1, 0)
        now += MacDesktopPlayer.SKIP_SETTLE_MS - 1
        mkState(1, 500)
        assertEquals(2, s.index)
        assertEquals(3, skips().size)
        // Still there after it: the JVM asks for the last click's song again, once.
        now += 2
        mkState(1, 600)
        assertEquals(2, s.index)
        assertEquals("skipTo(MUSIC_KIT,2)", skips().last())
        assertEquals(4, skips().size)
        mkState(2, 0)
        assertEquals("More", s.current?.title)
        // A skip that is never done isn't held forever: after asking twice the player shows what the engine plays.
        player.next()
        now += MacDesktopPlayer.SKIP_SETTLE_MS
        mkState(2, 3_000)
        assertEquals(3, s.index)
        assertEquals("skipTo(MUSIC_KIT,3)", skips().last())
        now += MacDesktopPlayer.SKIP_SETTLE_MS
        mkState(2, 6_000)
        assertEquals(2, s.index)
        assertEquals(6, skips().size, "no third request")
    }

    @Test
    fun nextPreviousNextAcrossTheWrapOfRepeatAllEndsOnTheLastClick() {
        player.setPlayMode(PlayMode.REPEAT_ALL)
        player.play(ep, 3)
        mkState(3, 4_000) // 0:04 into the last song
        val shown = mutableListOf<String>()
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined).launch {
            player.state.collect { st -> st.current?.title?.let { if (shown.lastOrNull() != it) shown += it } }
        }
        val queues = native.queues.size

        player.next() // wraps to "Pop"
        mkState(3, 4_500) // a tick from before the click
        assertEquals(0, s.index)
        player.previous() // wraps back to the last song
        mkState(0, 50) // the first request lands only now
        assertEquals(3, s.index, "a late state for the click before doesn't win")
        player.next()
        // The middle request lands last; the song before also runs out as the click goes in.
        mkState(3, 0)
        native.emit(MacPlayerEvent.Ended(MacEngine.MUSIC_KIT, gen()))
        assertEquals(0, s.index)
        now += 700
        mkState(0, 300)

        assertEquals("Pop", s.current?.title, "the last click wins across the wrap")
        assertEquals(
            listOf("skipTo(MUSIC_KIT,0)", "skipTo(MUSIC_KIT,3)", "skipTo(MUSIC_KIT,0)"),
            skips(),
            "each click steps from the one before, wrapping in the loaded queue"
        )
        assertEquals(listOf("You're Under Arrest", "Pop", "You're Under Arrest", "Pop"), shown, "no flicker")
        assertEquals(queues, native.queues.size, "nothing reloaded")
        assertTrue(notices.isEmpty(), notices.toString())
    }

    @Test
    fun theLastClickWinsOnTheAvEngineToo() {
        val songs = listOf(nd("a"), nd("b"), nd("c"), nd("d"))
        player.setPlayMode(PlayMode.REPEAT_ALL)
        player.play(songs, 1)
        state(1, 4_000)
        val queues = native.queues.size

        player.next()
        state(1, 4_500) // from before the click
        player.previous()
        state(2, 10) // the first click, reported late
        player.next()
        state(1, 20) // the second click, reported late
        native.emit(MacPlayerEvent.Ended(MacEngine.AV, gen()))
        assertEquals(2, s.index)
        now += 300
        state(2, 300)

        assertEquals("c", s.current?.id)
        assertEquals(listOf("skipTo(AV,2)", "skipTo(AV,1)", "skipTo(AV,2)"), skips())
        assertEquals(queues, native.queues.size, "nothing reloaded")
        assertTrue(notices.isEmpty(), notices.toString())
    }

    @Test
    fun skippedAheadAndStaleFailuresAreLoggedWithoutStreamUrls() {
        val lines = mutableListOf<String>()
        player.log = { lines += it }
        player.play(listOf(nd("a"), nd("b"), nd("c")), 0)
        val first = gen()
        error(1, "AVFoundationErrorDomain -11828") // b, while preloading
        error(0) // a, now
        assertEquals(listOf<PlayerNotice>(PlayerNotice.Skipped(nd("a"))), notices)
        native.emit(MacPlayerEvent.Error(MacEngine.AV, first, 0, "late")) // the old queue's
        assertEquals(3, lines.size, lines.toString())
        assertTrue("error ahead at 1 (SUBSONIC b \"ND b\"): AVFoundationErrorDomain -11828" in lines[0], lines[0])
        assertTrue("can't play 0 (SUBSONIC a \"ND a\")" in lines[1] && "skipped to 1" in lines[1], lines[1])
        assertTrue("ignored: stale queue $first" in lines[2], lines[2])
        assertTrue(lines.none { "stream.view" in it || "salt" in it }, lines.toString())
    }

    // ------------------------------------------------------------------ network loss

    @Test
    fun aDroppedStreamWaitsAndLoadsAgainWhereItWas() {
        player.play(listOf(nd("a"), nd("b")), 0)
        state(0, 30_000)
        val queues = native.queues.size
        error(0, "network: NSURLErrorDomain -1009")
        assertTrue(s.reconnecting)
        assertFalse(s.isPlaying)
        assertEquals(0, s.index, "not skipped")
        assertEquals(30_000, s.positionMs)
        assertEquals(listOf<PlayerNotice>(PlayerNotice.Reconnecting(nd("a"))), notices)
        assertEquals(MacDesktopPlayer.RETRY_DELAYS_MS[0], scheduled.last().first)
        // Still offline: the reload fails the same way, and the next try waits longer (no second notice).
        runRetry()
        assertEquals(queues + 1, native.queues.size)
        assertEquals(30_000, native.lastQueue.positionMs)
        assertTrue(s.reconnecting)
        error(0, "network: NSURLErrorDomain -1009")
        assertEquals(MacDesktopPlayer.RETRY_DELAYS_MS[1], scheduled.last().first)
        assertEquals(1, notices.size)
        // Back online: the song plays on from there.
        runRetry()
        state(0, 30_500)
        state(0, 31_500)
        assertFalse(s.reconnecting)
        assertTrue(s.isPlaying)
        assertEquals(0, s.index)
    }

    @Test
    fun pauseWhileReconnectingStopsTryingAndPlayLoadsAgain() {
        player.play(listOf(nd("a")), 0)
        state(0, 12_000)
        error(0, "network: NSURLErrorDomain -1005")
        player.pause()
        assertTrue(scheduled.indices.all { it in cancelled })
        assertFalse(s.reconnecting)
        val queues = native.queues.size
        player.resume()
        assertEquals(queues + 1, native.queues.size)
        assertEquals(12_000, native.lastQueue.positionMs)
    }

    @Test
    fun aStreamThatStallsIsLoadedAgainAtItsPosition() {
        player.play(listOf(nd("a"), nd("b")), 0)
        state(0, 40_000)
        now += 500
        state(0, 40_500)
        repeat(29) { now += 500; state(0, 40_500) } // "playing", not moving: 14.5 s
        assertFalse(s.reconnecting)
        now += 500
        state(0, 40_500)
        assertTrue(s.reconnecting)
        assertEquals(40_500, s.positionMs)
        runRetry()
        assertEquals(40_500, native.lastQueue.positionMs)
    }

    @Test
    fun pausedSongsAndResumesAreNotStalls() {
        player.play(listOf(nd("a")), 0)
        state(0, 5_000)
        state(0, 5_000, playing = false)
        now += 60_000
        state(0, 5_000, playing = true)
        now += 500
        state(0, 5_000)
        assertFalse(s.reconnecting)
    }

    // ------------------------------------------------------------------ gapless mode changes (WP6)

    @Test
    fun aModeChangeMidSongLeavesTheNextSongEnqueued() {
        player.setPlayMode(PlayMode.REPEAT_ALL)
        val q = (0 until 5).map { nd("$it") }
        player.play(q, 1)
        state(1, 50_000)
        val queues = native.queues.size
        player.setPlayMode(PlayMode.REPEAT_OFF)
        // Same order: what follows is handed over as it was, so AVQueuePlayer keeps every enqueued item.
        assertEquals("replaceAfter(AV,2,${q.drop(2).joinToString("|") { it.streamUrl!! }})", native.calls.last())
        player.setPlayMode(PlayMode.SHUFFLE)
        assertTrue(native.calls.last().startsWith("replaceAfter(AV,2,"))
        assertEquals(queues, native.queues.size, "never reloaded")
        assertTrue(native.calls.none { it.startsWith("endAfterCurrent") || it.startsWith("stop") })
        // The engine plays into the new order by itself; no `ended` → reload in between.
        state(2, 0)
        assertEquals(1, s.index)
        assertEquals(queues, native.queues.size)
    }

    @Test
    fun repeatOneMidSongEmptiesWhatFollowsAndTheEngineLoopsTheSongWithoutAReload() {
        player.setPlayMode(PlayMode.REPEAT_ALL)
        player.play(listOf(nd("a"), nd("b"), nd("c")), 0)
        state(0, 10_000)
        val queues = native.queues.size
        player.setPlayMode(PlayMode.REPEAT_ONE)
        assertEquals(listOf("replaceAfter(AV,1,)", "setRepeatOne(AV,true)"), native.calls.takeLast(2))
        // The song's end: the engine moves onto its copy by itself (YOI-34) — a new play, nothing reloaded.
        state(0, 199_000)
        val serial = s.playSerial
        native.emit(MacPlayerEvent.Looped(MacEngine.AV, gen()))
        assertEquals(serial + 1, s.playSerial, "a repeat is a new play")
        assertEquals(0L, s.positionMs)
        state(0, 500)
        assertEquals(0, s.index)
        assertEquals(queues, native.queues.size, "never reloaded: no gap at the loop")
        assertTrue(native.calls.none { it.startsWith("stop") || it.startsWith("endAfterCurrent") })
        // Back to repeat all from the one-song segment: the rest goes in after it, gapless, and the loop stops.
        player.setPlayMode(PlayMode.REPEAT_ALL)
        assertEquals(
            listOf("replaceAfter(AV,1,${nd("b").streamUrl}|${nd("c").streamUrl})", "setRepeatOne(AV,false)"),
            native.calls.takeLast(2),
        )
        state(1, 0)
        assertEquals(1, s.index)
        assertEquals(queues, native.queues.size)
    }

    @Test
    fun aRepeatOneSongLoadedAfreshLoopsInTheEngine_andAnEndStillPlaysItAgain() {
        player.setPlayMode(PlayMode.REPEAT_ONE)
        player.play(listOf(nd("a"), nd("b")), 1)
        assertEquals(listOf(nd("b").streamUrl), native.lastQueue.items)
        assertEquals("setRepeatOne(AV,true)", native.calls.last())
        // If the engine ends anyway (its copy failed to load), the JVM plays the song again as before.
        val serial = s.playSerial
        native.emit(MacPlayerEvent.Ended(MacEngine.AV, gen()))
        assertEquals(listOf(nd("b").streamUrl), native.lastQueue.items)
        assertEquals(serial + 1, s.playSerial)
        // A stale loop (an older queue) is ignored.
        native.emit(MacPlayerEvent.Looped(MacEngine.AV, gen() - 1))
        assertEquals(serial + 1, s.playSerial)
        assertEquals(MacPlayerEvent.Looped(MacEngine.AV, 9), MacPlayerEvent.parse(6, "1\t9"))
    }

    @Test
    fun aModeChangeStopsAtTheOtherEnginesSongs() {
        player.setPlayMode(PlayMode.REPEAT_ALL)
        player.play(listOf(nd("a"), nd("b"), am("x"), nd("c")), 0)
        player.setPlayMode(PlayMode.REPEAT_OFF)
        assertEquals("replaceAfter(AV,1,${nd("b").streamUrl})", native.calls.last())
        native.emit(MacPlayerEvent.Ended(MacEngine.AV, gen()))
        assertEquals(MacEngine.MUSIC_KIT, native.lastQueue.engine)
    }
}
