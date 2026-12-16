package com.gpo.yoin.desktop.share

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import com.gpo.yoin.desktop.ported.component.DashedRule
import com.gpo.yoin.desktop.ported.component.NoteInk
import com.gpo.yoin.desktop.ported.component.ScoreCookie
import com.gpo.yoin.desktop.ported.component.noteText
import com.gpo.yoin.desktop.ported.theme.googleSansFlex
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.share_card_about_eyebrow
import com.gpo.yoin.desktop.res.share_card_ai_generic
import com.gpo.yoin.desktop.res.share_card_ai_sign
import com.gpo.yoin.desktop.res.share_card_from_service
import com.gpo.yoin.desktop.res.share_card_written
import com.gpo.yoin.shared.share.ShareAbout
import com.gpo.yoin.shared.share.ShareCredit
import com.gpo.yoin.shared.share.ShareFormat
import com.gpo.yoin.shared.share.ShareNote
import com.gpo.yoin.shared.share.ShareRole
import com.gpo.yoin.shared.share.ShareTone
import com.gpo.yoin.shared.share.YoinShareCards
import com.gpo.yoin.symbols.YoinSymbols
import org.jetbrains.compose.resources.stringResource

/*
 * The share images the desktop draws (Android ShareCards.kt / AlbumShareCards.kt, the same sizes, type and colours): a
 * song's About as the Receipt, a song's note as Big type, the album's About and your album review (YOI-94). The
 * other layouts (Quote, Liner, Clipping, Timeline and the lyrics' four) aren't drawn on the desktop yet.
 */

/** What an image is of; its colour role decides the tone it opens on. */
enum class ShareImageKind(val role: ShareRole) {
    SongAbout(ShareRole.Ai),
    SongNote(ShareRole.Own),
    AlbumAbout(ShareRole.Ai),
    AlbumReview(ShareRole.Own),
}

/** A song as its images show it; [about] and [note] are what it has to share (null = that tab isn't offered). */
@Immutable
data class SongShareContent(
    val title: String,
    val artist: String,
    val cover: ImageBitmap?,
    val about: ShareAbout?,
    val note: ShareNote?,
)

/**
 * An album as its images show it: the About ([aboutCredits], [aboutParagraph]; [serviceName] when the paragraph is the
 * service's own notes, e.g. Apple Music) and your review ([review], [score] — yours, else the songs' average
 * ([scoreIsAverage]) — and when the review was last written).
 */
@Immutable
data class AlbumShareContent(
    val title: String,
    val artist: String,
    val year: Int?,
    val cover: ImageBitmap?,
    val aboutCredits: List<ShareCredit> = emptyList(),
    val aboutParagraph: String? = null,
    val serviceName: String? = null,
    val review: String? = null,
    val score: Float? = null,
    val scoreIsAverage: Boolean = false,
    val writtenAt: Long? = null,
)

/** The kinds [song] has something for, in the phone's tab order (About, Note). */
fun SongShareContent.kinds(): List<ShareImageKind> = buildList {
    if (about != null && (about.paragraph != null || about.credits.any { !it.fact })) add(ShareImageKind.SongAbout)
    if (note != null && note.content.isNotBlank()) add(ShareImageKind.SongNote)
}

/** The kinds [album] has something for ([YoinShareCards.albumTabs]: About, Review). */
fun AlbumShareContent.kinds(): List<ShareImageKind> =
    YoinShareCards.albumTabs(aboutParagraph, review, score != null).map {
        when (it) {
            com.gpo.yoin.shared.share.AlbumShareTab.About -> ShareImageKind.AlbumAbout
            com.gpo.yoin.shared.share.AlbumShareTab.Review -> ShareImageKind.AlbumReview
        }
    }

/** One image of [kind] at its logical size in [format] and [tone]: a song's from [song], an album's from [album]. */
@Composable
fun ShareImage(
    kind: ShareImageKind,
    format: ShareFormat,
    tone: ShareTone,
    song: SongShareContent? = null,
    album: AlbumShareContent? = null,
    modifier: Modifier = Modifier,
) {
    ShareCardFrame(format, tone, kind.role, modifier) { colors, story ->
        when (kind) {
            ShareImageKind.SongAbout -> song?.let { SongAboutBody(it, colors) }
            ShareImageKind.SongNote -> song?.let { SongNoteBody(it, colors) }
            ShareImageKind.AlbumAbout -> album?.let { AlbumAboutBody(it, colors, story) }
            ShareImageKind.AlbumReview -> album?.let { AlbumReviewBody(it, colors, story) }
        }
    }
}

// ── a song ─────────────────────────────────────────────────────────────────────────────────────────────────────────

/** About as a receipt: the song, the credits between dashed rules, the paragraph, then the mark and the AI's sign. */
@Composable
private fun SongAboutBody(song: SongShareContent, colors: ShareCardColors) {
    val about = song.about ?: return
    Column(Modifier.fillMaxWidth()) {
        ShareHead(song.title, song.artist, song.cover, colors)
        if (about.credits.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            about.credits.forEachIndexed { i, credit ->
                if (i > 0) DashedRule(color = colors.content.copy(alpha = 0.3f))
                CreditRow(credit, colors, labelWidth = 88.dp)
            }
        }
        about.paragraph?.let { paragraph ->
            Text(
                about.heading, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = colors.content,
                modifier = Modifier.padding(top = 16.dp),
            )
            Text(
                shareBold(paragraph), style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp), color = colors.content,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        Spacer(Modifier.height(24.dp))
        ShareFoot(colors, sign = if (about.aiContent) ({ AiSign(colors) }) else null)
    }
}

/** A note in large type: the song, the moment it's pinned to, the words, then the mark and when it was written. */
@Composable
private fun SongNoteBody(song: SongShareContent, colors: ShareCardColors) {
    val note = song.note ?: return
    Column(Modifier.fillMaxWidth()) {
        ShareHead(song.title, song.artist, song.cover, colors)
        note.positionMs?.let { at -> TimeChip(YoinShareCards.time(at), colors, Modifier.padding(top = 20.dp)) }
        Text(
            noteText(note.content, NoteInk(colors.content)),
            // Lighter than a lyric line, so the note's own **bold** reads.
            style = TextStyle(fontFamily = googleSansFlex(), fontSize = 21.sp, lineHeight = 1.38.em, fontWeight = FontWeight.Normal),
            color = colors.content,
            modifier = Modifier.padding(top = if (note.positionMs != null) 12.dp else 20.dp),
        )
        Spacer(Modifier.height(24.dp))
        ShareFoot(colors, sign = { ShareSignText(stringResource(Res.string.share_card_written, shareDate(note.createdAt)), colors.secondary) })
    }
}

/** ▶ 1:05 on a 12% pill of the ink. */
@Composable
private fun TimeChip(text: String, colors: ShareCardColors, modifier: Modifier = Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.height(26.dp).clip(RoundedCornerShape(13.dp)).background(colors.content.copy(alpha = 0.12f))
            .padding(start = 8.dp, end = 10.dp),
    ) {
        Icon(YoinSymbols.PlayFilled, contentDescription = null, tint = colors.content, modifier = Modifier.size(12.dp))
        Spacer(Modifier.width(4.dp))
        Text(
            text, style = TextStyle(fontFamily = googleSansFlex(), fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
            color = colors.content, maxLines = 1, softWrap = false,
        )
    }
}

/** "✦ 由 AI 整理": the desktop can't tell which AI the phone used, so it signs with the generic name. */
@Composable
private fun AiSign(colors: ShareCardColors) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(YoinSymbols.Sparkle, contentDescription = null, tint = colors.secondary, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        ShareSignText(YoinShareCards.aiSign(stringResource(Res.string.share_card_ai_sign), stringResource(Res.string.share_card_ai_generic)), colors.secondary)
    }
}

@Composable
private fun CreditRow(credit: ShareCredit, colors: ShareCardColors, labelWidth: Dp) {
    Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(vertical = 8.dp)) {
        Text(
            credit.label, style = MaterialTheme.typography.labelMedium, color = colors.secondary,
            modifier = Modifier.width(labelWidth).padding(top = 2.dp, end = 12.dp),
        )
        Text(
            shareBold(credit.value), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = colors.content, textAlign = TextAlign.End, modifier = Modifier.weight(1f),
        )
    }
}

// ── an album (YOI-94) ──────────────────────────────────────────────────────────────────────────────────────────────

/** About: the eyebrow, the album as the hero with its cover beside it, the credits as a receipt, the paragraph. */
@Composable
private fun AlbumAboutBody(album: AlbumShareContent, colors: ShareCardColors, story: Boolean) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (album.serviceName == null) {
                        Icon(YoinSymbols.Sparkle, contentDescription = null, tint = colors.secondary, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        stringResource(Res.string.share_card_about_eyebrow),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), color = colors.secondary,
                    )
                }
                Text(
                    album.title, style = shareHeroStyle(if (album.title.length > 18) 26f else 32f, 1.12f), color = colors.content,
                    maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp),
                )
                AlbumByline(album, colors, Modifier.padding(top = 6.dp))
            }
            Spacer(Modifier.width(16.dp))
            ShareCover(album.cover, if (story) 84.dp else 76.dp, colors.content, shape = RoundedCornerShape(8.dp))
        }
        val credits = album.aboutCredits.take(YoinShareCards.albumAboutCredits)
        if (credits.isNotEmpty()) {
            Column(Modifier.padding(top = 16.dp)) {
                credits.forEachIndexed { i, credit ->
                    if (i > 0) DashedRule(color = colors.content.copy(alpha = 0.3f))
                    CreditRow(credit, colors, labelWidth = 80.dp)
                }
            }
        }
        album.aboutParagraph?.let { YoinShareCards.albumAboutExcerpt(it, YoinShareCards.albumAboutExcerptBudget) }?.takeIf(String::isNotEmpty)?.let { paragraph ->
            Text(
                shareBold(paragraph), style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp, lineHeight = 23.sp), color = colors.content,
                modifier = Modifier.padding(top = if (credits.isEmpty()) 18.dp else 12.dp),
            )
        }
        Spacer(Modifier.height(24.dp))
        ShareFoot(
            colors,
            sign = {
                val service = album.serviceName
                if (service == null) AiSign(colors) else ShareSignText(stringResource(Res.string.share_card_from_service, service), colors.secondary)
            },
        )
    }
}

/** The artist, then the year, quieter. */
@Composable
private fun AlbumByline(album: AlbumShareContent, colors: ShareCardColors, modifier: Modifier = Modifier, style: TextStyle? = null) {
    val by = listOfNotNull(album.artist.takeIf(String::isNotBlank), album.year?.toString()).joinToString(" · ")
    if (by.isEmpty()) return
    Text(by, style = style ?: MaterialTheme.typography.bodyMedium, color = colors.secondary, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = modifier)
}

/**
 * The review: the cover with the score hanging off its corner, the album beside it, your words at a note's size, then
 * the mark and "写于 …". The score alone draws the cover and the score larger; a review without a score draws none.
 */
@Composable
private fun AlbumReviewBody(album: AlbumShareContent, colors: ShareCardColors, story: Boolean) {
    val review = album.review?.trim()?.takeIf(String::isNotEmpty)
    val scoreOnly = review == null
    val coverSize = when {
        scoreOnly -> 200.dp
        story -> 128.dp
        else -> 112.dp
    }
    val emblem = if (scoreOnly) 96.dp else 72.dp
    val hasEmblem = album.score != null
    Column(Modifier.fillMaxWidth()) {
        if (scoreOnly) {
            Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) { CoverWithScore(album, coverSize, emblem, colors) }
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().padding(top = if (hasEmblem) 36.dp else 20.dp)) {
                Text(
                    album.title, style = shareHeroStyle(24f, 1.18f), color = colors.content, textAlign = TextAlign.Center,
                    maxLines = 3, overflow = TextOverflow.Ellipsis,
                )
                AlbumByline(album, colors, Modifier.padding(top = 6.dp))
            }
        } else {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val gap = if (hasEmblem) emblem * 0.36f + 14.dp else 16.dp
                val cover = min(coverSize, maxWidth - gap - 132.dp).coerceAtLeast(72.dp)
                Row(verticalAlignment = Alignment.Top) {
                    CoverWithScore(album, cover, emblem, colors)
                    Spacer(Modifier.width(gap))
                    Column(Modifier.weight(1f).padding(top = 2.dp)) {
                        Text(
                            album.title, style = shareHeroStyle(if (album.title.length > 16) 19f else 22f, 1.2f), color = colors.content,
                            maxLines = 3, overflow = TextOverflow.Ellipsis,
                        )
                        AlbumByline(album, colors, Modifier.padding(top = 4.dp), MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Text(
                noteText(review, NoteInk(colors.content)),
                style = TextStyle(fontFamily = googleSansFlex(), fontSize = reviewSizeSp(review).sp, lineHeight = 1.42.em, fontWeight = FontWeight.Normal),
                color = colors.content,
                modifier = Modifier.padding(top = if (hasEmblem) 30.dp else 20.dp),
            )
        }
        Spacer(Modifier.height(24.dp))
        val writtenAt = album.writtenAt?.takeIf { review != null }
        ShareFoot(colors, sign = writtenAt?.let { at -> { ShareSignText(stringResource(Res.string.share_card_written, shareDate(at)), colors.secondary) } })
    }
}

/** A short review reads large, a long one at a note's size. */
private fun reviewSizeSp(review: String): Float = when {
    review.length <= 20 -> 24f
    review.length <= 60 -> 21f
    else -> 18f
}

/** The cover with the score hanging off its bottom-right corner, as the scrapbook's opening draws it. */
@Composable
private fun CoverWithScore(album: AlbumShareContent, coverSize: Dp, emblem: Dp, colors: ShareCardColors) {
    Box {
        ShareCover(album.cover, coverSize, colors.content, shape = RoundedCornerShape(10.dp))
        album.score?.let { score ->
            ScoreCookie(
                score, size = emblem, average = album.scoreIsAverage,
                modifier = Modifier.align(Alignment.BottomEnd).offset(x = emblem * 0.36f, y = emblem * 0.36f),
            )
        }
    }
}
