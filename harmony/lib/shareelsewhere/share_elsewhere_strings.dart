import 'package:flutter/widgets.dart';

import '../data/openin/music_link.dart';

/// Share elsewhere's and Magic sharing's words: English and Simplified
/// Chinese, copied from Android res/values{,-zh-rCN}/strings_share_elsewhere.xml
/// (key in the comment; Open in Yoin's service names from strings_open_in.xml).
class ShareElsewhereStrings {
  const ShareElsewhereStrings._(this._zh);

  const ShareElsewhereStrings.forLanguage({required bool chinese}) : _zh = chinese;

  final bool _zh;

  static ShareElsewhereStrings of(BuildContext context) =>
      ShareElsewhereStrings._(Localizations.maybeLocaleOf(context)?.languageCode == 'zh');

  String get title => _zh ? '用其他平台的链接分享' : 'Share from another app'; // share_elsewhere_title
  String get entry => _zh ? '用其他平台的链接分享' : 'Share from another app'; // share_elsewhere_entry
  String sourceOn(String source) => _zh ? '当前在 $source' : 'On $source'; // share_elsewhere_source_on
  String get editSearch => _zh ? '修改搜索' : 'Edit search'; // share_elsewhere_edit_search
  String get searchHint => _zh ? '歌名、专辑或艺术家' : 'Song, album or artist'; // share_elsewhere_search_hint
  String get aggregateTitle => _zh ? '通用链接' : 'One link for every app'; // share_elsewhere_aggregate_title
  String get aggregateBody => _zh ? '每位朋友都用自己的 App 打开' : 'Friends open it in their own app'; // share_elsewhere_aggregate_body
  String get aggregateUnit => _zh ? '个平台' : 'apps'; // share_elsewhere_aggregate_unit
  String get sameRecording => _zh ? '同版' : 'Same recording'; // share_elsewhere_same_recording
  String get viaAggregate => _zh ? '由 song.link 匹配' : 'Paired by song.link'; // share_elsewhere_via_aggregate
  String get failed => _zh ? '加载失败' : "Couldn't load"; // share_elsewhere_failed
  String get rateLimited => _zh ? '请求过多' : 'Busy, try again'; // share_elsewhere_rate_limited
  String get retry => _zh ? '重试' : 'Retry'; // share_elsewhere_retry
  String searchOn(String service) => _zh ? '在 $service 中搜索' : 'Search on $service'; // share_elsewhere_search_on
  String get searchInApps => _zh ? '去平台里搜' : 'Search in the app'; // share_elsewhere_search_in_apps
  String get noResults => _zh ? '未找到结果' : 'No results'; // share_elsewhere_no_results
  String get nothingTrack => _zh ? '未找到匹配曲目' : 'No matching songs'; // share_elsewhere_nothing_track
  String get nothingAlbum => _zh ? '未找到匹配专辑' : 'No matching albums'; // share_elsewhere_nothing_album
  String get nothingArtist => _zh ? '未找到匹配艺术家' : 'No matching artists'; // share_elsewhere_nothing_artist
  String get shareTextOnly => _zh ? '仅分享歌名与艺术家' : 'Share title and artist only'; // share_elsewhere_share_text
  String get copyLink => _zh ? '复制链接' : 'Copy link'; // share_elsewhere_copy_link
  String get openWeb => _zh ? '在浏览器打开' : 'Open in browser'; // share_elsewhere_open_web
  String get copied => _zh ? '已复制链接' : 'Link copied'; // share_elsewhere_copied
  String get share => _zh ? '分享' : 'Share'; // share_elsewhere_share
  String shareOn(String service) => _zh ? '分享 $service 链接' : 'Share $service link'; // share_elsewhere_share_on
  String get holdHint => _zh ? '长按结果可复制链接' : 'Hold a result to copy its link'; // share_elsewhere_hold_hint
  String tracks(int n) => _zh ? '$n 首' : (n == 1 ? '$n track' : '$n tracks'); // share_elsewhere_tracks
  String get editHint => _zh ? '点上方的歌曲可以换个词搜索' : 'Tap the song above to search other words'; // share_elsewhere_edit_hint
  String get otherVersion => _zh ? '不同版本' : 'Other version'; // share_elsewhere_other_version
  String get view => _zh ? '查看' : 'View'; // share_elsewhere_view
  String get search => _zh ? '搜索' : 'Search'; // share_elsewhere_search
  String get use => _zh ? '换成这个' : 'Use'; // share_elsewhere_use
  String repickTitle(String service) => _zh ? '在 $service 中重新选择' : 'Pick on $service'; // share_elsewhere_repick_title
  String more(int n) => _zh ? '其余 $n 条' : '$n more'; // share_elsewhere_more

  // ── Magic sharing (friends' music apps) ─────────────────────────────
  String get friendsQuestion => _zh ? '你朋友一般用什么软件听歌？' : 'What do your friends listen on?'; // friends_apps_question
  String get friendsLandingBody => _zh ? '可以多选。' : 'Pick as many as you like.'; // friends_apps_landing_body
  String get friendsNew => _zh ? '新功能' : 'New'; // friends_apps_new
  String get friendsSkip => _zh ? '跳过' : 'Skip'; // friends_apps_skip
  String get friendsDone => _zh ? '完成' : 'Done'; // friends_apps_done
  String get friendsSettingsLabel => _zh ? '朋友常用的音乐 App' : "Your friends' music apps"; // friends_apps_settings_label

  // friends_apps_settings_note
  String get friendsSettingsNote => _zh
      ? '长按「分享」时，这些 App 按你选的顺序排在最前面。'
      : 'When you hold Share, these apps come first, in the order you picked them.';

  String get receiveLabel => _zh ? '收到链接' : 'Links you get'; // magic_receive_label

  // magic_receive_body
  String get receiveBody => _zh
      ? '朋友发来 Spotify、Apple Music、QQ 音乐、网易云、TIDAL 等链接：复制后打开 Yoin，或在分享菜单里选「在 Yoin 中打开」，直接在 Yoin 里听。'
      : 'Spotify, Apple Music, QQ Music, NetEase or TIDAL links from friends play in Yoin: copy one and open Yoin, '
            'or pick Open in Yoin in the share menu.';

  String get sendLabel => _zh ? '发出链接' : 'Links you send'; // magic_send_label

  // magic_send_body
  String get sendBody =>
      _zh ? '长按「分享」，用朋友常用 App 的链接发出去。' : "Hold Share to send a link that opens in your friend's app.";

  String get magicTitle => _zh ? '魔法链接与魔法分享' : 'Magic links & sharing'; // settings_music_links_title
  String get openInYoin => _zh ? '在 Yoin 中打开' : 'Open in Yoin'; // open_in_share_label

  /// A service as the panel names it: a tile is narrow, so NetEase is "NetEase Music"
  /// (share_elsewhere_netease_short); the rest as Open in Yoin names them (open_in_service_*).
  String service(MusicLinkService s) => switch (s) {
    MusicLinkService.spotify => 'Spotify',
    MusicLinkService.appleMusic => 'Apple Music',
    MusicLinkService.tidal => 'TIDAL',
    MusicLinkService.qobuz => 'Qobuz',
    MusicLinkService.qqMusic => _zh ? 'QQ 音乐' : 'QQ Music',
    MusicLinkService.netEaseMusic => _zh ? '网易云音乐' : 'NetEase Music',
    MusicLinkService.amazonMusic => 'Amazon Music',
    MusicLinkService.lineMusic => 'LINE MUSIC',
    MusicLinkService.deezer => 'Deezer',
  };
}
