package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * Home's Made For You on Apple Music (Android `AppleMusicPlaylistReader.madeForYou`): the personal mixes (`pl.pm-…`)
 * in `/v1/me/recommendations`, in order and once each; a mix listed bare is read from the catalog; read again only after
 * ten minutes. Nothing here reaches Apple: a fake transport answers.
 */
class AppleMadeForYouTest {
    private object Tokens : AppleMusicTokenSource {
        override suspend fun developerToken() = "dev"
        override suspend fun userToken() = "user"
    }

    private class FakeApi : AppleMusicTransport {
        val calls = mutableListOf<String>()
        override suspend fun send(method: String, path: String, developerToken: String, userToken: String): AppleMusicReply {
            calls += path
            return when {
                path == "/v1/me/storefront" -> AppleMusicReply(200, """{"data":[{"id":"jp","type":"storefronts"}]}""")
                path.startsWith("/v1/me/recommendations") -> AppleMusicReply(
                    200,
                    """{"data":[
                      {"id":"6-27s5hU6azhJY","type":"personal-recommendation","relationships":{"contents":{"data":[
                        {"id":"pl.pm-favourites","type":"playlists","attributes":{"name":"Favourites Mix","curatorName":"Apple Music",
                          "artwork":{"url":"https://is1.mzstatic.com/a/{w}x{h}bb.jpg"}}},
                        {"id":"pl.u-friend","type":"playlists","attributes":{"name":"A friend's list"}},
                        {"id":"1440","type":"albums","attributes":{"name":"An album"}}
                      ]}}},
                      {"id":"6-other","type":"personal-recommendation","relationships":{"contents":{"data":[
                        {"id":"pl.pm-chill","type":"playlists"},
                        {"id":"pl.pm-favourites","type":"playlists","attributes":{"name":"Favourites Mix"}}
                      ]}}}
                    ]}""",
                )
                path.startsWith("/v1/catalog/jp/playlists?ids=pl.pm-chill") -> AppleMusicReply(
                    200,
                    """{"data":[{"id":"pl.pm-chill","type":"playlists","attributes":{"name":"Chill Mix","curatorName":"Apple Music"}}]}""",
                )
                else -> AppleMusicReply(500, "")
            }
        }
    }

    @Test
    fun personalMixesInOrderOnceEachWithBareOnesReadFromTheCatalog() = runBlocking<Unit> {
        val api = FakeApi()
        var now = 0L
        val am = AppleMusicLibrary(Tokens, transport = api, nowMs = { now })
        val mixes = am.madeForYou()
        assertEquals(listOf("pl.pm-favourites", "pl.pm-chill"), mixes.map { it.id })
        assertEquals(listOf("Favourites Mix", "Chill Mix"), mixes.map { it.title })
        assertTrue(mixes.all { it.kind == ItemKind.PLAYLIST && it.source == com.gpo.yoin.desktop.player.DesktopSource.APPLE_MUSIC })
        assertEquals("Apple Music", mixes.first().subtitle)
        val reads = api.calls.count { it.startsWith("/v1/me/recommendations") }
        now = 9 * 60_000L
        am.madeForYou()
        assertEquals(reads, api.calls.count { it.startsWith("/v1/me/recommendations") }, "fresh for ten minutes")
        now = 11 * 60_000L
        am.madeForYou()
        assertEquals(reads + 1, api.calls.count { it.startsWith("/v1/me/recommendations") }, "read again after ten minutes")
    }
}
