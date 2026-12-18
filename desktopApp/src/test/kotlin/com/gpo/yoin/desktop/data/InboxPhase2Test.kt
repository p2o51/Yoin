package com.gpo.yoin.desktop.data

import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.shared.openin.YoinNavidromeShareParser
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * Inbox phase 2's rules: the unlimited Inbox's archive, pasted text classified (link, share, own server, sign-in page,
 * song list), links and shares read through a fake HTTP (never a real service), song lists and audio files kept.
 */
class InboxPhase2Test {
    private val now = 1_800_000_000_000L

    @AfterTest
    fun tearDown() {
        InboxEntries.unlimited = false
    }

    private fun song(title: String, at: Long = now) = InboxEntryRecord(kind = InboxEntries.KIND_SONG, title = title, artist = "Kiri Ono", addedAt = at)

    /** Answers by URL; anything else is a 404. Records what was asked. */
    private class FakeHttp(private val replies: Map<String, InboxHttpReply>) : InboxHttp {
        val asked = mutableListOf<String>()
        override suspend fun get(url: String): InboxHttpReply {
            asked += url
            return replies[url] ?: InboxHttpReply(404, "")
        }
    }

    @Test
    fun should_dropAnArchivedEntry_onTheFreeInbox_andKeepIt_onTheUnlimitedOne() {
        val a = song("Night Ferry")
        val (free, before) = InboxEntries.archive(listOf(a), a.id, now, keep = false)
        assertTrue(free.isEmpty())
        assertEquals(a, before)

        InboxEntries.unlimited = true
        assertNull(InboxEntries.limit())
        val (kept, _) = InboxEntries.archive(listOf(a), a.id, now + 5)
        assertTrue(InboxEntries.listed(kept).isEmpty())
        assertEquals(listOf(a.id), InboxEntries.archived(kept).map { it.id })
        assertEquals(now + 5, kept.single().archivedAt)
        assertEquals(listOf(a.id), InboxEntries.searchArchived(kept, "night").map { it.id })
        assertTrue(InboxEntries.searchArchived(kept, "harbor").isEmpty())

        val back = InboxEntries.unarchive(kept, a.id, now + 10)
        assertEquals(listOf(a.id), InboxEntries.listed(back).map { it.id })
        assertNull(back.single().archivedAt)
    }

    @Test
    fun should_holdMoreThanTen_onTheUnlimitedInbox_andBringAnArchivedEntryBack_whenAddedAgain() {
        var list = emptyList<InboxEntryRecord>()
        repeat(12) { i -> list = InboxEntries.add(list, song("Song $i"), now + i, limit = null).first }
        assertEquals(12, InboxEntries.listed(list).size)
        val (capped, add) = InboxEntries.add(list, song("Song 12"), now + 20, limit = InboxEntries.FREE_LIMIT)
        assertEquals(InboxEntries.FREE_LIMIT, InboxEntries.listed(capped).size)
        assertEquals(3, add.evicted.size)

        val archivedList = InboxEntries.archive(list, list.first().id, now + 30, keep = true).first
        val again = InboxEntries.add(archivedList, list.first().copy(id = "new"), now + 40, limit = null)
        assertFalse(again.second.created)
        assertFalse(again.second.wasListed, "it came back from the archive")
        assertEquals(12, InboxEntries.listed(again.first).size)
    }

    @Test
    fun should_keepEachSongList_andEachFile_asAnEntryOfItsOwn() {
        val text = InboxEntryRecord(kind = InboxEntries.KIND_PLAYLIST, title = "Mix", artist = "", origin = InboxEntries.ORIGIN_TEXT, addedAt = now)
        val other = text.copy(id = "other")
        val (list, _) = InboxEntries.add(listOf(text), other, now)
        assertEquals(2, list.size)
        val unread = InboxEntryRecord(kind = InboxEntries.KIND_SONG, title = "", artist = "", linkUrl = "https://open.spotify.com/track/x", origin = InboxEntries.ORIGIN_LINK, addedAt = now)
        assertEquals("link|https://open.spotify.com/track/x", unread.dedupeKey)
        assertFalse(unread.matchable)
    }

    @Test
    fun should_tellWhatPastedTextIs() {
        val own = setOf("music.home.example")
        assertIs<InboxPasted.Share>(InboxPaste.classify("listen https://music.example.com/share/AbC123xyz0", own))
        assertEquals(InboxPasted.OwnServer, InboxPaste.classify("https://music.home.example/share/AbC123xyz0", own))
        val link = assertIs<InboxPasted.Link>(InboxPaste.classify("Check this https://open.spotify.com/track/3n3Ppam7vgaVa1iaRUc9Lp?si=1", own))
        assertEquals(YoinMusicLinkService.Spotify, link.link.service)
        assertEquals(InboxPasted.NeedsPublicShare, InboxPaste.classify("https://music.example.com/app/#/album/al-1/show", own))
        assertEquals(InboxPasted.OwnServer, InboxPaste.classify("https://music.home.example/app/#/album/al-1/show", own))
        val list = assertIs<InboxPasted.TextList>(InboxPaste.classify("1. Night Ferry - Kiri Ono\n2. Slow Tide - Kiri Ono\n3. Yellow - Coldplay", own))
        assertEquals(3, list.list.songs.size)
        assertEquals(InboxPasted.NoLink, InboxPaste.classify("just a thought", own))
        assertTrue(InboxPaste.looksPasted("https://x.example/a"))
        assertTrue(InboxPaste.looksPasted("a\nb"))
        assertFalse(InboxPaste.looksPasted("night ferry"))
    }

    @Test
    fun should_readASpotifyShortLink_throughItsRedirect_andItsPage() = runBlocking {
        val track = "https://open.spotify.com/track/3n3Ppam7vgaVa1iaRUc9Lp"
        val http = FakeHttp(
            mapOf(
                "https://spotify.link/AbCdEf" to InboxHttpReply(302, "", location = "$track?si=x"),
                track to InboxHttpReply(
                    200,
                    """<html><head><meta property="og:title" content="Mr. Brightside"/><meta property="og:description" content="The Killers · Hot Fuss · Song · 2004"/>""" +
                        """<meta name="music:musician_description" content="The Killers"/><meta name="music:duration" content="222"/><meta property="og:image" content="https://i.scdn.co/image/abc"/></head></html>""",
                ),
            ),
        )
        val short = YoinMusicLinkParser.findFirst("https://spotify.link/AbCdEf")!!
        assertEquals(YoinMusicLinkKind.ShortLink, short.kind)
        val entry = InboxLinkReader(http).read(short, now)
        assertEquals("Mr. Brightside", entry.title)
        assertEquals("The Killers", entry.artist)
        assertEquals(InboxEntries.KIND_SONG, entry.kind)
        assertEquals(InboxEntries.ORIGIN_LINK, entry.origin)
        assertEquals("Spotify", entry.originService)
        assertEquals(track, entry.linkUrl)
        assertEquals("https://i.scdn.co/image/abc", entry.artworkUrl)
        assertEquals(222, entry.durationSec)
    }

    @Test
    fun should_refuseARedirectAwayFromHttps_andStillKeepTheLink() = runBlocking {
        val http = FakeHttp(mapOf("https://spotify.link/AbCdEf" to InboxHttpReply(302, "", location = "http://open.spotify.com/track/3n3Ppam7vgaVa1iaRUc9Lp")))
        val entry = InboxLinkReader(http).read(YoinMusicLinkParser.findFirst("https://spotify.link/AbCdEf")!!, now)
        assertEquals("", entry.title)
        assertEquals("https://spotify.link/AbCdEf", entry.linkUrl)
        assertEquals(1, http.asked.size, "the plain-HTTP page is never fetched")
    }

    @Test
    fun should_readAppleMusicAndDeezer_throughTheirPublicApis() = runBlocking {
        val http = FakeHttp(
            mapOf(
                "https://itunes.apple.com/lookup?id=1440814734&country=jp" to InboxHttpReply(
                    200, """{"resultCount":1,"results":[{"collectionName":"Hot Fuss","artistName":"The Killers","artworkUrl100":"https://is1.mzstatic.com/a/100x100bb.jpg"}]}""",
                ),
                "https://api.deezer.com/track/3135556" to InboxHttpReply(
                    200, """{"id":3135556,"title":"Harder, Better, Faster, Stronger","duration":224,"artist":{"name":"Daft Punk"},"album":{"title":"Discovery","cover_xl":"https://e-cdns.example/cover.jpg"}}""",
                ),
            ),
        )
        val reader = InboxLinkReader(http)
        val album = reader.read(YoinMusicLinkParser.findFirst("https://music.apple.com/jp/album/hot-fuss/1440814734")!!, now)
        assertEquals(InboxEntries.KIND_ALBUM, album.kind)
        assertEquals("Hot Fuss", album.title)
        assertEquals("The Killers", album.artist)
        assertEquals("https://is1.mzstatic.com/a/600x600bb.jpg", album.artworkUrl)
        assertEquals("Apple Music", album.originService)
        val deezer = reader.read(YoinMusicLinkParser.findFirst("https://www.deezer.com/en/track/3135556")!!, now)
        assertEquals("Harder, Better, Faster, Stronger", deezer.title)
        assertEquals("Daft Punk", deezer.artist)
        assertEquals("Discovery", deezer.album)
        assertEquals(224, deezer.durationSec)
    }

    private fun sharePage(tracks: String) = """
        <html><head><meta property="og:title" content="Weekend"></head><body><script>
        window.__APP_CONFIG__ = "{\"version\":\"0.47.0\",\"shareInfo\":{\"id\":\"AbC123xyz0\",\"description\":\"Weekend\",\"downloadable\":false,\"tracks\":[$tracks]}}"
        </script></body></html>
    """.trimIndent()

    private val lineOf: (List<String>) -> String = { a -> InboxTextLists.artistLine(a, { x, y -> "$x and $y" }, { x, y -> "$x, $y and others" }) }

    @Test
    fun should_keepANavidromeShare_asASong_anAlbum_orAPlaylist_withItsOwnAudio() = runBlocking {
        val link = YoinNavidromeShareParser.parse("https://music.example.com/share/AbC123xyz0")!!
        val one = """{\"id\":\"t1\",\"title\":\"Night Ferry\",\"artist\":\"Kiri Ono\",\"album\":\"Harbor Lights\",\"duration\":200}"""
        val two = """{\"id\":\"t2\",\"title\":\"Yellow\",\"artist\":\"Coldplay\",\"album\":\"Parachutes\",\"duration\":266}"""
        val songShare = InboxShares.read(FakeHttp(mapOf(link.pageUrl to InboxHttpReply(200, sharePage(one)))), link, now, lineOf)
        val songEntry = assertIs<InboxShareRead.Kept>(songShare).entry
        assertEquals(InboxEntries.KIND_SONG, songEntry.kind)
        assertEquals("Night Ferry", songEntry.title)
        assertEquals(link.streamUrl("t1"), songEntry.audioUrl)
        assertEquals("Navidrome", songEntry.originService)
        assertTrue(songEntry.playsOwnAudio)

        val listShare = InboxShares.read(FakeHttp(mapOf(link.pageUrl to InboxHttpReply(200, sharePage("$one,$two")))), link, now, lineOf)
        val listEntry = assertIs<InboxShareRead.Kept>(listShare).entry
        assertEquals(InboxEntries.KIND_PLAYLIST, listEntry.kind)
        assertEquals("Weekend", listEntry.title)
        assertEquals("Kiri Ono and Coldplay", listEntry.artist)
        assertEquals(listOf(link.streamUrl("t1"), link.streamUrl("t2")), listEntry.songs.map { it.audioUrl })

        assertEquals(InboxShareRead.Expired, InboxShares.read(FakeHttp(emptyMap()), link, now, lineOf))
        assertEquals(InboxShareRead.Failed, InboxShares.read(FakeHttp(mapOf(link.pageUrl to InboxHttpReply(500, ""))), link, now, lineOf))
    }

    @Test
    fun should_keepASongList_asAPlaylistFromText() {
        val list = com.gpo.yoin.shared.openin.YoinTextSongListParser.parse("1. Night Ferry - Kiri Ono\n2. Slow Tide - Kiri Ono\n3. Yellow - Coldplay")
        val entry = InboxTextLists.entryOf("Mix", list.songs, now, lineOf)
        assertEquals(InboxEntries.KIND_PLAYLIST, entry.kind)
        assertEquals(InboxEntries.ORIGIN_TEXT, entry.origin)
        assertEquals("Kiri Ono and Coldplay", entry.artist)
        assertEquals(3, entry.songs.size)
        assertFalse(entry.playsOwnAudio)
        assertEquals("", lineOf(emptyList()))
        assertEquals("A, B and others", lineOf(listOf("A", "B", "C")))
    }

    @Test
    fun should_copyAnAudioFile_readItsTags_andSweepCopiesNoEntryKeeps() {
        val home = Files.createTempDirectory("yoin-inbox-audio")
        try {
            val src = Files.writeString(home.resolve("02 Night Ferry.flac"), "fLaC")
            val tagged = InboxAudioTagReader { InboxAudioTags("Night Ferry", "Kiri Ono", "Harbor Lights", 201, byteArrayOf(1, 2, 3)) }
            val files = InboxAudioFiles(home.resolve("kept"), tagged)
            val kept = assertIs<InboxAudioFiles.Imported.Kept>(files.import(src, now)).entry
            assertEquals("Night Ferry", kept.title)
            assertEquals("Kiri Ono", kept.artist)
            assertEquals("Harbor Lights", kept.album)
            assertEquals(201, kept.durationSec)
            assertEquals(InboxEntries.ORIGIN_FILE, kept.origin)
            assertTrue(files.exists(kept.audioUrl!!))
            assertTrue(files.exists(kept.artworkUrl!!), "the cover kept beside the copy")
            assertEquals(InboxAudioFiles.Imported.NotAudio, files.import(Files.writeString(home.resolve("notes.txt"), "x"), now))

            // No tags (or a file the reader can't read): the title is the file's name, as Android's.
            val untagged = assertIs<InboxAudioFiles.Imported.Kept>(InboxAudioFiles(home.resolve("kept"), InboxAudioTagReader.Jaudiotagger).import(src, now)).entry
            assertEquals("02 Night Ferry", untagged.title)
            assertEquals("", untagged.artist)
            assertNull(untagged.artworkUrl)

            val referenced = setOf(kept.audioUrl!!, kept.artworkUrl!!)
            files.sweep(referenced, System.currentTimeMillis() + 10, graceMs = 0)
            assertTrue(files.exists(kept.audioUrl!!) && files.exists(kept.artworkUrl!!), "what an entry keeps stays")
            assertFalse(files.exists(untagged.audioUrl!!), "a copy no entry keeps goes")
            files.sweep(emptySet(), System.currentTimeMillis() + 10, graceMs = 0)
            assertFalse(files.exists(kept.audioUrl!!))
            assertFalse(files.exists(kept.artworkUrl!!))
            assertEquals("02 晴天", InboxAudioFiles.nameOf("02 晴天.flac"))
            assertEquals(InboxAudioFiles.Imported.Failed, InboxAudioFiles(null).import(src, now))
        } finally {
            home.toFile().deleteRecursively()
        }
    }

    @Test
    fun should_readARealFilesTags_throughJaudiotagger() {
        val home = Files.createTempDirectory("yoin-inbox-tags")
        try {
            // A one-second silent WAV with an ID3 chunk written by jaudiotagger itself, read back.
            val wav = home.resolve("tone.wav")
            javax.sound.sampled.AudioSystem.write(
                javax.sound.sampled.AudioInputStream(java.io.ByteArrayInputStream(ByteArray(16_000)), javax.sound.sampled.AudioFormat(8_000f, 16, 1, true, false), 8_000),
                javax.sound.sampled.AudioFileFormat.Type.WAVE, wav.toFile(),
            )
            val audio = org.jaudiotagger.audio.AudioFileIO.read(wav.toFile())
            val tag = audio.tagOrCreateAndSetDefault
            tag.setField(org.jaudiotagger.tag.FieldKey.TITLE, "Slow Tide")
            tag.setField(org.jaudiotagger.tag.FieldKey.ARTIST, "Kiri Ono")
            tag.setField(org.jaudiotagger.tag.FieldKey.ALBUM, "Harbor Lights")
            audio.commit()
            val read = InboxAudioTagReader.Jaudiotagger.read(wav)
            assertEquals("Slow Tide", read.title)
            assertEquals("Kiri Ono", read.artist)
            assertEquals("Harbor Lights", read.album)
            assertEquals(1, read.durationSec)
        } finally {
            home.toFile().deleteRecursively()
        }
    }
}
