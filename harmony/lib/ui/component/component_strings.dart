import 'package:flutter/widgets.dart';

/// Strings of the shared sheets (queue editing, the song sheet, Add to
/// playlist, the playlist dialogs), English and Simplified Chinese, copied
/// from Android res/values{,-zh-rCN}/strings*.xml (key in the comment).
class ComponentStrings {
  const ComponentStrings._(this.zh);

  final bool zh;

  static ComponentStrings of(BuildContext context) =>
      ComponentStrings._(Localizations.maybeLocaleOf(context)?.languageCode == 'zh');

  static const en = ComponentStrings._(false);

  /// The Explicit "E" after a title, for the screen reader (ExplicitBadge).
  String get explicitBadge => zh ? '含不雅内容' : 'Explicit'; // cmp_explicit_badge_cd

  // Queue sheet editing (strings_component.xml).
  String get keepScreenOn => zh ? '屏幕常亮' : 'Keep screen on'; // np_keep_screen_on
  String get queueClear => zh ? '清除' : 'Clear'; // cmp_queue_clear
  String get queueHintShuffle =>
      zh ? '随机播放已开启：关掉随机后才能调整顺序。' : 'Shuffle is on: turn it off to reorder songs.'; // cmp_queue_hint_shuffle
  String get queueCdRemove => zh ? '从队列移除' : 'Remove from queue'; // cmp_queue_cd_remove
  String queueCdMove(String title) => zh ? '移动 $title' : 'Move $title'; // cmp_queue_cd_move

  // The song sheet (strings_detail.xml, strings_stream_quality.xml).
  String get playNext => zh ? '下一首播放' : 'Play next'; // detail_menu_play_next
  String get addToQueue => zh ? '加入队列' : 'Add to queue'; // detail_menu_add_to_queue
  String get addToPlaylist => zh ? '添加到播放列表' : 'Add to playlist'; // detail_menu_add_to_playlist
  String get favorite => zh ? '收藏' : 'Favorite'; // track_menu_favorite
  String get favorited => zh ? '已收藏' : 'Favorited'; // track_menu_favorited
  String get goToAlbum => zh ? '前往专辑' : 'Go to album'; // track_menu_go_to_album
  String get goToArtist => zh ? '前往艺术家' : 'Go to artist'; // track_menu_go_to_artist
  String goToNamedArtist(String name) => zh ? '前往 $name' : 'Go to $name'; // track_menu_go_to_named_artist
  String get share => zh ? '分享' : 'Share'; // track_menu_share
  String get viewInScrapbook => zh ? '在剪贴簿里查看' : 'View in Scrapbook'; // track_menu_view_in_scrapbook

  /// track_menu_record_notes (plurals): the song sheet's record row.
  String recordNotes(int n) => zh ? '$n 条笔记' : (n == 1 ? '$n note' : '$n notes');

  /// track_menu_record_about (plurals).
  String recordAbout(int n) => zh ? '$n 条关于' : '$n About';

  /// track_menu_record_both: notes, then About. A comma, never a "·".
  String recordBoth(String notes, String about) => zh ? '$notes，$about' : '$notes, $about';

  /// detail_menu_queued (plurals).
  String queued(int n) => zh ? '已将 $n 首加入队列' : (n == 1 ? 'Added $n song to the queue' : 'Added $n songs to the queue');

  /// detail_menu_play_next_count (plurals).
  String playNextCount(int n) => zh ? '接下来将播放 $n 首' : (n == 1 ? '$n song will play next' : '$n songs will play next');

  String get couldntSaveFavorite => zh ? '无法保存到收藏' : "Couldn't save to favorites"; // np_msg_couldnt_save_favorite
  String get couldntRemoveFavorite =>
      zh ? '无法从收藏移除' : "Couldn't remove from favorites"; // np_msg_couldnt_remove_favorite

  // Add to playlist (strings_component.xml, strings_nowplaying.xml).
  String get playlistSheetTitle => zh ? '添加到播放列表' : 'Add to playlist'; // cmp_playlist_sheet_title
  String get playlistNewTitle => zh ? '新建播放列表' : 'New playlist'; // cmp_playlist_new_title
  String get playlistNameLabel => zh ? '名称' : 'Name'; // cmp_playlist_name_label
  String get playlistCreate => zh ? '创建' : 'Create'; // cmp_playlist_create
  String get playlistCancel => zh ? '取消' : 'Cancel'; // cmp_playlist_cancel

  /// cmp_playlist_song_count (plurals).
  String playlistSongCount(int n) => zh ? '$n 首' : (n == 1 ? '$n song' : '$n songs');
  String couldntCreate(String name) => zh ? '无法创建「$name」' : 'Couldn\'t create "$name"'; // np_msg_couldnt_create

  // Add to playlist's Saved in sheet (YOI-49; strings_component.xml, strings_nowplaying.xml).
  String get playlistSavedIn => zh ? '已收进' : 'Saved in'; // cmp_playlist_saved_in
  String get playlistNew => zh ? '新建播放列表' : 'New playlist'; // cmp_playlist_new
  String get playlistFind => zh ? '查找播放列表' : 'Find a playlist'; // cmp_playlist_find
  String get playlistClearFind => zh ? '清除搜索' : 'Clear search'; // cmp_playlist_clear_find
  String get playlistSortRecent => zh ? '最近更新' : 'Recently updated'; // cmp_playlist_sort_recent
  String get playlistSortAlphabetical => zh ? '字母顺序' : 'Alphabetical'; // library_sort_alphabetical
  String get playlistSortAction => zh ? '排序' : 'Sort'; // library_sort_action
  String get playlistFavorites => zh ? '收藏' : 'Favorites'; // cmp_playlist_favorites
  String get playlistChecking => zh ? '正在检查播放列表' : 'Checking playlists'; // cmp_playlist_checking
  String get playlistCloseAndSave => zh ? '关闭并保存' : 'Close and save'; // cmp_playlist_close_and_save
  String get playlistLoading => zh ? '正在读取播放列表…' : 'Loading playlists…'; // cmp_playlist_loading
  String get playlistNone => zh ? '还没有可以添加的播放列表' : 'No playlists you can add to yet'; // cmp_playlist_none
  String get playlistLoadFailed => zh ? '读取播放列表失败' : "Couldn't load playlists"; // cmp_playlist_load_failed
  String playlistNoMatch(String query) =>
      zh ? '没有叫「$query」的播放列表。' : 'No playlist called “$query”.'; // cmp_playlist_no_match
  String get playlistNewPending => zh ? '新建，完成时创建' : 'New, made when you’re done'; // cmp_playlist_new_pending
  String get playlistPendingChange => zh ? '完成时生效' : 'Changes when you’re done'; // cmp_playlist_pending_change
  String get playlistUpdatedToday => zh ? '今天更新' : 'Updated today'; // cmp_playlist_updated_today
  String get playlistUpdatedYesterday => zh ? '昨天更新' : 'Updated yesterday'; // cmp_playlist_updated_yesterday
  String get playlistUpdatedLastWeek => zh ? '上周更新' : 'Updated last week'; // cmp_playlist_updated_last_week

  /// cmp_playlist_updated_days (plurals).
  String playlistUpdatedDays(int n) => zh ? '$n 天前更新' : (n == 1 ? 'Updated $n day ago' : 'Updated $n days ago');

  /// cmp_playlist_updated_in: [month] 1–12, named as java.time names it (FULL).
  String playlistUpdatedIn(int month) => zh ? '${_zhMonths[month - 1]}更新' : 'Updated in ${_enMonths[month - 1]}';

  static const _enMonths = [
    'January', 'February', 'March', 'April', 'May', 'June', //
    'July', 'August', 'September', 'October', 'November', 'December',
  ];
  static const _zhMonths = ['一月', '二月', '三月', '四月', '五月', '六月', '七月', '八月', '九月', '十月', '十一月', '十二月'];

  String addedTo(String name) => zh ? '已添加到 $name' : 'Added to $name'; // np_msg_added_to

  /// np_msg_added_to_more (plurals).
  String addedToMore(String name, int more) =>
      zh ? '已添加到 $name 和另外 $more 个播放列表' : 'Added to $name and $more more';
  String removedFrom(String name) => zh ? '已从 $name 移除' : 'Removed from $name'; // np_msg_removed_from

  /// np_msg_removed_from_more (plurals).
  String removedFromMore(String name, int more) =>
      zh ? '已从 $name 和另外 $more 个播放列表移除' : 'Removed from $name and $more more';

  /// np_msg_updated_playlists (plurals).
  String updatedPlaylists(int n) => zh ? '已更新 $n 个播放列表' : (n == 1 ? 'Updated $n playlist' : 'Updated $n playlists');
  String get playlistUndo => zh ? '撤销' : 'Undo'; // np_msg_playlist_undo
  String get playlistUndone => zh ? '已撤销播放列表的更改' : 'Playlist changes undone'; // np_msg_playlist_undone
  String get playlistUndoPartial =>
      zh ? '有些播放列表的更改无法撤销' : "Some playlist changes couldn't be undone"; // np_msg_playlist_undo_partial
  String couldntAddTo(String name) => zh ? '无法添加到 $name' : "Couldn't add to $name"; // np_msg_couldnt_add_to
  String couldntRemoveFrom(String name) => zh ? '无法从 $name 移除' : "Couldn't remove from $name"; // np_msg_couldnt_remove_from
  String couldntUpdatePlaylists(String names) => zh ? '无法更新 $names' : "Couldn't update $names"; // np_msg_couldnt_update_playlists
  String listJoin(String a, String b) => zh ? '$a、$b' : '$a, $b'; // np_msg_list_join
  String createdButFailed(String name) =>
      zh ? '已创建 $name，但无法添加曲目' : "Created $name but couldn't add tracks"; // np_msg_created_but_failed

  // Library: New playlist (strings_library.xml).
  String get libraryPlaylistFab => zh ? '新建播放列表' : 'New playlist'; // library_playlist_fab
  String libraryPlaylistCreated(String name) => zh ? '已创建「$name」' : 'Created "$name"'; // library_playlist_created
  String libraryPlaylistCreateFailed(String name) =>
      zh ? '无法创建「$name」' : 'Couldn\'t create "$name"'; // library_playlist_create_failed

  // Playlist page: rename and delete (strings_detail.xml).
  String get playlistRename => zh ? '重命名' : 'Rename'; // detail_playlist_rename
  String get playlistDeleteMenu => zh ? '删除' : 'Delete'; // detail_playlist_delete_menu
  String get playlistRenameTitle => zh ? '重命名播放列表' : 'Rename playlist'; // detail_playlist_rename_title
  String get playlistName => zh ? '名称' : 'Name'; // detail_playlist_name
  String get playlistRenameConfirm => zh ? '重命名' : 'Rename'; // detail_playlist_rename_confirm
  String get playlistCancelRename => zh ? '取消' : 'Cancel'; // detail_playlist_cancel_rename
  String get playlistRenamed => zh ? '已重命名' : 'Renamed'; // detail_playlist_renamed
  String get playlistErrorRename => zh ? '无法重命名播放列表' : "Couldn't rename playlist"; // detail_playlist_error_rename
  String get playlistDeleteTitle => zh ? '删除播放列表？' : 'Delete playlist?'; // detail_playlist_delete_title
  String playlistDeleteBody(String name) =>
      zh ? '确定要从资料库中移除「$name」吗？' : '"$name" will be removed from your library.'; // detail_playlist_delete_body
  String get playlistDelete => zh ? '删除' : 'Delete'; // detail_playlist_delete
  String get playlistCancelDelete => zh ? '取消' : 'Cancel'; // detail_playlist_cancel_delete
  String get playlistDeleted => zh ? '已删除播放列表' : 'Playlist deleted'; // detail_playlist_deleted
  String get playlistErrorDelete => zh ? '无法删除播放列表' : "Couldn't delete playlist"; // detail_playlist_error_delete
  String get playlistErrorRemove => zh ? '无法移除曲目' : "Couldn't remove track"; // detail_playlist_error_remove
  String get removeFromPlaylist => zh ? '从播放列表移除' : 'Remove from playlist'; // track_menu_remove_from_playlist
}
