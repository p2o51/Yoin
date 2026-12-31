// What a read tide code opens (YOI-246, Android TideCodeLinksTest): Apple Music's page of the song, as if its link had
// been pasted.
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/applemusic/apple_music_api.dart';
import 'package:yoin/data/openin/music_link.dart';
import 'package:yoin/data/tidecode/tide_code_content.dart';
import 'package:yoin/data/tidecode/tide_code_links.dart';

import 'fake_apple_catalog.dart';

void main() {
  late FakeAppleCatalog catalog;
  late TideCodeLinks links;
  late bool enabled;
  final song = TideCodeContent(TideCodeKind.song, 4242);

  setUp(() {
    enabled = true;
    catalog = FakeAppleCatalog((_) => null);
    links = TideCodeLinks(catalog: catalog.api, storefront: () => 'jp', enabled: () => enabled);
  });

  test("a number from another country opens the reader's own release", () async {
    catalog.answer = (url) {
      expect(url.queryParameters, {'filter[equivalents]': '4242'});
      return FakeAppleCatalog.data([
        FakeAppleCatalog.song('9001', '夜航', 'Lin Xiaozhou', 200, album: '夜航', isrc: 'CNAB02100001'),
      ]);
    };
    final item = (await links.find(song))!;
    expect(item.url, 'https://music.apple.com/jp/song/9001');
    expect(item.metadata.title, '夜航');
    expect(item.metadata.artist, 'Lin Xiaozhou');
    expect(item.metadata.isrc, 'CNAB02100001');
    expect(catalog.asked, hasLength(1));
    final link = MusicLinkParser.parse(item.url)!;
    expect((link.kind, link.id, link.canonicalUrl), (MusicLinkKind.track, '9001', item.url));
  });

  test("the song is opened wherever it is when the reader's store lacks it", () async {
    catalog.answer = (url) => url.queryParameters.containsKey('filter[equivalents]')
        ? FakeAppleCatalog.data()
        : url.pathSegments[2] == 'cn'
        ? FakeAppleCatalog.data([FakeAppleCatalog.song('4242', '夜航', '林小舟', 200)])
        : null;
    final item = (await links.find(song))!;
    expect(item.url, 'https://music.apple.com/cn/song/4242');
    expect(item.metadata.title, '夜航');
  });

  test('an album', () async {
    catalog.answer = (url) {
      expect(url.pathSegments[3], 'albums');
      return FakeAppleCatalog.data([FakeAppleCatalog.album('55', 'Tidewater', 'The Paper Lamps')]);
    };
    final item = (await links.find(TideCodeContent(TideCodeKind.album, 55)))!;
    expect(item.url, 'https://music.apple.com/jp/album/55');
    expect(item.metadata.kind, MusicLinkKind.album);
  });

  test('a number no store knows opens nothing', () async {
    expect(await links.find(song), isNull);
    expect(catalog.asked, hasLength(7), reason: 'the own store, then the six others');
  });

  test('with Apple Music links off nothing opens and nothing is asked', () async {
    enabled = false;
    expect(await links.find(song), isNull);
    expect(catalog.asked, isEmpty);
  });

  test("it says so when it couldn't be looked up", () async {
    catalog.offline = true;
    await expectLater(links.find(song), throwsA(isA<AppleMusicApiException>()));
    catalog
      ..offline = false
      ..status = 429;
    await expectLater(links.find(song), throwsA(isA<AppleMusicApiException>()));
  });
}
