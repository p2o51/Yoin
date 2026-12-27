package com.gpo.yoin.shared.data.plex

import com.gpo.yoin.shared.data.StreamQuality
import com.gpo.yoin.shared.data.subsonic.platformHttpEngine
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpMethod
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.io.readByteArray
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Live check against a real Plex server through the platform engine. Not a test by itself: `PlexLiveSmokeTest` in
 * androidHostTest / iosTest calls it only when the variables below are set, so normal runs skip it.
 *
 *     YOIN_PLEX_SMOKE_URL=http://127.0.0.1:32400 YOIN_PLEX_SMOKE_TOKEN=… \
 *       ./gradlew :shared:testAndroidHostTest --tests '*PlexLiveSmokeTest*' --info | grep smoke
 *
 * [ENV_URL] and [ENV_TOKEN] are a server's address and that server's token. [ENV_ACCOUNT_TOKEN], alone or as well,
 * is the account's: it reads the user and the servers from plex.tv and connects to the first one as the app would.
 * With [ENV_WRITES]=1 it also rates a song, puts the rating back, and sends a timeline. For the iOS simulator put
 * SIMCTL_CHILD_ before each name. The log has titles in it, but no token and no address.
 */
internal object PlexLiveSmoke {
    const val ENV_URL = "YOIN_PLEX_SMOKE_URL"
    const val ENV_TOKEN = "YOIN_PLEX_SMOKE_TOKEN"
    const val ENV_ACCOUNT_TOKEN = "YOIN_PLEX_SMOKE_ACCOUNT_TOKEN"
    const val ENV_WRITES = "YOIN_PLEX_SMOKE_WRITES"

    private val identity = PlexIdentity("yoin-live-smoke", "0", "Test", null, "Yoin smoke test", null)

    /** Runs what the variables ask for; one line per step for the test log. */
    suspend fun run(env: (String) -> String?): List<String> = withContext(Dispatchers.Default) {
        fun read(name: String) = env(name)?.takeIf { it.isNotBlank() }
        val log = mutableListOf<String>()
        val writes = read(ENV_WRITES) == "1"
        read(ENV_ACCOUNT_TOKEN)?.let { account(PlexToken(it), writes, log) }
        val url = read(ENV_URL)
        val token = read(ENV_TOKEN)
        if (url != null && token != null) {
            val connection = PlexConnection(url.trimEnd('/'), PlexConnectionKind.LOCAL)
            val server = PlexServer(serverId(connection), "smoke", true, null, PlexToken(token), listOf(connection))
            assertEquals(connection, PlexConnector(identity).connect(server))
            server(server, connection, writes, log)
        }
        log
    }

    private suspend fun serverId(connection: PlexConnection): String {
        val http = PlexHttp(identity, engine = null)
        val answer = http.send(HttpMethod.Get, connection.uri + "/identity", token = null).container()
        http.close()
        return assertNotNull(answer.machineIdentifier)
    }

    private suspend fun account(token: PlexToken, writes: Boolean, log: MutableList<String>) {
        val account = PlexAccountClient(identity)
        val user = account.user(token)
        log += "user: read, pass=${user.hasPass}"
        val servers = account.servers(token)
        log += "servers: ${servers.size}, addresses " +
            servers.map { s -> s.connections.map { "${it.kind} ${if (it.isSecure) "https" else "http"}" } }
        val server = servers.first()
        val connection = PlexConnector(identity).connect(server)
        log += "connected: ${connection.kind}, secure=${connection.isSecure}"
        server(server, connection, writes, log)
        account.close()
    }

    private suspend fun server(
        server: PlexServer,
        connection: PlexConnection,
        writes: Boolean,
        log: MutableList<String>,
    ) {
        val c = PlexClient(server, connection, identity)
        try {
            val library = c.libraries().first()
            log += "libraries: first is ${library.title}"

            val index = c.artistIndex(library.id)
            log += "artistIndex: ${index.size} groups, ${index.sumOf { it.artists.size }} artists"
            val artist = assertNotNull(c.artist(index.first().artists.first().id))
            assertTrue(artist.albums.isNotEmpty(), "artist's albums")
            log += "artist: ${artist.artist.name}, ${artist.albums.size} albums"

            PlexAlbumOrder.entries.forEach { order ->
                val page = c.albums(library.id, order, 0, 5)
                log += "albums($order): ${page.items.size} of ${page.total}, next=${page.nextStart}"
            }
            PlexTrackOrder.entries.forEach { order ->
                val page = c.tracks(library.id, order, 0, 5)
                log += "tracks($order): ${page.items.size} of ${page.total}, next=${page.nextStart}"
            }
            val second = c.tracks(library.id, PlexTrackOrder.TITLE, 5, 5).items
            assertTrue(second.none { it in c.tracks(library.id, PlexTrackOrder.TITLE, 0, 5).items }, "pages overlap")

            val newest = c.albums(library.id, PlexAlbumOrder.NEWEST, 0, 5).items.first()
            val album = assertNotNull(c.album(newest.id.rawId))
            assertTrue(album.tracks.isNotEmpty(), "album songs")
            log += "album: ${album.album.name}, ${album.tracks.size} songs, type=${album.album.releaseType}, " +
                "discs=${album.tracks.map { it.song.disc }.distinct()}"

            val track = assertNotNull(c.track(album.tracks.first().id.rawId))
            log += "track: ${track.song.suffix} ${track.song.bitRate} kbps, audio=${track.song.audio}, " +
                "lasting guid=${track.id.hasLastingGuid}, rating=${track.rating}"
            track.id.guid?.takeIf { track.id.hasLastingGuid }?.let { guid ->
                log += "trackByGuid: found=${c.trackByGuid(guid, library.id) != null}"
            }

            val found = c.search(album.album.name.take(4), library.id, 5)
            log += "search: ${found.artists.size}/${found.albums.size}/${found.tracks.size}"

            val playlists = c.playlists()
            log += "playlists: ${playlists.size}"
            playlists.firstOrNull()?.let { log += "playlist: ${c.playlist(it.id.rawId)?.tracks?.size} songs" }

            var words: String? = null
            for (song in c.tracks(library.id, PlexTrackOrder.NEWEST, 0, 30).items) {
                val lyrics = c.lyrics(song.id.rawId) ?: continue
                words = "synced=${lyrics.synced} lines=${lyrics.lines.size}"
                break
            }
            log += "lyrics: ${words ?: "none among the 30 newest songs"}"

            c.artwork(album.album.coverArtId, 300)?.let { log += "artwork 300: ${load(it)}" }
            c.artwork(album.album.coverArtId, null)?.let { log += "artwork original: ${load(it)}" }
            listOf(StreamQuality.Original to 0L, StreamQuality.Kbps128 to 0L, StreamQuality.Kbps128 to 30_000L)
                .forEachIndexed { i, (quality, offset) ->
                    val stream = c.stream(track.id.rawId, quality, null, PlexNetwork.LAN, "yoin-smoke-$i", offset)
                    log += "stream $quality from $offset ms: transcoded=${stream.transcoded} ${load(stream.address)}"
                }

            if (writes) {
                c.rate(track.id.rawId, 7f)
                assertEquals(7f, c.track(track.id.rawId)?.rating)
                c.rate(track.id.rawId, null)
                log += "rate: 7 read back; cleared reads ${c.track(track.id.rawId)?.rating}"
                c.rate(track.id.rawId, track.rating)
                val end = c.timeline(track.id.rawId, PlexPlayState.STOPPED, 0, 1_000, "yoin-smoke-0")
                log += "timeline: sent, termination=$end"
            }
        } finally {
            c.close()
        }
    }

    /** The first 64 KB, with the token in a header as the apps should send it. */
    private suspend fun load(address: PlexMediaAddress): String = HttpClient(platformHttpEngine()).use { http ->
        http.prepareGet(address.url) { address.headers.forEach { (k, v) -> header(k, v) } }.execute { answer ->
            assertTrue(answer.status.value in 200..299, "HTTP ${answer.status.value}")
            val bytes = answer.bodyAsChannel().readRemaining(65_536).readByteArray().size
            assertTrue(bytes > 0, "empty answer")
            "${answer.status.value} ${answer.headers["Content-Type"]}, read $bytes bytes"
        }
    }
}
