import 'package:flutter/widgets.dart';

/// Inbox strings, English and Simplified Chinese, copied from Android
/// res/values{,-zh-rCN}/strings_inbox*.xml and strings_share_inbox.xml (key in
/// the comment). Same pattern as [LibraryStrings].
class InboxStrings {
  const InboxStrings._(this.zh);

  final bool zh;

  static InboxStrings of(BuildContext context) =>
      InboxStrings._(Localizations.maybeLocaleOf(context)?.languageCode == 'zh');

  /// For code without a context (the data layer's artist lines, tests).
  static const en = InboxStrings._(false);
  static const zhHans = InboxStrings._(true);

  static InboxStrings forLanguage(String? languageCode) => languageCode == 'zh' ? zhHans : en;

  String get tab => zh ? '收件箱' : 'Inbox'; // inbox_tab
  String get empty => zh ? '遇到想听的歌，都可以先留在这里' : 'Any song you want to hear can wait here'; // inbox_empty
  String get close => zh ? '关闭' : 'Close'; // inbox_cd_close_sheet
  String get addFab => zh ? '添加' : 'Add'; // inbox_add_fab
  String get addToLibrary => zh ? '加入资料库' : 'Add to Library'; // inbox_add_to_library
  String get addedToLibrary => zh ? '已加入资料库' : 'Added to Library'; // inbox_added_to_library
  String get matchNotFound => zh ? '未找到，点按以重新搜索' : 'Not found. Tap to search again'; // inbox_match_not_found
  String get matchSearching => zh ? '正在搜索…' : 'Searching…'; // inbox_match_searching
  String get matchAdd => zh ? '加入' : 'Add'; // inbox_match_add
  String get matchInLibrary => zh ? '已在资料库' : 'In Library'; // inbox_match_in_library
  String get matchesHeader => zh ? '在你的账号中' : 'In your accounts'; // inbox_matches_header
  String matchTracks(int n) => zh ? '$n 首' : (n == 1 ? '$n song' : '$n songs'); // inbox_match_tracks

  // The row's origin word (inbox_source_*).
  String get sourceRecognized => zh ? '听歌识曲' : 'Recognized';
  String get sourceScanned => zh ? '扫码' : 'Scanned';
  String get sourceSearched => zh ? '搜索' : 'Searched';
  String sourceShared(String service) => zh ? '分享自 $service' : 'Shared from $service';
  String sourceLink(String service) => zh ? '$service 链接' : '$service link';
  String get sourceAdded => zh ? '在 Yoin 中添加' : 'Added in Yoin';
  String get sourceText => zh ? '来自文本' : 'From text';
  String get sourcePicked => zh ? '从相册选的' : 'From your photos'; // inbox_source_picked
  String get sourcePasted => zh ? '粘贴的' : 'Pasted'; // inbox_source_pasted

  // The row's age (inbox_time_*); under a minute reads as a minute.
  String timeMinutes(int n) => zh ? '$n 分钟前' : '$n min ago';
  String timeHours(int n) => zh ? '$n 小时前' : '$n h ago';
  String get timeYesterday => zh ? '昨天' : 'Yesterday';
  String timeDays(int n) => zh ? '$n 天前' : '$n days ago';
  String timeWeeks(int n) => zh ? '$n 周前' : '$n wk ago';

  // The "+" sheet.
  String get sheetTitle => zh ? '加入收件箱' : 'Add to Inbox'; // inbox_sheet_title
  String get sheetPaste => zh ? '粘贴链接' : 'Paste link'; // inbox_sheet_paste
  String get sheetPasteHint => zh ? '粘贴音乐链接' : 'Paste a music link'; // inbox_sheet_paste_hint
  String get sheetPasteNoLink => zh
      ? '未识别到音乐链接。请在音乐 App 的分享菜单中复制链接。'
      : "No music link found. Copy the link from the music app's Share menu."; // inbox_sheet_paste_no_link
  String sheetPasteSources(String names) => zh ? '支持 $names 的链接' : 'Works with links from $names';
  String get sheetPasteSourcesSeparator => zh ? '、' : ', ';
  String sheetPasteSourcesMore(String names, int more, int all) =>
      zh ? '支持 $names等 $all 个平台的链接' : 'Works with links from $names and $more more';
  String get sheetSearchHint => zh ? '搜索歌曲、专辑，或粘贴链接、歌单文字' : 'Search songs and albums, or paste a link or a list';
  String get sheetScan => zh ? '扫描专辑条码' : 'Scan album barcode'; // inbox_sheet_scan
  String get sheetScanHint => zh ? 'CD 或黑胶唱片条码' : 'CD or vinyl barcode'; // inbox_sheet_scan_hint
  String get sheetBarcodeDigits => zh ? '输入条码数字' : 'Enter the barcode digits';
  String get sheetBarcodeLookUp => zh ? '查找' : 'Look up';
  String get sheetAdd => zh ? '加入收件箱' : 'Add to Inbox'; // inbox_sheet_add
  String get sheetBarcodeFound => zh ? '由条形码匹配' : 'Matched by barcode'; // inbox_sheet_barcode_found
  String get sheetAdded => zh ? '已在收件箱' : 'In your Inbox'; // inbox_sheet_added
  String get sheetBarcodeNone => zh ? '未找到此条形码对应的专辑' : 'No album found for this barcode'; // inbox_sheet_barcode_none
  String get sheetBarcodeOffline => zh ? '无法连接，请重试。' : "Couldn't connect. Try again."; // inbox_file_offline
  String get sheetBarcodeRetry => zh ? '重试' : 'Retry'; // inbox_identify_retry
  String get sheetScanAgain => zh ? '重新扫描' : 'Scan again'; // inbox_sheet_scan_again
  String get sheetNoAccount => zh ? '先连接一个音乐账号再搜索' : 'Connect an account to search';
  String get sheetNoResults => zh ? '没有找到' : 'Nothing found';
  String get sheetSearchFailed => zh ? '搜索失败' : "Couldn't search";

  // The Open in Yoin card (inbox_card_*).
  String get cardAdd => zh ? '加入收件箱' : 'Add to Inbox';
  String get cardAdded => zh ? '已在收件箱' : 'In your Inbox';
  String get undo => zh ? '撤销' : 'Undo'; // inbox_card_undo

  String get kindSong => zh ? '歌曲' : 'Song'; // inbox_kind_song
  String get kindAlbum => zh ? '专辑' : 'Album'; // inbox_kind_album
  String get kindPlaylist => zh ? '播放列表' : 'Playlist'; // inbox_kind_playlist
  String get kindArtist => zh ? '艺术家' : 'Artist'; // inbox_kind_artist
  String get kindImage => zh ? '图片' : 'Picture'; // inbox_kind_image

  // Full, and the capacity page.
  String get fullBadge => zh ? '收件箱已满' : 'Inbox is full'; // inbox_full_badge_cd
  String get fullTitle => zh ? '收件箱容量' : 'Inbox capacity'; // inbox_full_title
  String fullBody(int n) => zh
      ? '免费的收件箱可以放 $n 首。满了以后，每加一首新的，最早的那首会被移出。'
      : "The free Inbox holds $n ${n == 1 ? 'song' : 'songs'}. Once it's full, each new one replaces the oldest."; // inbox_full_body
  String get fullOk => zh ? '好的' : 'OK'; // inbox_full_ok
  String get fullOption =>
      zh ? '如果想全部留着，也可以解锁无限收件箱。' : "If you'd rather keep them all, you can also unlock an unlimited Inbox.";
  String get fullUnlock => zh ? '解锁无限收件箱' : 'Unlock unlimited Inbox'; // inbox_full_unlock
  String get fullUnavailable => zh ? '暂未开放购买' : "Purchases aren't available yet"; // inbox_full_unavailable
  String footnoteCountCd(int n, int cap) => zh ? '收件箱里有 $n 首，可以放 $cap 首' : '$n in your Inbox, room for $cap';
  String get footnoteLearn => zh ? '了解 Yoin 收件箱容量' : 'Learn more about Yoin Inbox capacity'; // inbox_footnote_learn
  String get debugUnlimited => zh ? '调试 · 无限收件箱' : 'Debug · Unlimited Inbox'; // inbox_debug_unlimited

  String get addFailed => zh ? '未能加入资料库' : "Couldn't add to Library"; // inbox_add_failed
  String get playlistCheck => zh ? '核对歌曲' : 'Check songs'; // inbox_playlist_check
  String get archive => zh ? '归档' : 'Archive'; // inbox_archive
  String get archived => zh ? '已归档' : 'Archived'; // inbox_archived
  String get unarchive => zh ? '移回收件箱' : 'Back to Inbox'; // inbox_unarchive
  String get archiveNote => zh
      ? '免费的收件箱不会保留已归档的内容，几秒内仍可撤销。'
      : "Archived items aren't kept in the free Inbox. You can still undo for a few seconds."; // inbox_archive_note
  String get archiveNoteOk => zh ? '知道了' : 'Got it'; // inbox_archive_note_ok
  String get quickAddAdded => zh ? '已加入收件箱' : 'Added to Inbox'; // inbox_quick_add_added
  String get quickAddMoved => zh ? '已在收件箱，移到了最前面' : 'Already in your Inbox, moved to the top'; // inbox_quick_add_moved
  String get openInYoin => zh ? '在 Yoin 中打开' : 'Open in Yoin'; // inbox_open_in_yoin

  // Kept playlists.
  String playlistFoundCount(int found, int total) => zh ? '找到 $found/$total 首' : 'Found $found/$total';
  String playlistMatchingCount(int done, int total) => zh ? '正在匹配 $done/$total…' : 'Matching $done/$total…';
  String get playlistQueued => zh ? '等待匹配…' : 'Waiting to match…';
  String get playlistNoneFound => zh ? '暂未找到可播歌曲' : 'No playable songs found';
  String get playlistPlay => zh ? '播放' : 'Play';
  String get playlistPlayAll => zh ? '播放全部' : 'Play all';
  String get playlistSave => zh ? '存成歌单' : 'Save playlist';
  String get playlistView => zh ? '查看歌单' : 'View playlist';
  String playlistSaved(String account, String name, int n) =>
      zh ? '已在 $account 创建「$name」（$n 首）' : 'Saved "$name" on $account ($n songs)';
  String get playlistSaveFailed => zh ? '未能创建歌单，请稍后再试' : "Couldn't create playlist";
  String get playlistPlayFailed => zh ? '暂时无法在此账号播放' : "Couldn't start playback on this account";
  String playlistContinueMatch(int n) => zh ? '继续匹配剩余 $n 首' : 'Match remaining $n songs';
  String playlistMatchedSection(int n) => zh ? '已匹配（$n 首）' : 'Matched ($n)';
  String playlistUnmatchedSection(int n) => zh ? '未找到（$n 首）' : 'Not found ($n)';
  String get playlistReplace => zh ? '搜索替换' : 'Replace';
  String get playlistRemove => zh ? '删除' : 'Remove';
  String get playlistSearchTitle => zh ? '搜索替换歌曲' : 'Replace song';
  String get playlistSearchHint => zh ? '搜索歌曲名或艺术家' : 'Search songs or artists';
  String get playlistSearchEmpty => zh ? '没有找到匹配的歌曲' : 'No matching songs';
  String get playlistPickedTag => zh ? '手动替换' : 'Replaced';
  String get playlistEpisode => zh ? '电台节目' : 'Radio episode'; // inbox_playlist_episode
  String get playlistUnreadable => zh ? '暂时读不到这个歌单里的歌' : "Couldn't read this playlist's songs right now";

  // Text lists (inbox_text_list_*).
  String get textListTitle => zh ? '拆成歌单' : 'Make a playlist from text';
  String get textListName => zh ? '歌单名' : 'Playlist name';
  String textListDefaultName(String date) => zh ? '文本歌单（$date）' : 'Pasted list ($date)';
  String textListPicked(int n, int total) => zh ? '已选 $n / $total 首' : '$n of $total songs';
  String get textListSwapAll => zh ? '全部互换歌名和艺术家' : 'Swap all titles and artists';
  String get textListSwap => zh ? '互换歌名和艺术家' : 'Swap title and artist';
  String get textListRuleAuto => zh ? '自动' : 'Auto'; // inbox_text_list_rule_auto
  String get textListRuleTitle => zh ? '歌名在前' : 'Title first'; // inbox_text_list_rule_title
  String get textListRuleArtist => zh ? '艺术家在前' : 'Artist first'; // inbox_text_list_rule_artist
  String get textListRuleLine => zh ? '仅歌名' : 'Title only'; // inbox_text_list_rule_line
  String get textListEdit => zh ? '调整这一行' : 'Adjust this line'; // inbox_text_list_edit
  String get textListCut => zh ? '从这里拆成两行' : 'Split line before'; // inbox_text_list_cut
  String get textListJoin => zh ? '与下一行合并' : 'Merge with next line'; // inbox_text_list_join
  String get textListNoArtist => zh ? '未填写艺术家' : 'No artist';
  String textListSave(int n) => zh ? '加入收件箱（$n 首）' : 'Keep $n ${n == 1 ? 'song' : 'songs'} in Inbox';

  /// A list's second line from its first artists: "A、B 等" (inbox_text_list_artists_*).
  String artistLine(List<String> artists) {
    final distinct = <String>[];
    for (final a in artists) {
      final t = a.trim();
      if (t.isNotEmpty && !distinct.contains(t)) distinct.add(t);
    }
    return switch (distinct.length) {
      0 => '',
      1 => distinct.first,
      2 => zh ? '${distinct[0]}、${distinct[1]}' : '${distinct[0]} and ${distinct[1]}',
      _ => zh ? '${distinct[0]}、${distinct[1]} 等' : '${distinct[0]}, ${distinct[1]} and others',
    };
  }

  // An entry's own audio (strings_inbox_original.xml).
  String get originalShare => zh ? 'Navidrome 分享' : 'Navidrome share';
  String originalFileFrom(String app) => zh ? '$app文件' : '$app file';
  String get originalFile => zh ? '本地文件' : 'Audio file';
  String get originalPlays => zh ? '可直接播' : 'Plays now';
  String get originalExpired => zh ? '已失效' : 'Expired';
  String get play => zh ? '播放' : 'Play';
  String get openTracks => zh ? '歌曲' : 'Songs';
  String get originalShareFrom => zh ? '来自朋友的 Navidrome' : "From a friend's Navidrome";
  String get originalPlay => zh ? '播原件' : 'Play original';
  String get originalRename => zh ? '重命名' : 'Rename';
  String get originalShareOnly => zh ? '仅此分享可播' : 'Plays only from this share';
  String get originalDestinations => zh ? '收到我的资料库' : 'Add to my library';
  String get originalDestinationsSearching => zh ? '正在你的账号里找…' : 'Looking in your accounts…';
  String get originalDestinationsNone => zh ? '你的账号里还没有' : 'Not in your accounts yet';
  String get originalOpenLink => zh ? '打开原链接' : 'Open original link';
  String get renameTitle => zh ? '重命名' : 'Rename';
  String get renameSong => zh ? '歌名' : 'Title';
  String get renameArtist => zh ? '艺术家' : 'Artist';
  String get renameSave => zh ? '保存' : 'Save';
  String get renameCancel => zh ? '取消' : 'Cancel';
  String get shareExpired => zh ? '分享链接已失效' : 'This share link has expired'; // inbox_share_expired
  String get fileMissing => zh ? '文件已经不在了' : 'The file is no longer here';
  String get originalPlayFailed => zh ? '没能播放' : "Couldn't play it";

  // Share to Yoin's receipt (strings_share_inbox.xml, share_inbox_*).
  String get shareSaving => zh ? '正在加入收件箱…' : 'Saving to Inbox…';
  String get shareSaved => zh ? '已加入收件箱' : 'Saved to Inbox';
  String get shareAlready => zh ? '已在收件箱' : 'Already in your Inbox';
  String get shareWhere => zh ? '可在「资料库 › 收件箱」查看' : 'Find it in Library › Inbox';
  String get shareReading => zh ? '正在读取链接…' : 'Reading the link…';
  String get shareMatchLater => zh ? '稍后匹配' : 'Will match later';
  String get shareOpen => zh ? '在 Yoin 中打开' : 'Open in Yoin';
  String get shareDone => zh ? '完成' : 'Done';
  String get shareNoLink => zh ? '未识别到音乐链接' : 'No music link found';
  String get shareNoLinkBody => zh ? '仅支持将音乐 App 的链接加入收件箱。' : 'Only links from music apps can be saved to the Inbox.';
  String get shareSearch => zh ? '在 Yoin 中搜索' : 'Search in Yoin';
  String get shareOwnServer => zh ? '已在你的资料库里' : 'Already in your library';
  String get shareOwnServerBody => zh ? '这是你自己服务器上的链接。' : 'This link is from your own server.';
  String get shareNeedsPublic => zh ? '需要公开分享链接' : 'Needs a public share link';
  String get shareNeedsPublicBody =>
      zh ? '这个链接要登录才能听，分享链接谁都能播。' : 'This link needs a login. A share link plays for anyone.';
  String get shareShareExpired => zh ? '分享链接已失效' : 'This share link has expired';
  String get shareShareExpiredBody => zh ? '可以请朋友重新分享。' : 'Your friend can share it again.';
  String get shareNotAudio => zh ? '不是歌曲文件' : 'Not a song file';
  String get shareNotAudioBody =>
      zh ? '能收 MP3、M4A、FLAC、OGG、Opus 和 WAV 文件。' : 'MP3, M4A, FLAC, OGG, Opus and WAV files can be kept.';
  String get shareFileFailed => zh ? '没能读取文件' : "Couldn't read the file";
  String get shareFileFailedBody => zh ? '再分享一次试试。' : 'Try sharing it again.';

  // Now Playing, while the Inbox's own audio plays (np_temp_*).
  String get npInbox => zh ? '收件箱' : 'Inbox';
  String get npLocked => zh ? '收进资料库后可评分和写笔记' : 'Add it to your library to rate it and write notes';
}
