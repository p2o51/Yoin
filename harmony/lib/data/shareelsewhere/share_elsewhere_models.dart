/// Share elsewhere (long-press Share, docs/share-elsewhere.md; Android
/// data/shareelsewhere/ShareElsewhereModels.kt): the song, album or artist on
/// screen is looked up on the other music services the listener keeps on in
/// Settings › Smart assist › Magic links & sharing, so a link a friend can
/// open in their own app is two taps away. Nothing is picked for the
/// listener: each service's candidates are shown with their own cover,
/// title, album and length, and the listener chooses.
library;

import 'dart:convert';
import 'dart:ui' show Locale, PlatformDispatcher;

import 'package:flutter/foundation.dart';

import '../model/model.dart';
import '../openin/music_link.dart';
import '../transfer/track_matcher.dart';

/// What is shared: a song, an album or an artist.
enum ShareKind {
  track('Track'),
  album('Album'),
  artist('Artist');

  const ShareKind(this.wire);

  /// Android's enum name (the golden vectors' spelling).
  final String wire;

  static ShareKind? fromWire(String? wire) => values.where((k) => k.wire == wire).firstOrNull;
}

/// The item the listener long-pressed Share on, as the panel's reference
/// (pinned at the top) and what every service is searched for. [sourceName]
/// names where it plays now ("Apple Music", a server's name); [sourceService]
/// is its [MusicLinkService] when it is one of them (that service is not
/// searched again), and [sourceUrl] its public web link when it has one
/// (Apple Music), which song.link reads.
@immutable
final class ShareSubject {
  const ShareSubject({
    required this.kind,
    required this.title,
    this.artist,
    this.album,
    this.durationSec,
    this.trackCount,
    this.year,
    this.isrc,
    this.coverUrl,
    this.sourceName,
    this.sourceService,
    this.sourceUrl,
  });

  final ShareKind kind;
  final String title;
  final String? artist;
  final String? album;
  final int? durationSec;
  final int? trackCount;
  final int? year;
  final String? isrc;
  final String? coverUrl;
  final String? sourceName;
  final MusicLinkService? sourceService;
  final String? sourceUrl;

  /// The search every service starts with: a song's bare title and lead artist, an album's title and artist.
  String get defaultQuery => switch (kind) {
    ShareKind.track => TrackMatcher.searchQuery(asTrack()) ?? title,
    ShareKind.album => [
      title.trim(),
      ?(artist == null ? null : TrackMatcher.splitArtists(artist!).firstOrNull),
    ].join(' '),
    ShareKind.artist => title.trim(),
  };

  Track asTrack() => Track(
    id: MediaId('share', 'subject'),
    title: title,
    artist: artist,
    album: album,
    durationSec: durationSec,
    year: year,
  );

  ShareSubject copyWith({String? isrc, MusicLinkService? sourceService, String? sourceUrl}) => ShareSubject(
    kind: kind,
    title: title,
    artist: artist,
    album: album,
    durationSec: durationSec,
    trackCount: trackCount,
    year: year,
    isrc: isrc ?? this.isrc,
    coverUrl: coverUrl,
    sourceName: sourceName,
    sourceService: sourceService ?? this.sourceService,
    sourceUrl: sourceUrl ?? this.sourceUrl,
  );
}

/// How a candidate compares to the subject. Never a pick: it orders the list and earns one badge.
enum ShareMatch {
  /// The same ISRC: the same recording. The one badge the panel draws ("同版 / Same recording").
  sameRecording('SameRecording'),

  /// Title, artist and length agree, and no version word differs (or song.link paired it).
  likely('Likely'),

  /// Close, but another take ([ShareCandidate.otherVersion]) or a length off by more than a few seconds.
  variant('Variant'),

  /// Something the search returned that doesn't look like it.
  other('Other');

  const ShareMatch(this.wire);

  final String wire;
}

/// One link on one service. [url] is the clean web link copied or shared.
/// [viaAggregate]: song.link paired it with the subject (no search of ours
/// found it). [match] and [score] are filled by the matcher.
@immutable
final class ShareCandidate {
  const ShareCandidate({
    required this.service,
    required this.kind,
    required this.title,
    required this.artist,
    required this.url,
    this.album,
    this.durationSec,
    this.isrc,
    this.artworkUrl,
    this.year,
    this.trackCount,
    this.explicit = false,
    this.viaAggregate = false,
    this.match = ShareMatch.other,
    this.score = 0,
    this.otherVersion = false,
  });

  final MusicLinkService service;
  final ShareKind kind;
  final String title;
  final String? artist;
  final String url;
  final String? album;
  final int? durationSec;
  final String? isrc;
  final String? artworkUrl;
  final int? year;
  final int? trackCount;
  final bool explicit;
  final bool viaAggregate;
  final ShareMatch match;
  final double score;

  /// Its title names another version than the subject's (Remastered 2014 vs
  /// 2022 Mix, Live, Acoustic, 伴奏, TV size, THE FIRST TAKE…) and no ISRC says
  /// otherwise: labelled "Other version", never a service's lead while a
  /// same-version candidate exists.
  final bool otherVersion;

  ShareCandidate copyWith({bool? viaAggregate, ShareMatch? match, double? score, bool? otherVersion}) => ShareCandidate(
    service: service,
    kind: kind,
    title: title,
    artist: artist,
    url: url,
    album: album,
    durationSec: durationSec,
    isrc: isrc,
    artworkUrl: artworkUrl,
    year: year,
    trackCount: trackCount,
    explicit: explicit,
    viaAggregate: viaAggregate ?? this.viaAggregate,
    match: match ?? this.match,
    score: score ?? this.score,
    otherVersion: otherVersion ?? this.otherVersion,
  );

  @override
  bool operator ==(Object other) =>
      other is ShareCandidate &&
      other.service == service &&
      other.kind == kind &&
      other.title == title &&
      other.artist == artist &&
      other.url == url &&
      other.album == album &&
      other.durationSec == durationSec &&
      other.isrc == isrc &&
      other.artworkUrl == artworkUrl &&
      other.year == year &&
      other.trackCount == trackCount &&
      other.explicit == explicit &&
      other.viaAggregate == viaAggregate &&
      other.match == match &&
      other.score == score &&
      other.otherVersion == otherVersion;

  @override
  int get hashCode => Object.hash(service, kind, title, artist, url, album, durationSec, isrc, match, score);
}

/// Why a service's search came back empty-handed.
enum ShareFailure { network, timeout, rateLimited }

/// One service's part of the panel.
sealed class ServiceResult {
  const ServiceResult();
}

final class ServiceLoading extends ServiceResult {
  const ServiceLoading();
}

/// Ranked, best first; never empty.
final class ServiceFound extends ServiceResult {
  const ServiceFound(this.candidates);

  final List<ShareCandidate> candidates;
}

final class ServiceEmpty extends ServiceResult {
  const ServiceEmpty();
}

final class ServiceFailed extends ServiceResult {
  const ServiceFailed(this.reason);

  final ShareFailure reason;
}

/// Yoin can't search this service: a row that opens its own search for [url]'s query.
final class ServiceSearchOnWeb extends ServiceResult {
  const ServiceSearchOnWeb(this.url);

  final String url;
}

@immutable
final class ServiceSlot {
  const ServiceSlot(this.service, this.result);

  final MusicLinkService service;
  final ServiceResult result;
}

/// song.link's one page for every app: [serviceCount] apps it lists, null until read.
sealed class AggregateState {
  const AggregateState();
}

final class AggregateLoading extends AggregateState {
  const AggregateLoading();
}

final class AggregateReady extends AggregateState {
  const AggregateReady(this.url, this.serviceCount);

  final String url;
  final int? serviceCount;
}

final class AggregateUnavailable extends AggregateState {
  const AggregateUnavailable();
}

/// Loading: nothing back yet. Partial: some services are in. Done: every service answered (or failed).
enum SharePhase { loading, partial, done }

@immutable
final class ShareElsewhereState {
  const ShareElsewhereState({
    required this.subject,
    required this.query,
    required this.slots,
    required this.aggregate,
    this.serviceQueries = const {},
    this.repicks = const {},
    this.picks = const {},
    this.friends = const {},
    this.unsearchable = const {},
  });

  final ShareSubject subject;
  final String query;
  final List<ServiceSlot> slots;
  final AggregateState aggregate;

  /// A card's own search words (its 搜索 / re-pick), where the listener changed them for that service alone.
  final Map<MusicLinkService, String> serviceQueries;

  /// What those searches found: the re-pick sheet's list alone. The card keeps its own until one of these is picked.
  final Map<MusicLinkService, ServiceResult> repicks;

  /// What the listener chose for a card; otherwise it shows its best match.
  final Map<MusicLinkService, ShareCandidate> picks;

  /// The listener's friends' apps: their tiles come first among the services Yoin can search.
  final Set<MusicLinkService> friends;

  /// Services Yoin can't search ([ShareElsewhereSearcher.canSearch] false when the panel opened): never searched,
  /// they are full-width "去平台里搜" rows under every tile from the first frame, each opening the service's own
  /// search ([rows]).
  final Set<MusicLinkService> unsearchable;

  ShareElsewhereState copyWith({
    String? query,
    List<ServiceSlot>? slots,
    AggregateState? aggregate,
    Map<MusicLinkService, String>? serviceQueries,
    Map<MusicLinkService, ServiceResult>? repicks,
    Map<MusicLinkService, ShareCandidate>? picks,
    Set<MusicLinkService>? friends,
  }) => ShareElsewhereState(
    subject: subject,
    query: query ?? this.query,
    slots: slots ?? this.slots,
    aggregate: aggregate ?? this.aggregate,
    serviceQueries: serviceQueries ?? this.serviceQueries,
    repicks: repicks ?? this.repicks,
    picks: picks ?? this.picks,
    friends: friends ?? this.friends,
    unsearchable: unsearchable,
  );

  String queryFor(MusicLinkService service) => serviceQueries[service] ?? query;

  ServiceSlot? slotOf(MusicLinkService service) => slots.where((s) => s.service == service).firstOrNull;

  /// What [service]'s re-pick sheet lists: its own search there, else what the card was found among.
  ServiceResult? repickOf(MusicLinkService service) => repicks[service] ?? slotOf(service)?.result;

  /// What [service]'s card shows and shares: the listener's pick, else the best match.
  ShareCandidate? shown(MusicLinkService service) {
    final picked = picks[service];
    if (picked != null) return picked;
    final result = slotOf(service)?.result;
    return result is ServiceFound ? result.candidates.firstOrNull : null;
  }

  /// Every service in the panel's fixed order: the services Yoin can search
  /// first, the listener's friends' apps leading (in their order), then the
  /// rest as [slots] hold them; after them every [unsearchable] service, in the
  /// same relative order ("用不了就放到最底下", owner 2026-12-16). Only that order
  /// decides where a service sits, never what it answered or when (YOI-99): a
  /// tile fills in where it stands, and one that found nothing stays put as a
  /// quiet tile of its own. [tiles] and [rows] split it.
  List<ServiceSlot> get cards {
    final indexed = [...slots.indexed];
    // Stable, as Kotlin's sortedWith: the slots already hold the friends in the listener's order.
    indexed.sort((a, b) {
      final bySearch = (unsearchable.contains(a.$2.service) ? 1 : 0).compareTo(unsearchable.contains(b.$2.service) ? 1 : 0);
      if (bySearch != 0) return bySearch;
      final byFriend = (friends.contains(a.$2.service) ? 0 : 1).compareTo(friends.contains(b.$2.service) ? 0 : 1);
      return byFriend != 0 ? byFriend : a.$1.compareTo(b.$1);
    });
    return [for (final e in indexed) e.$2];
  }

  /// The grid's tiles: the services Yoin searches, in [cards] order.
  List<ServiceSlot> get tiles => [
    for (final s in cards)
      if (!unsearchable.contains(s.service)) s,
  ];

  /// The "去平台里搜" rows under the grid: the [unsearchable] services, in [cards] order.
  List<ServiceSlot> get rows => [
    for (final s in cards)
      if (unsearchable.contains(s.service)) s,
  ];

  /// The listener changed the search: song.link's page names the subject, not the new words, so it steps aside.
  bool get queryEdited => query != subject.defaultQuery;

  SharePhase get phase {
    // The rows are never searched: loading is every searched service still out.
    final searched = slots.where((s) => !unsearchable.contains(s.service));
    final pending = slots.where((s) => s.result is ServiceLoading).length;
    if (searched.isNotEmpty && searched.every((s) => s.result is ServiceLoading)) return SharePhase.loading;
    if (pending > 0 || aggregate is AggregateLoading) return SharePhase.partial;
    return SharePhase.done;
  }

  /// The aggregate card, when it shows: ready and still about the subject.
  AggregateReady? get aggregateCard {
    final a = aggregate;
    return a is AggregateReady && !queryEdited ? a : null;
  }

  /// Services Yoin can't search (their tiles open the service's own search).
  List<ServiceSlot> get webOnly => [
    for (final s in slots)
      if (s.result is ServiceSearchOnWeb) s,
  ];

  /// Services that answered with nothing.
  List<MusicLinkService> get empty => [
    for (final s in slots)
      if (s.result is ServiceEmpty) s.service,
  ];

  /// Every searched service is done and none found anything (and there is no aggregate card).
  bool get nothingFound =>
      phase == SharePhase.done &&
      aggregateCard == null &&
      !slots.any((s) => s.result is ServiceFound || s.result is ServiceFailed);
}

/// The panel's service order (searchable services first) and the services' own search pages.
abstract final class ShareElsewhereServices {
  static const order = [
    MusicLinkService.appleMusic,
    MusicLinkService.spotify,
    MusicLinkService.qqMusic,
    MusicLinkService.netEaseMusic,
    MusicLinkService.deezer,
    MusicLinkService.tidal,
    MusicLinkService.amazonMusic,
    MusicLinkService.qobuz,
    MusicLinkService.lineMusic,
  ];

  /// [enabled] in panel order, less the subject's own service (its link is
  /// what plain Share sends); the listener's [friends] apps first, in their order.
  static List<MusicLinkService> forSubject(
    ShareSubject subject,
    Set<MusicLinkService> enabled, [
    List<MusicLinkService> friends = const [],
  ]) => orderByFriends([
    for (final s in order)
      if (enabled.contains(s) && s != subject.sourceService) s,
  ], friends);

  /// The service's own search page for [query] ([storefront]: Apple Music's two-letter region).
  static String webSearchUrl(MusicLinkService service, String query, String storefront) {
    final q = javaUrlEncode(query.trim()).replaceAll('+', '%20');
    return switch (service) {
      MusicLinkService.spotify => 'https://open.spotify.com/search/$q',
      MusicLinkService.appleMusic => 'https://music.apple.com/$storefront/search?term=$q',
      MusicLinkService.tidal => 'https://tidal.com/search?q=$q',
      MusicLinkService.qobuz => 'https://play.qobuz.com/search?q=$q',
      MusicLinkService.qqMusic => 'https://y.qq.com/n/ryqq/search?w=$q',
      MusicLinkService.netEaseMusic => 'https://music.163.com/#/search/m/?s=$q',
      MusicLinkService.amazonMusic => 'https://music.amazon.com/search/$q',
      MusicLinkService.lineMusic => 'https://music.line.me/webapp/search?query=$q',
      MusicLinkService.deezer => 'https://www.deezer.com/search/$q',
    };
  }

  /// What a share sends: "title — artist" (the plain Share's own line), then the link.
  static String shareText(String title, String? artist, String? url) {
    final line = [
      if (title.trim().isNotEmpty) title,
      if (artist != null && artist.trim().isNotEmpty) artist,
    ].join(' — ');
    return url == null ? line : '$line\n$url';
  }
}

/// The friends' apps first (in the listener's order), then every other service in [rest]'s order.
List<MusicLinkService> orderByFriends(List<MusicLinkService> rest, List<MusicLinkService> friends) => [
  for (final f in friends)
    if (rest.contains(f)) f,
  for (final r in rest)
    if (!friends.contains(r)) r,
];

/// Java's URLEncoder (UTF-8): letters, digits and `.-*_` stay, a space is `+`, the rest `%XX` in upper case.
String javaUrlEncode(String value) {
  final b = StringBuffer();
  for (final byte in utf8.encode(value)) {
    final c = String.fromCharCode(byte);
    if ((byte >= 0x30 && byte <= 0x39) ||
        (byte >= 0x41 && byte <= 0x5A) ||
        (byte >= 0x61 && byte <= 0x7A) ||
        c == '.' ||
        c == '-' ||
        c == '*' ||
        c == '_') {
      b.write(c);
    } else if (byte == 0x20) {
      b.write('+');
    } else {
      b.write('%${byte.toRadixString(16).toUpperCase().padLeft(2, '0')}');
    }
  }
  return b.toString();
}

/// The listener's region as two letters ("JP", "CN"; "US" when the device names none): song.link's `userCountry`.
String shareRegion([Locale? locale]) {
  final country = (locale ?? PlatformDispatcher.instance.locale).countryCode;
  return country != null && country.length == 2 ? country.toUpperCase() : 'US';
}

/// [shareRegion] as an Apple Music storefront ("jp").
String shareRegionStorefront([Locale? locale]) => shareRegion(locale).toLowerCase();
