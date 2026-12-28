package com.gpo.yoin.player

import android.content.Context
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Uri
import androidx.annotation.Keep
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.ContentMetadataMutations
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.session.MediaSession
import com.gpo.yoin.data.remote.YoinNetworkCore
import com.gpo.yoin.data.source.plex.PlexSession
import com.gpo.yoin.data.source.plex.PlexSessions
import com.gpo.yoin.data.source.plex.PlexUrls
import com.gpo.yoin.shared.data.plex.PlexClient
import com.gpo.yoin.shared.data.plex.PlexConnectionKind
import com.gpo.yoin.shared.data.plex.PlexErrorKind
import com.gpo.yoin.shared.data.plex.PlexException
import com.gpo.yoin.shared.data.plex.PlexNetwork
import com.gpo.yoin.shared.data.plex.PlexStream
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.runBlocking
import com.gpo.yoin.shared.data.StreamQuality as SharedStreamQuality

/** Where [PlexSongDataSource] gets a song's stream: [PlexSongStreams] for the player, [PlexSingStreams] for Sing. */
internal interface PlexSongOpener {
    /** The whole file is on the device: [song] plays from it. False when it already plays as an mp3. */
    fun pinFile(song: PlexUrls.Song): Boolean

    /**
     * [song]'s stream from [position], which the reader got from an earlier one. An mp3 begins where [mp3Ms] says that
     * is.
     */
    suspend fun open(song: PlexUrls.Song, position: Long, mp3Ms: () -> Long): PlexSongStreams.Opened

    /** [opened]'s file by the server's download way from now on; null when that was it already. */
    fun asDownload(song: PlexUrls.Song, opened: PlexSongStreams.Opened): PlexStream?

    /** The address [song] was opened at stopped working: ask again next time. */
    fun forget(song: PlexUrls.Song)
}

/**
 * Picks a Plex song's stream when the player opens it, by the same rules as [SubsonicStreamResolver]: the network and
 * the output decide the quality, and a song keeps the stream it started with until it has left the player
 * ([retainOnly]). The server has the last word: a file it won't send as it is comes as an mp3.
 *
 * One for the app: Sing reads what the player plays ([sourcesForSing]).
 */
internal class PlexSongStreams(
    private val sessions: PlexSessions,
    private val settings: () -> StreamQualitySettings,
    private val isUnmetered: () -> Boolean,
    private val outputKind: () -> AudioOutputKind,
    private val canDecode: (codec: String) -> Boolean = ::deviceDecodes,
) : PlexSongOpener {
    /** How a song is asked for again, and what the player was given. */
    private class Pin(val quality: SharedStreamQuality, val sourceKbps: Int?, val delivery: StreamDelivery)

    class Opened(val session: PlexSession, val client: PlexClient, val stream: PlexStream) {
        val delivery: StreamDelivery
            get() = StreamDelivery(stream.bitRateKbps, SubsonicServerTraits.FORMAT_MP3.takeIf { stream.transcoded })
    }

    private val pins = ConcurrentHashMap<String, Pin>()

    /** The file's address, kept while the song plays: every seek opens the file again. */
    private val files = ConcurrentHashMap<String, Opened>()

    fun deliveryFor(songRawId: String): StreamDelivery? = pins[songRawId]?.delivery

    fun retainOnly(keepSongIds: Set<String>) {
        pins.keys.retainAll(keepSongIds)
        files.keys.retainAll(keepSongIds)
    }

    @OptIn(UnstableApi::class)
    fun sourcesForPlayer(cache: Cache): DataSource.Factory = sources(cache) { this }

    /** Reads a song as the player has it just then, and changes nothing about how the player goes on. */
    @OptIn(UnstableApi::class)
    fun sourcesForSing(cache: Cache): DataSource.Factory = sources(cache) { PlexSingStreams(this) }

    @OptIn(UnstableApi::class)
    private fun sources(cache: Cache, opener: () -> PlexSongOpener) =
        DataSource.Factory { PlexSongDataSource(opener(), cache, OkHttpDataSource.Factory(sessions.http.media)) }

    override fun pinFile(song: PlexUrls.Song): Boolean {
        val pin = pins.getOrPut(song.rawId) { Pin(SharedStreamQuality.Original, null, StreamDelivery.Original) }
        return !pin.delivery.transcoded
    }

    override fun forget(song: PlexUrls.Song) {
        files.remove(song.rawId)
    }

    override suspend fun open(song: PlexUrls.Song, position: Long, mp3Ms: () -> Long): Opened {
        val session = sessionOf(song)
        val pinned = pins[song.rawId]
        files[song.rawId]?.let { if (it.client === session.client()) return it }
        val playable = song.codec == null || canDecode(song.codec)
        val chosen = pinned?.quality ?: settings().forNetwork(isUnmetered()).forOutput(outputKind()).toShared()
        // A file this device can't decode is only good converted, however small it is.
        val quality = if (playable || chosen != SharedStreamQuality.Original) chosen else SharedStreamQuality.Kbps320
        val sourceKbps = if (!playable) null else if (pinned != null) pinned.sourceKbps else song.sourceKbps
        val offsetMs = if (pinned?.delivery?.transcoded == true) mp3Ms() else 0
        val opened = ask(session, song, quality, sourceKbps, offsetMs)
        val kbps = opened.stream.bitRateKbps
        val delivery = opened.delivery
        if (position > 0 && pinned != null && pinned.delivery != delivery) {
            // The halves of a file and of an mp3 make no song.
            throw PlexStreamChangedException()
        }
        pins[song.rawId] = if (kbps == null) {
            Pin(quality, sourceKbps, delivery)
        } else {
            // Asked for by its rate, whatever the file's: the server must not go back to the file midway.
            Pin(SharedStreamQuality.entries.first { it.maxBitRateKbps == kbps }, sourceKbps = null, delivery)
        }
        if (!opened.stream.transcoded) files[song.rawId] = opened
        return opened
    }

    /**
     * [song] from its start once more, as the player has it: the file at the address the player uses (unless [anew]),
     * or an mp3 of its own at the same rate.
     */
    suspend fun openAgain(song: PlexUrls.Song, anew: Boolean): Opened {
        val session = sessionOf(song)
        val pinned = pins[song.rawId] ?: throw IOException("The player doesn't have this song")
        if (!anew && !pinned.delivery.transcoded) {
            files[song.rawId]?.let { if (it.client === session.client()) return it }
        }
        val opened = ask(session, song, pinned.quality, pinned.sourceKbps, offsetMs = 0)
        if (opened.delivery != pinned.delivery) throw PlexStreamChangedException()
        return opened
    }

    private suspend fun sessionOf(song: PlexUrls.Song): PlexSession =
        sessions.of(song.owner.profileId) ?: throw IOException("No Plex account for this song")

    private suspend fun ask(
        session: PlexSession,
        song: PlexUrls.Song,
        quality: SharedStreamQuality,
        sourceKbps: Int?,
        offsetMs: Long,
    ): Opened = session.call { client ->
        if (client.server.id != song.owner.serverId) {
            throw PlexException(PlexErrorKind.WRONG_SERVER, "The song is on another Plex server")
        }
        // A new id each time: the server ends the conversion an id already names.
        val id = UUID.randomUUID().toString()
        Opened(session, client, client.stream(song.rawId, quality, sourceKbps, networkOf(client), id, offsetMs))
    }

    override fun asDownload(song: PlexUrls.Song, opened: Opened): PlexStream? {
        val stream = opened.stream.asDownload() ?: return null
        files[song.rawId] = Opened(opened.session, opened.client, stream)
        return stream
    }

    private fun networkOf(client: PlexClient): PlexNetwork = when {
        client.connection.kind == PlexConnectionKind.LOCAL -> PlexNetwork.LAN
        isUnmetered() -> PlexNetwork.WAN
        else -> PlexNetwork.CELLULAR
    }

    private fun StreamQuality.toShared(): SharedStreamQuality = SharedStreamQuality.entries.first { it.key == key }

    companion object {
        fun create(context: Context, sessions: PlexSessions): PlexSongStreams {
            val connectivity = context.getSystemService(ConnectivityManager::class.java)
            val audio = context.getSystemService(AudioManager::class.java)
            return PlexSongStreams(
                sessions = sessions,
                settings = { StreamQualityPreference.current(context) },
                isUnmetered = { connectivity?.activeNetworkUnmetered() ?: false },
                outputKind = { audio?.currentOutputKind() ?: AudioOutputKind.Speaker },
            )
        }
    }
}

/**
 * Sing's way to a song the player has open in [playing]: the same file or the same conversion, without choosing, keeping
 * or forgetting anything for the player.
 */
internal class PlexSingStreams(private val playing: PlexSongStreams) : PlexSongOpener {
    private var anew = false

    override fun pinFile(song: PlexUrls.Song): Boolean = playing.deliveryFor(song.rawId)?.transcoded == false

    override suspend fun open(song: PlexUrls.Song, position: Long, mp3Ms: () -> Long): PlexSongStreams.Opened {
        // Its bytes say nothing about time, and a second conversion needn't be the first one's other half.
        if (position > 0 && playing.deliveryFor(song.rawId)?.transcoded == true) {
            throw IOException("A converted song is read once, from its start")
        }
        return playing.openAgain(song, anew)
    }

    override fun asDownload(song: PlexUrls.Song, opened: PlexSongStreams.Opened): PlexStream? = opened.stream.asDownload()

    override fun forget(song: PlexUrls.Song) {
        anew = true
    }
}

/**
 * Plays a [PlexUrls] song. The file as it is goes through the stream [cache] under a name of its own, and once all of
 * it is there it plays with no server to ask. An mp3 made on the way isn't kept: it starts wherever the player asked
 * ([PlexMp3Position]).
 *
 * Opens on the player's loader thread, so it may wait for the server there.
 */
@OptIn(UnstableApi::class)
internal class PlexSongDataSource(
    private val streams: PlexSongOpener,
    private val cache: Cache,
    upstream: DataSource.Factory,
) : DataSource {

    private val network = upstream.createDataSource()
    private val cached = mediaCacheDataSourceFactory(cache, upstream).createDataSource()
    private val stored = CacheDataSource.Factory().setCache(cache).setCacheWriteDataSinkFactory(null).createDataSource()

    private var current: DataSource? = null
    private var song: PlexUrls.Song? = null
    private var uri: Uri? = null

    /** Follows the mp3 being read, and stays after it is closed: the player opens this source again to go on. */
    private var clock: PlexMp3Clock? = null
    private var mp3Headers: Map<String, List<String>>? = null

    override fun addTransferListener(transferListener: TransferListener) {
        network.addTransferListener(transferListener)
        cached.addTransferListener(transferListener)
        stored.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val song = PlexUrls.songOf(dataSpec.uri.toString()) ?: throw IOException("Not a Plex song")
        this.song = song
        uri = dataSpec.uri
        if (isStored(song.fileCacheKey) && streams.pinFile(song)) {
            return stored.openAs(dataSpec.buildUpon().setKey(song.fileCacheKey).build())
        }
        return try {
            runBlocking { openFromServer(song, dataSpec) }
        } catch (e: PlexException) {
            throw if (e.isAuthFailure) PlexSignInOverException(e.message) else IOException(e.message, e)
        } catch (e: InterruptedException) {
            throw InterruptedIOException().apply { initCause(e) }
        }
    }

    private suspend fun openFromServer(song: PlexUrls.Song, dataSpec: DataSpec): Long {
        val opened = open(song, dataSpec.position)
        try {
            return open(song, dataSpec, opened.stream)
        } catch (e: IOException) {
            close(current)
            val status = (e as? HttpDataSource.InvalidResponseCodeException)?.responseCode
            if (status == HTTP_SERVER_ERROR) {
                streams.asDownload(song, opened)?.let { return open(song, dataSpec, it) }
            }
            if (e.isSkip()) throw e
            streams.forget(song)
            if (status == HTTP_NOT_FOUND && !opened.stream.transcoded) {
                // Tagged again or replaced, a file gets another address.
                val now = open(song, dataSpec.position).stream
                if (now.address.url != opened.stream.address.url) return open(song, dataSpec, now)
            }
            val kind = when (status) {
                HTTP_UNAUTHORIZED -> PlexErrorKind.UNAUTHORIZED
                null -> PlexErrorKind.NETWORK
                else -> throw e
            }
            opened.session.recover(opened.client, PlexException(kind, "The song didn't open", status))
            return open(song, dataSpec, open(song, dataSpec.position).stream)
        }
    }

    private suspend fun open(song: PlexUrls.Song, position: Long) = streams.open(song, position) { mp3Ms(position) }

    private fun mp3Ms(position: Long): Long {
        val seekMs = PlexMp3Position.startMs(position)
        val bytes = PlexMp3Position.bytes(position)
        if (bytes == 0L) return seekMs
        return clock?.takeIf { it.seekMs == seekMs }?.msAt(bytes) ?: throw IOException("Nothing says where this mp3 goes on")
    }

    /** The listener went on while the song was opening: the player interrupts its loader, which Media3 wraps. */
    private fun IOException.isSkip(): Boolean =
        generateSequence<Throwable>(this) { it.cause }.any { it is InterruptedIOException && it !is SocketTimeoutException }

    private fun open(song: PlexUrls.Song, dataSpec: DataSpec, stream: PlexStream): Long {
        val real = dataSpec.buildUpon()
            .setUri(Uri.parse(stream.address.url))
            .setHttpRequestHeaders(stream.address.headers)
        if (!stream.transcoded) {
            dropOtherFile(song.fileCacheKey, stream)
            return cached.openAs(real.setKey(song.fileCacheKey).build())
        }
        // It begins at the asked time, so it is read from its own start, and to its end: no length is better than a guess.
        network.openAs(real.setPosition(0).setLength(C.LENGTH_UNSET.toLong()).build())
        val position = dataSpec.position
        clock = PlexMp3Clock(PlexMp3Position.startMs(position), PlexMp3Position.bytes(position), stream.startsAtMs)
        val duration = stream.durationMs ?: song.durationMs
        mp3Headers = mapOf(PlexMp3ExtractorsFactory.DURATION_HEADER to listOf(duration?.toString().orEmpty()))
        return C.LENGTH_UNSET.toLong()
    }

    /**
     * Plex names a file by its part and when it last changed: what [cache] holds of another file under the same id
     * goes, since the halves of two make no song.
     */
    private fun dropOtherFile(key: String, stream: PlexStream) {
        val file = Uri.parse(stream.address.url).path.orEmpty()
        val known = cache.getContentMetadata(key).get(FILE, null as String?)
        if (known == file) return
        val now = ContentMetadataMutations().set(FILE, file)
        if (known != null) {
            cache.removeResource(key)
            now.remove(ContentMetadata.KEY_CONTENT_LENGTH)
        }
        cache.applyContentMetadataMutations(key, now)
    }

    private fun isStored(key: String): Boolean {
        val length = ContentMetadata.getContentLength(cache.getContentMetadata(key))
        return length > 0 && cache.isCached(key, 0, length)
    }

    private fun DataSource.openAs(spec: DataSpec): Long {
        current = this
        return open(spec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = try {
        checkNotNull(current) { "read before open" }.read(buffer, offset, length).also { read ->
            if (read > 0 && mp3Headers != null) clock?.read(buffer, offset, read)
        }
    } catch (e: IOException) {
        song?.let(streams::forget)
        throw e
    }

    /** The song's own address, not the server's: the player reports it in errors and logs. */
    override fun getUri(): Uri? = uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        current?.responseHeaders.orEmpty() + mp3Headers.orEmpty()

    override fun close() {
        try {
            close(current)
        } finally {
            uri = null
            song = null
        }
    }

    private fun close(source: DataSource?) {
        current = null
        mp3Headers = null
        source?.close()
    }

    private companion object {
        const val HTTP_UNAUTHORIZED = 401
        const val HTTP_NOT_FOUND = 404
        const val HTTP_SERVER_ERROR = 500
        const val FILE = "plex_file"
    }
}

/** Media3 has no way into the first ones; ALAC and Dolby's are up to the device. */
@OptIn(UnstableApi::class)
private fun deviceDecodes(codec: String): Boolean = when (codec) {
    "wma", "ape", "wavpack", "dsd", "aiff", "tta", "tak", "mpc" -> false
    "alac" -> hasDecoder(MimeTypes.AUDIO_ALAC)
    "ac3" -> hasDecoder(MimeTypes.AUDIO_AC3)
    "eac3" -> hasDecoder(MimeTypes.AUDIO_E_AC3)
    else -> true
}

/** Media3 keeps the answer. */
@OptIn(UnstableApi::class)
private fun hasDecoder(mime: String): Boolean =
    runCatching { MediaCodecUtil.getDecoderInfos(mime, false, false).isNotEmpty() }.getOrDefault(false)

/**
 * The song's Plex account must be signed in to again. A type of its own, with only a message: the player's error
 * reaches the app through a media session, which makes the cause anew from its class name and that.
 */
@Keep
class PlexSignInOverException(message: String?) : IOException(message)

/** Midway through the file the server only sends an mp3, or the other way round: their halves make no song. */
internal class PlexStreamChangedException : IOException("The Plex server changed how it sends this song")

/**
 * Leaving home mid-song may turn the file into an mp3 ([PlexStreamChangedException]). Prepared again, the player opens
 * the song anew and goes on where it was. Once: it must play before it is helped again.
 */
internal class PlexPlayOnListener(private val player: Player) : Player.Listener {
    private var helped = false

    override fun onPlayerError(error: PlaybackException) {
        if (helped || generateSequence<Throwable>(error) { it.cause }.none { it is PlexStreamChangedException }) return
        helped = true
        player.prepare()
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (isPlaying) helped = false
    }
}

/** Opens [PlexUrls] addresses with [plex] and everything else with [others], which never sees them. */
@OptIn(UnstableApi::class)
internal class PlexOrOtherDataSource(
    private val plex: DataSource,
    private val others: DataSource,
) : DataSource {
    private var current: DataSource? = null

    override fun addTransferListener(transferListener: TransferListener) {
        plex.addTransferListener(transferListener)
        others.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val source = if (PlexUrls.isPlex(dataSpec.uri.toString())) plex else others
        current = source
        return source.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        checkNotNull(current) { "read before open" }.read(buffer, offset, length)

    override fun getUri(): Uri? = current?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = current?.responseHeaders ?: emptyMap()

    override fun close() {
        try {
            current?.close()
        } finally {
            current = null
        }
    }

    class Factory(
        private val plex: DataSource.Factory,
        private val others: DataSource.Factory,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            PlexOrOtherDataSource(plex.createDataSource(), others.createDataSource())
    }
}

/**
 * Media3's own loader for the media session's and the notification's picture, which also finds a Plex cover: the
 * session carries only the cover's [PlexUrls] address.
 */
@OptIn(UnstableApi::class)
internal fun sessionBitmapLoader(context: Context, plexSessions: PlexSessions): DataSourceBitmapLoader {
    val http = PlexOrOtherDataSource.Factory(
        plex = OkHttpDataSource.Factory(plexSessions.imageCalls(YoinNetworkCore.imageClient)),
        others = DefaultHttpDataSource.Factory(),
    )
    return DataSourceBitmapLoader.Builder(context)
        .setDataSourceFactory(DefaultDataSource.Factory(context, http))
        // As MediaSession.Builder sets up the loader it makes itself.
        .setMaximumOutputDimension(MediaSession.getBitmapDimensionLimit(context) * 2 - 1)
        .build()
}
