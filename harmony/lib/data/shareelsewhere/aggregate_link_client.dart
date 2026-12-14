/// song.link (Odesli) for Share elsewhere (docs/share-elsewhere.md, "song.link";
/// Android AggregateLinkClient.kt): its one page for every app, and each
/// platform's own link it pairs with the subject.
library;

import 'dart:async';
import 'dart:convert';

import 'package:http/http.dart' as http;

import '../openin/music_link.dart';
import 'share_elsewhere_models.dart';
import 'share_http.dart';

/// song.link's answer for one link: its page for every app ([pageUrl]), each
/// platform's own link by Odesli's platform key ("spotify", "appleMusic",
/// "tidal", "amazonMusic"…), and the ISRC when Odesli names it.
final class AggregateLinks {
  const AggregateLinks(this.pageUrl, this.platforms, {this.isrc});

  final String pageUrl;
  final Map<String, String> platforms;
  final String? isrc;

  String? urlFor(MusicLinkService service) {
    final key = platformKey(service);
    return key == null ? null : platforms[key];
  }

  /// Odesli's key for [service]; null for the services it doesn't cover (Qobuz, QQ Music, NetEase, LINE).
  static String? platformKey(MusicLinkService service) => switch (service) {
    MusicLinkService.spotify => 'spotify',
    MusicLinkService.appleMusic => 'appleMusic',
    MusicLinkService.tidal => 'tidal',
    MusicLinkService.amazonMusic => 'amazonMusic',
    MusicLinkService.deezer => 'deezer',
    MusicLinkService.qobuz || MusicLinkService.qqMusic || MusicLinkService.netEaseMusic || MusicLinkService.lineMusic =>
      null,
  };
}

/// A 429: song.link asks us to slow down; the card retries on the next open.
final class AggregateRateLimitedException extends ShareHttpException {
  const AggregateRateLimitedException() : super('song.link rate limited');
}

/// Reads song.link's page for an Apple Music / Spotify / TIDAL… link.
abstract interface class AggregateLinkClient {
  /// song.link's links for [sourceUrl], or null when it knows nothing of it. Throws [ShareHttpException] on failure.
  Future<AggregateLinks?> links(String sourceUrl, ShareKind kind, String region);

  /// song.link's page for [sourceUrl] without asking it anything:
  /// `song.link/s/<Spotify id>`, `song.link/i/<Apple Music id>` (album.link
  /// for albums). Odesli builds the page on its first visit, so this is a
  /// working link even when the read fails. Null for other services and for artists.
  static String? pageUrlFor(String sourceUrl, ShareKind kind) {
    if (kind == ShareKind.artist) return null;
    final link = MusicLinkParser.parse(sourceUrl);
    if (link == null) return null;
    final expected = kind == ShareKind.track ? MusicLinkKind.track : MusicLinkKind.album;
    if (link.kind != expected) return null;
    final host = kind == ShareKind.track ? 'song.link' : 'album.link';
    return switch (link.service) {
      MusicLinkService.spotify => 'https://$host/s/${link.id}',
      MusicLinkService.appleMusic => 'https://$host/i/${link.id}',
      _ => null,
    };
  }
}

/// [AggregateLinkClient] over HTTP:
///
/// 1. The public API, `api.song.link/v1-alpha.1/links?url=…&userCountry=…`.
///    Since late 2026 it answers 401 (`PUBLIC_API_ACCESS_DEPRECATED`) without
///    a key, so a 401/403 retires it for the rest of the process.
/// 2. song.link's own page for the link (`song.link/<url>`, the page a friend
///    opens), whose server-rendered data lists the same per-platform links.
///    Read in a bounded window; no cookie, no account, a generic user agent.
final class OdesliHttpClient implements AggregateLinkClient {
  OdesliHttpClient(
    this._http, {
    this.apiBase = 'https://api.song.link/v1-alpha.1/links',
    this.pageBase = 'https://song.link/',
    this.timeout = const Duration(seconds: 10),
  });

  final http.Client _http;
  final String apiBase;
  final String pageBase;
  final Duration timeout;

  bool _apiRetired = false;

  static const _apiBytes = 1024 * 1024;
  static const _pageBytes = 1536 * 1024;

  @override
  Future<AggregateLinks?> links(String sourceUrl, ShareKind kind, String region) async {
    if (!_apiRetired) {
      final api = Uri.parse(apiBase).replace(
        queryParameters: {'url': sourceUrl, 'userCountry': region.toUpperCase(), 'songIfSingle': 'true'},
      );
      final response = await boundedGet(_http, api, {'Accept': 'application/json'}, maxBytes: _apiBytes, timeout: timeout);
      switch (response.status) {
        case 200:
          final fromApi = parseApi(response.body);
          if (fromApi != null) return fromApi;
        case 401 || 403:
          _apiRetired = true;
        case 404 || 400:
          return null;
        case 429:
          throw const AggregateRateLimitedException();
        default:
          throw ShareHttpException('song.link answered ${response.status}');
      }
    }
    final response = await boundedGet(
      _http,
      Uri.parse(pageBase + sourceUrl),
      {'User-Agent': shareBrowserUserAgent, 'Accept': 'text/html', 'Accept-Language': 'en'},
      maxBytes: _pageBytes,
      timeout: timeout,
    );
    if (response.status == 429) throw const AggregateRateLimitedException();
    if (response.status == 404) return null;
    if (response.status < 200 || response.status >= 300) {
      throw ShareHttpException('song.link page answered ${response.status}');
    }
    return parsePage(response.body);
  }

  /// The API's JSON: `pageUrl` and `linksByPlatform.<key>.url`.
  static AggregateLinks? parseApi(String body) {
    final root = _decode(body);
    final pageUrl = _str(root, 'pageUrl');
    if (root == null || pageUrl == null) return null;
    final byPlatform = root['linksByPlatform'];
    final platforms = <String, String>{};
    if (byPlatform is Map) {
      byPlatform.forEach((key, value) {
        final url = value is Map ? _str(value.cast<String, Object?>(), 'url') : null;
        if (key is String && url != null) platforms[key] = url;
      });
    }
    return AggregateLinks(pageUrl, platforms);
  }

  static final _nextData = RegExp(r'<script id="__NEXT_DATA__" type="application/json">(.*?)</script>', dotAll: true);

  /// The page's server data: `props.pageProps.pageData` with `pageUrl`, `sections[].links[]` and `entityData`.
  static AggregateLinks? parsePage(String html) {
    final data = _nextData.firstMatch(html)?.group(1);
    if (data == null) return null;
    final root = _decode(data);
    final pageData = _obj(_obj(_obj(root, 'props'), 'pageProps'), 'pageData');
    final pageUrl = _str(pageData, 'pageUrl');
    if (pageData == null || pageUrl == null) return null;
    final platforms = <String, String>{};
    final sections = pageData['sections'];
    if (sections is List) {
      for (final section in sections) {
        final links = section is Map ? section['links'] : null;
        if (links is! List) continue;
        for (final link in links) {
          if (link is! Map) continue;
          final obj = link.cast<String, Object?>();
          final platform = _str(obj, 'platform');
          final url = _str(obj, 'url');
          if (platform == null || url == null) continue;
          platforms.putIfAbsent(platform, () => url);
        }
      }
    }
    return AggregateLinks(pageUrl, platforms, isrc: _str(_obj(pageData, 'entityData'), 'isrc'));
  }

  static Map<String, Object?>? _decode(String body) {
    try {
      final value = jsonDecode(body);
      return value is Map ? value.cast<String, Object?>() : null;
    } on FormatException {
      return null;
    }
  }

  static Map<String, Object?>? _obj(Map<String, Object?>? m, String key) {
    final v = m?[key];
    return v is Map ? v.cast<String, Object?>() : null;
  }

  static String? _str(Map<String, Object?>? m, String key) {
    final v = m?[key];
    return v is String && v.trim().isNotEmpty ? v : null;
  }
}
