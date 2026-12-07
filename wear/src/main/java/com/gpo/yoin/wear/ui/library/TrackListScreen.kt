package com.gpo.yoin.wear.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.LocalTextStyle
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.gpo.yoin.shared.wear.WearEntity
import com.gpo.yoin.shared.wear.WearPlace
import com.gpo.yoin.shared.wear.WearRatingSteps
import com.gpo.yoin.shared.wear.WearTrackListRules
import com.gpo.yoin.shared.wear.WearTrackRow
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.wear.R
import com.gpo.yoin.wear.data.BrowseProblem
import com.gpo.yoin.wear.data.BrowseState
import com.gpo.yoin.wear.data.WearNotice
import com.gpo.yoin.wear.ui.components.Cover
import com.gpo.yoin.wear.ui.components.InfoChip
import com.gpo.yoin.wear.ui.components.ScoreEmblem
import com.gpo.yoin.wear.ui.components.noticeText

/**
 * An album's or playlist's songs, opened from the Library page (owner, 2026-12-01: 「先补资料库里点进专辑 / 歌单
 * 看歌曲」). The cover, title and artist first (they show at once, from the Library), then Play and Shuffle, then
 * the songs: number, title with the "E" mark, length, and the phone's score when rated. A song plays from there
 * with the album or playlist as its queue, where the next start goes ([place]: the phone, or — P2 — the watch).
 * The crown scrolls; swiping right goes back to the Library where it was.
 */
@Composable
fun TrackListScreen(
    browse: BrowseState,
    starting: Boolean,
    onPlay: (trackId: String?, shuffle: Boolean) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    /** P2: where a start plays, shown when the account can play on the watch; null hides it (phone-only). */
    place: WearPlace? = null,
    /** The song playing now (wherever it plays): its row is lit. */
    currentTrackId: String? = null,
    notice: WearNotice? = null,
    listState: TransformingLazyColumnState = rememberTransformingLazyColumnState(),
) {
    val list = browse.list
    val tracks = list?.tracks.orEmpty()
    val entity = browse.item.entity
    // Which row asked to play: it says "Starting…" until the start lands (or fails).
    var tapped by rememberSaveable { mutableStateOf<String?>(null) }
    val canPlay = tracks.isNotEmpty() && !starting
    ScreenScaffold(scrollState = listState, modifier = modifier) { padding ->
        TransformingLazyColumn(state = listState, contentPadding = padding, modifier = Modifier.fillMaxSize()) {
            item(key = "header") {
                Header(browse, list?.subtitle ?: browse.item.subtitle, notice)
            }
            item(key = "actions") {
                Actions(
                    enabled = canPlay,
                    onPlay = {
                        tapped = PLAY_ALL
                        onPlay(null, false)
                    },
                    onShuffle = {
                        tapped = SHUFFLE
                        onPlay(null, true)
                    },
                )
            }
            if (place != null) {
                item(key = "place") { PlaceLine(place) }
            }
            when {
                tracks.isNotEmpty() -> {
                    itemsIndexed(tracks, key = { index, row -> "t:$index:${row.id}" }) { index, row ->
                        TrackRow(
                            number = WearTrackListRules.number(entity, row, index),
                            row = row,
                            showArtist = entity == WearEntity.PLAYLIST,
                            current = row.id == currentTrackId,
                            starting = starting && tapped == row.id,
                            enabled = !starting,
                            onClick = {
                                tapped = row.id
                                onPlay(row.id, false)
                            },
                        )
                    }
                    val more = WearTrackListRules.more(list!!)
                    if (more > 0) {
                        item(key = "more") {
                            Message(pluralStringResource(R.plurals.wear_tracks_more, more, more))
                        }
                    }
                }
                browse.loading -> item(key = "loading") { Loading() }
                browse.problem != null -> item(key = "problem") { Problem(browse.problem, onRetry) }
            }
        }
    }
}

private const val PLAY_ALL = "\u0000play"
private const val SHUFFLE = "\u0000shuffle"

@Composable
private fun Header(browse: BrowseState, subtitle: String?, notice: WearNotice?) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (notice != null) {
            InfoChip(
                icon = YoinSymbols.Error,
                text = noticeText(notice),
                maxLines = 2,
                modifier = Modifier.padding(bottom = 6.dp),
                container = MaterialTheme.colorScheme.surfaceContainerHigh,
                content = MaterialTheme.colorScheme.onSurface,
            )
        }
        Cover(browse.cover, HEADER_COVER)
        Text(
            text = browse.item.title,
            style = MaterialTheme.typography.titleSmall,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp, start = 8.dp, end = 8.dp),
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        }
    }
}

/** Play (from the first song) and Shuffle, side by side like the phone page's pair. */
@Composable
private fun Actions(enabled: Boolean, onPlay: () -> Unit, onShuffle: () -> Unit) {
    val shuffle = stringResource(R.string.wear_tracks_shuffle)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(
            onClick = onPlay,
            enabled = enabled,
            modifier = Modifier.weight(1f),
            icon = { Icon(YoinSymbols.PlayFilled, contentDescription = null) },
            label = { Text(stringResource(R.string.wear_play), maxLines = 1) },
        )
        FilledTonalIconButton(
            onClick = onShuffle,
            enabled = enabled,
            modifier = Modifier.semantics { contentDescription = shuffle },
        ) {
            Icon(YoinSymbols.Shuffle, contentDescription = null)
        }
    }
}

/** P2: 「在手机上播放」/「在手表上播放」 — where a tap here plays (chosen on the Library page). */
@Composable
private fun PlaceLine(place: WearPlace) {
    Box(Modifier.fillMaxWidth().padding(top = 2.dp), contentAlignment = Alignment.Center) {
        InfoChip(
            icon = if (place == WearPlace.WATCH) YoinSymbols.Headphones else YoinSymbols.Smartphone,
            text = stringResource(if (place == WearPlace.WATCH) R.string.wear_play_on_watch else R.string.wear_play_on_phone),
        )
    }
}

@Composable
private fun TrackRow(
    number: Int,
    row: WearTrackRow,
    showArtist: Boolean,
    current: Boolean,
    starting: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val description = stringResource(R.string.wear_cd_track, number, row.title)
    val length = WearTrackListRules.duration(row.durationMs)
    val secondary = when {
        starting -> stringResource(R.string.wear_starting)
        showArtist -> listOfNotNull(row.artist, length.takeIf { it.isNotEmpty() }).joinToString(" · ")
        else -> length
    }
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = description },
        colors = if (current) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors(),
        icon = {
            Text(
                text = number.toString(),
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = TABULAR),
                textAlign = TextAlign.Center,
                maxLines = 1,
                color = if (current) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(NUMBER_WIDTH),
            )
        },
        secondaryLabel = secondary.takeIf { it.isNotEmpty() }?.let {
            {
                Text(
                    text = it,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = LocalTextStyle.current.copy(fontFeatureSettings = TABULAR),
                )
            }
        },
        label = {
            // The "E" right after the title; the score at the row's end.
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = row.title,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (row.explicit) Explicit()
            }
            row.rating?.let { rating ->
                ScoreEmblem(
                    tenths = WearRatingSteps.tenthsOf(rating),
                    size = EMBLEM_SIZE,
                    fontSize = 8.sp,
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
        },
    )
}

/** The phone's "E" after an explicit song's title. */
@Composable
private fun Explicit() {
    Icon(
        imageVector = YoinSymbols.Explicit,
        contentDescription = stringResource(R.string.wear_cd_explicit),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 3.dp).size(12.dp),
    )
}

@Composable
private fun Loading() {
    val description = stringResource(R.string.wear_tracks_loading)
    Box(
        Modifier.fillMaxWidth().padding(top = 8.dp).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(28.dp))
    }
}

@Composable
private fun Problem(problem: BrowseProblem, onRetry: () -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Message(problemText(problem))
        // Waiting for the phone loads by itself once it's back; the rest can be asked again.
        val retry = problem != BrowseProblem.PHONE_UNREACHABLE && problem != BrowseProblem.WATCH_NEEDS_PHONE
        if (retry) {
            Button(
                onClick = onRetry,
                colors = ButtonDefaults.filledTonalButtonColors(),
                modifier = Modifier.padding(top = 6.dp),
                icon = { Icon(YoinSymbols.Refresh, contentDescription = null) },
                label = { Text(stringResource(R.string.wear_tracks_retry)) },
            )
        }
    }
}

@Composable
private fun problemText(problem: BrowseProblem): String = stringResource(
    when (problem) {
        BrowseProblem.PHONE_UNREACHABLE -> R.string.wear_tracks_phone_away
        BrowseProblem.NO_ACCOUNT -> R.string.wear_tracks_other_account
        BrowseProblem.WATCH_OFFLINE -> R.string.wear_notice_watch_offline
        BrowseProblem.WATCH_NEEDS_PHONE -> R.string.wear_notice_watch_needs_phone
        BrowseProblem.WATCH_SIGNED_OUT -> R.string.wear_notice_watch_signed_out
        BrowseProblem.EMPTY -> R.string.wear_tracks_empty
        BrowseProblem.FAILED -> R.string.wear_tracks_failed
    },
)

@Composable
private fun Message(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

private val HEADER_COVER = 72.dp
private val NUMBER_WIDTH = 22.dp
private val EMBLEM_SIZE = 24.dp
private const val TABULAR = "tnum"
