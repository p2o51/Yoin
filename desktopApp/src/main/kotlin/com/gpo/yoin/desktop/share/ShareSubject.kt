package com.gpo.yoin.desktop.share

import androidx.compose.ui.graphics.ImageBitmap
import com.gpo.yoin.desktop.data.AlbumAboutView
import com.gpo.yoin.desktop.data.AlbumScore
import com.gpo.yoin.desktop.data.AlbumScoreKind
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.StoreData
import com.gpo.yoin.desktop.data.SongAboutKey
import com.gpo.yoin.desktop.data.TrackCollection
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.data.forSong
import com.gpo.yoin.shared.albumabout.AlbumCreditLabels
import com.gpo.yoin.shared.albumabout.YoinAlbumAbout
import com.gpo.yoin.shared.data.model.LyricCreditRole
import com.gpo.yoin.shared.data.model.Lyrics
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.shared.share.ShareAboutLabels
import com.gpo.yoin.shared.share.ShareAboutSources
import com.gpo.yoin.shared.share.ShareCredit
import com.gpo.yoin.shared.share.ShareNote
import com.gpo.yoin.shared.share.YoinShareCards

/** What the Share popover is for: a song or an album (artists and playlists keep Copy link alone, as on the phone). */
sealed interface ShareSubject {
    val kind: ItemKind
    val id: String
    val source: com.gpo.yoin.desktop.player.DesktopSource
    val title: String
    val coverUrl: String?

    data class Song(val item: TrackItem, override val coverUrl: String?) : ShareSubject {
        override val kind get() = ItemKind.SONG
        override val id get() = item.track.id
        override val source get() = item.track.source
        override val title get() = item.track.title
    }

    data class Album(val item: LibraryItem) : ShareSubject {
        override val kind get() = ItemKind.ALBUM
        override val id get() = item.id
        override val source get() = item.source
        override val title get() = item.title
        override val coverUrl get() = item.coverUrl
    }
}

/** song.link and album.link (Android `AggregateLinkClient.pageUrlFor`): one page that opens in every service. */
object SongLinks {
    /**
     * The song.link (a song) or album.link (an album) page for the item whose page on its service is [serviceUrl]:
     * `https://song.link/s/<id>` for Spotify, `/i/<id>` for Apple Music; null for artists, playlists, other services
     * and links that aren't a song or album.
     */
    fun pageUrlFor(serviceUrl: String?, kind: ItemKind): String? {
        if (serviceUrl == null || (kind != ItemKind.SONG && kind != ItemKind.ALBUM)) return null
        val link = YoinMusicLinkParser.parse(serviceUrl) ?: return null
        val expected = if (kind == ItemKind.SONG) YoinMusicLinkKind.Track else YoinMusicLinkKind.Album
        if (link.kind != expected) return null
        val host = if (kind == ItemKind.SONG) "song.link" else "album.link"
        return when (link.service) {
            YoinMusicLinkService.Spotify -> "https://$host/s/${link.id}"
            YoinMusicLinkService.AppleMusic -> "https://$host/i/${link.id}"
            else -> null
        }
    }
}

/**
 * A song's share content from what the Mac holds: the phone's About for it (synced read only), its credits from the
 * lyrics shown ([lyrics], when they are this song's) and the server, and the note the phone would pick (the one at
 * [positionMs] when it is playing, else the newest).
 */
fun songShareContent(
    item: TrackItem,
    store: StoreData,
    lyrics: Lyrics?,
    labels: ShareAboutLabels,
    cover: ImageBitmap?,
    positionMs: Long = -1L,
): SongShareContent {
    val t = item.track
    val rows = store.songAbouts.forSong(SongAboutKey.of(t.title, t.artist, t.album))
    val credits = lyrics?.credits
    val sources = ShareAboutSources(
        lyricist = credits?.namesFor(LyricCreditRole.Lyricist),
        composer = credits?.namesFor(LyricCreditRole.Composer),
        arranger = credits?.namesFor(LyricCreditRole.Arranger),
        producer = credits?.namesFor(LyricCreditRole.Producer),
        serverComposer = item.composer,
        year = item.year,
    )
    val about = YoinShareCards.aboutPick(rows.map { it.toShareEntry() }, sources, labels, null, null)
    val notes = store.notes[item.key].orEmpty().map { ShareNote(it.id, it.text, it.atMs, it.createdAt) }
    val note = YoinShareCards.notePick(notes, null, positionMs)
    return SongShareContent(t.title, t.artist, cover, about, note)
}

/**
 * An album's share content (Android `albumShareContent`): the About paragraph the scrapbook shows (the service's own
 * notes signed [appleName]) with its credits, and your review with the score the page draws (yours, else the songs'
 * average) and when the review was last written.
 */
fun albumShareContent(
    c: TrackCollection,
    store: StoreData,
    creditLabels: AlbumCreditLabels,
    appleName: String,
    average: Float?,
    ratedCount: Int,
    cover: ImageBitmap?,
): AlbumShareContent {
    val head = c.head
    val about = AlbumAboutView.of(store.albumAbouts, head.key, c.labels, c.releaseDate, c.editorialNotes)
    val dateText = about.credits.firstNotNullOfOrNull { it.date }?.let { com.gpo.yoin.desktop.pages.releaseDateText(it) }
    val credits = YoinAlbumAbout.creditsLine(about.credits, creditLabels, dateText)?.rows.orEmpty().map { ShareCredit(it.label, it.value) }
    val own = store.albumRatingOf(head.source, head.id)
    val score = AlbumScore.of(own?.score, average, ratedCount)
    val year = head.year ?: c.releaseDate?.take(4)?.toIntOrNull()
    return AlbumShareContent(
        title = head.title,
        artist = head.subtitle.orEmpty(),
        year = year,
        cover = cover,
        aboutCredits = credits,
        aboutParagraph = about.blurb?.takeIf(String::isNotBlank),
        serviceName = appleName.takeIf { about.fromService },
        review = own?.words,
        score = score.shown,
        scoreIsAverage = score.kind == AlbumScoreKind.AVERAGE,
        writtenAt = own?.reviewUpdatedAt ?: own?.updatedAt,
    )
}
