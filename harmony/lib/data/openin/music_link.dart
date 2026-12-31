/// "Open in Yoin" (docs/open-in-yoin.md): a music link found in shared text or
/// on the clipboard. A Dart port of :shared `YoinMusicLink.kt` (Android and
/// iOS call the Kotlin), held to it by the golden vectors in
/// shared/src/commonTest/resources/golden/music-links.json
/// (test/data/openin/music_links_golden_test.dart). Pure: no network; never
/// throws. A short link is [MusicLinkKind.shortLink]: the resolver follows its
/// redirect and parses where it lands.
library;

import 'kotlin_text.dart';

/// The service a link belongs to (YoinMusicLinkService). [wire] is the Kotlin
/// enum name: what the settings keep and what the golden file says.
enum MusicLinkService {
  spotify('Spotify'),
  appleMusic('AppleMusic'),
  tidal('Tidal'),
  qobuz('Qobuz'),
  qqMusic('QQMusic'),
  netEaseMusic('NetEaseMusic'),
  amazonMusic('AmazonMusic'),
  lineMusic('LineMusic'),

  /// Deezer (0.6.4): `deezer.com/[locale/]{track|album|artist|playlist}/<id>`, `link.deezer.com` short links.
  deezer('Deezer');

  const MusicLinkService(this.wire);

  final String wire;

  static MusicLinkService? fromWire(String? wire) => values.where((s) => s.wire == wire).firstOrNull;
}

/// What a link points at (YoinMusicLinkKind). [shortLink]: a redirect whose target isn't known yet.
enum MusicLinkKind {
  track('Track'),
  album('Album'),
  playlist('Playlist'),
  artist('Artist'),
  shortLink('ShortLink');

  const MusicLinkKind(this.wire);

  final String wire;

  static MusicLinkKind? fromWire(String? wire) => values.where((k) => k.wire == wire).firstOrNull;
}

/// One music link (YoinMusicLink). [id] is the service's own id (or the code
/// of a short link). [storefront]: the Apple Music storefront ("us", "jp") or
/// Amazon Music's domain suffix ("com", "co.jp"); null when none. [url] is the
/// link as it was found.
final class MusicLink {
  const MusicLink(this.service, this.kind, this.id, this.storefront, this.url);

  final MusicLinkService service;
  final MusicLinkKind kind;
  final String id;
  final String? storefront;
  final String url;

  /// The storefront an Apple Music catalog read uses when the link names none.
  static const defaultStorefront = 'us';

  /// [id]'s prefix for a NetEase radio program ([isNetEaseProgram]).
  static const netEaseProgramPrefix = 'program:';

  /// A NetEase Cloud Music radio program (节目, "声音": a DJ's episode), kept
  /// as a [MusicLinkKind.playlist] whose [id] is `program:<id>`: what Yoin
  /// reads of it is its song list, like a playlist's.
  bool get isNetEaseProgram => service == MusicLinkService.netEaseMusic && id.startsWith(netEaseProgramPrefix);

  /// A short link: follow its redirect, then parse the URL it lands on.
  bool get needsRedirectResolution => kind == MusicLinkKind.shortLink;

  /// Only Spotify and Apple Music have Yoin accounts (Hit); every other service routes as Found.
  bool get supportsDirectOpen => service == MusicLinkService.spotify || service == MusicLinkService.appleMusic;

  /// The same item whatever the link's decorations (`si=`, `intl-de`, the slug).
  String get key => '${service.wire}:${kind.wire}:$id';

  /// The service's canonical web URL for the item; [url] for a short link.
  String get canonicalUrl {
    if (kind == MusicLinkKind.shortLink) return url;
    return switch (service) {
      MusicLinkService.spotify => 'https://open.spotify.com/${_spotifyPath(kind)}/$id',
      MusicLinkService.appleMusic =>
        'https://music.apple.com/${storefront ?? defaultStorefront}/${_appleMusicPath(kind)}/$id',
      MusicLinkService.tidal => 'https://tidal.com/browse/${_spotifyPath(kind)}/$id',
      MusicLinkService.qobuz => 'https://open.qobuz.com/${_qobuzPath(kind)}/$id',
      MusicLinkService.qqMusic => _qqCanonicalUrl(),
      MusicLinkService.netEaseMusic when isNetEaseProgram =>
        'https://music.163.com/program?id=${id.substring(netEaseProgramPrefix.length)}',
      MusicLinkService.netEaseMusic => 'https://music.163.com/${_spotifyPath(kind).replaceAll('track', 'song')}?id=$id',
      MusicLinkService.amazonMusic => 'https://music.amazon.${storefront ?? 'com'}/${_amazonPath(kind)}/$id',
      MusicLinkService.lineMusic => 'https://music.line.me/webapp/${_spotifyPath(kind)}/$id',
      MusicLinkService.deezer => 'https://www.deezer.com/${_spotifyPath(kind)}/$id',
    };
  }

  String _qqCanonicalUrl() {
    if (id.startsWith('songid:')) return 'https://i.y.qq.com/v8/playsong.html?songid=${id.substring(7)}';
    return switch (kind) {
      MusicLinkKind.track => 'https://y.qq.com/n/ryqq/songDetail/$id',
      MusicLinkKind.album => 'https://y.qq.com/n/ryqq/albumDetail/$id',
      MusicLinkKind.artist => 'https://y.qq.com/n/ryqq/singer/$id',
      MusicLinkKind.playlist => 'https://y.qq.com/n/ryqq/playlist/$id',
      MusicLinkKind.shortLink => url,
    };
  }

  @override
  bool operator ==(Object other) =>
      other is MusicLink &&
      other.service == service &&
      other.kind == kind &&
      other.id == id &&
      other.storefront == storefront &&
      other.url == url;

  @override
  int get hashCode => Object.hash(service, kind, id, storefront, url);

  @override
  String toString() => 'MusicLink($key, $storefront, $url)';
}

String _spotifyPath(MusicLinkKind kind) => switch (kind) {
  MusicLinkKind.track => 'track',
  MusicLinkKind.album => 'album',
  MusicLinkKind.playlist => 'playlist',
  MusicLinkKind.artist => 'artist',
  MusicLinkKind.shortLink => '',
};

String _appleMusicPath(MusicLinkKind kind) => switch (kind) {
  MusicLinkKind.track => 'song',
  MusicLinkKind.album => 'album',
  MusicLinkKind.playlist => 'playlist',
  MusicLinkKind.artist => 'artist',
  MusicLinkKind.shortLink => '',
};

String _qobuzPath(MusicLinkKind kind) => switch (kind) {
  MusicLinkKind.track => 'track',
  MusicLinkKind.album => 'album',
  MusicLinkKind.playlist => 'playlist',
  MusicLinkKind.artist => 'interpreter',
  MusicLinkKind.shortLink => '',
};

String _amazonPath(MusicLinkKind kind) => switch (kind) {
  MusicLinkKind.track => 'tracks',
  MusicLinkKind.album => 'albums',
  MusicLinkKind.playlist => 'playlists',
  MusicLinkKind.artist => 'artists',
  MusicLinkKind.shortLink => '',
};

/// Reads supported links from Spotify, Apple Music, TIDAL, Qobuz, QQ Music,
/// NetEase Cloud Music, Amazon Music, LINE MUSIC and Deezer
/// (YoinMusicLinkParser). Pure; never throws.
abstract final class MusicLinkParser {
  /// The first supported link in [text] (shared text, a clipboard), or null.
  static MusicLink? findFirst(String text) => _links(text).firstOrNull;

  /// Every supported link in [text] in its order, the same item once ([MusicLink.key]).
  static List<MusicLink> findAll(String text) {
    final seen = <String>{};
    return [
      for (final link in _links(text))
        if (seen.add(link.key)) link,
    ];
  }

  static Iterable<MusicLink> _links(String text) sync* {
    if (ktIsBlank(text)) return;
    // Both kinds of candidate in the order they appear (Kotlin's sortedBy is stable: web links first on a tie).
    final candidates = [
      for (final (i, m) in _candidate.allMatches(text).indexed) (m.start, i, m[0]!),
      for (final (i, m) in _spotifyUriCandidate.allMatches(text).indexed) (m.start, 1 << 30 | i, m[0]!),
    ]..sort((a, b) => a.$1 != b.$1 ? a.$1.compareTo(b.$1) : a.$2.compareTo(b.$2));
    for (final (_, _, value) in candidates) {
      final link = parse(value);
      if (link != null) yield link;
    }
  }

  /// Whether [text] holds a supported link: [findFirst] without keeping it.
  static bool containsLink(String text) => findFirst(text) != null;

  /// [value] read as one link, or null when it is none Yoin supports.
  static MusicLink? parse(String value) {
    final trimmed = ktTrimEnd(ktTrim(value), _trailingPunctuation);
    if (trimmed.isEmpty) return null;
    if (ktStartsWithIgnoreCase(trimmed, 'spotify:')) return _parseSpotifyUri(trimmed);
    final url = _splitUrl(trimmed);
    if (url == null) return null;
    final host = url.host;
    if (host == 'open.spotify.com' || host == 'play.spotify.com') return _parseSpotifyWeb(url, trimmed);
    if (host == 'spotify.link' || host == 'spoti.fi' || host == 'spotify.app.link') {
      return _parseSimpleShortLink(MusicLinkService.spotify, url);
    }
    if (host == 'music.apple.com' ||
        host == 'geo.music.apple.com' ||
        host == 'embed.music.apple.com' ||
        host == 'itunes.apple.com' ||
        host == 'geo.itunes.apple.com') {
      return _parseAppleMusic(url, trimmed);
    }
    if (host == 'tidal.com' || host == 'listen.tidal.com' || host == 'embed.tidal.com') return _parseTidal(url, trimmed);
    if (host == 'link.tidal.com') return _parseSimpleShortLink(MusicLinkService.tidal, url);
    if (host == 'open.qobuz.com' || host == 'play.qobuz.com' || host == 'qobuz.com') return _parseQobuz(url, trimmed);
    if (host == 'c6.y.qq.com') return _parseQQShortLink(url, trimmed);
    // i2.y.qq.com and the like: the app's share pages (`/n3/other/pages/share/…playlist…`).
    if (host == 'y.qq.com' || host.endsWith('.y.qq.com')) return _parseQQMusic(url, trimmed);
    if (host == 'music.163.com' || host == 'y.music.163.com') return _parseNetEase(url, trimmed);
    if (host == '163cn.tv') return _parseSimpleShortLink(MusicLinkService.netEaseMusic, url);
    if (host.startsWith('music.amazon.')) return _parseAmazonMusic(url, trimmed);
    if (host == 'music.line.me') return _parseLineMusic(url, trimmed);
    if (host == 'deezer.com' || host == 'www.deezer.com') return _parseDeezer(url, trimmed);
    if (host == 'link.deezer.com') return _parseDeezerShortLink(url);
    if (host == 'deezer.page.link') return _parseSimpleShortLink(MusicLinkService.deezer, url);
    return null;
  }

  static MusicLink? _parseSpotifyUri(String value) {
    final parts = ktSubstringBefore(value, '?').split(':');
    final kindIndex = parts.indexWhere((p) => _mediaKind(p) != null);
    if (kindIndex <= 0) return null;
    final kind = _mediaKind(parts[kindIndex])!;
    final id = kindIndex + 1 < parts.length ? parts[kindIndex + 1] : null;
    if (id == null || !_spotifyId.hasMatch(id)) return null;
    return MusicLink(MusicLinkService.spotify, kind, id, null, value);
  }

  static MusicLink? _parseSpotifyWeb(_ParsedUrl url, String original) {
    final segments = [...url.segments];
    if (segments.isNotEmpty && ktStartsWithIgnoreCase(segments.first, 'intl-')) segments.removeAt(0);
    if (ktEqualsIgnoreCase(segments.firstOrNull, 'embed')) segments.removeAt(0);
    if (ktEqualsIgnoreCase(segments.firstOrNull, 'user') && segments.length >= 4) {
      segments.removeAt(0);
      segments.removeAt(0);
    }
    final kind = _mediaKind(segments.elementAtOrNull(0));
    if (kind == null) return null;
    final id = segments.elementAtOrNull(1);
    if (id == null || !_spotifyId.hasMatch(id)) return null;
    return MusicLink(MusicLinkService.spotify, kind, id, null, original);
  }

  static MusicLink? _parseSimpleShortLink(MusicLinkService service, _ParsedUrl url) {
    final code = url.segments.firstOrNull;
    if (code == null || !_shortCode.hasMatch(code)) return null;
    return MusicLink(service, MusicLinkKind.shortLink, code, null, 'https://${url.host}/$code');
  }

  static MusicLink? _parseAppleMusic(_ParsedUrl url, String original) {
    final segments = [...url.segments];
    final first = segments.firstOrNull?.toLowerCase();
    final storefront = first != null && _storefront.hasMatch(first) ? first : null;
    if (storefront != null) segments.removeAt(0);
    final kindSegment = segments.firstOrNull?.toLowerCase();
    if (kindSegment == null) return null;
    final rest = segments.skip(1).toList();
    final lastRaw = rest.lastOrNull;
    if (lastRaw == null) return null;
    final last = ktRemovePrefix(lastRaw, 'id');
    final i = url.query['i'];
    final trackId = i != null && _appleId.hasMatch(i) ? i : null;
    MusicLink link(MusicLinkKind kind, String id) => MusicLink(MusicLinkService.appleMusic, kind, id, storefront, original);
    switch (kindSegment) {
      case 'song':
        return _appleId.hasMatch(last) ? link(MusicLinkKind.track, last) : null;
      case 'album':
        if (trackId != null) return link(MusicLinkKind.track, trackId);
        return _appleId.hasMatch(last) ? link(MusicLinkKind.album, last) : null;
      case 'playlist':
        return _applePlaylistId.hasMatch(lastRaw) ? link(MusicLinkKind.playlist, lastRaw) : null;
      case 'artist':
        return _appleId.hasMatch(last) ? link(MusicLinkKind.artist, last) : null;
      default:
        return null;
    }
  }

  /// TIDAL: `/[browse/]{track|album|artist|playlist}/[<slug>/]<id>[/u]`,
  /// `/[browse/]album/[<slug>/]<albumId>/track/<trackId>[/u]`. A trailing `/u` is a share marker.
  static MusicLink? _parseTidal(_ParsedUrl url, String original) {
    final segments = [...url.segments];
    if (ktEqualsIgnoreCase(segments.firstOrNull, 'browse')) segments.removeAt(0);
    if (ktEqualsIgnoreCase(segments.lastOrNull, 'u') && segments.length >= 3) segments.removeLast();
    if (ktEqualsIgnoreCase(segments.firstOrNull, 'album')) {
      final trackIdx = segments.indexWhere((s) => ktEqualsIgnoreCase(s, 'track'));
      if (trackIdx >= 2 && segments.length == trackIdx + 2) {
        final trackId = segments[trackIdx + 1];
        if (!_digitsId.hasMatch(trackId)) return null;
        return MusicLink(MusicLinkService.tidal, MusicLinkKind.track, trackId, null, original);
      }
    }
    final kind = _mediaKind(segments.elementAtOrNull(0));
    if (kind == null) return null;
    final rest = segments.skip(1).toList();
    if (rest.isEmpty || rest.length > 2) return null;
    final rawId = rest.last;
    final valid = kind == MusicLinkKind.playlist ? _uuidOrId.hasMatch(rawId) : _digitsId.hasMatch(rawId);
    if (!valid) return null;
    return MusicLink(MusicLinkService.tidal, kind, rawId, null, original);
  }

  /// Qobuz: `open.qobuz.com/{track|album|playlist|interpreter|artist}/[<slug>/]<id>`, `qobuz.com/<lang>/album/<slug>/<id>`.
  static MusicLink? _parseQobuz(_ParsedUrl url, String original) {
    final segments = [...url.segments];
    if (segments.isNotEmpty && _localeSegment.hasMatch(segments.first)) segments.removeAt(0);
    final kindSeg = segments.firstOrNull?.toLowerCase();
    final kind = switch (kindSeg) {
      'track' => MusicLinkKind.track,
      'album' => MusicLinkKind.album,
      'playlist' => MusicLinkKind.playlist,
      'interpreter' || 'artist' => MusicLinkKind.artist,
      _ => null,
    };
    if (kind == null) return null;
    final id = segments.skip(1).lastOrNull;
    if (id == null || !_alnumId.hasMatch(id)) return null;
    return MusicLink(MusicLinkService.qobuz, kind, id, null, original);
  }

  /// QQ Music: web `y.qq.com/n/ryqq/…`, legacy `y.qq.com/n/yqq/…`, mobile share pages.
  static MusicLink? _parseQQMusic(_ParsedUrl url, String original) {
    final s = url.segments;
    MusicLink qq(MusicLinkKind kind, String id) => MusicLink(MusicLinkService.qqMusic, kind, id, null, original);
    if (s.length >= 4 &&
        ktEqualsIgnoreCase(s[0], 'n') &&
        (ktEqualsIgnoreCase(s[1], 'ryqq') || ktEqualsIgnoreCase(s[1], 'ryqq_v2'))) {
      final kind = switch (s[2].toLowerCase()) {
        'songdetail' => MusicLinkKind.track,
        'albumdetail' => MusicLinkKind.album,
        'singer' => MusicLinkKind.artist,
        'playlist' => MusicLinkKind.playlist,
        _ => null,
      };
      if (kind == null) return null;
      if (!_alnumId.hasMatch(s[3])) return null;
      return qq(kind, s[3]);
    }
    if (s.length >= 4 && ktEqualsIgnoreCase(s[0], 'n') && ktEqualsIgnoreCase(s[1], 'yqq')) {
      final id = ktRemoveSuffix(s[3], '.html');
      final kind = switch (s[2].toLowerCase()) {
        'song' => MusicLinkKind.track,
        'album' => MusicLinkKind.album,
        'singer' => MusicLinkKind.artist,
        'playsquare' || 'playlist' => MusicLinkKind.playlist,
        _ => null,
      };
      if (kind == null) return null;
      final valid = kind == MusicLinkKind.playlist ? _digitsId.hasMatch(id) : _alnumId.hasMatch(id);
      if (!valid) return null;
      return qq(kind, id);
    }
    final q = url.query;
    if (q['songmid'] case final v? when _alnumId.hasMatch(v)) return qq(MusicLinkKind.track, v);
    if (q['songid'] case final v? when _digitsId.hasMatch(v)) return qq(MusicLinkKind.track, 'songid:$v');
    if (q['albummid'] case final v? when _alnumId.hasMatch(v)) return qq(MusicLinkKind.album, v);
    if (q['albumid'] case final v? when _digitsId.hasMatch(v)) return qq(MusicLinkKind.album, 'albumid:$v');
    if (q['singermid'] case final v? when _alnumId.hasMatch(v)) return qq(MusicLinkKind.artist, v);
    // `taoge.html`, `/playlist/`, and the app's share pages (`personalized_playlist_v2/index.html?id=`).
    if (s.any((seg) => seg.toLowerCase().contains('taoge') || seg.toLowerCase().contains('playlist'))) {
      final disstid = q['id'] ?? q['disstid'];
      if (disstid != null && _digitsId.hasMatch(disstid)) return qq(MusicLinkKind.playlist, disstid);
    }
    return null;
  }

  static MusicLink? _parseQQShortLink(_ParsedUrl url, String original) {
    final token = url.query['__'];
    if (token == null || !_shortCode.hasMatch(token)) return null;
    final normalized = ktStartsWithIgnoreCase(original, 'http') ? original : 'https://$original';
    return MusicLink(MusicLinkService.qqMusic, MusicLinkKind.shortLink, token, null, normalized);
  }

  /// NetEase Cloud Music: paths (`/song?id=`, `/m/song?id=`, `/song/<id>`) and SPA fragments (`/#/song?id=`).
  static MusicLink? _parseNetEase(_ParsedUrl url, String original) {
    final (List<String> effSegments, Map<String, String> query) = url.fragment.startsWith('/')
        ? _parsePathAndQuery(url.fragment)
        : (url.segments, url.query);
    final segments = [...effSegments];
    if (ktEqualsIgnoreCase(segments.firstOrNull, 'm') || ktEqualsIgnoreCase(segments.firstOrNull, 'my')) {
      segments.removeAt(0);
    }
    if (segments.length >= 2 && ktEqualsIgnoreCase(segments[0], 'm') && ktEqualsIgnoreCase(segments[1], 'music')) {
      segments.removeAt(0);
      segments.removeAt(0);
    }
    final kind = switch (segments.firstOrNull?.toLowerCase()) {
      'song' => MusicLinkKind.track,
      'album' => MusicLinkKind.album,
      'artist' => MusicLinkKind.artist,
      'playlist' => MusicLinkKind.playlist,
      // A radio program is a playlist `program:<id>` (YOI-63).
      'program' => MusicLinkKind.playlist,
      _ => null,
    };
    if (kind == null) return null;
    final id = query['id'] ?? segments.elementAtOrNull(1);
    if (id == null || !_digitsId.hasMatch(id)) return null;
    final keptId = ktEqualsIgnoreCase(segments.first, 'program') ? '${MusicLink.netEaseProgramPrefix}$id' : id;
    return MusicLink(MusicLinkService.netEaseMusic, kind, keptId, null, original);
  }

  /// Amazon Music: `music.amazon.<domain>/{tracks|albums|artists|playlists}/<ASIN>`, `/albums/<ASIN>?trackAsin=`.
  static MusicLink? _parseAmazonMusic(_ParsedUrl url, String original) {
    final domainSuffix = ktRemovePrefix(url.host, 'music.amazon.');
    if (!_amazonMusicDomains.contains(domainSuffix)) return null;
    final kindSeg = url.segments.firstOrNull?.toLowerCase();
    if (kindSeg == null) return null;
    final rawId = url.segments.elementAtOrNull(1);
    if (rawId == null || !_amazonId.hasMatch(rawId)) return null;
    final t = url.query['trackAsin'];
    final trackAsin = t != null && _amazonId.hasMatch(t) ? t : null;
    MusicLink amazon(MusicLinkKind kind, String id) =>
        MusicLink(MusicLinkService.amazonMusic, kind, id, domainSuffix, original);
    return switch (kindSeg) {
      'tracks' => amazon(MusicLinkKind.track, rawId),
      'albums' => amazon(trackAsin != null ? MusicLinkKind.track : MusicLinkKind.album, trackAsin ?? rawId),
      'artists' => amazon(MusicLinkKind.artist, rawId),
      'playlists' || 'user-playlists' => amazon(MusicLinkKind.playlist, rawId),
      _ => null,
    };
  }

  /// LINE MUSIC: `music.line.me/[webapp/]{track|album|artist|playlist}/<id>`, `/launch?target=…&item=…`.
  static MusicLink? _parseLineMusic(_ParsedUrl url, String original) {
    final segments = [...url.segments];
    if (ktEqualsIgnoreCase(segments.firstOrNull, 'launch')) {
      final kind = _mediaKind(url.query['target']);
      if (kind == null) return null;
      final id = url.query['item'];
      if (id == null || !_lineId.hasMatch(id)) return null;
      return MusicLink(MusicLinkService.lineMusic, kind, id, null, original);
    }
    if (ktEqualsIgnoreCase(segments.firstOrNull, 'webapp')) segments.removeAt(0);
    final kind = _mediaKind(segments.elementAtOrNull(0));
    if (kind == null) return null;
    final id = segments.elementAtOrNull(1);
    if (id == null || !_lineId.hasMatch(id)) return null;
    return MusicLink(MusicLinkService.lineMusic, kind, id, null, original);
  }

  /// Deezer: `deezer.com/[<locale>/]{track|album|artist|playlist}/<digits>`.
  static MusicLink? _parseDeezer(_ParsedUrl url, String original) {
    final segments = [...url.segments];
    if (segments.isNotEmpty && _deezerLocale.hasMatch(segments.first)) segments.removeAt(0);
    final kind = _mediaKind(segments.elementAtOrNull(0));
    if (kind == null) return null;
    final id = segments.elementAtOrNull(1);
    if (id == null || !_digitsId.hasMatch(id)) return null;
    return MusicLink(MusicLinkService.deezer, kind, id, null, original);
  }

  /// `link.deezer.com/s/<code>`: Deezer's share link, a redirect to the item's page.
  static MusicLink? _parseDeezerShortLink(_ParsedUrl url) {
    if (!ktEqualsIgnoreCase(url.segments.firstOrNull, 's')) return null;
    final code = url.segments.elementAtOrNull(1);
    if (code == null || !_shortCode.hasMatch(code)) return null;
    return MusicLink(MusicLinkService.deezer, MusicLinkKind.shortLink, code, null, 'https://link.deezer.com/s/$code');
  }

  static MusicLinkKind? _mediaKind(String? segment) => switch (segment?.toLowerCase()) {
    'track' || 'song' => MusicLinkKind.track,
    'album' => MusicLinkKind.album,
    'playlist' => MusicLinkKind.playlist,
    'artist' => MusicLinkKind.artist,
    _ => null,
  };

  static (List<String>, Map<String, String>) _parsePathAndQuery(String pathAndQuery) {
    final path = ktSubstringBefore(pathAndQuery, '?');
    final query = ktSubstringAfter(pathAndQuery, '?', missing: '');
    final segments = path.split('/').where((s) => s.isNotEmpty).toList();
    final params = <String, String>{};
    for (final pair in query.split('&')) {
      final name = ktSubstringBefore(pair, '=');
      if (name.isEmpty) continue;
      params[name] = ktSubstringAfter(pair, '=', missing: '');
    }
    return (segments, params);
  }

  /// scheme://host[:port]/path?query#fragment, a missing scheme read as https. Only http(s).
  static _ParsedUrl? _splitUrl(String value) {
    final schemeEnd = value.indexOf('://');
    final String rest;
    if (schemeEnd >= 0) {
      final scheme = value.substring(0, schemeEnd).toLowerCase();
      if (scheme != 'https' && scheme != 'http') return null;
      rest = value.substring(schemeEnd + 3);
    } else {
      rest = value;
    }
    final fragment = ktSubstringAfter(rest, '#', missing: '');
    final withoutFragment = ktSubstringBefore(rest, '#');
    final slash = withoutFragment.indexOf('/');
    final question = withoutFragment.indexOf('?');
    final ends = [slash, question].where((i) => i >= 0);
    final authorityEnd = ends.isEmpty ? withoutFragment.length : ends.reduce((a, b) => a < b ? a : b);
    final authority = withoutFragment.substring(0, authorityEnd);
    if (authority.contains('@')) return null;
    final host = ktTrimEndChars(ktRemovePrefix(ktSubstringBefore(authority, ':').toLowerCase(), 'www.'), '.');
    if (host.isEmpty) return null;
    final (segments, params) = _parsePathAndQuery(withoutFragment.substring(authorityEnd));
    return _ParsedUrl(host, segments, params, fragment);
  }

  static final _spotifyId = RegExp(r'^[A-Za-z0-9]{22}$');
  static final _shortCode = RegExp(r'^[A-Za-z0-9_-]{4,64}$');
  static final _storefront = RegExp(r'^[a-z]{2}$');
  static final _localeSegment = RegExp(r'^[a-z]{2}-[a-z]{2}$', caseSensitive: false);
  static final _appleId = RegExp(r'^[0-9]{1,15}$');
  static final _applePlaylistId = RegExp(r'^pl\.[A-Za-z0-9-]{4,64}$');
  static final _digitsId = RegExp(r'^[0-9]{1,20}$');
  static final _alnumId = RegExp(r'^[A-Za-z0-9_-]{3,64}$');
  static final _uuidOrId = RegExp(r'^[A-Za-z0-9-]{6,64}$');
  static const _amazonMusicDomains = {
    'com', 'co.jp', 'co.uk', 'de', 'fr', 'it', 'es', 'ca', 'com.au', //
    'in', 'com.mx', 'com.br', 'nl', 'se', 'pl', 'sg', 'ae', 'sa', //
    'com.tr', 'eg', 'com.be',
  };
  static final _amazonId = RegExp(r'^[A-Za-z0-9_-]{6,64}$');
  static final _lineId = RegExp(r'^[A-Za-z0-9_-]{6,64}$');
  static final _deezerLocale = RegExp(r'^[a-z]{2}(-[a-z]{2})?$', caseSensitive: false);
  static const _trailingPunctuation = '.,;:!?)]}>"\'';

  // Supported hosts (scheme optional). Ends at whitespace (Java's \s: ASCII only), quotes, angle brackets and
  // CJK / full-width punctuation; raw Unicode slugs and `#/` SPA paths stay intact.
  static final _candidate = RegExp(
    r'(?:https?://)?(?:[a-z0-9-]+\.)*(?:spotify\.com|spotify\.link|spoti\.fi|spotify\.app\.link|'
    r'apple\.com|tidal\.com|qobuz\.com|y\.qq\.com|163\.com|163cn\.tv|'
    r'amazon\.[a-z.]{2,8}|line\.me|deezer\.com|deezer\.page\.link)'
    r'(?:[/?][^ \t\n\x0B\f\r<>"'
    "'"
    r'　-〿！-／：-＠［-｀｛-･]*)?',
    caseSensitive: false,
  );
  static final _spotifyUriCandidate = RegExp(
    r'spotify:(?:user:[^ \t\n\x0B\f\r:]+:)?(?:track|album|playlist|artist):[A-Za-z0-9]{22}',
    caseSensitive: false,
  );
}

final class _ParsedUrl {
  const _ParsedUrl(this.host, this.segments, this.query, this.fragment);

  final String host;
  final List<String> segments;
  final Map<String, String> query;
  final String fragment;
}
