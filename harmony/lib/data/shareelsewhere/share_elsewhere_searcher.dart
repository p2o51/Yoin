/// Searches one service for the Share elsewhere subject (docs/share-elsewhere.md,
/// "Which services resolve how"; Android ShareElsewhereSearcher.kt). Nothing
/// here signs in or sends the listener's identity.
library;

import 'dart:async';
import 'dart:convert';

import 'package:flutter/foundation.dart' show visibleForTesting;
import 'package:http/http.dart' as http;

import '../openin/music_link.dart';
import '../openin/music_link_metadata.dart';
import '../openin/music_link_resolver.dart';
import '../transfer/track_matcher.dart';
import 'share_elsewhere_models.dart';
import 'share_http.dart';

/// Searches one service for the subject; see [NetworkShareElsewhereSearcher].
abstract interface class ShareElsewhereSearcher {
  /// Whether Yoin can search [service] for a [kind] right now (a public catalogue it can reach).
  bool canSearch(MusicLinkService service, ShareKind kind);

  /// [service]'s results for [query], unranked. Throws [ShareHttpException] (or [ShareRateLimitedException]).
  Future<List<ShareCandidate>> search(MusicLinkService service, ShareSubject subject, String query);

  /// A link song.link paired with the subject, read as a candidate (its own cover and title); null if unreadable.
  Future<ShareCandidate?> describe(MusicLinkService service, ShareKind kind, String url);
}

/// A service asked us to slow down (HTTP 429, Deezer's quota).
final class ShareRateLimitedException extends ShareHttpException {
  const ShareRateLimitedException() : super('rate limited');
}

/// One Apple Music catalog request (`/v1/catalog/…` with its query) read with
/// Yoin's developer token alone; null when no token service is set up.
typedef ShareAppleCatalog = Future<Map<String, dynamic>?> Function(List<String> segments, Map<String, String> query);

/// [ShareElsewhereSearcher] over each service's public search:
///
/// - Apple Music: the catalog search API with Yoin's developer token only (no
///   Music User Token), in [storefront]; a song with an ISRC is also looked up
///   by ISRC. HarmonyOS reaches the token service through an Apple Music
///   account on this device ([appleCatalog] null: none, and Apple Music's link
///   comes from song.link or the "Search on" row).
/// - Spotify: HarmonyOS has no Spotify account, so never searched: its link
///   comes from song.link or the "Search on Spotify" row.
/// - QQ Music: its web search, then its `musicu.fcg` gateway ([_qqMusic]);
///   NetEase Cloud Music: `music.163.com/api/cloudsearch/pc`; Deezer: `api.deezer.com/search`
///   (+ `/album`, `/artist`), whose songs carry their ISRC.
/// - TIDAL, Amazon Music, Qobuz, LINE MUSIC: no public search; their links
///   come from song.link where it lists them ([describe] reads the page
///   through Open in Yoin's [MusicLinkLookup]), otherwise a "Search on …" row.
final class NetworkShareElsewhereSearcher implements ShareElsewhereSearcher {
  NetworkShareElsewhereSearcher({
    required http.Client client,
    required this.lookup,
    required this.storefront,
    this.appleCatalog,
    this.deezerBase = 'https://api.deezer.com/',
    this.timeout = const Duration(seconds: 8),
  }) : _http = client;

  final http.Client _http;
  final MusicLinkLookup lookup;
  final String storefront;
  final ShareAppleCatalog? appleCatalog;
  final String deezerBase;
  final Duration timeout;

  static const _results = 8;
  static const _bodyBytes = 1024 * 1024;
  static const _artPx = 300;
  static const _deezerReferer = 'https://www.deezer.com/';
  static const _qqReferer = 'https://y.qq.com/';

  /// QQ Music's routes in the order tried: the web search's hosts, then the gateway's.
  static const _qqRoutes = [
    (host: 'c.y.qq.com', gateway: false),
    (host: 'shc.y.qq.com', gateway: false),
    (host: 'u.y.qq.com', gateway: true),
    (host: 'u6.y.qq.com', gateway: true),
  ];

  /// The route that last answered, per kind: the next search starts there. For the run, across panels.
  static final Map<ShareKind, int> _qqPreferred = {};

  /// For tests: no route has answered yet.
  @visibleForTesting
  static void forgetQqRoutes() => _qqPreferred.clear();

  @override
  bool canSearch(MusicLinkService service, ShareKind kind) => switch (service) {
    MusicLinkService.appleMusic => appleCatalog != null,
    MusicLinkService.qqMusic || MusicLinkService.netEaseMusic || MusicLinkService.deezer => true,
    _ => false,
  };

  @override
  Future<List<ShareCandidate>> search(MusicLinkService service, ShareSubject subject, String query) =>
      switch (service) {
        MusicLinkService.appleMusic => _appleMusic(subject, query),
        MusicLinkService.qqMusic => _qqMusic(subject.kind, query),
        MusicLinkService.netEaseMusic => _netEase(subject.kind, query),
        MusicLinkService.deezer => _deezer(subject, query),
        _ => Future.value(const []),
      };

  @override
  Future<ShareCandidate?> describe(MusicLinkService service, ShareKind kind, String url) async {
    final link = MusicLinkParser.parse(url);
    if (link == null) return null;
    MusicLinkMetadata? metadata;
    try {
      metadata = await lookup.metadata(link);
    } catch (_) {
      metadata = null;
    }
    final title = metadata?.title;
    if (title == null) return null;
    return ShareCandidate(
      service: service,
      kind: kind,
      title: title,
      artist: metadata!.artist,
      url: link.service == service ? link.canonicalUrl : url,
      album: metadata.album,
      durationSec: metadata.durationSec,
      isrc: metadata.isrc,
      artworkUrl: metadata.artworkUrl,
      viaAggregate: true,
    );
  }

  Future<List<ShareCandidate>> _appleMusic(ShareSubject subject, String query) async {
    final catalog = appleCatalog;
    if (catalog == null) return const [];
    final sf = storefront;
    Future<Map<String, dynamic>> read(List<String> segments, Map<String, String> q) async {
      final page = await catalog(segments, q);
      if (page == null) throw const ShareHttpException('Apple Music has no token service');
      return page;
    }

    switch (subject.kind) {
      case ShareKind.track:
        final isrc = query == subject.defaultQuery ? subject.isrc : null;
        final byIsrc = isrc == null
            ? Future.value(const <ShareCandidate>[])
            : read(['v1', 'catalog', sf, 'songs'], {'filter[isrc]': isrc})
                  .then((page) => parseAppleSongs(page['data'], sf))
                  .catchError((Object _) => const <ShareCandidate>[]);
        final found = await read(['v1', 'catalog', sf, 'search'], {'term': query, 'types': 'songs', 'limit': '$_results'});
        final songs = (found['results'] as Map?)?['songs'] as Map?;
        return [...await byIsrc, ...parseAppleSongs(songs?['data'], sf)];
      case ShareKind.album || ShareKind.artist:
        final type = subject.kind == ShareKind.album ? 'albums' : 'artists';
        final page = await read(['v1', 'catalog', sf, 'search'], {'term': query, 'types': type, 'limit': '10'});
        return parseAppleCatalog(page, type, subject.kind);
    }
  }

  /// QQ Music over its web hosts, then its gateway: `c.y.qq.com` answered every search with HTTP 500 on 2026-12-07
  /// (YOI-64) and the others each fail now and then, so every route is tried in turn, starting with the one that last
  /// answered for this kind. A route that answers (even with nothing found) ends the search; only when every route
  /// fails does the search fail, as a [ShareRateLimitedException] if any route asked us to wait.
  Future<List<ShareCandidate>> _qqMusic(ShareKind kind, String query) async {
    final start = _qqPreferred[kind] ?? 0;
    ShareHttpException? failure;
    for (var offset = 0; offset < _qqRoutes.length; offset++) {
      final index = (start + offset) % _qqRoutes.length;
      final route = _qqRoutes[index];
      try {
        final found = route.gateway ? await _qqGateway(route.host, kind, query) : await _qqWeb(route.host, kind, query);
        _qqPreferred[kind] = index;
        return found;
      } on ShareHttpException catch (e) {
        if (failure is! ShareRateLimitedException) failure = e;
      }
    }
    throw failure ?? const ShareHttpException('QQ Music has no route');
  }

  Future<List<ShareCandidate>> _qqWeb(String host, ShareKind kind, String query) async {
    final type = switch (kind) {
      ShareKind.track => '0',
      ShareKind.album => '8',
      ShareKind.artist => '9',
    };
    final url = Uri.https(host, '/soso/fcgi-bin/client_search_cp', {
      'w': query,
      'p': '1',
      'n': '$_results',
      'format': 'json',
      't': type,
      'new_json': '1',
      'cr': '1',
    });
    final root = await _fetchJson(url, _qqReferer);
    if (!_qqCodeIsZero(root) || _map(_map(root['data'])?[_qqListKey(kind)]) == null) {
      throw const ShareHttpException('QQ Music web search answered no list');
    }
    return parseQq(root, kind);
  }

  Future<List<ShareCandidate>> _qqGateway(String host, ShareKind kind, String query) async {
    final body = jsonEncode({
      'comm': {'ct': '19', 'cv': '1859', 'uin': '0'},
      'req_1': {
        'module': 'music.search.SearchCgiService',
        'method': 'DoSearchForQQMusicDesktop',
        'param': {
          'query': query,
          // The gateway's own numbers: 0 songs, 1 singers, 2 albums.
          'search_type': switch (kind) {
            ShareKind.track => 0,
            ShareKind.artist => 1,
            ShareKind.album => 2,
          },
          'num_per_page': _results,
          'page_num': 1,
        },
      },
    });
    final root = await _fetchJson(Uri.https(host, '/cgi-bin/musicu.fcg'), _qqReferer, postBody: body);
    return parseQqGateway(root, kind) ?? (throw const ShareHttpException('QQ Music gateway answered no list'));
  }

  static bool _qqCodeIsZero(Map<String, Object?> root) => root['code'] == null || _int(root, 'code') == 0;

  static String _qqListKey(ShareKind kind) => switch (kind) {
    ShareKind.track => 'song',
    ShareKind.album => 'album',
    ShareKind.artist => 'singer',
  };

  Future<List<ShareCandidate>> _netEase(ShareKind kind, String query) async {
    final type = switch (kind) {
      ShareKind.track => '1',
      ShareKind.album => '10',
      ShareKind.artist => '100',
    };
    final url = Uri.https('music.163.com', '/api/cloudsearch/pc', {'s': query, 'type': type, 'limit': '$_results'});
    return parseNetEase(await _fetchJson(url, 'https://music.163.com/'), kind);
  }

  /// Deezer's public search (no key; about 50 requests per 5 s). A song
  /// searched for its own title and artist asks with Deezer's fields first
  /// (`artist:"…" track:"…"`, the original by the artist rather than every
  /// cover), then in plain words if that finds nothing.
  Future<List<ShareCandidate>> _deezer(ShareSubject subject, String query) async {
    Uri url(String path, String q) =>
        Uri.parse(deezerBase + path).replace(queryParameters: {'q': q, 'limit': '$_results'});
    switch (subject.kind) {
      case ShareKind.track:
        final structured = query == subject.defaultQuery ? deezerFieldQuery(subject) : null;
        final first = structured == null
            ? const <ShareCandidate>[]
            : parseDeezer(await _fetchJson(url('search', structured), _deezerReferer), ShareKind.track);
        if (first.isNotEmpty) return first;
        return parseDeezer(await _fetchJson(url('search', query), _deezerReferer), ShareKind.track);
      case ShareKind.album:
        return parseDeezer(await _fetchJson(url('search/album', query), _deezerReferer), ShareKind.album);
      case ShareKind.artist:
        return parseDeezer(await _fetchJson(url('search/artist', query), _deezerReferer), ShareKind.artist);
    }
  }

  Future<Map<String, dynamic>> _fetchJson(Uri url, String referer, {String? postBody}) async {
    final response = await boundedGet(
      _http,
      url,
      {'User-Agent': shareBrowserUserAgent, 'Referer': referer, 'Accept': 'application/json'},
      maxBytes: _bodyBytes,
      timeout: timeout,
      postBody: postBody,
    );
    if (response.status == 429) throw const ShareRateLimitedException();
    if (response.status < 200 || response.status >= 300) {
      throw ShareHttpException('search answered ${response.status}');
    }
    try {
      final value = jsonDecode(response.body);
      if (value is Map) return value.cast<String, dynamic>();
    } on FormatException {
      // Below.
    }
    throw const ShareHttpException('search answered no JSON');
  }

  /// `artist:"<lead artist>" track:"<bare title>"`, Deezer's field search; null without an artist.
  static String? deezerFieldQuery(ShareSubject subject) {
    final artist = subject.artist == null ? null : TrackMatcher.splitArtists(subject.artist!).firstOrNull;
    if (artist == null) return null;
    final stripped = TrackMatcher.stripDecorations(subject.title);
    final title = stripped.trim().isEmpty ? subject.title : stripped;
    String clean(String value) => value.replaceAll('"', ' ').trim();
    return 'artist:"${clean(artist)}" track:"${clean(title)}"';
  }

  /// Deezer's `search`, `search/album` or `search/artist` answer: `data[]`
  /// with each item's own `link` (the clean page a friend opens). A song
  /// carries its ISRC and length. An `error` object: code 4 is Deezer's quota
  /// ([ShareRateLimitedException]), anything else a failed search.
  static List<ShareCandidate> parseDeezer(Map<String, dynamic> root, ShareKind kind) {
    final error = root['error'];
    if (error is Map) {
      if (_int(error, 'code') == 4) throw const ShareRateLimitedException();
      throw ShareHttpException('Deezer: ${_str(error, 'message') ?? 'error'}');
    }
    final out = <ShareCandidate>[];
    for (final item in _array(root, 'data')) {
      final link = _str(item, 'link');
      if (link == null) continue;
      switch (kind) {
        case ShareKind.track:
          final title = _str(item, 'title');
          if (title == null) continue;
          final album = _map(item['album']);
          final duration = _int(item, 'duration');
          out.add(
            ShareCandidate(
              service: MusicLinkService.deezer,
              kind: kind,
              title: title,
              artist: _str(_map(item['artist']), 'name'),
              url: link,
              album: _str(album, 'title'),
              durationSec: duration != null && duration > 0 ? duration : null,
              isrc: _str(item, 'isrc')?.toUpperCase(),
              artworkUrl: _str(album, 'cover_medium'),
              explicit: item['explicit_lyrics'] == true || item['explicit_lyrics'] == 'true',
            ),
          );
        case ShareKind.album:
          final title = _str(item, 'title');
          if (title == null) continue;
          out.add(
            ShareCandidate(
              service: MusicLinkService.deezer,
              kind: kind,
              title: title,
              artist: _str(_map(item['artist']), 'name'),
              url: link,
              artworkUrl: _str(item, 'cover_medium'),
              trackCount: _int(item, 'nb_tracks'),
            ),
          );
        case ShareKind.artist:
          final name = _str(item, 'name');
          if (name == null) continue;
          out.add(
            ShareCandidate(
              service: MusicLinkService.deezer,
              kind: kind,
              title: name,
              artist: null,
              url: link,
              artworkUrl: _str(item, 'picture_medium'),
            ),
          );
      }
    }
    return out;
  }

  static String _appleArtwork(String template) =>
      template.replaceAll('{w}', '$_artPx').replaceAll('{h}', '$_artPx').replaceAll('{f}', 'jpg');

  /// Apple Music catalog songs (`data[]` of `songs`): their storefront page, ISRC and length.
  static List<ShareCandidate> parseAppleSongs(Object? data, String storefront) {
    final out = <ShareCandidate>[];
    if (data is! List) return out;
    for (final raw in data) {
      final item = _map(raw);
      final id = _str(item, 'id');
      final attributes = _map(item?['attributes']);
      final title = _str(attributes, 'name');
      if (id == null || title == null) continue;
      final ms = _int(attributes, 'durationInMillis');
      out.add(
        ShareCandidate(
          service: MusicLinkService.appleMusic,
          kind: ShareKind.track,
          title: title,
          artist: _str(attributes, 'artistName'),
          url: 'https://music.apple.com/$storefront/song/$id',
          album: _str(attributes, 'albumName'),
          durationSec: ms == null ? null : ms ~/ 1000,
          isrc: _str(attributes, 'isrc'),
          artworkUrl: switch (_str(_map(attributes?['artwork']), 'url')) {
            final t? => _appleArtwork(t),
            null => null,
          },
          explicit: _str(attributes, 'contentRating') == 'explicit',
        ),
      );
    }
    return out;
  }

  /// Apple Music `search` results of [type] ("albums" / "artists").
  static List<ShareCandidate> parseAppleCatalog(Map<String, dynamic> page, String type, ShareKind kind) {
    final data = _map(_map(page['results'])?[type])?['data'];
    final out = <ShareCandidate>[];
    if (data is! List) return out;
    for (final raw in data) {
      final attributes = _map(_map(raw)?['attributes']);
      final name = _str(attributes, 'name');
      final url = _str(attributes, 'url');
      if (name == null || url == null) continue;
      final date = _str(attributes, 'releaseDate');
      out.add(
        ShareCandidate(
          service: MusicLinkService.appleMusic,
          kind: kind,
          title: name,
          artist: _str(attributes, 'artistName'),
          url: url,
          artworkUrl: switch (_str(_map(attributes?['artwork']), 'url')) {
            final t? => _appleArtwork(t),
            null => null,
          },
          year: date == null || date.length < 4 ? null : int.tryParse(date.substring(0, 4)),
          trackCount: _int(attributes, 'trackCount'),
        ),
      );
    }
    return out;
  }

  /// QQ Music `client_search_cp` (new_json=1): `data.song.list`, `data.album.list` or `data.singer.list`; albums and
  /// singers in the old keys (`albumMID`, `singerMID`, … even with new_json=1) or the new ones.
  static List<ShareCandidate> parseQq(Map<String, dynamic> root, ShareKind kind) {
    final data = _map(root['data']);
    return data == null ? const [] : _parseQqLists(data, kind);
  }

  /// The `musicu.fcg` gateway's `DoSearchForQQMusicDesktop` answer: `req_1.data.body` holds the same lists as
  /// [parseQq]. Null when the gateway refused (any `code` other than 0; it answers 2001 now and then) or sent no list.
  static List<ShareCandidate>? parseQqGateway(Map<String, dynamic> root, ShareKind kind) {
    final reply = _map(root['req_1']);
    if (reply == null || !_qqCodeIsZero(root) || _int(reply, 'code') != 0) return null;
    final body = _map(_map(reply['data'])?['body']);
    if (body == null || _map(body[_qqListKey(kind)]) == null) return null;
    return _parseQqLists(body, kind);
  }

  static List<ShareCandidate> _parseQqLists(Map<String, Object?> data, ShareKind kind) {
    List<Map<String, Object?>> list(String key) => _array(_map(data[key]), 'list');
    final out = <ShareCandidate>[];
    switch (kind) {
      case ShareKind.track:
        for (final song in list('song')) {
          final mid = _str(song, 'mid') ?? _str(song, 'songmid');
          final title = _str(song, 'title') ?? _str(song, 'name') ?? _str(song, 'songname');
          if (mid == null || title == null) continue;
          final album = _map(song['album']);
          final albumMid = _str(album, 'mid') ?? _str(song, 'albummid');
          final interval = _int(song, 'interval');
          out.add(
            ShareCandidate(
              service: MusicLinkService.qqMusic,
              kind: kind,
              title: title,
              artist: _names(song['singer']),
              url: 'https://y.qq.com/n/ryqq/songDetail/$mid',
              album: _str(album, 'title') ?? _str(album, 'name') ?? _str(song, 'albumname'),
              durationSec: interval != null && interval > 0 ? interval : null,
              artworkUrl: albumMid == null ? null : 'https://y.gtimg.cn/music/photo_new/T002R300x300M000$albumMid.jpg',
            ),
          );
        }
      case ShareKind.album:
        for (final album in list('album')) {
          final mid = _str(album, 'albumMID') ?? _str(album, 'mid');
          final title = _str(album, 'albumName') ?? _str(album, 'title') ?? _str(album, 'name');
          if (mid == null || title == null) continue;
          final date = _str(album, 'publicTime') ?? _str(album, 'time_public');
          out.add(
            ShareCandidate(
              service: MusicLinkService.qqMusic,
              kind: kind,
              title: title,
              artist: _str(album, 'singerName') ?? _names(album['singer_list'] ?? album['singer']),
              url: 'https://y.qq.com/n/ryqq/albumDetail/$mid',
              artworkUrl: 'https://y.gtimg.cn/music/photo_new/T002R300x300M000$mid.jpg',
              year: date == null || date.length < 4 ? null : int.tryParse(date.substring(0, 4)),
              trackCount: _int(album, 'song_count'),
            ),
          );
        }
      case ShareKind.artist:
        for (final singer in list('singer')) {
          final mid = _str(singer, 'singerMID') ?? _str(singer, 'mid');
          final name = _str(singer, 'singerName') ?? _str(singer, 'name') ?? _str(singer, 'title');
          if (mid == null || name == null) continue;
          out.add(
            ShareCandidate(
              service: MusicLinkService.qqMusic,
              kind: kind,
              title: name,
              artist: null,
              url: 'https://y.qq.com/n/ryqq/singer/$mid',
              artworkUrl: 'https://y.gtimg.cn/music/photo_new/T001R300x300M000$mid.jpg',
            ),
          );
        }
    }
    return out;
  }

  /// NetEase `cloudsearch/pc`: `result.songs` (`ar`, `al`, `dt` ms), `result.albums` or `result.artists`.
  static List<ShareCandidate> parseNetEase(Map<String, dynamic> root, ShareKind kind) {
    final result = _map(root['result']);
    if (result == null) return const [];
    String? art(String? url) {
      if (url == null) return null;
      final https = url.startsWith('http://') ? 'https://${url.substring(7)}' : url;
      return '$https?param=300y300';
    }

    final out = <ShareCandidate>[];
    switch (kind) {
      case ShareKind.track:
        for (final song in _array(result, 'songs')) {
          final id = _int(song, 'id');
          final title = _str(song, 'name');
          if (id == null || title == null) continue;
          final album = _map(song['al']);
          final ms = _int(song, 'dt');
          final seconds = ms == null ? null : ms ~/ 1000;
          out.add(
            ShareCandidate(
              service: MusicLinkService.netEaseMusic,
              kind: kind,
              title: title,
              artist: _names(song['ar']),
              url: 'https://music.163.com/song?id=$id',
              album: _str(album, 'name'),
              durationSec: seconds != null && seconds > 0 ? seconds : null,
              artworkUrl: art(_str(album, 'picUrl')),
            ),
          );
        }
      case ShareKind.album:
        for (final album in _array(result, 'albums')) {
          final id = _int(album, 'id');
          final title = _str(album, 'name');
          if (id == null || title == null) continue;
          out.add(
            ShareCandidate(
              service: MusicLinkService.netEaseMusic,
              kind: kind,
              title: title,
              artist: _str(_map(album['artist']), 'name'),
              url: 'https://music.163.com/album?id=$id',
              artworkUrl: art(_str(album, 'picUrl')),
              trackCount: _int(album, 'size'),
            ),
          );
        }
      case ShareKind.artist:
        for (final artist in _array(result, 'artists')) {
          final id = _int(artist, 'id');
          final name = _str(artist, 'name');
          if (id == null || name == null) continue;
          out.add(
            ShareCandidate(
              service: MusicLinkService.netEaseMusic,
              kind: kind,
              title: name,
              artist: null,
              url: 'https://music.163.com/artist?id=$id',
              artworkUrl: art(_str(artist, 'picUrl')),
            ),
          );
        }
    }
    return out;
  }

  static Map<String, Object?>? _map(Object? value) => value is Map ? value.cast<String, Object?>() : null;

  static List<Map<String, Object?>> _array(Map<String, Object?>? m, String key) {
    final v = m?[key];
    if (v is! List) return const [];
    return [
      for (final e in v)
        if (e is Map) e.cast<String, Object?>(),
    ];
  }

  static String? _names(Object? list) {
    if (list is! List) return null;
    final names = [
      for (final e in list)
        ?_str(_map(e), 'name'),
    ].join(', ');
    return names.trim().isEmpty ? null : names;
  }

  /// A string field (a JSON primitive's content; numbers read as their text), null when blank.
  static String? _str(Map<Object?, Object?>? m, String key) {
    final v = m?[key];
    final s = switch (v) {
      String() => v,
      num() || bool() => '$v',
      _ => null,
    };
    return s == null || s.trim().isEmpty ? null : s;
  }

  static int? _int(Map<Object?, Object?>? m, String key) {
    final v = m?[key];
    if (v is int) return v;
    if (v is double && v == v.truncateToDouble()) return v.toInt();
    if (v is String) return int.tryParse(v);
    return null;
  }
}
