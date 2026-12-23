package com.gpo.yoin.data.lyrics

import com.gpo.yoin.util.runSuspendCatching

/**
 * 第三方歌词源的统一契约：按 title + artist 搜索到一个平台内 id，再按 id 拉 LRC 原文。
 * 端到端入口是 [getLyric]，失败（网络错、对方 404、空内容）一律返回 null，留给上层
 * 决定是否 fall through 到下一个 provider。
 *
 * 对应 Spotoolfy 的 `lib/services/lyrics/lyric_provider.dart`，但是：
 * - 不带缓存（`LyricCacheData` 不 port，上层 [LyricsProviderRegistry] 也不缓存）
 */
abstract class LyricProvider {

    /**
     * 提供者 id。会作为 `lyrics_cache.lyricsProvider` 落库，翻译时据此找回同一个歌词源，
     * 所以一经发布就不能改。
     */
    abstract val name: String

    /**
     * 参与自动兜底链（[LyricsProviderRegistry.fetchLyric]），也可以被提议成"整套切换过去
     * 拿译文"的目标。false = 只在手动搜索里出现，用户亲手选了才会用它。
     */
    open val automatic: Boolean = true

    /** [fetchLyricWithTranslation] 会带回哪种语言的自带译文；null = 从不带译文。 */
    open val nativeTranslation: NativeTranslation? = null

    /** 同一个查询用繁体和用简体，搜出来的不一样，所以两种都问；见 [LyricsManualSearch]。 */
    open val tellsSpellingsApart: Boolean = false

    /** 能按歌名、艺人两个字段搜，比整句（手动搜索的默认查询）准，所以手动搜索时也这么问一遍。 */
    open val searchesByField: Boolean = false

    /**
     * 平台内搜索，返回第一条匹配；找不到返回 null。[durationMs] 是正在播的这首的时长（毫秒，
     * 不知道就是 null）：同名、同艺人的几条录音里，用它挑长度对得上的那条，见
     * [LyricCandidateMatcher]。只靠时长不认艺人——同名歌的长度常常只差一两秒。
     */
    abstract suspend fun search(title: String, artist: String, durationMs: Long? = null): SongMatch?

    /** 平台内搜索，返回多条候选；默认退化为第一条匹配。 */
    open suspend fun searchMultiple(
        title: String,
        artist: String,
        limit: Int = 3,
    ): List<SongMatch> = search(title, artist)?.let(::listOf).orEmpty().take(limit)

    /** [searchMultiple]，外加 [LyricCandidateMatcher] 排序要看的东西（全部艺人、专辑、时长）。 */
    internal open suspend fun searchSongs(title: String, artist: String, limit: Int): List<FoundSong> =
        searchMultiple(title, artist, limit).map { FoundSong(it, it.toCandidate()) }

    private fun SongMatch.toCandidate() = LyricCandidateMatcher.Candidate(title, listOf(artist))

    /** 这个平台 id 能不能直接拿去取词。过期缓存里的旧 QQ mid 应返回 false。 */
    open fun canFetch(songId: String): Boolean = true

    /** 按平台内 id 拉 LRC 原文；拿不到返回 null。 */
    abstract suspend fun fetchLyric(songId: String): String?

    /** 按平台内 id 拉原文 + Provider 自带翻译；默认退化为只拉原文。 */
    open suspend fun fetchLyricWithTranslation(songId: String): LyricPayload? {
        val raw = fetchLyric(songId) ?: return null
        val lyric = normalizeLyric(raw).takeIf { it.isNotEmpty() } ?: return null
        return LyricPayload(lyric = lyric)
    }

    /**
     * 规范化 LRC：HTML 实体 unescape + 折叠空行 + trim。仅处理 Spotoolfy 见过的
     * 少数实体，避免引入 `org.jsoup` 这类大包。
     */
    fun normalizeLyric(rawLyric: String): String {
        val unescaped = rawLyric
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
        return unescaped.replace(Regex("\\r?\\n+"), "\n").trim()
    }

    /**
     * 端到端：搜索 → 取词 → 规范化。任一步异常 / 空 → null。
     * 对应 dart 的 `getLyric(title, artist)`。
     */
    suspend fun getLyric(title: String, artist: String): String? = runSuspendCatching {
        val match = search(title, artist) ?: return@runSuspendCatching null
        fetchNormalizedLyric(match.songId)
    }.getOrNull()

    /** 拉取指定 provider 内 song id 的歌词并规范化。 */
    suspend fun fetchNormalizedLyric(songId: String): String? = runSuspendCatching {
        val raw = fetchLyric(songId) ?: return@runSuspendCatching null
        normalizeLyric(raw).takeIf { it.isNotEmpty() }
    }.getOrNull()

    /** 拉取指定 provider 内 song id 的歌词和翻译并规范化。 */
    suspend fun fetchNormalizedLyricWithTranslation(songId: String): LyricPayload? = runSuspendCatching {
        fetchLyricWithTranslation(songId)?.normalizedBy(this)
    }.getOrNull()

    private fun LyricPayload.normalizedBy(provider: LyricProvider): LyricPayload? {
        val normalizedLyric = provider.normalizeLyric(lyric).takeIf { it.isNotEmpty() }
            ?: return null
        val normalizedTranslation = translatedLyric
            ?.let(provider::normalizeLyric)
            ?.takeIf { it.isNotEmpty() }
        return copy(lyric = normalizedLyric, translatedLyric = normalizedTranslation)
    }
}

/** 搜索命中。Provider 内部用这个中转 title/artist → 平台 id。 */
data class SongMatch(
    val songId: String,
    val title: String,
    val artist: String,
)

internal class FoundSong(val match: SongMatch, val candidate: LyricCandidateMatcher.Candidate)

/**
 * Provider 原始歌词 payload。翻译歌词同样应是 LRC 形态，与原文同时间轴；某一行没有
 * 译文时可以写成 [UNTRANSLATED_LINE] 占位，让同一时间戳下的多行能按位置配对。
 */
data class LyricPayload(
    val lyric: String,
    val translatedLyric: String? = null,
) {
    companion object {
        /** 译文 LRC 里"这一行没有翻译"的占位正文（QQ 音乐的约定）。 */
        const val UNTRANSLATED_LINE = "//"
    }
}
