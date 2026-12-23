package com.gpo.yoin.data.lyrics

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The user's order of the lyrics sources: how it is stored, reconciled with this build's sources, and followed. */
@RunWith(RobolectricTestRunner::class)
class LyricsSourceOrderTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val log = mutableListOf<String>()
    private var now = 1_000L

    // ── Storage ──────────────────────────────────────────────────────────────

    @Test
    fun should_keepTheOrder_when_theAppRestarts() {
        assertEquals(LyricsSourceOrder(), SharedPrefsLyricsSourceOrderStore(context).order.value)
        val saved = LyricsSourceOrder(listOf("lrclib", "qq", "netease"), changedAt = 42L)
        SharedPrefsLyricsSourceOrderStore(context).save(saved)

        assertEquals(saved, SharedPrefsLyricsSourceOrderStore(context).order.value)
    }

    // ── Reconcile ────────────────────────────────────────────────────────────

    @Test
    fun should_useTheBuiltInOrder_when_nothingIsStored() {
        assertEquals(listOf("qq", "netease", "huawei", "lrclib"), reconcile())
    }

    @Test
    fun should_keepTheManualOnlySourceInItsPlace_when_theOthersMove() {
        assertEquals(listOf("lrclib", "netease", "huawei", "qq"), reconcile("lrclib", "netease", "qq"))
        // Even if a stored order names it.
        assertEquals(listOf("lrclib", "netease", "huawei", "qq"), reconcile("huawei", "lrclib", "netease", "qq"))
    }

    @Test
    fun should_ignoreRemovedAndRepeatedNames_when_reconciling() {
        assertEquals(listOf("lrclib", "qq", "huawei", "netease"), reconcile("gone", "lrclib", "lrclib", "qq", "", "netease"))
    }

    @Test
    fun should_putNewSourcesAfterTheirBuiltInNeighbour_when_theStoredOrderLacksThem() {
        assertEquals(listOf("c", "a", "b"), reconcileLyricsSources(listOf("a", "b", "c"), listOf("c", "a")))
        assertEquals(listOf("a", "c", "b"), reconcileLyricsSources(listOf("a", "b", "c"), listOf("c", "b")))
        assertEquals(listOf("b", "c", "d", "a"), reconcileLyricsSources(listOf("a", "b", "c", "d"), listOf("b", "a")))
    }

    // ── The registry follows it ──────────────────────────────────────────────

    @Test
    fun should_askTheSourcesInTheNewOrder_when_lookingUpAutomatically() = runTest {
        val registry = registry()
        assertEquals("qq", registry.fetchLyric("Track", "Artist")?.providerName)

        registry.reorder(listOf("lrclib", "netease", "qq"))
        log.clear()

        assertEquals("lrclib", registry.fetchLyric("Track", "Artist")?.providerName)
        assertEquals("the first hit still ends the lookup", listOf("lrclib"), log)
    }

    @Test
    fun should_fallThroughInTheNewOrder_when_theFirstSourceHasNothing() = runTest {
        val registry = registry(missing = setOf("lrclib"))
        registry.reorder(listOf("lrclib", "netease", "qq"))

        assertEquals("netease", registry.fetchLyric("Track", "Artist")?.providerName)
        assertEquals(listOf("lrclib", "netease"), log)
    }

    @Test
    fun should_listTheManualSearchInTheNewOrder_when_reordered() = runTest {
        val registry = registry()
        registry.reorder(listOf("lrclib", "netease", "qq"))

        assertEquals(listOf("lrclib", "netease", "huawei", "qq"), registry.providerNames)
        assertEquals(registry.providerNames, registry.searchManually("Track").last().map { it.providerName })
        assertEquals("what Settings lists", listOf("lrclib", "netease", "qq"), registry.automaticNames)
    }

    @Test
    fun should_notCountAsAChange_when_theOrderIsTheSame() {
        val registry = registry()

        registry.reorder(listOf("qq", "netease", "lrclib"))

        assertNull(registry.sourceOrder.value.changedAt)
    }

    @Test
    fun should_offerOnlyLaterSources_when_theLyricsWereFoundUnderThisOrder() {
        val registry = registry()
        registry.reorder(listOf("netease", "lrclib", "qq"))

        assertEquals(listOf("qq"), registry.translationSwitchCandidates("netease", ZH))
        assertEquals(emptyList<String>(), registry.translationSwitchCandidates("qq", ZH))
    }

    @Test
    fun should_offerEveryOtherSource_when_theLyricsAreFromAnOlderOrder() {
        val registry = registry()
        registry.reorder(listOf("netease", "lrclib", "qq"))

        assertEquals(listOf("netease"), registry.translationSwitchCandidates("qq", ZH, foundUnderThisOrder = false))
        assertEquals(listOf("qq"), registry.translationSwitchCandidates("netease", ZH, foundUnderThisOrder = false))
        assertEquals(emptyList<String>(), registry.translationSwitchCandidates("manual", ZH, foundUnderThisOrder = false))
    }

    // ── Which cached lyrics it makes old ─────────────────────────────────────

    @Test
    fun should_tellLyricsOfAnOlderOrder_when_theyWereCachedBeforeTheChange() {
        val registry = registry()
        assertFalse("never reordered", registry.isFromOlderOrder("netease", cachedAt = 1L, now = 2_000L))

        registry.reorder(listOf("lrclib", "netease", "qq"))

        assertTrue(registry.isFromOlderOrder("netease", cachedAt = 999L, now = 2_000L))
        assertFalse("found since", registry.isFromOlderOrder("netease", cachedAt = 1_001L, now = 2_000L))
        assertFalse("first now: it would win again", registry.isFromOlderOrder("lrclib", cachedAt = 999L, now = 2_000L))
        assertFalse("not a source of the lookup", registry.isFromOlderOrder("subsonic", cachedAt = 999L, now = 2_000L))
        assertFalse("the clock was set back", registry.isFromOlderOrder("netease", cachedAt = 1L, now = 500L))
    }

    private fun reconcile(vararg stored: String) =
        reconcileLyricsSources(listOf("qq", "netease", "huawei", "lrclib"), stored.toList()) { it != "huawei" }

    private fun registry(missing: Set<String> = emptySet()) = LyricsProviderRegistry(
        providers = listOf(
            Source("qq", "qq" !in missing, NativeTranslation.SimplifiedChinese),
            Source("netease", "netease" !in missing, NativeTranslation.SimplifiedChinese),
            Source("huawei", true, NativeTranslation.SimplifiedChinese, automatic = false),
            Source("lrclib", "lrclib" !in missing, null),
        ),
        clock = { now },
    )

    private inner class Source(
        override val name: String,
        private val hit: Boolean,
        override val nativeTranslation: NativeTranslation?,
        override val automatic: Boolean = true,
    ) : LyricProvider() {
        override suspend fun search(title: String, artist: String, durationMs: Long?): SongMatch? {
            log += name
            return if (hit) SongMatch("$name-1", title, artist) else null
        }

        override suspend fun fetchLyric(songId: String): String = "[00:01.00]$name"
    }

    private companion object {
        const val ZH = "Simplified Chinese"
    }
}
