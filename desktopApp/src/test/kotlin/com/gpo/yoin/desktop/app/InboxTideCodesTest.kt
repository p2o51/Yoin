package com.gpo.yoin.desktop.app

import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.FakeSubsonicServer
import com.gpo.yoin.desktop.data.FakeTideCatalog
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.InboxEntries
import com.gpo.yoin.desktop.data.InboxEntryRecord
import com.gpo.yoin.desktop.data.InboxHttpReply
import com.gpo.yoin.desktop.data.InboxImageRecord
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.NoAppleMusicTokens
import com.gpo.yoin.desktop.data.SubsonicSecret
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.share.ShareCardExport
import com.gpo.yoin.desktop.shell.LyricsShareImage
import com.gpo.yoin.shared.inbox.image.OcrLine
import com.gpo.yoin.shared.share.ShareFormat
import com.gpo.yoin.shared.share.ShareTone
import com.gpo.yoin.shared.tidecode.TideCodeContent
import com.gpo.yoin.shared.tidecode.TideCodeKind
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * A share card in the Inbox (YOI-246): dropped, picked or pasted alone it is its song's or album's link; offline or
 * unknown it stays a picture; one that is a picture already names its song by the code, with and without a reader of words.
 */
class InboxTideCodesTest {
    private lateinit var home: FakeSubsonicServer
    private lateinit var work: Path
    private var savedLocale: Locale = Locale.getDefault()
    private val catalog = FakeTideCatalog(
        songs = mapOf(4242L to FakeTideCatalog.Song("Night Ferry", "Kiri Ono", "Harbor Lights")),
        albums = mapOf(55L to FakeTideCatalog.Song("Harbor Lights", "Kiri Ono")),
    )
    private val lookups = mutableListOf<String>()
    private val wordsRead = AtomicInteger()

    @BeforeTest
    fun setUp() {
        Locale.setDefault(Locale.US)
        work = Files.createTempDirectory("inbox-tide")
        home = FakeSubsonicServer().apply {
            albumCount = 1
            songsPerAlbum = 2
            artistName = "Kiri Ono"
            looks["al-0000"] = FakeSubsonicServer.AlbumLook("Harbor Lights", "Kiri Ono", listOf("Slow Tide", "Night Ferry"))
        }
    }

    @AfterTest
    fun tearDown() {
        home.close()
        Locale.setDefault(savedLocale)
        work.toFile().deleteRecursively()
    }

    /** [words]: a Mac, whose reader finds a line in every picture; else Windows, without one. */
    private fun app(clipboard: ClipboardThing? = null, words: Boolean = false): YoinApp {
        val store = LocalStore(null)
        val secrets = InMemorySecretStore().apply { put("nav", SubsonicSecret("token", "salt").encode()) }
        store.update { it.copy(accounts = listOf(Account("nav", AccountKind.SUBSONIC, "Navidrome", home.url, "demo")), activeAccountId = "nav") }
        return YoinApp(
            store, secrets, NoAppleMusicTokens, FakeDesktopPlayer(),
            readClipboard = { null }, readClipboardThing = { clipboard },
            inboxHttp = { url ->
                lookups += url
                InboxHttpReply(200, """{"results":[{"trackName":"Night Ferry","collectionName":"Harbor Lights","artistName":"Kiri Ono"}]}""")
            },
            tideCatalog = catalog, inboxAudioDir = work.resolve("audio"), inboxImageDir = work.resolve("images"), pictureConverter = null,
            pictureText = if (words) {
                PictureTextReader {
                    wordsRead.incrementAndGet()
                    listOf(OcrLine("Slow Tide - Kiri Ono", 30, 30, 600, 70))
                }
            } else {
                null
            },
        )
    }

    private fun card(kind: TideCodeKind?, number: Long = 4242): ByteArray {
        val song = TrackItem(DesktopTrack("s1", DesktopSource.SUBSONIC, "Night Ferry", "Kiri Ono", "Harbor Lights", null, 200_000L))
        val content = LyricsCardContent(listOf("Lanterns on the water"), listOf(null), emptySet(), "Night Ferry", "Kiri Ono", null, song)
        return ShareCardExport.renderNow(ShareFormat.Card, 0xFF4A5C92.toInt(), false, kind?.let { TideCodeContent(it, number).id }) {
            LyricsShareImage(content, null, ShareFormat.Card, ShareTone.Soft)
        }.bytes
    }

    private fun file(name: String, bytes: ByteArray): Path = work.resolve(name).also { Files.write(it, bytes) }

    private class Drag(private val files: List<File>) : Transferable {
        override fun getTransferDataFlavors() = arrayOf(DataFlavor.javaFileListFlavor)
        override fun isDataFlavorSupported(flavor: DataFlavor) = flavor == DataFlavor.javaFileListFlavor
        override fun getTransferData(flavor: DataFlavor): Any = files
    }

    private val YoinApp.inbox: List<InboxEntryRecord> get() = store.data.value.inbox

    private fun YoinApp.picture(): InboxImageRecord = inbox.single().image!!

    private fun until(what: String, ok: () -> Boolean) {
        repeat(500) {
            if (ok()) return
            Thread.sleep(20)
        }
        assertTrue(ok(), what)
    }

    private fun keptFiles(): Int = work.resolve("images").toFile().list().orEmpty().size

    @Test
    fun aCardDroppedOrPasted_isItsSongsLink() {
        val png = card(TideCodeKind.Song)
        val dropped = app().also { runBlocking { it.inboxDrop(Drag(listOf(file("card.png", png).toFile()))) } }
        val pasted = app(ClipboardThing.Picture(png)).also { runBlocking { it.inboxPasteClipboard() } }
        val picked = app().also { runBlocking { it.inboxAddFiles(listOf(file("card.png", png))) } }
        for (app in listOf(dropped, pasted, picked)) {
            val entry = app.inbox.single()
            assertEquals("https://music.apple.com/us/song/4242", entry.linkUrl)
            assertEquals(InboxEntries.KIND_SONG, entry.kind)
            assertEquals(InboxEntries.ORIGIN_LINK, entry.origin)
            assertEquals("Apple Music", entry.originService)
            assertEquals("Night Ferry" to "Kiri Ono", entry.title to entry.artist)
            assertNull(entry.image)
        }
        assertEquals(listOf("https://itunes.apple.com/lookup?id=4242&country=us"), lookups.distinct())
        assertEquals(0, keptFiles(), "no copy of the picture is left behind")
    }

    @Test
    fun anAlbumsCard_isItsAlbumsLink() {
        val app = app().also { runBlocking { it.inboxAddImageBytes(card(TideCodeKind.Album, 55), null, InboxEntries.ORIGIN_PASTED) } }
        assertEquals("https://music.apple.com/us/album/55", app.inbox.single().linkUrl)
        assertEquals(InboxEntries.KIND_ALBUM, app.inbox.single().kind)
    }

    @Test
    fun aPictureStaysAPicture_withoutACode_orWithOneNoStoreHas() {
        for (png in listOf(card(null), card(TideCodeKind.Song, 99))) {
            val app = app().also { runBlocking { it.inboxAddImageBytes(png, null, InboxEntries.ORIGIN_PASTED) } }
            until("looked through") { app.picture().codeChecked }
            assertNull(app.picture().codeSong)
            assertTrue(app.inboxImages.exists(app.picture().fileUrl))
        }
        assertTrue(lookups.isEmpty())
    }

    @Test
    fun offline_aCardIsKeptAsAPicture_itsWordsRead_andItsCodeAskedAboutAgain() {
        catalog.offline = true
        val app = app(words = true).also { runBlocking { it.inboxAddImageBytes(card(TideCodeKind.Song), null, InboxEntries.ORIGIN_PASTED) } }
        until("the words' song") { app.picture().stuck.map { it.title } == listOf("Slow Tide") }
        assertFalse(app.picture().codeChecked)
        catalog.offline = false
        app.inboxReadPictures()
        until("the code's song") { app.picture().stuck.map { it.title } == listOf("Night Ferry") }
        assertTrue(app.picture().lines.isEmpty())
        assertEquals(1, wordsRead.get())
    }

    /** Several at once stay pictures; so does one kept before codes were read. Each has its code's song on it, on Windows too. */
    @Test
    fun aCardThatIsAPictureAlready_namesItsSongByTheCode_notByItsWords() {
        for (words in listOf(false, true)) {
            wordsRead.set(0)
            val app = app(words = words)
            runBlocking { app.inboxDrop(Drag(listOf(file("a.png", card(TideCodeKind.Song)).toFile(), file("b.png", card(null)).toFile()))) }
            assertEquals(2, app.inbox.count { it.isImage })
            fun coded() = app.inbox.single { it.title == "a" }.image!!
            until("the code's song on the picture") { coded().stuck.isNotEmpty() }
            val song = coded().stuck.single()
            assertEquals("Night Ferry" to "nav", song.title to song.accountId)
            until("the other one looked through") { app.inbox.single { it.title == "b" }.image!!.codeChecked }
            until("only its words read") { wordsRead.get() == if (words) 1 else 0 }
            // Looked for again, by the same name.
            app.inboxLookAgain(app.inbox.single { it.title == "a" }.id)
            until("looked for again") { coded().songsChecked }
            assertEquals(listOf("Night Ferry"), coded().stuck.map { it.title })
        }
    }

    @Test
    fun aClearedPicture_isLeftAlone_untilAsked() {
        val app = app(words = true)
        runBlocking { app.inboxAddFiles(listOf(file("a.png", card(TideCodeKind.Song)), file("b.txt", byteArrayOf(1)))) }
        until("the code's song") { app.picture().stuck.isNotEmpty() }
        val id = app.inbox.single().id
        app.inboxClearPicture(id)
        assertNull(app.picture().codeSong)
        app.inboxReadPictures()
        app.inboxRereadPicture(id)
        until("read again") { app.picture().stuck.map { it.title } == listOf("Night Ferry") }
        assertEquals(0, wordsRead.get())
    }
}
