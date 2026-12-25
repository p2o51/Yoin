package com.gpo.yoin.ui.home

import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.vector.ImageVector
import com.gpo.yoin.R
import com.gpo.yoin.player.continueon.ContinueOnWindows
import com.gpo.yoin.symbols.YoinSymbols
import java.time.LocalDate
import kotlin.random.Random

/**
 * What Home's bubble says (owner, 2026-10-17 launch sprint): a Memory, as
 * before, or — besides Memories — a short tip: a gesture the app hides, or a
 * detail about it. Tips are true to the app; each names one thing and how to
 * reach it, nothing more.
 */
@Immutable
internal sealed interface BubbleSay {
    /** A memory ([latest]); null = notes kept but no memory yet ("Memories"). */
    data class Memory(val latest: HomeMemoryPill.Latest?) : BubbleSay

    data class Tip(val tip: HomeBubbleTip) : BubbleSay
}

/**
 * The tips, in the order the bubble goes through them. The bubble shows the
 * [title]; a tap opens the tip on its own page with the [text] (owner
 * 2026-10-18: a short line read cut off in the bubble), where it can be
 * marked read. Read tips no longer come up (ui/tips/TipReadStore).
 *
 * [updated] is the day what the tip shows last changed (owner 2026-11-06: new
 * features get a tip, and every tip says when it was last updated). A tip
 * read before that day is unread again, so the bubble brings the change up.
 * A wording change alone keeps the day. The copy itself is Gemini's (owner
 * 2026-11-06: one short line per tip, written by Gemini, never by Claude).
 *
 * A tip about something only a newer Android has names it in [minSdk]; the
 * bubble, the reader and Settings go by [available], never by all entries.
 * A tip whose line names what only two columns do has a [oneColumnText] for
 * devices whose Home never lays out in two (a phone; [shownText]).
 */
internal enum class HomeBubbleTip(
    @StringRes val title: Int,
    @StringRes val text: Int,
    val updated: LocalDate,
    private val symbol: () -> ImageVector,
    private val minSdk: Int = 0,
    @StringRes val oneColumnText: Int? = null,
) {
    // 2026-12-04: the Inbox, Library's first chip (copy: Rebecca). Android first.
    // 2026-12-25: its demo shows the wall of covers and the new add panel.
    Inbox(R.string.home_tip_inbox_title, R.string.home_tip_inbox, day(2026, 12, 25), { YoinSymbols.WatchLater }),
    // 2026-12-23: Library's search and long-press (copy: a draft, waiting for its final wording).
    SearchOtherAccount(R.string.home_tip_search_other_account_title, R.string.home_tip_search_other_account, day(2026, 12, 23), { YoinSymbols.Search }),
    LibraryLongPress(R.string.home_tip_library_long_press_title, R.string.home_tip_library_long_press, day(2026, 12, 23), { YoinSymbols.Library }),
    // 2026-12-23: Now Playing's gestures no tip told of.
    CancelSeek(R.string.home_tip_cancel_seek_title, R.string.home_tip_cancel_seek, day(2026, 12, 23), { YoinSymbols.Undo }),
    FocusGestures(R.string.home_tip_focus_gestures_title, R.string.home_tip_focus_gestures, day(2026, 12, 23), { YoinSymbols.FavoriteFilled }),
    HeartToPlaylist(R.string.home_tip_heart_to_playlist_title, R.string.home_tip_heart_to_playlist, day(2026, 12, 23), { YoinSymbols.Playlist }),
    // 2026-12-23: the Ask card's @ (YOI-94).
    AskAttach(R.string.home_tip_ask_attach_title, R.string.home_tip_ask_attach, day(2026, 12, 23), { YoinSymbols.At }),
    // 2026-12-23: how to turn the desktop layout on, and its album page's clicks (D8's own tip until then). Last of
    // the new ones: a phone's bubble shouldn't lead with a tip for large windows.
    DesktopLayout(R.string.home_tip_desktop_layout_title, R.string.home_tip_desktop_layout, day(2026, 12, 23), { YoinSymbols.Computer }),
    // 2026-12-03: the Library redo (#436) and Magic sharing (#438); their copy is a draft pending review.
    MagicSharing(R.string.home_tip_magic_sharing_title, R.string.home_tip_magic_sharing, day(2026, 12, 3), { YoinSymbols.Share }),
    LibraryCollection(R.string.home_tip_library_collection_title, R.string.home_tip_library_collection, day(2026, 12, 3), { YoinSymbols.Library }),
    SearchByLink(R.string.home_tip_search_by_link_title, R.string.home_tip_search_by_link, day(2026, 11, 29), { YoinSymbols.Search }),
    OpenInYoin(R.string.home_tip_open_in_yoin_title, R.string.home_tip_open_in_yoin, day(2026, 12, 23), { YoinSymbols.Link }),
    AlbumLinks(R.string.home_tip_album_links_title, R.string.home_tip_album_links, day(2026, 11, 29), { YoinSymbols.Link }),
    ShareCards(R.string.home_tip_share_cards_title, R.string.home_tip_share_cards, day(2026, 11, 29), { YoinSymbols.Share }),
    LongPressNote(R.string.home_tip_long_press_note_title, R.string.home_tip_long_press_note, day(2026, 11, 29), { YoinSymbols.EditNote }),
    AlbumArtistLink(R.string.home_tip_album_artist_link_title, R.string.home_tip_album_artist_link, day(2026, 11, 29), { YoinSymbols.Artist }),
    SingMode(R.string.home_tip_sing_mode_title, R.string.home_tip_sing_mode, day(2026, 11, 29), { YoinSymbols.Mic }),
    AlbumAbout(R.string.home_tip_album_about_title, R.string.home_tip_album_about, day(2026, 11, 29), { YoinSymbols.Sparkle }),
    ClearRating(R.string.home_tip_clear_rating_title, R.string.home_tip_clear_rating, day(2026, 11, 29), { YoinSymbols.Delete }),
    AppleMusicSongNames(R.string.home_tip_apple_music_names_title, R.string.home_tip_apple_music_names, day(2026, 11, 23), { YoinSymbols.Translate }),
    NoteMentions(R.string.home_tip_note_mentions_title, R.string.home_tip_note_mentions, day(2026, 11, 23), { YoinSymbols.At }),
    AlbumStickies(R.string.home_tip_album_stickies_title, R.string.home_tip_album_stickies, day(2026, 11, 23), { YoinSymbols.Note }),
    MentionedIn(R.string.home_tip_mentioned_in_title, R.string.home_tip_mentioned_in, day(2026, 11, 23), { YoinSymbols.Link }),
    CloudExportTransfer(
        R.string.home_tip_cloud_export_transfer_title,
        R.string.home_tip_cloud_export_transfer,
        day(2026, 11, 23),
        { YoinSymbols.Cloud },
    ),
    MemorySearch(R.string.home_tip_memory_search_title, R.string.home_tip_memory_search, day(2026, 11, 20), { YoinSymbols.Search }),
    KeyboardShortcuts(R.string.home_tip_keyboard_shortcuts_title, R.string.home_tip_keyboard_shortcuts, day(2026, 11, 13), { YoinSymbols.Keyboard }),
    VolumeLeveling(R.string.home_tip_volume_leveling_title, R.string.home_tip_volume_leveling, day(2026, 11, 13), { YoinSymbols.VolumeUp }),
    HomeScreenWidgets(R.string.home_tip_widgets_title, R.string.home_tip_widgets, day(2026, 12, 23), { YoinSymbols.Library }),
    LibraryRefresh(R.string.home_tip_library_refresh_title, R.string.home_tip_library_refresh, day(2026, 11, 13), { YoinSymbols.Refresh }),
    MemoryLedger(R.string.home_tip_memory_ledger_title, R.string.home_tip_memory_ledger, day(2026, 12, 23), { YoinSymbols.Memory }),
    AiServices(R.string.home_tip_ai_services_title, R.string.home_tip_ai_services, day(2026, 11, 13), { YoinSymbols.Sparkle }),
    Labs(R.string.home_tip_labs_title, R.string.home_tip_labs, day(2026, 12, 23), { YoinSymbols.Insights }),
    SpotifyElsewhere(R.string.home_tip_spotify_elsewhere_title, R.string.home_tip_spotify_elsewhere, day(2026, 11, 10), { YoinSymbols.MusicNote }),
    ContinueOn(R.string.home_tip_continue_on_title, R.string.home_tip_continue_on, day(2026, 12, 24), { YoinSymbols.Tablet }, minSdk = ContinueOnWindows.API),
    LyricHighlight(R.string.home_tip_lyric_highlight_title, R.string.home_tip_lyric_highlight, day(2026, 11, 24), { YoinSymbols.MusicNote }),
    ScreenCorners(R.string.home_tip_screen_corners_title, R.string.home_tip_screen_corners, day(2026, 11, 8), { YoinSymbols.Smartphone }),
    MemoriesAllAccounts(R.string.home_tip_memories_all_accounts_title, R.string.home_tip_memories_all_accounts, day(2026, 11, 8), { YoinSymbols.Memory }),
    SpotifySpeakers(R.string.home_tip_spotify_speakers_title, R.string.home_tip_spotify_speakers, day(2026, 11, 8), { YoinSymbols.Speaker }),
    AccountQuickSwitch(R.string.home_tip_account_quick_switch_title, R.string.home_tip_account_quick_switch, day(2026, 11, 6), { YoinSymbols.Person }),
    MiniPlayerMenu(R.string.home_tip_mini_player_menu_title, R.string.home_tip_mini_player_menu, day(2026, 11, 4), { YoinSymbols.PlayCircle }),
    FocusCover(R.string.home_tip_focus_cover_title, R.string.home_tip_focus_cover, day(2026, 12, 24), { YoinSymbols.OpenInFull }),
    Downloads(R.string.home_tip_downloads_title, R.string.home_tip_downloads, day(2026, 11, 4), { YoinSymbols.Download }),
    EditHome(
        R.string.home_tip_edit_home_title,
        R.string.home_tip_edit_home,
        day(2026, 11, 23),
        { YoinSymbols.DragHandle },
        oneColumnText = R.string.home_tip_edit_home_one_column,
    ),
    PullForMemories(R.string.home_tip_pull_memories_title, R.string.home_tip_pull_memories, day(2026, 10, 17), { YoinSymbols.Memory }),
    CoverMenu(R.string.home_tip_cover_menu_title, R.string.home_tip_cover_menu, day(2026, 12, 23), { YoinSymbols.Album }),
    SongMenu(R.string.home_tip_song_menu_title, R.string.home_tip_song_menu, day(2026, 12, 3), { YoinSymbols.Queue }),
    PlayModes(R.string.home_tip_play_modes_title, R.string.home_tip_play_modes, day(2026, 10, 21), { YoinSymbols.Shuffle }),
    NoteMoments(R.string.home_tip_note_moments_title, R.string.home_tip_note_moments, day(2026, 10, 17), { YoinSymbols.EditNote }),
    LibrarySearch(R.string.home_tip_library_search_title, R.string.home_tip_library_search, day(2026, 10, 17), { YoinSymbols.Search }),
    ScrollEdge(R.string.home_tip_scroll_edge_title, R.string.home_tip_scroll_edge, day(2026, 10, 17), { YoinSymbols.Settings }),
    Name(R.string.home_tip_name_title, R.string.home_tip_name, day(2026, 10, 17), { YoinSymbols.Sparkle }),
    ;

    val icon: ImageVector get() = symbol()

    companion object {
        /** The tips a device on Android [sdk] can use, in the bubble's order. */
        fun available(sdk: Int = Build.VERSION.SDK_INT): List<HomeBubbleTip> = entries.filter { sdk >= it.minSdk }
    }
}

private fun day(year: Int, month: Int, dayOfMonth: Int): LocalDate = LocalDate.of(year, month, dayOfMonth)

/**
 * What the idle bubble says on one of its turns: Memories and tips take turns
 * while there are memories to recall ([memoryTurn] steps through
 * [memoryBubbleSubject]); with none, it is tips only. [tipTurn] steps through
 * the [unreadTips] in order, so every one comes round before one repeats.
 * With every tip read it is memories only; with neither, nothing (null).
 */
internal fun idleBubbleSay(
    pill: HomeMemoryPill?,
    sayMemory: Boolean,
    memoryTurn: Int,
    tipTurn: Int,
    unreadTips: List<HomeBubbleTip> = HomeBubbleTip.entries,
): BubbleSay? {
    val memory = pill.hasSomethingToSay()
    if (memory && (sayMemory || unreadTips.isEmpty())) {
        return BubbleSay.Memory(memoryBubbleSubject(pill, BubbleReason.Idle, memoryTurn))
    }
    if (unreadTips.isEmpty()) return null
    return BubbleSay.Tip(unreadTips[Math.floorMod(tipTurn, unreadTips.size)])
}

/**
 * The bubble's idle rhythm (owner 2026-10-17: 4–5 s 不动就出现，2–3 s 消失，
 * 再过 4–5 s，带一点随机的脉冲): untouched this long, it speaks…
 */
internal val MemoryBubbleIdleRangeMs = 4_000L..5_000L

/**
 * …except the first time while Home's greeting is still up: the mark comes out about 3 s after the
 * greeting and sends it away for good (owner 2026-11-30: 「首页问候语出现一次之后大概3s之后（吉祥物出来唤起胶囊）
 * 就可以往右移动隐藏」), with the same ±0.5 s of pulse.
 */
internal val MemoryBubbleGreetingIdleRangeMs = 2_500L..3_500L

/** The idle wait's range: about 3 s while the greeting is up, else the 4–5 s pulse. */
internal fun memoryBubbleIdleRange(greetingUp: Boolean): LongRange =
    if (greetingUp) MemoryBubbleGreetingIdleRangeMs else MemoryBubbleIdleRangeMs

/** …holds what it said this long, then flies back into the arrow… */
internal val MemoryBubbleChatterDwellRangeMs = 2_000L..3_000L

/**
 * …or, this often, turns into the next thing to say before it goes — the way
 * a line is translated in place — and holds that one too.
 */
internal const val MemoryBubbleChainChance = 0.35f

internal fun LongRange.pick(random: Random): Long = random.nextLong(first, last + 1)
