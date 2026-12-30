package com.gpo.yoin.desktop.app

import com.gpo.yoin.desktop.data.InboxEntryRecord
import com.gpo.yoin.desktop.data.InboxImageSongRecord
import com.gpo.yoin.desktop.data.MusicLibrary
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.inbox_image_add_all_count
import com.gpo.yoin.desktop.res.inbox_image_add_all_left_out
import com.gpo.yoin.desktop.res.inbox_image_add_all_none
import com.gpo.yoin.shared.inbox.image.AccountAsking
import com.gpo.yoin.shared.inbox.image.ImageSongJudge
import com.gpo.yoin.shared.inbox.image.ImageVerdict
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString

/*
 * 全部收进歌单 (YOI-97, Android `InboxImageViewModel.addAllToPlaylist`): every song found on a picture into a playlist in
 * one go, through the same Add to playlist popover as a song or an album. Playlists are the account in use's, so each
 * song is taken as that account has it: a song found there as it is, one found in another account looked for here by
 * its name (the picture's judge has the last word). What this account hasn't got is left out, and the popover says so.
 */

/** The songs of a picture as the account in use has them, and how many of the found ones it hasn't got. */
internal data class PictureTracks(val tracks: List<TrackItem>, val missing: Int)

private const val ADD_ALL_SEARCH_DEPTH = 5

internal suspend fun pictureTracks(
    lib: MusicLibrary,
    activeAccount: String?,
    songs: List<InboxImageSongRecord>,
    readText: String,
    judge: ImageSongJudge = ImageSongJudge(),
    asking: AccountAsking = AccountAsking(restOf = ::restMsOf),
): PictureTracks {
    val tracks = songs.mapNotNull { song ->
        if (song.accountId == activeAccount && song.source == lib.source) {
            TrackItem(
                lib.restoreTrack(DesktopTrack(song.mediaId, song.source, song.title, song.artist, song.album, song.coverRef?.let { lib.coverUrl(it) })),
                coverRef = song.coverRef,
            )
        } else {
            val title = song.title.ifBlank { song.candidateTitle.orEmpty() }.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val artist = song.artist.ifBlank { song.candidateArtist.orEmpty() }.takeIf(String::isNotBlank)
            val found = asking.ask(lib, ImageSongJudge.ACCOUNT_TIMEOUT_MS) {
                lib.search(listOfNotNull(title, artist).joinToString(" ")).songs.take(ADD_ALL_SEARCH_DEPTH)
                    .firstOrNull { judge.verdict(title, artist, readText, it.track.title, it.track.artist) == ImageVerdict.Found }
            }
            (found as? AccountAsking.Answer.Given)?.value
        }
    }
    val distinct = tracks.distinctBy { it.track.id }
    return PictureTracks(distinct, songs.size - tracks.size)
}

/**
 * The popover header's count: [subtitle] (找到 3 首) when every song goes in; with some left out, only those that do
 * (可加入 2 首), as the line under it says what's left out.
 */
internal suspend fun addAllHeader(found: PictureTracks, subtitle: String): String =
    if (found.missing > 0) getPluralString(Res.plurals.inbox_image_add_all_count, found.tracks.size, found.tracks.size) else subtitle

/** 全部收进歌单: the songs found on [entry] in the Add to playlist popover at [anchor], titled [title] / [subtitle]. */
fun YoinApp.inboxImageAddAll(entry: InboxEntryRecord, title: String, subtitle: String, anchor: String) {
    val image = entry.image ?: return
    val lib = library.value?.takeIf { it.playlistWrites } ?: return
    val songs = image.stuck
    if (songs.isEmpty() || entry.id in inboxAddingAllIds) return
    inboxAddingAllIds += entry.id
    launch {
        try {
            val found = pictureTracks(lib, store.data.value.activeAccount?.id, songs, image.text)
            if (found.tracks.isEmpty()) {
                showSnack(getString(Res.string.inbox_image_add_all_none))
                return@launch
            }
            // What's left out is said in the popover, under its header: a snack as it opens would go unseen.
            val note = if (found.missing > 0) getPluralString(Res.plurals.inbox_image_add_all_left_out, found.missing, found.missing) else null
            val header = addAllHeader(found, subtitle)
            if (library.value === lib) {
                menu = null
                popover = Popover.AddToPlaylist(PlaylistTarget(title, header, null, null, note) { found.tracks }, anchor)
            }
        } finally {
            inboxAddingAllIds -= entry.id
        }
    }
}
