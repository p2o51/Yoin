package com.gpo.yoin.ui.library

import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.Track
import java.text.Normalizer

internal fun String.normaliseForSearch(): String = foldForLibrarySearch(trim())

/**
 * Folds [text] for saved-library matching: lowercases and strips combining diacritics on Latin,
 * Greek, and Cyrillic letters (plus non-decomposing barred/stroked Latin letters such as `đ`, `ø`,
 * `ł`, and `ħ`). Kana voicing marks and Hangul syllables are preserved as distinct letters.
 */
internal fun foldForLibrarySearch(text: String): String {
    if (text.all { it.code < 0x80 }) return text.lowercase()
    val decomposed = Normalizer.normalize(text, Normalizer.Form.NFD)
    val folded = StringBuilder(decomposed.length)
    for (char in decomposed) {
        if (char.isSearchDiacritic()) continue
        folded.append(
            when (char) {
                'đ', 'Đ' -> 'd'
                'ø', 'Ø' -> 'o'
                'ł', 'Ł' -> 'l'
                'ħ', 'Ħ' -> 'h'
                else -> char
            },
        )
    }
    return Normalizer.normalize(folded, Normalizer.Form.NFC).lowercase()
}

/** Combining diacritical mark Unicode blocks (U+0300 and extensions). */
private fun Char.isSearchDiacritic(): Boolean =
    this in '\u0300'..'\u036F' ||
        this in '\u1AB0'..'\u1AFF' ||
        this in '\u1DC0'..'\u1DFF' ||
        this in '\u20D0'..'\u20FF' ||
        this in '\uFE20'..'\uFE2F'

internal fun String?.containsSearchToken(token: String): Boolean {
    val value = this ?: return false
    return value.isNotBlank() && foldForLibrarySearch(value).contains(token)
}

// Match only fields rendered in result rows; omit opaque IDs and hidden metadata.

internal fun Artist.matchesSearchToken(token: String): Boolean = name.containsSearchToken(token)

internal fun Album.matchesSearchToken(token: String): Boolean =
    name.containsSearchToken(token) || artist.containsSearchToken(token)

internal fun Track.matchesSearchToken(token: String): Boolean =
    title.containsSearchToken(token) ||
        artist.containsSearchToken(token) ||
        album.containsSearchToken(token)

internal fun Playlist.matchesSearchToken(token: String): Boolean =
    name.containsSearchToken(token) || owner.containsSearchToken(token)
