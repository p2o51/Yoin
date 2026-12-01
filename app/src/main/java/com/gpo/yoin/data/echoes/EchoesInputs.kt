package com.gpo.yoin.data.echoes

import com.gpo.yoin.data.local.EchoPlayRow
import com.gpo.yoin.data.local.LibraryAlbumDate
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.echoes.EchoDate
import com.gpo.yoin.shared.echoes.EchoListen
import com.gpo.yoin.shared.echoes.EchoRelease
import com.gpo.yoin.shared.echoes.EchoWriting
import com.gpo.yoin.shared.echoes.EchoWritingKind
import com.gpo.yoin.shared.memory.MemoryLedgerEntry
import com.gpo.yoin.shared.memory.MemoryLedgerKind
import com.gpo.yoin.shared.memory.ledgerAlbumKey
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/*
 * Android's rows as 回响 / Echoes' plain inputs (:shared com.gpo.yoin.shared.echoes): every timestamp becomes a
 * date in the device's time zone here, so the shared rules only ever see calendar dates.
 */

fun LocalDate.toEchoDate(): EchoDate = EchoDate(year, monthValue, dayOfMonth)

fun EchoDate.toLocalDate(): LocalDate = LocalDate.of(year, month, day)

fun Long.toEchoDate(zone: ZoneId): EchoDate = Instant.ofEpochMilli(this).atZone(zone).toLocalDate().toEchoDate()

/** An album as listed in [profileId]'s library, as its date row; null when the service gives no year. */
fun Album.toLibraryAlbumDate(profileId: String, now: Long): LibraryAlbumDate? {
    val date = releaseDate ?: return null
    return LibraryAlbumDate(
        profileId = profileId,
        provider = id.provider,
        albumId = id.rawId,
        name = nameWithoutVersion,
        artist = artist.orEmpty(),
        coverKey = CoverRef.toStorageKey(coverArt),
        year = date.year,
        month = date.month,
        day = date.day,
        updatedAt = now,
    )
}

fun LibraryAlbumDate.toEchoRelease(): EchoRelease? {
    val m = month ?: return null
    val d = day ?: return null
    return EchoRelease(
        albumKey = ledgerAlbumKey(profileId, provider, albumId),
        albumName = name,
        artist = artist,
        coverKey = coverKey,
        released = EchoDate(year, m, d),
    )
}

/** A ledger entry as a writing; null for kinds 回响 doesn't show (titles are names, not writing). */
fun MemoryLedgerEntry.toEchoWriting(zone: ZoneId): EchoWriting? {
    val kind = when (kind) {
        MemoryLedgerKind.Review -> EchoWritingKind.Review
        MemoryLedgerKind.AlbumNote -> EchoWritingKind.AlbumNote
        MemoryLedgerKind.SongNote -> EchoWritingKind.SongNote
        MemoryLedgerKind.AlbumRating -> EchoWritingKind.AlbumRating
        MemoryLedgerKind.TrackRating -> EchoWritingKind.TrackRating
        MemoryLedgerKind.Title -> return null
    }
    return EchoWriting(
        id = id,
        kind = kind,
        date = at.toEchoDate(zone),
        at = at,
        albumKey = album?.key,
        albumName = album?.name,
        artist = album?.artist,
        coverKey = album?.coverKey,
        songKey = songId?.let { ledgerAlbumKey(profileId, songProvider ?: album?.provider.orEmpty(), it) },
        trackTitle = trackTitle,
        text = text,
        score = score,
        positionMs = positionMs,
    )
}

fun EchoPlayRow.toEchoListen(date: EchoDate): EchoListen = EchoListen(
    date = date,
    albumKey = ledgerAlbumKey(profileId, provider, MediaId.storedRawId(provider, albumId)),
    albumName = albumName,
    artist = artist,
    coverKey = coverArtId?.takeIf { it.isNotBlank() },
    plays = plays,
    lastAt = lastAt,
)

/** `profileId|provider|albumId` back into its parts; null when it isn't one. */
data class EchoAlbumRef(val profileId: String, val provider: String, val albumId: String) {
    val mediaId: MediaId get() = MediaId(provider, albumId)

    companion object {
        fun parse(key: String?): EchoAlbumRef? {
            val parts = key?.split('|', limit = 3) ?: return null
            if (parts.size != 3 || parts.any { it.isEmpty() }) return null
            return EchoAlbumRef(parts[0], parts[1], parts[2])
        }
    }
}
