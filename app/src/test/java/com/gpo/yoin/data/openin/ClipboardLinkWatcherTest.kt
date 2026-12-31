package com.gpo.yoin.data.openin

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.openin.YoinMusicLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Who takes the link in the clipboard when Yoin comes back: its own prompt, or the page that sent the listener off (YOI-226). */
@RunWith(RobolectricTestRunner::class)
class ClipboardLinkWatcherTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
    private val coordinator = OpenInCoordinator(
        scope = scope,
        lookup = object : MusicLinkLookup {
            override suspend fun resolve(link: YoinMusicLink) = link
            override suspend fun metadata(link: YoinMusicLink): MusicLinkMetadata? = null
        },
        profiles = { listOf(Profile("sp", MediaId.PROVIDER_SPOTIFY, "sp", "{}", createdAt = 0)) },
        activeProfileId = { "sp" },
    )
    private val watcher = ClipboardLinkWatcher(context, OpenInSettingsStore(context), coordinator, scope)
    private val link = "https://open.spotify.com/album/1a2B3c4D5e6F7g8H9i0JkL"

    @Before
    fun setUp() = watcher.install()

    @After
    fun tearDown() = scope.cancel()

    private fun copy(text: String) =
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("", text))

    private fun comeBack() {
        val process = ProcessLifecycleOwner.get().lifecycle as LifecycleRegistry
        process.currentState = Lifecycle.State.CREATED
        process.currentState = Lifecycle.State.RESUMED
    }

    @Test
    fun should_leaveTheLinkToThePage_when_itSentTheListenerOff() {
        watcher.leaveToPage()
        copy(link)
        comeBack()
        // Either of the two may see the window's focus first.
        watcher.onShellFocused()
        watcher.backOnPage(took = true)
        watcher.onShellFocused()
        assertNull(coordinator.prompt.value)

        comeBack()
        watcher.onShellFocused()
        assertNull("nor on the next return: the page has it", coordinator.prompt.value)
    }

    @Test
    fun should_askAsEver_when_thePageTookNothing() {
        copy(link)
        watcher.leaveToPage()
        comeBack()
        watcher.onShellFocused()
        assertNull(coordinator.prompt.value)
        watcher.backOnPage(took = false)
        watcher.onShellFocused()
        assertEquals("1a2B3c4D5e6F7g8H9i0JkL", coordinator.prompt.value?.link?.id)
    }
}
