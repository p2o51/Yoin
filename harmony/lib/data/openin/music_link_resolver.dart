/// Follows short links and reads what a music link names, without the user's
/// login (docs/open-in-yoin.md; Android MusicLinkResolver):
///
/// - Apple Music: the public catalog with Yoin's developer token ([AppleMusicCatalogPage]);
///   no Music User Token is sent. The link's storefront first, then `us`.
/// - Spotify: the public open.spotify.com page (HarmonyOS has no Spotify
///   account to ask), read from its `<meta>` tags with a generic browser user
///   agent and `Accept-Language: en`.
/// - TIDAL: its public page, browser user agent. Qobuz, Amazon Music and LINE
///   MUSIC: their public pages as a crawler (`Twitterbot/1.0`), which they
///   serve OpenGraph to without login.
/// - QQ Music, NetEase Cloud Music: their public JSON endpoints (with the
///   site's `Referer`), the share page as a fallback. Deezer: its public API,
///   the page's og:title as a fallback.
/// - Short links: HTTPS redirects followed by hand (≤ 5 hops) along each
///   service's hosts; a landing page is scanned for the first link it names.
///
/// No cookie, token or identifier rides along. Every read is short
/// ([timeout]); a failure is null and the card keeps its plain line.
library;

import 'dart:async';
import 'dart:convert';

import 'package:http/http.dart' as http;

import 'kotlin_text.dart';
import 'music_link.dart';
import 'music_link_metadata.dart';
import 'service_page_meta.dart';

/// Follows short links and reads what a link names; see [MusicLinkResolver].
abstract interface class MusicLinkLookup {
  /// [link] with a short link followed to the item it names; null when it leads nowhere Yoin reads.
  Future<MusicLink?> resolve(MusicLink link);

  /// What [link] names, or null when it can't be read now.
  Future<MusicLinkMetadata?> metadata(MusicLink link);
}

/// One Apple Music catalog page (`/v1/catalog/<storefront>/<type>/<id>`) read with the developer token
/// alone, or null when no token service is set up (no Apple Music account on this device).
typedef AppleMusicCatalogPage = Future<Map<String, dynamic>?> Function(List<String> segments);

final class MusicLinkResolver implements MusicLinkLookup {
  MusicLinkResolver({required http.Client client, AppleMusicCatalogPage? appleMusicCatalog, this.timeout = defaultTimeout})
    : _http = client,
      _appleMusicCatalog = appleMusicCatalog;

  final http.Client _http;
  final AppleMusicCatalogPage? _appleMusicCatalog;
  final Duration timeout;

  static const defaultTimeout = Duration(seconds: 6);

  @override
  Future<MusicLink?> resolve(MusicLink link) async {
    if (!link.needsRedirectResolution) return link;
    return _guarded(() => _followShortLink(link));
  }

  @override
  Future<MusicLinkMetadata?> metadata(MusicLink link) async {
    if (link.needsRedirectResolution) return null;
    final read = await _guarded(
      () => switch (link.service) {
        MusicLinkService.appleMusic => _appleMusic(link),
        MusicLinkService.spotify || MusicLinkService.tidal => _publicHtmlPage(link, crawler: false),
        MusicLinkService.qobuz ||
        MusicLinkService.amazonMusic ||
        MusicLinkService.lineMusic => _publicHtmlPage(link, crawler: true),
        MusicLinkService.qqMusic => _qqMusic(link),
        MusicLinkService.netEaseMusic => _neteaseMusic(link),
        MusicLinkService.deezer => _deezerOrPage(link),
      },
    );
    return read == null || read.isEmpty ? null : read;
  }

  Future<T?> _guarded<T>(Future<T?> Function() block) async {
    try {
      return await block().timeout(timeout);
    } catch (_) {
      return null;
    }
  }

  /// Each redirect by hand, HTTPS only and only to the service's own hosts, so a short link can never
  /// bounce to HTTP or a LAN host. A landing page instead of a redirect is scanned for a supported link.
  Future<MusicLink?> _followShortLink(MusicLink link) async {
    var url = Uri.tryParse(link.url);
    if (url == null || !_isAllowedShortLinkUrl(link.service, url)) return null;
    for (var hop = 0; hop < _maxRedirects; hop++) {
      final request = http.Request('GET', url!)
        ..followRedirects = false
        ..headers.addAll(_browserHeaders);
      final response = await _http.send(request);
      if (response.isRedirect || (response.statusCode >= 300 && response.statusCode < 400)) {
        unawaited(response.stream.drain<void>().catchError((_) {}));
        final location = response.headers['location'];
        if (location == null) return null;
        final next = url.resolve(location);
        if (next.scheme != 'https') return null;
        final parsed = MusicLinkParser.parse(next.toString());
        if (parsed != null && !parsed.needsRedirectResolution) return parsed;
        if (!_isAllowedShortLinkUrl(link.service, next)) return null;
        url = next;
        continue;
      }
      if (response.statusCode < 200 || response.statusCode >= 300) {
        unawaited(response.stream.drain<void>().catchError((_) {}));
        return null;
      }
      final body = await _readBounded(response, _shortLinkBodyBytes);
      for (final m in _urlInBody.allMatches(body)) {
        final parsed = MusicLinkParser.parse(m[0]!);
        if (parsed != null && !parsed.needsRedirectResolution) return parsed;
      }
      return null;
    }
    return null;
  }

  Future<MusicLinkMetadata?> _appleMusic(MusicLink link) async {
    final catalog = _appleMusicCatalog;
    if (catalog == null) return null;
    final type = switch (link.kind) {
      MusicLinkKind.track => 'songs',
      MusicLinkKind.album => 'albums',
      MusicLinkKind.artist => 'artists',
      MusicLinkKind.playlist => 'playlists',
      MusicLinkKind.shortLink => null,
    };
    if (type == null) return null;
    final storefronts = {?link.storefront, MusicLink.defaultStorefront};
    for (final storefront in storefronts) {
      Map<String, dynamic>? page;
      try {
        page = await catalog(['v1', 'catalog', storefront, type, link.id]);
      } catch (_) {
        // Another storefront may carry it (a link from a storefront this one lacks).
        continue;
      }
      if (page == null) return null;
      final data = page['data'];
      final resource = data is List && data.isNotEmpty && data.first is Map
          ? (data.first as Map).cast<String, dynamic>()
          : null;
      if (resource == null) continue;
      return MusicLinkMetadata.fromAppleMusicResource(link.kind, resource);
    }
    return null;
  }

  Future<MusicLinkMetadata?> _publicHtmlPage(MusicLink link, {required bool crawler, String? overrideUrl}) async {
    final target = Uri.parse(overrideUrl ?? link.canonicalUrl);
    final response = await _get(target, crawler ? _crawlerHeaders : _browserHeaders);
    if (response == null) return null;
    final html = await _readBounded(response, _pageBytes);
    return MusicLinkMetadata.fromServicePage(
      link.kind,
      ServicePageParser.parseServicePage(link.service, link.kind, html),
    );
  }

  Future<Map<String, dynamic>?> _fetchJsonObject(String url, String referer) async {
    final response = await _get(Uri.parse(url), {..._browserHeaders, 'Referer': referer, 'Accept': 'application/json'});
    if (response == null) return null;
    final body = await _readBounded(response, _jsonBodyBytes);
    try {
      final decoded = jsonDecode(body);
      return decoded is Map ? decoded.cast<String, dynamic>() : null;
    } on FormatException {
      return null;
    }
  }

  /// A followed GET (redirects allowed), or null on a non-2xx answer.
  Future<http.StreamedResponse?> _get(Uri url, Map<String, String> headers) async {
    final request = http.Request('GET', url)..headers.addAll(headers);
    final response = await _http.send(request);
    if (response.statusCode < 200 || response.statusCode >= 300) {
      unawaited(response.stream.drain<void>().catchError((_) {}));
      return null;
    }
    return response;
  }

  /// At most [maxBytes] of the body as UTF-8 (a page's tags sit in its head).
  static Future<String> _readBounded(http.StreamedResponse response, int maxBytes) async {
    final bytes = <int>[];
    final done = Completer<void>();
    late final StreamSubscription<List<int>> sub;
    sub = response.stream.listen(
      (chunk) {
        final room = maxBytes - bytes.length;
        bytes.addAll(chunk.length <= room ? chunk : chunk.sublist(0, room));
        if (bytes.length >= maxBytes && !done.isCompleted) {
          done.complete();
          unawaited(sub.cancel());
        }
      },
      onError: (Object e) {
        if (!done.isCompleted) done.completeError(e);
      },
      onDone: () {
        if (!done.isCompleted) done.complete();
      },
      cancelOnError: true,
    );
    await done.future;
    return utf8.decode(bytes, allowMalformed: true);
  }

  bool _isAllowedShortLinkUrl(MusicLinkService service, Uri url) {
    if (url.scheme != 'https') return false;
    final host = ktRemovePrefix(url.host.toLowerCase(), 'www.');
    return _shortLinkAllowedHosts[service]?.contains(host) ?? false;
  }

  Future<MusicLinkMetadata?> _qqMusic(MusicLink link) async {
    switch (link.kind) {
      case MusicLinkKind.track:
        final param = link.id.startsWith('songid:') ? 'songid=${link.id.substring(7)}' : 'songmid=${link.id}';
        final obj = await _fetchJsonObject(
          'https://c.y.qq.com/v8/fcg-bin/fcg_play_single_song.fcg?$param&tpl=yqq_song_detail&format=json',
          'https://y.qq.com/',
        );
        final song = _firstObject(obj?['data']);
        final title = _str(song, 'name') ?? _str(song, 'title');
        if (title == null) {
          return _publicHtmlPage(link, crawler: false, overrideUrl: 'https://i.y.qq.com/v8/playsong.html?$param');
        }
        final singers = _joinNames(song?['singer'], 'name');
        final album = _object(song?['album']);
        final albumName = _str(album, 'name') ?? _str(album, 'title');
        final pmid = _str(album, 'pmid') ?? _str(album, 'mid');
        final interval = song?['interval'];
        return MusicLinkMetadata(
          kind: link.kind,
          title: title,
          artist: singers,
          album: albumName,
          durationSec: interval is int && interval > 0 ? interval : null,
          artworkUrl: pmid == null ? null : 'https://y.gtimg.cn/music/photo_new/T002R500x500M000$pmid.jpg',
        );
      case MusicLinkKind.album:
        final param = link.id.startsWith('albumid:') ? 'albumid=${link.id.substring(8)}' : 'albummid=${link.id}';
        final obj = await _fetchJsonObject(
          'https://c.y.qq.com/v8/fcg-bin/fcg_v8_album_info_cp.fcg?$param&format=json',
          'https://y.qq.com/',
        );
        final data = _object(obj?['data']);
        final title = _str(data, 'name');
        if (title == null) {
          return _publicHtmlPage(
            link,
            crawler: false,
            overrideUrl: 'https://i.y.qq.com/n2/m/share/details/album.html?$param',
          );
        }
        final mid = _str(data, 'mid');
        return MusicLinkMetadata(
          kind: link.kind,
          title: title,
          artist: _str(data, 'singername'),
          artworkUrl: mid == null ? null : 'https://y.gtimg.cn/music/photo_new/T002R500x500M000$mid.jpg',
        );
      case MusicLinkKind.artist:
        return _publicHtmlPage(
          link,
          crawler: false,
          overrideUrl: 'https://i.y.qq.com/n2/m/share/details/singer.html?singermid=${link.id}',
        );
      case MusicLinkKind.playlist:
        final obj = await _fetchJsonObject(
          'https://c.y.qq.com/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg?disstid=${link.id}'
          '&type=1&json=1&utf8=1&onlysong=1&format=json',
          'https://y.qq.com/',
        );
        final cd = _firstObject(obj?['cdlist']);
        final title = _str(cd, 'dissname');
        if (title == null) {
          return _publicHtmlPage(
            link,
            crawler: false,
            overrideUrl: 'https://i.y.qq.com/n2/m/share/details/taoge.html?id=${link.id}',
          );
        }
        return MusicLinkMetadata(
          kind: link.kind,
          title: title,
          artist: _str(cd, 'nickname'),
          artworkUrl: _https(_str(cd, 'logo')),
        );
      case MusicLinkKind.shortLink:
        return null;
    }
  }

  Future<MusicLinkMetadata?> _deezerOrPage(MusicLink link) async =>
      await _deezer(link) ?? await _publicHtmlPage(link, crawler: true);

  /// Deezer's public API (`api.deezer.com/{track|album|artist|playlist}/<id>`): no key, no account.
  Future<MusicLinkMetadata?> _deezer(MusicLink link) async {
    final type = switch (link.kind) {
      MusicLinkKind.track => 'track',
      MusicLinkKind.album => 'album',
      MusicLinkKind.artist => 'artist',
      MusicLinkKind.playlist => 'playlist',
      MusicLinkKind.shortLink => null,
    };
    if (type == null) return null;
    final obj = await _fetchJsonObject('https://api.deezer.com/$type/${link.id}', 'https://www.deezer.com/');
    return obj == null ? null : deezerMetadata(link.kind, obj);
  }

  Future<MusicLinkMetadata?> _neteaseMusic(MusicLink link) async {
    switch (link.kind) {
      case MusicLinkKind.track:
        final obj = await _fetchJsonObject(
          'https://music.163.com/api/song/detail/?ids=[${link.id}]',
          'https://music.163.com/',
        );
        final song = _firstObject(obj?['songs']);
        final title = _str(song, 'name');
        if (title == null) return _publicHtmlPage(link, crawler: false);
        final album = _object(song?['album']);
        final duration = song?['duration'];
        final seconds = duration is int ? duration ~/ 1000 : null;
        return MusicLinkMetadata(
          kind: link.kind,
          title: title,
          artist: _joinNames(song?['artists'], 'name'),
          album: _str(album, 'name'),
          durationSec: seconds != null && seconds > 0 ? seconds : null,
          artworkUrl: _https(_str(album, 'picUrl')),
        );
      case MusicLinkKind.album:
        final obj = await _fetchJsonObject('https://music.163.com/api/v1/album/${link.id}', 'https://music.163.com/');
        final album = _object(obj?['album']);
        final title = _str(album, 'name');
        if (title == null) return null;
        return MusicLinkMetadata(
          kind: link.kind,
          title: title,
          artist: _str(_object(album?['artist']), 'name'),
          artworkUrl: _https(_str(album, 'picUrl')),
        );
      case MusicLinkKind.artist:
        final obj = await _fetchJsonObject(
          'https://music.163.com/api/artist/${link.id}?limit=1',
          'https://music.163.com/',
        );
        final artist = _object(obj?['artist']);
        final name = _str(artist, 'name');
        if (name == null) return null;
        return MusicLinkMetadata(kind: link.kind, title: name, artworkUrl: _https(_str(artist, 'picUrl')));
      case MusicLinkKind.playlist:
        final obj = await _fetchJsonObject(
          'https://music.163.com/api/v6/playlist/detail?id=${link.id}&n=1',
          'https://music.163.com/',
        );
        final playlist = _object(obj?['playlist']);
        final name = _str(playlist, 'name');
        if (name == null) return _publicHtmlPage(link, crawler: false);
        return MusicLinkMetadata(
          kind: link.kind,
          title: name,
          artist: _str(_object(playlist?['creator']), 'nickname'),
          artworkUrl: _https(_str(playlist, 'coverImgUrl')),
        );
      case MusicLinkKind.shortLink:
        return null;
    }
  }

  /// A Deezer API object as the card's lines: a track's title, artist, album,
  /// ISRC, length and cover; an album's or playlist's title and artist (or
  /// curator); an artist's name and photo. An `error` object (an unknown id,
  /// Deezer's quota) reads as nothing.
  static MusicLinkMetadata? deezerMetadata(MusicLinkKind kind, Map<String, dynamic> obj) {
    if (obj.containsKey('error') && obj['error'] != null) return null;
    final artist = _str(_object(obj['artist']), 'name');
    final album = _object(obj['album']);
    switch (kind) {
      case MusicLinkKind.track:
        final title = _str(obj, 'title');
        if (title == null) return null;
        final duration = obj['duration'];
        return MusicLinkMetadata(
          kind: kind,
          title: title,
          artist: artist,
          album: _str(album, 'title'),
          isrc: _str(obj, 'isrc')?.toUpperCase(),
          durationSec: duration is int && duration > 0 ? duration : null,
          artworkUrl: _str(album, 'cover_big') ?? _str(album, 'cover_medium'),
        );
      case MusicLinkKind.album:
        final title = _str(obj, 'title');
        if (title == null) return null;
        return MusicLinkMetadata(
          kind: kind,
          title: title,
          artist: artist,
          artworkUrl: _str(obj, 'cover_big') ?? _str(obj, 'cover_medium'),
        );
      case MusicLinkKind.artist:
        final name = _str(obj, 'name');
        if (name == null) return null;
        return MusicLinkMetadata(
          kind: kind,
          title: name,
          artworkUrl: _str(obj, 'picture_big') ?? _str(obj, 'picture_medium'),
        );
      case MusicLinkKind.playlist:
        final title = _str(obj, 'title');
        if (title == null) return null;
        return MusicLinkMetadata(
          kind: kind,
          title: title,
          artist: _str(_object(obj['creator']), 'name'),
          artworkUrl: _str(obj, 'picture_big') ?? _str(obj, 'picture_medium'),
        );
      case MusicLinkKind.shortLink:
        return null;
    }
  }

  static Map<String, dynamic>? _object(Object? v) => v is Map ? v.cast<String, dynamic>() : null;

  static Map<String, dynamic>? _firstObject(Object? v) => v is List && v.isNotEmpty ? _object(v.first) : null;

  /// A JSON primitive's text, not blank (Kotlin contentOrNull: numbers and booleans read as their text).
  static String? _str(Map<String, dynamic>? obj, String key) {
    final v = obj?[key];
    final text = switch (v) {
      final String s => s,
      final num n => n.toString(),
      final bool b => b.toString(),
      _ => null,
    };
    return ktIsNotBlank(text) ? text : null;
  }

  static String? _joinNames(Object? list, String key) {
    if (list is! List) return null;
    final joined = [
      for (final e in list) ?_str(_object(e), key),
    ].join(', ');
    return ktIsNotBlank(joined) ? joined : null;
  }

  static String? _https(String? url) => url != null && url.startsWith('http://') ? 'https://${url.substring(7)}' : url;

  // The head of a page holds its tags; JSON answers are small. 512 KB / 64 KB, as Android.
  static const _pageBytes = 512 * 1024;
  static const _jsonBodyBytes = 512 * 1024;
  static const _shortLinkBodyBytes = 64 * 1024;
  static const _maxRedirects = 5;

  static const _shortLinkAllowedHosts = {
    MusicLinkService.spotify: {'spotify.link', 'spoti.fi', 'spotify.app.link', 'open.spotify.com', 'play.spotify.com'},
    MusicLinkService.tidal: {'link.tidal.com', 'tidal.com', 'listen.tidal.com', 'embed.tidal.com'},
    MusicLinkService.qqMusic: {'c6.y.qq.com', 'y.qq.com', 'i.y.qq.com'},
    MusicLinkService.netEaseMusic: {'163cn.tv', 'music.163.com', 'y.music.163.com', 'st.music.163.com'},
    MusicLinkService.deezer: {'link.deezer.com', 'deezer.page.link', 'deezer.com', 'www.deezer.com'},
  };

  // Generic, the same for everyone: nothing that tells one user from another.
  static const browserUserAgent =
      'Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36';

  /// Qobuz, Amazon Music and LINE MUSIC serve their OpenGraph tags to a crawler without login.
  static const crawlerUserAgent = 'Twitterbot/1.0';

  static const _browserHeaders = {
    'User-Agent': browserUserAgent,
    'Accept': 'text/html,application/xhtml+xml',
    'Accept-Language': 'en',
  };
  static const _crawlerHeaders = {
    'User-Agent': crawlerUserAgent,
    'Accept': 'text/html,application/xhtml+xml',
    'Accept-Language': 'en,ja;q=0.8',
  };

  static final _urlInBody = RegExp('https://[^ \\t\\n\\x0B\\f\\r<>"\']+');
}
