package com.gpo.yoin.data.source.plex

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.profile.ProfileCredentials
import com.gpo.yoin.data.source.plex.PlexSignIn.Problem
import com.gpo.yoin.data.source.plex.PlexSignIn.State
import com.gpo.yoin.testutil.FakePlexServer
import com.gpo.yoin.testutil.FakePlexServer.Companion.SERVER_ID
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PlexSignInTest {
    private val server = FakePlexServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val pending = PlexPendingSignIn(ApplicationProvider.getApplicationContext<Context>()) { now }
    private var now = 1_000_000L
    private var existing: ProfileCredentials.Plex? = null
    private val pages = CopyOnWriteArrayList<String>()

    @Volatile
    private var pageDone = 0
    private val saved = CopyOnWriteArrayList<ProfileCredentials.Plex>()

    @After
    fun tearDown() {
        scope.cancel()
        server.close()
    }

    private fun signIn() = PlexSignIn(
        clients = server.http.clients,
        pending = pending,
        scope = scope,
        existing = { existing },
        openPage = { pages += it },
        onPageDone = { pageDone++ },
        save = { credentials, _ -> saved += credentials },
    )

    private suspend fun PlexSignIn.settled(): State = withTimeout(20_000) {
        state.first { it is State.Failed || it is State.PickServer || it is State.PickLibrary || (it == State.Idle && saved.isNotEmpty()) }
    }

    @Test
    fun should_askNothing_when_thereIsOneServerAndOneLibrary() = runBlocking {
        val signIn = signIn()

        signIn.start()

        assertEquals(State.Idle, signIn.settled())
        assertEquals(server.credentials(), saved.single())
        assertTrue(pages.single(), pages.single().startsWith("https://app.plex.tv/auth#?"))
        assertTrue(pages.single().contains("pin-code"))
        assertFalse(pages.single().contains("token"))
        // Plex refuses the whole sign-in for anything but a web address here.
        assertTrue(pages.single().contains("forwardUrl=https%3A%2F%2F"))
        assertNull(pending.pin())
    }

    @Test
    fun should_waitForTheBrowser_when_theUserIsStillThere() = runBlocking {
        server.signedIn = false
        val signIn = signIn()

        signIn.start()
        withTimeout(20_000) {
            signIn.state.first { it == State.InBrowser }
            // The state is there a moment before the page is.
            while (pages.isEmpty()) delay(10)
        }
        signIn.openAgain()
        assertEquals(2, pages.size)
        assertNotNull(pending.pin())
        server.signedIn = true

        signIn.settled()
        assertEquals(1, saved.size)
    }

    @Test
    fun should_comeBackOverTheBrowser_when_plexSendsItThere() = runBlocking {
        server.signedIn = false
        pending.pageReturned()
        val signIn = signIn()
        signIn.start()
        withTimeout(20_000) { while (pages.isEmpty() || server.asked("/api/v2/pins/77").isEmpty()) delay(10) }
        assertEquals("a stray callback before the sign-in", 0, pageDone)

        pending.pageReturned()

        withTimeout(20_000) { while (pageDone == 0) delay(10) }
        // Only plex.tv says who signed in.
        assertEquals(State.InBrowser, signIn.state.value)
        assertTrue(saved.isEmpty())
    }

    @Test
    fun should_openTheCallback_when_theBrowserFollowsPlexsLink() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val link = Intent(Intent.ACTION_VIEW, Uri.parse(PLEX_CALLBACK)).addCategory(Intent.CATEGORY_BROWSABLE)

        val opened = context.packageManager.queryIntentActivities(link, PackageManager.MATCH_DEFAULT_ONLY)

        assertEquals(listOf(PlexCallbackActivity::class.java.name), opened.map { it.activityInfo.name })
    }

    @Test
    fun should_goOn_when_theProcessDiedBehindTheBrowser() = runBlocking {
        server.signedIn = false
        val before = signIn()
        before.start()
        withTimeout(20_000) { before.state.first { it == State.InBrowser } }

        server.signedIn = true
        val after = signIn()
        after.resume()

        after.settled()
        assertTrue(saved.isNotEmpty())
        assertEquals("one PIN for both", 1, server.requests.count { it.method == "POST" })
    }

    @Test
    fun should_notGoOn_when_thePinRanOutMeanwhile() {
        pending.start(com.gpo.yoin.shared.data.plex.PlexPin(77, "pin-code", 1800))
        now += 1_800_000L

        val signIn = signIn()
        signIn.resume()

        assertEquals(State.Idle, signIn.state.value)
        assertTrue(server.requests.isEmpty())
    }

    @Test
    fun should_askWhichServerAndLibrary_when_thereAreSeveral() = runBlocking {
        server.servers = listOf("fedcba9876543210" to "Cellar", SERVER_ID to "Attic")
        server.libraries = listOf("3" to "Music", "4" to "Scores")
        val signIn = signIn()

        signIn.start()
        assertEquals(listOf("Cellar", "Attic"), (signIn.settled() as State.PickServer).servers.map { it.name })
        signIn.pickServer(SERVER_ID)
        val libraries = withTimeout(20_000) { signIn.state.first { it is State.PickLibrary } } as State.PickLibrary
        assertEquals(listOf("Music", "Scores"), libraries.libraries.map { it.title })
        signIn.pickLibrary("4")

        signIn.settled()
        assertEquals("4", saved.single().libraryId)
        assertEquals("Attic", saved.single().server.name)
    }

    @Test
    fun should_goBackToTheServers_when_itWasTheWrongOne() = runBlocking {
        server.servers = listOf("fedcba9876543210" to "Cellar", SERVER_ID to "Attic")
        server.libraries = listOf("3" to "Music", "4" to "Scores")
        val signIn = signIn()
        signIn.start()
        signIn.settled()
        signIn.pickServer(SERVER_ID)
        assertTrue((withTimeout(20_000) { signIn.state.first { it is State.PickLibrary } } as State.PickLibrary).otherServers)

        signIn.otherServers()

        assertEquals(listOf("Cellar", "Attic"), (signIn.state.value as State.PickServer).servers.map { it.name })
        signIn.pickServer(SERVER_ID)
        withTimeout(20_000) { signIn.state.first { it is State.PickLibrary } }
        signIn.pickLibrary("3")
        withTimeout(20_000) { signIn.state.first { it == State.Idle } }
        assertEquals("3", saved.single().libraryId)
    }

    @Test
    fun should_stayOnItsServer_when_theLibraryIsGoneAtTheNextSignIn() = runBlocking {
        server.servers = listOf("fedcba9876543210" to "Cellar", SERVER_ID to "Attic")
        server.libraries = listOf("4" to "Scores", "5" to "Live")
        existing = server.credentials()
        val signIn = signIn()
        signIn.start()

        assertFalse((signIn.settled() as State.PickLibrary).otherServers)
        signIn.otherServers()
        assertTrue("its ratings belong to that server", signIn.state.value is State.PickLibrary)

        signIn.cancel()
        assertEquals(State.Idle, signIn.state.value)
    }

    @Test
    fun should_offerTheOtherServer_when_thisOneHasNoMusic() = runBlocking {
        server.servers = listOf("fedcba9876543210" to "Cellar", SERVER_ID to "Attic")
        server.libraries = emptyList()
        val signIn = signIn()

        signIn.start()
        signIn.settled()
        signIn.pickServer(SERVER_ID)

        val again = withTimeout(20_000) { signIn.state.first { (it as? State.PickServer)?.problem != null } } as State.PickServer
        assertEquals(Problem.NoMusic("Attic"), again.problem)
        assertTrue(saved.isEmpty())
    }

    @Test
    fun should_keepTheChoice_when_thePickedServerIsAway() = runBlocking {
        server.servers = listOf("fedcba9876543210" to "Cellar", SERVER_ID to "Attic")
        val signIn = signIn()

        signIn.start()
        signIn.settled()
        signIn.pickServer("fedcba9876543210")
        val again = withTimeout(20_000) { signIn.state.first { (it as? State.PickServer)?.problem != null } } as State.PickServer
        assertTrue(again.problem is Problem.Plex)

        signIn.pickServer(SERVER_ID)
        withTimeout(20_000) { signIn.state.first { it == State.Idle } }
        assertEquals("Attic", saved.single().server.name)
    }

    @Test
    fun should_sayWhatIsWrong_when_theAccountHasNoServer() = runBlocking {
        server.servers = emptyList()
        val signIn = signIn()
        signIn.start()
        assertEquals(State.Failed(Problem.NoServer), signIn.settled())
    }

    @Test
    fun should_sayItExpired_when_thePinIsGone() = runBlocking {
        server.pinGone = true
        val signIn = signIn()
        signIn.start()
        assertEquals(State.Failed(Problem.Expired), signIn.settled())
        assertNull(pending.pin())
    }

    @Test
    fun should_keepTheLibrary_when_signedInAgain() = runBlocking {
        server.libraries = listOf("4" to "Scores", "3" to "Music")
        existing = server.credentials().copy(accountToken = "old", revoked = true)
        val signIn = signIn()

        signIn.start()

        signIn.settled()
        assertEquals("3", saved.single().libraryId)
        assertFalse(saved.single().revoked)
    }

    @Test
    fun should_refuseAnotherUser_when_signingInAgain() = runBlocking {
        existing = server.credentials().copy(userId = "someone-else")
        val signIn = signIn()
        signIn.start()
        assertEquals(State.Failed(Problem.OtherAccount), signIn.settled())
        assertTrue(saved.isEmpty())
    }

    @Test
    fun should_refuseAnotherServer_when_signingInAgain() = runBlocking {
        existing = server.credentials().let { it.copy(server = it.server.copy(id = "gone", name = "Cellar")) }
        val signIn = signIn()
        signIn.start()
        assertEquals(State.Failed(Problem.ServerGone("Cellar")), signIn.settled())
    }

    @Test
    fun should_stopAsking_when_cancelled() = runBlocking {
        server.signedIn = false
        val signIn = signIn()
        signIn.start()
        withTimeout(20_000) { signIn.state.first { it == State.InBrowser } }

        signIn.cancel()

        assertEquals(State.Idle, signIn.state.value)
        assertNull(pending.pin())
    }
}
