package com.gpo.yoin.ui.library

import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.shared.search.SearchQuery
import com.gpo.yoin.shared.search.holds

/*
 * The saved-library scope's filter, by :shared's rule for a row (SearchRowMatch.kt): every word typed is somewhere in
 * what the row shows, whatever the order, case, width, accents, apostrophes or 简 / 繁.
 */

/** The query read once, for every row it is held against. */
internal fun String.normaliseForSearch(): SearchQuery = SearchQuery(this)

// Match only fields rendered in result rows; omit opaque IDs and hidden metadata.

internal fun Artist.matchesSearchToken(query: SearchQuery): Boolean = query.holds(name)

internal fun Album.matchesSearchToken(query: SearchQuery): Boolean = query.holds(name, artist)

internal fun Track.matchesSearchToken(query: SearchQuery): Boolean = query.holds(title, artist, album)

internal fun Playlist.matchesSearchToken(query: SearchQuery): Boolean = query.holds(name, owner)
