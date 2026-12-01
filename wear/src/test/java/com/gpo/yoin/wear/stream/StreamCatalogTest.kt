package com.gpo.yoin.wear.stream

import android.net.Uri
import com.gpo.yoin.shared.wear.WearContinue
import com.gpo.yoin.shared.wear.WearEntity
import com.gpo.yoin.shared.wear.WearLoginRules
import com.gpo.yoin.shared.wear.WearSubsonicLogin
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class StreamCatalogTest {

    private class PlainSealer : Sealer {
        override fun seal(plain: ByteArray) = plain

        override fun open(sealed: ByteArray) = sealed
    }

    private val server = MockWebServer()
    private lateinit var logins: WatchLogins
    private lateinit var catalog: StreamCatalog

    @Before
    fun setUp() {
        server.start()
        val dir = Files.createTempDirectory("catalog").toFile()
        logins = WatchLogins(File(dir, "l"), PlainSealer())
        val url = server.url("/navidrome").toString()
        logins.put(
            WearSubsonicLogin(
                "p1",
                url,
                "gpo",
                WearLoginRules.token("sesame", "c19b2d"),
                "c19b2d",
                WearLoginRules.stamp(url, "gpo"),
            ),
        )
        catalog = StreamCatalog(logins)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun enqueue(json: String) {
        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json").setBody(json))
    }

    @Test
    fun should_loadTheAlbumsSongs_when_signedInWithTheGrant() = runBlocking {
        enqueue(
            """{"subsonic-response":{"status":"ok","version":"1.16.1","album":{"id":"al-1","name":"Glass Orchard",
                "coverArt":"al-1","song":[
                {"id":"tr-1","title":"Satellites","artist":"The Meridians","album":"Glass Orchard","albumId":"al-1",
                 "coverArt":"al-1","duration":214,"starred":"2026-01-01T00:00:00Z"},
                {"id":"tr-2","title":"Orchard","artist":"The Meridians","album":"Glass Orchard","albumId":"al-1","duration":180}
                ]}}}""",
        )
        val tracks = catalog.queue("p1", WearEntity.ALBUM, "al-1")
        assertEquals(listOf("subsonic:tr-1", "subsonic:tr-2"), tracks.map { it.trackId })
        assertEquals(214_000L, tracks[0].durationMs)
        assertTrue(tracks[0].starred)
        val request = server.takeRequest()
        val requested = request.requestUrl.toString()
        // Token auth with the phone's grant: u / t / s, never p (the password).
        assertTrue(requested.contains("/navidrome/rest/getAlbum.view"))
        assertTrue(requested.contains("t=26719a1196d2a940705a59634eb18eab"))
        assertTrue(requested.contains("s=c19b2d"))
        assertFalse(requested.contains("p="))
    }

    @Test
    fun should_sayTheSignInIsGone_when_theServerRefusesTheToken() = runBlocking {
        enqueue("""{"subsonic-response":{"status":"failed","version":"1.16.1","error":{"code":40,"message":"Wrong username or password"}}}""")
        try {
            catalog.queue("p1", WearEntity.PLAYLIST, "pl-1")
            fail("expected a sign-in failure")
        } catch (error: StreamException) {
            assertEquals(StreamFailure.SIGNED_OUT, error.failure)
        }
    }

    @Test
    fun should_refuse_when_theWatchHoldsNoGrant() = runBlocking {
        try {
            catalog.queue("p9", WearEntity.ALBUM, "al-1")
            fail("expected no grant")
        } catch (error: StreamException) {
            assertEquals(StreamFailure.SIGNED_OUT, error.failure)
        }
    }

    @Test
    fun should_signOnlyInsideTheDataSource_when_resolvingStreamUris() {
        val track = WatchTrack("p1", "tr-1", "Satellites", "The Meridians", "Glass Orchard", "al-1", "al-1", 214_000L, false)
        val item = WatchMedia.item(track, WearContinue(WearEntity.ALBUM, "subsonic:al-1", "Glass Orchard"))
        val itemUri = item.localConfiguration!!.uri
        assertEquals("yoin-stream://p1/tr-1", itemUri.toString())
        assertFalse(item.mediaMetadata.artworkUri.toString().contains("t="))
        val resolved = StreamResolver(logins, catalog).resolve(itemUri).toString()
        assertTrue(resolved.contains("/rest/stream.view?id=tr-1"))
        assertTrue(resolved.contains("maxBitRate=128"))
        assertTrue(resolved.contains("t=26719a1196d2a940705a59634eb18eab"))
        // Revoked: nothing to sign with.
        logins.forget("p1")
        try {
            StreamResolver(logins, catalog).resolve(Uri.parse("yoin-stream://p1/tr-1"))
            fail("expected no grant")
        } catch (error: StreamException) {
            assertEquals(StreamFailure.SIGNED_OUT, error.failure)
        }
    }

    @Test
    fun should_roundTripTheSong_when_carriedAsAMediaItem() {
        val track = WatchTrack("p1", "tr-1", "Satellites", "The Meridians", "Glass Orchard", "al-1", "co-1", 214_000L, true)
        val context = WearContinue(WearEntity.PLAYLIST, "subsonic:pl-1", "雨天通勤", "gpo")
        val item = WatchMedia.item(track, context, continued = true)
        assertEquals(track, WatchMedia.track(item))
        assertEquals(context, WatchMedia.context(item))
        assertTrue(WatchMedia.continued(item))
        val stripped = item.buildUpon().setUri(null as Uri?).build()
        assertNull(stripped.localConfiguration)
        assertEquals(itemUriOf(track), WatchMedia.withStreamUri(stripped).localConfiguration!!.uri.toString())
    }

    private fun itemUriOf(track: WatchTrack) = "yoin-stream://${track.profileId}/${track.rawId}"
}
