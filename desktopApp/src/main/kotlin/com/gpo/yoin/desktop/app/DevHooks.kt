package com.gpo.yoin.desktop.app

import com.gpo.yoin.desktop.data.Note
import com.gpo.yoin.desktop.player.DesktopSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.swing.Swing

/**
 * Development switches for screenshots and manual checks (all off unless the property is set; see
 * desktopApp/build.gradle.kts): -Pyoin.dev.theme=LIGHT|DARK, -Pyoin.dev.play=album:<id>[:<index>[:<sec>]],
 * -Pyoin.dev.route=<steps> (comma-separated: home, library, album:<id>[:<trackId>], artist:<id>,
 * playlist:<id>, search:<text>, settings, signin, focus, panel:lyrics|about|note, rail),
 * -Pyoin.dev.demoMarks=1 (a few scores, hearts and notes on the mock server's songs, into an empty store),
 * -Pyoin.dev.signin=<url>|<user>|<password> (sign in to a mock server at launch; the token pair stays in
 * memory — [usesMemorySecrets] — so a dev run never writes to the login Keychain).
 */
object DevHooks {
    /** -Dkey, else the env var (yoin.dev.route → YOIN_DEV_ROUTE), so a packaged app takes them through `open --env`. */
    fun setting(key: String): String? = System.getProperty(key) ?: System.getenv(key.replace(".", "_").uppercase())

    /** A dev sign-in keeps its secret in memory, never in the Keychain. */
    val usesMemorySecrets: Boolean get() = setting("yoin.dev.signin") != null

    fun start(app: YoinApp) {
        val signin = setting("yoin.dev.signin")?.split("|")?.takeIf { it.size == 3 }
        val theme = setting("yoin.dev.theme")
        val play = setting("yoin.dev.play")
        val route = setting("yoin.dev.route")
        val marks = setting("yoin.dev.demoMarks")
        if (signin == null && theme == null && play == null && route == null && marks == null) return
        theme?.let { t -> app.store.settings { it.copy(themeMode = t.uppercase()) } }
        // A scene starts from the default window: rail collapsed, panel closed.
        if (route != null) {
            if (app.panelOpen) app.togglePanel()
            if (app.railExpanded) app.toggleRail()
        }
        if (marks != null && app.store.data.value.notes.isEmpty()) seedMarks(app)
        CoroutineScope(Dispatchers.Swing).launch {
            if (signin != null) {
                val (url, user, password) = signin
                // The last run's account has no secret now (memory only): sign in afresh.
                app.store.update { d -> d.copy(accounts = d.accounts.filterNot { it.serverUrl == url }) }
                app.signInSubsonic(url, user, password)?.let { System.err.println("yoin.dev.signin: $it") }
            }
            if (route?.split(",")?.contains("addapple") == true &&
                com.gpo.yoin.desktop.musickit.AppleMusicTokens.requestAuthorization() == com.gpo.yoin.desktop.musickit.AppleMusicAuthorization.AUTHORIZED
            ) {
                app.addAppleMusic()
            }
            // Wait for the library.
            repeat(50) { if (app.library.value == null) delay(100) }
            if (marks != null && app.store.data.value.plays.isEmpty()) seedPlays(app)
            play?.split(":")?.let { p ->
                if (p.getOrNull(0) == "item") {
                    // item:<title substring>: the first album / playlist whose title has it, played from the start.
                    val lib = app.library.value
                    val q = p.getOrElse(1) { "" }
                    val all = runCatching {
                        lib?.recentlyPlayed(10).orEmpty() + lib?.albums(0, 100).orEmpty() + lib?.playlists().orEmpty()
                    }.getOrDefault(emptyList())
                    val hit = all.firstOrNull { it.title.contains(q, ignoreCase = true) }
                    val at = p.getOrNull(2)?.toIntOrNull()
                    if (hit != null && at != null && lib != null) {
                        val c = runCatching { if (hit.kind == com.gpo.yoin.desktop.data.ItemKind.PLAYLIST) lib.playlist(hit.id) else lib.album(hit.id) }.getOrNull()
                        c?.let { app.play(it.tracks, at) }
                    } else if (hit != null) {
                        app.playItem(hit)
                    }
                }
                if (p.getOrNull(0) == "album") {
                    val c = runCatching { app.library.value?.album(p[1]) }.getOrNull()
                    if (c != null) {
                        app.play(c.tracks, p.getOrNull(2)?.toIntOrNull() ?: 0)
                        p.getOrNull(3)?.toLongOrNull()?.let { delay(300); app.player.seekTo(it * 1000) }
                    }
                }
            }
            route?.split(",")?.forEach { step ->
                val a = step.split(":", limit = 3)
                val src = app.library.value?.source ?: DesktopSource.SUBSONIC
                when (a[0]) {
                    "home" -> app.nav.go(Route.Home)
                    "library" -> app.nav.go(Route.Library)
                    "album" -> app.nav.go(Route.Album(a[1], src, a.getOrNull(2)))
                    "artist" -> app.nav.go(Route.Artist(a[1], src))
                    "playlist" -> app.nav.go(Route.Playlist(a[1], src))
                    "search" -> app.search(a.getOrElse(1) { "" })
                    "settings" -> app.nav.go(Route.Settings)
                    "signin" -> app.nav.go(Route.SignIn)
                    "focus" -> app.focusMode = true
                    "rail" -> app.toggleRail()
                    "shortcuts" -> app.overlay = Overlay.Shortcuts
                    "edithome" -> app.overlay = Overlay.EditHome
                    "pause" -> app.player.pause()
                    "panel" -> app.openPanel(PanelTab.valueOf(a.getOrElse(1) { "lyrics" }.uppercase()))
                }
                delay(150)
            }
        }
    }

    /** A week of made-up plays over the mock server's albums, oldest first. */
    private suspend fun seedPlays(app: YoinApp) {
        val lib = app.library.value ?: return
        val now = System.currentTimeMillis()
        val plan = listOf("al-velvet" to 8.0, "al-soda" to 7 * 24.0, "al-blue" to 30.0, "al-glass" to 17.0, "al-harbor" to 18.0, "al-yehang" to 1.0)
        plan.sortedByDescending { it.second }.forEach { (id, hoursAgo) ->
            val c = runCatching { lib.album(id) }.getOrNull() ?: return@forEach
            c.tracks.take(3).forEachIndexed { i, t ->
                app.store.recordPlay(
                    com.gpo.yoin.desktop.data.PlayRecord(
                        com.gpo.yoin.desktop.data.TrackSnapshot(
                            t.track.id, t.track.source, t.track.title, t.track.artist, t.track.album, t.albumId, t.artistId, t.coverRef, t.track.durationMs,
                        ),
                        app.store.data.value.activeAccount?.id,
                        now - (hoursAgo * 3_600_000).toLong() + i * 240_000L,
                    ),
                )
            }
        }
    }

    private fun seedMarks(app: YoinApp) {
        val s = "subsonic:"
        val ratings = mapOf(
            "al-yehang-t1" to 9.2f, "al-yehang-t2" to 8.6f, "al-yehang-t4" to 9.0f, "al-harbor-t1" to 8.6f, "al-harbor-t2" to 7.8f,
            "al-harbor-t3" to 9.1f, "al-harbor-t5" to 7.8f, "al-glass-t1" to 8.1f, "al-glass-t2" to 7.4f, "al-glass-t9" to 8.6f,
            "al-glass-t5" to 7.2f, "al-velvet-t1" to 7.2f, "al-blue-t1" to 7.6f,
        )
        val notes = mapOf(
            "al-yehang-t1" to listOf(Note(atMs = 36_000, text = "我把名字留在潮水里 — the line that made me stay"), Note(atMs = 92_000, text = "the hum under the second verse")),
            "al-harbor-t1" to listOf(Note(atMs = 34_000, text = "Static opening before the drums"), Note(atMs = 72_000, text = "the kick finally lands here")),
            "al-glass-t9" to listOf(Note(atMs = 12_000, text = "The drum machine sounds like rain on a tin roof"), Note(atMs = 112_000, text = "Every light a word I never said — sing this one quietly")),
            "al-glass-t2" to listOf(Note(atMs = 20_000, text = "Intro · loud drums like Glass Orchard")),
        )
        app.store.update { d ->
            d.copy(
                ratings = ratings.mapKeys { s + it.key },
                notes = notes.mapKeys { s + it.key },
                likes = setOf("al-yehang-t1", "al-harbor-t2", "al-harbor-t5", "al-glass-t9").map { s + it }.toSet(),
                albumNotes = mapOf(
                    "subsonic:album:al-harbor" to listOf(Note(text = "Warm harbor mornings; the brass sits just behind the voice.")),
                    "subsonic:album:al-glass" to listOf(Note(text = "Warmer than Slow Tide.")),
                ),
            )
        }
    }
}
