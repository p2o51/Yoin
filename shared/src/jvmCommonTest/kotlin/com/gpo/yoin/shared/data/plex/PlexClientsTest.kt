package com.gpo.yoin.shared.data.plex

import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.net.InetAddress
import java.net.UnknownHostException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PlexClientsTest {
    private val noDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> = throw UnknownHostException(hostname)
    }

    @Test
    fun should_useTheAddressInTheName_when_theRouterDropsItFromDns() {
        val found = PlexDirectDns(noDns).lookup("192-168-0-2.0123abc.plex.direct").single()
        assertEquals("192.168.0.2", found.hostAddress)
    }

    @Test
    fun should_askTheSystem_when_theNameIsNotAnAddress() {
        val dns = PlexDirectDns(noDns)
        listOf(
            "plex.tv",
            "192-168-0-2.0123abc.plex.direct.example.com",
            "192-168-0-2.0123abc.example.direct",
            "192-168-0-2.plex.direct",
            "192-168-0-256.0123abc.plex.direct",
            "192-168-0-02.0123abc.plex.direct",
            "2001-db8--1.0123abc.plex.direct",
        ).forEach { host -> assertFailsWith<UnknownHostException>(host) { dns.lookup(host) } }
    }

    @Test
    fun should_goThroughTheAppsClient_and_notFollowARedirect() = runBlocking {
        val asked = mutableListOf<String>()
        val okHttp = OkHttpClient.Builder().addInterceptor { chain ->
            asked += chain.request().url.encodedPath
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(302).message("Found")
                .header("Location", "https://elsewhere.example/").body("".toResponseBody()).build()
        }.build()
        val connection = PlexConnection(PlexFixtures.HOME, PlexConnectionKind.LOCAL)
        val client = PlexClients(PlexFixtures.identity, okHttp).client(PlexFixtures.server(connection), connection)

        val error = assertFailsWith<PlexException> { client.libraries() }

        assertEquals(302, error.httpStatus)
        assertEquals(listOf("/library/sections/all"), asked)
    }
}
