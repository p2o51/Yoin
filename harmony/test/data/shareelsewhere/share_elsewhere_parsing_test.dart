// The searcher's readers and song.link's client (Android ShareElsewhereParsingTest, DeezerTest): QQ Music, NetEase,
// Apple Music's catalog, Deezer's search and quota, song.link's API, its page data, its retirement after a 401, and 429.
import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:yoin/data/openin/music_link.dart';
import 'package:yoin/data/openin/music_link_metadata.dart';
import 'package:yoin/data/openin/music_link_resolver.dart';
import 'package:yoin/data/shareelsewhere/aggregate_link_client.dart';
import 'package:yoin/data/shareelsewhere/share_elsewhere_matcher.dart';
import 'package:yoin/data/shareelsewhere/share_elsewhere_models.dart';
import 'package:yoin/data/shareelsewhere/share_elsewhere_searcher.dart';

Map<String, dynamic> _json(String text) => jsonDecode(text) as Map<String, dynamic>;

final class _NoLookup implements MusicLinkLookup {
  @override
  Future<MusicLink?> resolve(MusicLink link) async => link;
  @override
  Future<MusicLinkMetadata?> metadata(MusicLink link) async => null;
}

const _detour = ShareSubject(
  kind: ShareKind.track,
  title: 'Detour',
  artist: 'Kim Petras',
  durationSec: 156,
  isrc: 'QM7282619952',
  sourceService: MusicLinkService.spotify,
);

const _trackJson = '''{"data":[
  {"id":4034974241,"title":"Detour","isrc":"QM7282619952","link":"https://www.deezer.com/track/4034974241",
   "duration":156,"explicit_lyrics":true,"artist":{"name":"Kim Petras"},
   "album":{"title":"Detour","cover_medium":"https://cdn-images.dzcdn.net/images/cover/x/250x250.jpg"}},
  {"id":2,"title":"Detour (Live)","isrc":"QM7282619999","link":"https://www.deezer.com/track/2",
   "duration":170,"artist":{"name":"Kim Petras"},"album":{"title":"Live"}}
],"total":2}''';

NetworkShareElsewhereSearcher _searcher(http.Client client) => NetworkShareElsewhereSearcher(
  client: client,
  lookup: _NoLookup(),
  storefront: 'jp',
  deezerBase: 'https://deezer.test/',
);

void main() {
  test('should_readSongs_when_qqSearchAnswers', () {
    final root = _json(
      '{"code":0,"data":{"song":{"list":[{"mid":"003WFMXk4O5ywc","title":"夜に駆ける (向夜晚奔去)","name":"夜に駆ける",'
      '"interval":261,"singer":[{"name":"YOASOBI"}],"album":{"mid":"002k2G8Z0j3wcO","title":"夜に駆ける"}}]}}}',
    );
    final song = NetworkShareElsewhereSearcher.parseQq(root, ShareKind.track).single;
    expect(song.title, '夜に駆ける (向夜晚奔去)');
    expect(song.artist, 'YOASOBI');
    expect(song.durationSec, 261);
    expect(song.url, 'https://y.qq.com/n/ryqq/songDetail/003WFMXk4O5ywc');
    expect(song.artworkUrl, 'https://y.gtimg.cn/music/photo_new/T002R300x300M000002k2G8Z0j3wcO.jpg');
  });

  test('should_readAlbumsAndSingers_when_qqSearchAnswers', () {
    final albums = _json(
      '{"data":{"album":{"list":[{"albumMID":"000ogWqe3MoI5y","albumName":"THE BOOK","singerName":"YOASOBI",'
      '"publicTime":"2021-01-06","song_count":9}]}}}',
    );
    final album = NetworkShareElsewhereSearcher.parseQq(albums, ShareKind.album).single;
    expect(album.year, 2021);
    expect(album.trackCount, 9);
    expect(album.url, 'https://y.qq.com/n/ryqq/albumDetail/000ogWqe3MoI5y');
    final singers = _json('{"data":{"singer":{"list":[{"singerMID":"001Erp1x1jDOoQ","singerName":"YOASOBI"}]}}}');
    expect(NetworkShareElsewhereSearcher.parseQq(singers, ShareKind.artist).single.url, 'https://y.qq.com/n/ryqq/singer/001Erp1x1jDOoQ');
  });

  group('QQ Music routes', () {
    const list = '{"song":{"list":[{"mid":"m1","title":"Detour","singer":[{"name":"Kim Petras"}]}]}}';
    http.Response web() => http.Response('{"code":0,"data":$list}', 200);
    http.Response gateway() => http.Response('{"code":0,"req_1":{"code":0,"data":{"body":$list}}}', 200);
    late List<String> asked;
    setUp(() {
      asked = [];
      NetworkShareElsewhereSearcher.forgetQqRoutes();
    });
    Future<List<ShareCandidate>> run(Map<String, http.Response Function()> answers) => _searcher(
      MockClient((request) async {
        asked.add('${request.method} ${request.url.host}');
        if (request.method == 'POST') {
          final req = (jsonDecode(request.body) as Map)['req_1'] as Map;
          expect(req['method'], 'DoSearchForQQMusicDesktop');
          expect((req['param'] as Map)['query'], 'Detour');
        }
        return (answers[request.url.host] ?? () => http.Response('', 500))();
      }),
    ).search(MusicLinkService.qqMusic, _detour, 'Detour');

    test('should_tryTheNextRoute_when_oneFailsOrSendsNoList', () async {
      final found = await run({'shc.y.qq.com': () => http.Response('{"code":0,"data":{}}', 200), 'u.y.qq.com': gateway});
      expect(found.single.url, 'https://y.qq.com/n/ryqq/songDetail/m1');
      expect(asked, ['GET c.y.qq.com', 'GET shc.y.qq.com', 'POST u.y.qq.com']);
      asked.clear();
      await run({'u.y.qq.com': gateway});
      expect(asked, ['POST u.y.qq.com'], reason: 'the route that answered goes first');
    });

    test('should_stopThere_when_aRouteAnswersWithNothingFound', () async {
      expect(await run({'c.y.qq.com': () => http.Response('{"code":0,"data":{"song":{"list":[]}}}', 200)}), isEmpty);
      expect(asked, ['GET c.y.qq.com']);
    });

    test('should_failAsRateLimited_when_everyRouteFailsAndOneAskedUsToWait', () async {
      await expectLater(run({'c.y.qq.com': () => http.Response('', 429)}), throwsA(isA<ShareRateLimitedException>()));
      expect(asked, hasLength(4));
      asked.clear();
      expect(await run({'c.y.qq.com': web}), hasLength(1));
    });

    test('should_refuseTheAnswer_when_theGatewayCodeIsNotZero', () {
      expect(
        NetworkShareElsewhereSearcher.parseQqGateway(_json('{"code":0,"req_1":{"code":2001,"data":{"body":$list}}}'), ShareKind.track),
        isNull,
      );
    });
  });

  test('should_readSongs_when_netEaseCloudSearchAnswers', () {
    final root = _json(
      '{"result":{"songs":[{"id":1409311773,"name":"夜に駆ける","ar":[{"name":"YOASOBI"}],'
      '"al":{"name":"夜に駆ける","picUrl":"http://p1.music.126.net/x.jpg"},"dt":261013}]},"code":200}',
    );
    final song = NetworkShareElsewhereSearcher.parseNetEase(root, ShareKind.track).single;
    expect(song.url, 'https://music.163.com/song?id=1409311773');
    expect(song.durationSec, 261);
    expect(song.artworkUrl, 'https://p1.music.126.net/x.jpg?param=300y300');
  });

  test('should_readNothing_when_netEaseAnswersWithoutResult', () {
    expect(NetworkShareElsewhereSearcher.parseNetEase(_json('{"code":-462}'), ShareKind.track), isEmpty);
  });

  test('should_readAppleCatalogAlbumsAndSongs', () {
    final page = _json(
      '{"results":{"albums":{"data":[{"id":"1","attributes":{"name":"THE BOOK","artistName":"YOASOBI",'
      '"url":"https://music.apple.com/jp/album/the-book/1","releaseDate":"2021-01-06","trackCount":9,'
      '"artwork":{"url":"https://is1/{w}x{h}bb.{f}"}}}]}}}',
    );
    final album = NetworkShareElsewhereSearcher.parseAppleCatalog(page, 'albums', ShareKind.album).single;
    expect(album.url, 'https://music.apple.com/jp/album/the-book/1');
    expect(album.artworkUrl, 'https://is1/300x300bb.jpg');
    expect(album.year, 2021);
    final songs = jsonDecode(
      '[{"id":"1544390460","attributes":{"name":"夜に駆ける","artistName":"YOASOBI","albumName":"THE BOOK",'
      '"durationInMillis":261013,"isrc":"JPP301900716","contentRating":"explicit"}}]',
    );
    final song = NetworkShareElsewhereSearcher.parseAppleSongs(songs, 'jp').single;
    expect(song.url, 'https://music.apple.com/jp/song/1544390460');
    expect(song.durationSec, 261);
    expect(song.isrc, 'JPP301900716');
    expect(song.explicit, isTrue);
  });

  test('should_readSongLinkApiAnswer', () {
    final links = OdesliHttpClient.parseApi(
      '{"pageUrl":"https://song.link/s/3dPt","linksByPlatform":{"tidal":{"url":"https://listen.tidal.com/track/1"},'
      '"amazonMusic":{"url":"https://music.amazon.com/albums/B0?trackAsin=B1"}}}',
    )!;
    expect(links.pageUrl, 'https://song.link/s/3dPt');
    expect(links.urlFor(MusicLinkService.tidal), 'https://listen.tidal.com/track/1');
    expect(links.urlFor(MusicLinkService.qqMusic), isNull);
  });

  test('should_readSongLinkPageData', () {
    const html =
        '<html><head></head><body><script id="__NEXT_DATA__" type="application/json">{"props":{"pageProps":{"pageData":\n'
        '{"pageUrl":"https://song.link/s/3dPt","entityData":{"isrc":"JPP301900716"},"sections":[{"sectionId":"art"},\n'
        '{"links":[{"platform":"spotify","url":"https://open.spotify.com/track/3dPt"},{"platform":"appleMusic"},\n'
        '{"platform":"tidal","url":"https://listen.tidal.com/track/1"}]}]}}}}</script></body></html>';
    final links = OdesliHttpClient.parsePage(html)!;
    expect(links.pageUrl, 'https://song.link/s/3dPt');
    expect(links.platforms.keys.toSet(), {'spotify', 'tidal'});
    expect(links.isrc, 'JPP301900716');
  });

  test('should_fallBackToPage_when_apiIsRetired', () async {
    final requests = <Uri>[];
    final answers = [
      http.Response('{"statusCode":401,"code":"PUBLIC_API_ACCESS_DEPRECATED"}', 401),
      http.Response(
        '<script id="__NEXT_DATA__" type="application/json">{"props":{"pageProps":{"pageData":{"pageUrl":"https://song.link/s/x",'
        '"sections":[{"links":[{"platform":"tidal","url":"https://listen.tidal.com/track/1"}]}]}}}}</script>',
        200,
      ),
      http.Response(
        '<script id="__NEXT_DATA__" type="application/json">{"props":{"pageProps":{"pageData":{"pageUrl":"https://song.link/s/y"}}}}</script>',
        200,
      ),
    ];
    final client = OdesliHttpClient(
      MockClient((request) async {
        requests.add(request.url);
        return answers.removeAt(0);
      }),
      apiBase: 'https://api.test/v1-alpha.1/links',
      pageBase: 'https://page.test/',
    );
    final links = (await client.links('https://open.spotify.com/track/x', ShareKind.track, 'jp'))!;
    expect(links.pageUrl, 'https://song.link/s/x');
    expect(requests[0].queryParameters['userCountry'], 'JP');
    expect(requests[1].toString(), 'https://page.test/https://open.spotify.com/track/x');
    // Retired for the rest of the process: the next read goes straight to the page.
    expect((await client.links('https://open.spotify.com/track/y', ShareKind.track, 'jp'))!.pageUrl, 'https://song.link/s/y');
    expect(requests.length, 3);
  });

  test('should_throwRateLimited_when_songLinkAnswers429', () async {
    final client = OdesliHttpClient(MockClient((_) async => http.Response('', 429)), apiBase: 'https://api.test/links');
    await expectLater(
      client.links('https://open.spotify.com/track/x', ShareKind.track, 'jp'),
      throwsA(isA<AggregateRateLimitedException>()),
    );
  });

  test('should_encodeQueryAndShareText', () {
    expect(
      ShareElsewhereServices.webSearchUrl(MusicLinkService.appleMusic, '夜に駆ける YOASOBI', 'jp'),
      'https://music.apple.com/jp/search?term=%E5%A4%9C%E3%81%AB%E9%A7%86%E3%81%91%E3%82%8B%20YOASOBI',
    );
    expect(ShareElsewhereServices.shareText('夜に駆ける', 'YOASOBI', 'https://x'), '夜に駆ける — YOASOBI\nhttps://x');
    expect(ShareElsewhereServices.shareText('夜に駆ける', 'YOASOBI', null), '夜に駆ける — YOASOBI');
  });

  test('should_searchBareTitleAndLeadArtist_when_defaultQuery', () {
    expect(
      const ShareSubject(kind: ShareKind.track, title: 'Song (feat. B) - Remastered 2011', artist: 'A, B').defaultQuery,
      'Song A',
    );
    expect(const ShareSubject(kind: ShareKind.album, title: 'THE BOOK', artist: 'YOASOBI').defaultQuery, 'THE BOOK YOASOBI');
  });

  group('Deezer', () {
    test('should_searchDeezerByFieldsAndReadItsLinkAndIsrc', () async {
      final requests = <Uri>[];
      final found = await _searcher(
        MockClient((r) async {
          requests.add(r.url);
          return http.Response.bytes(utf8.encode(_trackJson), 200);
        }),
      ).search(MusicLinkService.deezer, _detour, _detour.defaultQuery);
      expect(requests.single.path, '/search');
      expect(requests.single.queryParameters['q'], 'artist:"Kim Petras" track:"Detour"');
      expect(found.first.url, 'https://www.deezer.com/track/4034974241');
      expect(found.first.isrc, 'QM7282619952');
      // Through the matcher, the same ISRC is 同版 and the live take another version.
      final ranked = ShareElsewhereMatcher.rank(_detour, found);
      expect(ranked.first.match, ShareMatch.sameRecording);
      expect(ranked.last.otherVersion, isTrue);
    });

    test('should_fallBackToPlainWords_when_fieldSearchFindsNothing', () async {
      final requests = <Uri>[];
      final answers = ['{"data":[],"total":0}', _trackJson];
      final found = await _searcher(
        MockClient((r) async {
          requests.add(r.url);
          return http.Response.bytes(utf8.encode(answers.removeAt(0)), 200);
        }),
      ).search(MusicLinkService.deezer, _detour, _detour.defaultQuery);
      expect(requests[1].queryParameters['q'], _detour.defaultQuery);
      expect(found.length, 2);
    });

    test('should_searchAlbumsAndArtistsOnTheirOwnEndpoints', () async {
      final requests = <Uri>[];
      final answers = [
        '{"data":[{"title":"THE BOOK","link":"https://www.deezer.com/album/189054902","nb_tracks":9,'
            '"cover_medium":"https://c/250.jpg","artist":{"name":"YOASOBI"}}]}',
        '{"data":[{"name":"YOASOBI","link":"https://www.deezer.com/artist/108153772","picture_medium":"https://p/250.jpg"}]}',
      ];
      final s = _searcher(
        MockClient((r) async {
          requests.add(r.url);
          return http.Response(answers.removeAt(0), 200);
        }),
      );
      final album = (await s.search(
        MusicLinkService.deezer,
        const ShareSubject(kind: ShareKind.album, title: 'THE BOOK', artist: 'YOASOBI'),
        'THE BOOK YOASOBI',
      )).single;
      expect(requests[0].path, '/search/album');
      expect(album.trackCount, 9);
      expect(album.artist, 'YOASOBI');
      final artist = (await s.search(
        MusicLinkService.deezer,
        const ShareSubject(kind: ShareKind.artist, title: 'YOASOBI'),
        'YOASOBI',
      )).single;
      expect(requests[1].path, '/search/artist');
      expect(artist.url, 'https://www.deezer.com/artist/108153772');
    });

    test('should_reportRateLimit_when_deezerAnswersQuotaError', () {
      expect(
        () => NetworkShareElsewhereSearcher.parseDeezer(
          _json('{"error":{"type":"Exception","message":"Quota limit exceeded","code":4}}'),
          ShareKind.track,
        ),
        throwsA(isA<ShareRateLimitedException>()),
      );
    });

    test('should_placeDeezerAfterTheSearchableServices_andFirst_whenAFriendsApp', () {
      final all = MusicLinkService.values.toSet();
      expect(ShareElsewhereServices.forSubject(_detour, all), [
        MusicLinkService.appleMusic,
        MusicLinkService.qqMusic,
        MusicLinkService.netEaseMusic,
        MusicLinkService.deezer,
        MusicLinkService.tidal,
        MusicLinkService.amazonMusic,
        MusicLinkService.qobuz,
        MusicLinkService.lineMusic,
      ]);
      expect(ShareElsewhereServices.forSubject(_detour, all, [MusicLinkService.deezer]).first, MusicLinkService.deezer);
      expect(AggregateLinks.platformKey(MusicLinkService.deezer), 'deezer');
    });
  });

  test('should_neverSearchSpotify_when_onHarmonyOS', () {
    final s = _searcher(MockClient((_) async => http.Response('{}', 200)));
    expect(s.canSearch(MusicLinkService.spotify, ShareKind.track), isFalse);
    // No Apple Music account here: no developer token, no catalog search.
    expect(s.canSearch(MusicLinkService.appleMusic, ShareKind.track), isFalse);
    expect(s.canSearch(MusicLinkService.deezer, ShareKind.track), isTrue);
  });
}
