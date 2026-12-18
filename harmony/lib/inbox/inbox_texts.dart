/// How the Inbox's rows word an entry: its origin, its age, its kind, its
/// service (Android ui/inbox/InboxUiState.kt's line builders).
library;

import '../data/inbox/inbox_models.dart';
import '../data/openin/music_link.dart';
import '../openin/open_in_strings.dart';
import 'inbox_strings.dart';

/// A service as the rows name it: a link service's wire name ("NetEaseMusic") in the reader's language, anything
/// else ("Navidrome", an app's name) as it is.
String inboxServiceName(OpenInStrings openIn, String? service) {
  if (service == null || service.trim().isEmpty) return '';
  final known = MusicLinkService.fromWire(service);
  return known == null ? service : openIn.service(known);
}

/// The row's small origin word ("分享自 Spotify", "搜索", "微信文件").
String inboxOriginLabel(InboxStrings s, OpenInStrings openIn, InboxEntry entry) {
  final service = inboxServiceName(openIn, entry.originService);
  return switch (entry.origin) {
    InboxOrigin.searched => s.sourceSearched,
    InboxOrigin.scanned => s.sourceScanned,
    InboxOrigin.shared =>
      entry.originService == navidromeService
          ? s.originalShare
          : (service.isEmpty ? s.sourceSearched : s.sourceShared(service)),
    InboxOrigin.link => service.isEmpty ? s.sourceSearched : s.sourceLink(service),
    InboxOrigin.recognized => s.sourceRecognized,
    InboxOrigin.added => s.sourceAdded,
    InboxOrigin.file => service.isEmpty ? s.originalFile : s.originalFileFrom(service),
    InboxOrigin.text => s.sourceText,
    InboxOrigin.picked => s.sourcePicked,
    InboxOrigin.pasted => s.sourcePasted,
  };
}

/// How long ago [atMs] was, as the row's tiny line says it (under a minute reads as a minute).
String inboxAge(InboxStrings s, int atMs, int nowMs) {
  final minutes = ((nowMs - atMs) / 60000).floor();
  if (minutes < 60) return s.timeMinutes(minutes < 1 ? 1 : minutes);
  final hours = minutes ~/ 60;
  if (hours < 24) return s.timeHours(hours);
  final days = hours ~/ 24;
  if (days == 1) return s.timeYesterday;
  if (days < 7) return s.timeDays(days);
  return s.timeWeeks(days ~/ 7);
}

String inboxKindLabel(InboxStrings s, InboxKind kind) => switch (kind) {
  InboxKind.song => s.kindSong,
  InboxKind.album => s.kindAlbum,
  InboxKind.playlist => s.kindPlaylist,
  InboxKind.artist => s.kindArtist,
  InboxKind.image => s.kindImage,
};

/// A friendly name for the app a file was shared from, by its bundle (null when unknown: "本地文件").
String? inboxAppName(String? bundle, {required bool zh}) => switch (bundle) {
  'com.tencent.wechat' || 'com.tencent.mm' => zh ? '微信' : 'WeChat',
  'com.tencent.mobileqq' || 'com.tencent.mqq' => 'QQ',
  'com.huawei.hmos.filemanager' || 'com.huawei.filemanager' => zh ? '文件管理' : 'Files',
  'com.ss.hm.lark' || 'com.larksuite.suite' => zh ? '飞书' : 'Lark',
  'com.alibaba.android.rimet' || 'com.dingtalk.hmos' => zh ? '钉钉' : 'DingTalk',
  _ => null,
};
