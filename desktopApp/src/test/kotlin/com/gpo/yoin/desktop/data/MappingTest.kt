package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.shared.data.model.AlbumInfo
import com.gpo.yoin.shared.data.model.MediaRef
import com.gpo.yoin.shared.data.model.PlaylistSummary
import com.gpo.yoin.shared.data.model.SongAudio
import com.gpo.yoin.shared.data.model.SongInfo
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MappingTest {
    private val urls = object : SubsonicUrls {
        override fun cover(coverArtId: String, sizePx: Int?) = "https://h/rest/getCoverArt.view?id=$coverArtId&size=$sizePx&u=u&t=T&s=S"
        override fun stream(songId: String) = "https://h/rest/stream.view?id=$songId&u=u&t=T&s=S"
    }
    private val map = SubsonicMapper(urls)

    private fun song(id: String = "s1", cover: String? = "al-1") = SongInfo(
        ref = MediaRef("subsonic", id), id = id, title = "Night Ferry", artist = "Kiri Ono", artistId = "ar-1",
        album = "Harbor Lights", albumId = "al-1", track = 2, disc = 1, durationSec = 211, coverArtId = cover,
        year = 2021, genre = "Indie", starred = true, starredAt = null, userRating = 4, suffix = "flac",
        contentType = "audio/flac", bitRate = 980, size = null, path = null, playCount = 3, played = null,
        artists = emptyList(), audio = SongAudio(null, null, null, null, 48000, 24, 2),
    )

    @Test
    fun subsonicSongBecomesAPlayableDesktopTrackWithAuthenticatedUrls() {
        val t = map.song(song())
        assertEquals(DesktopSource.SUBSONIC, t.track.source)
        assertEquals("s1", t.track.id)
        assertEquals(211_000L, t.track.durationMs)
        assertEquals("https://h/rest/stream.view?id=s1&u=u&t=T&s=S", t.track.streamUrl)
        assertEquals("https://h/rest/getCoverArt.view?id=al-1&size=600&u=u&t=T&s=S", t.track.coverUrl)
        // What may be persisted carries no auth: the cover's id only.
        assertEquals("al-1", t.coverRef)
        assertEquals("subsonic:s1", t.key)
        assertEquals("FLAC", t.format)
        assertEquals(24, t.bitDepth)
        assertEquals(48000, t.sampleRate)
        assertEquals(2, t.number)
    }

    @Test
    fun aSnapshotForTheStoreDropsStreamAndCoverUrls() {
        val snap = map.song(song()).snapshot()
        val json = Json.encodeToString(TrackSnapshot.serializer(), snap)
        assertEquals(false, json.contains("t=T"), json)
        assertEquals("al-1", snap.coverRef)
        assertEquals("al-1", snap.albumId)
    }

    @Test
    fun songWithoutCoverHasNoCoverUrl() {
        assertNull(map.song(song(cover = null)).track.coverUrl)
    }

    @Test
    fun albumKeepsItsNameWithoutTheServersVersionSuffix() {
        val a = AlbumInfo(
            ref = MediaRef("subsonic", "al-1"), id = "al-1", name = "Harbor Lights (Deluxe)", artist = "Kiri Ono",
            artistId = "ar-1", year = 2021, songCount = 8, durationSec = 1900, coverArtId = "al-1", starred = false,
            starredAt = null, userRating = null, playCount = 41, created = "2026-10-01T00:00:00Z", genre = null,
            releaseType = "album", songs = emptyList(), played = "2026-12-03T00:00:00Z", version = "Deluxe",
        )
        val item = map.album(a)
        assertEquals("Harbor Lights", item.title)
        assertEquals(ItemKind.ALBUM, item.kind)
        assertEquals("subsonic:album:al-1", item.key)
        assertEquals(41, item.playCount)
    }

    @Test
    fun appleMusicLibrarySongPlaysByItsCatalogId() {
        val json = Json.parseToJsonElement(
            """{"id":"i.abc","type":"library-songs","attributes":{"name":"Idol","artistName":"YOASOBI","albumName":"Idol",
               "durationInMillis":213000,"trackNumber":1,"discNumber":1,"genreNames":["J-Pop"],"releaseDate":"2023-04-12",
               "artwork":{"url":"https://a/{w}x{h}bb.jpg"},"playParams":{"id":"i.abc","kind":"song","catalogId":"1679278167"}}}""",
        ).jsonObject
        val t = AppleMusicMapper.song(json)!!
        assertEquals("1679278167", t.track.id)
        assertEquals(DesktopSource.APPLE_MUSIC, t.track.source)
        assertEquals("https://a/600x600bb.jpg", t.track.coverUrl)
        assertEquals(2023, t.year)
        assertNull(t.track.streamUrl)
    }

    @Test
    fun appleMusicTracksKeepSongsOnlyAndPlayByCatalogIdElseLibraryId() {
        val album = Json.parseToJsonElement(
            """{"data":[
              {"id":"i.1","type":"library-songs","attributes":{"name":"Super in Love","artistName":"ILLIT","playParams":{"id":"i.1","kind":"song","isLibrary":true,"catalogId":"6823102258"}}},
              {"id":"i.2","type":"library-songs","attributes":{"name":"Uploaded","artistName":"Me","playParams":{"id":"i.2","kind":"song","isLibrary":true}}},
              {"id":"i.3","type":"library-music-videos","attributes":{"name":"MV","artistName":"ILLIT","playParams":{"id":"i.3","kind":"musicVideo","catalogId":"123"}}},
              {"id":"i.4","type":"library-songs","attributes":{"name":"Odd","artistName":"X","playParams":{"id":"i.4","kind":"musicVideo"}}}
            ]}""",
        )
        val tracks = AppleMusicMapper.data(album).mapNotNull { AppleMusicMapper.song(it, "l.album") }
        assertEquals(listOf("6823102258", "i.2"), tracks.map { it.track.id })
        assertEquals("l.album", tracks.first().albumId)
    }

    @Test
    fun appleMusicResourcesMapByType() {
        fun item(type: String) = AppleMusicMapper.item(
            Json.parseToJsonElement("""{"id":"x","type":"$type","attributes":{"name":"N","artistName":"A"}}""").jsonObject,
        )
        assertEquals(ItemKind.ALBUM, item("library-albums")!!.kind)
        assertEquals(ItemKind.PLAYLIST, item("playlists")!!.kind)
        assertEquals(ItemKind.ARTIST, item("artists")!!.kind)
        assertNull(item("stations"))
    }

    /** An empty playlist has no cover (its getCoverArt is a stock picture): it wears its letter cover instead. */
    @Test
    fun subsonicPlaylistWithNoCoverKeepsOnlyItsName() {
        fun playlist(cover: String?) = map.playlist(
            PlaylistSummary(
                ref = MediaRef("subsonic", "pl"), id = "pl", name = "night", owner = "me", isPublic = false, comment = null,
                coverArtId = cover, songCount = 0, durationSec = 0, created = null, changed = null, canWrite = true, ownedByMe = true,
            ),
        )
        assertNull(playlist(null).coverUrl)
        assertNull(playlist(null).coverRef)
        assertEquals("night", playlist(null).letterName)
        assertEquals("https://h/rest/getCoverArt.view?id=pl&size=600&u=u&t=T&s=S", playlist("pl").coverUrl)
    }

    @Test
    fun subsonicSecretRoundTripsAndNeverHoldsThePassword() {
        val s = SubsonicSecret("tok", "salt")
        assertEquals(s, SubsonicSecret.decode(s.encode()))
        assertNull(SubsonicSecret.decode("not json"))
        assertNull(SubsonicSecret.decode(null))
    }
}
