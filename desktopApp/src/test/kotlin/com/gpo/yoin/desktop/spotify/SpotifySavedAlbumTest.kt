package com.gpo.yoin.desktop.spotify

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Library's Spotify albums wear the Explicit E from the songs `/me/albums` carries (Android `contentRating`). */
class SpotifySavedAlbumTest {
    private fun saved(vararg explicit: Boolean?) = JSON.decodeFromString(
        SpotifySavedAlbum.serializer(),
        """{"added_at":"2026-12-01T10:00:00Z","album":{"id":"a1","name":"Night Ferry","artists":[{"id":"ar1","name":"Kiri Ono"}],
            "images":[],"total_tracks":${explicit.size},"tracks":{"items":[${explicit.mapIndexed { i, e ->
            """{"id":"t$i","name":"Song $i","uri":"spotify:track:t$i"${e?.let { ",\"explicit\":$it" } ?: ""}}"""
        }.joinToString(",")}],"total":${explicit.size}}}}""",
    )

    @Test
    fun anAlbumIsExplicitAsSoonAsOneOfItsSongsIs() {
        val item = SpotifyMapper.savedAlbum(saved(false, true, null))!!
        assertTrue(item.explicit)
        assertEquals("2026-12-01T10:00:00Z", item.addedAt)
        assertEquals("Night Ferry", item.title)
    }

    @Test
    fun cleanOrUnmarkedSongsLeaveItUnmarked() {
        assertFalse(SpotifyMapper.savedAlbum(saved(false, false))!!.explicit)
        assertFalse(SpotifyMapper.savedAlbum(saved(null))!!.explicit)
        assertFalse(SpotifyMapper.savedAlbum(saved())!!.explicit)
    }
}
