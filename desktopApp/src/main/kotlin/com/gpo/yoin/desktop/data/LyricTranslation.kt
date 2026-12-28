package com.gpo.yoin.desktop.data

import com.gpo.yoin.shared.data.lyrics.LyricsRegistry
import com.gpo.yoin.shared.data.lyrics.LyricsSearchSong
import com.gpo.yoin.shared.data.lyrics.ProviderSection
import com.gpo.yoin.shared.data.lyrics.LyricsResult
import com.gpo.yoin.shared.data.lyrics.LyricsTranslationResult
import com.gpo.yoin.shared.data.model.Lyrics
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException

/*
 * Lyric translations (Mac 0.8 WP11), Android's "Translate lyrics" without its AI step: the Chinese translation QQ Music,
 * NetEase and Huawei Music send with their lyrics (:shared LyricsRegistry / LyricTranslations), used when the
 * translation language is Chinese; for another provider that has one, Android's offer to switch lyrics and translation
 * together. Port of app/…/data/repository/LyricsRepository.translateLyrics + translateLyricsWithProvider.
 */

/** Android `GeminiConfig.SUPPORTED_TARGET_LANGUAGES` (the translation language), English names as Android stores them. */
object TranslationLanguages {
    const val ENGLISH = "English"
    const val SIMPLIFIED_CHINESE = "Simplified Chinese"
    const val TRADITIONAL_CHINESE = "Traditional Chinese"

    val ALL: List<String> = listOf(ENGLISH, SIMPLIFIED_CHINESE, TRADITIONAL_CHINESE, "Japanese", "Korean", "Spanish", "French", "German")

    /** Android `normalizeTargetLanguage`: one of [ALL], else English. */
    fun normalize(language: String?): String = ALL.firstOrNull { it == language } ?: ENGLISH

    /**
     * The Mac's default when the user hasn't picked one: the app's language (Chinese → Chinese, else English). Android
     * defaults to English and translates other languages with AI; the Mac has no AI, so the language it can serve
     * (Chinese) is the default for zh.
     */
    fun defaultFor(locale: Locale): String = when {
        locale.language != "zh" -> ENGLISH
        locale.script == "Hant" || locale.country in setOf("TW", "HK", "MO") -> TRADITIONAL_CHINESE
        else -> SIMPLIFIED_CHINESE
    }

    /** Port of :shared `isChineseTargetLanguage` (internal there): Simplified or Traditional Chinese. */
    fun isChinese(language: String): Boolean {
        val n = language.trim().lowercase()
        return n == "chinese" || "中文" in n || "汉语" in n || "simplified chinese" in n || "traditional chinese" in n || "chinese (" in n
    }
}

/** Lyrics providers as the app uses them: the automatic lookup, and the translation steps. Tests pass a fake. */
interface LyricsProviders {
    suspend fun autoFetch(title: String, artist: String, durationMs: Long?): LyricsResult?

    /** Does [providerName]'s own translation count as a [targetLanguage] translation (QQ / NetEase / Huawei → Chinese)? */
    fun servesNative(providerName: String, targetLanguage: String): Boolean

    /** Automatic providers after [currentProviderName] whose own translation serves [targetLanguage]. */
    fun switchCandidates(currentProviderName: String, targetLanguage: String): List<String>

    /** Lyrics + translation from [providerName] (by [providerSongId] when it can, else by searching); null without one. */
    suspend fun translation(providerName: String, providerSongId: String?, title: String, artist: String): LyricsTranslationResult?

    /** The providers Find lyrics asks, in their order (its sections). */
    val providerNames: List<String> get() = DEFAULT_PROVIDER_NAMES

    /**
     * Find lyrics: every provider asked for [query] (title and artist together), one section each, in order; the best
     * match for [song] leads each while [query] is still its own.
     */
    suspend fun search(query: String, song: LyricsSearchSong): List<ProviderSection> = emptyList()

    /** The lyrics of a search result the user picked; null when the provider has none for it. */
    suspend fun fetchSelected(providerName: String, songId: String): LyricsResult? = null

    fun close() {}

    companion object {
        /** :shared LyricsRegistry's providers, in its order. */
        val DEFAULT_PROVIDER_NAMES = listOf("qq", "netease", "huawei", "lrclib")
    }
}

/** [LyricsProviders] over :shared's registry (QQ Music → NetEase → Huawei (manual) → LRCLIB). */
class RegistryLyricsProviders(private val registry: LyricsRegistry = LyricsRegistry()) : LyricsProviders {
    override suspend fun autoFetch(title: String, artist: String, durationMs: Long?) = registry.autoFetch(title, artist, durationMs)
    override fun servesNative(providerName: String, targetLanguage: String) = registry.servesNativeTranslation(providerName, targetLanguage)
    override fun switchCandidates(currentProviderName: String, targetLanguage: String) =
        registry.translationSwitchCandidates(currentProviderName, targetLanguage)
    override suspend fun translation(providerName: String, providerSongId: String?, title: String, artist: String) =
        registry.fetchTranslation(providerName, providerSongId, title, artist)
    override val providerNames: List<String> get() = registry.providerNames
    override suspend fun search(query: String, song: LyricsSearchSong) = registry.search(query, song)
    override suspend fun fetchSelected(providerName: String, songId: String) = registry.fetchSelected(providerName, songId)
    override fun close() = registry.close()
}

/** What Translate found (Android `YoinRepository.LyricsTranslationResult`, minus the AI cases). */
sealed interface TranslationOutcome {
    /** The current provider's translation; [lyrics] are that provider's (they replace what showed). */
    data class Translated(val lyrics: Lyrics, val translations: Map<Int, String>, val provider: String, val providerSongId: String) : TranslationOutcome

    /** The current provider has none; [provider] has lyrics with a translation (Android's "Switch" offer). */
    data class SwitchOffered(val lyrics: Lyrics, val translations: Map<Int, String>, val provider: String, val providerSongId: String) : TranslationOutcome

    /** The lyrics already read as [language] (Android `AlreadyTargetLanguage`). */
    data class AlreadyTarget(val language: String) : TranslationOutcome

    /** No provider translation into [language] (Android would ask the AI here; the Mac has none). */
    data class Unavailable(val language: String) : TranslationOutcome

    /** The providers couldn't be reached. */
    data object Failed : TranslationOutcome
}

object LyricTranslator {
    /**
     * Android `translateLyrics` up to its AI step: blank lines dropped; Chinese lyrics with a Chinese target are
     * already there; the current provider's own translation when it serves [target]; else the first provider after
     * it that has one, as an offer; else [TranslationOutcome.Unavailable] (or [TranslationOutcome.Failed] when every
     * provider asked failed to answer).
     */
    suspend fun translate(
        providers: LyricsProviders,
        current: TrackLyrics,
        title: String,
        artist: String,
        target: String,
    ): TranslationOutcome {
        val lines = current.lyrics?.lines.orEmpty().map { it.text.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return TranslationOutcome.Unavailable(target)
        if (TranslationLanguages.isChinese(target) && appearsMostlyChinese(lines)) return TranslationOutcome.AlreadyTarget(target)
        val provider = current.provider?.takeIf { providers.servesNative(it, target) } ?: return TranslationOutcome.Unavailable(target)
        var asked = 0
        var failed = 0
        suspend fun ask(name: String, songId: String?): LyricsTranslationResult? {
            asked++
            return try {
                providers.translation(name, songId, title.trim(), artist.trim())
                    ?.takeIf { it.translatedLrc?.isNotBlank() == true && it.translations.isNotEmpty() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed++
                null
            }
        }
        ask(provider, current.providerSongId)?.let { return TranslationOutcome.Translated(it.lyrics, it.translations, it.providerName, it.providerSongId) }
        for (candidate in providers.switchCandidates(provider, target)) {
            val offered = ask(candidate, null) ?: continue
            return TranslationOutcome.SwitchOffered(offered.lyrics, offered.translations, offered.providerName, offered.providerSongId)
        }
        return if (asked > 0 && failed == asked) TranslationOutcome.Failed else TranslationOutcome.Unavailable(target)
    }

    /** Android `appearsMostlyChinese`: ≥ 8 Han and ≥ 12 letters, no kana or hangul, Han ≥ 72 % (or ≥ 20 Han at ≥ 60 %). */
    fun appearsMostlyChinese(lines: List<String>): Boolean {
        var han = 0
        var kana = 0
        var hangul = 0
        var latin = 0
        for (line in lines) {
            var i = 0
            while (i < line.length) {
                val cp = line.codePointAt(i)
                when {
                    isHan(cp) -> han++
                    isKana(cp) -> kana++
                    isHangul(cp) -> hangul++
                    cp in 'A'.code..'Z'.code || cp in 'a'.code..'z'.code -> latin++
                }
                i += Character.charCount(cp)
            }
        }
        val meaningful = han + kana + hangul + latin
        if (han < 8 || meaningful < 12) return false
        if (kana > 0 || hangul > 0) return false
        val ratio = han.toFloat() / meaningful
        return ratio >= 0.72f || (han >= 20 && ratio >= 0.60f)
    }

    private fun isHan(cp: Int) = cp in 0x4E00..0x9FFF || cp in 0x3400..0x4DBF || cp in 0x20000..0x2A6DF || cp in 0x2A700..0x2B73F ||
        cp in 0x2B740..0x2B81F || cp in 0x2B820..0x2CEAF || cp in 0x2CEB0..0x2EBEF || cp in 0x30000..0x3134F ||
        cp in 0x31350..0x323AF || cp in 0xF900..0xFAFF || cp in 0x2F800..0x2FA1F

    private fun isKana(cp: Int): Boolean {
        val b = Character.UnicodeBlock.of(cp)
        return b == Character.UnicodeBlock.HIRAGANA || b == Character.UnicodeBlock.KATAKANA || b == Character.UnicodeBlock.KATAKANA_PHONETIC_EXTENSIONS
    }

    private fun isHangul(cp: Int): Boolean {
        val b = Character.UnicodeBlock.of(cp)
        return b == Character.UnicodeBlock.HANGUL_SYLLABLES || b == Character.UnicodeBlock.HANGUL_JAMO ||
            b == Character.UnicodeBlock.HANGUL_COMPATIBILITY_JAMO || b == Character.UnicodeBlock.HANGUL_JAMO_EXTENDED_A ||
            b == Character.UnicodeBlock.HANGUL_JAMO_EXTENDED_B
    }
}
