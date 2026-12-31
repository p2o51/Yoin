package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.data.FakeAppleMusicApi.Companion.ALBUM
import com.gpo.yoin.desktop.data.FakeAppleMusicApi.Companion.LIBRARY_ALBUM
import com.gpo.yoin.desktop.data.FakeAppleMusicApi.Companion.POST
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking

/** A whole album into the Apple Music library (Android `AppleMusicAlbumSaveTest`, YOI-242), against a fake API only. */
class AppleMusicAlbumSaveTest {
    private fun library(api: FakeAppleMusicApi) =
        AppleMusicLibrary(FakeAppleTokens, transport = api, albumConfirmDelaysMs = listOf(0, 0, 0), retryDelaysMs = emptyList())

    @Test
    fun oneRequestPutsTheWholeAlbumIn_andOnlyTheLibrarysAnswerCounts() = runBlocking<Unit> {
        val api = FakeAppleMusicApi(landsAfterChecks = 1)
        val am = library(api)
        assertEquals(LibraryMembership.NOT_ADDED, am.albumInLibrary(ALBUM).membership)
        val answer = am.saveAlbum(ALBUM)
        assertEquals(LibraryMembership.ADDED, answer.membership)
        assertEquals(setOf("11", "12", "13"), answer.songs)
        assertEquals(listOf(POST), api.posts)
        // There already: nothing is sent.
        assertEquals(LibraryMembership.ADDED, am.saveAlbum(ALBUM).membership)
        assertEquals(1, api.posts.size)
    }

    @Test
    fun anAlbumPartlyThereIsNotInTheLibrary_andTheRestCanBePutIn() = runBlocking<Unit> {
        val api = FakeAppleMusicApi(inLibrary = setOf("12"))
        val am = library(api)
        assertEquals(AlbumInLibrary(LibraryMembership.NOT_ADDED, setOf("12")), am.albumInLibrary(ALBUM))
        assertEquals(LibraryMembership.ADDED, am.saveAlbum(ALBUM).membership)
        assertEquals(listOf(POST), api.posts)
    }

    @Test
    fun songsAppleDoesNotOfferYetDoNotKeepAnAlbumFromBeingWhole() = runBlocking<Unit> {
        val api = FakeAppleMusicApi(unreleased = setOf("13"), inLibrary = setOf("11", "12"))
        assertEquals(LibraryMembership.ADDED, library(api).albumInLibrary(ALBUM).membership)
    }

    @Test
    fun acceptedAndNeverThere_isAFailure_andASecondTryIsNotSent() = runBlocking<Unit> {
        val api = FakeAppleMusicApi(landsAfterChecks = Int.MAX_VALUE)
        val am = library(api)
        assertFailsWith<LibraryAddUnconfirmedException> { am.saveAlbum(ALBUM) }
        assertFailsWith<LibraryException> { am.saveAlbum(ALBUM) }
        assertEquals(1, api.posts.size)
    }

    @Test
    fun refused_isAFailure() = runBlocking<Unit> {
        val api = FakeAppleMusicApi().apply { addStatus = 403 }
        assertEquals(LibraryException.Reason.SIGN_IN_AGAIN, assertFailsWith<LibraryException> { library(api).saveAlbum(ALBUM) }.reason)
    }

    @Test
    fun acceptedAndTheLibraryCannotBeAsked_isPending() = runBlocking<Unit> {
        val api = FakeAppleMusicApi()
        val am = AppleMusicLibrary(
            FakeAppleTokens,
            transport = { method, path, dev, user -> api.send(method, path, dev, user).also { if (method == "POST") api.offline = true } },
            albumConfirmDelaysMs = listOf(0, 0), retryDelaysMs = emptyList(),
        )
        assertEquals(LibraryMembership.PENDING, am.saveAlbum(ALBUM).membership)
    }

    @Test
    fun twoAtOnceSendOneRequest() = runBlocking<Unit> {
        val api = FakeAppleMusicApi()
        val am = library(api)
        val answers = List(2) { async { am.saveAlbum(ALBUM).membership } }.awaitAll()
        assertEquals(listOf(LibraryMembership.ADDED, LibraryMembership.ADDED), answers)
        assertEquals(1, api.posts.size)
    }

    @Test
    fun aLibraryAlbumIsAskedAsTheCatalogAlbumItStandsFor_andHasItsPage() = runBlocking<Unit> {
        val api = FakeAppleMusicApi(inLibrary = setOf("11"))
        val am = library(api)
        assertNull(am.webService(ItemKind.ALBUM, LIBRARY_ALBUM), "not known yet")
        assertEquals(LibraryMembership.NOT_ADDED, am.albumInLibrary(LIBRARY_ALBUM).membership)
        assertEquals(WebService.APPLE_MUSIC, am.webService(ItemKind.ALBUM, LIBRARY_ALBUM))
        assertEquals("https://music.apple.com/jp/album/$ALBUM", am.webUrl(ItemKind.ALBUM, LIBRARY_ALBUM))
        assertEquals(LibraryMembership.ADDED, am.saveAlbum(LIBRARY_ALBUM).membership)
        assertEquals(listOf(POST), api.posts)
    }

    @Test
    fun anImportedAlbumIsInTheLibrary_andHasNoPage() = runBlocking<Unit> {
        val api = FakeAppleMusicApi(inLibrary = setOf("11")).apply { imported = true }
        val am = library(api)
        assertEquals(LibraryMembership.ADDED, am.albumInLibrary(LIBRARY_ALBUM).membership)
        assertEquals(LibraryMembership.ADDED, am.saveAlbum(LIBRARY_ALBUM).membership)
        assertNull(am.webService(ItemKind.ALBUM, LIBRARY_ALBUM))
        assertEquals(emptyList(), api.posts)
    }
}
