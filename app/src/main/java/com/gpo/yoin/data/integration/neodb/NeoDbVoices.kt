package com.gpo.yoin.data.integration.neodb

import java.net.URLEncoder
import java.time.Instant
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * What other listeners on NeoDB make of an album: the page "别人怎么说" (owner, 2026-11-09). It is a reference,
 * not a feature of the album page: only the score spread, what people wrote, and ways out (NeoDB, Douban, RYM,
 * AOTY). No comparison with the user's own score.
 */
data class NeoDbAlbumVoices(
    val itemUuid: String,
    /** The item's page on the instance. */
    val itemUrl: String,
    val title: String,
    val rating: Double?,
    val ratingCount: Int,
    /** Five buckets (1 to 5 moons), percent. Empty when NeoDB gave none. */
    val distribution: List<Int>,
    val doubanUrl: String?,
    val discogsUrl: String?,
    val musicBrainzUrl: String?,
)

/** One listener's words on the album: a short comment, or a review's title and opening. */
data class NeoDbVoice(
    val id: String,
    val author: String,
    /** user@instance — the instance says where the listener lives (NeoDB is federated). */
    val handle: String,
    val avatarUrl: String?,
    /** 1–10 (NeoDB's grade), or null when they left words only. */
    val rating: Int?,
    val text: String,
    /** Non-null for a long review: its title; [text] is then its opening. */
    val reviewTitle: String?,
    /** The writer folded it (sensitive or a content warning): shown only on a tap. */
    val folded: Boolean,
    val foldNote: String?,
    val url: String?,
    val createdAtMillis: Long?,
)

data class NeoDbVoicePage(
    val voices: List<NeoDbVoice>,
    val page: Int,
    val pages: Int,
    val count: Int,
)

/** A score from another catalogue, shown beside NeoDB's spread for reference. */
data class NeoDbReferenceScore(
    val source: String,
    val value: Double,
    val scale: Int,
    val votes: Int?,
    val url: String,
)

internal object NeoDbVoicesParsing {
    private const val SEARCH_WINDOW = 8
    private const val REVIEW_OPENING_CHARS = 180

    /**
     * Which NeoDB item stands for the album, or null when NeoDB doesn't seem to have it. NeoDB's search is
     * loose: for "Museum" by OWIS, which it doesn't hold, it answers with a jazz "Museum" and a dozen other
     * museums (owner, 2026-11-09). So a hit must carry the album's title, and the artist must agree whenever
     * both sides name one; a title that is the other's plus an edition's words ("Blonde Deluxe Edition") needs
     * the artist to agree outright. The same release often has several items (OK Computer: 510 ratings on one,
     * 4 on the Apple Music edition), so among the hits the one most people rated wins.
     */
    fun pickAlbumItem(albumName: String, artistName: String?, items: List<ShelfItem.Item>): ShelfItem.Item? {
        val key = normalizeTitle(albumName)
        if (key.isEmpty()) return null
        val artistKeys = artistKeys(artistName)
        val candidates = items.take(SEARCH_WINDOW).filter { !it.uuid.isNullOrBlank() }
        val exact = mutableListOf<ShelfItem.Item>()
        val loose = mutableListOf<ShelfItem.Item>()
        candidates.forEach { item ->
            val title = normalizeTitle(item.title ?: item.displayTitle.orEmpty())
            if (title.isEmpty()) return@forEach
            val artist = artistAgreement(artistKeys, item.artist)
            when {
                title == key && artist != ArtistAgreement.Differs -> exact += item
                artist == ArtistAgreement.Same && isEditionOf(title, key) -> loose += item
            }
        }
        // maxByOrNull keeps the first of equal counts: search order breaks ties.
        return exact.maxByOrNull { it.ratingCount ?: 0 } ?: loose.maxByOrNull { it.ratingCount ?: 0 }
    }

    /**
     * One normalized title is the other followed by an edition's words and nothing else. A title that merely
     * contains the other is another release: for "范特西" by 周杰伦 neodb.social answers with "范特西plus" and
     * "依然范特西" (2026-11-13), and "Luv Is Rage 2" is not "Luv Is Rage".
     */
    internal fun isEditionOf(a: String, b: String): Boolean {
        val (shorter, longer) = if (a.length <= b.length) a to b else b to a
        if (!longer.startsWith(shorter)) return false
        val added = longer.substring(shorter.length)
        // A year or an ordinal alone ("… 2019", "… 25th") says too little: it needs a word beside it.
        return EditionAdded.matches(added) && EditionWord.containsMatchIn(added)
    }

    /** What an edition adds outside brackets, as [normalizeTitle] leaves it (no spaces, no punctuation). */
    private const val EDITION_WORD = "deluxe|super|expanded|extended|special|limited|collectors?|anniversary|" +
        "edition|version|remaster(?:ed)?|reissue|bonus|tracks?|mono|stereo|vinyl|" +
        "豪华|豪華|特别|特別|限定|限量|纪念|紀念|周年|週年|重制|重製|复刻|復刻|经典|經典|专辑|專輯|黑胶|黑膠|版|盤|盘"
    private val EditionWord = Regex(EDITION_WORD)

    /** Edition words, with a year ("2011 Remaster") or a count ("20th Anniversary", "25周年紀念版") among them. */
    private val EditionAdded = Regex("""(?:$EDITION_WORD|(?:19|20)\d{2}|\d{1,3}(?:st|nd|rd|th|周年|週年))+""")

    internal enum class ArtistAgreement { Same, Differs, Unknown }

    /** "A, B & C feat. D" → each name, normalized like a title. */
    internal fun artistKeys(artistName: String?): List<String> =
        artistNames(artistName)
            .map { normalizeName(it) }
            .filter { it.isNotEmpty() }

    /** "A, B & C feat. D" → "A", "B", "C", "D", as written. */
    internal fun artistNames(artistName: String?): List<String> =
        artistName.orEmpty()
            .split(ArtistSeparators)
            .map(String::trim)
            .filter(String::isNotEmpty)

    private val ArtistSeparators =
        Regex("""\s*(?:,|&|/|、|;|＆|，|\bfeat\.?|\bft\.|\bwith\b|\bx\b)\s*""", RegexOption.IGNORE_CASE)

    internal fun artistAgreement(keys: List<String>, itemArtists: List<String>): ArtistAgreement {
        val names = itemArtists.map { normalizeName(it) }.filter { it.isNotEmpty() }
        if (keys.isEmpty() || names.isEmpty()) return ArtistAgreement.Unknown
        val same = keys.any { key -> names.any { name -> name == key || name.contains(key) || key.contains(name) } }
        return if (same) ArtistAgreement.Same else ArtistAgreement.Differs
    }

    private fun normalizeName(name: String): String = name.lowercase().filter { it.isLetterOrDigit() }

    /**
     * Case, punctuation, spaces and a trailing "(Remastered)" / "[Deluxe]" don't make a different album. A title
     * made of signs alone ("?", "( )", "÷") keeps them: they are all there is to compare, and without them the
     * album could match nothing.
     */
    fun normalizeTitle(title: String): String {
        val lowered = withoutTrailingBrackets(title).lowercase()
        return lowered.filter { it.isLetterOrDigit() }.ifEmpty { lowered.filterNot { it.isWhitespace() } }
    }

    /** "OK Computer (Remastered) [Deluxe]" → "OK Computer"; a title that is only brackets stays as it is. */
    fun withoutTrailingBrackets(title: String): String {
        var t = title.trim()
        while (true) {
            val stripped = t.replace(Regex("""\s*[(\[（【][^()\[\]（）【】]*[)\]）】]\s*$"""), "")
            if (stripped == t || stripped.isBlank()) break
            t = stripped
        }
        return t
    }

    fun albumVoices(instance: String, item: ShelfItem.Item): NeoDbAlbumVoices? {
        val uuid = item.uuid?.takeUnless(String::isBlank) ?: return null
        val links = item.externalResources.orEmpty().map { it.url }
        return NeoDbAlbumVoices(
            itemUuid = uuid,
            itemUrl = itemUrl(instance, item.url, uuid),
            title = item.title ?: item.displayTitle.orEmpty(),
            rating = item.rating,
            ratingCount = item.ratingCount ?: 0,
            distribution = item.ratingDistribution?.takeIf { it.size == 5 }.orEmpty(),
            doubanUrl = links.firstOrNull { "douban.com/" in it },
            discogsUrl = links.firstOrNull { "discogs.com/master/" in it }
                ?: links.firstOrNull { "discogs.com/release/" in it },
            musicBrainzUrl = links.firstOrNull { "musicbrainz.org/release-group/" in it }
                ?: links.firstOrNull { "musicbrainz.org/release/" in it },
        )
    }

    private fun itemUrl(instance: String, path: String?, uuid: String): String {
        val base = instance.trimEnd('/')
        return when {
            path.isNullOrBlank() -> "$base/album/$uuid"
            path.startsWith("http") -> path
            else -> base + (if (path.startsWith("/")) path else "/$path")
        }
    }

    fun page(page: Int, body: NeoDbPostPage): NeoDbVoicePage = NeoDbVoicePage(
        // One voice per id: the list keys its cards by id, and a repeated key crashes a lazy grid.
        voices = body.data.mapNotNull(::voice).distinctBy { it.id },
        page = page,
        pages = body.pages,
        count = body.count,
    )

    /** A post becomes a voice only when it carries words: a Comment's text or a Review. */
    fun voice(post: NeoDbPost): NeoDbVoice? {
        val related = post.extNeodb?.relatedWith.orEmpty()
        val comment = related.firstOrNull { it.string("type") == "Comment" }
        val review = related.firstOrNull { it.string("type") == "Review" }
        val rating = related.firstOrNull { it.string("type") == "Rating" }
            ?.let { it["value"]?.jsonPrimitive?.doubleOrNull }
            ?.toInt()
            ?.takeIf { it in 1..10 }
        val reviewTitle = review?.string("name")?.trim()?.takeIf(String::isNotEmpty)
        val text = when {
            review != null -> review.string("content").orEmpty().let(::reviewOpening)
            else -> comment?.string("content").orEmpty().trim()
        }
        if (text.isEmpty() && reviewTitle == null) return null
        val account = post.account
        val handle = account?.acct.orEmpty()
        val spoiler = post.spoilerText?.trim()?.takeIf(String::isNotEmpty)
        return NeoDbVoice(
            id = post.id.ifEmpty { review?.string("id") ?: comment?.string("id").orEmpty() },
            author = account?.displayName?.trim()?.takeIf(String::isNotEmpty)
                ?: account?.username
                ?: handle.substringBefore('@'),
            handle = handle,
            avatarUrl = account?.avatar,
            rating = rating,
            text = text,
            reviewTitle = reviewTitle,
            folded = post.sensitive || spoiler != null,
            foldNote = spoiler,
            url = review?.string("href") ?: post.url,
            createdAtMillis = post.createdAt?.let { at ->
                runCatching { Instant.parse(at).toEpochMilli() }.getOrNull()
            },
        )
    }

    /** A review is Markdown: its first lines as plain text, cut at a sentence when it can be. */
    fun reviewOpening(markdown: String): String {
        val plain = markdown
            .replace(Regex("""!\[[^\]]*]\([^)]*\)"""), "")
            .replace(Regex("""\[([^\]]*)]\([^)]*\)"""), "$1")
            .replace(Regex("""[*_#>`~]+"""), "")
            .lines()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .joinToString(" ")
        if (plain.length <= REVIEW_OPENING_CHARS) return plain
        val cut = plain.take(REVIEW_OPENING_CHARS)
        val sentenceEnd = cut.indexOfLast { it in "。！？.!?" }
        return if (sentenceEnd >= REVIEW_OPENING_CHARS / 2) cut.take(sentenceEnd + 1) else "$cut…"
    }

    fun rymSearchUrl(albumName: String, artist: String?): String =
        "https://rateyourmusic.com/search?searchtype=l&searchterm=" + encode(query(albumName, artist))

    fun aotySearchUrl(albumName: String, artist: String?): String =
        "https://www.albumoftheyear.org/search/albums/?q=" + encode(query(albumName, artist))

    fun neoDbSearchUrl(instance: String, albumName: String, artist: String?): String =
        instance.trimEnd('/') + "/search?c=music&q=" + encode(query(albumName, artist))

    fun query(albumName: String, artist: String?): String =
        listOfNotNull(albumName.trim(), artist?.trim()?.takeIf(String::isNotEmpty)).joinToString(" ")

    /**
     * A link the page may hand to the browser. Post and catalogue links come from NeoDB and, through
     * federation, from any server its users follow: only a web address is opened, never another scheme.
     */
    fun isWebLink(url: String): Boolean =
        url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)

    /** `https://www.discogs.com/master/21491-Radiohead-OK-Computer` → ("master", 21491). */
    fun discogsId(url: String): Pair<String, Long>? {
        val match = Regex("""discogs\.com/(?:[a-z]{2}/)?(master|release)/(\d+)""").find(url) ?: return null
        return match.groupValues[1] to match.groupValues[2].toLong()
    }

    /** `https://musicbrainz.org/release/<mbid>` → ("release", mbid). */
    fun musicBrainzId(url: String): Pair<String, String>? {
        val match = Regex("""musicbrainz\.org/(release-group|release)/([0-9a-fA-F-]{36})""").find(url) ?: return null
        return match.groupValues[1] to match.groupValues[2]
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun JsonObject.string(key: String): String? =
        this[key]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
}
