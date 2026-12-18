package com.gpo.yoin.desktop.share

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.Anchors
import com.gpo.yoin.desktop.app.Popover
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.AlbumRatingRecord
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.Note
import com.gpo.yoin.desktop.data.PlayRecord
import com.gpo.yoin.desktop.data.SongAboutKey
import com.gpo.yoin.desktop.data.SongAboutRecord
import com.gpo.yoin.desktop.data.TrackCollection
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.data.TrackSnapshot
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.pages.AlbumLinkPiece
import com.gpo.yoin.desktop.pages.AlbumLinkTags
import com.gpo.yoin.desktop.player.DesktopPlaybackState
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.ported.component.scrapbookColors
import com.gpo.yoin.desktop.shell.PhoneSongAbout
import com.gpo.yoin.desktop.shell.PopupLayer
import com.gpo.yoin.desktop.shell.ShareTags
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.shared.share.ShareCredit
import com.gpo.yoin.shared.share.ShareFormat
import com.gpo.yoin.shared.share.ShareNote
import com.gpo.yoin.shared.share.ShareTone
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The share popover, the images it makes and the album links, in light and dark: PNGs under `yoin.shots`/share
 * (build/ui-shots by default). The exported images themselves are written beside them, at their real size.
 */
@OptIn(ExperimentalTestApi::class)
class ShareShotsUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots", "share").apply { mkdirs() }
    private var savedLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() = Locale.setDefault(Locale.ENGLISH)

    @AfterTest
    fun tearDown() = Locale.setDefault(savedLocale)

    private object NoTokens : AppleMusicTokenSource {
        override suspend fun developerToken(): String? = null
        override suspend fun userToken(): String? = null
    }

    private val song = TrackItem(
        DesktopTrack("t-harbor", DesktopSource.SUBSONIC, "Harbor Lights", "Lin Jian", "Night Ferry", null, 247_000L),
        number = 3, albumId = "al-ferry", year = 2024, composer = "Lin Jian",
    )
    private val album = LibraryItem("al-ferry", ItemKind.ALBUM, DesktopSource.SUBSONIC, "Night Ferry", "Lin Jian", year = 2024)

    /** Another copy of the album, with nothing of the listener's on it (the link hint's page). */
    private val otherCopy = LibraryItem("al-ferry-2", ItemKind.ALBUM, DesktopSource.SUBSONIC, "Night Ferry", "Lin Jian", year = 2024)

    private fun about(kind: String, entryKey: String, answer: String, title: String? = null): SongAboutRecord {
        val k = SongAboutKey.of(song.track.title, song.track.artist, song.track.album)
        return SongAboutRecord(
            "en", k.title, k.artist, k.album, song.track.title, song.track.artist, song.track.album.orEmpty(),
            kind, entryKey, title, title, answer, 1L, 2L,
        )
    }

    private fun app(): YoinApp {
        val store = LocalStore(null)
        store.update {
            it.copy(
                accounts = listOf(Account("nav", AccountKind.SUBSONIC, "Navidrome", "https://m.example", "demo")),
                activeAccountId = "nav",
                songAbouts = listOf(
                    about("canonical", "review", "A slow song about the last boat home, built on a **warm Rhodes** loop and a brushed snare."),
                    about("canonical", "producer", "Mo Chen"),
                    about("canonical", "creation_time", "Winter 2023"),
                    about("ask", "q1", "The harbour in Keelung, where the band rehearsed.", title = "Where was it written?"),
                ),
                notes = mapOf(song.key to listOf(Note(id = "n1", atMs = 61_000L, text = "The second chorus, when the strings come in.", createdAt = 1_700_000_000_000L, accountId = "nav"))),
                albumRatings = listOf(AlbumRatingRecord("nav", "subsonic", "al-ferry", rating = 8.6f, review = "Quiet, patient and **very** warm. Best at night.", reviewUpdatedAt = 1_700_000_000_000L, updatedAt = 1L)),
                albumNotes = mapOf("subsonic:album:al-ferry-old" to listOf(Note(id = "an1", text = "Bought this on the ferry.", accountId = "nav", title = "Night Ferry", artist = "Lin Jian"))),
                plays = List(4) { i -> PlayRecord(TrackSnapshot("old-$i", DesktopSource.SUBSONIC, "Song $i", "Lin Jian", "Night Ferry", "al-ferry-old"), accountId = "nav") },
            )
        }
        val player = FakeDesktopPlayer(DesktopPlaybackState(queue = listOf(song.track), index = 0, isPlaying = false, positionMs = 0, durationMs = 247_000))
        return YoinApp(store, InMemorySecretStore(), NoTokens, player).also { it.knowItems(listOf(song)) }
    }

    // ── a Spotify account (catalog items: Copy link and song.link / album.link show) ──

    private val spotifyServer = com.gpo.yoin.desktop.spotify.FakeSpotifyServer()

    @AfterTest
    fun closeSpotify() = spotifyServer.close()

    private val spotifySong = TrackItem(
        DesktopTrack("spotify:track:4uLU6hMCjMI75M1A2tKUQC", DesktopSource.SPOTIFY_CONNECT, "Harbor Lights", "Lin Jian", "Night Ferry", null, 247_000L),
        number = 3, albumId = "1DFixLWuPkv3KT3TnV35m3", year = 2024, composer = "Lin Jian",
    )
    private val spotifyAlbum = LibraryItem("1DFixLWuPkv3KT3TnV35m3", ItemKind.ALBUM, DesktopSource.SPOTIFY_CONNECT, "Night Ferry", "Lin Jian", year = 2024)

    private fun spotifyApp(): YoinApp {
        val store = LocalStore(null)
        val secrets = InMemorySecretStore().apply {
            put("sp", com.gpo.yoin.desktop.spotify.SpotifyTokens("at-1", "rt-1", Long.MAX_VALUE, emptyList(), "c").encode())
        }
        val base = app().store.data.value
        store.update {
            it.copy(
                accounts = listOf(Account("sp", AccountKind.SPOTIFY, "Spotify · Test User", plan = "premium")),
                activeAccountId = "sp",
                songAbouts = base.songAbouts,
                notes = mapOf(spotifySong.key to base.notes.values.single().map { n -> n.copy(accountId = "sp") }),
                albumRatings = base.albumRatings.map { r -> r.copy(accountId = "sp", provider = "spotify", albumId = spotifyAlbum.id) },
            )
        }
        val player = FakeDesktopPlayer(DesktopPlaybackState(queue = listOf(spotifySong.track), index = 0, isPlaying = false, positionMs = 0, durationMs = 247_000))
        return YoinApp(
            store, secrets, NoTokens, player,
            spotifyHttp = com.gpo.yoin.desktop.spotify.JdkSpotifyHttp(),
            spotifyAuthBase = spotifyServer.base, spotifyApiBase = spotifyServer.base,
        ).also { it.knowItems(listOf(spotifySong)) }
    }

    @Composable
    private fun Harness(app: YoinApp, dark: Boolean, content: @Composable () -> Unit = {}) {
        CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
            YoinDesktopTheme(SEED, if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
                    content()
                    PopupLayer(app)
                }
            }
        }
    }

    private fun shot(
        name: String,
        w: Int = 520,
        h: Int = 900,
        make: () -> YoinApp = ::app,
        content: @Composable (YoinApp) -> Unit = {},
        block: DesktopComposeUiTest.(YoinApp) -> Unit,
    ) {
        for (dark in listOf(false, true)) {
            val app = make()
            runDesktopComposeUiTest((w * SCALE).toInt(), (h * SCALE).toInt()) {
                mainClock.autoAdvance = false
                setContent { Harness(app, dark) { content(app) } }
                frames(600)
                block(app)
                ImageIO.write(onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", File(shots, "$name-${if (dark) "dark" else "light"}.png"))
            }
        }
    }

    private fun DesktopComposeUiTest.frames(ms: Long = 600) {
        var t = 0L
        while (t < ms) {
            mainClock.advanceTimeBy(50)
            Thread.sleep(6)
            t += 50
        }
    }

    private fun DesktopComposeUiTest.until(what: String, ok: () -> Boolean) {
        repeat(120) {
            if (ok()) return
            frames(50)
            Thread.sleep(20)
        }
        assertTrue(ok(), what)
    }

    private fun DesktopComposeUiTest.exists(tag: String) = runCatching { onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode() }.isSuccess

    private fun YoinApp.openShare(subject: ShareSubject) {
        anchors[Anchors.MENU_POINT] = Rect(Offset(40f * SCALE, 24f * SCALE), Size(1f, 1f))
        popover = Popover.Share(subject)
    }

    @Test
    fun songSharePopover() = shot("popover-song") { app ->
        app.openShare(ShareSubject.Song(song, null))
        until("the image") { exists(ShareTags.PREVIEW) }
        frames(800)
    }

    @Test
    fun songSharePopoverNoteStory() = shot("popover-song-note-story") { app ->
        app.openShare(ShareSubject.Song(song, null))
        until("the image") { exists(ShareTags.PREVIEW) }
        onNodeWithTag(ShareTags.kind(ShareImageKind.SongNote)).performClick()
        onNodeWithTag(ShareTags.format(ShareFormat.Story)).performClick()
        onNodeWithTag(ShareTags.tone(ShareTone.Vivid)).performClick()
        frames(800)
    }

    /** A Spotify song: Copy link and Copy song.link above the image. */
    @Test
    fun songSharePopoverWithLinks() = shot("popover-song-links", h = 1000, make = ::spotifyApp) { app ->
        until("the library") { app.canCopyLink(ItemKind.SONG, spotifySong.track.id, DesktopSource.SPOTIFY_CONNECT) }
        app.openShare(ShareSubject.Song(spotifySong, null))
        until("the song.link row") { exists(ShareTags.SONG_LINK) }
        until("the image") { exists(ShareTags.PREVIEW) }
        assertTrue(exists(ShareTags.COPY_LINK), "Copy link")
        frames(800)
    }

    /** A Spotify album: Copy link and Copy album.link above the image. */
    @Test
    fun albumSharePopoverWithLinks() = shot("popover-album-links", h = 1000, make = ::spotifyApp) { app ->
        until("the library") { app.canCopyLink(ItemKind.ALBUM, spotifyAlbum.id, DesktopSource.SPOTIFY_CONNECT) }
        app.openShare(ShareSubject.Album(spotifyAlbum))
        until("the album.link row") { exists(ShareTags.SONG_LINK) }
        until("the image") { exists(ShareTags.PREVIEW) }
        assertTrue(exists(ShareTags.COPY_LINK), "Copy link")
        frames(800)
    }

    @Test
    fun albumSharePopover() = shot("popover-album") { app ->
        app.openShare(ShareSubject.Album(album))
        until("the image") { exists(ShareTags.PREVIEW) }
        frames(800)
    }

    @Test
    fun albumLinks() = shot(
        "album-links", w = 520, h = 620,
        content = { app ->
            val c = TrackCollection(otherCopy, listOf(song))
            Column(Modifier.padding(24.dp).width(440.dp)) { AlbumLinkPiece(app, c, scrapbookColors()) }
        },
    ) { _ ->
        until("the hint") { exists(AlbumLinkTags.HINT) }
        onNodeWithTag(AlbumLinkTags.OPEN_PICKER).performClick()
        until("the picker") { exists(AlbumLinkTags.PICKER) }
        frames(400)
    }

    @Test
    fun albumLinked() = shot(
        "album-linked", w = 520, h = 260,
        content = { app ->
            val c = TrackCollection(otherCopy, listOf(song))
            Column(Modifier.padding(24.dp).width(440.dp)) { AlbumLinkPiece(app, c, scrapbookColors()) }
        },
    ) { _ ->
        until("the hint") { exists(AlbumLinkTags.HINT) }
        onNodeWithTag(AlbumLinkTags.LINK).performClick()
        until("the linked line") { exists(AlbumLinkTags.LINKED) }
        frames(400)
    }

    @Test
    fun phoneSongAbout() = shot(
        "song-about", w = 420, h = 520,
        content = { app -> Column(Modifier.padding(16.dp)) { PhoneSongAbout(app, song) } },
    ) { _ -> frames(300) }

    /** The images as exported (Card 1440 wide, Story 1080 × 1920), light and dark. */
    @Test
    fun exportedImages() {
        val s = SongShareContent(
            "Harbor Lights", "Lin Jian", null,
            com.gpo.yoin.shared.share.ShareAbout(
                listOf(ShareCredit("Composer", "Lin Jian"), ShareCredit("Producer", "Mo Chen", ai = true), ShareCredit("Year", "2024", fact = true)),
                "About", "A slow song about the last boat home, built on a **warm Rhodes** loop and a brushed snare.",
            ),
            ShareNote("n1", "The second chorus, when the strings come in.", 61_000L, 1_700_000_000_000L),
        )
        val a = AlbumShareContent(
            "Night Ferry", "Lin Jian", 2024, null,
            aboutCredits = listOf(ShareCredit("Label", "Harbor Records"), ShareCredit("Producer", "Mo Chen")),
            aboutParagraph = "Recorded over one winter in a rented room by the docks, Night Ferry is a record about leaving and coming back.",
            review = "Quiet, patient and **very** warm. Best at night.", score = 8.6f, writtenAt = 1_700_000_000_000L,
        )
        for (dark in listOf(false, true)) {
            for ((kind, format) in listOf(
                ShareImageKind.SongAbout to ShareFormat.Card, ShareImageKind.SongNote to ShareFormat.Story,
                ShareImageKind.AlbumAbout to ShareFormat.Card, ShareImageKind.AlbumReview to ShareFormat.Card, ShareImageKind.AlbumReview to ShareFormat.Story,
            )) {
                val png = ShareCardExport.renderNow(format, SEED, dark) { ShareImage(kind, format, kind.role.defaultTone, s, a) }
                File(shots, "image-${kind.name}-${format.name}-${if (dark) "dark" else "light"}.png").writeBytes(png.bytes)
            }
        }
    }

    private companion object {
        const val SCALE = 2f
        const val SEED = 0xFF6750A4.toInt()
    }
}
