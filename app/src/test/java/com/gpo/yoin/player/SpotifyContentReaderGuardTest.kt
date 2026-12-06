package com.gpo.yoin.player

import com.spotify.android.appremote.api.ContentApi
import com.spotify.protocol.client.CallResult
import com.spotify.protocol.types.ListItem
import com.spotify.protocol.types.ListItems
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.io.File
import java.lang.reflect.Modifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The no-playback guard, player side: Home's Made For You reads Spotify (its hub, Home's sections, the
 * radios, a playlist's songs) while the owner may be listening, and a read must never play, queue, skip or
 * pause. [SpotifyContentReader] holds only [SpotifyContentReads] — ContentApi's two reads — never the
 * SpotifyAppRemote, its PlayerApi or ContentApi.playContentItem.
 */
class SpotifyContentReaderGuardTest {

    private val forbiddenTypes = listOf(
        "com.spotify.android.appremote.api.SpotifyAppRemote",
        "com.spotify.android.appremote.api.PlayerApi",
        "com.spotify.android.appremote.api.ConnectApi",
        "com.spotify.android.appremote.api.UserApi",
        "com.spotify.android.appremote.api.ContentApi",
    )

    @Test
    fun should_holdOnlyTheReads_not_theRemoteOrItsPlayer() {
        val reader = SpotifyContentReader::class.java
        val types = reader.declaredFields.map { it.genericType.typeName } +
            reader.declaredConstructors.flatMap { constructor -> constructor.genericParameterTypes.map { it.typeName } }
        forbiddenTypes.forEach { forbidden ->
            assertTrue("SpotifyContentReader reaches $forbidden: $types", types.none { forbidden in it })
        }
        assertTrue(types.any { SpotifyContentReads::class.java.name in it })
    }

    @Test
    fun should_offerOnlyContentApisTwoReads() {
        val methods = SpotifyContentReads::class.java.declaredMethods
            .filter { Modifier.isPublic(it.modifiers) && !it.isSynthetic }
            .map { it.name }
            .toSet()
        assertEquals(setOf("childrenOf", "recommendedItems"), methods)
    }

    @Test
    fun should_neverCallPlayContentItem_when_readingThroughContentApi() {
        val api = mockk<ContentApi>()
        val children = mockk<CallResult<ListItems>>()
        val recommended = mockk<CallResult<ListItems>>()
        every { api.getChildrenOfItem(any(), any(), any()) } returns children
        every { api.getRecommendedContentItems(any()) } returns recommended

        val reads = api.readsOnly()
        val parent = ListItem("spotify:section:x", "spotify:section:x", null, "", "", false, true)
        assertTrue(reads.childrenOf(parent, 20, 0) === children)
        assertTrue(reads.recommendedItems("default") === recommended)

        verify(exactly = 0) { api.playContentItem(any()) }
        verify(exactly = 1) { api.getChildrenOfItem(parent, 20, 0) }
        verify(exactly = 1) { api.getRecommendedContentItems("default") }
    }

    /** The reader's source names nothing that plays: a later edit that reaches for the player fails here. */
    @Test
    fun should_nameNoPlaybackCall_inTheReadersSource() {
        val source = listOf(
            File("src/main/java/com/gpo/yoin/player/SpotifyContentReader.kt"),
            File("app/src/main/java/com/gpo/yoin/player/SpotifyContentReader.kt"),
        ).first { it.isFile }.readLines()
            // Its own comments may say what it doesn't do.
            .filterNot { it.trim().startsWith("*") || it.trim().startsWith("/*") || it.trim().startsWith("//") }
            .joinToString("\n")
        val forbidden = listOf(
            "playerApi", "PlayerApi", "playContentItem", "SpotifyAppRemote", "connectApi", "userApi",
            ".play(", ".queue(", ".skipNext(", ".skipPrevious(", ".pause(", ".resume(", ".seekTo(", ".skipToIndex(",
            ".setShuffle(", ".setRepeat(",
        )
        forbidden.forEach { call -> assertTrue("SpotifyContentReader.kt calls $call", call !in source) }
    }
}
