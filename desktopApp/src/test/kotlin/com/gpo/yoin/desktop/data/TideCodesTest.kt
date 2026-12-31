package com.gpo.yoin.desktop.data

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.LyricsCardContent
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.share.AlbumShareContent
import com.gpo.yoin.desktop.share.ShareCardExport
import com.gpo.yoin.desktop.share.ShareImage
import com.gpo.yoin.desktop.share.ShareImageKind
import com.gpo.yoin.desktop.share.ShareTideCode
import com.gpo.yoin.desktop.share.SongShareContent
import com.gpo.yoin.desktop.shell.LyricsShareImage
import com.gpo.yoin.shared.share.ShareAbout
import com.gpo.yoin.shared.share.ShareCredit
import com.gpo.yoin.shared.share.ShareFormat
import com.gpo.yoin.shared.share.ShareNote
import com.gpo.yoin.shared.share.ShareRole
import com.gpo.yoin.shared.tidecode.TideCode
import com.gpo.yoin.shared.tidecode.TideCodeContent
import com.gpo.yoin.shared.tidecode.TideCodeKind
import java.io.File
import java.io.IOException
import java.util.Base64
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.measureTimedValue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Tide codes (YOI-246): the public catalogue's HTTP, which songs have a code, and every share image read back. */
class TideCodesTest {
    private val now = 1_700_000_000L

    private val savedLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() = Locale.setDefault(Locale.US)

    @AfterTest
    fun tearDown() = Locale.setDefault(savedLocale)

    private fun jwt(name: String, exp: Long = now + 3_600) = "h.${Base64.getUrlEncoder().withoutPadding().encodeToString("""{"exp":$exp,"n":"$name"}""".toByteArray())}.s"

    private fun tokenReply(jwt: String) = InboxHttpReply(200, """{"developerToken":"$jwt"}""")

    /** The token service hands out [tokens] in turn; Apple answers [apple] to a token. */
    private inner class Http(vararg tokens: String, val firstAddress: Int = 200, val apple: (String) -> InboxHttpReply) : CatalogHttp {
        private val left = ArrayDeque(tokens.toList())
        val urls = mutableListOf<String>()

        override suspend fun get(url: String, bearer: String?): InboxHttpReply {
            urls += url
            if (url !in PublicAppleMusicCatalog.TOKEN_ADDRESSES) return apple(bearer!!)
            assertNull(bearer)
            if (url == PublicAppleMusicCatalog.TOKEN_ADDRESSES[0]) {
                if (firstAddress == 0) throw IOException("blocked")
                if (firstAddress != 200) return InboxHttpReply(firstAddress, "")
            }
            return tokenReply(left.removeFirst())
        }
    }

    private fun catalog(http: CatalogHttp) = PublicAppleMusicCatalog(http) { now * 1000 }

    @Test
    fun askThePublicCatalogue_withOneToken() = runBlocking {
        val http = Http(jwt("a")) { InboxHttpReply(200, """{"data":[]}""") }
        val catalog = catalog(http)
        catalog.read(listOf("jp", "search"), mapOf("term" to "晴天 A&B", "limit" to "25"))
        catalog.read(listOf("jp", "songs"), mapOf("filter[isrc]" to "JPAB02100001"))
        assertEquals(
            listOf(
                "https://token.gojyuplus.com/token",
                "https://api.music.apple.com/v1/catalog/jp/search?term=%E6%99%B4%E5%A4%A9%20A%26B&limit=25",
                "https://api.music.apple.com/v1/catalog/jp/songs?filter%5Bisrc%5D=JPAB02100001",
            ),
            http.urls,
        )
    }

    @Test
    fun askTheSecondAddress_whenTheFirstIsBlockedOrDown() = runBlocking {
        for (first in listOf(0, 503)) {
            val http = Http(jwt("a"), firstAddress = first) { InboxHttpReply(200, "{}") }
            catalog(http).read(listOf("us", "songs", "1"), emptyMap())
            assertEquals(PublicAppleMusicCatalog.TOKEN_ADDRESSES, http.urls.take(2))
        }
    }

    @Test
    fun takeANewToken_onceAppleRefusesTheOld_orItRanOut() = runBlocking {
        val old = jwt("old")
        val http = Http(old, jwt("new")) { bearer -> if (bearer == old) InboxHttpReply(401, "") else InboxHttpReply(200, "{}") }
        catalog(http).read(listOf("us", "songs", "1"), emptyMap())
        assertEquals(4, http.urls.size)
        val expired = Http(jwt("a", exp = now + 30), jwt("b", exp = now - 5)) { InboxHttpReply(200, "{}") }
        assertFailsWith<IOException> { catalog(expired).read(listOf("us", "songs", "1"), emptyMap()) }
        Unit
    }

    @Test
    fun tellNothingThere_fromNotAnswered() = runBlocking {
        for (status in listOf(400, 404)) assertNull(catalog(Http(jwt("a")) { InboxHttpReply(status, "") }).read(listOf("xx", "songs"), emptyMap()))
        for (status in listOf(401, 429, 500)) {
            assertFailsWith<IOException> { catalog(Http(jwt("a"), jwt("b")) { InboxHttpReply(status, "") }).read(listOf("us", "songs"), emptyMap()) }
        }
    }

    private fun item(source: DesktopSource, id: String, explicit: Boolean = false) =
        TrackItem(DesktopTrack(id, source, "Glass Harbour", "The Paper Lamps", "Tidewater", null, 200_000L), explicit = explicit)

    private fun songId(number: Long) = TideCodeContent(TideCodeKind.Song, number).id

    @Test
    fun appleMusicsSongsAndAlbumsHaveTheirNumber_othersAreLookedFor() = runBlocking {
        val catalog = FakeTideCatalog(mapOf(4242L to FakeTideCatalog.Song("Glass Harbour", "The Paper Lamps")))
        val codes = songTideCodes(catalog) { null }
        assertEquals(songId(1440316771), codes.known(item(DesktopSource.APPLE_MUSIC, "1440316771").shareSong()))
        assertTrue(catalog.asked.isEmpty())
        assertNull(codes.known(item(DesktopSource.APPLE_MUSIC, "i.abc").shareSong()), "an import has no number")
        for (source in listOf(DesktopSource.SUBSONIC, DesktopSource.SPOTIFY_CONNECT)) {
            assertNull(codes.known(item(source, "1440316771").shareSong()), "another service's number is not Apple's")
            assertEquals(songId(4242), codes.codeFor(item(source, "1440316771").shareSong()))
        }
        assertNull(codes.codeFor(item(DesktopSource.SUBSONIC, "8").shareSong().copy(title = "Glass Harbour (Live)")), "not sure: none")

        fun album(source: DesktopSource, id: String) = LibraryItem(id, ItemKind.ALBUM, source, "Tidewater")
        assertEquals(TideCodeContent(TideCodeKind.Album, 1440315799).id, albumTideCode(album(DesktopSource.APPLE_MUSIC, "1440315799")))
        assertNull(albumTideCode(album(DesktopSource.APPLE_MUSIC, "l.abc")))
        assertNull(albumTideCode(album(DesktopSource.SUBSONIC, "1440315799")))
    }

    private fun JsonObject.number(key: String) = getValue(key).jsonPrimitive.content.toLong()

    /** Every golden ID drawn as the desktop draws it, and read back by its picture reader (Skia's pixels). */
    @Test
    fun theGoldenIds_areReadBackOffADrawnCode() {
        val file = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "shared/src/commonTest/resources/golden/tide-code-content.json") }.first(File::isFile)
        val golden = Json.parseToJsonElement(file.readText()).jsonObject
        fun drawn(id: Long) = ShareCardExport.renderNow(ShareFormat.Card, SEED, false) {
            Box(Modifier.background(Color.White).padding(40.dp)) { ShareTideCode(id, Color(0xFF263166), 22.dp) }
        }.bytes
        val known = golden.getValue("known").jsonArray.map { it.jsonObject }
        for (vector in known) {
            val id = vector.number("id")
            val read = PictureTideCodes.read(drawn(id))
            assertEquals(id, read?.id)
            assertEquals(vector.number("number"), read?.number)
        }
        for (id in golden.getValue("unknown").jsonArray.map { it.jsonObject.number("id") }.filter { it in 0..TideCode.MAX_ID }) {
            assertNull(PictureTideCodes.read(drawn(id)), "$id says nothing")
        }
        assertTrue(known.isNotEmpty())
    }

    /**
     * Every image the desktop shares, Card and Story, light and dark, read back; the tones take turns, or all of them
     * with YOIN_TIDECODE_SET=all. The same image without a code reads as none.
     */
    @Test
    fun everyShareImage_isReadBack_andNoneIsReadOffOneWithoutACode() {
        val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots", "tide").apply { mkdirs() }
        val songs = SongShareContent(
            "Greensleeves", "Traditional", null,
            ShareAbout(listOf(ShareCredit("Composer", "Traditional"), ShareCredit("Year", "1580", fact = true)), "About", "A broadside ballad about a lady in a green gown."),
            ShareNote("n1", "The second strain, when the bass comes down.", 61_000L, 1_700_000_000_000L),
        )
        val albums = AlbumShareContent(
            "Old Tunes", "Traditional", 1998, null, aboutCredits = listOf(ShareCredit("Label", "Harbor Records")),
            aboutParagraph = "Twelve dances recorded in one afternoon.", review = "Quiet, patient and **very** warm.", score = 8.6f, writtenAt = 1_700_000_000_000L,
        )
        val lyrics = LyricsCardContent(
            listOf("Alas, my love, you do me wrong", "To cast me off discourteously"), listOf(null, null), emptySet(), "Greensleeves", "Traditional", null,
            item(DesktopSource.SUBSONIC, "1"),
        )
        val all = System.getenv("YOIN_TIDECODE_SET") == "all"
        var images = 0
        var slowest = 0L
        var spent = 0L
        for (kind in listOf(null) + ShareImageKind.entries) for (format in ShareFormat.entries) for (dark in listOf(false, true)) {
            val role = kind?.role ?: ShareRole.Lyrics
            val isAlbum = kind == ShareImageKind.AlbumAbout || kind == ShareImageKind.AlbumReview
            val tones = role.tones()
            for (tone in if (all) tones else listOf(tones[images / 2 % tones.size])) {
                val id = TideCodeContent(if (isAlbum) TideCodeKind.Album else TideCodeKind.Song, 1_440_316_771L + images * 7_919_333L).id
                val name = "${kind?.name ?: "Lyrics"}-$format-$tone-${if (dark) "dark" else "light"}"
                fun image(code: Long?) = ShareCardExport.renderNow(format, SEED, dark, code) {
                    if (kind == null) LyricsShareImage(lyrics, null, format, tone) else ShareImage(kind, format, tone, songs, albums)
                }.bytes
                val png = image(id)
                val read = measureTimedValue { PictureTideCodes.read(png) }
                assertEquals(id, read.value?.id, name)
                images++
                spent += read.duration.inWholeMilliseconds
                slowest = maxOf(slowest, read.duration.inWholeMilliseconds)
                if (!all) File(shots, "$name.png").writeBytes(png)
                if (all || images % 5 == 0) assertNull(PictureTideCodes.read(image(null)), "$name without a code")
            }
        }
        println("tide codes: $images images read, ${spent / images} ms each, $slowest ms the slowest")
    }

    private companion object {
        const val SEED = 0xFF4A5C92.toInt()
    }
}
