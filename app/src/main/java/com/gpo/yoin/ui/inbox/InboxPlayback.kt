package com.gpo.yoin.ui.inbox

import android.content.Context
import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxMatch
import com.gpo.yoin.data.inbox.InboxOriginal
import com.gpo.yoin.data.inbox.InboxRepository
import com.gpo.yoin.data.inbox.InboxTemporarySource
import com.gpo.yoin.data.inbox.InboxTemporaryTracks
import com.gpo.yoin.data.inbox.NavidromeShareReader
import com.gpo.yoin.data.inbox.NavidromeShares
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.player.PlaybackState
import com.gpo.yoin.ui.common.AppNotice
import com.gpo.yoin.ui.common.AppNotices
import com.gpo.yoin.ui.common.UiText
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** What the Inbox's rows play (Inbox phase 2): an entry's own audio, or the version one of the accounts has. */
interface InboxRowPlayer {
    /** [entryId]'s own audio from track [startIndex], as temporary tracks; false when it can't play now. */
    suspend fun playOriginal(entryId: String, startIndex: Int = 0): Boolean

    /** The version [profileId] found of [entryId] (the account switched to first when it isn't in use). */
    suspend fun playOn(entryId: String, profileId: String): Boolean

    /** Pause, or go on, whatever plays now. */
    fun togglePause()

    /** Copies a downloadable share's audio (one song's file, else the share's zip) to [target]. */
    suspend fun download(entryId: String, target: android.net.Uri): Boolean = false

    companion object {
        val None: InboxRowPlayer = object : InboxRowPlayer {
            override suspend fun playOriginal(entryId: String, startIndex: Int) = false
            override suspend fun playOn(entryId: String, profileId: String) = false
            override fun togglePause() = Unit
        }
    }
}

/** What plays now, for the rows' playing mark. */
internal fun inboxNowPlaying(states: Flow<PlaybackState>): Flow<InboxNowPlaying?> = states.map { state ->
    val track = state.currentTrack ?: return@map null
    InboxNowPlaying(
        entryId = InboxTemporaryTracks.entryIdOf(track),
        provider = track.id.provider,
        rawId = track.id.rawId,
        isPlaying = state.playWhenReady,
    )
}.distinctUntilChanged()

/** How Now Playing and the queue name where an entry's own audio came from ("Navidrome 分享", "微信文件"). */
internal fun originalFromLabel(context: Context, original: InboxOriginal): String = when (original.type) {
    InboxOriginal.Type.NavidromeShare -> context.getString(R.string.inbox_original_share)
    InboxOriginal.Type.File -> original.appName?.let { context.getString(R.string.inbox_original_file_from, it) }
        ?: context.getString(R.string.inbox_original_file)
}

/**
 * The app's [InboxRowPlayer]. A share is read again before it plays (its track tokens fresh, and whether it is still
 * there): gone, its rows read 已失效 and a notice says so, offering the version an account found when there is one;
 * unreachable, it plays from what was read before. A file plays from its copy.
 */
internal class InboxPlayback(
    private val repository: InboxRepository,
    private val shares: NavidromeShareReader?,
    private val notices: AppNotices,
    private val fromLabel: (InboxOriginal) -> String?,
    /** Starts temporary tracks on the player ([InboxTemporarySource]). */
    private val playTemporary: (tracks: List<Track>, startIndex: Int) -> Unit,
    /** Plays [mediaId] ([kind]) from [profileId], switching to it first. */
    private val playMatch: suspend (profileId: String, kind: InboxKind, mediaId: MediaId, title: String) -> Boolean,
    private val profileName: suspend (profileId: String) -> String?,
    private val togglePlayer: () -> Unit,
    private val fetchTo: suspend (url: String, target: android.net.Uri) -> Boolean = { _, _ -> false },
    /** Where a notice's 播放 <account> 里的 runs (the app's scope: the notice outlives the page). */
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
) : InboxRowPlayer {

    override suspend fun playOriginal(entryId: String, startIndex: Int): Boolean {
        val entry = repository.entry(entryId) ?: return false
        var original = repository.original(entryId) ?: return false
        when (original.type) {
            InboxOriginal.Type.NavidromeShare -> {
                val link = original.share ?: return false
                when (val read = shares?.read(link)) {
                    is NavidromeShareReader.Read.Ok -> {
                        original = NavidromeShares.originalOf(entryId, link, read.info, clock())
                        repository.refreshOriginal(original)
                    }
                    NavidromeShareReader.Read.Gone, NavidromeShareReader.Read.NotAShare -> {
                        repository.markOriginalExpired(entryId)
                        sayExpired(entryId)
                        return false
                    }
                    // Unreachable now: the tokens read before may still play.
                    else -> if (original.expired) {
                        sayExpired(entryId)
                        return false
                    }
                }
            }
            InboxOriginal.Type.File -> if (!original.playable) {
                notices.post(AppNotice(UiText.Res(R.string.inbox_file_missing)))
                return false
            }
        }
        val tracks = InboxTemporaryTracks.of(entry, original, fromLabel(original))
        if (tracks.isEmpty()) {
            notices.post(AppNotice(UiText.Res(R.string.inbox_original_play_failed)))
            return false
        }
        playTemporary(tracks, startIndex.coerceIn(tracks.indices))
        return true
    }

    override suspend fun playOn(entryId: String, profileId: String): Boolean {
        val entry = repository.entry(entryId) ?: return false
        val match = repository.matches(entryId)[profileId] ?: return false
        val found = match.state as? InboxMatch.State.Found ?: return false
        val played = playMatch(profileId, entry.kind, MediaId(match.provider, found.mediaId), found.title)
        if (!played) notices.post(AppNotice(UiText.Res(R.string.inbox_original_play_failed)))
        return played
    }

    override fun togglePause() = togglePlayer()

    override suspend fun download(entryId: String, target: android.net.Uri): Boolean {
        val original = repository.original(entryId)?.takeIf { it.downloadable } ?: return false
        val link = original.share ?: return false
        // Navidrome's own download: the share's files as they are, in a zip (one song too).
        val saved = fetchTo(link.downloadUrl, target)
        notices.post(AppNotice(UiText.Res(if (saved) R.string.inbox_download_saved else R.string.inbox_download_failed)))
        return saved
    }

    /** 分享链接已失效, with 播放 <account> 里的 when an account found it. */
    private suspend fun sayExpired(entryId: String) {
        val found = repository.matches(entryId).entries.firstOrNull { it.value.state is InboxMatch.State.Found }
        val name = found?.let { profileName(it.key) }
        notices.post(
            AppNotice(
                message = UiText.Res(R.string.inbox_share_expired),
                action = if (found != null && name != null) {
                    AppNotice.Action(UiText.Res(R.string.inbox_original_play_on, listOf(name))) {
                        scope.launch { playOn(entryId, found.key) }
                    }
                } else {
                    null
                },
            ),
        )
    }

    companion object {
        private const val SWITCH_WAIT_MS = 4_000L

        fun of(container: AppContainer, context: Context): InboxPlayback = InboxPlayback(
            repository = container.inboxCoordinator.repository,
            shares = NavidromeShareReader.over(com.gpo.yoin.data.remote.YoinNetworkCore.apiClient),
            notices = container.appNotices,
            fromLabel = { originalFromLabel(context, it) },
            playTemporary = { tracks, start ->
                container.playbackManager.play(tracks, start, InboxTemporarySource, ActivityContext.None)
            },
            playMatch = { profileId, kind, mediaId, title -> playMatch(container, profileId, kind, mediaId, title) },
            profileName = { id -> container.profileManager.profiles.first().firstOrNull { it.id == id }?.displayName },
            togglePlayer = { togglePause(container) },
            fetchTo = { url, target -> fetchTo(context, com.gpo.yoin.data.remote.YoinNetworkCore.mediaClient, url, target) },
            scope = container.backgroundScope,
        )

        internal suspend fun playMatch(
            container: AppContainer,
            profileId: String,
            kind: InboxKind,
            mediaId: MediaId,
            title: String,
        ): Boolean {
            val source = use(container, profileId) ?: return false
            return try {
                when (kind) {
                    InboxKind.Album -> {
                        val album = source.library().getAlbum(mediaId) ?: return false
                        if (album.tracks.isEmpty()) return false
                        container.playbackManager.play(
                            album.tracks,
                            0,
                            source,
                            ActivityContext.Album(albumId = mediaId.toString(), albumName = album.name, coverArtId = null),
                        )
                    }
                    else -> {
                        val track = source.library().getTrack(mediaId) ?: return false
                        container.playbackManager.playSingle(track, source)
                    }
                }
                true
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                false
            }
        }

        /** [profileId]'s account, put in use when it isn't; null: it didn't come up in time. */
        internal suspend fun use(container: AppContainer, profileId: String): MusicSource? {
            val profileManager = container.profileManager
            if (profileManager.activeProfileId.value != profileId) profileManager.switchTo(profileId)
            return withTimeoutOrNull(SWITCH_WAIT_MS) {
                profileManager.activeSource.first { it != null && profileManager.activeProfileId.value == profileId }
            }
        }

        /**
         * [tracks], all of them in [profileId]'s account (put in use first), from [start], [positionMs] into it. [origin]
         * names the list they come from, for [com.gpo.yoin.player.PlaybackManager.replaceInQueue].
         */
        internal suspend fun playTracks(
            container: AppContainer,
            profileId: String,
            tracks: List<Track>,
            start: Int,
            origin: String? = null,
            positionMs: Long = 0L,
            paused: Boolean = false,
        ): Boolean {
            if (start !in tracks.indices) return false
            val source = use(container, profileId) ?: return false
            container.playbackManager.play(tracks, start, source, startPositionMs = positionMs, startPaused = paused, origin = origin)
            return true
        }

        internal fun togglePause(container: AppContainer) {
            val manager = container.playbackManager
            if (manager.playbackState.value.playWhenReady) manager.pause() else manager.resume()
        }

        private suspend fun fetchTo(context: Context, client: OkHttpClient, url: String, target: android.net.Uri): Boolean =
            withContext(Dispatchers.IO) {
                runCatching {
                    client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                        if (!response.isSuccessful) return@use false
                        context.contentResolver.openOutputStream(target)?.use { out ->
                            response.body.byteStream().copyTo(out)
                            true
                        } ?: false
                    }
                }.getOrDefault(false)
            }

        /** The file name 下载到手机文件 suggests: the entry's title, as the zip Navidrome sends. */
        fun downloadName(title: String): String =
            title.replace(Regex("""[\\/:*?"<>|]"""), " ").trim().ifEmpty { "Navidrome" } + ".zip"

        const val DOWNLOAD_MIME = "application/zip"
    }
}
