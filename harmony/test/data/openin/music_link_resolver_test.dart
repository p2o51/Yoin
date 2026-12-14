// Android MusicLinkResolverTest, against package:http's MockClient.
import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:yoin/data/openin/music_link.dart';
import 'package:yoin/data/openin/music_link_metadata.dart';
import 'package:yoin/data/openin/music_link_resolver.dart';

const _spotifyTrackPage = '''
<!DOCTYPE html><html lang="en"><head><meta charSet="utf-8"/>
<title>Mr. Brightside - Song, Lyrics, and Music Video by The Killers | Spotify</title>
<meta property="og:title" content="Mr. Brightside"/>
<meta property="og:description" content="The Killers · Hot Fuss · Song · 2004"/>
<meta property="og:type" content="music.song"/>
<meta property="og:image" content="https://i.scdn.co/image/ab67616d0000b2739c284a6855f4945dc5a3cd73"/>
<meta name="music:duration" content="222"/>
<meta name="music:musician_description" content="The Killers"/>
</head><body></body></html>''';

const _appleSong = '''
{"data":[{"id":"1499378615","type":"songs","attributes":{
"albumName":"After Hours","artistName":"The Weeknd","durationInMillis":361025,"isrc":"USUG12000586",
"name":"After Hours","artwork":{"url":"https://is1-ssl.mzstatic.com/image/thumb/x.jpg/{w}x{h}bb.jpg"}}}]}''';

void main() {
  late List<http.BaseRequest> requests;
  late List<http.StreamedResponse Function(http.BaseRequest)> answers;
  late MusicLinkResolver resolver;
  late List<List<String>> catalogReads;
  Map<String, dynamic>? Function(List<String>)? catalog;

  http.StreamedResponse text(String body, {int status = 200, Map<String, String> headers = const {}}) =>
      http.StreamedResponse(Stream.value(utf8.encode(body)), status, headers: headers);

  setUp(() {
    requests = [];
    answers = [];
    catalogReads = [];
    catalog = null;
    final client = MockClient.streaming((request, body) async {
      requests.add(request);
      if (answers.isEmpty) return text('', status: 404);
      return answers.removeAt(0)(request);
    });
    resolver = MusicLinkResolver(
      client: client,
      appleMusicCatalog: (segments) async {
        catalogReads.add(segments);
        final read = catalog;
        if (read == null) return null;
        final page = read(segments);
        if (page == null) throw StateError('404');
        return page;
      },
    );
  });

  test('should_readPublicSpotifyPage_withoutAnyIdentifier', () async {
    answers.add((_) => text(_spotifyTrackPage));
    final link = MusicLinkParser.parse('https://open.spotify.com/intl-de/track/3n3Ppam7vgaVa1iaRUc9Lp?si=abc')!;

    final metadata = await resolver.metadata(link);

    expect(
      metadata,
      const MusicLinkMetadata(
        kind: MusicLinkKind.track,
        title: 'Mr. Brightside',
        artist: 'The Killers',
        album: 'Hot Fuss',
        durationSec: 222,
        artworkUrl: 'https://i.scdn.co/image/ab67616d0000b2739c284a6855f4945dc5a3cd73',
      ),
    );
    final request = requests.single;
    // The canonical page: no si=, no intl- prefix, no cookie, no auth.
    expect(request.url.toString(), 'https://open.spotify.com/track/3n3Ppam7vgaVa1iaRUc9Lp');
    expect(request.headers['Accept-Language'], 'en');
    expect(request.headers['User-Agent'], MusicLinkResolver.browserUserAgent);
    expect(request.headers.containsKey('Cookie'), isFalse);
    expect(request.headers.containsKey('Authorization'), isFalse);
  });

  test('should_returnNull_when_spotifyPageFails', () async {
    answers.add((_) => text('', status: 404));
    expect(await resolver.metadata(MusicLinkParser.parse('spotify:track:3n3Ppam7vgaVa1iaRUc9Lp')!), isNull);
  });

  test('should_followShortLinkRedirect_toTheTrack', () async {
    answers.add(
      (_) => text(
        '',
        status: 307,
        headers: {'location': 'https://open.spotify.com/track/3n3Ppam7vgaVa1iaRUc9Lp?si=xyz&_branch_match_id=1'},
      ),
    );

    final followed = await resolver.resolve(MusicLinkParser.parse('https://spotify.link/ZbMi8QkTZDb')!);

    expect(followed?.kind, MusicLinkKind.track);
    expect(followed?.id, '3n3Ppam7vgaVa1iaRUc9Lp');
    // The first hop that names the track ends it, and it was followed by hand.
    expect(requests, hasLength(1));
    expect((requests.single as http.Request).followRedirects, isFalse);
  });

  test('should_readLandingPage_when_shortLinkAnswersWithHtml', () async {
    answers.add(
      (_) => text(
        '<html><head><meta property="og:url" content="https://open.spotify.com/album/4yP0hdKOZPNshxUOjY0cZj?si=1"/>'
        '</head><body><a href="https://spotify.link/ZbMi8QkTZDb">again</a></body></html>',
      ),
    );

    final followed = await resolver.resolve(MusicLinkParser.parse('https://spotify.link/ZbMi8QkTZDb')!);

    expect(followed?.kind, MusicLinkKind.album);
    expect(followed?.id, '4yP0hdKOZPNshxUOjY0cZj');
  });

  test('should_readAppleCatalog_withDeveloperTokenOnly', () async {
    catalog = (_) => jsonDecode(_appleSong) as Map<String, dynamic>;
    final link = MusicLinkParser.parse('https://music.apple.com/us/album/after-hours/1499378108?i=1499378615')!;

    final metadata = await resolver.metadata(link);

    expect(
      metadata,
      const MusicLinkMetadata(
        kind: MusicLinkKind.track,
        title: 'After Hours',
        artist: 'The Weeknd',
        album: 'After Hours',
        isrc: 'USUG12000586',
        durationSec: 361,
        artworkUrl: 'https://is1-ssl.mzstatic.com/image/thumb/x.jpg/600x600bb.jpg',
      ),
    );
    expect(catalogReads, [
      ['v1', 'catalog', 'us', 'songs', '1499378615'],
    ]);
    expect(requests, isEmpty);
  });

  test('should_tryTheDefaultStorefront_when_linksStorefrontLacksIt', () async {
    catalog = (segments) => segments[2] == 'us' ? jsonDecode(_appleSong) as Map<String, dynamic> : null;
    final link = MusicLinkParser.parse('https://music.apple.com/jp/album/x/1499378108?i=1499378615')!;

    expect((await resolver.metadata(link))?.title, 'After Hours');
    expect(catalogReads.map((s) => s[2]), ['jp', 'us']);
  });

  test('should_readNothing_when_noAppleMusicAccountNamesATokenService', () async {
    final link = MusicLinkParser.parse('https://music.apple.com/us/album/after-hours/1499378108')!;
    expect(await resolver.metadata(link), isNull);
    expect(requests, isEmpty);
  });

  test('should_useBrowserUaForTidal_and_crawlerUaForAmazonQobuzAndLine', () async {
    answers
      ..add((_) => text('<html><head><meta property="og:title" content="アイドル – YOASOBI"/><meta property="music:duration" content="213"/></head></html>'))
      ..add((_) => text('<html><head><title>Blinding Lights by The Weeknd on TIDAL</title><meta property="og:title" content="The Weeknd - Blinding Lights"/></head></html>'))
      ..add((_) => text('<meta property="og:title" content="Songs In The Key Of Life by Stevie Wonder is on Qobuz.com">'))
      ..add((_) => text('<meta property="og:title" content="YES or YES - TWICE">'));

    final amazon = await resolver.metadata(MusicLinkParser.parse('https://music.amazon.co.jp/tracks/B0C1477R5V')!);
    final tidal = await resolver.metadata(MusicLinkParser.parse('https://tidal.com/browse/track/251380837')!);
    final qobuz = await resolver.metadata(MusicLinkParser.parse('https://open.qobuz.com/album/0060253780968')!);
    final line = await resolver.metadata(MusicLinkParser.parse('https://music.line.me/webapp/track/mt000000002737776c')!);

    expect(amazon, const MusicLinkMetadata(kind: MusicLinkKind.track, title: 'アイドル', artist: 'YOASOBI', durationSec: 213));
    expect(tidal, const MusicLinkMetadata(kind: MusicLinkKind.track, title: 'Blinding Lights', artist: 'The Weeknd'));
    expect(qobuz?.artist, 'Stevie Wonder');
    expect(line?.title, 'YES or YES');
    expect(requests.map((r) => r.headers['User-Agent']), [
      'Twitterbot/1.0',
      MusicLinkResolver.browserUserAgent,
      'Twitterbot/1.0',
      'Twitterbot/1.0',
    ]);
    expect(requests[0].url.toString(), 'https://music.amazon.co.jp/tracks/B0C1477R5V');
    expect(requests[1].url.toString(), 'https://tidal.com/browse/track/251380837');
  });

  test('should_readQQMusicSongJson_usingMid', () async {
    answers.add(
      (_) => text('{"code":0,"data":[{"name":"晴天","singer":[{"name":"周杰伦"}],"album":{"name":"叶惠美"},"interval":269}]}'),
    );

    final metadata = await resolver.metadata(MusicLinkParser.parse('https://y.qq.com/n/ryqq/songDetail/0039MnYb0qxYhV')!);

    expect(
      metadata,
      const MusicLinkMetadata(kind: MusicLinkKind.track, title: '晴天', artist: '周杰伦', album: '叶惠美', durationSec: 269),
    );
    expect(requests.single.headers['Referer'], 'https://y.qq.com/');
    expect(
      requests.single.url.toString(),
      'https://c.y.qq.com/v8/fcg-bin/fcg_play_single_song.fcg?songmid=0039MnYb0qxYhV&tpl=yqq_song_detail&format=json',
    );
  });

  test('should_readNetEaseSongJson_usingReferer', () async {
    answers.add(
      (_) => text('{"code":200,"songs":[{"name":"晴天","artists":[{"name":"周杰伦"}],"album":{"name":"叶惠美"},"duration":269000}]}'),
    );

    final metadata = await resolver.metadata(MusicLinkParser.parse('https://music.163.com/#/song?id=186016')!);

    expect(
      metadata,
      const MusicLinkMetadata(kind: MusicLinkKind.track, title: '晴天', artist: '周杰伦', album: '叶惠美', durationSec: 269),
    );
    expect(requests.single.headers['Referer'], 'https://music.163.com/');
    expect(requests.single.url.path, '/api/song/detail/');
  });

  test('should_readDeezerApi_andFallBackToThePage_when_itAnswersAnError', () async {
    answers
      ..add(
        (_) => text(
          '{"id":4034974241,"title":"Espresso","isrc":"usum72401991","duration":175,'
          '"artist":{"name":"Sabrina Carpenter"},"album":{"title":"Espresso","cover_big":"https://cdn/x.jpg"}}',
        ),
      )
      ..add((_) => text('{"error":{"type":"DataException","message":"no data","code":800}}'))
      ..add((_) => text('<meta property="og:title" content="Short n\' Sweet">'));

    final track = await resolver.metadata(MusicLinkParser.parse('https://www.deezer.com/track/4034974241')!);
    final album = await resolver.metadata(MusicLinkParser.parse('https://www.deezer.com/fr/album/189054902')!);

    expect(
      track,
      const MusicLinkMetadata(
        kind: MusicLinkKind.track,
        title: 'Espresso',
        artist: 'Sabrina Carpenter',
        album: 'Espresso',
        isrc: 'USUM72401991',
        durationSec: 175,
        artworkUrl: 'https://cdn/x.jpg',
      ),
    );
    expect(requests[0].url.toString(), 'https://api.deezer.com/track/4034974241');
    expect(requests[0].headers['Referer'], 'https://www.deezer.com/');
    expect(album?.title, "Short n' Sweet");
    expect(requests[2].url.toString(), 'https://www.deezer.com/album/189054902');
    expect(requests[2].headers['User-Agent'], 'Twitterbot/1.0');
  });

  test('should_followShortLinkAcrossServices_when_locationMatchesTarget', () async {
    answers.add(
      (_) => text('', status: 302, headers: {'location': 'https://i.y.qq.com/v8/playsong.html?songmid=0039MnYb0qxYhV'}),
    );

    final resolved = await resolver.resolve(MusicLinkParser.parse('https://c6.y.qq.com/base/fcgi-bin/u?__=abc123')!);

    expect(resolved?.kind, MusicLinkKind.track);
    expect(resolved?.id, '0039MnYb0qxYhV');
  });

  test('should_rejectShortLinkRedirect_when_schemeIsHttpOrHostIsOutsideAllowlist', () async {
    answers
      ..add((_) => text('', status: 302, headers: {'location': 'http://127.0.0.1/internal'}))
      ..add((_) => text('', status: 302, headers: {'location': 'https://evil.example/bounce'}));
    final short = MusicLinkParser.parse('https://spotify.link/ZbMi8QkTZDb')!;

    expect(await resolver.resolve(short), isNull);
    expect(await resolver.resolve(short), isNull);
    expect(requests, hasLength(2));
  });

  test('should_giveUp_when_aReadTakesTooLong', () async {
    final slow = MusicLinkResolver(
      client: MockClient((_) => Future.delayed(const Duration(seconds: 1), () => http.Response('', 200))),
      timeout: const Duration(milliseconds: 20),
    );
    expect(await slow.metadata(MusicLinkParser.parse('https://tidal.com/browse/track/251380837')!), isNull);
  });
}
