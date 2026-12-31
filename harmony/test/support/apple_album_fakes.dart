import 'dart:async';
import 'dart:convert';

import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:yoin/data/applemusic/apple_music_name_region.dart';
import 'package:yoin/data/applemusic/apple_music_source.dart';
import 'package:yoin/data/model/model.dart';

import '../data/applemusic/apple_music_fixtures.dart' as fx;

/// Apple Music's API in memory, for one made-up album: the storefront "jp" with
/// catalogue album [album] and its [songs], and a library that holds
/// [inLibrary] of them in library album `l.night`. A whole-album add is
/// accepted with 202 and is there after [landsAfterLooks] more looks (null:
/// never). Nothing here reaches Apple.
final class FakeAppleAlbums {
  FakeAppleAlbums({
    this.songs = const ['11', '12', '13'],
    this.titles = const {},
    this.unreleased = const {},
    Set<String> inLibrary = const {},
    this.landsAfterLooks = 1,
  }) : inLibrary = {...inLibrary};

  static final album = MediaId(MediaId.providerAppleMusic, '900');
  static final libraryAlbum = MediaId(MediaId.providerAppleMusic, 'library:l.night');
  static MediaId song(String id) => MediaId(MediaId.providerAppleMusic, id);

  final List<String> songs;
  final Map<String, String> titles;

  /// Songs Apple lists and doesn't offer yet.
  final Set<String> unreleased;
  final Set<String> inLibrary;
  int? landsAfterLooks;

  /// What Apple answers an add with.
  int addStatus = 202;

  /// Reads of the album in the library fail.
  bool offline = false;

  /// The same, from the next add on.
  bool offlineAfterAdd = false;

  /// The library album stands for no catalogue album (an import).
  bool imported = false;

  /// Adds, and looks at the album in the library, wait for these.
  Completer<void>? addGate;
  Completer<void>? lookGate;

  final posts = <Uri>[];
  int looks = 0;
  int? _looksSinceAdd;

  static const _token = 'https://token.example.com/token';
  static final _devToken = fx.fakeDeveloperToken(exp: DateTime.now().millisecondsSinceEpoch ~/ 1000 + 36000);

  /// A source of an account that isn't anyone's.
  AppleMusicSource source() => AppleMusicSource(
    const AppleMusicCredentials(endpoint: _token, musicUserToken: 'test-music-user-token'),
    client: MockClient(_answer),
    nameRegion: () async => AppleMusicNameRegion.off,
  );

  static http.Response _json(Object body, [int status = 200]) => http.Response(
    body is String ? body : jsonEncode(body),
    status,
    headers: {'content-type': 'application/json; charset=utf-8'},
  );

  static http.Response _data(List<Object?> data) => _json({'data': data});

  Future<http.Response> _answer(http.Request request) async {
    if (request.url.toString() == _token) return _json({'developerToken': _devToken});
    final path = request.url.path;
    if (request.method == 'POST') {
      posts.add(request.url);
      await addGate?.future;
      if (addStatus == 202) _looksSinceAdd = 0;
      if (offlineAfterAdd) offline = true;
      return http.Response('', addStatus);
    }
    switch (path) {
      case '/v1/me/storefront':
        return _json(fx.storefront);
      case '/v1/catalog/jp/albums/900/library':
        looks++;
        // What the library holds as it is asked.
        if (_looksSinceAdd case final since? when landsAfterLooks != null) {
          if (since >= landsAfterLooks!) {
            inLibrary.addAll(songs.where((s) => !unreleased.contains(s)));
            _looksSinceAdd = null;
          } else {
            _looksSinceAdd = since + 1;
          }
        }
        final there = inLibrary.isNotEmpty;
        final down = offline;
        await lookGate?.future;
        if (down) return _json('{}', 400);
        return there ? _data([{'id': 'l.night', 'type': 'library-albums'}]) : _json(fx.appleNotFound, 404);
      case '/v1/catalog/jp/albums/900':
        return _data([_catalogAlbum(request.url.queryParameters)]);
      case '/v1/me/library/albums/l.night/tracks':
        return _data(_librarySongs());
      case '/v1/me/library/albums/l.night/catalog':
        return _data(_match());
      case '/v1/me/library/albums/l.night':
        return _data([_libraryAlbum()]);
      case '/v1/me/library/albums' || '/v1/me/library/recently-added':
        return _data([if (inLibrary.isNotEmpty) _libraryAlbum()]);
      case '/v1/me/library/songs':
        return _data(_librarySongs());
    }
    return path.startsWith('/v1/me/') ? _data(const []) : _json(fx.appleNotFound, 404);
  }

  Map<String, Object?> _catalogAlbum(Map<String, String> query) => {
    'id': '900',
    'type': 'albums',
    'attributes': {
      'name': 'Night Ferry',
      'artistName': 'Glass Orchard',
      'trackCount': songs.length,
      'releaseDate': '2024-05-17',
    },
    'relationships': {
      'artists': {
        'data': [
          {'id': '500', 'type': 'artists', 'attributes': {'name': 'Glass Orchard'}},
        ],
      },
      'tracks': {
        'data': [for (final (i, id) in songs.indexed) _song(id, i + 1)],
      },
    },
  };

  Map<String, Object?> _song(String id, int number) => {
    'id': id,
    'type': 'songs',
    'attributes': {
      'name': titles[id] ?? 'Song $id',
      'artistName': 'Glass Orchard',
      'albumName': 'Night Ferry',
      'trackNumber': number,
      'durationInMillis': 201000,
      'url': 'https://music.apple.com/jp/song/$id',
      if (!unreleased.contains(id)) 'playParams': {'id': id, 'kind': 'song'},
    },
    'relationships': {
      'albums': {
        'data': [
          {'id': '900', 'type': 'albums'},
        ],
      },
      'artists': {
        'data': [
          {'id': '500', 'type': 'artists'},
        ],
      },
    },
  };

  List<Object?> _match() => [
    if (!imported) {'id': '900', 'type': 'albums'},
  ];

  Map<String, Object?> _libraryAlbum() => {
    'id': 'l.night',
    'type': 'library-albums',
    'attributes': {'name': 'Night Ferry', 'artistName': 'Glass Orchard', 'trackCount': inLibrary.length},
    'relationships': {
      'catalog': {'data': _match()},
    },
  };

  List<Object?> _librarySongs() => [
    for (final id in songs)
      if (inLibrary.contains(id)) fx.librarySong('i.$id', playParamsCatalogId: imported ? null : id),
  ];
}
