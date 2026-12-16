package com.gpo.yoin.desktop.data

import com.gpo.yoin.shared.albumabout.YoinAlbumAbout
import com.gpo.yoin.shared.albumlink.AlbumLinkEdge
import com.gpo.yoin.shared.albumlink.AlbumLinkState
import com.gpo.yoin.shared.share.ShareAboutEntry
import kotlinx.serialization.Serializable

/**
 * One song About row as the phone wrote it (Android `song_about_entries`, synced as `song_about`), with the language
 * it was filed under ([language], the record's `targetLanguage`; "*" for the listener's own rows). Read only on the
 * desktop: it has no AI to write About.
 */
@Serializable
data class SongAboutRecord(
    val language: String,
    val titleKey: String,
    val artistKey: String,
    val albumKey: String,
    val titleDisplay: String,
    val artistDisplay: String,
    val albumDisplay: String,
    val kind: String,
    val entryKey: String,
    val promptText: String? = null,
    val titleText: String? = null,
    val answerText: String,
    val createdAt: Long,
    val updatedAt: Long,
) {
    /** The sync key's parts: one row per key. */
    val id: List<String> get() = listOf(language, titleKey, artistKey, albumKey, kind, entryKey)

    fun toShareEntry() = ShareAboutEntry(kind, entryKey, promptText, titleText, answerText)
}

/** The keys Android files a song's About under (`SongAboutEntry.normalize`). */
data class SongAboutKey(val title: String, val artist: String, val album: String) {
    companion object {
        fun of(title: String, artist: String, album: String?) = SongAboutKey(
            YoinAlbumAbout.questionKey(title),
            YoinAlbumAbout.questionKey(artist),
            YoinAlbumAbout.questionKey(album.orEmpty()),
        )
    }
}

/**
 * A song's About rows to show and share: the language of its newest AI row (the phone's language last time it asked),
 * plus the listener's own rows; blank answers left out (Android soft-deletes with an empty answer).
 */
fun List<SongAboutRecord>.forSong(key: SongAboutKey): List<SongAboutRecord> {
    val mine = filter { it.titleKey == key.title && it.artistKey == key.artist && it.albumKey == key.album && it.answerText.isNotBlank() }
    val language = mine.filter { it.language != "*" }.maxByOrNull { it.updatedAt }?.language
    return mine.filter { it.language == language || it.language == "*" }
}

/** One album link pair of an account (Android `album_links`): provider, the pair in stored order, its state. */
@Serializable
data class AlbumLinkRecord(
    val accountId: String,
    val provider: String,
    val albumIdA: String,
    val albumIdB: String,
    val state: String,
    val updatedAt: Long,
) {
    /** The pair as :shared's rules read it; null for a state a newer client wrote. */
    fun toEdge(): AlbumLinkEdge? = AlbumLinkState.fromWire(state)?.let { AlbumLinkEdge(provider, albumIdA, albumIdB, it, updatedAt) }

    fun samePair(other: AlbumLinkRecord) =
        accountId == other.accountId && provider == other.provider && albumIdA == other.albumIdA && albumIdB == other.albumIdB

    companion object {
        fun of(accountId: String, edge: AlbumLinkEdge) =
            AlbumLinkRecord(accountId, edge.provider, edge.albumIdA, edge.albumIdB, edge.state.wire, edge.updatedAt)
    }
}
