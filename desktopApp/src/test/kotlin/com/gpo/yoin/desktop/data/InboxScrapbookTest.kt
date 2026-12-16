package com.gpo.yoin.desktop.data

import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.pages.ScrapSegment
import com.gpo.yoin.desktop.pages.inboxDays
import com.gpo.yoin.desktop.pages.scrapItemIndex
import com.gpo.yoin.desktop.pages.scrapLaneCount
import com.gpo.yoin.desktop.pages.scrapLanes
import com.gpo.yoin.desktop.pages.scrapLean
import com.gpo.yoin.desktop.pages.scrapSegments
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.time.ZoneOffset
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * The Inbox as a scrapbook (YOI-97) on desktop: days, leans, lanes and the opened piece's place; pictures copied into
 * Yoin's folder (kept as they came, or made smaller), told apart as screenshots or photos, one entry per picture, counted
 * against the free Inbox's ten and swept once no entry keeps them.
 */
class InboxScrapbookTest {
    private val now = 1_800_000_000_000L
    private val day = 24 * 60 * 60 * 1000L

    private fun song(title: String, at: Long = now) = InboxEntryRecord(kind = InboxEntries.KIND_SONG, title = title, artist = "Kiri Ono", addedAt = at)

    private fun png(w: Int, h: Int): ByteArray = encode(w, h, "png")

    private fun encode(w: Int, h: Int, format: String): ByteArray {
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = Color(0x6750A4)
        g.fillRect(0, 0, w, h)
        g.color = Color.WHITE
        g.fillRect(w / 4, h / 4, w / 2, h / 8)
        g.dispose()
        return ByteArrayOutputStream().also { ImageIO.write(img, format, it) }.toByteArray()
    }

    private fun dir(): Path = Files.createTempDirectory("inbox-images")

    @Test
    fun should_groupEntriesByTheDayTheyWereListed_newestDayFirst() {
        val a = song("A", now).copy(listedAt = now)
        val b = song("B", now).copy(listedAt = now - 60_000)
        val c = song("C", now).copy(listedAt = now - day)
        val d = song("D", now).copy(listedAt = now - 3 * day)
        val days = inboxDays(listOf(a, b, c, d), ZoneOffset.UTC)
        assertEquals(listOf(listOf("A", "B"), listOf("C"), listOf("D")), days.map { it.entries.map(InboxEntryRecord::title) })
        assertTrue(days.zipWithNext().all { (x, y) -> x.key > y.key })
    }

    @Test
    fun should_leanEachPieceTheSameWay_withinItsLimits_andNeverTuckTheFirst() {
        repeat(200) { i ->
            val id = "entry-$i"
            val lean = scrapLean(id, first = false)
            assertEquals(lean, scrapLean(id, first = false), "the same piece leans the same way")
            assertTrue(abs(lean.tilt) <= 1.65f + 1e-4f)
            assertTrue(lean.tuck in 0.dp..10.dp)
            assertEquals(0.dp, scrapLean(id, first = true).tuck)
        }
        val taped = (0 until 300).count { scrapLean("e$it", false).tape }
        assertTrue(taped in 150..250, "about two in three are taped ($taped)")
    }

    @Test
    fun should_layPiecesInLanes_atLeast210Wide_theShortestLaneFirst() {
        assertEquals(2, scrapLaneCount(300.dp))
        assertEquals(2, scrapLaneCount(430.dp))
        assertEquals(5, scrapLaneCount(1200.dp))
        assertEquals(listOf(listOf(0, 3), listOf(1), listOf(2)), scrapLanes(listOf(100f, 300f, 300f, 50f), 3))
        assertEquals(listOf(listOf(0, 2), listOf(1, 3)), scrapLanes(listOf(10f, 10f, 10f, 10f), 2))
    }

    @Test
    fun should_spanTheOpenedPieceAcrossItsDay_andFindItsPlaceInTheList() {
        val list = (0 until 5).map { song("S$it").copy(id = "s$it") }
        assertEquals(listOf(ScrapSegment.Lanes(list)), scrapSegments(list, null))
        val cut = scrapSegments(list, "s2")
        assertEquals(3, cut.size)
        assertEquals(listOf("s0", "s1"), (cut[0] as ScrapSegment.Lanes).entries.map { it.id })
        assertEquals("s2", (cut[1] as ScrapSegment.Opened).entry.id)
        assertEquals(listOf("s3", "s4"), (cut[2] as ScrapSegment.Lanes).entries.map { it.id })
        assertEquals(listOf(ScrapSegment.Opened(list[0]), ScrapSegment.Lanes(list.drop(1))), scrapSegments(list, "s0"))

        val old = song("Old").copy(id = "old", listedAt = now - 2 * day)
        val days = inboxDays(list.map { it.copy(listedAt = now) } + old, ZoneOffset.UTC)
        // drop area, today's header, today's lanes, the old day's header, then the opened one.
        assertEquals(4, scrapItemIndex(days, "old"))
        // drop area, today's header, s0 and s1 in lanes, then s2.
        assertEquals(3, scrapItemIndex(days, "s2"))
        assertEquals(null, scrapItemIndex(days, "nope"))
    }

    @Test
    fun should_keepASmallPicture_asItCame_andTellAScreenshot_byItsNameOrShape() {
        val files = InboxImageFiles(dir())
        val bytes = png(400, 300)
        val kept = assertIs<InboxImageFiles.Imported.Kept>(files.importBytes(bytes, "Screenshot 2026-12-16 at 10.02.11.png", InboxEntries.ORIGIN_PICKED, now))
        val image = kept.entry.image!!
        assertEquals(InboxEntries.KIND_IMAGE, kept.entry.kind)
        assertEquals(InboxEntries.ORIGIN_PICKED, kept.entry.origin)
        assertTrue(image.screenshot, "named a screenshot")
        assertEquals(400 to 300, image.width to image.height)
        assertTrue(image.fileUrl.endsWith(".png"))
        assertTrue(Files.readAllBytes(Path.of(URI(image.fileUrl))).contentEquals(bytes), "kept as it came")
        assertTrue(kept.entry.isImage)
        assertFalse(kept.entry.matchable, "a picture isn't looked for itself")

        val photo = assertIs<InboxImageFiles.Imported.Kept>(files.importBytes(encode(400, 300, "jpg"), "IMG_2041.jpg", InboxEntries.ORIGIN_PICKED, now))
        assertFalse(photo.entry.image!!.screenshot)
        val tall = assertIs<InboxImageFiles.Imported.Kept>(files.importBytes(png(300, 700), null, InboxEntries.ORIGIN_PASTED, now))
        assertTrue(tall.entry.image!!.screenshot, "a tall PNG")
        assertTrue(InboxImageFiles.looksLikeScreenshot("截屏2026-12-16 10.02.png", "png", 10, 10))
        assertEquals(1.35f, tall.entry.image!!.aspect, "a long screenshot shows its top")
    }

    @Test
    fun should_makeALargePictureSmaller_andRefuseWhatIsntOne() {
        val files = InboxImageFiles(dir())
        val kept = assertIs<InboxImageFiles.Imported.Kept>(files.importBytes(png(3200, 2000), "big.png", InboxEntries.ORIGIN_PICKED, now))
        val image = kept.entry.image!!
        assertEquals(InboxImageFiles.MAX_WIDTH, image.width)
        assertEquals(1000, image.height)
        val stored = ImageIO.read(Path.of(URI(image.fileUrl)).toFile())
        assertEquals(1600, stored.width)

        assertIs<InboxImageFiles.Imported.NotImage>(files.importBytes("not a picture".toByteArray(), "notes.png", InboxEntries.ORIGIN_PICKED, now))
        assertIs<InboxImageFiles.Imported.Failed>(InboxImageFiles(null).importBytes(png(10, 10), null, InboxEntries.ORIGIN_PICKED, now))
        assertTrue(InboxImageFiles.isImageName("a.JPEG"))
        // HEIC: refused where nothing converts it (Windows), turned into a JPEG where something does (ImageIO on a Mac).
        assertTrue(InboxImageFiles.isImageName("a.heic"))
        val work = dir()
        val heic = work.resolve("IMG_0001.HEIC").also { java.nio.file.Files.write(it, "not really heic".toByteArray()) }
        assertIs<InboxImageFiles.Imported.Unsupported>(files.import(heic, InboxEntries.ORIGIN_PICKED, now))
        val converting = InboxImageFiles(work.resolve("converted")) { _, to -> java.nio.file.Files.write(to, png(40, 30)); true }
        val converted = assertIs<InboxImageFiles.Imported.Kept>(converting.import(heic, InboxEntries.ORIGIN_PICKED, now))
        assertEquals(40, converted.entry.image!!.width)
    }

    @Test
    fun should_countAPastedPictureAsAScreenshot_and_keepTheRuleForFiles() {
        val files = InboxImageFiles(Files.createTempDirectory("pasted"))
        val wide = png(1600, 1000)
        val pasted = assertIs<InboxImageFiles.Imported.Kept>(files.importBytes(wide, null, InboxEntries.ORIGIN_PASTED, 0L))
        assertTrue(pasted.entry.image!!.screenshot)
        val picked = assertIs<InboxImageFiles.Imported.Kept>(files.importBytes(wide, "IMG_1.png", InboxEntries.ORIGIN_PICKED, 0L))
        assertFalse(picked.entry.image!!.screenshot)
    }

    @Test
    fun should_keepOnePicture_once_andCountPicturesAgainstTheFreeInbox() {
        val files = InboxImageFiles(dir())
        val bytes = png(200, 200)
        val first = (files.importBytes(bytes, "a.png", InboxEntries.ORIGIN_PICKED, now) as InboxImageFiles.Imported.Kept).entry
        val again = (files.importBytes(bytes, "a copy.png", InboxEntries.ORIGIN_PASTED, now + 5) as InboxImageFiles.Imported.Kept).entry
        assertEquals(first.dedupeKey, again.dedupeKey)
        val (one, _) = InboxEntries.add(emptyList(), first, now)
        val (still, add) = InboxEntries.add(one, again, now + 5)
        assertTrue(add.wasListed)
        assertEquals(first.image!!.fileUrl, still.single().image!!.fileUrl, "the copy kept first stays")

        var list = still
        repeat(10) { i -> list = InboxEntries.add(list, song("Song $i"), now + 10 + i, limit = InboxEntries.FREE_LIMIT).first }
        assertEquals(InboxEntries.FREE_LIMIT, InboxEntries.listed(list).size)
        assertTrue(list.none { it.isImage }, "the picture was the oldest of eleven")
    }

    @Test
    fun should_sweepPicturesNoEntryKeeps_onceTheUndoHasHadItsTime() {
        val dir = dir()
        val files = InboxImageFiles(dir)
        val kept = (files.importBytes(png(50, 50), "a.png", InboxEntries.ORIGIN_PICKED, now) as InboxImageFiles.Imported.Kept).entry.image!!.fileUrl
        val gone = (files.importBytes(png(60, 60), "b.png", InboxEntries.ORIGIN_PICKED, now) as InboxImageFiles.Imported.Kept).entry.image!!.fileUrl
        files.sweep(setOf(kept), System.currentTimeMillis())
        assertTrue(files.exists(gone), "not before the grace")
        files.sweep(setOf(kept), System.currentTimeMillis() + InboxImageFiles.GRACE_MS + 1_000)
        assertTrue(files.exists(kept))
        assertFalse(files.exists(gone))
    }

    @Test
    fun should_readOldStores_withoutPictures_andKeepAPicturesSongs() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val old = json.decodeFromString(InboxEntryRecord.serializer(), """{"kind":"song","title":"A","artist":"B","addedAt":1}""")
        assertEquals(null, old.image)
        val song = InboxImageSongRecord("nav", com.gpo.yoin.desktop.player.DesktopSource.SUBSONIC, "t1", "Night Ferry", "Kiri Ono")
        val e = InboxEntryRecord(
            kind = InboxEntries.KIND_IMAGE, title = "", artist = "", addedAt = now,
            image = InboxImageRecord("file:/tmp/a.png", 10, 20, "abc", songs = listOf(song)),
        )
        val back = json.decodeFromString(InboxEntryRecord.serializer(), json.encodeToString(InboxEntryRecord.serializer(), e))
        assertEquals(e, back)
        assertEquals("nav:t1", back.image!!.songs.single().key)
        assertNotEquals(e.dedupeKey, e.copy(image = e.image!!.copy(contentHash = "other")).dedupeKey)
    }
}
