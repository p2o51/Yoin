package com.gpo.yoin.shared.data.plex

import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Which of a server's addresses is used, and that trying them never gives a token away. */
@OptIn(ExperimentalCoroutinesApi::class)
class PlexConnectorTest {

    private val requests = mutableListOf<HttpRequestData>()

    private val localHttps = PlexConnection("https://192-168-1-20.x.plex.direct:32400", PlexConnectionKind.LOCAL)
    private val localHttp = PlexConnection("http://192.168.1.20:32400", PlexConnectionKind.LOCAL)
    private val remoteHttps = PlexConnection("https://203-0-113-9.x.plex.direct:20617", PlexConnectionKind.REMOTE)
    private val remoteHttp = PlexConnection("http://203.0.113.9:20617", PlexConnectionKind.REMOTE)
    private val relay = PlexConnection("https://198-51-100-4.x.plex.direct:8443", PlexConnectionKind.RELAY)

    /** Only [up] answer; the others hang like an address nobody is at. */
    private fun TestScope.connector(vararg up: PlexConnection): PlexConnector {
        val engine = plexEngine { request ->
            requests += request
            if (up.none { request.url.toString().startsWith(it.uri + "/") }) awaitCancellation()
            json(PlexFixtures.identityAnswer)
        }
        return PlexConnector(PlexFixtures.identity, engine)
    }

    @Test
    fun should_preferHomeThenRemoteThenRelay_when_severalAnswer() = runTest {
        val server = PlexFixtures.server(relay, remoteHttps, localHttps)
        assertEquals(localHttps, connector(relay, remoteHttps, localHttps).connect(server))
        assertEquals(remoteHttps, connector(relay, remoteHttps).connect(server))
        assertEquals(relay, connector(relay).connect(server))
    }

    @Test
    fun should_moveOnQuickly_when_theHomeAddressIsDead() = runTest {
        val server = PlexFixtures.server(localHttps, localHttp, remoteHttps)
        assertEquals(remoteHttps, connector(remoteHttps).connect(server))
        assertEquals(PlexConnector.GRACE_MS, currentTime, "the dead ones get only a moment more")
    }

    @Test
    fun should_waitForHome_when_itAnswersALittleLater() = runTest {
        val engine = plexEngine { request ->
            if (request.url.host.startsWith("192")) delay(PlexConnector.GRACE_MS / 2)
            json(PlexFixtures.identityAnswer)
        }
        val connector = PlexConnector(PlexFixtures.identity, engine)
        assertEquals(localHttps, connector.connect(PlexFixtures.server(remoteHttps, localHttps)))
    }

    @Test
    fun should_preferHttps_when_bothAnswerAtHome() = runTest {
        assertEquals(localHttps, connector(localHttp, localHttps).connect(PlexFixtures.server(localHttp, localHttps)))
    }

    @Test
    fun should_usePlainHttp_when_theServerIsAtHomeAndHasNothingElse() = runTest {
        assertEquals(localHttp, connector(localHttp).connect(PlexFixtures.server(remoteHttp, localHttp)))
    }

    @Test
    fun should_neverSendAToken_when_tryingAddresses() = runTest {
        connector(relay).connect(PlexFixtures.server(localHttps, localHttp, remoteHttps, remoteHttp, relay))
        assertEquals(4, requests.size)
        assertTrue(requests.all { it.path == "/identity" && it.token == null && "Token" !in it.url.toString() })
        assertTrue(requests.none { it.url.toString().startsWith(remoteHttp.uri) }, "public plain http isn't even tried")
    }

    @Test
    fun should_passOver_when_anotherServerAnswersAtTheAddress() = runTest {
        val engine = plexEngine { request ->
            val stranger = request.url.host.startsWith("192")
            json(PlexFixtures.container(""""machineIdentifier":"${if (stranger) "other" else PlexFixtures.SERVER_ID}""""))
        }
        val connector = PlexConnector(PlexFixtures.identity, engine)
        assertEquals(remoteHttps, connector.connect(PlexFixtures.server(localHttps, remoteHttps)))
    }

    @Test
    fun should_passOver_when_theAnswerIsntPlexs() = runTest {
        val engine = plexEngine { request ->
            when {
                request.url.protocol.name == "http" -> respond("<html>router</html>")
                request.url.host.startsWith("192") -> respond("", HttpStatusCode.BadGateway)
                else -> json(PlexFixtures.identityAnswer)
            }
        }
        val connector = PlexConnector(PlexFixtures.identity, engine)
        assertEquals(remoteHttps, connector.connect(PlexFixtures.server(localHttp, localHttps, remoteHttps)))
    }

    @Test
    fun should_sayNoSecureConnection_when_aFreshServerHasOnlyPlainHttp() = runTest {
        val connector = connector(remoteHttp)
        val onlyPublic = assertFailsWith<PlexException> { connector.connect(PlexFixtures.server(remoteHttp)) }
        assertEquals(PlexErrorKind.NO_SECURE_CONNECTION, onlyPublic.kind)
        assertEquals(0, requests.size)
        val away = assertFailsWith<PlexException> { connector.connect(PlexFixtures.server(localHttp, remoteHttp)) }
        assertEquals(PlexErrorKind.NO_SECURE_CONNECTION, away.kind)
    }

    @Test
    fun should_sayUnreachable_when_nothingAnswersOrNothingIsListed() = runTest {
        val connector = connector()
        listOf(PlexFixtures.server(localHttps, remoteHttps, relay), PlexFixtures.server()).forEach { server ->
            val e = assertFailsWith<PlexException> { connector.connect(server) }
            assertEquals(PlexErrorKind.UNREACHABLE, e.kind)
        }
    }
}
