package com.gpo.yoin.player

import android.content.Context
import android.net.Uri
import androidx.annotation.Keep
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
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
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.runBlocking
import com.gpo.yoin.shared.data.StreamQuality as SharedStreamQuality

/**
 * Picks a Plex song's stream when the player opens it, by the same rules as [SubsonicStreamResolver]: the network and
 * the output decide the quality, and a song keeps the stream it started with until it has left the player
 * ([retainOnly]). The server has the last word: a file it won't send as it is comes as an mp3.
 */
internal class PlexSongStreams(
    private val sessions: PlexSessions,
    private val settings: () -> StreamQualitySettings,
    private val isUnmetered: () -> Boolean,
    private val outputKind: () -> AudioOutputKind,
    private val canDecode: (codec: String) -> Boolean = ::deviceDecodes,
) {
    /** How a song is asked for again, and what the player was given. */
    private class Pin(val quality: SharedStreamQuality, val sourceKbps: Int?, val delivery: StreamDelivery)

    class Opened(val session: PlexSession, val client: PlexClient, val stream: PlexStream)

    private val pins = ConcurrentHashMap<String, Pin>()

    /** The file's address, kept while the song plays: every seek opens the file again. */
    private val files = ConcurrentHashMap<String, Opened>()

    fun deliveryFor(songRawId: String): StreamDelivery? = pins[songRawId]?.delivery

    fun retainOnly(keepSongIds: Set<String>) {
        pins.keys.retainAll(keepSongIds)
        files.keys.retainAll(keepSongIds)
    }

    /** The whole file is on the device: [song] plays from it. False when it already plays as an mp3. */
    fun pinFile(song: PlexUrls.Song): Boolean {
        val pin = pins.getOrPut(song.rawId) { Pin(SharedStreamQuality.Original, null, StreamDelivery.Original) }
        return !pin.delivery.transcoded
    }

    /** The address [song] was opened at stopped working: ask again next time. */
    fun forget(song: PlexUrls.Song) {
        files.remove(song.rawId)
    }

    /**
     * [song]'s stream from byte [position] of what the player already has of it. An mp3 made on the way is constant bit
     * rate, so there a byte is a time and the server starts at it.
     */
    suspend fun open(song: PlexUrls.Song, position: Long): Opened {
        val session = sessions.of(song.owner.profileId) ?: throw IOException("No Plex account for this song")
        val pinned = pins[song.rawId]
        files[song.rawId]?.let { if (it.client === session.client()) return it }
        val playable = song.codec == null || canDecode(song.codec)
        val chosen = pinned?.quality ?: settings().forNetwork(isUnmetered()).forOutput(outputKind()).toShared()
        // A file this device can't decode is only good converted, however small it is.
        val quality = if (playable || chosen != SharedStreamQuality.Original) chosen else SharedStreamQuality.Kbps320
        val sourceKbps = if (!playable) null else if (pinned != null) pinned.sourceKbps else song.sourceKbps
        val offsetMs = pinned?.delivery?.maxBitRateKbps?.let { position * Byte.SIZE_BITS / it } ?: 0
        val opened = session.call { client ->
            if (client.server.id != song.owner.serverId) {
                throw PlexException(PlexErrorKind.WRONG_SERVER, "The song is on another Plex server")
            }
            // A new id each time: the server ends the conversion an id already names.
            val id = UUID.randomUUID().toString()
            Opened(session, client, client.stream(song.rawId, quality, sourceKbps, networkOf(client), id, offsetMs))
        }
        val kbps = opened.stream.bitRateKbps
        val delivery = StreamDelivery(kbps, SubsonicServerTraits.FORMAT_MP3.takeIf { opened.stream.transcoded })
        if (position > 0 && pinned != null && pinned.delivery != delivery) {
            // The halves of a file and of an mp3 make no song.
            throw IOException("The Plex server changed how it sends this song")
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

    /** [opened]'s file by the server's download way from now on; null when that was it already. */
    fun asDownload(song: PlexUrls.Song, opened: Opened): PlexStream? {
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
}

/**
 * Plays a [PlexUrls] song. The file as it is goes through the stream [cache] under a name of its own, and once all of
 * it is there it plays with no server to ask. An mp3 made on the way isn't kept: it starts wherever the player asked.
 *
 * Opens on the player's loader thread, so it may wait for the server there.
 */
@OptIn(UnstableApi::class)
internal class PlexSongDataSource(
    private val streams: PlexSongStreams,
    private val cache: Cache,
    upstream: DataSource.Factory,
) : DataSource {

    private val network = upstream.createDataSource()
    private val cached = mediaCacheDataSourceFactory(cache, upstream).createDataSource()
    private val stored = CacheDataSource.Factory().setCache(cache).setCacheWriteDataSinkFactory(null).createDataSource()

    private var current: DataSource? = null
    private var song: PlexUrls.Song? = null
    private var uri: Uri? = null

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
        val opened = streams.open(song, dataSpec.position)
        try {
            return open(song, dataSpec, opened.stream)
        } catch (e: IOException) {
            close(current)
            val status = (e as? HttpDataSource.InvalidResponseCodeException)?.responseCode
            if (status == HTTP_SERVER_ERROR) {
                streams.asDownload(song, opened)?.let { return open(song, dataSpec, it) }
            }
            val kind = when {
                status == HTTP_UNAUTHORIZED -> PlexErrorKind.UNAUTHORIZED
                status != null || e is InterruptedIOException && Thread.currentThread().isInterrupted -> throw e
                else -> PlexErrorKind.NETWORK
            }
            streams.forget(song)
            opened.session.recover(opened.client, PlexException(kind, "The song didn't open", status))
            return open(song, dataSpec, streams.open(song, dataSpec.position).stream)
        }
    }

    private fun open(song: PlexUrls.Song, dataSpec: DataSpec, stream: PlexStream): Long {
        val real = dataSpec.buildUpon()
            .setUri(Uri.parse(stream.address.url))
            .setHttpRequestHeaders(stream.address.headers)
        val kbps = stream.bitRateKbps ?: return cached.openAs(real.setKey(song.fileCacheKey).build())
        // The mp3 begins at the asked position, so it is read from its own start.
        val length = network.openAs(real.setPosition(0).setLength(C.LENGTH_UNSET.toLong()).build())
        if (length != C.LENGTH_UNSET.toLong() || song.durationMs == null) return length
        // Its length is its time, which gives the player a duration and a way to seek.
        val whole = (song.durationMs + MP3_MARGIN_MS) * kbps / Byte.SIZE_BITS
        return (whole - dataSpec.position).takeIf { it > 0 } ?: C.LENGTH_UNSET.toLong()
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
        checkNotNull(current) { "read before open" }.read(buffer, offset, length)
    } catch (e: IOException) {
        song?.let(streams::forget)
        throw e
    }

    /** The song's own address, not the server's: the player reports it in errors and logs. */
    override fun getUri(): Uri? = uri

    override fun getResponseHeaders(): Map<String, List<String>> = current?.responseHeaders ?: emptyMap()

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
        source?.close()
    }

    private companion object {
        const val HTTP_UNAUTHORIZED = 401
        const val HTTP_SERVER_ERROR = 500

        /** The encoder's own padding, so that the song's end isn't cut. */
        const val MP3_MARGIN_MS = 200L
    }
}

/** Media3 has no way into the first ones; ALAC is up to the device. */
@OptIn(UnstableApi::class)
private fun deviceDecodes(codec: String): Boolean = when (codec) {
    "wma", "ape", "wavpack", "dsd", "aiff", "tta", "tak", "mpc" -> false
    "alac" -> alacDecoder
    else -> true
}

@get:OptIn(UnstableApi::class)
private val alacDecoder: Boolean by lazy {
    runCatching { MediaCodecUtil.getDecoderInfos(MimeTypes.AUDIO_ALAC, false, false).isNotEmpty() }.getOrDefault(false)
}

/**
 * The song's Plex account must be signed in to again. A type of its own, with only a message: the player's error
 * reaches the app through a media session, which makes the cause anew from its class name and that.
 */
@Keep
class PlexSignInOverException(message: String?) : IOException(message)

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
