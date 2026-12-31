import 'package:flutter/widgets.dart';

import 'inbox_image_state.dart' show ImageCopiedKind;

/// The Inbox's screenshots and photos (YOI-97): the drop area, the image
/// pieces, the opened picture. English and Simplified Chinese, copied from
/// Android res/values{,-zh-rCN}/strings_inbox_image.xml (key in the comment).
/// Where HarmonyOS has no Google Lens, the Lens button hands the picture to
/// the system share sheet instead, and its words say so.
class InboxImageStrings {
  const InboxImageStrings._(this.zh);

  final bool zh;

  static InboxImageStrings of(BuildContext context) =>
      InboxImageStrings._(Localizations.maybeLocaleOf(context)?.languageCode == 'zh');

  static const en = InboxImageStrings._(false);
  static const zhHans = InboxImageStrings._(true);

  // The drop area.
  String get dropTitle => zh ? '什么都可以丢进来' : 'Drop anything in here'; // inbox_drop_title
  String get dropBody => zh
      ? '截图、照片、链接，还有正在听的歌。截图里的歌名会自动找出来。'
      : 'Screenshots, photos, links and songs you hear. Song names in a screenshot are found for you.'; // inbox_drop_body
  String get dropPaste => zh ? '粘贴' : 'Paste'; // inbox_drop_paste
  String get dropPick => zh ? '选图片' : 'Pick pictures'; // inbox_drop_pick
  String get dropListen => zh ? '听歌识曲' : 'Identify song'; // inbox_drop_listen
  String get dropMore => zh ? '更多方式' : 'More ways'; // inbox_drop_more
  String get keptFailed => zh ? '无法保存这张图片。' : "Couldn't keep that picture."; // inbox_drop_kept_failed

  // Days.
  String get today => zh ? '今天' : 'Today'; // inbox_day_today
  String get yesterday => zh ? '昨天' : 'Yesterday'; // inbox_day_yesterday
  String dayCount(int n) => zh ? '$n 项' : (n == 1 ? '$n thing' : '$n things'); // inbox_day_count

  // A piece's caption.
  String get reading => zh ? '正在识别图中文字' : 'Reading the words'; // inbox_image_reading
  String get looking => zh ? '正在查找歌曲' : 'Looking for songs'; // inbox_image_looking
  String found(int n) => zh ? '找到 $n 首' : (n == 1 ? '$n song found' : '$n songs found'); // inbox_image_found
  String reviewCount(int n) => zh ? '$n 首待确认' : '$n to check'; // inbox_image_review_count
  String get noSong => zh ? '没找到歌' : 'No song found'; // inbox_image_no_song
  String get noText => zh ? '没认出文字' : 'No words in it'; // inbox_image_no_text
  String get notRead => zh ? '还没读' : 'Not read yet'; // inbox_image_not_read
  String get screenshot => zh ? '截图' : 'Screenshot'; // inbox_image_screenshot
  String get photo => zh ? '照片' : 'Photo'; // inbox_image_photo
  String screenshotFrom(String app) => zh ? '$app截图' : '$app screenshot'; // inbox_image_screenshot_from
  String get open => zh ? '打开图片' : 'Open picture'; // inbox_image_open
  String moreSongs(int n) => '+$n'; // inbox_image_more_songs

  // The opened picture.
  String get privacyCloud =>
      zh ? '识别出的文字会发给你设置的 AI 服务' : 'The words read here go to the AI service you set up'; // inbox_image_privacy_cloud
  String get googleSearch => zh ? 'Google 搜索' : 'Search Google'; // inbox_image_google_search
  String get googleFailed => zh ? '没有能打开网页搜索的应用' : 'No app here can open a web search'; // inbox_image_google_failed
  String get save => zh ? '加入资料库' : 'Save to library'; // inbox_image_save
  String get saved => zh ? '已加入资料库' : 'In your library'; // inbox_image_saved
  String get confirm => zh ? '就是这首' : "That's it"; // inbox_image_confirm
  String get toolsWords => zh ? '分词' : 'Pick words'; // inbox_image_tools_words

  /// The Lens button. No Google Lens on HarmonyOS: the picture goes to the
  /// share sheet, where an app that looks at pictures can take it
  /// (inbox_image_lens_chooser's words, as Android's chooser title).
  String get toolsLens => zh ? '用这张图搜' : 'Look up this picture'; // inbox_image_lens_chooser
  String get toolsLensKey => zh ? '用这张图搜' : 'Look up'; // on the key, where the whole of it has no room
  String get lensFailed => zh ? '无法将图片发送到其他应用。' : "Couldn't hand the picture over."; // inbox_image_lens_failed
  String get noneBody => zh ? '未在文字中找到歌曲名。' : 'No song names found in the words.'; // inbox_image_none_body
  String get reread => zh ? '重新识别' : 'Read again'; // inbox_image_reread
  String get clear => zh ? '清除识别结果' : 'Clear what was read'; // inbox_image_clear
  String get copyText => zh ? '复制文字' : 'Copy text'; // inbox_image_copy_text
  String get copied => zh ? '已复制' : 'Copied'; // inbox_image_copied
  String get reconnect => zh ? '重新连接' : 'Reconnect'; // home_account_reconnect
  String get lookAgain => zh ? '重新查找' : 'Look again'; // inbox_image_look_again
  String get more => zh ? '更多' : 'More'; // inbox_image_more
  String get gone => zh ? '这张图片已不在收件箱中。' : 'This picture is no longer in your Inbox.'; // inbox_image_gone
  String get saveFailed => zh ? '无法加入资料库。' : "Couldn't save it to your library."; // inbox_image_save_failed
  String get pause => zh ? '暂停' : 'Pause'; // inbox_pause
  String get back => zh ? '返回' : 'Back';

  // The page of an opened picture (YOI-226).
  String songs(int n) => zh ? '$n 首' : (n == 1 ? '$n song' : '$n songs'); // inbox_image_songs
  String pictures(int n) => zh ? '$n 张图片' : (n == 1 ? '$n picture' : '$n pictures'); // inbox_image_pictures
  String get addAll => zh ? '全部添加到播放列表' : 'Add all to a playlist'; // inbox_image_add_all
  String get addAllNone => zh ? '这些歌不在当前账号里' : "These songs aren't in the account in use"; // inbox_image_add_all_none
  String addAllLeftOut(int n) => zh
      ? '$n 首不在当前账号里，不会加入'
      : (n == 1
            ? "$n song isn't in this account and won't be added"
            : "$n songs aren't in this account and won't be added"); // inbox_image_add_all_left_out
  String get playAll => zh ? '聆听' : 'Listen'; // inbox_image_play_all
  String get saveAll => zh ? '全部加入资料库' : 'Add all to library'; // inbox_image_save_all
  String get swap => zh ? '换一首' : 'Swap song'; // inbox_image_swap
  String get enlarge => zh ? '放大' : 'Enlarge'; // inbox_image_enlarge
  String get shrink => zh ? '返回歌曲' : 'Back to the songs'; // inbox_image_shrink
  String get unsureState => zh ? '待确认' : 'To be checked'; // inbox_image_unsure_state
  String get notFound => zh ? '未找到' : 'Not found'; // inbox_image_not_found
  String get unlooked => zh ? '尚未查找' : 'Not looked up yet'; // inbox_image_unlooked
  String get unread => zh ? '未识别' : 'Not read'; // inbox_image_not_read
  String get noWords => zh ? '未识别到文字' : 'No words in this picture'; // inbox_image_no_text_body
  String get inList => zh ? '已添加' : 'Added'; // inbox_image_in_list
  String get addAccount => zh ? '添加账号' : 'Add an account'; // inbox_image_add_account
  String get done => zh ? '完成' : 'Done'; // inbox_image_done
  String doneWith(int n) => zh ? '完成（$n 首）' : (n == 1 ? 'Done ($n song)' : 'Done ($n songs)'); // inbox_image_done_with
  String get typeName => zh ? '输入歌名' : 'Type a name'; // inbox_image_type_name
  String get wordsChosen => zh ? '选中的文字' : 'Words for a song'; // inbox_image_words_chosen
  String get addToList => zh ? '加入列表' : 'Add to the list'; // inbox_image_add_to_list
  String get byLetter => zh ? '逐字选' : 'Pick single letters'; // inbox_image_by_letter
  String get source => zh ? '播放来源' : 'Listen in'; // inbox_image_source
  String get lookingOne => zh ? '正在查找' : 'Being looked up'; // inbox_image_looking_one
  String get current => zh ? '当前歌曲' : 'The one it is now'; // inbox_image_current
  String get remove => zh ? '从图片中移除' : 'Remove from the picture'; // inbox_image_remove
  String get takeSong => zh ? '使用这首' : 'Use this song'; // inbox_playlist_take
  String get removed => zh ? '已移除' : 'Removed'; // inbox_image_removed
  String get sharePicture => zh ? '分享图片' : 'Share picture'; // inbox_image_share_picture
  String get addPictures => zh ? '添加图片' : 'Add pictures'; // inbox_image_add_pictures
  String get takeOut => zh ? '移除这张图片' : 'Remove this picture'; // inbox_image_take_out
  String get takenOut => zh ? '已移除图片' : 'Picture removed'; // inbox_image_taken_out
  String place(int n, int of) => zh ? '第 $n 张，共 $of 张' : 'Picture $n of $of'; // inbox_image_place
  String get next => zh ? '下一张图片' : 'Next picture'; // inbox_image_next
  String get previous => zh ? '上一张图片' : 'Previous picture'; // inbox_image_previous
  String get there => zh ? '已在列表中' : 'On the list already'; // inbox_image_there
  String get copiedText => zh ? '复制的文字' : 'Copied text'; // inbox_image_text
  String textCame(int n) => zh
      ? '检测到一段文字，找到 $n 首'
      : (n == 1 ? 'Text detected, $n song found' : 'Text detected, $n songs found'); // inbox_image_text_came
  String get textNoSong => zh ? '文字中未找到歌曲' : 'No songs found in text'; // inbox_image_no_song
  String get kindAlbum => zh ? '专辑' : 'Album'; // library_kind_album
  String get kindArtist => zh ? '艺术家' : 'Artist'; // library_kind_artist
  String get kindPlaylist => zh ? '播放列表' : 'Playlist'; // detail_playlist_kind
  String get link => zh ? '链接' : 'Link'; // inbox_image_link
  String get linkMenu => zh ? '链接选项' : 'Link options'; // inbox_image_link_menu

  String copiedKind(ImageCopiedKind kind) => switch (kind) {
    ImageCopiedKind.text => copiedText,
    ImageCopiedKind.album => kindAlbum,
    ImageCopiedKind.artist => kindArtist,
    ImageCopiedKind.playlist => kindPlaylist,
    ImageCopiedKind.other => link,
  };

  // The word picker (inbox_bigbang_*).
  String get selectNone => zh ? '清空' : 'Clear';
  String get copy => zh ? '复制' : 'Copy';

  // The share receipt.
  String imagesKept(int n) =>
      zh ? '已将 $n 张图片加入收件箱' : (n == 1 ? 'Picture kept' : '$n pictures kept'); // share_inbox_images_kept
  String get keptBody => zh ? '图里的歌名会在本机找出来。' : 'Song names in it are found on this device.'; // share_inbox_image_body
  String get notImage => zh ? '不是图片' : 'Not a picture'; // share_inbox_not_image
  String get notImageBody => zh ? '仅支持添加截图和照片。' : 'Screenshots and photos can be kept.'; // share_inbox_not_image_body
}
