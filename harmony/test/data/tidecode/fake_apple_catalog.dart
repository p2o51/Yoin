/// Apple Music's public catalogue answered in the process (Android FakeAppleCatalog.kt): [answer] by URL, null for a
/// 404; every request in [asked].
library;

import 'dart:convert';

import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:yoin/data/applemusic/apple_music_api.dart';

final class FakeAppleCatalog {
  FakeAppleCatalog(this.answer);

  Map<String, Object?>? Function(Uri url) answer;
  final asked = <Uri>[];
  var offline = false;

  /// Answered to everything instead of [answer].
  int? status;

  late final api = AppleMusicApi(
    developerToken: () async => 'dev-token',
    musicUserToken: () => throw StateError("the listener's token is never asked for"),
    client: MockClient((request) async {
      asked.add(request.url);
      if (offline) throw http.ClientException('offline');
      final body = status == null ? answer(request.url) : null;
      return http.Response.bytes(
        utf8.encode(jsonEncode(body ?? const <String, Object?>{})),
        status ?? (body == null ? 404 : 200),
      );
    }),
  );

  List<String> get stores => [for (final url in asked) url.pathSegments[2]];

  static Map<String, Object?> song(
    String id,
    String name,
    String artist,
    int seconds, {
    String album = 'Tidewater',
    String? isrc,
    String? released,
  }) => {
    'id': id,
    'type': 'songs',
    'attributes': {
      'name': name,
      'artistName': artist,
      'albumName': album,
      'durationInMillis': seconds * 1000,
      'isrc': ?isrc,
      'releaseDate': ?released,
      'url': 'https://music.apple.com/x',
      'playParams': {'id': id},
      'artwork': {'url': 'https://art.example/{w}x{h}.{f}'},
    },
  };

  static Map<String, Object?> album(String id, String name, String artist) => {
    'id': id,
    'type': 'albums',
    'attributes': {'name': name, 'artistName': artist},
  };

  static Map<String, Object?> data([List<Map<String, Object?>> items = const []]) => {'data': items};

  static Map<String, Object?> found(List<Map<String, Object?>> songs) => {
    'results': {
      'songs': {'data': songs},
    },
  };

  static const Map<String, Object?> nothing = {'results': <String, Object?>{}};
}
