/// Inbox phase 2 ("temporary source"): a friend's Navidrome public share
/// link pasted or shared into the Inbox. The Dart port of :shared's
/// YoinNavidromeShare (shared/src/commonMain/kotlin/com/gpo/yoin/shared/openin/
/// YoinNavidromeShare.kt); test/data/inbox/inbox_parsers_golden_test.dart
/// replays the Kotlin's answers (golden/inbox-parsers.json).
///
/// Navidrome serves a share without any login: its page `<base>/share/<id>`
/// is the web UI's index.html with the share injected as
/// `window.__SHARE_INFO__ = "<json>"` (id, description, downloadable and its
/// tracks, each with a signed token as its id), the share's cover in
/// `og:image`; a track streams from `<base>/share/s/<token>`, its cover is
/// `<base>/share/img/<token>` and a downloadable share zips from
/// `<base>/share/d/<id>`. An unknown share answers 404, an expired one 410.
library;

import 'dart:convert';

import 'package:flutter/foundation.dart';

import '../openin/kotlin_text.dart';

/// A Navidrome public share page: [base] is everything before `/share` (scheme, host, port, a base path).
@immutable
final class NavidromeShareLink {
  const NavidromeShareLink({required this.shareId, required this.base});

  final String shareId;
  final String base;

  static const coverPx = 600;

  /// The share's own page, as Navidrome builds it (`publicurl.ShareURL`).
  String get pageUrl => '$base/share/$shareId';

  /// The host, lower case, without a port: what an own server is compared on.
  String get host => NavidromeShareParser.hostOf(base) ?? '';

  /// A track's stream ([token]: the track's id in [NavidromeShareInfo.tracks]).
  String streamUrl(String token) => '$base/share/s/$token';

  /// A track's (or the share's) cover, square, at [size] px.
  String coverUrl(String token, {int size = coverPx}) => '$base/share/img/$token?size=$size&square=true';

  /// The whole share as a zip, when it is [NavidromeShareInfo.downloadable].
  String get downloadUrl => '$base/share/d/$shareId';

  @override
  bool operator ==(Object other) => other is NavidromeShareLink && other.shareId == shareId && other.base == base;

  @override
  int get hashCode => Object.hash(shareId, base);
}

/// One track of a share, in share order. [token] is the signed id its stream and cover are read by.
@immutable
final class NavidromeShareTrack {
  const NavidromeShareTrack({
    required this.token,
    required this.title,
    required this.artist,
    this.album,
    this.durationSec,
  });

  final String token;
  final String title;
  final String artist;
  final String? album;
  final int? durationSec;
}

/// What a share page says. [title] is the page's `og:title` (the description, else what the share holds).
@immutable
final class NavidromeShareInfo {
  const NavidromeShareInfo({
    required this.id,
    this.description,
    this.title,
    this.imageUrl,
    this.downloadable = false,
    this.tracks = const [],
  });

  final String id;
  final String? description;
  final String? title;
  final String? imageUrl;
  final bool downloadable;
  final List<NavidromeShareTrack> tracks;

  /// Every track is on one album (an album shared, or one song): what the Inbox keeps it as.
  bool get oneAlbum =>
      tracks.isNotEmpty &&
      tracks.map((t) => (t.album ?? '').toLowerCase()).toSet().length == 1 &&
      !(tracks.first.album == null || ktIsBlank(tracks.first.album!));
}

abstract final class NavidromeShareParser {
  static final _url = RegExp('https?://[^\\t\\n\\x0B\\f\\r <>"\'，。、；！？）】」』《》]+', caseSensitive: false);
  static final _shareId = RegExp(r'^[A-Za-z0-9_-]{4,64}$');

  /// Path parts of Navidrome's own routes under /share that are not a share id.
  static const _reserved = {'s', 'd', 'img', 'static', 'assets', 'app'};

  static const _appRoutes = {'album', 'song', 'playlist', 'artist', 'share'};

  /// The share [url] names, or null when it isn't a `…/share/<id>` page (or its `/m3u`).
  static NavidromeShareLink? parse(String url) {
    final trimmed = ktTrimEnd(ktTrim(url), '.,)]}>');
    final schemeEnd = trimmed.indexOf('://');
    if (schemeEnd <= 0) return null;
    final scheme = trimmed.substring(0, schemeEnd).toLowerCase();
    if (scheme != 'http' && scheme != 'https') return null;
    final rest = ktSubstringBefore(ktSubstringBefore(trimmed.substring(schemeEnd + 3), '#'), '?');
    final authority = ktSubstringBefore(rest, '/');
    if (authority.isEmpty || authority.contains('@')) return null;
    var segments = ktSubstringAfter(rest, '/', missing: '').split('/');
    if (segments.isNotEmpty && segments.last.isEmpty) segments = segments.sublist(0, segments.length - 1);
    final at = segments.lastIndexOf('share');
    if (at < 0 || at + 1 >= segments.length) return null;
    final id = segments[at + 1];
    final tail = segments.sublist(at + 2);
    if (tail.isNotEmpty && !(tail.length == 1 && tail.first == 'm3u')) return null;
    if (_reserved.contains(id) || !_shareId.hasMatch(id)) return null;
    final before = segments.sublist(0, at);
    if (before.any((s) => s.isEmpty)) return null;
    final joined = before.join('/');
    final prefix = joined.isEmpty ? '' : '/$joined';
    return NavidromeShareLink(shareId: id, base: '$scheme://${authority.toLowerCase()}$prefix');
  }

  /// The first share link in [text] ("听这个：https://music.example.com/share/AbC123xyz0").
  static NavidromeShareLink? findFirst(String text) {
    for (final m in _url.allMatches(text)) {
      final link = parse(m.group(0)!);
      if (link != null) return link;
    }
    return null;
  }

  /// A link into a Navidrome web app's own pages (`…/app/#/album/<id>/show`):
  /// it needs the owner's login, so it can't be played by anyone else. The
  /// base (everything before `/app`) when [text] holds one; else null.
  static String? findLoginLink(String text) {
    for (final m in _url.allMatches(text)) {
      final url = m.group(0)!;
      final hash = url.indexOf('/app/#/');
      if (hash < 0) continue;
      final route = ktSubstringBefore(url.substring(hash + '/app/#/'.length), '/');
      if (_appRoutes.contains(route)) return url.substring(0, hash);
    }
    return null;
  }

  /// [url]'s host, lower case, without a port or credentials; null when it has none.
  static String? hostOf(String url) {
    final rest = ktSubstringBefore(
      ktSubstringBefore(ktSubstringBefore(ktSubstringAfter(url, '://', missing: ''), '/'), '?'),
      '#',
    );
    final at = rest.lastIndexOf('@');
    final h = at < 0 ? rest : rest.substring(at + 1);
    final host = h.startsWith('[') ? '${ktSubstringBefore(h, ']')}]' : ktSubstringBefore(h, ':');
    final lower = host.toLowerCase();
    return lower.isEmpty ? null : lower;
  }
}

/// Reads a Navidrome share page ([NavidromeShareLink.pageUrl]).
abstract final class NavidromeSharePage {
  /// What the page's injected share says; null when [html] is no Navidrome share page. Never throws.
  static NavidromeShareInfo? decode(String html, {NavidromeShareLink? link}) {
    try {
      final share = _shareObject(html);
      if (share == null) return null;
      final id = _string(share, 'id') ?? link?.shareId;
      if (id == null) return null;
      final rawTracks = share['tracks'];
      final tracks = <NavidromeShareTrack>[];
      if (rawTracks is List) {
        for (final element in rawTracks) {
          if (element is! Map) continue;
          final track = element.cast<String, Object?>();
          final token = _string(track, 'id');
          if (token == null) continue;
          final duration = _double(track['duration']);
          tracks.add(
            NavidromeShareTrack(
              token: token,
              title: _string(track, 'title') ?? '',
              artist: _string(track, 'artist') ?? '',
              album: _string(track, 'album'),
              durationSec: duration != null && duration > 0 ? _roundHalfEven(duration) : null,
            ),
          );
        }
      }
      return NavidromeShareInfo(
        id: id,
        description: _string(share, 'description'),
        title: meta(html, 'og:title'),
        imageUrl: meta(html, 'og:image'),
        downloadable: _bool(share['downloadable']) ?? false,
        tracks: tracks,
      );
    } catch (_) {
      return null;
    }
  }

  /// `window.__SHARE_INFO__` (v0.50+), else a `shareInfo` inside `window.__APP_CONFIG__` (earlier builds).
  static Map<String, Object?>? _shareObject(String html) {
    final (found, value) = _assigned(html, '__SHARE_INFO__');
    if (found) return _asObject(value);
    final (configFound, configValue) = _assigned(html, '__APP_CONFIG__');
    if (!configFound) return null;
    final config = _asObject(configValue);
    if (config == null) return null;
    return _asObject(config['shareInfo']);
  }

  /// A JSON object, or a JSON string holding one (Navidrome injects JSON as a JS string).
  static Map<String, Object?>? _asObject(Object? value) {
    if (value is Map) return value.cast<String, Object?>();
    if (value is String) {
      final t = ktTrim(value);
      if (!t.startsWith('{')) return null;
      try {
        final parsed = jsonDecode(t);
        return parsed is Map ? parsed.cast<String, Object?>() : null;
      } catch (_) {
        return null;
      }
    }
    return null;
  }

  /// What `window.<name> = …` is set to: a JS string literal or an object
  /// literal, read as JSON. (false, _) when there is no such assignment or it
  /// can't be read; (true, null) is never returned for a found literal that
  /// parsed.
  static (bool, Object?) _assigned(String html, String name) {
    final at = html.indexOf(name);
    if (at < 0) return (false, null);
    var i = html.indexOf('=', at + name.length);
    if (i < 0) return (false, null);
    i++;
    while (i < html.length && ktIsWhitespace(html.codeUnitAt(i))) {
      i++;
    }
    if (i >= html.length) return (false, null);
    final c = html[i];
    if (c == '"' || c == "'") {
      final s = jsString(html, i, c);
      return s == null ? (false, null) : (true, s);
    }
    if (c == '{') {
      final close = html.indexOf('</script>', i);
      final end = close > i ? close : html.length;
      final body = ktTrim(ktTrimEnd(ktTrim(html.substring(i, end)), ';'));
      try {
        return (true, jsonDecode(body));
      } catch (_) {
        return (false, null);
      }
    }
    return (false, null);
  }

  /// A JS string literal starting at [start] (its [quote]), unescaped; null when it never ends.
  @visibleForTesting
  static String? jsString(String text, int start, String quote) {
    final out = StringBuffer();
    var i = start + 1;
    while (i < text.length) {
      final c = text[i];
      if (c == quote) return out.toString();
      if (c == '\\' && i + 1 < text.length) {
        final e = text[i + 1];
        i += 2;
        switch (e) {
          case 'n':
            out.write('\n');
          case 't':
            out.write('\t');
          case 'r':
            out.write('\r');
          case 'b':
            out.write('\b');
          case 'f':
            out.write('\f');
          case 'v':
            out.write('\v');
          case '0':
            out.write('\u0000');
          case 'x':
            final hex = text.substring(i, i + 2 > text.length ? text.length : i + 2);
            final code = _hex(hex);
            if (code != null) {
              out.writeCharCode(code & 0xFFFF);
            } else {
              out.write(hex);
            }
            i += hex.length;
          case 'u':
            if (i < text.length && text[i] == '{') {
              final close = text.indexOf('}', i);
              final code = close > i ? _hex(text.substring(i + 1, close)) : _hex(text.substring(i + 1, i + 1));
              if (close > i && code != null) {
                _appendCodePoint(out, code);
                i = close + 1;
              }
            } else {
              final hex = text.substring(i, i + 4 > text.length ? text.length : i + 4);
              final code = _hex(hex);
              if (code != null) {
                out.writeCharCode(code & 0xFFFF);
              } else {
                out.write(hex);
              }
              i += hex.length;
            }
          case '\n':
            break;
          default:
            out.write(e);
        }
        continue;
      }
      out.write(c);
      i++;
    }
    return null;
  }

  /// Kotlin `toIntOrNull(16)`: an optional sign, then hex digits only.
  static int? _hex(String s) {
    if (!RegExp(r'^[+-]?[0-9a-fA-F]+$').hasMatch(s)) return null;
    return int.tryParse(s, radix: 16);
  }

  static void _appendCodePoint(StringBuffer out, int code) {
    if (code < 0x10000) {
      out.writeCharCode(code & 0xFFFF);
    } else {
      final v = code - 0x10000;
      out.writeCharCode((0xD800 + (v >> 10)) & 0xFFFF);
      out.writeCharCode((0xDC00 + (v & 0x3FF)) & 0xFFFF);
    }
  }

  /// A `<meta property="…" content="…">`'s content, HTML entities read; null when absent or empty.
  @visibleForTesting
  static String? meta(String html, String property) {
    final tag = RegExp(
      '<meta\\b[^>]*\\bproperty[\\t\\n\\x0B\\f\\r ]*=[\\t\\n\\x0B\\f\\r ]*["\']${RegExp.escape(property)}["\'][^>]*>',
      caseSensitive: false,
    ).firstMatch(html)?.group(0);
    if (tag == null) return null;
    final content = RegExp(
      '\\bcontent[\\t\\n\\x0B\\f\\r ]*=[\\t\\n\\x0B\\f\\r ]*(["\'])(.*?)\\1',
      caseSensitive: false,
    ).firstMatch(tag)?.group(2);
    if (content == null) return null;
    final value = ktTrim(_unescapeHtml(content));
    return value.isEmpty ? null : value;
  }

  static final _entity = RegExp(r'&(#x?[0-9a-fA-F]+|amp|lt|gt|quot|apos);');

  static String _unescapeHtml(String text) => text.replaceAllMapped(_entity, (m) {
    final v = m.group(1)!;
    switch (v) {
      case 'amp':
        return '&';
      case 'lt':
        return '<';
      case 'gt':
        return '>';
      case 'quot':
        return '"';
      case 'apos':
        return "'";
    }
    final int? code;
    if (v.startsWith('#x') || v.startsWith('#X')) {
      code = _hex(v.substring(2));
    } else {
      final digits = v.substring(1);
      code = RegExp(r'^[+-]?[0-9]+$').hasMatch(digits) ? int.tryParse(digits) : null;
    }
    if (code == null) return m.group(0)!;
    final out = StringBuffer();
    _appendCodePoint(out, code);
    return out.toString();
  });

  /// A string field, trimmed, null when absent, not a string, or empty.
  static String? _string(Map<String, Object?> o, String key) {
    final v = o[key];
    if (v is! String) return null;
    final t = ktTrim(v);
    return t.isEmpty ? null : t;
  }

  /// kotlinx `JsonPrimitive.doubleOrNull`: a number, or a string that reads as one.
  static double? _double(Object? v) => switch (v) {
    final num n => n.toDouble(),
    final String s => double.tryParse(s),
    _ => null,
  };

  /// kotlinx `JsonPrimitive.booleanOrNull`.
  static bool? _bool(Object? v) => switch (v) {
    final bool b => b,
    'true' => true,
    'false' => false,
    _ => null,
  };

  /// `kotlin.math.round`: halves to the even neighbour.
  static int _roundHalfEven(double x) {
    final floor = x.floorToDouble();
    final diff = x - floor;
    if (diff > 0.5) return floor.toInt() + 1;
    if (diff < 0.5) return floor.toInt();
    return floor.toInt().isEven ? floor.toInt() : floor.toInt() + 1;
  }
}
