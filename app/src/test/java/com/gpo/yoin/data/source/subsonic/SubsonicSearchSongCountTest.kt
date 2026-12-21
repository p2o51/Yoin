package com.gpo.yoin.data.source.subsonic

import com.gpo.yoin.data.remote.ServerCredentials
import com.gpo.yoin.data.remote.SubsonicApi
import com.gpo.yoin.data.remote.SubsonicResponse
import com.gpo.yoin.data.remote.SubsonicResponseBody
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** search3's songCount: asked for only by searchSongs (the Inbox's artist-alone search); every other search leaves it out. */
class SubsonicSearchSongCountTest {

    /** The (query, artistCount, albumCount, songCount) of each search3 call. */
    private val calls = mutableListOf<List<Any?>>()

    private val source = SubsonicMusicSource(
        credentials = ServerCredentials("https://music.example", "51", "secret"),
        apiFactory = {
            Proxy.newProxyInstance(
                SubsonicApi::class.java.classLoader,
                arrayOf(SubsonicApi::class.java),
                InvocationHandler { _, method, args ->
                    check(method.name == "search3") { "unexpected call: ${method.name}" }
                    // The last argument is the coroutine's continuation.
                    calls += args.dropLast(1)
                    SubsonicResponse(SubsonicResponseBody(status = "ok"))
                },
            ) as SubsonicApi
        },
    )

    @Test
    fun should_askForTheSongCount_only_when_searchingSongs() = runTest {
        source.library().search("潘多拉")
        source.library().searchSongs("JUSF周存", 25)
        source.library().searchLibrary("JUSF")
        assertEquals(
            listOf(
                listOf("潘多拉", null, null, null),
                listOf("JUSF周存", null, null, 25),
                listOf("JUSF", null, null, null),
            ),
            calls,
        )
    }
}
