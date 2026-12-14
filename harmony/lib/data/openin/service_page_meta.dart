/// What a service's public web page says about a track, album, artist or
/// playlist, read from its `<meta>` tags: no account, no API
/// (docs/open-in-yoin.md). A Dart port of :shared `YoinSpotifyPageMeta.kt`
/// (`YoinSpotifyPageParser`), held to it by the golden vectors in
/// shared/src/commonTest/resources/golden/music-links.json. Pure; never throws.
library;

import 'kotlin_text.dart';
import 'music_link.dart';

/// A page's facts (YoinSpotifyPageMeta); any field the page doesn't give is null.
/// [durationSec]: a track's `music:duration`. [owner]: a playlist's curator.
final class ServicePageMeta {
  const ServicePageMeta({
    this.title,
    this.artist,
    this.album,
    this.owner,
    this.durationSec,
    this.imageUrl,
    this.ogType,
  });

  final String? title;
  final String? artist;
  final String? album;
  final String? owner;
  final int? durationSec;
  final String? imageUrl;
  final String? ogType;
}

abstract final class ServicePageParser {
  /// An open.spotify.com page as served in English (`Accept-Language: en`):
  /// og:title / og:description / music:* tags, each field falling back
  /// through the others (YoinSpotifyPageParser.parse).
  static ServicePageMeta parseSpotify(String html) {
    final page = _PageTags(html);
    final ogType = page.first('og:type');
    final description = page.first('og:description') ?? page.first('twitter:description');
    final parts = description == null ? const <String>[] : [for (final p in description.split(' · ')) ktTrim(p)];
    final rawTitle = page.first('og:title') ?? page.first('twitter:title') ?? page.pageTitle;
    final titled = rawTitle == null ? null : _splitTitle(rawTitle);
    final fromPageTitle = page.pageTitle == null ? null : _splitTitle(page.pageTitle!);

    final isSong = ogType == 'music.song' || ktEqualsIgnoreCase(parts.elementAtOrNull(2), 'Song');
    final isAlbum = ogType == 'music.album' || ktEqualsIgnoreCase(parts.elementAtOrNull(1), 'album');
    final isPlaylist = ogType == 'music.playlist' || ktEqualsIgnoreCase(parts.firstOrNull, 'Playlist');

    final artist =
        page.first('music:musician_description') ??
        titled?.artist ??
        fromPageTitle?.artist ??
        (isSong || isAlbum ? _artistFromDescription(parts) : null);
    // "Artist · Album · Song · Year"
    final album = isSong && parts.length >= 4 && ktEqualsIgnoreCase(parts[2], 'Song') ? parts[1] : null;
    final ownerRaw = isPlaylist ? parts.elementAtOrNull(1) : null;
    return ServicePageMeta(
      title: _notBlank(titled?.title),
      artist: _notBlank(artist),
      album: _notBlank(album),
      owner: _notBlank(ownerRaw),
      durationSec: _positiveInt(page.first('music:duration')),
      imageUrl: page.imageUrl,
      ogType: ogType,
    );
  }

  /// Public HTML `<meta>` / `<title>` tags of any service whose share page
  /// serves OpenGraph without login (YoinSpotifyPageParser.parseServicePage).
  static ServicePageMeta parseServicePage(MusicLinkService service, MusicLinkKind kind, String html) {
    if (service == MusicLinkService.spotify) return parseSpotify(html);
    final page = _PageTags(html);
    final ogTitle = page.first('og:title') ?? page.first('twitter:title');
    final description = page.first('og:description') ?? page.first('twitter:description');
    final durationSec = _positiveInt(page.first('music:duration'));
    final ogType = page.first('og:type');
    final imageUrl = page.imageUrl;
    final trackOrAlbum = kind == MusicLinkKind.track || kind == MusicLinkKind.album;

    ServicePageMeta result(String? title, [String? artist, String? album]) => ServicePageMeta(
      title: _notBlank(title == null ? null : ktTrim(title)),
      artist: _notBlank(artist == null ? null : ktTrim(artist)),
      album: _notBlank(album == null ? null : ktTrim(album)),
      durationSec: durationSec,
      imageUrl: imageUrl,
      ogType: ogType,
    );

    switch (service) {
      case MusicLinkService.tidal:
        // <title> = "Title by Artist on TIDAL" or "Artist on TIDAL"; og:title = "Artist - Title".
        final lineRaw = page.pageTitle == null ? null : _removeSuffixIgnoringCase(page.pageTitle!, ' on TIDAL');
        final pageLine = lineRaw != null && !ktEqualsIgnoreCase(lineRaw, 'TIDAL') ? lineRaw : null;
        final byMatch = trackOrAlbum && pageLine != null ? _splitLastBy(pageLine) : null;
        if (byMatch != null) return result(byMatch.$1, byMatch.$2);
        final ogClean = ogTitle != null && !ktEqualsIgnoreCase(ogTitle, 'TIDAL') ? ogTitle : null;
        final dashMatch = trackOrAlbum && ogClean != null ? _splitSeparator(ogClean, ' - ', firstIsTitle: false) : null;
        return result(dashMatch?.$1 ?? pageLine ?? ogClean, dashMatch?.$2);
      case MusicLinkService.qobuz:
        var raw = ogTitle ?? page.pageTitle;
        if (raw != null && ktEqualsIgnoreCase(raw, 'Open Qobuz')) raw = null;
        if (raw != null) {
          raw = _removeSuffixIgnoringCase(raw, ' is on Qobuz.com');
          raw = _removeSuffixIgnoringCase(raw, ' on Qobuz.com');
          raw = _removeSuffixIgnoringCase(raw, ' | Qobuz');
        }
        final by = trackOrAlbum && raw != null ? _splitLastBy(raw) : null;
        return result(by?.$1 ?? raw, by?.$2);
      case MusicLinkService.amazonMusic:
        final raw = ogTitle != null && !ktEqualsIgnoreCase(ogTitle, 'Amazon Music') ? ogTitle : null;
        final split = trackOrAlbum && raw != null
            ? (_splitSeparator(raw, ' – ', firstIsTitle: true) ?? _splitSeparator(raw, ' - ', firstIsTitle: true))
            : null;
        return result(split?.$1 ?? raw, split?.$2);
      case MusicLinkService.lineMusic:
        final any = ogTitle ?? page.pageTitle;
        final raw = any != null && !ktEqualsIgnoreCase(any, 'LINE MUSIC') ? any : null;
        (String, String)? fromDesc;
        if (trackOrAlbum && description != null) {
          final m = _lineDescPattern.firstMatch(description);
          if (m != null) fromDesc = (m[2]!, m[1]!);
        }
        final fromDash = fromDesc == null && trackOrAlbum && raw != null
            ? _splitSeparator(raw, ' - ', firstIsTitle: true)
            : null;
        final pair = fromDesc ?? fromDash;
        return result(pair?.$1 ?? raw, pair?.$2);
      case MusicLinkService.qqMusic:
        final any = ogTitle ?? page.pageTitle;
        final stripped = any?.replaceAll(_qqSuffix, '');
        return result(stripped != null && !ktEqualsIgnoreCase(stripped, 'QQ音乐') ? stripped : null);
      case MusicLinkService.netEaseMusic:
        return result(
          ogTitle != null && ogTitle != '网易云音乐' ? ogTitle : null,
          page.first('og:music:artist'),
          page.first('og:music:album'),
        );
      case MusicLinkService.spotify:
        return parseSpotify(html);
      case MusicLinkService.appleMusic:
        return result(null);
      case MusicLinkService.deezer:
        // Deezer is read through its public API; its page only as a fallback, by its og:title.
        return result(ogTitle != null && !ktEqualsIgnoreCase(ogTitle, 'Deezer') ? ogTitle : null);
    }
  }

  /// `&amp;`, `&#39;`, `&#x201C;` … decoded; an unknown entity stays as it is.
  static String decodeEntities(String text) {
    if (!text.contains('&')) return text;
    return text.replaceAllMapped(_entity, (m) {
      final body = m[1]!;
      String? out;
      if (body.length > 1 && (body.startsWith('#x') || body.startsWith('#X'))) {
        out = _codePointString(int.tryParse(body.substring(2), radix: 16));
      } else if (body.startsWith('#')) {
        out = _codePointString(int.tryParse(body.substring(1)));
      } else {
        out = _namedEntities[body];
      }
      return out ?? m[0]!;
    });
  }

  static String? _codePointString(int? codePoint) {
    if (codePoint == null || codePoint < 0 || codePoint > 0x10FFFF) return null;
    return String.fromCharCode(codePoint);
  }

  static String? _notBlank(String? s) => ktIsNotBlank(s) ? s : null;

  static int? _positiveInt(String? s) {
    final v = s == null ? null : _ktToIntOrNull(s);
    return v != null && v > 0 ? v : null;
  }

  /// Kotlin `toIntOrNull()`: an optional sign and decimal digits only, within Int's range.
  static int? _ktToIntOrNull(String s) {
    if (!RegExp(r'^[+-]?[0-9]+$').hasMatch(s)) return null;
    final v = int.tryParse(s);
    if (v == null || v > 0x7FFFFFFF || v < -0x80000000) return null;
    return v;
  }

  static (String, String)? _splitLastBy(String text) {
    final idx = text.lastIndexOf(' by ');
    if (idx <= 0) return null;
    final left = ktTrim(text.substring(0, idx));
    final right = ktTrim(text.substring(idx + 4));
    return left.isNotEmpty && right.isNotEmpty ? (left, right) : null;
  }

  static (String, String)? _splitSeparator(String text, String sep, {required bool firstIsTitle}) {
    final idx = firstIsTitle ? text.lastIndexOf(sep) : text.indexOf(sep);
    if (idx <= 0) return null;
    final left = ktTrim(text.substring(0, idx));
    final right = ktTrim(text.substring(idx + sep.length));
    if (left.isEmpty || right.isEmpty) return null;
    return firstIsTitle ? (left, right) : (right, left);
  }

  static String _removeSuffixIgnoringCase(String s, String suffix) =>
      ktEndsWithIgnoreCase(s, suffix) ? ktTrim(s.substring(0, s.length - suffix.length)) : s;

  /// "Listen to After Hours - Album by The Weeknd | Spotify" → After Hours / The Weeknd;
  /// "Today’s Top Hits | Spotify Playlist" → Today’s Top Hits; a plain og:title stays as it is.
  static ({String title, String? artist}) _splitTitle(String raw) {
    var text = ktTrim(raw);
    final site = _siteSuffix.firstMatch(text);
    if (site != null) text = ktTrim(text.substring(0, site.start));
    text = ktTrim(ktRemovePrefix(text, 'Listen to '));
    final by = _bySuffix.firstMatch(text);
    if (by != null) return (title: ktTrim(text.substring(0, by.start)), artist: ktTrim(by[1]!));
    return (title: text, artist: null);
  }

  static String? _artistFromDescription(List<String> parts) {
    final first = parts.firstOrNull;
    if (first == null) return null;
    // "Listen to X on Spotify. Song · Artist · 2020" (the plain description) names the artist second.
    if (first.endsWith('Song') || first.endsWith('album')) return parts.elementAtOrNull(1);
    return first;
  }

  // Java's \s is ASCII whitespace only: spelled out so the Dart reads the same characters.
  static const _ws = r'[ \t\n\x0B\f\r]';
  static final _lineDescPattern = RegExp('LINE MUSICで$_ws+(.+?)$_ws+「(.+?)」');
  static final _qqSuffix = RegExp('$_ws*-$_ws*QQ音乐.*\$');
  static final _siteSuffix = RegExp('$_ws*\\|$_ws*Spotify(?:$_ws+Playlist)?$_ws*\$');
  static final _bySuffix = RegExp(
    '$_ws-$_ws(?:Song(?:,$_ws*Lyrics)?(?:,?$_ws*and$_ws+Music$_ws+Video)?|song and lyrics|Album|Single|EP|'
    'Compilation|song)$_ws+by$_ws+(.+)\$',
    caseSensitive: false,
  );
  static final _entity = RegExp(r'&(#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|[a-zA-Z]{2,8});');
  static const _namedEntities = {
    'amp': '&',
    'lt': '<',
    'gt': '>',
    'quot': '"',
    'apos': "'",
    'nbsp': ' ',
  };
}

final class _PageTags {
  _PageTags(String html) : _meta = _metaTags(html), pageTitle = _pageTitle(html);

  final List<(String, String)> _meta;
  final String? pageTitle;

  /// The first tag named [name]; null when it's missing or its content is blank.
  String? first(String name) {
    for (final (key, value) in _meta) {
      if (key == name) return ktIsBlank(value) ? null : value;
    }
    return null;
  }

  String? get imageUrl {
    final raw = first('og:image') ?? first('twitter:image');
    if (raw == null) return null;
    final url = raw.startsWith('http://music.') || raw.startsWith('http://p') ? 'https://${raw.substring(7)}' : raw;
    return url.startsWith('https://') ? url : null;
  }

  static String? _pageTitle(String html) {
    final m = _titleTag.firstMatch(html);
    if (m == null) return null;
    final t = ktTrim(ServicePageParser.decodeEntities(m[1]!));
    return ktIsBlank(t) ? null : t;
  }

  /// (property-or-name, content) of every `<meta>` tag, attributes in any order, entities decoded.
  static List<(String, String)> _metaTags(String html) {
    final out = <(String, String)>[];
    for (final tag in _metaTag.allMatches(html)) {
      final attributes = <String, String>{};
      for (final a in _attribute.allMatches(tag[0]!)) {
        final dq = a[3] ?? '';
        attributes[a[1]!.toLowerCase()] = dq.isEmpty ? (a[4] ?? '') : dq;
      }
      final key = attributes['property'] ?? attributes['name'];
      final content = attributes['content'];
      if (key == null || content == null) continue;
      out.add((key.toLowerCase(), ktTrim(ServicePageParser.decodeEntities(content))));
    }
    return out;
  }

  static final _metaTag = RegExp(r'<meta\b[^>]*>', caseSensitive: false);
  static final _attribute = RegExp(
    r'''([a-z:_-]+)[ \t\n\x0B\f\r]*=[ \t\n\x0B\f\r]*("([^"]*)"|'([^']*)')''',
    caseSensitive: false,
  );
  static final _titleTag = RegExp(r'<title[^>]*>(.*?)</title>', caseSensitive: false, dotAll: true);
}
