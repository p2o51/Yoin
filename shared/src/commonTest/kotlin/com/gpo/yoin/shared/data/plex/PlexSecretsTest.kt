package com.gpo.yoin.shared.data.plex

import com.gpo.yoin.shared.data.model.MediaRef
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Redaction, cache keys, which addresses may carry a token, ids and ratings. */
class PlexSecretsTest {

    // ------------------------------------------------------------- redaction

    @Test
    fun should_blankTheToken_when_itIsAParameterAHeaderOrAField() {
        assertEquals(
            "https://h/library/parts/7/1/file.flac?X-Plex-Token=REDACTED&download=1",
            PlexSecrets.redact("https://h/library/parts/7/1/file.flac?X-Plex-Token=abc-123&download=1"),
        )
        assertEquals("x-plex-token: REDACTED", PlexSecrets.redact("x-plex-token: abc-123"))
        assertEquals("[X-Plex-Token=REDACTED, A=b]", PlexSecrets.redact("[X-Plex-Token=abc.d_e, A=b]"))
        assertEquals(
            """{"id":1,"authToken":"REDACTED","accessToken":"REDACTED"}""",
            PlexSecrets.redact("""{"id":1,"authToken":"abc","accessToken":"def"}"""),
        )
        assertEquals("nothing here", PlexSecrets.redact("nothing here"))
    }

    @Test
    fun should_blankTheToken_when_itIsEncodedInsideAnotherAddress() {
        assertEquals(
            "https://h/photo/:/transcode?url=%2Fthumb%3FX-Plex-Token%3DREDACTED%26a%3D1&width=9",
            PlexSecrets.redact("https://h/photo/:/transcode?url=%2Fthumb%3FX-Plex-Token%3Dabc%252B1%26a%3D1&width=9"),
        )
    }

    @Test
    fun should_hideSecrets_when_modelsArePrinted() {
        val server = PlexFixtures.server(PlexConnection(PlexFixtures.HOME, PlexConnectionKind.LOCAL))
        val address = PlexMediaAddress("https://h/a?X-Plex-Token=tok-1", mapOf("X-Plex-Token" to "tok-1"))
        val stream = PlexStream(address, false, null, "s", 0)
        val printed = listOf(
            server.toString(),
            address.toString(),
            stream.toString(),
            PlexPin(1, "pin-code-1", 60).toString(),
            PlexException(PlexErrorKind.NETWORK, "failed: https://h/?X-Plex-Token=tok-1").toString(),
        ).joinToString("\n")
        listOf(PlexFixtures.SERVER_TOKEN, "tok-1", "pin-code-1").forEach { assertFalse(it in printed, printed) }
    }

    @Test
    fun should_shareOneCacheKey_when_onlyTheAddressTokenOrSessionDiffers() {
        val home = "https://10-0-0-2.x.plex.direct:32400/photo/:/transcode?url=%2Fthumb%2F1&width=300&X-Plex-Token=a"
        val away = "https://203-0-113-9.x.plex.direct:9/photo/:/transcode?url=%2Fthumb%2F1&width=300&X-Plex-Token=b"
        val key = "plex://srv/photo/:/transcode?url=%2Fthumb%2F1&width=300"
        assertEquals(key, PlexSecrets.cacheKey(home, "srv"))
        assertEquals(key, PlexSecrets.cacheKey(away, "srv"))
        assertEquals(
            "plex://srv/music/:/transcode/universal/start.mp3?musicBitrate=192",
            PlexSecrets.cacheKey(
                "https://h/music/:/transcode/universal/start.mp3?musicBitrate=192&transcodeSessionId=q&location=wan" +
                    "&X-Plex-Session-Identifier=q",
                "srv",
            ),
        )
        assertEquals("plex://srv/library/parts/7/1/f.flac", PlexSecrets.cacheKey("https://h/library/parts/7/1/f.flac", "srv"))
        assertNull(PlexSecrets.cacheKey("not an address", "srv"))
    }

    // -------------------------------------------------------- address rules

    @Test
    fun should_allowTheToken_when_httpsOrAPrivateAddress() {
        listOf(
            "https://music.example.com",
            "HTTPS://203.0.113.9:32400/library",
            "http://192.168.1.20:32400",
            "http://10.0.0.2:32400/identity",
            "http://172.16.0.1",
            "http://172.31.255.1:1",
            "http://169.254.3.4:32400",
            "http://127.0.0.1:32400",
            "http://localhost:32400",
            "http://[::1]:32400",
            "http://[fd12:3456::1]:32400",
            "http://[fe80::1]:32400/a?b=c",
        ).forEach { assertTrue(PlexAddressRules.mayCarryToken(it), it) }
    }

    @Test
    fun should_refuseTheToken_when_plainHttpCouldLeaveTheLan() {
        listOf(
            "http://203.0.113.9:32400",
            "http://music.example.com",
            "http://attic.local:32400",
            "http://172.15.0.1",
            "http://172.32.0.1",
            "http://192.169.1.1",
            "http://100.64.0.1:32400",
            "http://0.0.0.0",
            "http://192.168.1.20.example.com",
            "http://192.168.1.20@example.com",
            "http://192.168.1.20:80@example.com",
            "http://192.168.1.20\\@example.com",
            "http://example.com/192.168.1.20",
            "http://192.168.1",
            "http://192.168.1.256",
            "http://010.0.0.1",
            "http://3232235796",
            "http://[2001:db8::1]:32400",
            "http://[fd::1]",
            "http://[::ffff:192.168.1.20]",
            "http:/192.168.1.20",
            "ftp://192.168.1.20",
            " http://192.168.1.20",
            "",
        ).forEach { assertFalse(PlexAddressRules.mayCarryToken(it), it) }
    }

    // ------------------------------------------------------------------- ids

    @Test
    fun should_keepServerAndKey_when_anIdIsStoredAndReadBack() {
        val id = PlexItemId("ab-12", "k_9", "plex://track/x")
        assertEquals("ab-12_k_9", id.rawId)
        assertEquals(MediaRef("plex", "ab-12_k_9"), id.ref)
        assertEquals(PlexItemId("ab-12", "k_9", null), PlexItemId.parse(id.rawId))
        assertTrue(id.hasLastingGuid)
        assertFalse(id.copy(guid = "local://301").hasLastingGuid)
        assertFalse(id.copy(guid = null).hasLastingGuid)
        listOf("", "301", "_301", "ab-12_").forEach { assertNull(PlexItemId.parse(it), it) }
    }

    // --------------------------------------------------------------- ratings

    @Test
    fun should_useYoinsScale_when_ratingsCrossOver() {
        assertEquals(9, PlexRating.fromScore(8.7f))
        assertEquals(10, PlexRating.fromScore(12f))
        assertEquals(0, PlexRating.fromScore(0f), "0 is a score")
        assertEquals(PlexRating.CLEAR, PlexRating.fromScore(null))
        assertEquals(7f, PlexRating.toScore(7.0))
        assertNull(PlexRating.toScore(null))
        assertNull(PlexRating.toScore(-1.0))
    }

    @Test
    fun should_dropWhatOkHttpRefuses_when_theDeviceNameIsntAscii() {
        val headers = PlexFixtures.identity.headers
        assertEquals("Tablet", headers["X-Plex-Device-Name"])
        assertEquals("client-1", headers["X-Plex-Client-Identifier"])
        assertEquals("Yoin", headers["X-Plex-Product"])
        assertNull(PlexIdentity("c", "1", "iOS", null, null, "平板").headers["X-Plex-Device-Name"])
    }
}
