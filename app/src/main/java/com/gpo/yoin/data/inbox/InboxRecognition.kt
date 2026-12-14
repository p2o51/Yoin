package com.gpo.yoin.data.inbox

import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.recognition.RecognizeLog
import com.gpo.yoin.data.recognition.RecognizedTrack
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import kotlin.coroutines.cancellation.CancellationException

/**
 * A song from the account in use as an Inbox draft: the same draft a search hit makes, the account's own track as
 * the entry's known match there (the other accounts are searched once it is added).
 */
fun inboxSongDraft(track: Track, profileId: String?, origin: InboxOrigin): InboxDraft = InboxDraft(
    kind = InboxKind.Song,
    title = track.title.orEmpty(),
    artist = track.artist.orEmpty(),
    album = track.album,
    artworkUrl = (track.coverArt as? CoverRef.Url)?.url,
    coverKey = (track.coverArt as? CoverRef.SourceRelative)?.let(CoverRef::toStorageKey),
    coverProfileId = profileId,
    isrc = track.extras[Track.EXTRA_ISRC],
    durationSec = track.durationSec,
    origin = origin,
    originProvider = track.id.provider,
    originId = track.id.rawId,
    known = profileId?.let {
        InboxKnownMatch(
            it,
            InboxMatch(
                provider = track.id.provider,
                state = InboxMatch.State.Found(
                    mediaId = track.id.rawId,
                    title = track.title.orEmpty(),
                    detail = track.album,
                    year = track.year,
                    inLibrary = track.isStarred,
                ),
            ),
        )
    },
)

/** An album of the account in use as the Inbox keeps it: already found there (its match known). */
fun inboxAlbumDraft(album: Album, profileId: String?, origin: InboxOrigin): InboxDraft = InboxDraft(
    kind = InboxKind.Album,
    title = album.name,
    artist = album.artist.orEmpty(),
    artworkUrl = (album.coverArt as? CoverRef.Url)?.url,
    coverKey = (album.coverArt as? CoverRef.SourceRelative)?.let(CoverRef::toStorageKey),
    coverProfileId = profileId,
    origin = origin,
    originProvider = album.id.provider,
    originId = album.id.rawId,
    known = profileId?.let {
        InboxKnownMatch(
            it,
            InboxMatch(
                provider = album.id.provider,
                state = InboxMatch.State.Found(
                    mediaId = album.id.rawId,
                    title = album.name,
                    detail = album.artist,
                    year = album.year,
                    trackCount = album.songCount,
                    inLibrary = album.isStarred,
                ),
            ),
        )
    },
)

/** A recognized song resolved to the account in use: its track there, when that account has it. */
data class InboxRecognized(val draft: InboxDraft, val track: Track?)

/**
 * Resolves a recognized song to the account in use with the Inbox's own matching ([InboxMatcher.findTrack]: ISRC
 * first, then title + artist). Found, the draft is that account's track exactly as a search hit would add it
 * ([inboxSongDraft]; the recognizer's ISRC fills in where the account's track has none). Not found, or the account
 * can't be reached, the draft is what the recognizer heard (its Apple Music id kept as where it came from); the
 * add then searches every account in the background, as for any entry.
 */
suspend fun InboxMatcher.resolveRecognized(
    track: RecognizedTrack,
    source: MusicSource?,
    profileId: String?,
): InboxRecognized {
    val meta = MusicLinkMetadata(
        kind = YoinMusicLinkKind.Track,
        title = track.title,
        artist = track.artist,
        album = track.album,
        isrc = track.isrc,
        artworkUrl = track.artworkUrl,
    )
    RecognizeLog.d { "resolving \"${track.title}\" — ${track.artist}; isrc=${track.isrc}; appleMusicId=${track.appleMusicId}; artwork=${track.artworkUrl}" }
    val hit = source?.let {
        try {
            findTrack(meta, it) { step -> RecognizeLog.d { step } }
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            null
        }
    }
    RecognizeLog.d { if (hit != null) "resolved to the account's own track ${hit.id}" else "not in the account in use: adding what was heard" }
    if (hit != null) {
        val draft = inboxSongDraft(hit, profileId, InboxOrigin.Recognized)
        return InboxRecognized(
            draft = draft.copy(
                isrc = draft.isrc ?: track.isrc,
                artworkUrl = draft.artworkUrl ?: track.artworkUrl.takeIf { draft.coverKey == null },
            ),
            track = hit,
        )
    }
    return InboxRecognized(
        draft = InboxDraft(
            kind = InboxKind.Song,
            title = track.title,
            artist = track.artist,
            album = track.album,
            artworkUrl = track.artworkUrl,
            isrc = track.isrc,
            origin = InboxOrigin.Recognized,
            originProvider = track.appleMusicId?.let { MediaId.PROVIDER_APPLE_MUSIC },
            originId = track.appleMusicId,
        ),
        track = null,
    )
}
