package com.gpo.yoin.desktop.app

import com.gpo.yoin.desktop.data.Note
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.PlayContext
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
 * -Pyoin.dev.demoMarks=1 (a few scores and notes on the mock server's songs, into an empty store; the hearts are
 * the mock server's own stars),
 * -Pyoin.dev.signin=<url>|<user>|<password> (sign in to a mock server at launch; the token pair stays in
 * memory — [usesMemorySecrets] — so a dev run never writes to the login Keychain),
 * -Pyoin.dev.marks=<steps> (after play and route, on the playing song, through the same calls the bar's
 * score ring's hold and the heart make: rate:<0–10>, clear, heart, playlist (the picker the heart's long press
 * opens), addto:<playlist id>, newlist:<name>, wait:<ms>; e.g. rate:8.6,wait:800,heart) — for checking the
 * write-back against the mock server.
 * -Pyoin.dev.queue=<steps> (after play and route, through the same calls the menus and the queue card make; each step
 * prints the queue to stderr): next:<albumId>:<track#>, add:<albumId>:<track#>, nextalbum:<albumId>,
 * addalbum:<albumId>, remove:<queue index>, move:<from>:<to>, clear, skip:<queue index>, seek:<sec>, mode:<PlayMode>,
 * open (the queue card), hover:<queue index> (the row Delete would take), wait:<ms>.
 * -Pyoin.dev.spotify=<client id> with -Pyoin.spotify.apiBase / authBase pointing at the fake Spotify server
 * (scripts/mac/mock_spotify_desktop.py): signs in at launch through the real PKCE flow, following the authorize URL
 * itself instead of a browser and handing the redirect to the same handler macOS calls for yoin://; tokens stay in
 * memory. -Pyoin.dev.spotifySteps=<steps>: play:<album|playlist|liked>:<id>:<index>, pause, resume, next, prev,
 * seek:<sec>, mode:<PlayMode>, vol:<0–100>, add:<albumId>:<index>, skip:<queue index>, heart, devices (the card),
 * device:<id>, openspotify, addsheet, wait:<ms> — each prints the player's state to stderr. Refused against the real
 * Spotify (no base override).
 * -Pyoin.dev.syncSteps=<steps> with -Pyoin.google.authBase / driveBase pointing at a fake Google
 * (scripts/mac/mock_google_oauth.py + iosApp/tools/sync/fake_drive.py): cloud sync through the same calls the Cloud
 * sync sheet makes — on (Turn on with Google: the real PKCE flow, the fake's sign-in page followed without a browser),
 * syncnow, off, signout, start:<account id> (Start syncing), sheet (opens it), close, wait:<ms>; each prints the sync
 * state to stderr. Refused against the real Google. A fake Google keeps its tokens in memory, never the Keychain.
 */
object DevHooks {
    /** -Dkey, else the env var (yoin.dev.route → YOIN_DEV_ROUTE), so a packaged app takes them through `open --env`. */
    fun setting(key: String): String? = System.getProperty(key) ?: System.getenv(key.replace(".", "_").uppercase())

    /** A dev sign-in keeps its secret in memory, never in the Keychain. */
    val usesMemorySecrets: Boolean
        get() = setting("yoin.dev.signin") != null || setting("yoin.dev.spotify") != null || com.gpo.yoin.desktop.sync.GoogleAuthConfig.isFake

    fun start(app: YoinApp) {
        val signin = setting("yoin.dev.signin")?.split("|")?.takeIf { it.size == 3 }
        val theme = setting("yoin.dev.theme")
        val play = setting("yoin.dev.play")
        val route = setting("yoin.dev.route")
        val marks = setting("yoin.dev.demoMarks")
        val markSteps = setting("yoin.dev.marks")
        val queueSteps = setting("yoin.dev.queue")
        val spotifyClient = setting("yoin.dev.spotify")?.takeIf { com.gpo.yoin.desktop.spotify.SpotifyAuthConfig.isFake }
        val spotifySteps = setting("yoin.dev.spotifySteps")
        val syncSteps = setting("yoin.dev.syncSteps")
        if (signin == null && theme == null && play == null && route == null && marks == null && markSteps == null && queueSteps == null &&
            spotifyClient == null && spotifySteps == null && syncSteps == null
        ) return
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
                // The last run's account has no secret now (memory only): sign in afresh, under the same id
                // (scores are kept per account).
                val last = app.store.data.value.accounts.firstOrNull { it.serverUrl == url && it.username == user }
                app.store.update { d -> d.copy(accounts = d.accounts.filterNot { it.serverUrl == url && it.id != last?.id }) }
                app.signInSubsonic(url, user, password, reuseId = last?.id)?.let { System.err.println("yoin.dev.signin: $it") }
            }
            if (spotifyClient != null) devSpotifySignIn(app, spotifyClient)
            if (route?.split(",")?.contains("addapple") == true &&
                com.gpo.yoin.desktop.musickit.AppleMusicTokens.requestAuthorization() == com.gpo.yoin.desktop.musickit.AppleMusicAuthorization.AUTHORIZED
            ) {
                app.addAppleMusic()
            }
            // Wait for the library.
            repeat(50) { if (app.library.value == null) delay(100) }
            if (marks != null && app.store.data.value.plays.isEmpty()) seedPlays(app)
            if (marks != null) seedRatings(app)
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
            markSteps?.split(",")?.forEach { step ->
                val current = app.playback.value.current ?: return@forEach
                val item = app.itemFor(current)
                val a = step.split(":", limit = 2)
                when (a[0]) {
                    "rate" -> a.getOrNull(1)?.toFloatOrNull()?.let { app.rate(item, it) }
                    "clear" -> app.rate(item, null)
                    "heart" -> app.toggleLike(item)
                    // The heart's long press: the playlist picker; then add to <playlist id> / create <name>.
                    "playlist" -> app.requestAddToPlaylist(item)
                    "addto" -> a.getOrNull(1)?.let { id ->
                        app.writablePlaylists(item).firstOrNull { it.id == id }?.let { app.addToPlaylist(item, it) }
                    }
                    "newlist" -> a.getOrNull(1)?.let { app.createPlaylistWith(item, it) }
                    "wait" -> delay(a.getOrNull(1)?.toLongOrNull() ?: 500)
                }
                System.err.println("yoin.dev.marks: $step on ${item.key}")
                delay(150)
            }
            queueSteps?.split(",")?.forEach { step -> queueStep(app, step) }
            spotifySteps?.split(",")?.forEach { step -> spotifyStep(app, step) }
            syncSteps?.split(",")?.forEach { step -> syncStep(app, step) }
        }
    }

    private suspend fun syncStep(app: YoinApp, step: String) {
        val sync = app.cloudSync ?: return
        if (!com.gpo.yoin.desktop.sync.GoogleAuthConfig.isFake) {
            System.err.println("yoin.dev.syncSteps: refused — only against a fake Google")
            return
        }
        val a = step.split(":", limit = 2)
        when (a[0]) {
            "on" -> sync.turnOn()
            "syncnow" -> sync.syncNow()
            "off" -> sync.turnOff()
            "signout" -> sync.signOut()
            "start" -> sync.startSyncing(a[1])
            "sheet" -> app.overlay = Overlay.CloudSync
            "close" -> app.overlay = null
            "wait" -> delay(a.getOrNull(1)?.toLongOrNull() ?: 500)
        }
        val st = sync.state.value
        System.err.println(
            "yoin.dev.sync: $step → ${st.phase} readOnly=${st.readOnly} last=${st.lastSyncAt} pending=${st.pendingChanges} " +
                "account=${st.account?.email} accounts=${st.accounts.map { "${it.displayName}:${it.status}" }} devices=${st.devices.map { it.name }} " +
                "message=${sync.message.value}",
        )
    }

    /** Signs in to the fake Spotify server: the real flow, with this hook in the browser's place. */
    private suspend fun devSpotifySignIn(app: YoinApp, clientId: String) {
        val follow = CoroutineScope(Dispatchers.IO).launch {
            repeat(100) {
                val url = app.spotifySignIn.lastAuthorizeUrl
                if (url != null && app.spotifySignIn.inProgress) {
                    val c = java.net.URI(url).toURL().openConnection() as java.net.HttpURLConnection
                    c.instanceFollowRedirects = false
                    val location = c.getHeaderField("Location")
                    c.disconnect()
                    if (location != null) app.handleOpenUri(location)
                    return@launch
                }
                delay(50)
            }
        }
        // The last run's account (memory secrets: it has no tokens now) is signed in again under its id.
        val last = app.store.data.value.accounts.firstOrNull { it.kind == com.gpo.yoin.desktop.data.AccountKind.SPOTIFY }
        val r = app.signInSpotify(clientId, reuseId = last?.id)
        follow.cancel()
        System.err.println("yoin.dev.spotify: sign-in ${if (r == null) "ok" else "failed: $r"}")
    }

    private suspend fun spotifyStep(app: YoinApp, step: String) {
        if (!com.gpo.yoin.desktop.spotify.SpotifyAuthConfig.isFake) {
            System.err.println("yoin.dev.spotifySteps: refused — only against a fake server")
            return
        }
        val a = step.split(":")
        val lib = app.library.value
        when (a[0]) {
            "play" -> {
                val c = runCatching {
                    when (a[1]) {
                        "album" -> lib?.album(a[2])?.let { it.tracks to PlayContext.Album(a[2]) }
                        "playlist" -> lib?.playlist(a[2])?.let { it.tracks to PlayContext.Playlist(a[2]) }
                        else -> lib?.songs(100)?.let { it to PlayContext.LikedSongs }
                    }
                }.getOrNull()
                c?.let { (tracks, ctx) -> app.play(tracks, a.getOrNull(3)?.toIntOrNull() ?: 0, ctx) }
            }
            "pause" -> app.player.pause()
            "resume" -> app.player.resume()
            "next" -> app.player.next()
            "prev" -> app.player.previous()
            "seek" -> app.player.seekTo(a[1].toLong() * 1000)
            "mode" -> { app.player.setPlayMode(com.gpo.yoin.desktop.player.PlayMode.valueOf(a[1].uppercase())) }
            "vol" -> app.setVolume(a[1].toInt() / 100f)
            "add" -> runCatching { lib?.album(a[1])?.tracks?.getOrNull(a[2].toInt()) }.getOrNull()?.let { app.addToQueue(it) }
            "skip" -> app.player.skipToIndex(a[1].toInt())
            "heart" -> app.playback.value.current?.let { app.toggleLike(app.itemFor(it)) }
            "devices" -> app.overlay = Overlay.Devices
            "device" -> app.spotifyPlayer?.chooseDevice(a[1])
            "openspotify" -> app.openSpotify()
            "addsheet" -> app.overlay = Overlay.AddSpotify()
            "queue" -> app.overlay = Overlay.Queue
            "close" -> app.overlay = null
            "wait" -> delay(a.getOrNull(1)?.toLongOrNull() ?: 500)
        }
        delay(150)
        val s = app.playback.value
        System.err.println(
            "yoin.dev.spotify: $step → ${s.current?.title ?: "-"} @${s.index}/${s.queue.size} ${if (s.isPlaying) "playing" else "paused"} " +
                "${s.positionMs / 1000}s mode=${s.playMode} vol=${(s.volume * 100).toInt()} on=${s.playingOn} queued=${s.queued.size}",
        )
    }

    private suspend fun queueStep(app: YoinApp, step: String) {
        val a = step.split(":")
        suspend fun track(albumId: String, n: Int) = runCatching { app.library.value?.album(albumId)?.tracks?.getOrNull(n) }.getOrNull()
        fun item(albumId: String) = com.gpo.yoin.desktop.data.LibraryItem(
            albumId, com.gpo.yoin.desktop.data.ItemKind.ALBUM, app.library.value?.source ?: DesktopSource.SUBSONIC, albumId,
        )
        when (a[0]) {
            "next" -> track(a[1], a[2].toInt())?.let { app.playNext(it) }
            "add" -> track(a[1], a[2].toInt())?.let { app.addToQueue(it) }
            "nextalbum" -> app.queueItem(item(a[1]), next = true)
            "addalbum" -> app.queueItem(item(a[1]), next = false)
            "remove" -> app.player.removeAt(a[1].toInt())
            "move" -> app.player.move(a[1].toInt(), a[2].toInt())
            "clear" -> app.player.clearQueued()
            "skip" -> app.player.skipToIndex(a[1].toInt())
            "seek" -> app.player.seekTo(a[1].toLong() * 1000)
            "mode" -> app.player.setPlayMode(com.gpo.yoin.desktop.player.PlayMode.valueOf(a[1].uppercase()))
            "open" -> app.overlay = Overlay.Queue
            "hover" -> app.playback.value.entryIds.getOrNull(a[1].toInt())?.let { app.queueHover = it }
            "wait" -> delay(a.getOrNull(1)?.toLongOrNull() ?: 500)
        }
        delay(150)
        val s = app.playback.value
        val rows = s.queue.mapIndexed { i, t -> (if (i == s.index) "▶" else "") + (if (s.isQueued(i)) "+" else "") + t.title }
        System.err.println("yoin.dev.queue: $step → @${s.index} ${if (s.isPlaying) "playing" else "paused"} ${s.positionMs / 1000}s vol=${s.volume} $rows")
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

    /**
     * Demo scores on the mock songs, under the signed-in Subsonic account (scores are per account) and not
     * owed to the server: they only make the pages look lived-in. Skipped when the account has scores.
     */
    private fun seedRatings(app: YoinApp) {
        val account = app.store.data.value.accountFor(DesktopSource.SUBSONIC) ?: return
        if (app.store.data.value.localRatings.any { it.accountId == account.id }) return
        val ratings = mapOf(
            "al-yehang-t1" to 9.2f, "al-yehang-t2" to 8.6f, "al-yehang-t4" to 9.0f, "al-harbor-t1" to 8.6f, "al-harbor-t2" to 7.8f,
            "al-harbor-t3" to 9.1f, "al-harbor-t5" to 7.8f, "al-glass-t1" to 8.1f, "al-glass-t2" to 7.4f, "al-glass-t9" to 8.6f,
            "al-glass-t5" to 7.2f, "al-velvet-t1" to 7.2f, "al-blue-t1" to 7.6f,
        )
        ratings.forEach { (id, score) ->
            app.store.putRating(
                com.gpo.yoin.desktop.data.LocalRating(
                    account.id, "subsonic", id, score, com.gpo.yoin.shared.data.TrackRatingScale.serverStars(score), needsSync = false,
                ),
            )
        }
    }

    private fun seedMarks(app: YoinApp) {
        val s = "subsonic:"
        val notes = mapOf(
            "al-yehang-t1" to listOf(Note(atMs = 36_000, text = "我把名字留在潮水里 — the line that made me stay"), Note(atMs = 92_000, text = "the hum under the second verse")),
            "al-harbor-t1" to listOf(Note(atMs = 34_000, text = "Static opening before the drums"), Note(atMs = 72_000, text = "the kick finally lands here")),
            "al-glass-t9" to listOf(Note(atMs = 12_000, text = "The drum machine sounds like rain on a tin roof"), Note(atMs = 112_000, text = "Every light a word I never said — sing this one quietly")),
            "al-glass-t2" to listOf(Note(atMs = 20_000, text = "Intro · loud drums like Glass Orchard")),
        )
        app.store.update { d ->
            d.copy(
                notes = notes.mapKeys { s + it.key },
                albumNotes = mapOf(
                    "subsonic:album:al-harbor" to listOf(Note(text = "Warm harbor mornings; the brass sits just behind the voice.")),
                    "subsonic:album:al-glass" to listOf(Note(text = "Warmer than Slow Tide.")),
                ),
            )
        }
    }
}
