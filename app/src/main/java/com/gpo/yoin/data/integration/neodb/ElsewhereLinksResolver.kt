package com.gpo.yoin.data.integration.neodb

import android.util.Log
import com.gpo.yoin.data.remote.YoinNetworkCore
import com.gpo.yoin.data.remote.musicbrainz.MusicBrainzIsrcClient
import com.gpo.yoin.data.remote.musicbrainz.MusicBrainzPace
import com.gpo.yoin.data.remote.musicbrainz.await
import com.gpo.yoin.util.runSuspendCatching
import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Finds the album's own pages for the "别人怎么说" page's split button: MusicBrainz's release group for the
 * album and artist (a search, then its links: RYM, AOTY, Discogs master, AllMusic, Wikidata), then Wikidata's
 * Wikipedia articles. Three requests at most, MusicBrainz's two at its pace ([MusicBrainzPace]); asked only when
 * the page opens. Until it answers, and wherever it finds nothing, the button opens searches.
 *
 * Answers are kept per album for the app's life, a "MusicBrainz doesn't know it" too. A failed request isn't
 * kept, so the next visit asks again.
 */
class ElsewhereLinksResolver(
    private val client: OkHttpClient = defaultClient(),
    private val pace: MusicBrainzPace = MusicBrainzPace.Shared,
    private val musicBrainzBase: HttpUrl = "https://musicbrainz.org/".toHttpUrl(),
    private val wikidataBase: HttpUrl = "https://www.wikidata.org/".toHttpUrl(),
) {
    private val kept = object : LinkedHashMap<String, ElsewhereLinks>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ElsewhereLinks>?): Boolean =
            size > KEPT
    }

    /** What an earlier visit found for the album, or null when it hasn't been looked up yet. */
    fun cached(albumName: String, artist: String?): ElsewhereLinks? =
        synchronized(kept) { kept[key(albumName, artist)] }

    /** The pages found, [ElsewhereLinks.None] when none or when MusicBrainz failed. Never throws. */
    suspend fun resolve(albumName: String, artist: String?): ElsewhereLinks {
        val key = key(albumName, artist)
        synchronized(kept) { kept[key] }?.let { return it }
        val found = runSuspendCatching { lookUp(albumName, artist) }
            .onFailure { Log.w(TAG, "links elsewhere not found", it) }
            .getOrNull() ?: return ElsewhereLinks.None
        if (found.complete) synchronized(kept) { kept[key] = found.links }
        return found.links
    }

    /** [links], and whether every request answered (only then is it kept). */
    private class Found(val links: ElsewhereLinks, val complete: Boolean = true)

    private suspend fun lookUp(albumName: String, artist: String?): Found {
        val query = ElsewhereLinksParsing.musicBrainzQuery(albumName, artist) ?: return Found(ElsewhereLinks.None)
        val search = musicBrainzBase.newBuilder()
            .addPathSegments("ws/2/release-group")
            .addQueryParameter("query", query)
            .addQueryParameter("limit", SEARCH_LIMIT.toString())
            .addQueryParameter("fmt", "json")
            .build()
        val groupId = ElsewhereLinksParsing.pickReleaseGroup(pace.take { get(search) }, albumName, artist)
            ?: return Found(ElsewhereLinks.None)
        val lookup = musicBrainzBase.newBuilder()
            .addPathSegments("ws/2/release-group")
            .addPathSegment(groupId)
            .addQueryParameter("inc", "url-rels")
            .addQueryParameter("fmt", "json")
            .build()
        val relations = ElsewhereLinksParsing.releaseGroupRelations(pace.take { get(lookup) })
            ?: return Found(ElsewhereLinks.None)
        // Wikidata only for a language MusicBrainz didn't link an article in itself.
        val wikidata = relations.wikidataId
            ?.takeIf { ElsewhereLinksParsing.WIKIS.any { it !in relations.wikipedia } }
            ?.let { id ->
                runSuspendCatching { ElsewhereLinksParsing.wikipediaSitelinks(get(sitelinks(id)), id) }
                    .onFailure { Log.w(TAG, "wikipedia articles not found", it) }
            }
        val links = ElsewhereLinks(
            rym = relations.rym,
            aoty = relations.aoty,
            discogs = relations.discogs,
            allMusic = relations.allMusic,
            // MusicBrainz's own article wins over Wikidata's in the same language.
            wikipedia = wikidata?.getOrNull().orEmpty() + relations.wikipedia,
        )
        return Found(links, complete = wikidata?.isFailure != true)
    }

    private fun sitelinks(wikidataId: String): HttpUrl = wikidataBase.newBuilder()
        .addPathSegments("w/api.php")
        .addQueryParameter("action", "wbgetentities")
        .addQueryParameter("ids", wikidataId)
        .addQueryParameter("props", "sitelinks/urls")
        .addQueryParameter("sitefilter", ElsewhereLinksParsing.WIKIS.joinToString("|") { "${it}wiki" })
        .addQueryParameter("format", "json")
        .build()

    private suspend fun get(url: HttpUrl): String {
        val request = Request.Builder().url(url)
            // MusicBrainz and Wikimedia both ask callers to name themselves.
            .header("User-Agent", MusicBrainzIsrcClient.USER_AGENT)
            .header("Accept", "application/json")
            .build()
        return client.await(request).use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code} from ${url.host}")
            response.body.string()
        }
    }

    private fun key(albumName: String, artist: String?): String =
        NeoDbVoicesParsing.normalizeTitle(albumName) + "\u0000" + NeoDbVoicesParsing.artistKeys(artist).joinToString(",")

    private companion object {
        const val TAG = "NeoDbVoices"
        const val SEARCH_LIMIT = 5
        const val KEPT = 64

        fun defaultClient(): OkHttpClient = YoinNetworkCore.newApiBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}
