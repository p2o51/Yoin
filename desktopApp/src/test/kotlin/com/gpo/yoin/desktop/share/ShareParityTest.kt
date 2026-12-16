package com.gpo.yoin.desktop.share

import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.AlbumLinkData
import com.gpo.yoin.desktop.data.AlbumRatingRecord
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.Note
import com.gpo.yoin.desktop.data.PlayRecord
import com.gpo.yoin.desktop.data.SongAboutKey
import com.gpo.yoin.desktop.data.SongAboutRecord
import com.gpo.yoin.desktop.data.StoreData
import com.gpo.yoin.desktop.data.TrackCollection
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.data.TrackSnapshot
import com.gpo.yoin.desktop.data.forSong
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.sync.MacSongAboutSyncAdapter
import com.gpo.yoin.desktop.sync.MacSyncDomain
import com.gpo.yoin.shared.albumabout.AlbumCreditLabels
import com.gpo.yoin.shared.albumlink.AlbumLinkState
import com.gpo.yoin.shared.albumlink.AlbumRef
import com.gpo.yoin.shared.albumlink.YoinAlbumLinks
import com.gpo.yoin.shared.share.ShareAboutLabels
import com.gpo.yoin.shared.share.ShareFormat
import com.gpo.yoin.shared.share.ShareTone
import com.gpo.yoin.shared.sync.ApplyOutcome
import com.gpo.yoin.shared.sync.SyncFormat
import com.gpo.yoin.shared.sync.adapters.AlbumLinkSyncAdapter
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Test

class ShareParityTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    private fun store(vararg accounts: Account): LocalStore =
        LocalStore(null, scope).also { s -> s.update { it.copy(accounts = accounts.toList(), activeAccountId = accounts.firstOrNull()?.id) } }

    private val spotify = Account("sp1", AccountKind.SPOTIFY, "Spotify")
    private val subsonic = Account("s1", AccountKind.SUBSONIC, "S", "https://m.example", "me")

    // ── song.link ─────────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun should_buildSongLinkAndAlbumLink_asAndroid_forSpotifyAndAppleMusicOnly() {
        assertEquals("https://song.link/s/4uLU6hMCjMI75M1A2tKUQC", SongLinks.pageUrlFor("https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC", ItemKind.SONG))
        assertEquals("https://song.link/i/1440857781", SongLinks.pageUrlFor("https://music.apple.com/us/song/1440857781", ItemKind.SONG))
        assertEquals("https://album.link/s/1DFixLWuPkv3KT3TnV35m3", SongLinks.pageUrlFor("https://open.spotify.com/album/1DFixLWuPkv3KT3TnV35m3", ItemKind.ALBUM))
        assertEquals("https://album.link/i/1440857781", SongLinks.pageUrlFor("https://music.apple.com/cn/album/1440857781", ItemKind.ALBUM))
        // A song's kind asked of an album page, artists, playlists, a server's own share and no page: nothing.
        assertNull(SongLinks.pageUrlFor("https://open.spotify.com/album/1DFixLWuPkv3KT3TnV35m3", ItemKind.SONG))
        assertNull(SongLinks.pageUrlFor("https://open.spotify.com/artist/0OdUWJ0sBjDrqHygGUXeCF", ItemKind.ARTIST))
        assertNull(SongLinks.pageUrlFor("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M", ItemKind.PLAYLIST))
        assertNull(SongLinks.pageUrlFor("https://music.example.com/share/abc", ItemKind.SONG))
        assertNull(SongLinks.pageUrlFor(null, ItemKind.SONG))
    }

    // ── share content ─────────────────────────────────────────────────────────────────────────────────────

    private val labels = ShareAboutLabels("Lyricist", "Composer", "Arranger", "Producer", "Creation Time", "Creation Location", "Year", "About")

    private fun about(language: String, kind: String, entryKey: String, answer: String, updatedAt: Long = 10L) = SongAboutRecord(
        language = language, titleKey = YoinKey.title, artistKey = YoinKey.artist, albumKey = YoinKey.album,
        titleDisplay = "Harbor Lights", artistDisplay = "Band", albumDisplay = "Harbor",
        kind = kind, entryKey = entryKey, promptText = null, titleText = null, answerText = answer, createdAt = 1L, updatedAt = updatedAt,
    )

    private object YoinKey {
        val key = SongAboutKey.of("Harbor Lights", "Band", "Harbor")
        val title = key.title
        val artist = key.artist
        val album = key.album
    }

    private val song = TrackItem(DesktopTrack("t1", DesktopSource.SUBSONIC, "Harbor Lights", "Band", "Harbor"), year = 2021, composer = "Ann")

    @Test
    fun should_shareThePhonesAboutAndTheNewestNote_forASong() {
        val d = StoreData(
            songAbouts = listOf(
                about("zh-CN", "canonical", "review", "旧的", updatedAt = 5L),
                about("en", "canonical", "review", "A **bright** song.", updatedAt = 20L),
                about("en", "canonical", "producer", "Bob"),
                about("*", "own", "mine", "my own words"),
            ),
            notes = mapOf(song.key to listOf(Note(id = "n1", atMs = 1_000L, text = "first", createdAt = 1L), Note(id = "n2", atMs = 90_000L, text = "second", createdAt = 2L))),
        )
        // The newest AI language, plus the listener's own rows.
        assertEquals(setOf("en", "*"), d.songAbouts.forSong(YoinKey.key).map { it.language }.toSet())
        val c = songShareContent(song, d, lyrics = null, labels = labels, cover = null)
        val shared = assertNotNull(c.about)
        assertEquals("A **bright** song.", shared.paragraph)
        assertEquals(listOf("Composer" to "Ann", "Producer" to "Bob", "Year" to "2021"), shared.credits.map { it.label to it.value })
        assertTrue(shared.aiContent)
        assertEquals("n2", c.note?.noteId, "not playing: the newest note")
        assertEquals("n1", songShareContent(song, d, null, labels, null, positionMs = 2_000L).note?.noteId, "playing: the note the playhead is in")
        assertEquals(listOf(ShareImageKind.SongAbout, ShareImageKind.SongNote), c.kinds())
        // The server's composer alone is an About to share (as on the phone); with nothing at all, no image.
        assertEquals(listOf(ShareImageKind.SongAbout), songShareContent(song, StoreData(), null, labels, null).kinds())
        assertEquals(emptyList(), songShareContent(song.copy(composer = null), StoreData(), null, labels, null).kinds())
    }

    @Test
    fun should_shareTheAlbumReviewWithYourScore_elseTheSongsAverage() {
        val head = LibraryItem("al-1", ItemKind.ALBUM, DesktopSource.SUBSONIC, "Harbor", "Band", year = 2021)
        val c = TrackCollection(head, emptyList())
        val creditLabels = AlbumCreditLabels("Label", "Producer", "Mastering", "Mixing", "Recorded", "Source", "First released", ", ", "%1\$s, %2\$s")
        val base = StoreData(accounts = listOf(subsonic), activeAccountId = "s1")
        val averaged = albumShareContent(c, base, creditLabels, "Apple Music", average = 8f, ratedCount = 2, cover = null)
        assertEquals(8f, averaged.score)
        assertTrue(averaged.scoreIsAverage)
        assertEquals(listOf(ShareImageKind.AlbumReview), averaged.kinds())
        val reviewed = base.copy(albumRatings = listOf(AlbumRatingRecord("s1", "subsonic", "al-1", rating = 9f, review = "Great.", reviewUpdatedAt = 7L, updatedAt = 8L)))
        val mine = albumShareContent(c, reviewed, creditLabels, "Apple Music", average = 8f, ratedCount = 2, cover = null)
        assertEquals(9f, mine.score)
        assertEquals(false, mine.scoreIsAverage)
        assertEquals("Great.", mine.review)
        assertEquals(7L, mine.writtenAt)
        assertEquals(2021, mine.year)
        val none = albumShareContent(c, base, creditLabels, "Apple Music", average = null, ratedCount = 0, cover = null)
        assertEquals(emptyList(), none.kinds())
    }

    // ── rendering ─────────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun should_renderPngsAtThePhonesExportSizes() {
        val c = SongShareContent("Harbor Lights", "Band", null, null, com.gpo.yoin.shared.share.ShareNote("n1", "A line to keep.", 61_000L, 1L))
        val card = ShareCardExport.renderNow(ShareFormat.Card, ShareDefaultSeed, dark = false) {
            ShareImage(ShareImageKind.SongNote, ShareFormat.Card, ShareTone.Soft, song = c)
        }
        assertEquals(1440, card.width)
        assertTrue(card.height in 400..4000, "the card's own height, not the scene's: ${card.height}")
        assertTrue(card.bytes.take(4) == listOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte()))
        val story = ShareCardExport.renderNow(ShareFormat.Story, ShareDefaultSeed, dark = true) {
            ShareImage(ShareImageKind.SongNote, ShareFormat.Story, ShareTone.Deep, song = c)
        }
        assertEquals(1080 to 1920, story.width to story.height)
        val file = java.io.File.createTempFile("share", "")
        val written = ShareCardExport.writeTo(card, file)
        assertTrue(written.name.endsWith(".png"))
        assertEquals(card.bytes.size.toLong(), written.length())
        written.delete()
        file.delete()
    }

    // ── album links ───────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun should_keepAlbumLinksPerAccount_andSyncThemBothWays(): Unit = runBlocking {
        val store = store(spotify)
        val domain = MacSyncDomain(store)
        val adapter = AlbumLinkSyncAdapter(domain)
        val a = AlbumRef("spotify", "a1")
        val b = AlbumRef("spotify", "b2")
        store.update { AlbumLinkData.link(it, DesktopSource.SPOTIFY_CONNECT, b, a, 100L) }
        val rows = adapter.readAll("sp1")
        assertEquals(listOf(SyncFormat.compositeKey("spotify", "a1", "b2")), rows.map { it.key }, "the pair in its stored order")
        assertEquals(listOf(b), YoinAlbumLinks.linkedTo(AlbumLinkData.edges(store.data.value, DesktopSource.SPOTIFY_CONNECT), a))
        // The phone unlinks later: applied over ours.
        val edge = YoinAlbumLinks.edge("spotify", "a1", "b2", AlbumLinkState.Removed, 200L)!!
        val payload = Json.parseToJsonElement(YoinAlbumLinks.syncPayloadJson(edge)).jsonObject
        val outcome = adapter.apply("sp1", YoinAlbumLinks.syncKey(edge), payload, 200L, com.gpo.yoin.shared.sync.CanonicalJson.hash(rows.single().projection))
        assertIs<ApplyOutcome.Applied>(outcome)
        assertEquals("removed", store.data.value.albumLinks.single().state)
        assertEquals(emptyList(), YoinAlbumLinks.linkedTo(AlbumLinkData.edges(store.data.value, DesktopSource.SPOTIFY_CONNECT), a))
        // Another account's pairs stay out of this one's.
        assertEquals(emptyList(), adapter.readAll("other"))
    }

    @Test
    fun should_offerTheCopyYourRecordsAreOn_andForgetItOnceAnswered() {
        val play = { id: String, album: String, albumId: String -> PlayRecord(TrackSnapshot(id, DesktopSource.SUBSONIC, "Song $id", "Band", album, albumId), accountId = "s1") }
        var d = StoreData(
            accounts = listOf(subsonic), activeAccountId = "s1",
            plays = listOf(play("t1", "Harbor", "old"), play("t2", "Harbor", "old")),
            notes = mapOf("subsonic:t1" to listOf(Note(id = "n1", text = "note", accountId = "s1"))),
            albumRatings = listOf(AlbumRatingRecord("s1", "subsonic", "old", rating = 8f, updatedAt = 1L)),
        )
        val options = AlbumLinkData.options(d, DesktopSource.SUBSONIC)
        val old = options.single()
        assertEquals(Triple(1, 1, 2), Triple(old.notes, old.ratings, old.plays))
        val head = LibraryItem("new", ItemKind.ALBUM, DesktopSource.SUBSONIC, "Harbor", "Band")
        val current = AlbumLinkData.refOf(head)
        val copy = AlbumLinkData.copyOf(TrackCollection(head, emptyList()))
        val pick = YoinAlbumLinks.suggest(current, copy, emptyList(), options.map { it.candidate }, AlbumLinkData.edges(d, DesktopSource.SUBSONIC))
        assertEquals(old.ref, pick?.candidate?.ref)
        d = AlbumLinkData.dismiss(d, DesktopSource.SUBSONIC, current, old.ref, 5L)
        assertNull(YoinAlbumLinks.suggest(current, copy, emptyList(), options.map { it.candidate }, AlbumLinkData.edges(d, DesktopSource.SUBSONIC)))
        d = AlbumLinkData.link(d, DesktopSource.SUBSONIC, current, old.ref, 6L)
        assertEquals(listOf(old.ref), YoinAlbumLinks.linkedTo(AlbumLinkData.edges(d, DesktopSource.SUBSONIC), current))
        assertEquals(1, d.albumLinks.size, "one row per pair")
        d = AlbumLinkData.unlink(d, DesktopSource.SUBSONIC, current, 7L)
        assertEquals("removed", d.albumLinks.single().state)
    }

    @Test
    fun should_showALinkedCopysScoresNotesAndReview_onTheOtherCopy_withoutWritingThem() {
        val src = DesktopSource.SUBSONIC
        fun t(id: String, title: String, n: Int, album: String) = TrackItem(DesktopTrack(id, src, title, "Band"), number = n, albumId = album)
        val here = listOf(t("n1", "Harbor", 1, "new"), t("n2", "Lights", 2, "new"), t("n3", "Bonus", 3, "new"))
        val there = listOf(t("o1", "Harbor", 1, "old"), t("o2", "Lights", 2, "old"))
        val head = LibraryItem("new", ItemKind.ALBUM, src, "Harbor", "Band")
        val oldRef = AlbumRef("subsonic", "old")
        var d = StoreData(
            accounts = listOf(subsonic), activeAccountId = "s1",
            localRatings = listOf(
                com.gpo.yoin.desktop.data.LocalRating("s1", "subsonic", "o1", 8.5f, 4),
                com.gpo.yoin.desktop.data.LocalRating("s1", "subsonic", "o2", 6f, 3),
                com.gpo.yoin.desktop.data.LocalRating("s1", "subsonic", "n2", 9f, 5),
            ),
            notes = mapOf("subsonic:o2" to listOf(Note(id = "on", atMs = 5_000L, text = "theirs", accountId = "s1"))),
            albumNotes = mapOf("subsonic:album:old" to listOf(Note(id = "oa", text = "album note", accountId = "s1"))),
            albumRatings = listOf(AlbumRatingRecord("s1", "subsonic", "old", rating = 7.5f, review = "Good.", reviewUpdatedAt = 3L, updatedAt = 4L)),
        )
        d = AlbumLinkData.link(d, src, AlbumLinkData.refOf(head), oldRef, 1L)
        assertEquals(listOf(oldRef), AlbumLinkData.linkedTo(d, head))
        val view = AlbumLinkData.view(d, head, here, listOf(com.gpo.yoin.desktop.data.LinkedCopy(src, "old", there)))
        assertEquals(8.5f, view.ratings["subsonic:n1"], "the copy's score on the same song")
        assertEquals(9f, view.ratings["subsonic:n2"], "this copy's own score wins")
        assertNull(view.ratings["subsonic:n3"])
        assertEquals(listOf("on"), view.notes["subsonic:n2"]?.map { it.id })
        assertEquals(listOf("oa"), view.albumNotes["subsonic:album:new"]?.map { it.id })
        val shown = assertNotNull(view.albumRatingOf(src, "new"))
        assertEquals(7.5f to "Good.", shown.score to shown.words)
        // Nothing written: the store keeps each copy's own records.
        assertNull(d.ratings["subsonic:n1"])
        assertNull(d.albumRatingOf(src, "new"))
        // An edit or delete from this copy's page lands on the note where it lives.
        val store = LocalStore(null, scope).also { s -> s.update { d } }
        store.editNote("subsonic:n2", "on", "edited")
        assertEquals("edited", store.data.value.notes["subsonic:o2"]?.single()?.text)
        assertEquals("subsonic:o2", store.deleteNote("subsonic:n2", "on")?.key)
        assertEquals("subsonic:album:old", store.deleteAlbumNote("subsonic:album:new", "oa")?.key)
    }

    // ── song About ────────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun should_keepThePhonesSongAboutInEveryLanguage_andReadItBackUnchanged(): Unit = runBlocking {
        val store = store(subsonic)
        val adapter = MacSongAboutSyncAdapter(store, MacSyncDomain(store))
        fun payload(language: String, kind: String, entryKey: String, answer: String) = JsonObject(
            mapOf(
                "targetLanguage" to JsonPrimitive(language), "titleKey" to JsonPrimitive(YoinKey.title), "artistKey" to JsonPrimitive(YoinKey.artist),
                "albumKey" to JsonPrimitive(YoinKey.album), "titleDisplay" to JsonPrimitive("Harbor Lights"), "artistDisplay" to JsonPrimitive("Band"),
                "albumDisplay" to JsonPrimitive("Harbor"), "kind" to JsonPrimitive(kind), "entryKey" to JsonPrimitive(entryKey),
                "promptText" to kotlinx.serialization.json.JsonNull, "titleText" to kotlinx.serialization.json.JsonNull,
                "answerText" to JsonPrimitive(answer), "createdAt" to JsonPrimitive(1L), "updatedAt" to JsonPrimitive(2L),
            ),
        )
        fun key(language: String, kind: String, entryKey: String) = SyncFormat.compositeKey(language, YoinKey.title, YoinKey.artist, YoinKey.album, kind, entryKey)
        assertIs<ApplyOutcome.Applied>(adapter.apply(null, key("en", "canonical", "review"), payload("en", "canonical", "review", "Bright."), 2L, null))
        assertIs<ApplyOutcome.Applied>(adapter.apply(null, key("zh-CN", "canonical", "review"), payload("zh-CN", "canonical", "review", "明亮。"), 2L, null))
        assertIs<ApplyOutcome.Applied>(adapter.apply(null, key("*", "own", "mine"), payload("*", "own", "mine", "Mine."), 2L, null))
        assertEquals(setOf("en", "zh-CN", "*"), store.data.value.songAbouts.map { it.language }.toSet())
        val keys = adapter.readAll(null).map { it.key }.toSet()
        assertEquals(setOf(key("en", "canonical", "review"), key("zh-CN", "canonical", "review"), key("*", "own", "mine")), keys)
        assertIs<ApplyOutcome.Skipped>(adapter.delete(null, key("en", "canonical", "review"), null), "read only: deletes stay on the phone")
    }
}
