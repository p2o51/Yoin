/// The Inbox (收件箱; Android data/inbox/InboxModels.kt, docs/design.md ›
/// Inbox): a short to-listen list living as the first chip of Library. Local
/// to this device only, never synced or exported. What is kept here is
/// provider-neutral; where each entry is in each of the listener's accounts
/// is [InboxMatch], one per account.
library;

import 'package:flutter/foundation.dart';

import '../openin/kotlin_text.dart';
import '../openin/music_link.dart';
import 'navidrome_share.dart';

enum InboxKind {
  song('song'),
  album('album'),

  /// A playlist shared in (YOI-46). It lives on its service alone, so it isn't
  /// looked for in each account and has no 加入资料库: the row opens it.
  playlist('playlist'),

  /// An artist shared in, kept like a [playlist]: opened from the row, not matched per account.
  artist('artist'),

  /// A screenshot or photo (YOI-97): the picture kept with the text read off
  /// it on the device and the songs that text names found in the listener's
  /// accounts ([InboxImage]). Not matched itself: its songs are.
  image('image');

  const InboxKind(this.token);
  final String token;

  /// Looked for in each account and added to a library from the row (songs and albums).
  bool get matchable => this == song || this == album;

  static InboxKind of(String? token) => values.firstWhere((k) => k.token == token, orElse: () => song);
}

/// How an entry came in: its small word on the row ("搜索 · 12 分钟前").
enum InboxOrigin {
  /// Typed into the "+" sheet's search.
  searched('searched'),

  /// An album's barcode, scanned from the "+" sheet.
  scanned('scanned'),

  /// Shared into Yoin from another app's share sheet.
  shared('shared'),

  /// A music link Yoin noticed on the clipboard (the Open in Yoin card's 加入收件箱).
  link('link'),

  /// Heard around the listener (song recognition). Never made on HarmonyOS
  /// (no ShazamKit); kept so an entry from a restored Android row reads right.
  recognized('recognized'),

  /// Put in from one of Yoin's own menus ("Added in Yoin").
  added('added'),

  /// An audio file shared in from another app (Inbox phase 2).
  file('file'),

  /// A song list pasted as plain text and split into songs on the device (Inbox phase 1).
  text('text'),

  /// Picked from the device's photos in the Inbox itself (YOI-97).
  picked('picked'),

  /// Pasted from the clipboard in the Inbox itself (an image copied, YOI-97).
  pasted('pasted');

  const InboxOrigin(this.token);
  final String token;

  static InboxOrigin of(String? token) => values.firstWhere((o) => o.token == token, orElse: () => searched);
}

/// How the Inbox ships while there is no purchase (Android InboxRelease).
enum InboxReleaseMode {
  /// The free rolling Inbox of [InboxCapacity.freeLimit]: full state, footnote and capacity page, no purchase.
  cap10,

  /// No cap at all: nothing evicted, no full mark, footnote or capacity page; archived entries are kept.
  unlimited,
}

abstract final class InboxRelease {
  static const mode = InboxReleaseMode.cap10;

  /// The capacity page's price line and unlock button. Off until billing is wired.
  static const showsPurchase = false;
}

/// How much the Inbox holds. The free Inbox is a rolling queue of
/// [freeLimit]: adding past it quietly lets the oldest go, never blocking the
/// add. [weightOf] is what one entry counts for (owner 2026-12-04: an album
/// counts as one, like a song).
abstract final class InboxCapacity {
  static const freeLimit = 10;

  static int weightOf(InboxKind kind) => 1;

  /// The cap in force, or null for none.
  static int? limit({required bool unlimited}) => unlimited ? null : freeLimit;
}

/// Where an entry is in the list's life.
enum InboxState {
  inbox('inbox'),
  archived('archived'),

  /// Archived on the free Inbox: gone for good (kept only as 回响's date).
  discarded('discarded'),

  /// Rolled off the end of the free Inbox.
  evicted('evicted'),

  /// Added to a library from the row.
  library('library');

  const InboxState(this.token);
  final String token;

  static InboxState of(String? token) => values.firstWhere((s) => s.token == token, orElse: () => inbox);
}

/// Something about to be added. [known] is where it already is, when it came from one of the listener's accounts.
@immutable
final class InboxDraft {
  const InboxDraft({
    required this.kind,
    required this.title,
    required this.artist,
    required this.origin,
    this.album,
    this.artworkUrl,
    this.coverKey,
    this.coverProfileId,
    this.isrc,
    this.upc,
    this.durationSec,
    this.originService,
    this.originProvider,
    this.originId,
    this.known,
    this.linkUrl,
  });

  final InboxKind kind;
  final String title;
  final String artist;
  final String? album;
  final String? artworkUrl;
  final String? coverKey;
  final String? coverProfileId;
  final String? isrc;
  final String? upc;
  final int? durationSec;
  final InboxOrigin origin;
  final String? originService;
  final String? originProvider;
  final String? originId;
  final InboxKnownMatch? known;

  /// The music link it came from ([MusicLink.canonicalUrl]), when shared in.
  final String? linkUrl;
}

/// The account the draft was found in and the match there (a search hit on the account in use).
@immutable
final class InboxKnownMatch {
  const InboxKnownMatch(this.profileId, this.match);
  final String profileId;
  final InboxMatch match;
}

/// One Inbox row, whatever its [state] (Android InboxEntryRow + InboxEntry).
@immutable
final class InboxEntry {
  const InboxEntry({
    required this.id,
    required this.kind,
    required this.title,
    required this.artist,
    required this.origin,
    required this.dedupeKey,
    required this.state,
    required this.addedAt,
    required this.listedAt,
    required this.updatedAt,
    this.album,
    this.artworkUrl,
    this.coverKey,
    this.coverProfileId,
    this.isrc,
    this.upc,
    this.durationSec,
    this.originService,
    this.originProvider,
    this.originId,
    this.linkUrl,
  });

  final String id;
  final InboxKind kind;
  final String title;
  final String artist;
  final String? album;
  final String? artworkUrl;
  final String? coverKey;
  final String? coverProfileId;
  final String? isrc;
  final String? upc;
  final int? durationSec;
  final InboxOrigin origin;
  final String? originService;
  final String? originProvider;
  final String? originId;
  final String dedupeKey;
  final InboxState state;

  /// First found (回响's date); never moves.
  final int addedAt;

  /// When it went on top of the list (the list's order).
  final int listedAt;
  final int updatedAt;

  /// The music link it came from (a share), its canonical URL; null for one searched or scanned.
  final String? linkUrl;

  bool get listed => state == InboxState.inbox;

  /// Kept from a shared link whose title isn't read yet: the row reads "Spotify
  /// link · Will match later" and is filled in, then matched, once the link is read.
  bool get pending => linkUrl != null && ktIsBlank(title);

  /// Looked for in each account: a song or album whose title is known.
  bool get matchable => kind.matchable && !pending;

  /// A playlist whose songs Yoin keeps beside it and looks for in each
  /// account: a NetEase / QQ Music playlist read from its link, a list split
  /// from text, or a Navidrome share of several songs.
  bool get keepsSongs =>
      kind == InboxKind.playlist &&
      !pending &&
      (origin == InboxOrigin.text || InboxPlaylist.readsSongs(linkUrl) || fromNavidromeShare);

  /// Kept from a Navidrome public share link (Inbox phase 2): it carries the share's own audio.
  bool get fromNavidromeShare =>
      linkUrl != null && originService == navidromeService && NavidromeShareParser.parse(linkUrl!) != null;

  InboxEntry copyWith({
    InboxKind? kind,
    String? title,
    String? artist,
    String? album,
    String? artworkUrl,
    String? isrc,
    int? durationSec,
    InboxOrigin? origin,
    String? originService,
    String? linkUrl,
    String? dedupeKey,
    InboxState? state,
    int? listedAt,
    int? updatedAt,
  }) => InboxEntry(
    id: id,
    kind: kind ?? this.kind,
    title: title ?? this.title,
    artist: artist ?? this.artist,
    album: album ?? this.album,
    artworkUrl: artworkUrl ?? this.artworkUrl,
    coverKey: coverKey,
    coverProfileId: coverProfileId,
    isrc: isrc ?? this.isrc,
    upc: upc,
    durationSec: durationSec ?? this.durationSec,
    origin: origin ?? this.origin,
    originService: originService ?? this.originService,
    originProvider: originProvider,
    originId: originId,
    linkUrl: linkUrl ?? this.linkUrl,
    dedupeKey: dedupeKey ?? this.dedupeKey,
    state: state ?? this.state,
    addedAt: addedAt,
    listedAt: listedAt ?? this.listedAt,
    updatedAt: updatedAt ?? this.updatedAt,
  );

  Map<String, Object?> toJson() => {
    'id': id,
    'kind': kind.token,
    'title': title,
    'artist': artist,
    'album': ?album,
    'artworkUrl': ?artworkUrl,
    'coverKey': ?coverKey,
    'coverProfileId': ?coverProfileId,
    'isrc': ?isrc,
    'upc': ?upc,
    'durationSec': ?durationSec,
    'origin': origin.token,
    'originService': ?originService,
    'originProvider': ?originProvider,
    'originId': ?originId,
    'linkUrl': ?linkUrl,
    'dedupeKey': dedupeKey,
    'state': state.token,
    'addedAt': addedAt,
    'listedAt': listedAt,
    'updatedAt': updatedAt,
  };

  static InboxEntry? fromJson(Object? json) {
    if (json is! Map) return null;
    final id = json['id'];
    if (id is! String || id.isEmpty) return null;
    String? s(String k) => json[k] is String ? json[k] as String : null;
    int? n(String k) => json[k] is num ? (json[k] as num).toInt() : null;
    final kind = InboxKind.of(s('kind'));
    final title = s('title') ?? '';
    final artist = s('artist') ?? '';
    return InboxEntry(
      id: id,
      kind: kind,
      title: title,
      artist: artist,
      album: s('album'),
      artworkUrl: s('artworkUrl'),
      coverKey: s('coverKey'),
      coverProfileId: s('coverProfileId'),
      isrc: s('isrc'),
      upc: s('upc'),
      durationSec: n('durationSec'),
      origin: InboxOrigin.of(s('origin')),
      originService: s('originService'),
      originProvider: s('originProvider'),
      originId: s('originId'),
      linkUrl: s('linkUrl'),
      dedupeKey: s('dedupeKey') ?? InboxDedupe.key(kind, title, artist),
      state: InboxState.of(s('state')),
      addedAt: n('addedAt') ?? 0,
      listedAt: n('listedAt') ?? 0,
      updatedAt: n('updatedAt') ?? 0,
    );
  }
}

/// What the Inbox names a Navidrome share's service on its rows ("Navidrome 分享"). A product name: not translated.
const navidromeService = 'Navidrome';

/// Where an entry is in one account.
@immutable
final class InboxMatch {
  const InboxMatch.found({
    required this.provider,
    required String this.mediaId,
    required String this.title,
    this.detail,
    this.year,
    this.trackCount,
    this.inLibrary = false,
  }) : found = true;

  const InboxMatch.notFound(this.provider)
    : found = false,
      mediaId = null,
      title = null,
      detail = null,
      year = null,
      trackCount = null,
      inLibrary = false;

  final String provider;
  final bool found;

  /// Raw in the provider's namespace.
  final String? mediaId;
  final String? title;

  /// The album (a song) or artist (an album).
  final String? detail;
  final int? year;
  final int? trackCount;
  final bool inLibrary;

  InboxMatch withInLibrary() => found
      ? InboxMatch.found(
          provider: provider,
          mediaId: mediaId!,
          title: title!,
          detail: detail,
          year: year,
          trackCount: trackCount,
          inLibrary: true,
        )
      : this;

  Map<String, Object?> toJson() => {
    'provider': provider,
    'found': found,
    'mediaId': ?mediaId,
    'title': ?title,
    'detail': ?detail,
    'year': ?year,
    'trackCount': ?trackCount,
    if (inLibrary) 'inLibrary': true,
  };

  static InboxMatch? fromJson(Object? json) {
    if (json is! Map) return null;
    final provider = json['provider'];
    if (provider is! String) return null;
    final mediaId = json['mediaId'];
    if (json['found'] == true && mediaId is String) {
      return InboxMatch.found(
        provider: provider,
        mediaId: mediaId,
        title: json['title'] is String ? json['title'] as String : '',
        detail: json['detail'] is String ? json['detail'] as String : null,
        year: (json['year'] as num?)?.toInt(),
        trackCount: (json['trackCount'] as num?)?.toInt(),
        inLibrary: json['inLibrary'] == true,
      );
    }
    return InboxMatch.notFound(provider);
  }

  @override
  bool operator ==(Object other) =>
      other is InboxMatch &&
      other.provider == provider &&
      other.found == found &&
      other.mediaId == mediaId &&
      other.title == title &&
      other.detail == detail &&
      other.year == year &&
      other.trackCount == trackCount &&
      other.inLibrary == inLibrary;

  @override
  int get hashCode => Object.hash(provider, found, mediaId, title, detail, year, trackCount, inLibrary);
}

/// A listed entry with its matches by profile id.
@immutable
final class InboxItem {
  const InboxItem(this.entry, this.matches);
  final InboxEntry entry;
  final Map<String, InboxMatch> matches;
}

/// What an add did: the entry's id, whether it is new, what it was before (a re-add) and what rolled off.
@immutable
final class InboxAddResult {
  const InboxAddResult({required this.entryId, required this.created, this.previous, this.evicted = const []});

  final String entryId;
  final bool created;
  final InboxEntry? previous;
  final List<InboxEntry> evicted;

  List<String> get evictedIds => [for (final e in evicted) e.id];

  /// It was in the list already (not archived): the add only moved it to the top.
  bool get wasListed => previous?.state == InboxState.inbox;
}

/// What keeping a shared link did: the entry, whether it was in the list already, and what the add pushed off.
@immutable
final class InboxLinkKept {
  const InboxLinkKept({required this.entry, required this.created, required this.wasListed, this.evicted = const []});
  final InboxEntry entry;
  final bool created;
  final bool wasListed;
  final List<InboxEntry> evicted;
}

/// What filling a kept link in did: the entry it is now ([entryId], another one when [merged]).
@immutable
final class InboxLinkFilled {
  const InboxLinkFilled(this.entryId, {required this.merged, required this.alreadyListed});
  final String entryId;
  final bool merged;
  final bool alreadyListed;
}

/// What an archive did, for its Undo: the row as it was, and whether it is kept (the unlimited Inbox) or gone.
@immutable
final class InboxArchiveResult {
  const InboxArchiveResult({required this.entryId, required this.kept, required this.previous});
  final String entryId;
  final bool kept;
  final InboxEntry previous;
}

/// The same thing added twice is one entry: kind, title and artist folded (case, width, accents, spaces).
abstract final class InboxDedupe {
  static String key(InboxKind kind, String title, String artist) => '${kind.token}|${fold(title)}|${fold(artist)}';

  /// Whether [query]'s words all appear in [fields] (folded the same way): the archive's search.
  static bool matches(String query, List<String?> fields) {
    final words = fold(query).split(' ').where((w) => w.isNotEmpty).toList();
    if (words.isEmpty) return false;
    final haystack = [for (final f in fields) ?f].map(fold).join(' ');
    return words.every(haystack.contains);
  }

  /// NFKD-ish folding without a Unicode table: full-width ASCII to ASCII,
  /// Latin accents dropped, lower case, whitespace runs to one space.
  static String fold(String text) {
    final out = StringBuffer();
    for (final rune in text.runes) {
      var c = rune;
      if (c >= 0xFF01 && c <= 0xFF5E) c -= 0xFEE0; // full-width ASCII
      if (c == 0x3000) c = 0x20; // ideographic space
      if (c >= 0x0300 && c <= 0x036F) continue; // combining marks
      out.write(_latinBase[c] ?? String.fromCharCode(c));
    }
    return ktTrim(out.toString().toLowerCase().replaceAll(RegExp(r'\s+'), ' '));
  }

  static final Map<int, String> _latinBase = () {
    const groups = {
      'a': 'àáâãäåāăą',
      'A': 'ÀÁÂÃÄÅĀĂĄ',
      'c': 'çćĉċč',
      'C': 'ÇĆĈĊČ',
      'e': 'èéêëēĕėęě',
      'E': 'ÈÉÊËĒĔĖĘĚ',
      'i': 'ìíîïĩīĭį',
      'I': 'ÌÍÎÏĨĪĬĮİ',
      'n': 'ñńņňŉ',
      'N': 'ÑŃŅŇ',
      'o': 'òóôõöōŏő',
      'O': 'ÒÓÔÕÖŌŎŐ',
      'u': 'ùúûüũūŭůűų',
      'U': 'ÙÚÛÜŨŪŬŮŰŲ',
      'y': 'ýÿŷ',
      'Y': 'ÝŸŶ',
      's': 'śŝşš',
      'S': 'ŚŜŞŠ',
      'z': 'źżž',
      'Z': 'ŹŻŽ',
      'g': 'ĝğġģ',
      'G': 'ĜĞĠĢ',
      'r': 'ŕŗř',
      'R': 'ŔŖŘ',
      'l': 'ĺļľŀł',
      'L': 'ĹĻĽĿŁ',
      't': 'ţťŧ',
      'T': 'ŢŤŦ',
      'd': 'ďđ',
      'D': 'ĎĐ',
    };
    return {
      for (final e in groups.entries)
        for (final r in e.value.runes) r: e.key,
    };
  }();
}

// ── Kept playlists (YOI-63, phase 1 text lists, phase 2 shares) ──────────────

/// One song of a kept playlist, in playlist order.
@immutable
final class InboxPlaylistTrack {
  const InboxPlaylistTrack({required this.title, this.artists = const [], this.album, this.durationSec});

  final String title;
  final List<String> artists;
  final String? album;
  final int? durationSec;

  String get artist => artists.join(', ');

  Map<String, Object?> toJson() => {'title': title, 'artists': artists, 'album': ?album, 'durationSec': ?durationSec};

  static InboxPlaylistTrack? fromJson(Object? json) {
    if (json is! Map || json['title'] is! String) return null;
    return InboxPlaylistTrack(
      title: json['title'] as String,
      artists: [
        for (final a in (json['artists'] as List?) ?? const [])
          if (a is String) a,
      ],
      album: json['album'] is String ? json['album'] as String : null,
      durationSec: (json['durationSec'] as num?)?.toInt(),
    );
  }

  @override
  bool operator ==(Object other) =>
      other is InboxPlaylistTrack &&
      other.title == title &&
      listEquals(other.artists, artists) &&
      other.album == album &&
      other.durationSec == durationSec;

  @override
  int get hashCode => Object.hash(title, Object.hashAll(artists), album, durationSec);
}

/// The songs kept with Inbox entry [entryId]. [service] is the link's
/// service wire name ("NetEaseMusic"), [textService] for a list split from
/// text, [originalService] for a share's own songs.
@immutable
final class InboxPlaylist {
  const InboxPlaylist({
    required this.entryId,
    required this.service,
    required this.totalTracks,
    required this.tracks,
    required this.readAt,
    this.owner,
    this.description,
    this.episode = false,
  });

  final String entryId;
  final String? service;
  final String? owner;
  final String? description;
  final bool episode;
  final int totalTracks;
  final List<InboxPlaylistTrack> tracks;
  final int readAt;

  static const textService = 'text';
  static const originalService = 'original';

  /// The most songs kept of one playlist.
  static const maxTracks = 1000;

  /// Whether an entry kept from [linkUrl] has songs Yoin reads and keeps: a
  /// NetEase / QQ Music playlist or a NetEase radio program.
  static bool readsSongs(String? linkUrl) {
    if (linkUrl == null) return false;
    final link = MusicLinkParser.parse(linkUrl);
    return link != null && readsSongsOf(link);
  }

  static bool readsSongsOf(MusicLink link) =>
      link.kind == MusicLinkKind.playlist &&
      (link.service == MusicLinkService.netEaseMusic || link.service == MusicLinkService.qqMusic);

  Map<String, Object?> toJson() => {
    'entryId': entryId,
    'service': ?service,
    'owner': ?owner,
    'description': ?description,
    if (episode) 'episode': true,
    'totalTracks': totalTracks,
    'tracks': [for (final t in tracks) t.toJson()],
    'readAt': readAt,
  };

  static InboxPlaylist? fromJson(Object? json) {
    if (json is! Map || json['entryId'] is! String) return null;
    final tracks = [for (final t in (json['tracks'] as List?) ?? const []) ?InboxPlaylistTrack.fromJson(t)];
    return InboxPlaylist(
      entryId: json['entryId'] as String,
      service: json['service'] is String ? json['service'] as String : null,
      owner: json['owner'] is String ? json['owner'] as String : null,
      description: json['description'] is String ? json['description'] as String : null,
      episode: json['episode'] == true,
      totalTracks: (json['totalTracks'] as num?)?.toInt() ?? tracks.length,
      tracks: tracks,
      readAt: (json['readAt'] as num?)?.toInt() ?? 0,
    );
  }
}

/// One song's match inside a kept playlist for a single account.
@immutable
final class InboxPlaylistTrackMatch {
  const InboxPlaylistTrackMatch({
    required this.position,
    required this.status,
    this.trackId,
    this.title,
    this.artist,
    this.album,
    this.albumId,
    this.coverKey,
    this.durationSec,
  });

  final int position;

  /// One of [matched], [picked], [uncertain], [notFound], [removed].
  final String status;

  /// The account's song, `provider:rawId` ([MediaId.toString]).
  final String? trackId;
  final String? title;
  final String? artist;
  final String? album;
  final String? albumId;
  final String? coverKey;
  final int? durationSec;

  static const matched = 'matched';
  static const picked = 'picked';
  static const uncertain = 'uncertain';
  static const notFound = 'not_found';
  static const removed = 'removed';

  bool get isPlayable => (status == matched || status == picked) && trackId != null && trackId!.isNotEmpty;
  bool get isRemoved => status == removed;
  bool get isUnmatched => status == notFound || status == uncertain;

  Map<String, Object?> toJson() => {
    'position': position,
    'status': status,
    'trackId': ?trackId,
    'title': ?title,
    'artist': ?artist,
    'album': ?album,
    'albumId': ?albumId,
    'coverKey': ?coverKey,
    'durationSec': ?durationSec,
  };

  static InboxPlaylistTrackMatch? fromJson(Object? json) {
    if (json is! Map || json['position'] is! num || json['status'] is! String) return null;
    String? s(String k) => json[k] is String ? json[k] as String : null;
    return InboxPlaylistTrackMatch(
      position: (json['position'] as num).toInt(),
      status: json['status'] as String,
      trackId: s('trackId'),
      title: s('title'),
      artist: s('artist'),
      album: s('album'),
      albumId: s('albumId'),
      coverKey: s('coverKey'),
      durationSec: (json['durationSec'] as num?)?.toInt(),
    );
  }
}

/// One account's matches for a kept playlist: how far it got ([checkedCount] of [totalTracks]).
@immutable
final class InboxPlaylistMatch {
  const InboxPlaylistMatch({
    required this.entryId,
    required this.profileId,
    required this.provider,
    required this.checkedCount,
    required this.totalTracks,
    required this.tracks,
    required this.completed,
    required this.updatedAt,
  });

  final String entryId;
  final String profileId;
  final String provider;
  final int checkedCount;
  final int totalTracks;
  final List<InboxPlaylistTrackMatch> tracks;
  final bool completed;
  final int updatedAt;

  Map<int, InboxPlaylistTrackMatch> get byPosition => {for (final t in tracks) t.position: t};

  int get foundCount => tracks.where((t) => t.isPlayable).length;
  int get removedCount => tracks.where((t) => t.isRemoved).length;

  /// The songs that count (removed ones don't).
  int get effectiveTotal => totalTracks - removedCount;

  Map<String, Object?> toJson() => {
    'entryId': entryId,
    'profileId': profileId,
    'provider': provider,
    'checkedCount': checkedCount,
    'totalTracks': totalTracks,
    'tracks': [for (final t in tracks) t.toJson()],
    'completed': completed,
    'updatedAt': updatedAt,
  };

  static InboxPlaylistMatch? fromJson(Object? json) {
    if (json is! Map || json['entryId'] is! String || json['profileId'] is! String) return null;
    return InboxPlaylistMatch(
      entryId: json['entryId'] as String,
      profileId: json['profileId'] as String,
      provider: json['provider'] is String ? json['provider'] as String : '',
      checkedCount: (json['checkedCount'] as num?)?.toInt() ?? 0,
      totalTracks: (json['totalTracks'] as num?)?.toInt() ?? 0,
      tracks: [for (final t in (json['tracks'] as List?) ?? const []) ?InboxPlaylistTrackMatch.fromJson(t)],
      completed: json['completed'] == true,
      updatedAt: (json['updatedAt'] as num?)?.toInt() ?? 0,
    );
  }
}

// ── An entry's own audio (Inbox phase 2, the "temporary source") ─────────────

/// One track of an entry's own audio. [source] is a share track's token, or a file's name in the Inbox folder.
@immutable
final class InboxOriginalTrack {
  const InboxOriginalTrack({required this.title, required this.source, this.artist = '', this.album, this.durationSec});

  final String title;
  final String artist;
  final String? album;
  final int? durationSec;
  final String source;

  Map<String, Object?> toJson() => {
    'title': title,
    'artist': artist,
    'album': ?album,
    'durationSec': ?durationSec,
    'source': source,
  };

  static InboxOriginalTrack? fromJson(Object? json) {
    if (json is! Map || json['title'] is! String || json['source'] is! String) return null;
    return InboxOriginalTrack(
      title: json['title'] as String,
      artist: json['artist'] is String ? json['artist'] as String : '',
      album: json['album'] is String ? json['album'] as String : null,
      durationSec: (json['durationSec'] as num?)?.toInt(),
      source: json['source'] as String,
    );
  }
}

enum InboxOriginalType {
  navidromeShare('navidrome_share'),
  file('file');

  const InboxOriginalType(this.token);
  final String token;

  static InboxOriginalType of(String? token) => values.firstWhere((t) => t.token == token, orElse: () => file);
}

/// The audio entry [entryId] carries itself.
@immutable
final class InboxOriginal {
  const InboxOriginal({
    required this.entryId,
    required this.type,
    required this.tracks,
    required this.readAt,
    this.pageUrl,
    this.coverUrl,
    this.downloadable = false,
    this.format,
    this.appName,
    this.filePath,
    this.sizeBytes,
    this.expired = false,
  });

  final String entryId;
  final InboxOriginalType type;
  final String? pageUrl;
  final List<InboxOriginalTrack> tracks;
  final String? coverUrl;
  final bool downloadable;
  final String? format;
  final String? appName;
  final String? filePath;
  final int? sizeBytes;
  final bool expired;
  final int readAt;

  /// The share it plays from; null for a file.
  NavidromeShareLink? get share => pageUrl == null ? null : NavidromeShareParser.parse(pageUrl!);

  /// The server a share is on ("music.example.com"); null for a file.
  String? get host => share?.host;

  /// Track [index]'s stream: a share's stream URL, a file's file: URI; null when there's none.
  String? streamOf(int index) {
    if (index < 0 || index >= tracks.length) return null;
    return switch (type) {
      InboxOriginalType.navidromeShare => share?.streamUrl(tracks[index].source),
      InboxOriginalType.file => filePath == null ? null : Uri.file(filePath!).toString(),
    };
  }

  /// Track [index]'s cover: a share track's own, else the share's or the file's.
  String? coverOf(int index) => switch (type) {
    InboxOriginalType.navidromeShare =>
      (index >= 0 && index < tracks.length ? share?.coverUrl(tracks[index].source) : null) ?? coverUrl,
    InboxOriginalType.file => coverUrl,
  };

  InboxOriginal copyWith({List<InboxOriginalTrack>? tracks, String? coverUrl, bool? expired, int? readAt}) =>
      InboxOriginal(
        entryId: entryId,
        type: type,
        pageUrl: pageUrl,
        tracks: tracks ?? this.tracks,
        coverUrl: coverUrl ?? this.coverUrl,
        downloadable: downloadable,
        format: format,
        appName: appName,
        filePath: filePath,
        sizeBytes: sizeBytes,
        expired: expired ?? this.expired,
        readAt: readAt ?? this.readAt,
      );

  InboxOriginal forEntry(String id) => InboxOriginal(
    entryId: id,
    type: type,
    pageUrl: pageUrl,
    tracks: tracks,
    coverUrl: coverUrl,
    downloadable: downloadable,
    format: format,
    appName: appName,
    filePath: filePath,
    sizeBytes: sizeBytes,
    expired: expired,
    readAt: readAt,
  );

  Map<String, Object?> toJson() => {
    'entryId': entryId,
    'type': type.token,
    'pageUrl': ?pageUrl,
    'tracks': [for (final t in tracks) t.toJson()],
    'coverUrl': ?coverUrl,
    if (downloadable) 'downloadable': true,
    'format': ?format,
    'appName': ?appName,
    'filePath': ?filePath,
    'sizeBytes': ?sizeBytes,
    if (expired) 'expired': true,
    'readAt': readAt,
  };

  static InboxOriginal? fromJson(Object? json) {
    if (json is! Map || json['entryId'] is! String) return null;
    String? s(String k) => json[k] is String ? json[k] as String : null;
    return InboxOriginal(
      entryId: json['entryId'] as String,
      type: InboxOriginalType.of(s('type')),
      pageUrl: s('pageUrl'),
      tracks: [for (final t in (json['tracks'] as List?) ?? const []) ?InboxOriginalTrack.fromJson(t)],
      coverUrl: s('coverUrl'),
      downloadable: json['downloadable'] == true,
      format: s('format'),
      appName: s('appName'),
      filePath: s('filePath'),
      sizeBytes: (json['sizeBytes'] as num?)?.toInt(),
      expired: json['expired'] == true,
      readAt: (json['readAt'] as num?)?.toInt() ?? 0,
    );
  }
}
