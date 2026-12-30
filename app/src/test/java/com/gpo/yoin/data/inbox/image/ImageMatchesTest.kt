package com.gpo.yoin.data.inbox.image

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.testutil.testTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** One song of a picture in several accounts: each has its own answer, and the song itself is the best of them. */
class ImageMatchesTest {

    private fun found(id: String, provider: String = MediaId.PROVIDER_SUBSONIC) =
        ImageMatch(ImageSong.FOUND, provider, id, "Night Ferry", "Kiri Ono")

    private val song = ImageSong("night ferry", "Night Ferry", "Kiri Ono", ImageSong.UNLOOKED)

    @Test
    fun should_beTheBestAnswer_when_accountsDiffer() {
        val asked = song.withAnswer("nav", ImageMatch.NONE)
        assertEquals(ImageSong.NOT_FOUND, asked.state)
        assertNull(asked.profileId)

        val both = asked.withAnswer("sp", found("s1", MediaId.PROVIDER_SPOTIFY))
        assertTrue(both.found)
        assertEquals("sp", both.profileId)
        assertEquals(ImageSong.NOT_FOUND, both.inAccount("nav").state)
        assertEquals("not asked", ImageSong.UNLOOKED, both.inAccount("am").state)
        assertEquals("s1", both.inAccount("sp").mediaId)
    }

    @Test
    fun should_stayTheOneItWas_when_anotherAccountHasItToo() {
        val both = song.withAnswer("sp", found("s1")).withAnswer("nav", found("n1"))
        assertEquals("sp", both.profileId)
        assertEquals("n1", both.inAccount("nav").mediaId)
    }

    @Test
    fun should_comeThroughStorage_andReadWhatWasStoredBefore() {
        val both = ImageSong.added("Night Ferry Kiri Ono", listOf(2, 2), listOf(ImageSpan(0, 0, 11), ImageSpan(1, 0, 8)))
            .withAnswer("sp", found("s1")).withAnswer("nav", ImageMatch.NONE)
        assertEquals(both, ImageSong.decode(ImageSong.encode(listOf(both))).single())

        // As the app kept it until now: no accounts of its own, no words.
        val old = """[{"key":"lemon","candidateTitle":"Lemon","candidateArtist":"米津玄師","state":"found","lines":[0],"profileId":"nav",
            "provider":"subsonic","mediaId":"l1","title":"Lemon","artist":"米津玄師","saved":true},
            {"key":"hand:subsonic:b1","candidateTitle":"Blue Rev","state":"found","profileId":"nav","provider":"subsonic","mediaId":"b1","fixed":true}]"""
        val (lemon, byHand) = ImageSong.decode(old)
        assertEquals(setOf("nav"), lemon.answers.keys)
        assertTrue(lemon.inAccount("nav").saved)
        assertFalse(lemon.byHand)
        assertTrue(byHand.byHand)
    }

    @Test
    fun should_notBeInTheLibrary_when_theMatchBecomesAnotherSong() {
        val kept = song.withAnswer("nav", found("n1").copy(saved = true)).withAnswer("sp", found("s1"))

        val other = kept.corrected("nav", testTrack(id = MediaId.subsonic("n2"), title = "Night Ferry (Live)", artist = "Kiri Ono"))
        assertFalse(other.inAccount("nav").saved)
        assertEquals("n2", other.inAccount("nav").mediaId)
        assertEquals("asked again, for this song", ImageSong.UNLOOKED, other.inAccount("sp").state)

        // The same one said yes to: still there.
        assertTrue(kept.corrected("nav", testTrack(id = MediaId.subsonic("n1"), title = "Night Ferry", artist = "Kiri Ono")).inAccount("nav").saved)
    }

    @Test
    fun should_haveTheArtistInItsKey_when_wordsAreAdded() {
        assertFalse(ImageSong.added("花火 aiko").key == ImageSong.added("花火 三浦大知").key)
        assertEquals(ImageSong.added("Blue Rev").key, ImageSong.added(" blue   rev ").key)
    }
}
