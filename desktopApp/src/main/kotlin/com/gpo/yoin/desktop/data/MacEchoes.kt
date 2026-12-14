package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.shared.echoes.EchoDate
import com.gpo.yoin.shared.echoes.EchoListen
import com.gpo.yoin.shared.echoes.EchoPick
import com.gpo.yoin.shared.echoes.EchoPickKind
import com.gpo.yoin.shared.echoes.EchoRelease
import com.gpo.yoin.shared.echoes.EchoWriting
import com.gpo.yoin.shared.echoes.EchoWritingKind
import com.gpo.yoin.shared.echoes.EchoesDay
import com.gpo.yoin.shared.echoes.EchoesHomeMode
import com.gpo.yoin.shared.echoes.YoinEchoes
import com.gpo.yoin.shared.memory.ledgerAlbumKey
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/*
 * 回响 / Echoes on the Mac (Mac 0.8 WP13; Android data/echoes/EchoesInputs.kt + EchoesRepository.kt and
 * ui/echoes/EchoesCopy.kt): the Mac's own rows as :shared's plain inputs — song notes, album notes (the phone's
 * synced ones too) and track scores as writings, the library's albums with a day-precise release date as releases,
 * this Mac's plays summed per album and day as listened days — every timestamp turned into a date in the Mac's time
 * zone here. The rules (Feb 29, ranking, the listened-day fallback, Home's cards / row split) are :shared's
 * [YoinEchoes], unchanged. Keys are Android's `profileId|provider|albumId`, with the Mac's own ids.
 *
 * Album scores and reviews (Mac 0.8 WP14: the album page's Rate and comment, the phone's synced ones too) echo as
 * Android's ledger has them: a score on the day it was given, a review on the day it was written. What the Mac has
 * less of: plays are this Mac's (the newest [StoreData.MAX_PLAYS]); a writing's album is known when this Mac played
 * the song (or for an album note, score or review, when the library or a play names the album).
 */
object MacEchoes {

    fun LocalDate.toEchoDate(): EchoDate = EchoDate(year, monthValue, dayOfMonth)

    fun Long.toEchoDate(zone: ZoneId): EchoDate = Instant.ofEpochMilli(this).atZone(zone).toLocalDate().toEchoDate()

    /** "2014-05-20" (or a longer ISO time) as a date; null for "2014-05" / "2014" (only day-precise dates echo). */
    fun releaseDay(iso: String?): EchoDate? {
        val m = iso?.let { Regex("""^(\d{4})-(\d{2})-(\d{2})""").find(it.trim()) } ?: return null
        val (y, mo, d) = m.destructured
        return runCatching { LocalDate.of(y.toInt(), mo.toInt(), d.toInt()).toEchoDate() }.getOrNull()
    }

    /** An album key's parts back: `profileId|provider|albumId`. */
    data class AlbumRef(val accountId: String, val source: DesktopSource, val albumId: String) {
        companion object {
            fun parse(key: String?): AlbumRef? {
                val parts = key?.split('|', limit = 3)?.takeIf { it.size == 3 && it.none(String::isEmpty) } ?: return null
                return AlbumRef(parts[0], sourceOfProvider(parts[1]) ?: return null, parts[2])
            }
        }
    }

    private fun sourceOfKey(prefix: String) = DesktopSource.entries.firstOrNull { it.name.lowercase() == prefix }

    /** Everything a day is read from, gathered once from the store and the libraries' album lists. */
    class Inputs(val writings: List<EchoWriting>, val releases: List<EchoRelease>, val listens: List<EchoListen>)

    /**
     * The store's rows as inputs. [albums] are each account's library albums (the active account's first, as Android
     * gives the account in use first: its copy of an album saved twice wins). Accounts that no longer exist don't count.
     */
    fun inputs(d: StoreData, albums: Map<String, List<LibraryItem>>, zone: ZoneId): Inputs {
        val accounts = listOfNotNull(d.activeAccount?.id) + d.accounts.map { it.id }.filterNot { it == d.activeAccount?.id }
        val counted = accounts.toSet()
        fun owner(accountId: String?, source: DesktopSource) = accountId ?: d.accountFor(source)?.id
        // What this Mac's plays say about a song and an album (newest first): its album, names and cover.
        val songPlays = HashMap<Pair<DesktopSource, String>, TrackSnapshot>()
        val albumPlays = HashMap<Pair<DesktopSource, String>, TrackSnapshot>()
        d.plays.forEach { p ->
            songPlays.putIfAbsent(p.track.source to p.track.id, p.track)
            p.track.albumId?.let { albumPlays.putIfAbsent(p.track.source to it, p.track) }
        }
        val libraryAlbums = HashMap<Pair<DesktopSource, String>, LibraryItem>()
        albums.values.flatten().forEach { libraryAlbums.putIfAbsent(it.source to it.id, it) }

        val writings = ArrayList<EchoWriting>()
        d.notes.forEach { (key, list) ->
            val source = sourceOfKey(key.substringBefore(':')) ?: return@forEach
            val songId = key.substringAfter(':', "").takeIf(String::isNotEmpty) ?: return@forEach
            val play = songPlays[source to songId]
            list.forEach { n ->
                val account = owner(n.accountId, source)?.takeIf { it in counted } ?: return@forEach
                val albumId = play?.albumId
                writings += EchoWriting(
                    id = "song_note:${n.id}",
                    kind = EchoWritingKind.SongNote,
                    date = n.createdAt.toEchoDate(zone),
                    at = n.createdAt,
                    albumKey = albumId?.let { ledgerAlbumKey(account, source.provider(), it) },
                    albumName = play?.album,
                    artist = n.artist ?: play?.artist,
                    coverKey = play?.coverRef,
                    songKey = ledgerAlbumKey(account, source.provider(), songId),
                    trackTitle = n.title ?: play?.title,
                    text = n.text,
                    score = null,
                    positionMs = n.atMs,
                )
            }
        }
        d.albumNotes.forEach { (key, list) ->
            val source = sourceOfKey(key.substringBefore(':')) ?: return@forEach
            val rest = key.substringAfter(':', "")
            if (!rest.startsWith("album:")) return@forEach // a playlist's scrapbook isn't an album's
            val albumId = rest.removePrefix("album:").takeIf(String::isNotEmpty) ?: return@forEach
            val item = libraryAlbums[source to albumId]
            val play = albumPlays[source to albumId]
            list.forEach { n ->
                val account = owner(n.accountId, source)?.takeIf { it in counted } ?: return@forEach
                writings += EchoWriting(
                    id = "album_note:${n.id}",
                    kind = EchoWritingKind.AlbumNote,
                    date = n.createdAt.toEchoDate(zone),
                    at = n.createdAt,
                    albumKey = ledgerAlbumKey(account, source.provider(), albumId),
                    albumName = n.title ?: item?.title ?: play?.album,
                    artist = n.artist ?: item?.subtitle ?: play?.artist,
                    coverKey = item?.coverRef ?: play?.coverRef,
                    songKey = null,
                    trackTitle = null,
                    text = n.text,
                    score = null,
                    positionMs = null,
                )
            }
        }
        // Android `buildMemoryLedger`: an album row gives a score (rating > 0, at its updatedAt) and a review (at its
        // reviewUpdatedAt, else updatedAt) as two writings; an album it can't name is left out.
        d.albumRatings.forEach { r ->
            if (r.accountId !in counted) return@forEach
            val source = sourceOfProvider(r.provider) ?: return@forEach
            val albumId = macAlbumId(source, r.albumId)
            val item = libraryAlbums[source to albumId]
            val play = albumPlays[source to albumId]
            val name = item?.title ?: play?.album ?: return@forEach
            val base = "${r.accountId}|${r.provider}|$albumId"
            fun writing(id: String, kind: EchoWritingKind, at: Long, text: String?, score: Float?) = EchoWriting(
                id = id, kind = kind, date = at.toEchoDate(zone), at = at,
                albumKey = ledgerAlbumKey(r.accountId, r.provider, albumId),
                albumName = name, artist = item?.subtitle ?: play?.artist, coverKey = item?.coverRef ?: play?.coverRef,
                songKey = null, trackTitle = null, text = text, score = score, positionMs = null,
            )
            if (r.rating > 0f && r.updatedAt > 0L) writings += writing("album-rating:$base", EchoWritingKind.AlbumRating, r.updatedAt, null, r.rating)
            r.words?.let { words ->
                val at = r.reviewUpdatedAt ?: r.updatedAt
                if (at > 0L) writings += writing("review:$base", EchoWritingKind.Review, at, words, null)
            }
        }
        d.localRatings.forEach { r ->
            val score = r.rating ?: return@forEach
            // A score from before scores had times (LEGACY_SCORE_TIME) has no day to echo on.
            if (r.updatedAt <= 0L || r.accountId !in counted) return@forEach
            val source = sourceOfProvider(r.provider) ?: return@forEach
            val songId = macTrackId(source, r.songId)
            val play = songPlays[source to songId] ?: return@forEach // nothing to call it by
            writings += EchoWriting(
                id = "track_rating:${r.accountId}:${r.provider}:${r.songId}",
                kind = EchoWritingKind.TrackRating,
                date = r.updatedAt.toEchoDate(zone),
                at = r.updatedAt,
                albumKey = play.albumId?.let { ledgerAlbumKey(r.accountId, r.provider, it) },
                albumName = play.album,
                artist = play.artist,
                coverKey = play.coverRef,
                songKey = ledgerAlbumKey(r.accountId, r.provider, songId),
                trackTitle = play.title,
                text = null,
                score = score,
                positionMs = null,
            )
        }

        val releases = accounts.flatMap { account ->
            albums[account].orEmpty().mapNotNull { a ->
                if (a.kind != ItemKind.ALBUM) return@mapNotNull null
                val day = releaseDay(a.releaseDate) ?: return@mapNotNull null
                EchoRelease(ledgerAlbumKey(account, a.source.provider(), a.id), a.title, a.subtitle.orEmpty(), a.coverRef, day)
            }
        }

        // Each album's plays per day (Android EchoesDao.albumPlays: one row per album and day, its plays and the last).
        data class DayAlbum(val date: EchoDate, val account: String, val source: DesktopSource, val albumId: String)
        val listens = d.plays.mapNotNull { p ->
            val albumId = p.track.albumId ?: return@mapNotNull null
            val account = owner(p.accountId, p.track.source)?.takeIf { it in counted } ?: return@mapNotNull null
            DayAlbum(p.playedAt.toEchoDate(zone), account, p.track.source, albumId) to p
        }.groupBy({ it.first }, { it.second }).map { (k, plays) ->
            val last = plays.maxBy { it.playedAt }
            EchoListen(
                date = k.date,
                albumKey = ledgerAlbumKey(k.account, k.source.provider(), k.albumId),
                albumName = last.track.album ?: last.track.title,
                artist = last.track.artist,
                coverKey = last.track.coverRef,
                plays = plays.size,
                lastAt = last.playedAt,
            )
        }
        return Inputs(writings, releases, listens)
    }

    /** [today]'s 回响 (Android `EchoesRepository.day`, without the empty day's look ahead, which Home doesn't show). */
    fun day(today: LocalDate, inputs: Inputs): EchoesDay =
        YoinEchoes.day(today.toEchoDate(), inputs.writings, inputs.releases, inputs.listens)

    /** The words a card wears (Android's string resources, resolved by the caller: the UI's, or plain English in tests). */
    interface Words {
        suspend fun yearsAgo(years: Int): String
        suspend fun turns(years: Int): String
        suspend fun plays(count: Int): String
        suspend fun cardEyebrow(years: Int): String
        suspend fun cardFooter(kind: String, year: Int): String
        suspend fun kindReview(): String
        suspend fun kindNote(): String
        suspend fun kindRating(): String
        suspend fun releasedToday(): String
        suspend fun listened(): String
    }

    /**
     * One echo as worded on Home (Android `EchoCard`): on the row, the [band] on the shape and the two lines under it;
     * on a big card, its [eyebrow], title, [byline], [words] and [footer].
     */
    data class Card(
        val key: String,
        val kind: EchoPickKind,
        val label: String,
        val band: String,
        val detail: String,
        val words: String?,
        val title: String,
        val subtitle: String,
        val eyebrow: String,
        val byline: String,
        val footer: String,
        val score: Float?,
        val song: Boolean,
        val songKey: String?,
        val albumKey: String?,
        val coverKey: String?,
    ) {
        val album: AlbumRef? get() = AlbumRef.parse(albumKey)

        /** The album to open when it is in the account in use; null otherwise (Android `openable`). */
        fun openable(activeAccountId: String?): AlbumRef? = album?.takeIf { it.accountId == activeAccountId }

        /** A writing's song, as the album page's track id (its scrapbook brings it into view). */
        val songId: String? get() = AlbumRef.parse(songKey)?.albumId

        val written: Boolean get() = kind == EchoPickKind.Writing
    }

    /** The day as Home words it (Android `EchoesCopy`): the big cards and the row, as :shared's [YoinEchoes.home] splits them. */
    data class Copy(val day: EchoesDay, val cards: List<Card>, val row: List<Card>) {
        /** The layout Home takes with [fallbackCount] Rediscover picks to fall back on. */
        fun mode(fallbackCount: Int): EchoesHomeMode = YoinEchoes.home(day, YoinEchoes.HOME_MAX_CARDS, fallbackCount).mode

        companion object {
            suspend fun of(day: EchoesDay, words: Words): Copy {
                val home = YoinEchoes.home(day, YoinEchoes.HOME_MAX_CARDS, 0)
                return Copy(day, home.cards.map { card(it, words) }, home.row.map { card(it, words) })
            }
        }
    }

    /** Android `EchoesWords.card`, word for word. */
    suspend fun card(pick: EchoPick, w: Words): Card {
        val sep = " · "
        return when (pick.kind) {
            EchoPickKind.Writing -> {
                val wr = requireNotNull(pick.writing)
                val kind = when (wr.kind) {
                    EchoWritingKind.Review -> w.kindReview()
                    EchoWritingKind.AlbumNote, EchoWritingKind.SongNote -> w.kindNote()
                    EchoWritingKind.AlbumRating, EchoWritingKind.TrackRating -> w.kindRating()
                }
                val song = wr.kind == EchoWritingKind.SongNote || wr.kind == EchoWritingKind.TrackRating
                val title = (if (song) wr.trackTitle else null)?.takeIf { it.isNotBlank() } ?: wr.albumName.orEmpty()
                val artist = wr.artist?.takeIf { it.isNotBlank() }
                val album = wr.albumName?.takeIf { song && it.isNotBlank() && it != title }
                Card(
                    key = "w:${wr.id}",
                    kind = pick.kind,
                    label = listOfNotNull(w.yearsAgo(pick.years), kind, wr.score?.let(::scoreText)).joinToString(sep),
                    band = w.yearsAgo(pick.years),
                    detail = listOfNotNull(kind, wr.score?.let(::scoreText)).joinToString(sep),
                    words = wr.text?.trim()?.takeIf { it.isNotEmpty() },
                    title = title,
                    subtitle = listOfNotNull(kind, artist).joinToString(sep),
                    eyebrow = w.cardEyebrow(pick.years),
                    byline = listOfNotNull(artist, album).joinToString(sep),
                    footer = w.cardFooter(kind, wr.date.year),
                    score = wr.score,
                    song = song,
                    songKey = wr.songKey,
                    albumKey = wr.albumKey,
                    coverKey = wr.coverKey,
                )
            }
            EchoPickKind.Anniversary -> {
                val a = requireNotNull(pick.anniversary)
                val byline = listOf(a.release.artist, a.release.released.year.toString()).filter { it.isNotBlank() }.joinToString(sep)
                Card(
                    key = "a:${a.release.albumKey}",
                    kind = pick.kind,
                    label = w.releasedToday() + sep + w.turns(a.years),
                    band = w.turns(a.years),
                    detail = w.turns(a.years),
                    words = null,
                    title = a.release.albumName,
                    subtitle = byline,
                    eyebrow = w.releasedToday(),
                    byline = byline,
                    footer = w.turns(a.years),
                    score = null,
                    song = false,
                    songKey = null,
                    albumKey = a.release.albumKey,
                    coverKey = a.release.coverKey,
                )
            }
            EchoPickKind.Listen -> {
                val l = requireNotNull(pick.listen)
                val plays = w.plays(l.plays)
                Card(
                    key = "l:${l.date.year}:${l.albumKey}",
                    kind = pick.kind,
                    label = w.yearsAgo(pick.years) + sep + w.listened(),
                    band = w.yearsAgo(pick.years),
                    detail = w.listened(),
                    words = null,
                    title = l.albumName,
                    subtitle = plays,
                    eyebrow = w.listened(),
                    byline = l.artist,
                    footer = plays,
                    score = null,
                    song = false,
                    songKey = null,
                    albumKey = l.albumKey,
                    coverKey = l.coverKey,
                )
            }
        }
    }

    /** A score as the cards print it: one decimal, a dot ("8.6"). */
    fun scoreText(value: Float): String = String.format(Locale.US, "%.1f", Math.round(value * 10.0) / 10.0)

    /** Plain English, Android's default strings (tests, previews). */
    object English : Words {
        override suspend fun yearsAgo(years: Int) = if (years == 1) "1 year ago" else "$years years ago"
        override suspend fun turns(years: Int) = "Turns $years"
        override suspend fun plays(count: Int) = if (count == 1) "1 play that day" else "$count plays that day"
        override suspend fun cardEyebrow(years: Int) = if (years == 1) "1 year ago today · you wrote" else "$years years ago today · you wrote"
        override suspend fun cardFooter(kind: String, year: Int) = "$kind · $year"
        override suspend fun kindReview() = "Review"
        override suspend fun kindNote() = "Note"
        override suspend fun kindRating() = "Rated"
        override suspend fun releasedToday() = "Released today"
        override suspend fun listened() = "Played that day"
    }
}
