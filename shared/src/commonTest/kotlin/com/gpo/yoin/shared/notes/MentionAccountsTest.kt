package com.gpo.yoin.shared.notes

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** YOI-94: a mention picked from another account's library names that account (`acc`) and resolves to it. */
class MentionAccountsTest {

    private val home = MentionAccountRef("p-home", "subsonic", "s-home")
    private val studio = MentionAccountRef("p-studio", "subsonic", "s-studio")
    private val spotify = MentionAccountRef("p-spotify", "spotify", null)

    private fun track(provider: String, id: String, account: String? = null) =
        NoteMention(MentionKind.Track, provider, id, "Andromeda", "Weyes Blood", "Titanic Rising", account)

    @Test
    fun should_writeAndReadTheAccount_afterTheNames() {
        val mention = track("subsonic", "tr-1", account = "s-studio")
        val link = NoteMarkup.serializeMention(mention)

        assertEquals("[@Andromeda](yoin:track/subsonic:tr-1?a=Weyes%20Blood&al=Titanic%20Rising&acc=s-studio)", link)
        assertEquals(listOf(mention), NoteMarkup.mentions(link))
        assertEquals(link, NoteMarkup.serialize(NoteMarkup.parse(link)))
    }

    @Test
    fun should_writeTheAccountAlone_when_theMentionHasNoNames() {
        val artist = NoteMention(MentionKind.Artist, "subsonic", "ar 1", "苏打绿", account = "sync/1 2")
        val link = NoteMarkup.serializeMention(artist)

        assertEquals("[@苏打绿](yoin:artist/subsonic:ar%201?acc=sync%2F1%202)", link)
        assertEquals("sync/1 2", NoteMarkup.mentions(link).single().account)
    }

    @Test
    fun should_readOldMentionsAsBefore_withNoAccount() {
        val old = "像 [@Andromeda](yoin:track/applemusic:1445555555?a=Weyes%20Blood&al=Titanic%20Rising) 那样"
        val mention = NoteMarkup.mentions(old).single()

        assertNull(mention.account)
        assertEquals(old, NoteMarkup.serialize(NoteMarkup.parse(old)))
    }

    @Test
    fun should_readABlankAccountAsNone() {
        assertNull(NoteMarkup.mentions("[@X](yoin:track/subsonic:1?acc=%20&a=A)").single().account)
        assertNull(NoteMarkup.mentions("[@X](yoin:track/subsonic:1?acc=)").single().account)
    }

    @Test
    fun should_keepTheNamesAndDropTheAccount_when_aTransferPointsTheMentionAtAnotherAccount() {
        val text = "听 " + NoteMarkup.serializeMention(track("subsonic", "tr-1", account = "s-home"))
        val moved = NoteMarkup.rewriteMentions(
            text,
            mapOf(MentionRef(MentionKind.Track, "subsonic", "tr-1") to MentionRef(MentionKind.Track, "spotify", "sp-1")),
        )

        val mention = NoteMarkup.mentions(moved).single()
        assertEquals("spotify", mention.provider)
        assertEquals("sp-1", mention.id)
        assertNull(mention.account)
        assertEquals("Weyes Blood", mention.artist)
        // mapped onto itself: the text stays exactly as written, account and all
        val same = MentionRef(MentionKind.Track, "subsonic", "tr-1")
        assertEquals(text, NoteMarkup.rewriteMentions(text, mapOf(same to same)))
    }

    @Test
    fun should_trustTheId_when_theMentionNamesThisAccountOrNone() {
        assertTrue(MentionAccounts.idFits(track("subsonic", "tr-1", "s-home"), home))
        assertTrue(MentionAccounts.idFits(track("subsonic", "tr-1"), home))
        assertFalse(MentionAccounts.idFits(track("subsonic", "tr-1", "s-studio"), home))
        assertFalse(MentionAccounts.idFits(track("spotify", "sp-1"), home))
    }

    @Test
    fun should_trustAGlobalId_onAnyAccountOfItsService() {
        val otherSpotify = MentionAccountRef("p-2", "spotify", "sync-2")
        assertTrue(MentionAccounts.idFits(track("spotify", "sp-1", "sync-1"), otherSpotify))
        assertTrue(MentionAccounts.idFits(track("applemusic", "1445", "sync-1"), MentionAccountRef("p", "applemusic", "sync-2")))
        assertFalse(MentionAccounts.idFits(track("applemusic", "library:l.x", "sync-1"), MentionAccountRef("p", "applemusic", "sync-2")))
    }

    @Test
    fun should_findTheAccountTheMentionNames_amongTheOthers() {
        val others = listOf(home, studio, spotify)

        assertEquals(studio, MentionAccounts.owner(track("subsonic", "tr-1", "s-studio"), others))
        // an old Subsonic mention could be any server's: no owner
        assertNull(MentionAccounts.owner(track("subsonic", "tr-1"), others))
        // a key no account here has
        assertNull(MentionAccounts.owner(track("subsonic", "tr-1", "s-gone"), others))
        // a global id: any account of its service
        assertEquals(spotify, MentionAccounts.owner(track("spotify", "sp-1"), others))
        assertEquals(spotify, MentionAccounts.owner(track("spotify", "sp-1", "sync-elsewhere"), others))
    }
}
