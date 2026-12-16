package com.gpo.yoin.data.integration.neodb

import java.net.URLEncoder
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/**
 * The album's own pages on RYM, AOTY, Discogs, AllMusic and Wikipedia, as far as they were found (owner,
 * 2026-12-16: the "别人怎么说" page ends in one split button for whoever wants to keep looking; nothing of what
 * those places say is shown in Yoin). Null where no page was found: the button opens a search there instead.
 */
data class ElsewhereLinks(
    val rym: String? = null,
    val aoty: String? = null,
    val discogs: String? = null,
    val allMusic: String? = null,
    /** Wikipedia articles by language ("en", "zh"). */
    val wikipedia: Map<String, String> = emptyMap(),
) {
    companion object {
        val None = ElsewhereLinks()
    }
}

/**
 * The places the page's split button opens, in its menu's order. [key] is what [ElsewhereSiteStore] keeps; RYM
 * leads until the listener picks another.
 */
enum class ElsewhereSite(val key: String, val label: String) {
    Rym("rym", "RYM"),
    Aoty("aoty", "AOTY"),
    Discogs("discogs", "Discogs"),
    AllMusic("allmusic", "AllMusic"),
    Wikipedia("wikipedia", "Wikipedia"),
    ;

    companion object {
        val Default = Rym

        /** The site kept as [key]; RYM for nothing kept or a key this version doesn't know. */
        fun fromKey(key: String?): ElsewhereSite = entries.firstOrNull { it.key == key } ?: Default
    }
}

/** What each site opens: the album's page when it is known, else a search for it. */
data class ElsewhereTargets(
    val rym: String,
    val aoty: String,
    val discogs: String,
    val allMusic: String,
    val wikipedia: String,
) {
    fun url(site: ElsewhereSite): String = when (site) {
        ElsewhereSite.Rym -> rym
        ElsewhereSite.Aoty -> aoty
        ElsewhereSite.Discogs -> discogs
        ElsewhereSite.AllMusic -> allMusic
        ElsewhereSite.Wikipedia -> wikipedia
    }
}

/** What a MusicBrainz release group links to, from its url-rels. */
internal data class ReleaseGroupRelations(
    val rym: String? = null,
    val aoty: String? = null,
    val discogs: String?,
    val allMusic: String?,
    /** `Q202996`. */
    val wikidataId: String?,
    /** Wikipedia articles MusicBrainz links straight to, by language (older entries have them). */
    val wikipedia: Map<String, String>,
)

internal object ElsewhereLinksParsing {
    private val json = Json { ignoreUnknownKeys = true }

    /** The Wikipedia the button opens: Chinese for a Chinese UI, English otherwise. */
    fun wikiLanguage(locale: Locale): String = if (locale.language == "zh") "zh" else "en"

    /**
     * Each link: the page found ([links]; for Discogs NeoDB's link next), else the search. A Chinese reader with
     * only an English article gets the article, not a Chinese search.
     */
    fun targets(
        links: ElsewhereLinks,
        neoDbDiscogs: String?,
        albumName: String,
        artist: String?,
        wikiLanguage: String,
    ): ElsewhereTargets = ElsewhereTargets(
        rym = links.rym ?: NeoDbVoicesParsing.rymSearchUrl(albumName, artist),
        aoty = links.aoty ?: NeoDbVoicesParsing.aotySearchUrl(albumName, artist),
        discogs = links.discogs ?: neoDbDiscogs?.takeIf(::isDiscogsPage) ?: discogsSearchUrl(albumName, artist),
        allMusic = links.allMusic ?: allMusicSearchUrl(albumName, artist),
        wikipedia = links.wikipedia[wikiLanguage]
            ?: links.wikipedia[FALLBACK_WIKI]
            ?: wikipediaSearchUrl(wikiLanguage, albumName, artist),
    )

    fun discogsSearchUrl(albumName: String, artist: String?): String =
        "https://www.discogs.com/search/?q=" + encode(query(albumName, artist)) + "&type=master"

    fun allMusicSearchUrl(albumName: String, artist: String?): String =
        "https://www.allmusic.com/search/albums/" + encode(query(albumName, artist)).replace("+", "%20")

    fun wikipediaSearchUrl(language: String, albumName: String, artist: String?): String =
        "https://$language.wikipedia.org/w/index.php?search=" + encode(query(albumName, artist))

    private fun query(albumName: String, artist: String?): String =
        NeoDbVoicesParsing.query(NeoDbVoicesParsing.withoutTrailingBrackets(albumName), artist)

    /**
     * The release-group search for the album: its title as a phrase (without a trailing "(Remastered)"), and the
     * first credited artist as a phrase. Null without an artist: a title alone ("Museum") names too many albums.
     */
    fun musicBrainzQuery(albumName: String, artist: String?): String? {
        val title = NeoDbVoicesParsing.withoutTrailingBrackets(albumName).takeIf(String::isNotBlank) ?: return null
        val first = NeoDbVoicesParsing.artistNames(artist).firstOrNull() ?: return null
        return "releasegroup:${phrase(title)} AND artist:${phrase(first)}"
    }

    private fun phrase(value: String): String = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    /**
     * The release group in a search answer that is the album: the same title (as [NeoDbVoicesParsing.normalizeTitle]
     * compares them), or the title plus an edition's words when the artist agrees outright; and an artist credit
     * (its names and their aliases, so 电台司令 finds Radiohead) that doesn't name someone else. Search order breaks
     * ties. Null when nothing fits.
     */
    fun pickReleaseGroup(body: String, albumName: String, artist: String?): String? {
        val root = parse(body) ?: return null
        val key = NeoDbVoicesParsing.normalizeTitle(albumName)
        if (key.isEmpty()) return null
        val artistKeys = NeoDbVoicesParsing.artistKeys(artist)
        var loose: String? = null
        root.objects("release-groups").forEach { group ->
            val id = group.string("id")?.takeIf(String::isNotBlank) ?: return@forEach
            val title = NeoDbVoicesParsing.normalizeTitle(group.string("title").orEmpty())
            if (title.isEmpty()) return@forEach
            val agreement = NeoDbVoicesParsing.artistAgreement(artistKeys, creditNames(group))
            when {
                title == key && agreement != NeoDbVoicesParsing.ArtistAgreement.Differs -> return id
                loose == null &&
                    agreement == NeoDbVoicesParsing.ArtistAgreement.Same &&
                    NeoDbVoicesParsing.isEditionOf(title, key) -> loose = id
            }
        }
        return loose
    }

    private fun creditNames(group: JsonObject): List<String> = group.objects("artist-credit").flatMap { credit ->
        val artist = credit["artist"] as? JsonObject
        listOfNotNull(credit.string("name"), artist?.string("name")) +
            artist?.objects("aliases").orEmpty().mapNotNull { it.string("name") }
    }

    /** A release group's links (`/ws/2/release-group/<mbid>?inc=url-rels`): only those still current. */
    fun releaseGroupRelations(body: String): ReleaseGroupRelations? {
        val root = parse(body) ?: return null
        val urls = root.objects("relations")
            .filter { (it["ended"] as? JsonPrimitive)?.contentOrNull != "true" }
            .mapNotNull { relation ->
                val url = (relation["url"] as? JsonObject)?.string("resource") ?: return@mapNotNull null
                relation.string("type").orEmpty() to url
            }
        val wikipedia = urls.filter { (type, _) -> type == "wikipedia" }
            .mapNotNull { (_, url) -> wikipediaArticle(url) }
            .distinctBy { it.first }
            .toMap()
        return ReleaseGroupRelations(
            // RYM and AOTY come under "other databases" (or none in older entries): known by their address.
            rym = urls.firstOrNull { (_, url) -> RymPage.containsMatchIn(url) }?.second?.https(),
            aoty = urls.firstOrNull { (_, url) -> AotyPage.containsMatchIn(url) }?.second?.https(),
            discogs = urls.firstOrNull { (type, url) -> type == "discogs" && isDiscogsPage(url) }?.second?.https(),
            allMusic = urls.firstOrNull { (type, url) -> type == "allmusic" && AllMusicPage.containsMatchIn(url) }
                ?.second?.https(),
            wikidataId = urls.firstOrNull { (type, _) -> type == "wikidata" }
                ?.second
                ?.let { WikidataId.find(it)?.value },
            wikipedia = wikipedia,
        )
    }

    /** The Wikipedia articles an item links in `wbgetentities` (`props=sitelinks/urls`), by language. */
    fun wikipediaSitelinks(body: String, wikidataId: String): Map<String, String> {
        val root = parse(body) ?: return emptyMap()
        val sitelinks = ((root["entities"] as? JsonObject)?.get(wikidataId) as? JsonObject)
            ?.get("sitelinks") as? JsonObject ?: return emptyMap()
        return WIKIS.mapNotNull { language ->
            val url = (sitelinks["${language}wiki"] as? JsonObject)?.string("url") ?: return@mapNotNull null
            wikipediaArticle(url)?.takeIf { it.first == language }
        }.toMap()
    }

    /** `https://en.wikipedia.org/wiki/OK_Computer` → ("en", that URL over https). */
    private fun wikipediaArticle(url: String): Pair<String, String>? {
        val match = WikipediaArticle.find(url) ?: return null
        return match.groupValues[1] to url.https()
    }

    private fun isDiscogsPage(url: String): Boolean = DiscogsPage.containsMatchIn(url)

    private fun String.https(): String = if (startsWith("http://")) "https://" + removePrefix("http://") else this

    private fun parse(body: String): JsonObject? = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()

    private fun JsonObject.objects(key: String): List<JsonObject> =
        (this[key] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private const val FALLBACK_WIKI = "en"

    /** The Wikipedias the row may open: the UI's languages. */
    val WIKIS = listOf("zh", "en")

    private val DiscogsPage = Regex("""^https?://(?:www\.)?discogs\.com/(?:[a-z]{2}/)?(?:master|release)/\d+""")
    private val RymPage = Regex("""^https?://(?:www\.)?rateyourmusic\.com/release/""")
    private val AotyPage = Regex("""^https?://(?:www\.)?albumoftheyear\.org/album/""")
    private val AllMusicPage = Regex("""^https?://(?:www\.)?allmusic\.com/album/""")
    private val WikidataId = Regex("""Q\d+$""")
    private val WikipediaArticle = Regex("""^https?://([a-z]{2,3})\.wikipedia\.org/wiki/.+""")
}
