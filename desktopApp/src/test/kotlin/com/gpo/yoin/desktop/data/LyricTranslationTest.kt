package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.player.DesktopPlaybackState
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.shared.data.lyrics.LyricsResult
import com.gpo.yoin.shared.data.lyrics.LyricsTranslationResult
import com.gpo.yoin.shared.data.model.LyricLine
import com.gpo.yoin.shared.data.model.Lyrics
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * Mac 0.8 WP11: lyric translations as Android's "Translate lyrics" without its AI step — the current provider's own
 * Chinese translation, another provider's offered as a switch, Chinese lyrics already there, nothing for other
 * languages; and the app's toggle (off at every song change, Translate flips it once a translation is in).
 */
class LyricTranslationTest {
    private val savedLocale = Locale.getDefault()

    @kotlin.test.BeforeTest
    fun english() = Locale.setDefault(Locale.ENGLISH)

    @kotlin.test.AfterTest
    fun restore() = Locale.setDefault(savedLocale)
    private val english = Lyrics(true, listOf(LyricLine(1_000, "Hello darkness"), LyricLine(4_000, ""), LyricLine(8_000, "my old friend")))
    private val chinese = Lyrics(true, listOf(LyricLine(1_000, "故事的小黄花"), LyricLine(4_000, "从出生那年就飘着"), LyricLine(8_000, "童年的荡秋千")))

    /** Providers with canned answers; [answers]: provider → its lyrics + translation (null: none), [failing]: throws. */
    private class FakeProviders(
        val answers: Map<String, LyricsTranslationResult?> = emptyMap(),
        val failing: Set<String> = emptySet(),
        val auto: LyricsResult? = null,
    ) : LyricsProviders {
        val asked = mutableListOf<Pair<String, String?>>()
        override suspend fun autoFetch(title: String, artist: String, durationMs: Long?) = auto
        override fun servesNative(providerName: String, targetLanguage: String) =
            providerName in setOf("qq", "netease", "huawei") && TranslationLanguages.isChinese(targetLanguage)
        override fun switchCandidates(currentProviderName: String, targetLanguage: String): List<String> {
            val order = listOf("qq", "netease", "lrclib")
            val i = order.indexOf(currentProviderName)
            return if (i < 0) emptyList() else order.drop(i + 1).filter { servesNative(it, targetLanguage) }
        }
        override suspend fun translation(providerName: String, providerSongId: String?, title: String, artist: String): LyricsTranslationResult? {
            asked += providerName to providerSongId
            if (providerName in failing) throw IllegalStateException("$providerName down")
            return answers[providerName]
        }
    }

    private fun result(provider: String, lyrics: Lyrics, translations: Map<Int, String>, songId: String = "$provider-1") =
        LyricsTranslationResult("[00:01.00]x", lyrics, "[00:01.00]y", translations, provider, songId)

    @Test
    fun should_useTheCurrentProvidersTranslation_when_theTargetIsChinese() = runBlocking {
        val p = FakeProviders(mapOf("qq" to result("qq", english, mapOf(0 to "你好黑暗", 2 to "我的老朋友"), "qq-42")))
        val out = LyricTranslator.translate(p, TrackLyrics(english, "qq", "qq-42"), "Sound", "Duo", TranslationLanguages.SIMPLIFIED_CHINESE)
        out as TranslationOutcome.Translated
        assertEquals(mapOf(0 to "你好黑暗", 2 to "我的老朋友"), out.translations)
        assertEquals("qq" to "qq-42", p.asked.single(), "by the song id the lyrics came with")
    }

    @Test
    fun should_offerTheNextProvider_when_theCurrentOneHasNoTranslation() = runBlocking {
        val p = FakeProviders(mapOf("qq" to null, "netease" to result("netease", english, mapOf(0 to "你好")) ))
        val out = LyricTranslator.translate(p, TrackLyrics(english, "qq", "qq-1"), "Sound", "Duo", TranslationLanguages.TRADITIONAL_CHINESE)
        out as TranslationOutcome.SwitchOffered
        assertEquals("netease", out.provider)
        assertEquals(listOf("qq" to "qq-1", "netease" to null), p.asked, "the candidate by searching (no id of its own)")
    }

    @Test
    fun should_sayAlreadyThere_when_chineseLyricsMeetAChineseTarget() = runBlocking {
        val p = FakeProviders()
        val out = LyricTranslator.translate(p, TrackLyrics(chinese, "qq"), "晴天", "周杰伦", TranslationLanguages.SIMPLIFIED_CHINESE)
        assertEquals(TranslationOutcome.AlreadyTarget(TranslationLanguages.SIMPLIFIED_CHINESE), out)
        assertTrue(p.asked.isEmpty())
    }

    @Test
    fun should_haveNone_when_theTargetIsNotChineseOrTheLyricsAreTheServers() = runBlocking {
        val p = FakeProviders(mapOf("qq" to result("qq", english, mapOf(0 to "你好"))))
        assertEquals(TranslationOutcome.Unavailable("English"), LyricTranslator.translate(p, TrackLyrics(english, "qq"), "S", "D", "English"))
        assertEquals(
            TranslationOutcome.Unavailable(TranslationLanguages.SIMPLIFIED_CHINESE),
            LyricTranslator.translate(p, TrackLyrics(english, "server"), "S", "D", TranslationLanguages.SIMPLIFIED_CHINESE),
        )
        assertTrue(p.asked.isEmpty(), "no provider asked for an AI-only language or the server's lyrics")
    }

    @Test
    fun should_fail_when_everyProviderAskedFailed() = runBlocking {
        val p = FakeProviders(failing = setOf("qq", "netease"))
        assertEquals(TranslationOutcome.Failed, LyricTranslator.translate(p, TrackLyrics(english, "qq"), "S", "D", TranslationLanguages.SIMPLIFIED_CHINESE))
        val some = FakeProviders(mapOf("netease" to null), failing = setOf("qq"))
        assertEquals(
            TranslationOutcome.Unavailable(TranslationLanguages.SIMPLIFIED_CHINESE),
            LyricTranslator.translate(some, TrackLyrics(english, "qq"), "S", "D", TranslationLanguages.SIMPLIFIED_CHINESE),
        )
    }

    @Test
    fun should_tellChineseLyricsApart_asAndroidDoes() {
        assertTrue(LyricTranslator.appearsMostlyChinese(chinese.lines.map { it.text }))
        assertFalse(LyricTranslator.appearsMostlyChinese(english.lines.map { it.text }))
        // Japanese: kana present.
        assertFalse(LyricTranslator.appearsMostlyChinese(listOf("君の名前を呼んでいた", "夢の中で何度も")))
        // Too short to tell.
        assertFalse(LyricTranslator.appearsMostlyChinese(listOf("你好")))
    }

    @Test
    fun should_pickTheLanguagesDefault_fromTheAppLanguage() {
        assertEquals("English", TranslationLanguages.defaultFor(Locale.ENGLISH))
        assertEquals(TranslationLanguages.SIMPLIFIED_CHINESE, TranslationLanguages.defaultFor(Locale.SIMPLIFIED_CHINESE))
        assertEquals(TranslationLanguages.TRADITIONAL_CHINESE, TranslationLanguages.defaultFor(Locale.TRADITIONAL_CHINESE))
        assertEquals("English", TranslationLanguages.normalize("Klingon"))
    }

    // ------------------------------------------------------------------ the app's toggle

    private object NoTokens : AppleMusicTokenSource {
        override suspend fun developerToken(): String? = null
        override suspend fun userToken(): String? = null
    }

    private val song = DesktopTrack("s1", DesktopSource.SUBSONIC, "Sound", "Duo", "Album", null, 200_000)
    private val other = DesktopTrack("s2", DesktopSource.SUBSONIC, "Other", "Duo", "Album", null, 200_000)

    private fun until(what: String, ok: () -> Boolean) {
        repeat(300) { if (ok()) return; Thread.sleep(10) }
        assertTrue(ok(), what)
    }

    @Test
    fun should_showThenToggleTheTranslation_andResetItOnTheNextSong() {
        val providers = FakeProviders(
            mapOf("qq" to result("qq", english, mapOf(0 to "你好黑暗"), "qq-9")),
            auto = LyricsResult("[00:01.00]Hello darkness", english, "qq", "qq-9"),
        )
        val player = FakeDesktopPlayer(DesktopPlaybackState(queue = listOf(song, other), index = 0, isPlaying = true))
        val store = LocalStore(null).apply { settings { it.copy(translationLanguage = TranslationLanguages.SIMPLIFIED_CHINESE) } }
        val app = YoinApp(store, InMemorySecretStore(), NoTokens, player, lyricsProviders = providers)
        until("the lyrics") { app.lyrics.value?.second?.lyrics != null }
        assertFalse(app.showTranslation)
        app.translateLyrics()
        until("the translation") { app.showTranslation }
        assertEquals("你好黑暗", app.lyrics.value?.second?.translations?.get(0))
        until("the toast") { app.snack?.text == "Lyrics translated" }
        // A second press only hides it (no new request), a third shows it again.
        app.translateLyrics()
        assertFalse(app.showTranslation)
        app.translateLyrics()
        assertTrue(app.showTranslation)
        assertEquals(1, providers.asked.size)
        // The next song starts with its lines alone.
        player.next()
        until("the next song's state") { !app.showTranslation }
    }

    @Test
    fun should_switchProviders_when_theOfferIsTaken() {
        val providers = FakeProviders(
            mapOf("qq" to null, "netease" to result("netease", chinese.copy(lines = english.lines), mapOf(2 to "我的老朋友"), "ne-5")),
            auto = LyricsResult("x", english, "qq", "qq-9"),
        )
        val player = FakeDesktopPlayer(DesktopPlaybackState(queue = listOf(song), index = 0, isPlaying = true))
        val store = LocalStore(null).apply { settings { it.copy(translationLanguage = TranslationLanguages.SIMPLIFIED_CHINESE) } }
        val app = YoinApp(store, InMemorySecretStore(), NoTokens, player, lyricsProviders = providers)
        until("the lyrics") { app.lyrics.value?.second?.lyrics != null }
        app.translateLyrics()
        until("the offer") { app.snack?.action == "Switch" }
        assertEquals("NetEase translation is available", app.snack?.text)
        assertFalse(app.showTranslation, "nothing changes until the user takes the offer")
        app.snack!!.onAction!!.invoke()
        until("the switch") { app.showTranslation }
        assertEquals("netease", app.lyrics.value?.second?.provider)
        assertEquals("ne-5", app.lyrics.value?.second?.providerSongId)
        until("the toast") { app.snack?.text == "Lyrics translated from NetEase" }
    }

    @Test
    fun should_explain_when_thereIsNoTranslation() {
        val providers = FakeProviders(auto = LyricsResult("x", english, "lrclib", "lr-1"))
        val player = FakeDesktopPlayer(DesktopPlaybackState(queue = listOf(song), index = 0, isPlaying = true))
        val store = LocalStore(null).apply { settings { it.copy(translationLanguage = "English") } }
        val app = YoinApp(store, InMemorySecretStore(), NoTokens, player, lyricsProviders = providers)
        until("the lyrics") { app.lyrics.value?.second?.lyrics != null }
        app.translateLyrics()
        until("the notice") { app.snack != null }
        assertEquals("No English translation for these lyrics", app.snack?.text)
        assertFalse(app.showTranslation)
        assertNull(app.lyrics.value?.second?.translations?.get(0))
    }
}
