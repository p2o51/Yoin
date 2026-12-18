package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.data.memories.MacMemories
import com.gpo.yoin.desktop.data.memories.MacMemoryLedger
import com.gpo.yoin.desktop.data.memories.MemoryAlbumRef
import com.gpo.yoin.desktop.data.memories.MemoryDates
import com.gpo.yoin.desktop.data.memories.MemoryExcerptKind
import com.gpo.yoin.desktop.data.memories.MemoryGridScale
import com.gpo.yoin.desktop.data.memories.MemoryNarrationCache
import com.gpo.yoin.desktop.data.memories.MemoryProseLanguage
import com.gpo.yoin.desktop.data.memories.MemoryTitleKind
import com.gpo.yoin.desktop.data.memories.MemoryVoice
import com.gpo.yoin.desktop.data.memories.MemoryWriting
import com.gpo.yoin.desktop.data.memories.buildMemoryGrid
import com.gpo.yoin.desktop.data.memories.memoryLedgerItems
import com.gpo.yoin.desktop.data.memories.memoryLedgerStats
import com.gpo.yoin.desktop.data.memories.memoryTimelineRows
import com.gpo.yoin.desktop.data.memories.MemoryLedgerItem
import com.gpo.yoin.desktop.data.memories.MemoryTimelineRow
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.shared.memory.MemoryLedgerKind
import java.time.ZoneOffset
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Mac 0.8 WP16: Memories by Android's rules over the Mac's store — which albums become Memories (written about and at
 * least four songs), the pool's order and the deck's deal, what a card says (the title's precedence with your title over
 * the phone's AI title, the score's kind, the excerpt, Yoin's template words or the phone's Gemini narration when its key
 * is today's), the diary's rows, the title editor's outcomes and store rules; and the ledger's entries, items, timeline
 * and wall.
 */
class MemoriesTest {
    private val zone = ZoneOffset.UTC
    private val day = 86_400_000L
    private val now = 1_790_000_000_000L // 2026-09-21

    private val account = Account("nav", AccountKind.SUBSONIC, "Navidrome · demo", "http://x", "demo")
    private val other = Account("nav2", AccountKind.SUBSONIC, "Navidrome · Mika", "http://y", "mika")

    private fun track(album: String, n: Int, title: String = "Song $n") =
        TrackItem(DesktopTrack("$album-t$n", DesktopSource.SUBSONIC, title, "Kiri Ono", "Album $album", durationMs = 200_000), number = n, albumId = album)

    private fun detail(album: String, songs: Int) = TrackCollection(
        LibraryItem(album, ItemKind.ALBUM, DesktopSource.SUBSONIC, "Album $album", "Kiri Ono", coverRef = "cov-$album", year = 2021, songCount = songs),
        (1..songs).map { track(album, it) },
    )

    private fun rating(song: String, score: Float, at: Long = now - day, accountId: String = "nav") =
        LocalRating(accountId, "subsonic", song, score, 0, updatedAt = at)

    private fun play(album: String, n: Int, at: Long, accountId: String = "nav") =
        PlayRecord(TrackSnapshot("$album-t$n", DesktopSource.SUBSONIC, "Song $n", "Kiri Ono", "Album $album", album, null, "cov-$album"), accountId, at)

    private fun store(block: StoreData.() -> StoreData = { this }) =
        StoreData(accounts = listOf(account), activeAccountId = "nav").block()

    private fun ref(album: String, accountId: String = "nav") = MemoryAlbumRef(accountId, DesktopSource.SUBSONIC, album)

    @Test
    fun should_makeAMemory_when_anAlbumIsWrittenAboutAndHasFourSongs() {
        val d = store {
            copy(
                albumRatings = listOf(AlbumRatingRecord("nav", "subsonic", "rev", 0f, "Kept me company.", now - day, now - day)),
                localRatings = (1..3).map { rating("cov-t$it", 7f + it / 10f) },
                albumNotes = mapOf(
                    "subsonic:album:two" to listOf(Note(text = "one", accountId = "nav", createdAt = now), Note(text = "two", accountId = "nav", createdAt = now)),
                    "subsonic:album:short" to listOf(Note(text = "a", accountId = "nav", title = "Short EP"), Note(text = "b", accountId = "nav")),
                ),
                plays = listOf(play("played", 1, now)),
            )
        }
        assertTrue(MacMemories.candidate(d, ref("rev"), detail("rev", 8), null)!!.eligible, "a review")
        assertTrue(MacMemories.candidate(d, ref("cov"), detail("cov", 5), null)!!.eligible, "3 of 5 songs scored: 60 %")
        assertFalse(MacMemories.candidate(d, ref("cov"), detail("cov", 6), null)!!.eligible, "3 of 6: under 60 %")
        assertTrue(MacMemories.candidate(d, ref("two"), detail("two", 9), null)!!.eligible, "two notes")
        assertFalse(MacMemories.candidate(d, ref("short"), detail("short", 3), null)!!.eligible, "a three-song EP never is")
        assertTrue(MacMemories.candidate(d, ref("short"), null, null)!!.eligible, "songs unknown: the count doesn't block")
        assertFalse(MacMemories.candidate(d, ref("played"), detail("played", 9), null)!!.eligible, "plays alone aren't writing")
        // Seeds: reviewed albums first, then the most noted, then songs' and plays' albums.
        assertEquals(listOf("rev", "two", "short", "played"), MacMemories.seeds(d, "nav").map { it.albumId })
    }

    @Test
    fun should_orderThePoolAndDealDecksOfSix() {
        val d = store {
            copy(
                albumRatings = listOf(AlbumRatingRecord("nav", "subsonic", "a", 9f, "words", now, now)),
                albumNotes = mapOf("subsonic:album:b" to List(4) { Note(text = "n$it", accountId = "nav") }, "subsonic:album:c" to List(2) { Note(text = "n$it", accountId = "nav") }),
            )
        }
        val pool = MacMemories.pool(listOf("c", "b", "a").mapNotNull { MacMemories.candidate(d, ref(it), detail(it, 6), null) })
        assertEquals(listOf("a", "b", "c"), pool.map { it.ref.albumId }, "reviewed first, then more notes")
        val keys = (1..10).map { "k$it" }
        val first = MacMemories.deal(keys, emptySet(), Random(1), focus = "k7")
        assertEquals(6, first.size)
        assertEquals("k7", first.first())
        val next = MacMemories.deal(keys, first.toSet(), Random(1))
        assertEquals(keys.toSet() - first.toSet(), next.take(4).toSet(), "past the deck: the ones not shown come first")
    }

    @Test
    fun should_resolveTheCardAsAndroid_titleScoreExcerptDiary() {
        val d0 = store {
            copy(
                localRatings = listOf(rating("h-t2", 9.3f), rating("h-t1", 7.5f)),
                notes = mapOf(
                    "subsonic:h-t2" to listOf(
                        Note(id = "n2", atMs = 161_500, text = "The drum every time", accountId = "nav", createdAt = now - 2 * day),
                        Note(id = "n1", atMs = 74_000, text = "Lanterns come in", accountId = "nav", createdAt = now - 3 * day),
                    ),
                ),
                plays = listOf(play("h", 1, now - 5 * day), play("h", 2, now - day)),
                memoryCopies = listOf(MemoryCopyRecord("nav", "subsonic", "album", "h", "", "", 0L, "Lanterns over the harbor", "th")),
            )
        }
        val c = MacMemories.candidate(d0, ref("h"), detail("h", 4), null)!!
        val m = MacMemories.resolve(d0, c, null, now, zone, MemoryProseLanguage.EN)
        assertEquals("Lanterns over the harbor", m.title.text, "the phone's AI title")
        assertEquals(MemoryTitleKind.AI, m.title.kind)
        assertEquals(AlbumScoreKind.AVERAGE, m.scoreKind)
        assertEquals(8.4f, m.score!!, 0.001f)
        // No review: the first song note in album order, signed with the song and its anchor.
        val excerpt = m.excerpts.first()
        assertEquals("Lanterns come in", excerpt.text)
        assertEquals(MemoryExcerptKind.NOTE, excerpt.attribution.kind)
        assertEquals("Song 2 1:14", excerpt.attribution.detail)
        // Yoin's template words (no review): two notes over two days, nothing rated? (rated: the coverage step).
        assertEquals(MemoryVoice.paragraph(m.narration, m.question, MemoryProseLanguage.EN), m.paragraph)
        // The diary: rated or noted songs only, in album order; notes by their anchor.
        assertEquals(listOf("h-t1", "h-t2"), m.diaryTracks.map { it.track.trackId })
        assertEquals(listOf("n1", "n2"), m.diaryTracks[1].notes.map { it.noteId })
        assertEquals(2, m.plays)
        assertEquals(now - day, m.lastHeardAt)

        // Your own title lies over the AI's (and can be restored); your album score beats the songs' average.
        val d1 = d0.copy(
            albumMemoryTitles = listOf(AlbumTitleRecord("nav", "subsonic", "h", "Walk home", now)),
            albumRatings = listOf(AlbumRatingRecord("nav", "subsonic", "h", 9.1f, "Written for the walk home. Lanterns carry it.", now, now)),
        )
        val m1 = MacMemories.resolve(d1, MacMemories.candidate(d1, ref("h"), detail("h", 4), null)!!, null, now, zone, MemoryProseLanguage.EN)
        assertEquals("Walk home", m1.title.text)
        assertEquals(MemoryTitleKind.USER, m1.title.kind)
        assertTrue(m1.title.canRestoreGenerated)
        assertEquals(AlbumScoreKind.USER_RATING, m1.scoreKind)
        assertEquals(9.1f, m1.score)
        assertEquals("Written for the walk home. Lanterns carry it.", m1.excerpts.first().text, "whole sentences of the review")
        assertEquals(MemoryExcerptKind.REVIEW, m1.excerpts.first().attribution.kind)
        assertNull(m1.narration, "Yoin says nothing over a review")
        assertNull(m1.question)
        // Taking your title off: back to the AI's.
        assertEquals("Lanterns over the harbor", MacMemories.withUserTitle(m1, null).title.text)
        // No AI title: the album's name, and nothing to restore.
        val bare = MacMemories.resolve(d1.copy(memoryCopies = emptyList()), MacMemories.candidate(d1, ref("h"), detail("h", 4), null)!!, null, now, zone, MemoryProseLanguage.EN)
        assertFalse(bare.title.canRestoreGenerated)
        assertEquals("Album h", MacMemories.withUserTitle(bare, null).title.text)
        assertEquals(MemoryTitleKind.ALBUM, MacMemories.withUserTitle(bare, null).title.kind)
    }

    @Test
    fun should_showThePhonesNarration_onlyWhenItsKeyIsTodaysBrief() {
        val base = store {
            copy(
                albumRatings = listOf(AlbumRatingRecord("nav", "subsonic", "h", 8.5f, null, now - 10 * day, now - 10 * day)),
                plays = listOf(play("h", 1, now - 40 * day), play("h", 1, now - 2 * day)),
                albumNotes = mapOf("subsonic:album:h" to listOf(Note(text = "x", accountId = "nav", createdAt = now - day), Note(text = "y", accountId = "nav", createdAt = now - day))),
            )
        }
        val c = MacMemories.candidate(base, ref("h"), detail("h", 5), null)!!
        val template = MacMemories.resolve(base, c, null, now, zone, MemoryProseLanguage.EN)
        assertEquals("You gave it an 8.5. What earned it?", template.question, "Android's template ③ (an album score, no words)")
        // The brief Android hashes for this card, as the Mac builds it, keys the phone's line.
        val today = MemoryDates.localDate(now, zone)
        val input = com.gpo.yoin.desktop.data.memories.MemoryCopyInput(
            albumName = "Album h", aiTitle = null, review = null, reviewWrittenOn = null,
            notes = listOf(
                com.gpo.yoin.desktop.data.memories.MemoryCopyNote("x", today.minusDays(1)),
                com.gpo.yoin.desktop.data.memories.MemoryCopyNote("y", today.minusDays(1)),
            ),
            tracks = (1..5).map { com.gpo.yoin.desktop.data.memories.MemoryCopyTrack(it, "Song $it", null) },
            ratedTracks = 0, totalTracks = 5, albumScore = 8.5f,
            listening = com.gpo.yoin.desktop.data.memories.MemoryListening(2, today.minusDays(40), today.minusDays(2)),
        )
        val brief = MemoryVoice.narrationBrief(input, MemoryVoice.compose(input, today), today)!!
        val gemini = "[NARRATION]Two plays, forty days apart.[/NARRATION]\n[QUESTION]What brought you back?[/QUESTION]"
        val withLine = base.copy(memoryCopies = listOf(MemoryCopyRecord("nav", "subsonic", "album", "h", gemini, MemoryNarrationCache.key(brief), now)))
        val m = MacMemories.resolve(withLine, c, null, now, zone, MemoryProseLanguage.EN)
        assertEquals("Two plays, forty days apart.", m.narration)
        assertEquals("What brought you back?", m.question)
        // A stale key (the facts moved on): the template speaks, never the stale line.
        val stale = base.copy(memoryCopies = listOf(MemoryCopyRecord("nav", "subsonic", "album", "h", gemini, "narration-v2:1", now)))
        assertEquals(template.question, MacMemories.resolve(stale, c, null, now, zone, MemoryProseLanguage.EN).question)
        // Another account's card never shows Gemini's line (Android: the account in use only).
        assertEquals(template.question, MacMemories.resolve(withLine, c, "Mika", now, zone, MemoryProseLanguage.EN).question)
    }

    @Test
    fun should_editTitlesByAndroidsRules() {
        assertEquals(MacMemories.TitleEdit.Unchanged, MacMemories.titleEdit("  Walk home ", "Walk home", userTitleInUse = true))
        assertEquals(MacMemories.TitleEdit.Restore, MacMemories.titleEdit("   ", "Walk home", userTitleInUse = true))
        assertEquals(MacMemories.TitleEdit.Unchanged, MacMemories.titleEdit("", "", userTitleInUse = false), "the album's name stands in: empty is no edit")
        assertEquals(MacMemories.TitleEdit.Save("Ferry lights"), MacMemories.titleEdit(" Ferry lights ", "", userTitleInUse = false))
        assertEquals(80, MacMemories.oneLine("x".repeat(120)).length)
        assertEquals("a b", MacMemories.oneLine("a\nb"))

        val s = LocalStore(null).apply { update { it.copy(accounts = listOf(account), activeAccountId = "nav") } }
        s.setAlbumMemoryTitle("nav", "subsonic", "h", "  Walk home ", now = 10L)
        assertEquals(AlbumTitleRecord("nav", "subsonic", "h", "Walk home", 10L), s.data.value.albumMemoryTitle("nav", "subsonic", "h"))
        s.setAlbumMemoryTitle("nav", "subsonic", "h", "Walk home", now = 20L)
        assertEquals(10L, s.data.value.albumMemoryTitle("nav", "subsonic", "h")!!.updatedAt, "the same title writes nothing")
        s.setAlbumMemoryTitle("nav", "subsonic", "h", " ", now = 30L)
        assertNull(s.data.value.albumMemoryTitle("nav", "subsonic", "h"), "blank restores: the row goes")
    }

    @Test
    fun should_buildTheLedgerFromEveryAccount_inAndroidsIdsAndKinds() {
        val d = StoreData(
            accounts = listOf(account, other), activeAccountId = "nav",
            notes = mapOf("subsonic:h-t2" to listOf(Note(id = "sn", atMs = 74_000, text = "Lanterns", accountId = "nav", createdAt = now - day, title = "Paper Lanterns"))),
            albumNotes = mapOf("subsonic:album:lt" to listOf(Note(id = "an", text = "Tidepools", accountId = "nav2", createdAt = now - 40 * day, title = "Low Tide", artist = "Kiri Ono"))),
            localRatings = listOf(rating("h-t2", 9.3f, at = now - 2 * day), rating("gone", 5f, at = now, accountId = "removed"), rating("old", 6f, at = 0L)),
            albumRatings = listOf(AlbumRatingRecord("nav", "subsonic", "h", 8.7f, "Walk home", now - 3 * day, now - 3 * day)),
            albumMemoryTitles = listOf(AlbumTitleRecord("nav", "subsonic", "h", "Harbor at dusk", now - 4 * day)),
            plays = listOf(play("h", 2, now - day)),
        )
        val entries = MacMemoryLedger.entries(d, emptyMap())
        assertEquals(
            listOf("song-note:sn", "track-rating:nav|subsonic|h-t2", "album-rating:nav|subsonic|h", "review:nav|subsonic|h", "title:nav|subsonic|h", "album-note:an"),
            entries.map { it.id },
        )
        assertEquals("Album h", entries.first().album?.name, "a song's album from this Mac's plays")
        assertEquals("nav2", entries.last().profileId)
        assertEquals("Low Tide", entries.last().album?.name, "an album note names its album")
        assertEquals(MemoryLedgerKind.Title, entries[4].kind)
        val stats = memoryLedgerStats(entries)
        assertEquals(2, stats.albums)
        assertEquals(3, stats.writings) // a song note, a review, an album note
        assertEquals(1, stats.ratedTracks)
        val items = memoryLedgerItems(entries)
        val album = items.filterIsInstance<MemoryLedgerItem.Album>().first { it.album.albumId == "h" }
        assertEquals("Harbor at dusk", album.title)
        assertEquals(8.7f, album.score)
        assertEquals("Walk home", album.review)
        val rows = memoryTimelineRows(entries, MemoryDates.localDate(now, zone), zone)
        assertTrue(rows.first() is MemoryTimelineRow.Month)
        // Fewer than ten active days in 17 weeks: a cell a month.
        assertEquals(MemoryGridScale.Month, buildMemoryGrid(entries, MemoryDates.localDate(now, zone), zone).scale)
    }
    /**
     * YOI-95: a title you gave on the phone arrives by cloud sync (`album_title`, through the same adapter and domain
     * calls the sync runs) next to the phone's AI title (`memory_title`); every Mac surface shows yours: the Memories
     * card, and All Memories — also on a Timeline month that holds the album's later marks but not the title (the
     * owner's edited titles showed as the AI ones there).
     */
    @Test
    fun should_showYourSyncedTitleOverTheAiTitle_everywhere() = kotlinx.coroutines.runBlocking {
        val local = LocalStore(null)
        local.update {
            store {
                copy(
                    localRatings = listOf(rating("h-t2", 9.3f, at = now - day)),
                    notes = mapOf("subsonic:h-t2" to listOf(Note(id = "n1", atMs = 74_000, text = "Lanterns come in", accountId = "nav", createdAt = now - day))),
                    albumRatings = listOf(AlbumRatingRecord("nav", "subsonic", "h", 8.7f, "Walk home", now - day, now - day)),
                    plays = listOf(play("h", 1, now - 5 * day), play("h", 2, now - day)),
                )
            }
        }
        val domain = com.gpo.yoin.desktop.sync.MacSyncDomain(local)
        val ai = com.gpo.yoin.shared.sync.adapters.MemoryTitleSyncAdapter(domain)
        val titles = com.gpo.yoin.shared.sync.adapters.AlbumTitleSyncAdapter(domain)
        val key = com.gpo.yoin.shared.sync.SyncFormat.compositeKey("subsonic", "album", "h")
        ai.apply("nav", key, kotlinx.serialization.json.buildJsonObject { put("title", kotlinx.serialization.json.JsonPrimitive("Lanterns over the harbor")); put("titlePromptHash", kotlinx.serialization.json.JsonPrimitive("th")) }, now - 60 * day, null)
        // Your title, given two months before the album's latest marks.
        val titleAt = now - 50 * day
        titles.apply("nav", com.gpo.yoin.shared.sync.SyncFormat.compositeKey("subsonic", "h"), kotlinx.serialization.json.buildJsonObject { put("title", kotlinx.serialization.json.JsonPrimitive("Harbor at dusk")) }, titleAt, null)
        val d = local.data.value
        assertEquals("Harbor at dusk", d.albumMemoryTitle("nav", "subsonic", "h")?.title, "the synced title is kept")
        assertEquals("Lanterns over the harbor", d.memoryCopy("nav", "subsonic", "album", "h")?.title)

        // The Memories card.
        val m = MacMemories.resolve(d, MacMemories.candidate(d, ref("h"), detail("h", 4), null)!!, null, now, zone, MemoryProseLanguage.EN)
        assertEquals("Harbor at dusk", m.title.text)
        assertEquals(MemoryTitleKind.USER, m.title.kind)
        assertTrue(m.title.canRestoreGenerated)

        // All Memories: Cards / List (every entry) and the Timeline's latest month (the title isn't in it).
        val entries = MacMemoryLedger.entries(d, emptyMap())
        val item = memoryLedgerItems(entries).filterIsInstance<MemoryLedgerItem.Album>().single()
        assertEquals("Harbor at dusk", MacMemoryLedger.title(d, item.album, item.title))
        val latest = memoryTimelineRows(entries, MemoryDates.localDate(now, zone), zone).filterIsInstance<MemoryTimelineRow.Album>().first()
        assertNull(latest.item.title, "the month's card doesn't hold the title's entry")
        assertEquals("Harbor at dusk", MacMemoryLedger.title(d, latest.item.album, latest.item.title), "yet it shows your title, not the AI's")

        // Restored to Yoin's title on the phone (a synced delete): the AI title comes back.
        titles.delete("nav", com.gpo.yoin.shared.sync.SyncFormat.compositeKey("subsonic", "h"), titles.readAll("nav").single().projection.let { com.gpo.yoin.shared.sync.CanonicalJson.hash(it) })
        assertEquals("Lanterns over the harbor", MacMemoryLedger.title(local.data.value, latest.item.album, null))
    }
}
