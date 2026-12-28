package com.gpo.yoin.desktop.app

import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.LyricsPick
import com.gpo.yoin.desktop.data.LyricsProviders
import com.gpo.yoin.desktop.data.StoreData
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.shared.data.lyrics.LyricsCandidate
import com.gpo.yoin.shared.data.lyrics.LyricsResult
import com.gpo.yoin.shared.data.lyrics.LyricsSearchSong
import com.gpo.yoin.shared.data.lyrics.LyricsTranslationResult
import com.gpo.yoin.shared.data.lyrics.ProviderSection
import com.gpo.yoin.shared.data.model.LyricLine
import com.gpo.yoin.shared.data.model.Lyrics
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The lyric tools' logic (Android `LyricsSelection` + `NowPlayingLyricsController`, the desktop's share): picking lines
 * (click, ⇧-click, drag, the 15-line cap), copying with the song's credit, Find lyrics' apply kept per song and winning
 * over the providers next time, pasted lyrics, the next songs fetched ahead (YOI-48), and following the playhead.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DesktopLyricsTest {
    private var savedLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() {
        savedLocale = Locale.getDefault()
        Locale.setDefault(Locale.ENGLISH)
    }

    @AfterTest
    fun tearDown() = Locale.setDefault(savedLocale)

    // ------------------------------------------------------------------ pure helpers

    @Test
    fun toggleRespectsTheCap() {
        val full = (0 until MAX_SELECTED_LYRIC_LINES).toSet()
        assertEquals(setOf(3), toggleLyricLine(emptySet(), 3).selected)
        assertEquals(emptySet(), toggleLyricLine(setOf(3), 3).selected)
        val refused = toggleLyricLine(full, 40)
        assertTrue(refused.hitLimit)
        assertEquals(full, refused.selected)
        // Letting go of a line is always allowed, full or not.
        assertEquals(full - 2, toggleLyricLine(full, 2).selected)
    }

    @Test
    fun rangeGoesEitherWayAndStopsAtTheCap() {
        assertEquals(setOf(2, 3, 4, 5), lyricRange(2, 5).selected)
        assertEquals(setOf(2, 3, 4, 5), lyricRange(5, 2).selected)
        assertEquals(setOf(0, 7, 8), lyricRange(7, 8, base = setOf(0)).selected)
        val capped = lyricRange(0, 40)
        assertTrue(capped.hitLimit)
        assertEquals((0 until MAX_SELECTED_LYRIC_LINES).toSet(), capped.selected)
        // Added from the anchor outwards: dragging up from 30 keeps the lines nearest 30.
        assertEquals((16..30).toSet(), lyricRange(30, 0).selected)
    }

    @Test
    fun clipboardTextHasPassagesTranslationsAndCredit() {
        val lines = listOf("a", "b", "c", "d", "e").mapIndexed { i, t -> LyricLine(i * 1_000L, t) }
        assertEquals("a\nb\n\nd\n\n— Song\nArtist", lyricsClipboardText(lines, setOf(3, 0, 1), title = "Song", artist = "Artist"))
        assertEquals("b\n乙", lyricsClipboardText(lines, setOf(1), mapOf(1 to "乙"), includeTranslation = true))
        assertEquals("b", lyricsClipboardText(lines, setOf(1), mapOf(1 to "乙"), includeTranslation = false))
        assertEquals("c\n\n— Song", lyricsClipboardText(lines, setOf(2, 9), title = "Song", artist = " "))
        assertNull(lyricsCredit(null, "Artist"))
    }

    @Test
    fun editableTextKeepsTimestamps() {
        val lines = listOf(LyricLine(1_230, "one"), LyricLine(62_500, "two"))
        assertEquals("[00:01.23]one\n[01:02.50]two", editableLyricsText(lines, synced = true))
        assertEquals("one\ntwo", editableLyricsText(lines, synced = false))
    }

    // ------------------------------------------------------------------ DesktopLyrics

    private val song = DesktopTrack("s1", DesktopSource.SUBSONIC, "Paper Lanterns", "Kiri Ono", "Harbor Lights", null, 200_000)
    private val next1 = DesktopTrack("s2", DesktopSource.SUBSONIC, "Second", "Kiri Ono", "Harbor Lights", null, 200_000)
    private val next2 = DesktopTrack("s3", DesktopSource.SUBSONIC, "Third", "Kiri Ono", "Harbor Lights", null, 200_000)
    private val auto = Lyrics(true, (0 until 30).map { LyricLine(it * 1_000L, "line $it") })
    private val picked = "[00:01.00]picked one\n[00:02.00]picked two"

    private class Providers(private val auto: Lyrics, private val picked: String) : LyricsProviders {
        val fetched = mutableListOf<String>()
        var searchedFor: LyricsSearchSong? = null
        override suspend fun autoFetch(title: String, artist: String, durationMs: Long?): LyricsResult {
            fetched += title
            return LyricsResult("x", auto, "qq", "qq-1")
        }
        override fun servesNative(providerName: String, targetLanguage: String) = false
        override fun switchCandidates(currentProviderName: String, targetLanguage: String) = emptyList<String>()
        override suspend fun translation(providerName: String, providerSongId: String?, title: String, artist: String): LyricsTranslationResult? = null
        override suspend fun search(query: String, song: LyricsSearchSong): List<ProviderSection> {
            searchedFor = song
            return listOf(
                ProviderSection("netease", listOf(LyricsCandidate("netease", "ne-9", "Paper Lanterns", "Kiri Ono")), null),
                ProviderSection("lrclib", emptyList(), "timeout"),
            )
        }
        override suspend fun fetchSelected(providerName: String, songId: String) =
            if (songId == "ne-9") LyricsResult(picked, com.gpo.yoin.shared.data.lyrics.LrcParser.parse(picked), providerName, songId) else null
    }

    private class Harness(scope: TestScope, val store: LocalStore = LocalStore(null), val providers: Providers) {
        var playing: DesktopTrack? = null
        val snacks = mutableListOf<String>()
        val copied = mutableListOf<String>()
        val tools = DesktopLyrics(
            scope = scope, store = store, providers = { providers }, serverLyrics = { null },
            playing = { playing }, keyOf = { com.gpo.yoin.desktop.data.trackKey(it) }, translationLanguage = { "zh-Hans" },
            snack = { text, _, _, _ -> snacks += text }, copyText = { copied += it }, clock = { 42L },
            io = StandardTestDispatcher(scope.testScheduler), prefetchSettleMs = 2_000L,
        )

        fun play(t: DesktopTrack) {
            playing = t
            tools.onSongChanged(TrackItem(t))
        }
    }

    @Test
    fun selectCopyAndCap() = runTest {
        val h = Harness(this, providers = Providers(auto, picked))
        h.play(song)
        advanceUntilIdle()
        assertEquals(30, h.tools.currentLines().size)

        h.tools.toggle(2)
        assertTrue(h.tools.selecting)
        h.tools.extend(4)
        assertEquals(setOf(2, 3, 4), h.tools.selected)
        h.tools.toggle(9)
        h.tools.copy()
        advanceUntilIdle()
        assertEquals("line 2\nline 3\nline 4\n\nline 9\n\n— Paper Lanterns\nKiri Ono", h.copied.single())
        assertFalse(h.tools.selecting, "copying ends select mode")
        assertEquals("Copied 4 lines", h.snacks.last())

        // A drag past the cap stops at 15 and says so.
        h.tools.dragPick(0, 29, starting = true)
        assertEquals(MAX_SELECTED_LYRIC_LINES, h.tools.selected.size)
        assertTrue(h.tools.hitLimit)
        // Dragging back lets go of the lines it left.
        h.tools.dragPick(0, 3, starting = false)
        assertEquals(setOf(0, 1, 2, 3), h.tools.selected)
        assertFalse(h.tools.hitLimit)

        // One line from its menu: copied alone, no credit fuss beyond the title.
        h.tools.exitSelect()
        h.tools.copy(setOf(5))
        advanceUntilIdle()
        assertEquals("line 5\n\n— Paper Lanterns\nKiri Ono", h.copied.last())
        assertEquals("Copied 1 line", h.snacks.last())

        // A new song: the pick goes.
        h.tools.enterSelect(1)
        h.play(next1)
        assertFalse(h.tools.selecting)
        assertTrue(h.tools.selected.isEmpty())
    }

    @Test
    fun applyIsKeptPerSongAndWinsNextTime() = runTest {
        val store = LocalStore(null)
        val providers = Providers(auto, picked)
        val h = Harness(this, store, providers)
        h.play(song)
        advanceUntilIdle()
        val item = TrackItem(song)
        assertEquals("qq" to "qq-1", h.tools.inUse(item))
        assertEquals("Paper Lanterns Kiri Ono", h.tools.searchQueryFor(item))
        val sections = h.tools.search("Paper Lanterns Kiri Ono", item).getOrThrow()
        assertEquals(LyricsSearchSong("Paper Lanterns", "Kiri Ono", 200_000), providers.searchedFor)
        assertEquals(listOf("netease", "lrclib"), sections.map { it.providerName })

        h.tools.enterSelect(3)
        assertTrue(h.tools.apply(item, "netease", "ne-9"))
        advanceUntilIdle()
        assertEquals(listOf("picked one", "picked two"), h.tools.currentLines().map { it.text })
        assertFalse(h.tools.selecting, "new lyrics end the pick")
        assertEquals("netease" to "ne-9", h.tools.inUse(item))
        assertEquals("Lyrics applied from NetEase", h.snacks.last())
        val kept = store.data.value.lyricsPicks.getValue(item.key)
        assertEquals(LyricsPick(picked, "netease", "ne-9", 42L), kept)

        // A provider without them: false, a toast, nothing changed.
        assertFalse(h.tools.apply(item, "netease", "nope"))
        advanceUntilIdle()
        assertEquals("netease" to "ne-9", h.tools.inUse(item))

        // Another session on the same store: your pick loads, the providers aren't asked.
        val again = Harness(this, store, Providers(auto, picked))
        again.play(song)
        advanceUntilIdle()
        assertEquals(listOf("picked one", "picked two"), again.tools.currentLines().map { it.text })
        assertTrue(again.providers.fetched.isEmpty())
    }

    @Test
    fun pastedLyricsAreKeptAsManual() = runTest {
        val store = LocalStore(null)
        val h = Harness(this, store, Providers(auto, picked))
        h.play(song)
        advanceUntilIdle()
        val item = TrackItem(song)
        assertEquals("[00:00.00]line 0", h.tools.editableText(item).lines().first())
        assertFalse(h.tools.applyText(item, "   "))
        assertTrue(h.tools.applyText(item, "First line\nSecond line"))
        advanceUntilIdle()
        assertEquals(listOf("First line", "Second line"), h.tools.currentLines().map { it.text })
        assertEquals(LyricsPick.MANUAL, store.data.value.lyricsPicks.getValue(item.key).provider)
        assertEquals("First line\nSecond line", h.tools.editableText(item))
        assertEquals("Lyrics applied", h.snacks.last())
    }

    @Test
    fun picksAreCapped() {
        val store = LocalStore(null)
        repeat(StoreData.MAX_LYRICS_PICKS + 5) { i -> store.putLyricsPick("k$i", LyricsPick("x", "qq", null, i.toLong())) }
        val picks = store.data.value.lyricsPicks
        assertEquals(StoreData.MAX_LYRICS_PICKS, picks.size)
        assertNull(picks["k0"], "the oldest pick goes first")
        assertNotNull(picks["k${StoreData.MAX_LYRICS_PICKS + 4}"])
    }

    @Test
    fun nextSongsAreFetchedAheadOnceTheQueueSettles() = runTest {
        val providers = Providers(auto, picked)
        val h = Harness(this, providers = providers)
        h.play(song)
        advanceUntilIdle()
        h.tools.prefetch(listOf(TrackItem(next1), TrackItem(next2)))
        advanceTimeBy(1_000)
        runCurrent()
        // The queue changed within the settle: the first plan never ran.
        h.tools.prefetch(listOf(TrackItem(next2)))
        advanceTimeBy(1_500)
        runCurrent()
        assertEquals(listOf("Paper Lanterns"), providers.fetched)
        advanceUntilIdle()
        assertEquals(listOf("Paper Lanterns", "Third"), providers.fetched)
        assertNotNull(h.tools.cached(TrackItem(next2).key))
        // It plays: shown at once, not fetched again.
        h.play(next2)
        assertEquals(30, h.tools.currentLines().size)
        advanceUntilIdle()
        assertEquals(2, providers.fetched.size)
    }

    @Test
    fun aScrollLetsGoUntilRecenter() = runTest {
        val h = Harness(this, providers = Providers(auto, picked))
        h.play(song)
        advanceUntilIdle()
        assertTrue(h.tools.following)
        h.tools.userScrolled()
        assertFalse(h.tools.following)
        val tick = h.tools.recenterTick
        h.tools.recenter()
        assertTrue(h.tools.following)
        assertEquals(tick + 1, h.tools.recenterTick)
        h.tools.userScrolled()
        h.play(next1)
        assertTrue(h.tools.following, "a new song follows again")
    }
}
