import 'package:flutter/widgets.dart';

/// The desktop shell's words, English and Simplified Chinese, copied from Android
/// res/values{,-zh-rCN}/strings_desktop.xml and the shared strings it reuses (key in the comment).
class DesktopStrings {
  const DesktopStrings._(this._zh);

  const DesktopStrings.forLanguage({required bool chinese}) : _zh = chinese;

  final bool _zh;

  static DesktopStrings of(BuildContext context) =>
      DesktopStrings._(Localizations.maybeLocaleOf(context)?.languageCode == 'zh');

  // ── strings_desktop.xml ─────────────────────────────────────────────
  String get layoutTitle => _zh ? '桌面布局' : 'Desktop layout'; // desktop_layout_title
  String get layoutSummary => _zh
      ? '资料库栏、播放条和「正在播放」侧栏，用于 960 × 600 及以上的窗口。「自动」只在桌面窗口里使用；「开启」全屏时也使用。'
      : 'A library rail, a playback bar and a Now Playing panel, for windows of 960 × 600 or larger. Auto uses it '
            'in desktop windows; On also uses it full screen.'; // desktop_layout_summary
  String get layoutAuto => _zh ? '自动' : 'Auto'; // desktop_layout_auto
  String get layoutOn => _zh ? '开启' : 'On'; // desktop_layout_on
  String get layoutOff => _zh ? '关闭' : 'Off'; // desktop_layout_off
  String get forward => _zh ? '前进' : 'Forward'; // desktop_forward
  String get searchPlaceholder => _zh ? '搜索歌曲、专辑、笔记' : 'Search songs, albums, notes'; // desktop_search_placeholder
  String get focus => _zh ? '聚焦' : 'Focus'; // desktop_focus
  String get exitFocus => _zh ? '退出聚焦' : 'Exit Focus'; // desktop_exit_focus
  String get closeScrapbook => _zh ? '关闭剪贴簿' : 'Close scrapbook'; // desktop_close_scrapbook
  String get volume => _zh ? '音量' : 'Volume'; // desktop_volume (HarmonyOS first; not in Android yet)
  String get volumeKeys => _zh ? '增大 / 减小音量' : 'Volume up / down'; // sc_volume (desktopApp)
  String get mute => _zh ? '静音' : 'Mute'; // desktop_mute (HarmonyOS first)
  String get unmute => _zh ? '取消静音' : 'Unmute'; // desktop_unmute (HarmonyOS first)
  // The playback bar, bar v3f (owner 2026-12-05, YOI-43): the ring rates on a long-press; the heart likes on a
  // click and adds to a playlist on a long-press. Copy aligned with Yoin 5.1 / D8 / YOI-141.
  String get likeHold => _zh ? '喜欢\n长按添加到播放列表' : 'Like\nLong-press to add to a playlist'; // desktop_bar_like_hold
  String get unlikeHold =>
      _zh ? '取消喜欢\n长按添加到播放列表' : 'Unlike\nLong-press to add to a playlist'; // desktop_bar_unlike_hold
  String barScore(String score) =>
      _zh ? '你的评分 $score\n长按评分或清除' : 'Your score $score\nLong-press to rate or clear'; // desktop_bar_score
  String get barNotRated => _zh ? '未评分\n长按评分' : 'Not rated\nLong-press to rate'; // desktop_bar_not_rated
  String get ringHint =>
      _zh ? '长按评分圈，再向上拖进评分条' : 'Long-press the ring, then drag up into the bar to rate'; // desktop_bar_ring_hint
  String get panelOpen => _zh ? '打开歌词、关于和笔记' : 'Open lyrics, About and Note'; // desktop_bar_panel_open
  String get panelClose => _zh ? '关闭歌词、关于和笔记' : 'Close lyrics, About and Note'; // desktop_bar_panel_close
  String get rateDragUp => _zh ? '向上拖动评分' : 'Drag up to rate'; // desktop_rate_drag_up
  String get rateRelease => _zh ? '松手评分' : 'Release to rate'; // desktop_rate_release
  String get rateReleaseClear => _zh ? '松手清除' : 'Release to clear'; // desktop_rate_release_clear
  String snackRatedBadge(String score) => _zh ? '评分 $score / 10' : 'Rated $score out of 10'; // snack_rated_badge
  String get albumHint => _zh
      ? '轻点以查看剪贴簿，双击以播放，右键点按以查看更多'
      : 'Click to open the scrapbook, double-click to play, right-click for more'; // desktop_album_hint

  // The Library panel (YOI-93; the Mac app's strings, desktopApp composeResources).
  String get libraryTitle => _zh ? '资料库' : 'Library'; // library_title
  String get librarySearch => _zh ? '搜索资料库' : 'Search library'; // library_search
  String get libraryFullScreen => _zh ? '全屏' : 'Full screen'; // library_full_screen
  String get libraryExitFullScreen => _zh ? '退出全屏' : 'Exit full screen'; // library_exit_full_screen
  String get libraryCollapse => _zh ? '收起资料库' : 'Collapse Library'; // library_collapse
  String get libraryExpand => _zh ? '展开资料库' : 'Expand Library'; // rail_expand
  String get libraryResize => _zh ? '调整资料库宽度' : 'Resize the library'; // library_resize
  String get libraryEmpty => _zh ? '暂无内容' : 'Nothing here yet'; // library_empty
  String get libraryNoMatch => _zh ? '未找到结果' : 'No results found'; // library_empty_search
  String get libraryToggle => _zh ? '收起 / 展开资料库' : 'Collapse / expand the library'; // sc_rail
  String get filterAll => _zh ? '全部' : 'All'; // filter_all
  String get filterPlaylists => _zh ? '播放列表' : 'Playlists'; // filter_playlists
  String get filterAlbums => _zh ? '专辑' : 'Albums'; // filter_albums
  String get filterArtists => _zh ? '艺术家' : 'Artists'; // filter_artists
  String get kindAlbum => _zh ? '专辑' : 'Album'; // kind_album
  String get kindPlaylist => _zh ? '播放列表' : 'Playlist'; // kind_playlist
  String get kindArtist => _zh ? '艺术家' : 'Artist'; // kind_artist

  // A lyric line's menu (the Mac app's strings, desktopApp composeResources).
  String get lyricsPlayFromHere => _zh ? '从这句开始播放' : 'Play from here'; // lyrics_play_from_here
  String get lyricsCopyLine => _zh ? '复制这句' : 'Copy line'; // lyrics_copy_line
  String get lyricsShareImage => _zh ? '分享为图片…' : 'Share as image…'; // lyrics_share_image

  // ── shared strings the shell reuses ─────────────────────────────────
  String get back => _zh ? '返回' : 'Back'; // shortcut_back
  String get home => _zh ? '首页' : 'Home'; // cmp_bar_cd_home
  String get library => _zh ? '资料库' : 'Library'; // cmp_bar_cd_library
  String get search => _zh ? '搜索' : 'Search'; // shortcut_search
  String get keyboardShortcuts => _zh ? '键盘快捷键' : 'Keyboard shortcuts'; // home_tip_keyboard_shortcuts_title
  String get settings => _zh ? '设置' : 'Settings'; // shortcut_settings
  String get nowPlaying => _zh ? '正在播放' : 'Now Playing'; // shortcut_now_playing
  String rated(String score) => _zh ? '评分 $score / 10' : 'Rated $score out of 10'; // cmp_rating_state
  String get unrated => _zh ? '未评分' : 'Not rated'; // cmp_rating_state_unrated
  String get clearRating => _zh ? '清除评分' : 'Clear rating'; // cmp_rating_clear
  String get ratingCleared => _zh ? '已清除评分' : 'Rating cleared'; // np_rating_cleared
  String get nothingPlaying => _zh ? '未在播放' : 'Nothing playing'; // np_empty_nothing_playing
  String get queue => _zh ? '队列' : 'Queue'; // np_pill_queue
  String get devices => _zh ? '设备' : 'Devices'; // np_pill_devices
  String get writeNote => _zh ? '写笔记' : 'Write a note'; // cmp_note_write_bar_cd
  String get close => _zh ? '关闭' : 'Close'; // np_cd_wide_close
  String get editHome => _zh ? '编辑首页' : 'Edit Home'; // home_edit_action_header
  String get add => _zh ? '添加' : 'Add'; // cmp_bar_label_add
  String get undo => _zh ? '撤销' : 'Undo'; // cmp_bar_label_undo
  String get done => _zh ? '完成' : 'Done'; // cmp_bar_label_done
  String get memories => 'Memories'; // home_cd_memories (not translated)
  String get shuffle => _zh ? '随机播放' : 'Shuffle play'; // cmp_play_menu_shuffle
  String get play => _zh ? '播放' : 'Play'; // menu_play (desktopApp)
  String get open => _zh ? '打开' : 'Open'; // menu_open (desktopApp)
}
