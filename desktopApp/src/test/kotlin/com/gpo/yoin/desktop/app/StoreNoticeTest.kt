package com.gpo.yoin.desktop.app

import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.Note
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration

/** Mac 0.8 WP2: the app tells the user about a recovered store and failed saves, without blocking them. */
class StoreNoticeTest {
    private val savedLocale = Locale.getDefault()
    private val dir: Path = Files.createTempDirectory("yoin-notice")
    private val file: Path = dir.resolve("store.json")

    init {
        Locale.setDefault(Locale.ENGLISH)
    }

    @AfterTest
    fun tearDown() = Locale.setDefault(savedLocale)

    private object NoTokens : AppleMusicTokenSource {
        override suspend fun developerToken(): String? = null
        override suspend fun userToken(): String? = null
    }

    private fun until(what: String, ok: () -> Boolean) {
        repeat(200) {
            if (ok()) return
            Thread.sleep(50)
        }
        error("timed out waiting for $what")
    }

    @Test
    fun should_showARestoredNoticeWithShowInFinder_when_theStoreWasRecovered() {
        LocalStore(file, backupInterval = Duration.ZERO).apply {
            addNote("subsonic:1", Note(text = "a"))
            flush()
            addNote("subsonic:1", Note(text = "b"))
            flush()
        }
        file.writeText("{damaged")
        val revealed = mutableListOf<Path>()

        val app = YoinApp(LocalStore(file), InMemorySecretStore(), NoTokens, FakeDesktopPlayer(), revealFile = { revealed.add(it) })

        until("the notice") { app.toasts.isNotEmpty() }
        val toast = app.toasts.single()
        assertTrue(toast.text.startsWith("Your scores and notes file couldn't be read. Yoin loaded the last backup"), toast.text)
        assertEquals(if (com.gpo.yoin.desktop.DesktopOs.isMac) "Show in Finder" else "Show in File Explorer", toast.action)
        assertEquals(YoinApp.NOTICE_MS, toast.showMs)
        toast.onAction!!()
        assertTrue(revealed.single().fileName.toString().startsWith("store.json.corrupt-"))
    }

    @Test
    fun should_showOneToast_when_savesStartFailing() {
        val store = LocalStore(file)
        val app = YoinApp(store, InMemorySecretStore(), NoTokens, FakeDesktopPlayer())
        Files.createDirectory(dir.resolve("store.json.tmp")).also { Files.createFile(it.resolve("x")) }

        store.addNote("subsonic:1", Note(text = "unsaved"))

        until("the save error toast") { app.toasts.isNotEmpty() }
        assertEquals("Couldn't save your changes. Yoin will keep trying.", app.toasts.single().text)
        Thread.sleep(2_500) // a retry fails again: still one toast
        assertEquals(1, app.toasts.size)
    }
}
