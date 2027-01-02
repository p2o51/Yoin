package com.gpo.yoin.shared.data.lyrics

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 网易云音乐歌词源，直接调网易自己的公开接口（YOI-87：原先走的 Spotoolfy 代理
 * `api.spotoolfy.gojyuplus.com` 被 Vercel 停用，一律 402）：
 * - 搜索：`POST music.163.com/api/cloudsearch/pc`，表单 `s`、`type=1`、`limit`、`offset`；
 *   回答和代理的 `/cloudsearch` 同形（代理就是包的它）。
 * - 歌词：`GET music.163.com/api/song/lyric?id=…&lv=1&tv=1`，`lrc` 原文 + `tlyric` 中文翻译，
 *   和代理的 `/lyric/new` 同名同形；没有逐字 `yrc`，这里本来也不用。
 * 两个请求都带网易网页版的 Referer 和浏览器 User-Agent（Android NetEaseLyricsProvider 同）。
 * Port 自 `spotoolfy_flutter/lib/services/lyrics/netease_provider.dart`。
 *
 * 逐字 JSON 形式的歌词行（`/api/song/lyric/v1` 和旧代理会这样给署名行）仍会被转换为
 * 标准 LRC（见 [parseJsonLyric]）。
 *
 * 自动匹配（[search]）多要几条，交给 [LyricCandidateMatcher] 校验，和 QQ、华为同一套
 * 规则：标题必须对上，艺人能比就必须对上，原版优先于 Live / Remix，伴奏不算。认不出
 * 就返回 null 让下一个 provider 试——网易云的第一条常是翻唱、同名的别人，甚至标题都
 * 不对的歌。手动搜索怎么排见 [LyricsRegistry.search]。
 */
internal class NetEaseLyricsProvider(
    engine: HttpClientEngine? = null,
    private val json: Json = LyricJson,
    private val baseUrl: String = DEFAULT_BASE_URL,
) : LyricProvider() {

    private val client: HttpClient = newLyricHttpClient(engine)

    override fun close() = client.close()

    override val name: String = "netease"

    override val nativeTranslation: NativeTranslation = NativeTranslation.SimplifiedChinese

    private val matcher = LyricCandidateMatcher()

    override suspend fun search(title: String, artist: String, durationMs: Long?): SongMatch? {
        val songs = findSongs(title, artist, SEARCH_PAGE_SIZE) ?: return null
        val picked = matcher.pick(
            candidates = songs.map(NetEaseSong::toCandidate),
            title = title,
            artist = artist,
            durationMs = durationMs,
        ) ?: return null
        return songs[picked].toMatch(fallbackTitle = title, fallbackArtist = artist)
    }

    override suspend fun searchMultiple(
        title: String,
        artist: String,
        limit: Int,
    ): List<SongMatch> = searchSongs(title, artist, limit).map(FoundSong::match)

    override suspend fun searchSongs(title: String, artist: String, limit: Int): List<FoundSong> {
        if (limit <= 0) return emptyList()
        return (findSongs(title, artist, limit) ?: throw LyricsSourceUnavailableException(UNAVAILABLE_MESSAGE))
            .take(limit)
            .map { FoundSong(it.toMatch(fallbackTitle = title, fallbackArtist = artist), it.toCandidate()) }
    }

    /**
     * `cloudsearch/pc`，按网易云的原序返回。null = 没答上（网络、非 2xx、解析失败、`code` 不是 200）；
     * 空列表是真实的"搜不到"。没有 id 的条目取不了词，直接跳过。
     */
    private suspend fun findSongs(title: String, artist: String, pageSize: Int): List<NetEaseSong>? {
        val url = Url("$baseUrl/api/cloudsearch/pc")
        val form = listOf(
            "s" to "$title $artist",
            "type" to "1",
            "limit" to pageSize.toString(),
            "offset" to "0",
        )

        return attempt(onError = { null }) {
            val reply = client.postFormText(url, form, HEADERS)
            if (!reply.isSuccessful) return@attempt null
            val root = json.parseToJsonElement(reply.text).jsonObject
            val songs = root["result"]?.jsonObject?.get("songs")?.jsonArray.orEmpty()
            if (songs.isEmpty() && root.refused()) return@attempt null
            songs.mapNotNull(::parseSong)
        }
    }

    /** 被限流之类时 HTTP 仍是 200，只有正文里的 `code` 说没答上。 */
    private fun JsonObject.refused(): Boolean = string("code").let { it != null && it != "200" }

    private fun parseSong(element: JsonElement): NetEaseSong? {
        val obj = element as? JsonObject ?: return null
        val id = (obj["id"] as? JsonPrimitive)?.contentOrNull ?: return null
        val artists = (obj["ar"] as? JsonArray).orEmpty().mapNotNull { artist ->
            ((artist as? JsonObject)?.get("name") as? JsonPrimitive)?.contentOrNull
                ?.trim()
                ?.takeIf(String::isNotEmpty)
        }
        return NetEaseSong(
            id = id,
            title = (obj["name"] as? JsonPrimitive)?.contentOrNull,
            artists = artists,
            album = ((obj["al"] as? JsonObject)?.get("name") as? JsonPrimitive)?.contentOrNull
                ?.trim()
                ?.takeIf(String::isNotEmpty),
            // `dt`：毫秒。
            durationMs = (obj["dt"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()?.takeIf { it > 0L },
        )
    }

    /**
     * 一条搜索结果。[title] 缺失时不拿请求的歌名顶替去比对——那样任何一条没名字的
     * 结果都会被当成"标题对上了"；只在交给界面时（[toMatch]）才回退。[album] 只给匹配器
     * 认现场 / 访谈专辑用。
     */
    private class NetEaseSong(
        val id: String,
        val title: String?,
        val artists: List<String>,
        val album: String?,
        val durationMs: Long? = null,
    ) {
        fun toMatch(fallbackTitle: String, fallbackArtist: String): SongMatch = SongMatch(
            songId = id,
            title = title ?: fallbackTitle,
            artist = artists.firstOrNull() ?: fallbackArtist,
        )

        fun toCandidate() = LyricCandidateMatcher.Candidate(title.orEmpty(), artists, album, durationMs)
    }

    override suspend fun fetchLyric(songId: String): String? = fetchLyricPayload(songId)?.lyric

    override suspend fun fetchLyricWithTranslation(songId: String): LyricPayload? = fetchLyricPayload(songId)

    private suspend fun fetchLyricPayload(songId: String): LyricPayload? {
        val url = URLBuilder("$baseUrl/api/song/lyric").apply {
            parameters.append("id", songId)
            parameters.append("lv", "1")
            parameters.append("tv", "1")
        }.build()

        return attempt(onError = { null }) {
            val reply = client.getText(url, HEADERS)
            if (!reply.isSuccessful) return@attempt null
            val root = json.parseToJsonElement(reply.text).jsonObject
            val lrcText = root["lrc"]?.jsonObject
                ?.get("lyric")?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotEmpty() }
                ?: return@attempt null
            val translatedText = root["tlyric"]?.jsonObject
                ?.get("lyric")?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotEmpty() }
            LyricPayload(
                lyric = parseProviderLyric(lrcText) ?: return@attempt null,
                translatedLyric = translatedText?.let(::parseProviderLyric),
            )
        }
    }

    private fun parseProviderLyric(raw: String): String? =
        if (raw.trimStart().startsWith('{')) {
            parseJsonLyric(raw)
        } else {
            raw
        }

    /**
     * 网易逐字 JSON 歌词 → 标准 LRC。每行形如
     * `{"t": 12345, "c": [{"tx": "歌"}, {"tx": "词"}, ...]}`。
     * 对应 dart 的 `_parseJsonLyric`（`netease_provider.dart:151-189`）。开头的
     * 「作词：…」这类行照样转成 LRC，交给 [LyricCreditsExtractor] 移进 About，
     * 和 Android 一样（不再按关键词整行丢掉）。
     */
    private fun parseJsonLyric(raw: String): String? {
        val out = mutableListOf<String>()
        for (line in raw.lines()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            if (!trimmed.startsWith('{')) {
                out += line
                continue
            }
            try {
                val obj = json.parseToJsonElement(trimmed).jsonObject
                val time = obj["t"]?.jsonPrimitive?.intOrNull ?: 0
                val parts = obj["c"]?.jsonArray ?: continue
                val text = parts.joinToString(separator = "") { part ->
                    part.jsonObject["tx"]?.jsonPrimitive?.contentOrNull.orEmpty()
                }

                val minutes = (time / 60_000).toString().padStart(2, '0')
                val seconds = ((time % 60_000) / 1000).toString().padStart(2, '0')
                val centis = ((time % 1000) / 10).toString().padStart(2, '0')
                out += "[$minutes:$seconds.$centis]$text"
            } catch (_: Exception) {
                // a malformed line is skipped, like Android's runCatching
            }
        }
        return out.takeIf { it.isNotEmpty() }?.joinToString("\n")
    }

    companion object {
        private const val DEFAULT_BASE_URL = "https://music.163.com"

        /** 照网页版的样子带上来源和桌面浏览器 UA，和 Android 一样。 */
        private val HEADERS = listOf(
            "Referer" to "https://music.163.com/",
            "User-Agent" to "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36",
        )

        /** 自动匹配时要的候选数，和 QQ 一致。 */
        private const val SEARCH_PAGE_SIZE = 10
        private const val UNAVAILABLE_MESSAGE = "NetEase is unavailable right now"
    }
}
