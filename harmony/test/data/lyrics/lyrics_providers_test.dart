import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:yoin/data/lyrics/lrc_parser.dart';
import 'package:yoin/data/lyrics/lrclib_provider.dart';
import 'package:yoin/data/lyrics/lyric_provider.dart';
import 'package:yoin/data/lyrics/lyrics_registry.dart';
import 'package:yoin/data/lyrics/lyrics_search.dart';
import 'package:yoin/data/lyrics/netease_provider.dart';
import 'package:yoin/data/lyrics/qq_provider.dart';
import 'package:yoin/data/model/model.dart';

http.Response _json(Object body, {int status = 200}) =>
    http.Response.bytes(utf8.encode(jsonEncode(body)), status, headers: {'content-type': 'application/json'});

void main() {
  group('LrcParser', () {
    test('should_parseStampsAndSort_when_lrc', () {
      final lyrics = LrcParser.parse('[ti:Song]\n[00:05.50]second\n[00:01.2]first\n[01:02.345]third') as SyncedLyrics;
      expect(lyrics.lines.map((l) => (l.startMs, l.text)).toList(), [
        (1200, 'first'),
        (5500, 'second'),
        (62345, 'third'),
      ]);
    });

    test('should_expandEachStamp_when_lineHasSeveral', () {
      final lyrics = LrcParser.parse('[00:01.00][00:10.00]chorus') as SyncedLyrics;
      expect(lyrics.lines.map((l) => l.startMs), [1000, 10000]);
    });

    test('should_keepPlainText_when_noStamps', () {
      final lyrics = LrcParser.parse('  just words\nmore words  ');
      expect(lyrics, isA<UnsyncedLyrics>());
      expect((lyrics as UnsyncedLyrics).text, 'just words\nmore words');
    });

    test('should_writeAndroidTimestamp_when_formatting', () {
      expect(LrcParser.timestamp(62345), '[01:02.34]');
      expect(LrcParser.timestamp(-5), '[00:00.00]');
    });
  });

  test('should_unescapeAndCollapse_when_normalizing', () {
    expect(normalizeLyric(' a &amp; b\r\n\r\n\nc &#39;d&#39; '), "a & b\nc 'd'");
  });

  group('LrclibLyricsProvider', () {
    test('should_listMatchesInOrder_when_searching', () async {
      late Uri asked;
      final provider = LrclibLyricsProvider(
        client: MockClient((request) async {
          asked = request.url;
          return _json([
            {'id': 7, 'trackName': 'Viva La Vida', 'artistName': 'Coldplay'},
            {'id': 8, 'trackName': 'Viva La Vida (Live)', 'artistName': 'Coldplay'},
            {'id': 9, 'trackName': 'Other', 'artistName': 'X'},
            {'id': 10, 'trackName': 'Extra', 'artistName': 'Y'},
          ]);
        }),
      );
      final matches = await provider.searchMultiple('Viva La Vida Coldplay', '', limit: 3);
      expect(asked.path, '/api/search');
      expect(asked.queryParameters, {'q': 'Viva La Vida Coldplay'}, reason: 'the artist is no part of the title');
      expect(matches.map((m) => m.songId), ['7', '8', '9']);
      expect(matches.first, const SongMatch(songId: '7', title: 'Viva La Vida', artist: 'Coldplay'));

      // The automatic match knows the title from the artist and says so.
      expect((await provider.search('Viva La Vida', 'Coldplay'))?.songId, '7');
      expect(asked.queryParameters, {'track_name': 'Viva La Vida', 'artist_name': 'Coldplay'});
    });

    test('should_fail_when_anErrorObjectComesInsteadOfTheList', () async {
      final provider = LrclibLyricsProvider(client: MockClient((_) async => _json({'code': 500, 'name': 'Error'})));
      await expectLater(provider.searchSongs('a', ''), throwsA(isA<LrclibUnavailableException>()));
    });

    test('should_preferSynced_when_fetching', () async {
      final provider = LrclibLyricsProvider(
        client: MockClient((_) async => _json({'syncedLyrics': '[00:01.00]hi', 'plainLyrics': 'hi'})),
      );
      expect(await provider.fetchLyric('7'), '[00:01.00]hi');
    });

    test('should_fallBackToPlain_when_noSynced', () async {
      final provider = LrclibLyricsProvider(
        client: MockClient((_) async => _json({'syncedLyrics': null, 'plainLyrics': 'plain words'})),
      );
      expect(await provider.fetchLyric('7'), 'plain words');
    });

    test('should_failOnlyTheManualSearch_when_serverFails', () async {
      final provider = LrclibLyricsProvider(client: MockClient((_) async => http.Response('nope', 500)));
      await expectLater(provider.searchMultiple('a', ''), throwsA(isA<LrclibUnavailableException>()));
      expect(await provider.search('a', 'b'), isNull);
      expect(await provider.fetchLyric('1'), isNull);
    });
  });

  group('NetEaseLyricsProvider', () {
    test('should_readCloudsearch_when_searching', () async {
      late http.Request asked;
      final provider = NetEaseLyricsProvider(
        client: MockClient((request) async {
          asked = request;
          return _json({
            'result': {
              'songs': [
                {
                  'id': 3986017,
                  'name': 'Viva La Vida',
                  'ar': [
                    {'name': 'Coldplay'},
                  ],
                },
                {'name': 'no id'},
              ],
            },
          });
        }),
      );
      final matches = await provider.searchMultiple('Viva La Vida Coldplay', '');
      expect(asked.method, 'POST');
      expect(asked.url.toString(), 'https://music.163.com/api/cloudsearch/pc');
      expect(asked.headers['Referer'], 'https://music.163.com/');
      expect(asked.headers['User-Agent'], startsWith('Mozilla/5.0'));
      expect(asked.bodyFields, {'s': 'Viva La Vida Coldplay ', 'type': '1', 'limit': '3', 'offset': '0'});
      expect(matches, [const SongMatch(songId: '3986017', title: 'Viva La Vida', artist: 'Coldplay')]);
    });

    test('should_returnLrc_when_fetching', () async {
      final provider = NetEaseLyricsProvider(
        client: MockClient(
          (_) async => _json({
            'lrc': {'lyric': '[00:01.00]line'},
            'tlyric': {'lyric': '[00:01.00]行'},
          }),
        ),
      );
      expect(await provider.fetchLyric('1'), '[00:01.00]line');
    });

    // Live music.163.com answers recorded 2026-12-15 (YOI-87), the same files as
    // Android's src/test/resources/lyrics/netease/: songs trimmed to the fields
    // read, lyric bodies cut to their opening lines.
    String fixture(String name) => File('test/data/lyrics/fixtures/netease/$name').readAsStringSync();
    http.Response raw(String body) =>
        http.Response.bytes(utf8.encode(body), 200, headers: {'content-type': 'application/json'});

    test('should_pickOriginal_when_cloudsearchPcAnswers', () async {
      final provider = NetEaseLyricsProvider(
        client: MockClient((_) async => raw(fixture('cloudsearch_pc_shape_of_you.json'))),
      );
      expect(
        await provider.search('Shape of You', 'Ed Sheeran', durationMs: 233713),
        const SongMatch(songId: '451703096', title: 'Shape of You', artist: 'Ed Sheeran'),
      );
    });

    test('should_pickStudioSong_when_liveAndCantoneseVersionsAnswerToo', () async {
      final provider = NetEaseLyricsProvider(
        client: MockClient((_) async => raw(fixture('cloudsearch_pc_jiangnan.json'))),
      );
      expect((await provider.search('江南', '林俊杰', durationMs: 267000))?.songId, '108914');
    });

    test('should_returnLyricAndTranslation_when_songLyricAnswers', () async {
      late http.Request asked;
      final provider = NetEaseLyricsProvider(
        client: MockClient((request) async {
          asked = request;
          return raw(fixture('lyric_shape_of_you.json'));
        }),
      );
      final payload = await provider.fetchLyricWithTranslation('451703096');
      expect(asked.method, 'GET');
      expect(asked.url.path, '/api/song/lyric');
      expect(asked.url.queryParameters, {'id': '451703096', 'lv': '1', 'tv': '1'});
      expect(asked.headers['Referer'], 'https://music.163.com/');
      expect(payload!.lyric.split('\n').first, '[00:00.000] 制作人 : Steve Mac');
      expect(payload.lyric, contains("[00:09.480]The club isn't the best place to find a lover"));
      expect(payload.translatedLyric!.split('\n').first, '[00:09.480]夜店不是寻找情人的好地方');
    });

    test('should_returnNoTranslation_when_tlyricIsEmpty', () async {
      final provider = NetEaseLyricsProvider(client: MockClient((_) async => raw(fixture('lyric_jiangnan.json'))));
      final payload = await provider.fetchLyricWithTranslation('108914');
      expect(payload!.lyric, startsWith('[00:00.000] 作词 : 林秋离\n'));
      expect(payload.translatedLyric, isNull);
    });

    test('should_returnNothing_when_songIsPureMusic', () async {
      // `pureMusic: true` with an empty `lrc`: the next provider gets its turn, as before.
      final provider = NetEaseLyricsProvider(client: MockClient((_) async => raw(fixture('lyric_pure_music.json'))));
      expect(await provider.fetchLyricWithTranslation('22829932'), isNull);
    });

    test('should_failOnlyTheManualSearch_when_requestsFail', () async {
      // The disabled Vercel proxy's answer (YOI-87), now from any host.
      final provider = NetEaseLyricsProvider(client: MockClient((_) async => http.Response('Payment required', 402)));
      await expectLater(provider.searchMultiple('a', 'b'), throwsA(isA<NetEaseUnavailableException>()));
      expect(await provider.search('a', 'b'), isNull);
      expect(await provider.fetchLyricWithTranslation('1'), isNull);
    });

    // What a request NetEase turns down looks like: HTTP 200, the refusal only in the body.
    test('should_fail_when_theBodyCarriesAnErrorCode', () async {
      NetEaseLyricsProvider answering(String body) => NetEaseLyricsProvider(client: MockClient((_) async => raw(body)));
      for (final body in ['{"code":-460,"msg":"Cheating"}', '{"result":{"songs":[]},"code":400}']) {
        await expectLater(
          answering(body).searchSongs('a', ''),
          throwsA(isA<NetEaseUnavailableException>()),
          reason: body,
        );
        expect(await answering(body).search('a', 'b'), isNull, reason: 'an automatic search just moves on');
      }
      for (final body in ['{"result":{"songs":[]},"code":200}', '{"result":{},"code":200}']) {
        expect(await answering(body).searchSongs('a', ''), isEmpty, reason: body);
      }
    });

    test('should_convertWordTimedJson_when_providerSendsIt', () {
      const raw = '{"t":61234,"c":[{"tx":"歌"},{"tx":"词"}]}\n[00:02.00]plain';
      expect(netEaseJsonLyricToLrc(raw), '[01:01.23]歌词\n[00:02.00]plain');
    });
  });

  group('LyricsSearch', () {
    test('should_searchEveryProviderWithQueryAsTitle_when_searching', () async {
      final a = _FakeProvider('netease', [const SongMatch(songId: '1', title: 'A', artist: 'x')]);
      final b = _FakeProvider('lrclib', const []);
      final search = LyricsSearch(providers: [a, b]);
      final sections = await search.search('  Song Artist ');
      expect(sections.map((s) => s.providerName), ['netease', 'lrclib']);
      expect(sections.first.matches.single.songId, '1');
      expect(a.lastTitle, 'Song Artist');
      expect(a.lastArtist, '');
      expect(a.lastLimit, LyricsSearch.perProvider);
    });

    test('should_leadWithTheOriginal_onlyWhile_theQueryIsTheSongsOwn', () async {
      Map<String, Object> hit(int id, String artist, String album) => {
        'id': id,
        'name': 'Yellow',
        'ar': [
          {'name': artist},
        ],
        'al': {'name': album},
        'dt': 267000,
      };
      final search = LyricsSearch(
        providers: [
          NetEaseLyricsProvider(
            client: MockClient(
              (_) async => _json({
                'result': {
                  'songs': [
                    hit(1, 'Cover Band', 'Covers'),
                    hit(2, 'Coldplay', 'Live 2003'),
                    hit(3, 'Coldplay', 'Parachutes'),
                  ],
                },
              }),
            ),
          ),
        ],
      );
      const song = LyricsSearchSong(title: ' Yellow', artist: 'Coldplay ', durationMs: 266773);
      Future<List<String>> ids(String query, LyricsSearchSong? song) async => [
        for (final m in (await search.search(query, song: song)).single.matches) m.songId,
      ];
      expect(song.query, 'Yellow Coldplay');
      expect(await ids(' Yellow Coldplay ', song), ['3', '2', '1']);
      expect(await ids('Yellow', song), ['1', '2', '3'], reason: 'typed text');
      expect(await ids('Yellow Coldplay', null), ['1', '2', '3']);
      const nameless = LyricsSearchSong(title: 'Yellow', artist: '');
      expect(await ids('Yellow', nameless), ['1', '2', '3'], reason: 'no artist to go by');
    });

    test('should_sayWhoFailed_when_sourcesCannotBeReached', () async {
      final down = MockClient((_) async => throw http.ClientException('offline'));
      final search = LyricsSearch(
        providers: [
          NetEaseLyricsProvider(client: down),
          LrclibLyricsProvider(client: down),
        ],
      );
      expect((await search.search('Yellow')).map((s) => s.errorMessage), [
        'NetEase is unavailable right now',
        'LRCLIB is unavailable right now',
      ]);
    });

    // shared/ LyricsRegistryTest: the original fifth, behind four covers.
    test('should_bringTheOriginalUp_when_coversFillTheFirstRows', () async {
      const artists = ['Cover Band 1', 'Cover Band 2', 'Cover Band 3', 'Cover Band 4', 'Coldplay'];
      final netEaseLimits = <String?>[];
      final client = MockClient((request) async {
        switch (request.url.host) {
          case 'c.y.qq.com':
            return _json({
              'code': 0,
              'data': {
                'song': {
                  'list': [
                    for (final (i, artist) in artists.indexed)
                      {
                        'id': i + 1,
                        'mid': 'm${i + 1}',
                        'title': 'Yellow',
                        'singer': [
                          {'name': artist},
                        ],
                        'interval': 267,
                      },
                  ],
                },
              },
            });
          case 'music.163.com':
            netEaseLimits.add(request.bodyFields['limit']);
            return _json({
              'result': {
                'songs': [
                  for (final (i, artist) in artists.indexed)
                    {
                      'id': i + 1,
                      'name': 'Yellow',
                      'ar': [
                        {'name': artist},
                      ],
                      'dt': 267000,
                    },
                ],
              },
            });
          case 'lrclib.net':
            return _json([
              for (final (i, artist) in artists.indexed)
                {'id': i + 1, 'trackName': 'Yellow', 'artistName': artist, 'duration': 267.0},
            ]);
          default:
            return http.Response('', 500);
        }
      });
      final search = LyricsSearch(
        providers: [
          QQLyricsProvider(client: client),
          NetEaseLyricsProvider(client: client),
          LrclibLyricsProvider(client: client),
        ],
      );
      const song = LyricsSearchSong(title: 'Yellow', artist: 'Coldplay', durationMs: 266773);
      Future<Map<String, List<String>>> ids(String query) async => {
        for (final s in await search.search(query, song: song)) s.providerName: [for (final m in s.matches) m.songId],
      };

      final own = await ids(song.query);
      final typed = await ids('Yellow');

      for (final source in ['qq', 'netease', 'lrclib']) {
        expect(own[source], ['5', '1', '2'], reason: source);
        expect(typed[source], ['1', '2', '3'], reason: "$source: typed text keeps the source's order");
      }
      expect(netEaseLimits, ['10', '3']);
    });

    // shared/ LyricsSearchOfflineTest; a Wi-Fi's sign-in page answers 200 too.
    test('should_tellNoAnswerFromNothingFound_when_searching', () async {
      LyricsSearch searchOver(Future<http.Response> Function(http.Request) answer) => LyricsSearch(
        providers: [
          NetEaseLyricsProvider(client: MockClient(answer)),
          LrclibLyricsProvider(client: MockClient(answer)),
        ],
      );
      final noAnswers = <String, Future<http.Response> Function(http.Request)>{
        'timeout': (_) async => throw TimeoutException('slow'),
        'HTTP error': (_) async => http.Response('', 503),
        'sign-in page': (_) async => http.Response('<html>Sign in</html>', 200),
        'broken JSON': (_) async => http.Response('{"result":', 200),
      };
      for (final MapEntry(:key, :value) in noAnswers.entries) {
        for (final section in await searchOver(value).search('Yellow')) {
          expect(section.errorMessage, isNotNull, reason: '${section.providerName}: $key');
          expect(section.matches, isEmpty);
        }
      }

      final nothing = searchOver(
        (request) async => _json(
          request.url.host == 'lrclib.net'
              ? const <Object>[]
              : {
                  'result': {'songs': <Object>[]},
                  'code': 200,
                },
        ),
      );
      for (final section in await nothing.search('Yellow')) {
        expect(section.errorMessage, isNull, reason: section.providerName);
        expect(section.matches, isEmpty);
      }
    });

    test('should_fetchNormalized_when_resultPicked', () async {
      final search = LyricsSearch(providers: [_FakeProvider('netease', const [], lyric: ' [00:01.00]a &amp; b ')]);
      final hit = await search.fetch('netease', '1');
      expect(hit?.lrc, '[00:01.00]a & b');
      expect(hit?.providerName, 'netease');
      expect(await search.fetch('qq', '1'), isNull);
    });
  });
}

class _FakeProvider extends LyricProvider {
  _FakeProvider(this.name, this.matches, {this.lyric});

  @override
  final String name;
  final List<SongMatch> matches;
  final String? lyric;
  String? lastTitle;
  String? lastArtist;
  int? lastLimit;

  @override
  Future<List<SongMatch>> searchMultiple(String title, String artist, {int limit = 3}) async {
    lastTitle = title;
    lastArtist = artist;
    lastLimit = limit;
    return matches;
  }

  @override
  Future<SongMatch?> search(String title, String artist, {int? durationMs}) async => matches.firstOrNull;

  @override
  Future<String?> fetchLyric(String songId) async => lyric;
}
