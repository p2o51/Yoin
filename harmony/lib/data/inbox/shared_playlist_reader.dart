/// Reads NetEase Cloud Music and QQ Music playlists (and NetEase radio
/// programs) whole, without any login (YOI-63; Android
/// data/openin/SharedPlaylistReader.kt). No cookie, token or identifier is
/// sent: a generic browser user agent and the service's own Referer.
///
/// - NetEase playlist: `/api/v6/playlist/detail` (name, cover, creator, every
///   track id; only the first few tracks in full without a login), the rest
///   through `/api/v3/song/detail` in batches; the older
///   `/api/playlist/detail` when either fails.
/// - NetEase program: `/api/dj/program/detail` (`program.songs`).
/// - QQ Music playlist: the `musicu.fcg` gateway on `u.y.qq.com` /
///   `u6.y.qq.com`, then `fcg_ucc_getcdinfo_byids_cp.fcg` on `c.y.qq.com` /
///   `c6.y.qq.com` / `shc.y.qq.com`, starting with the route that last answered.
///
/// Every read is bounded ([timeout] in all); a failure is null.
library;

import 'dart:async';
import 'dart:convert';

import 'package:flutter/foundation.dart';
import 'package:http/http.dart' as http;

import '../openin/music_link.dart';
import '../openin/music_link_metadata.dart';
import 'inbox_models.dart';

/// A playlist read from its link. [owner] is the playlist's creator, or the
/// program's radio. [tracks] is at most [InboxPlaylist.maxTracks] long;
/// [totalTracks] is how many the service says it holds.
@immutable
final class SharedPlaylist {
  const SharedPlaylist({
    required this.service,
    required this.title,
    required this.totalTracks,
    required this.tracks,
    this.owner,
    this.artworkUrl,
    this.description,
    this.episode = false,
  });

  final MusicLinkService service;
  final String title;
  final String? owner;
  final String? artworkUrl;
  final String? description;
  final int totalTracks;
  final List<InboxPlaylistTrack> tracks;
  final bool episode;

  SharedPlaylist withTracks(List<InboxPlaylistTrack> value) => SharedPlaylist(
    service: service,
    title: title,
    owner: owner,
    artworkUrl: artworkUrl,
    description: description,
    totalTracks: totalTracks,
    tracks: value,
    episode: episode,
  );

  /// The card's lines: its title, its owner as the artist line, its cover.
  MusicLinkMetadata toMetadata() =>
      MusicLinkMetadata(kind: MusicLinkKind.playlist, title: title, artist: owner, artworkUrl: artworkUrl);

  /// As kept beside Inbox entry [entryId].
  InboxPlaylist toInbox(String entryId, int now) => InboxPlaylist(
    entryId: entryId,
    service: service.wire,
    owner: owner,
    description: description,
    episode: episode,
    totalTracks: totalTracks > tracks.length ? totalTracks : tracks.length,
    tracks: tracks,
    readAt: now,
  );
}

/// Reads a playlist link's songs; tests pass a fake.
abstract interface class SharedPlaylistLookup {
  /// The playlist [link] names, its songs too when [withTracks]. Null when it
  /// isn't one this reads, or can't be read now.
  Future<SharedPlaylist?> read(MusicLink link, {bool withTracks = true});
}

final class SharedPlaylistReader implements SharedPlaylistLookup {
  SharedPlaylistReader({
    required http.Client client,
    this.netEaseBase = netEaseBaseUrl,
    List<String> qqGatewayBases = qqGatewayBaseUrls,
    List<String> qqWebBases = qqWebBaseUrls,
    this.timeout = const Duration(seconds: 20),
    this.callTimeout = const Duration(seconds: 8),
  }) : _http = client,
       _qqRoutes = [
         for (final b in qqGatewayBases) (base: _trimSlash(b), gateway: true),
         for (final b in qqWebBases) (base: _trimSlash(b), gateway: false),
       ];

  final http.Client _http;
  final String netEaseBase;
  final Duration timeout;
  final Duration callTimeout;
  final List<({String base, bool gateway})> _qqRoutes;
  int _qqPreferred = 0;

  static const netEaseBaseUrl = 'https://music.163.com';
  static const qqGatewayBaseUrls = ['https://u.y.qq.com', 'https://u6.y.qq.com'];
  static const qqWebBaseUrls = ['https://c.y.qq.com', 'https://c6.y.qq.com', 'https://shc.y.qq.com'];
  static const _netEaseSongBatch = 400;
  static const _descriptionChars = 600;
  static const _netEaseReferer = 'https://music.163.com/';
  static const _qqReferer = 'https://y.qq.com/';
  static const _browserUserAgent =
      'Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36';

  static String _trimSlash(String s) => s.endsWith('/') ? s.substring(0, s.length - 1) : s;

  @override
  Future<SharedPlaylist?> read(MusicLink link, {bool withTracks = true}) async {
    if (!InboxPlaylist.readsSongsOf(link)) return null;
    try {
      return await (() async {
        if (link.isNetEaseProgram) return _netEaseProgram(link.id.substring(MusicLink.netEaseProgramPrefix.length));
        if (link.service == MusicLinkService.netEaseMusic) return _netEasePlaylist(link.id, withTracks);
        return _qqPlaylist(link.id, withTracks);
      })().timeout(timeout);
    } catch (_) {
      return null;
    }
  }

  static final _digits = RegExp(r'^[0-9]+$');

  // ── NetEase ───────────────────────────────────────────────────────────────

  Future<SharedPlaylist?> _netEaseProgram(String id) async {
    if (!_digits.hasMatch(id)) return null;
    final root = await _getJson('$netEaseBase/api/dj/program/detail?id=$id', _netEaseReferer);
    return root == null ? null : parseNetEaseProgram(root);
  }

  Future<SharedPlaylist?> _netEasePlaylist(String id, bool withTracks) async {
    if (!_digits.hasMatch(id)) return null;
    final v6Root = await _orNull(() => _getJson('$netEaseBase/api/v6/playlist/detail?id=$id', _netEaseReferer));
    final v6 = v6Root == null ? null : parseNetEasePlaylist(v6Root);
    if (v6Root != null && v6 != null) {
      final (playlist, trackIds) = v6;
      if (!withTracks) return playlist;
      final wanted = trackIds.take(InboxPlaylist.maxTracks).toList();
      if (playlist.tracks.length >= wanted.length) return playlist;
      // Without a login v6 carries only the first few songs in full: the rest by id, in batches.
      final carried = carriedNetEaseTracks(v6Root);
      final fetched = await _orNull(
        () => _netEaseSongs([
          for (final t in wanted)
            if (!carried.containsKey(t)) t,
        ]),
      );
      if (fetched != null) {
        // A song the service no longer has is left out, as the app greys it out.
        return playlist.withTracks([for (final t in wanted) ?(carried[t] ?? fetched[t])]);
      }
    }
    // The older endpoint: every track in full (where v6 failed, or its songs couldn't be read).
    final legacyRoot = await _orNull(() => _getJson('$netEaseBase/api/playlist/detail?id=$id', _netEaseReferer));
    final legacy = legacyRoot == null ? null : parseNetEaseLegacyPlaylist(legacyRoot);
    return legacy ?? v6?.$1;
  }

  Future<T?> _orNull<T>(Future<T?> Function() block) async {
    try {
      return await block();
    } catch (_) {
      return null;
    }
  }

  /// [ids]' songs by id; null when a batch can't be read.
  Future<Map<int, InboxPlaylistTrack>?> _netEaseSongs(List<int> ids) async {
    final byId = <int, InboxPlaylistTrack>{};
    for (var i = 0; i < ids.length; i += _netEaseSongBatch) {
      final batch = ids.sublist(i, i + _netEaseSongBatch > ids.length ? ids.length : i + _netEaseSongBatch);
      final c = jsonEncode([
        for (final id in batch) {'id': id},
      ]);
      final root = await _fetch(
        () => _http.post(
          Uri.parse('$netEaseBase/api/v3/song/detail'),
          headers: _headers(_netEaseReferer),
          body: {'c': c},
        ),
      );
      if (root == null || _int(root['code']) != 200) return null;
      final songs = root['songs'];
      if (songs is! List) return null;
      for (final song in songs) {
        if (song is! Map) continue;
        final songId = _int(song['id']);
        final track = netEaseTrack(song);
        if (songId != null && track != null) byId[songId] = track;
      }
    }
    return byId;
  }

  // ── QQ Music ──────────────────────────────────────────────────────────────

  Future<SharedPlaylist?> _qqPlaylist(String id, bool withTracks) async {
    if (!_digits.hasMatch(id)) return null;
    final count = withTracks ? InboxPlaylist.maxTracks : 1;
    final start = _qqPreferred;
    for (var offset = 0; offset < _qqRoutes.length; offset++) {
      final index = (start + offset) % _qqRoutes.length;
      final route = _qqRoutes[index];
      final read = await _orNull(
        () => route.gateway ? _qqGateway(route.base, id, count) : _qqWeb(route.base, id, count),
      );
      if (read == null) continue;
      _qqPreferred = index;
      return withTracks ? read : read.withTracks(const []);
    }
    return null;
  }

  Future<SharedPlaylist?> _qqGateway(String base, String id, int count) async {
    final body = jsonEncode({
      'comm': {'ct': 24, 'cv': 0},
      'req': {
        'module': 'music.srfDissInfo.aiDissInfo',
        'method': 'uniform_get_Dissinfo',
        'param': {
          'disstid': int.parse(id),
          'song_begin': 0,
          'song_num': count,
          'onlysonglist': 0,
          'userinfo': 1,
          'tag': 0,
        },
      },
    });
    final root = await _fetch(
      () => _http.post(
        Uri.parse('$base/cgi-bin/musicu.fcg'),
        headers: {..._headers(_qqReferer), 'Content-Type': 'application/json; charset=utf-8'},
        body: body,
      ),
    );
    return root == null ? null : parseQqGatewayPlaylist(root);
  }

  Future<SharedPlaylist?> _qqWeb(String base, String id, int count) async {
    final url = Uri.parse('$base/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg').replace(
      queryParameters: {
        'type': '1',
        'json': '1',
        'utf8': '1',
        'onlysong': '0',
        'new_format': '1',
        'song_begin': '0',
        'song_num': '$count',
        'disstid': id,
        'format': 'json',
      },
    );
    final root = await _getJson(url.toString(), _qqReferer);
    return root == null ? null : parseQqWebPlaylist(root);
  }

  // ── HTTP ──────────────────────────────────────────────────────────────────

  Map<String, String> _headers(String referer) => {
    'User-Agent': _browserUserAgent,
    'Referer': referer,
    'Accept': 'application/json',
  };

  Future<Map<String, Object?>?> _getJson(String url, String referer) =>
      _fetch(() => _http.get(Uri.parse(url), headers: _headers(referer)));

  /// The JSON object the call answers; null for an answer that isn't one; throws for no answer.
  Future<Map<String, Object?>?> _fetch(Future<http.Response> Function() call) async {
    final response = await call().timeout(callTimeout);
    if (response.statusCode < 200 || response.statusCode >= 300) {
      throw http.ClientException('HTTP ${response.statusCode}');
    }
    try {
      final parsed = jsonDecode(utf8.decode(response.bodyBytes, allowMalformed: true));
      return parsed is Map ? parsed.cast<String, Object?>() : null;
    } catch (_) {
      return null;
    }
  }

  // ── parsing (Android's companion, verbatim rules) ─────────────────────────

  /// `/api/v6/playlist/detail`'s answer: the playlist with the tracks it
  /// carries in full, and every track's id in order. Null when it names no playlist.
  @visibleForTesting
  static (SharedPlaylist, List<int>)? parseNetEasePlaylist(Map<String, Object?> root) {
    if (_int(root['code']) != 200) return null;
    final playlist = root['playlist'];
    if (playlist is! Map) return null;
    final title = _text(playlist, 'name');
    if (title == null) return null;
    final tracks = [
      for (final t in _list(playlist['tracks']))
        if (t is Map) ?netEaseTrack(t),
    ];
    final ids = [
      for (final t in _list(playlist['trackIds']))
        if (t is Map) ?_int(t['id']),
    ];
    return (
      SharedPlaylist(
        service: MusicLinkService.netEaseMusic,
        title: title,
        owner: playlist['creator'] is Map ? _text(playlist['creator'] as Map, 'nickname') : null,
        artworkUrl: _https(_text(playlist, 'coverImgUrl')),
        description: _cut(_text(playlist, 'description')),
        totalTracks: _int(playlist['trackCount']) ?? (ids.length > tracks.length ? ids.length : tracks.length),
        tracks: tracks.take(InboxPlaylist.maxTracks).toList(),
      ),
      ids,
    );
  }

  /// The songs v6 carries in full, by id.
  @visibleForTesting
  static Map<int, InboxPlaylistTrack> carriedNetEaseTracks(Map<String, Object?> root) {
    final playlist = root['playlist'];
    if (playlist is! Map) return const {};
    return {
      for (final song in _list(playlist['tracks']))
        if (song is Map && _int(song['id']) != null && netEaseTrack(song) != null)
          _int(song['id'])!: netEaseTrack(song)!,
    };
  }

  /// `/api/playlist/detail`'s answer (`result`, the songs in full in the older shape).
  @visibleForTesting
  static SharedPlaylist? parseNetEaseLegacyPlaylist(Map<String, Object?> root) {
    if (_int(root['code']) != 200) return null;
    final playlist = root['result'] ?? root['playlist'];
    if (playlist is! Map) return null;
    final title = _text(playlist, 'name');
    if (title == null) return null;
    final tracks = [
      for (final t in _list(playlist['tracks']))
        if (t is Map) ?netEaseTrack(t),
    ];
    return SharedPlaylist(
      service: MusicLinkService.netEaseMusic,
      title: title,
      owner: playlist['creator'] is Map ? _text(playlist['creator'] as Map, 'nickname') : null,
      artworkUrl: _https(_text(playlist, 'coverImgUrl')),
      description: _cut(_text(playlist, 'description')),
      totalTracks: _int(playlist['trackCount']) ?? tracks.length,
      tracks: tracks.take(InboxPlaylist.maxTracks).toList(),
    );
  }

  /// `/api/dj/program/detail`'s answer: the program's songs as its track list, its radio as the owner.
  @visibleForTesting
  static SharedPlaylist? parseNetEaseProgram(Map<String, Object?> root) {
    if (_int(root['code']) != 200) return null;
    final program = root['program'];
    if (program is! Map) return null;
    final title = _text(program, 'name');
    if (title == null) return null;
    final tracks = [
      for (final t in _list(program['songs']))
        if (t is Map) ?netEaseTrack(t),
    ];
    final radio = program['radio'];
    final dj = program['dj'];
    return SharedPlaylist(
      service: MusicLinkService.netEaseMusic,
      title: title,
      owner: (radio is Map ? _text(radio, 'name') : null) ?? (dj is Map ? _text(dj, 'nickname') : null),
      artworkUrl: _https(_text(program, 'coverUrl')),
      description: _cut(_text(program, 'description')),
      totalTracks: tracks.length,
      tracks: tracks.take(InboxPlaylist.maxTracks).toList(),
      episode: true,
    );
  }

  /// A NetEase song in either shape: v3 (`ar`, `al`, `dt`) or the older one (`artists`, `album`, `duration`).
  @visibleForTesting
  static InboxPlaylistTrack? netEaseTrack(Map<dynamic, dynamic> song) {
    final title = _text(song, 'name');
    if (title == null) return null;
    final artists = [
      for (final a in _list(song['ar'] ?? song['artists']))
        if (a is Map) ?_text(a, 'name'),
    ];
    final album = song['al'] ?? song['album'];
    final durationMs = _int(song['dt'] ?? song['duration']);
    final seconds = durationMs == null ? null : durationMs ~/ 1000;
    return InboxPlaylistTrack(
      title: title,
      artists: artists,
      album: album is Map ? _text(album, 'name') : null,
      durationSec: seconds != null && seconds > 0 ? seconds : null,
    );
  }

  /// The `musicu.fcg` gateway's `req.data`: `dirinfo` and `songlist`. Null when it names no playlist.
  @visibleForTesting
  static SharedPlaylist? parseQqGatewayPlaylist(Map<String, Object?> root) {
    if (_int(root['code']) != 0) return null;
    final req = root['req'];
    if (req is! Map || _int(req['code']) != 0) return null;
    final data = req['data'];
    if (data is! Map) return null;
    final info = data['dirinfo'];
    if (info is! Map) return null;
    final title = _text(info, 'title');
    if (title == null) return null;
    final tracks = [
      for (final t in _list(data['songlist']))
        if (t is Map) ?qqTrack(t),
    ];
    final creator = info['creator'];
    return SharedPlaylist(
      service: MusicLinkService.qqMusic,
      title: decodeHtml(title),
      owner: creator is Map ? _decoded(_text(creator, 'nick')) : null,
      artworkUrl: _https(_text(info, 'picurl')),
      description: _cut(_decoded(_text(info, 'desc'))),
      totalTracks: _int(data['total_song_num']) ?? _int(info['songnum']) ?? tracks.length,
      tracks: tracks.take(InboxPlaylist.maxTracks).toList(),
    );
  }

  /// `fcg_ucc_getcdinfo_byids_cp.fcg`'s `cdlist[0]` (its text HTML-escaped). Null when it names no playlist.
  @visibleForTesting
  static SharedPlaylist? parseQqWebPlaylist(Map<String, Object?> root) {
    if (_int(root['code']) != 0) return null;
    final list = _list(root['cdlist']);
    final cd = list.isEmpty ? null : list.first;
    if (cd is! Map) return null;
    final title = _text(cd, 'dissname');
    if (title == null) return null;
    final tracks = [
      for (final t in _list(cd['songlist']))
        if (t is Map) ?qqTrack(t),
    ];
    return SharedPlaylist(
      service: MusicLinkService.qqMusic,
      title: decodeHtml(title),
      owner: _decoded(_text(cd, 'nickname') ?? _text(cd, 'nick')),
      artworkUrl: _https(_text(cd, 'logo')),
      description: _cut(_decoded(_text(cd, 'desc'))),
      totalTracks: _int(cd['total_song_num']) ?? _int(cd['songnum']) ?? tracks.length,
      tracks: tracks.take(InboxPlaylist.maxTracks).toList(),
    );
  }

  /// A QQ Music song in the new shape (`name`, `singer`, `album`, `interval`) or the old (`songname`, `albumname`).
  @visibleForTesting
  static InboxPlaylistTrack? qqTrack(Map<dynamic, dynamic> song) {
    final raw = _text(song, 'name') ?? _text(song, 'songname') ?? _text(song, 'title');
    if (raw == null) return null;
    final artists = [
      for (final a in _list(song['singer']))
        if (a is Map) ?_decoded(_text(a, 'name')),
    ];
    final album = song['album'];
    final interval = _int(song['interval']);
    return InboxPlaylistTrack(
      title: decodeHtml(raw),
      artists: artists,
      album: _decoded((album is Map ? _text(album, 'name') : null) ?? _text(song, 'albumname')),
      durationSec: interval != null && interval > 0 ? interval : null,
    );
  }

  static String? _decoded(String? s) => s == null ? null : decodeHtml(s);

  static final _break = RegExp(r'<br\s*/?>', caseSensitive: false);
  static final _entity = RegExp(r'&(#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|[a-zA-Z]{2,6});');
  static const _named = {'amp': '&', 'lt': '<', 'gt': '>', 'quot': '"', 'apos': "'", 'nbsp': ' '};

  /// QQ Music's HTML escapes (`&#127808;`, `&amp;`, `<br>`) as plain text.
  @visibleForTesting
  static String decodeHtml(String text) {
    if (!text.contains('&') && !text.contains('<')) return text.trim();
    final withBreaks = text.replaceAll(_break, '\n');
    return withBreaks.replaceAllMapped(_entity, (m) {
      final body = m.group(1)!;
      int? code;
      if (body.startsWith('#x') || body.startsWith('#X')) {
        code = int.tryParse(body.substring(2), radix: 16);
      } else if (body.startsWith('#')) {
        code = int.tryParse(body.substring(1));
      } else {
        return _named[body] ?? m.group(0)!;
      }
      if (code == null || code < 0 || code > 0x10FFFF || (code >= 0xD800 && code <= 0xDFFF)) return m.group(0)!;
      return String.fromCharCode(code);
    }).trim();
  }

  static List<Object?> _list(Object? v) => v is List ? v : const [];

  static String? _text(Map<dynamic, dynamic> o, String key) {
    final v = o[key];
    if (v is! String || v.trim().isEmpty) return null;
    return v.trim();
  }

  static int? _int(Object? v) => switch (v) {
    final int i => i,
    final double d when d == d.truncateToDouble() => d.toInt(),
    final String s => int.tryParse(s),
    _ => null,
  };

  static String? _https(String? s) => s != null && s.startsWith('http://') ? 'https://${s.substring(7)}' : s;

  static String? _cut(String? s) => s == null || s.length <= _descriptionChars ? s : s.substring(0, _descriptionChars);
}
