package com.gpo.yoin.data.source.spotify

/*
 * Spotify's radios on Home's Made For You (owner 2026-12-05,「这几个可以一起放到 made for you 里面」):
 * the artist and song radios Spotify lists for the account, after its own Made For You playlists.
 *
 * Measured on the Pixel Tablet with App Remote's ContentApi (2026-12-05, reads only):
 * getRecommendedContentItems("default") lists Spotify's Home as `spotify:section:…` items, and
 * getChildrenOfItem on a section lists its cards. "Recommended Stations" holds the artist and song
 * radios — `spotify:playlist:37i9dQZF1E4…` / `37i9dQZF1E8…`, titled "<Name> Radio", the subtitle five of
 * its artists — and a radio played lately shows up in other sections too ("More Radio" in "Good
 * afternoon"). Each lists its 50 songs like a Made For You playlist does, so the playlist page reads it
 * the same way. Section ids differ per account and titles per language, so neither is hard-coded: every
 * section is looked through, a radio is told by its id prefix or its title, and a section whose title
 * says stations gives all its Spotify-made playlists. A song's own radio uri (`spotify:station:track:…`,
 * `spotify:radio:track:…`) reads as nothing, so there is no per-song radio here.
 *
 * The radio Spotify plays now (its player context: a "… Radio" `37i9dQZF1E…` playlist) comes first, and
 * is remembered for the account so it stays once Spotify moves on.
 */

/** How many radios Made For You shows, after the account's own playlists. */
const val HOME_RADIO_MAX = 8

/** How many radios played in Spotify are remembered per account. */
const val REMEMBERED_RADIO_MAX = 4

/** The content type whose recommended items are Spotify's Home sections. */
internal const val HOME_SECTIONS_TYPE = "default"

/**
 * The radios in Spotify's Home sections, in their order, at most [max]; it stops reading sections once
 * it has them. A section that can't be read is skipped; fails when the sections can't be listed, or
 * none of them could be read.
 */
suspend fun SpotifyContentBrowser.spotifyRadios(max: Int = HOME_RADIO_MAX): Result<List<MadeForYouPlaylist>> {
    val roots = recommended(HOME_SECTIONS_TYPE).getOrElse { return Result.failure(it) }.items
    val radios = LinkedHashMap<String, MadeForYouPlaylist>()
    fun add(item: SpotifyContentItem, inStations: Boolean) {
        item.toRadio(inStations)?.let { radios.putIfAbsent(it.rawId, it) }
    }
    roots.forEach { add(it, inStations = false) }
    val sections = roots.filter { it.uri.startsWith(SECTION_URI_PREFIX) }.take(SECTION_READ_MAX)
    var read = 0
    var failed: Throwable? = null
    for (section in sections) {
        if (radios.size >= max) break
        val page = children(section.uri, SECTION_PAGE, 0)
        page.exceptionOrNull()?.let { failed = it }
        val items = page.getOrNull()?.items ?: continue
        read++
        val stations = STATIONS_TITLE.containsMatchIn(section.title)
        items.forEach { add(it, stations) }
    }
    val failure = failed
    if (failure != null && read == 0 && radios.isEmpty()) return Result.failure(failure)
    return Result.success(radios.values.take(max))
}

/**
 * [item] as a radio, or null when it isn't one: a playlist Spotify makes for the account
 * (`37i9dQZF1E…`) that is a radio by its id ([MadeForYouKind.Radio]), or one of no known kind titled
 * "… Radio" (电台, ラジオ, 라디오) or listed in a stations section ([inStations]).
 */
internal fun SpotifyContentItem.toRadio(inStations: Boolean): MadeForYouPlaylist? {
    if (!uri.startsWith(PLAYLIST_URI_PREFIX)) return null
    val rawId = uri.removePrefix(PLAYLIST_URI_PREFIX)
    if (!rawId.startsWith(SPOTIFY_PERSONAL_PREFIX) || title.isBlank()) return null
    val radio = when (madeForYouKind(rawId)) {
        MadeForYouKind.Radio -> true
        MadeForYouKind.Other -> inStations || RADIO_TITLE.containsMatchIn(title.trim())
        else -> false
    }
    if (!radio) return null
    return MadeForYouPlaylist(
        rawId = rawId,
        title = title,
        subtitle = subtitle,
        imageUrl = imageUrl,
        kind = MadeForYouKind.Radio,
    )
}

/** The radio Spotify plays in [context], or null when it plays something else (or nothing). */
fun radioPlaying(context: SpotifyPlayingContext?): MadeForYouPlaylist? = context?.let {
    SpotifyContentItem(uri = it.uri, title = it.title, subtitle = "", imageUrl = null, playable = true)
        .toRadio(inStations = false)
}

/** [remembered] with [radio] first (keeping what was known of it), at most [max]. */
fun rememberRadio(
    remembered: List<MadeForYouPlaylist>,
    radio: MadeForYouPlaylist,
    max: Int = REMEMBERED_RADIO_MAX,
): List<MadeForYouPlaylist> = sameRadiosMerged(listOf(radio) + remembered).take(max)

/**
 * Home's Made For You shelf: the account's own playlists ([own], in their order), then its radios —
 * the one Spotify plays now, those played before (latest first), then those Spotify recommends — each
 * once, none that is already one of [own], at most [maxRadios].
 */
fun madeForYouShelf(
    own: List<MadeForYouPlaylist>,
    playing: MadeForYouPlaylist?,
    remembered: List<MadeForYouPlaylist>,
    recommended: List<MadeForYouPlaylist>,
    maxRadios: Int = HOME_RADIO_MAX,
): List<MadeForYouPlaylist> {
    val ownIds = own.mapTo(HashSet()) { it.rawId }
    val radios = sameRadiosMerged(listOfNotNull(playing) + remembered + recommended)
        .filter { it.rawId !in ownIds }
        .take(maxRadios)
    return own.distinctBy { it.rawId } + radios
}

/** Each radio once, where it first appears, with the subtitle and cover any listing of it had. */
private fun sameRadiosMerged(radios: List<MadeForYouPlaylist>): List<MadeForYouPlaylist> =
    radios.groupBy { it.rawId }.values.map { same ->
        same.first().copy(
            subtitle = same.firstOrNull { it.subtitle.isNotBlank() }?.subtitle.orEmpty(),
            imageUrl = same.firstNotNullOfOrNull { it.imageUrl },
        )
    }

/** The first song's cover of the playlist [rawId], for a radio Spotify gave none for (its player context). */
suspend fun SpotifyContentBrowser.firstSongCover(rawId: String): String? =
    children("$PLAYLIST_URI_PREFIX$rawId", 1, 0).getOrNull()?.items?.firstNotNullOfOrNull { it.imageUrl }

/** Playlists Spotify makes for one account (Made For You, radios), as opposed to its editorial ones. */
private const val SPOTIFY_PERSONAL_PREFIX = "37i9dQZF1E"
private const val SECTION_URI_PREFIX = "spotify:section:"
private const val SECTION_PAGE = 20
private const val SECTION_READ_MAX = 40
private val RADIO_TITLE = Regex("(\\bradio|电台|電台|ラジオ|라디오)$", RegexOption.IGNORE_CASE)
private val STATIONS_TITLE = Regex("station|radio|电台|電台|ラジオ|라디오|ステーション", RegexOption.IGNORE_CASE)
