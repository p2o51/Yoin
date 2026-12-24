package com.gpo.yoin.ui.shareelsewhere

import android.app.Activity
import android.content.Context
import android.content.Intent
import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.shareelsewhere.ShareKind
import com.gpo.yoin.data.shareelsewhere.ShareSubject
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json

/**
 * Long-press Share (docs/share-elsewhere.md): opens [ShareElsewhereActivity] over whatever is on screen. Plain
 * Share stays as it was. Not offered for playlists (a private list has no counterpart elsewhere) or for the
 * lyric / note image shares (their Share makes a picture).
 */
object ShareElsewhere {
    internal const val EXTRA_SUBJECT = "share_elsewhere_subject"
    internal val json = Json { ignoreUnknownKeys = true }

    private val panelUp = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** False when the panel couldn't start. */
    fun open(context: Context, subject: ShareSubject): Boolean {
        val intent = Intent(context, ShareElsewhereActivity::class.java)
            .putExtra(EXTRA_SUBJECT, json.encodeToString(ShareSubject.serializer(), subject))
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(intent) }.isSuccess
    }

    /**
     * [open], back once the panel has risen over what it was opened from: a sheet that opens it stays until then, so
     * the page under both doesn't show between them. Back at once when it can't start, and in any case after
     * [PANEL_UP_TIMEOUT_MS].
     */
    suspend fun openAndAwaitUp(context: Context, subject: ShareSubject) = coroutineScope {
        // Listening before the panel starts.
        val up = launch(start = CoroutineStart.UNDISPATCHED) { panelUp.first() }
        if (open(context, subject)) withTimeoutOrNull(PANEL_UP_TIMEOUT_MS) { up.join() }
        up.cancel()
    }

    /** The panel is up, or already gone again. */
    internal fun onPanelUp() {
        panelUp.tryEmit(Unit)
    }

    internal const val PANEL_UP_TIMEOUT_MS = 700L

    /** A song as the panel's subject: [coverUrl] as shown, [webLink] its Spotify / Apple Music page when it has one. */
    fun trackSubject(context: Context, container: AppContainer, track: Track, coverUrl: String?, webLink: String?): ShareSubject =
        ShareSubject(
            kind = ShareKind.Track,
            title = track.title.orEmpty(),
            artist = track.artist,
            album = track.album,
            durationSec = track.durationSec,
            isrc = track.extras[Track.EXTRA_ISRC],
            coverUrl = coverUrl,
            year = track.year,
            sourceName = sourceName(context, container, track.id.provider),
            sourceService = sourceService(track.id.provider)?.name,
            sourceUrl = webLink,
        )

    fun albumSubject(
        context: Context,
        container: AppContainer,
        albumId: String,
        name: String,
        artist: String?,
        year: Int?,
        trackCount: Int?,
        coverUrl: String?,
        webLink: String?,
    ): ShareSubject {
        val provider = MediaId.parseOrNull(albumId)?.provider
        return ShareSubject(
            kind = ShareKind.Album,
            title = name,
            artist = artist,
            year = year,
            trackCount = trackCount,
            coverUrl = coverUrl,
            sourceName = sourceName(context, container, provider),
            sourceService = sourceService(provider)?.name,
            sourceUrl = webLink,
        )
    }

    fun artistSubject(context: Context, container: AppContainer, artistId: String, name: String, coverUrl: String?, webLink: String?): ShareSubject {
        val provider = MediaId.parseOrNull(artistId)?.provider
        return ShareSubject(
            kind = ShareKind.Artist,
            title = name,
            coverUrl = coverUrl,
            sourceName = sourceName(context, container, provider),
            sourceService = sourceService(provider)?.name,
            sourceUrl = webLink,
        )
    }

    private fun sourceService(provider: String?): YoinMusicLinkService? = when (provider) {
        MediaId.PROVIDER_SPOTIFY -> YoinMusicLinkService.Spotify
        MediaId.PROVIDER_APPLE_MUSIC -> YoinMusicLinkService.AppleMusic
        else -> null
    }

    /** "Spotify" / "Apple Music", or the server's own name for a Subsonic / local library ("Lyra"). */
    private fun sourceName(context: Context, container: AppContainer, provider: String?): String? = when (provider) {
        MediaId.PROVIDER_SPOTIFY -> context.getString(R.string.settings_service_name_spotify)
        MediaId.PROVIDER_APPLE_MUSIC -> context.getString(R.string.settings_service_name_apple)
        else -> container.profileManager.activeProfile.value?.displayName
    }
}
