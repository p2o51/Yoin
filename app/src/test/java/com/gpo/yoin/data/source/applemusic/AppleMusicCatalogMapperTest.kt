package com.gpo.yoin.data.source.applemusic

import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.ArtistCredit
import com.gpo.yoin.data.model.ContentRating
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.PlaylistUnreadableItem
import com.gpo.yoin.data.model.ReleaseDate
import com.gpo.yoin.data.model.ReleaseType
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.spotify.MadeForYouKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppleMusicCatalogMapperTest {

    private fun obj(json: String) = Json.parseToJsonElement(json).jsonObject

    @Test
    fun should_mapCatalogAlbumFieldsAndArtwork_when_catalogResourceIsComplete() {
        val resource = obj(
            """
            {
              "id": "1440857781",
              "type": "albums",
              "attributes": {
                "name": "Watch the Throne",
                "artistName": "JAY-Z & Kanye West",
                "trackCount": 12,
                "releaseDate": "2011-08-08",
                "genreNames": ["Hip-Hop/Rap", "Music"],
                "recordLabel": "Roc-A-Fella Records",
                "contentRating": "explicit",
                "isCompilation": false,
                "isSingle": false,
                "artwork": { "url": "https://is1-ssl.mzstatic.com/image/{w}x{h}bb.jpg" },
                "editorialNotes": { "standard": "A landmark collaboration.", "short": "Short note." }
              },
              "relationships": {
                "artists": {
                  "data": [
                    { "id": "130043", "type": "artists", "attributes": { "name": "JAY-Z" } },
                    { "id": "2715720", "type": "artists", "attributes": { "name": "Kanye West" } }
                  ]
                }
              }
            }
            """.trimIndent(),
        )

        val album = AppleMusicCatalogMapper.album(resource)

        assertEquals(MediaId(MediaId.PROVIDER_APPLE_MUSIC, "1440857781"), album.id)
        assertEquals("Watch the Throne", album.name)
        assertEquals("JAY-Z & Kanye West", album.artist)
        assertEquals(MediaId(MediaId.PROVIDER_APPLE_MUSIC, "130043"), album.artistId)
        assertEquals(CoverRef.Url("https://is1-ssl.mzstatic.com/image/600x600bb.jpg"), album.coverArt)
        assertEquals(12, album.songCount)
        assertEquals(2011, album.year)
        assertEquals(ReleaseDate(2011, 8, 8), album.releaseDate)
        assertEquals("Hip-Hop/Rap", album.genre)
        assertEquals(listOf("Roc-A-Fella Records"), album.recordLabels)
        assertEquals("A landmark collaboration.", album.editorialNotes)
        assertEquals(ContentRating.Explicit, album.contentRating)
        assertEquals(ReleaseType.Album, album.releaseType)
        assertEquals(
            listOf(
                ArtistCredit("JAY-Z", MediaId(MediaId.PROVIDER_APPLE_MUSIC, "130043")),
                ArtistCredit("Kanye West", MediaId(MediaId.PROVIDER_APPLE_MUSIC, "2715720")),
            ),
            album.artistCredits,
        )
    }

    @Test
    fun should_inheritCatalogMetadataAndId_when_libraryAlbumIncludesCatalogRelationship() {
        val resource = obj(
            """
            {
              "id": "l.abc123",
              "type": "library-albums",
              "attributes": {
                "name": "Blonde",
                "artistName": "Frank Ocean",
                "dateAdded": "2024-03-10T12:00:00Z",
                "releaseDate": "2016"
              },
              "relationships": {
                "catalog": {
                  "data": [
                    {
                      "id": "1146195596",
                      "type": "albums",
                      "attributes": {
                        "name": "Blonde",
                        "releaseDate": "2016-08-20",
                        "genreNames": ["R&B/Soul"],
                        "recordLabel": "Boys Don't Cry",
                        "contentRating": "explicit",
                        "isSingle": false,
                        "editorialNotes": { "short": "Minimalist classic." }
                      }
                    }
                  ]
                }
              }
            }
            """.trimIndent(),
        )

        val album = AppleMusicCatalogMapper.album(resource)

        assertEquals(MediaId(MediaId.PROVIDER_APPLE_MUSIC, "1146195596"), album.id)
        assertEquals("2024-03-10T12:00:00Z", album.addedAt)
        assertEquals("2024-03-10T12:00:00Z", album.libraryAddedAt)
        assertEquals(ReleaseDate(2016, 8, 20), album.releaseDate)
        assertEquals("R&B/Soul", album.genre)
        assertEquals(listOf("Boys Don't Cry"), album.recordLabels)
        assertEquals("Minimalist classic.", album.editorialNotes)
        assertEquals(ContentRating.Explicit, album.contentRating)
        assertEquals(ReleaseType.Album, album.releaseType)
    }

    @Test
    fun should_keepLibraryId_when_libraryAlbumHasNoCatalogMatch() {
        val resource = obj(
            """
            {
              "id": "l.localOnly",
              "type": "library-albums",
              "attributes": { "name": "Demo Tape", "artistName": "Local Band" }
            }
            """.trimIndent(),
        )

        val album = AppleMusicCatalogMapper.album(resource)

        assertEquals(MediaId(MediaId.PROVIDER_APPLE_MUSIC, "library:l.localOnly"), album.id)
        assertTrue(album.recordLabels.isEmpty())
        assertTrue(album.artistCredits.isEmpty())
        assertNull(album.releaseDate)
    }

    @Test
    fun should_returnEmptyArtistCredits_when_singleArtistOrMissingNames() {
        val singleArtist = obj(
            """
            {
              "id": "1",
              "type": "albums",
              "relationships": {
                "artists": { "data": [{ "id": "10", "type": "artists", "attributes": { "name": "Solo" } }] }
              }
            }
            """.trimIndent(),
        )
        val missingSecondName = obj(
            """
            {
              "id": "2",
              "type": "albums",
              "relationships": {
                "artists": {
                  "data": [
                    { "id": "10", "type": "artists", "attributes": { "name": "Named" } },
                    { "id": "11", "type": "artists", "attributes": { "name": "   " } }
                  ]
                }
              }
            }
            """.trimIndent(),
        )

        assertTrue(AppleMusicCatalogMapper.artistCredits(singleArtist).isEmpty())
        assertTrue(AppleMusicCatalogMapper.artistCredits(missingSecondName).isEmpty())
    }

    @Test
    fun should_inheritCatalogPortraitAndHint_when_libraryArtistHasCatalogRelationship() {
        val resource = obj(
            """
            {
              "id": "r.artist1",
              "type": "library-artists",
              "attributes": { "name": "Hikaru Utada" },
              "relationships": {
                "catalog": {
                  "data": [
                    {
                      "id": "18844634",
                      "type": "artists",
                      "attributes": {
                        "name": "Hikaru Utada",
                        "genreNames": ["J-Pop", "Pop"],
                        "artwork": { "url": "https://img.example/{w}x{h}.jpg" }
                      }
                    }
                  ]
                }
              }
            }
            """.trimIndent(),
        )

        val artist = AppleMusicCatalogMapper.artist(resource)
        val hint = AppleMusicCatalogMapper.artistHint(resource)

        assertEquals(MediaId(MediaId.PROVIDER_APPLE_MUSIC, "library:r.artist1"), artist.id)
        assertEquals("Hikaru Utada", artist.name)
        assertEquals(CoverRef.Url("https://img.example/600x600.jpg"), artist.coverArt)
        assertEquals("18844634", hint.catalogId)
        assertEquals("J-Pop, Pop", hint.genre)
    }

    @Test
    fun should_deduplicateAndFilterPersonalMixesInOrder_when_mappingRecommendations() {
        val group1 = obj(
            """
            {
              "id": "rec-1",
              "type": "personal-recommendation",
              "relationships": {
                "contents": {
                  "data": [
                    { "id": "pl.u-other", "type": "playlists", "attributes": { "name": "Curated" } },
                    { "id": "1440", "type": "albums", "attributes": { "name": "Album" } },
                    {
                      "id": "pl.pm-fav",
                      "type": "playlists",
                      "attributes": {
                        "name": "Favorites Mix",
                        "description": { "short": "Updated Tuesdays" },
                        "artwork": { "url": "https://img/{w}x{h}.jpg" }
                      }
                    },
                    { "id": "pl.pm-bare", "type": "playlists" }
                  ]
                }
              }
            }
            """.trimIndent(),
        )
        val group2 = obj(
            """
            {
              "id": "rec-2",
              "type": "personal-recommendation",
              "relationships": {
                "contents": {
                  "data": [
                    { "id": "pl.pm-fav", "type": "playlists", "attributes": { "name": "Duplicate" } },
                    {
                      "id": "pl.pm-chill",
                      "type": "playlists",
                      "attributes": { "name": "Chill Mix", "curatorName": "Apple Music" }
                    }
                  ]
                }
              }
            }
            """.trimIndent(),
        )

        val mixes = AppleMusicCatalogMapper.madeForYouMixes(listOf(group1, group2))

        assertEquals(listOf("pl.pm-fav", "pl.pm-bare", "pl.pm-chill"), mixes.map { it.rawId })
        assertEquals("Favorites Mix", mixes[0].title)
        assertEquals("Updated Tuesdays", mixes[0].subtitle)
        assertEquals("https://img/600x600.jpg", mixes[0].imageUrl)
        assertEquals(MadeForYouKind.AppleMix, mixes[0].kind)
        assertEquals("", mixes[1].title)
        assertEquals("Apple Music", mixes[2].subtitle)
    }

    @Test
    fun should_classifyUnreadableEntriesByPositionAndType_when_playlistHasVideosAndUnknowns() {
        val entries = listOf(
            obj("""{"id":"1","type":"songs","attributes":{"name":"Song"}}"""),
            obj("""{"id":"2","type":"music-videos","attributes":{"name":"Clip","artistName":"Act"}}"""),
            obj("""{"id":"3","type":"library-songs","attributes":{"name":"Lib Song"}}"""),
            obj("""{"id":"4","type":"library-music-videos","attributes":{"name":"Lib Clip"}}"""),
            obj("""{"id":"5","type":"stations","attributes":{"name":"Radio"}}"""),
        )

        val unreadable = entries.unreadableEntries()

        assertEquals(
            listOf(
                PlaylistUnreadableItem(1, "Clip", "Act", PlaylistUnreadableItem.Reason.Video),
                PlaylistUnreadableItem(3, "Lib Clip", null, PlaylistUnreadableItem.Reason.Video),
                PlaylistUnreadableItem(4, "Radio", null, PlaylistUnreadableItem.Reason.Unavailable),
            ),
            unreadable,
        )
    }

    @Test
    fun should_returnEmbeddedTracksOnlyWhenSinglePageAndComplete_when_checkingAlbumResponse() {
        val complete = obj(
            """
            {
              "id": "1",
              "type": "albums",
              "relationships": {
                "tracks": {
                  "data": [
                    {
                      "id": "10",
                      "type": "songs",
                      "attributes": { "name": "Track 1" },
                      "relationships": {
                        "albums": { "data": [{ "id": "1", "type": "albums" }] },
                        "artists": { "data": [{ "id": "2", "type": "artists" }] }
                      }
                    }
                  ]
                }
              }
            }
            """.trimIndent(),
        )
        val paginated = obj(
            """
            {
              "id": "1",
              "type": "albums",
              "relationships": {
                "tracks": {
                  "next": "/v1/catalog/us/albums/1/tracks?offset=1",
                  "data": [
                    {
                      "id": "10",
                      "type": "songs",
                      "attributes": { "name": "Track 1" },
                      "relationships": {
                        "albums": { "data": [] },
                        "artists": { "data": [] }
                      }
                    }
                  ]
                }
              }
            }
            """.trimIndent(),
        )
        val missingArtists = obj(
            """
            {
              "id": "1",
              "type": "albums",
              "relationships": {
                "tracks": {
                  "data": [
                    {
                      "id": "10",
                      "type": "songs",
                      "attributes": { "name": "Track 1" },
                      "relationships": { "albums": { "data": [] } }
                    }
                  ]
                }
              }
            }
            """.trimIndent(),
        )

        assertNotNull(complete.embeddedTracks())
        assertEquals(1, complete.embeddedTracks()?.size)
        assertNull(paginated.embeddedTracks())
        assertNull(missingArtists.embeddedTracks())
    }

    @Test
    fun should_computeTrackCountAndDurationSum_when_attachingTracksToAlbum() {
        val base = Album(
            id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, "1"),
            name = "Record",
            artist = "Artist",
            artistId = null,
            coverArt = null,
            songCount = null,
            durationSec = null,
            year = null,
            genre = null,
        )
        fun track(id: String, title: String, durationSec: Int?) = Track(
            id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, id),
            title = title,
            artist = null,
            artistId = null,
            album = null,
            albumId = null,
            coverArt = null,
            durationSec = durationSec,
            trackNumber = null,
            year = null,
            genre = null,
            userRating = null,
        )
        val tracks = listOf(
            track("t1", "One", 180),
            track("t2", "Two", null),
            track("t3", "Three", 240),
        )

        val hydrated = base.withTracks(tracks)

        assertEquals(3, hydrated.songCount)
        assertEquals(420, hydrated.durationSec)
        assertEquals(tracks, hydrated.tracks)
    }
}
