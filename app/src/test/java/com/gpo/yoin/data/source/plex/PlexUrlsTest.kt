package com.gpo.yoin.data.source.plex

import com.gpo.yoin.data.profile.ProfileCredentials
import com.gpo.yoin.data.profile.covers
import com.gpo.yoin.shared.data.plex.PlexItemId
import com.gpo.yoin.testutil.FakePlexServer
import com.gpo.yoin.testutil.FakePlexServer.Companion.SERVER_ID
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlexUrlsTest {
    private val thumb = "/library/metadata/265/thumb/1"

    @Test
    fun should_giveBackThePicture_when_itsAddressIsRead() {
        val sized = PlexUrls.cover("p1", SERVER_ID, thumb, 300)!!
        val original = PlexUrls.cover("p1", SERVER_ID, thumb, null)!!

        assertEquals(PlexUrls.Owner(SERVER_ID, "p1"), PlexUrls.ownerOf(sized.toHttpUrl()))
        assertEquals(PlexUrls.Picture(thumb, 300), PlexUrls.pictureOf(sized.toHttpUrl()))
        assertEquals(PlexUrls.Picture(thumb, null), PlexUrls.pictureOf(original.toHttpUrl()))
    }

    @Test
    fun should_keepAPictureOnAnotherHostAsItIs_when_theOriginalIsAsked() {
        val elsewhere = "https://metadata.example/artist.jpg"

        assertEquals(elsewhere, PlexUrls.cover("p1", SERVER_ID, elsewhere, null))
        assertEquals(PlexUrls.Picture(elsewhere, 300), PlexUrls.pictureOf(PlexUrls.cover("p1", SERVER_ID, elsewhere, 300)!!.toHttpUrl()))
        assertNull(PlexUrls.cover("p1", SERVER_ID, "al-265", 300))
    }

    @Test
    fun should_giveBackTheSong_when_itsAddressIsRead() {
        val url = PlexUrls.song("p1", PlexItemId(SERVER_ID, "301", null), 912, 40_000, 240_000)

        val song = PlexUrls.songOf(url)!!
        assertEquals(PlexUrls.Song(PlexUrls.Owner(SERVER_ID, "p1"), "301", 912, 40_000, 240_000), song)
        assertEquals(FakePlexServer.rawId("301"), song.rawId)
        assertTrue(PlexUrls.isPlex(url))
        assertFalse(PlexUrls.isPlex("https://music.example/rest/stream.view?id=301"))
        assertNull(PlexUrls.songOf(PlexUrls.cover("p1", SERVER_ID, thumb, 300)!!))
    }

    @Test
    fun should_keepAnotherFileApart_when_itReplacesOneUnderTheSameId() {
        val before = PlexUrls.Song(PlexUrls.Owner(SERVER_ID, "p1"), "301", 912, 40_000, 240_000)
        assertNotEquals(before.fileCacheKey, before.copy(sizeBytes = 41_000).fileCacheKey)
        // The rate or the account it was asked by changes nothing about the file.
        assertEquals(before.fileCacheKey, before.copy(sourceKbps = 320, owner = PlexUrls.Owner(SERVER_ID, "p2")).fileCacheKey)
    }

    @Test
    fun should_nameCoversOfEachService_when_theAccountIsNotInUse() {
        FakePlexServer().use { server ->
            val covers = server.credentials().covers("p1")!!
            assertEquals(PlexUrls.cover("p1", SERVER_ID, thumb, 300), covers.urlOf(thumb, 300))
        }
        val subsonic = ProfileCredentials.Subsonic("https://music.example", "mira", "pw").covers("p2")!!
        assertTrue(subsonic.urlOf("al-1", 300)!!.startsWith("https://music.example/rest/getCoverArt"))
        assertNull(null.covers("p3"))
    }
}
