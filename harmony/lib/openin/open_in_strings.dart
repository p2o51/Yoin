import 'package:flutter/widgets.dart';

import '../data/model/model.dart';
import '../data/openin/music_link.dart';

/// Open in Yoin's words: English and Simplified Chinese, copied from Android
/// res/values{,-zh-rCN}/strings_open_in.xml and strings_assist.xml (key in the comment).
class OpenInStrings {
  const OpenInStrings._(this._zh);

  const OpenInStrings.forLanguage({required bool chinese}) : _zh = chinese;

  final bool _zh;

  static OpenInStrings of(BuildContext context) =>
      OpenInStrings._((Localizations.maybeLocaleOf(context)?.languageCode ?? 'en') == 'zh');

  String get shareLabel => _zh ? '在 Yoin 中打开' : 'Open in Yoin'; // open_in_share_label
  String get open => _zh ? '打开' : 'Open'; // open_in_open
  String linkInClipboard(String service) => _zh ? '剪贴板里有 $service 链接' : '$service link in clipboard'; // open_in_link_in_clipboard
  String linkShared(String service) => _zh ? '分享的 $service 链接' : 'Shared $service link'; // open_in_link_shared
  String get search => _zh ? '搜索' : 'Search'; // open_in_search
  String searchOn(String service) => _zh ? '在 $service 中搜索' : 'Search on $service'; // open_in_search_on
  String get currentAccount => _zh ? '当前账号' : 'Current account'; // open_in_current_account
  String get otherAccounts => _zh ? '其他账号' : 'Other accounts'; // open_in_other_accounts
  String get cdMoreAccounts => _zh ? '更多账号选项' : 'More account options'; // open_in_cd_more_accounts
  String get unresolvedLinkNote => _zh ? '未能读取此链接的歌曲信息' : "Couldn't read details from this link"; // open_in_unresolved_link_note
  String get openInBrowser => _zh ? '在浏览器中打开' : 'Open in browser'; // open_in_open_in_browser
  String get dismiss => _zh ? '关闭' : 'Dismiss'; // cmp_snackbar_dismiss

  /// A link's service as the card names it (open_in_service_*, settings_service_name_*).
  String get addToInbox => _zh ? '加入收件箱' : 'Add to Inbox'; // inbox_card_add

  String service(MusicLinkService s) => switch (s) {
    MusicLinkService.spotify => 'Spotify', // settings_service_name_spotify
    MusicLinkService.appleMusic => 'Apple Music', // settings_service_name_apple
    MusicLinkService.tidal => 'TIDAL', // open_in_service_tidal
    MusicLinkService.qobuz => 'Qobuz', // open_in_service_qobuz
    MusicLinkService.qqMusic => _zh ? 'QQ 音乐' : 'QQ Music', // open_in_service_qq_music
    MusicLinkService.netEaseMusic => _zh ? '网易云音乐' : 'NetEase Cloud Music', // open_in_service_netease
    MusicLinkService.amazonMusic => 'Amazon Music', // open_in_service_amazon
    MusicLinkService.lineMusic => 'LINE MUSIC', // open_in_service_line
    MusicLinkService.deezer => 'Deezer', // open_in_service_deezer
  };

  /// An account's service by its provider token (settings_service_name_*).
  String provider(String? provider) => switch (provider) {
    MediaId.providerSpotify => 'Spotify',
    MediaId.providerAppleMusic => 'Apple Music',
    MediaId.providerLocal => _zh ? '本机文件' : 'Files on this device',
    _ => 'Subsonic',
  };

  // Settings › Magic links & sharing.
  String get musicLinksTitle => _zh ? '魔法链接与魔法分享' : 'Magic links & sharing'; // settings_music_links_title
  String get musicLinksSummaryOn => _zh ? '剪贴板识别已开启' : 'Clipboard detection on'; // settings_music_links_summary_on
  String get musicLinksSummaryOff => _zh ? '剪贴板识别已关闭' : 'Clipboard detection off'; // settings_music_links_summary_off

  /// Smart assist's Magic links row: how many apps' links Yoin reads (assist_link_services_all / _some).
  String linkServicesSummary(int on, int all) => on == all
      ? (_zh ? '全部 $all 个应用' : 'All $all apps')
      : (_zh ? '$on/$all 个应用' : '$on of $all apps');
  String get clipboardLinksTitle => _zh ? '识别剪贴板中的音乐链接' : 'Detect music links in clipboard'; // settings_clipboard_links_title

  // settings_clipboard_links_summary
  String get clipboardLinksSummary => _zh
      ? '仅在打开 Yoin 时检查剪贴板，只识别音乐链接，其他内容不会上传或保存。'
      : 'Checks the clipboard only when you open Yoin. Only looks for music links; nothing else is uploaded or saved.';

  String get shareTitle => _zh ? '在 Yoin 中打开' : 'Open in Yoin'; // settings_music_links_share_title

  // settings_music_links_share_body
  String get shareBody => _zh
      ? '在其他应用的分享菜单里选择「在 Yoin 中打开」，即可直接传入歌曲或链接。'
      : 'Choose "Open in Yoin" from the share menu in other apps to send a song or link straight to Yoin.';

  String get crossTitle => _zh ? '跨服务打开与搜索' : 'Open or search across services'; // settings_music_links_cross_title

  // settings_music_links_cross_body
  String get crossBody => _zh
      ? '默认在你当前使用的服务中打开或搜索链接，也可以通过卡片菜单切换其他账号。'
      : "Links open or search in your current service by default. You can switch to another account from the card's menu.";

  String get linkServicesLabel => _zh ? '支持的应用' : 'Supported apps'; // assist_link_services_label

  // assist_link_services_note
  String get linkServicesNote => _zh
      ? '关闭后，不再识别该应用的剪贴板链接，也不会出现在「在 Yoin 中打开」里。'
      : "Links from apps you turn off won't be detected from the clipboard or Open in Yoin.";

  // The Paste card before the tap, and after a paste with no supported link: iOS's copy (Rebecca,
  // 2026-11-24; docs/open-in-yoin.md "iOS-only copy"), Android has none (it reads the clipboard itself).
  String get linkInClipboardPlain => _zh ? '剪贴板里有链接' : 'Link in clipboard';
  String get noMusicLinkFound => _zh ? '未识别到音乐链接' : 'No music link found';
}
