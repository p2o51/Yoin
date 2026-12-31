// The code a share card prints (YOI-246, Android ShareTideCodesTest): the song's number when it is known or surely
// found, and nothing otherwise.
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/share/share_card_models.dart';
import 'package:yoin/data/tidecode/share_tide_codes.dart';
import 'package:yoin/data/tidecode/tide_code_content.dart';

import 'fake_apple_catalog.dart';

void main() {
  final harbour = FakeAppleCatalog.song('4242', 'Glass Harbour', 'The Paper Lamps', 201);
  late FakeAppleCatalog catalog;
  late ShareTideCodes codes;
  late bool enabled;
  MediaId? asId;
  TideTrack? track;

  setUp(() {
    enabled = true;
    asId = null;
    track = null;
    catalog = FakeAppleCatalog((_) => FakeAppleCatalog.found([harbour]));
    codes = ShareTideCodes(
      catalog: catalog.api,
      storefront: () => 'jp',
      enabled: () => enabled,
      track: (id) async => id == asId ? track : null,
    );
  });

  ShareSong song({
    String id = 'subsonic:7',
    String title = 'Glass Harbour',
    String artist = 'The Paper Lamps',
    int seconds = 200,
  }) => ShareSong(
    songId: id,
    title: title,
    artist: artist,
    coverArtUrl: null,
    albumName: 'Tidewater',
    durationMs: seconds * 1000,
  );
  int code(int number) => TideCodeContent(TideCodeKind.song, number).id;
  Track read(MediaId id) =>
      Track(id: id, title: 'Glass Harbour', artist: 'The Paper Lamps', album: 'Tidewater', durationSec: 200);

  test("an Apple Music song's number is known without asking", () async {
    final playing = song(id: 'applemusic:1440316771');
    expect(codes.known(playing), code(1440316771));
    expect(await codes.codeFor(playing), code(1440316771));
    enabled = false;
    expect(codes.known(playing), code(1440316771), reason: 'known here: nothing is looked up');
    expect(catalog.asked, isEmpty);
  });

  test("a library song's number is read off its track", () async {
    asId = MediaId(MediaId.providerAppleMusic, 'library:i.abc');
    track = (track: read(MediaId(MediaId.providerAppleMusic, '99')), isrc: null);
    expect(codes.known(song(id: '$asId')), isNull);
    expect(await codes.codeFor(song(id: '$asId')), code(99));
    expect(catalog.asked, isEmpty);
  });

  test("another service's song is found by its title and artist only, and asked for once", () async {
    expect(codes.known(song()), isNull);
    expect(await codes.codeFor(song()), code(4242));
    final url = catalog.asked.single;
    expect(url.path, '/v1/catalog/jp/search');
    expect(url.queryParameters, {'term': 'Glass Harbour The Paper Lamps', 'types': 'songs', 'limit': '25'});
    expect(codes.known(song()), code(4242), reason: 'the answer is kept');
    await codes.codeFor(song());
    expect(catalog.asked, hasLength(1));
  });

  test('the ISRC goes first', () async {
    asId = MediaId(MediaId.providerSpotify, 'abc');
    track = (track: read(asId!), isrc: 'JPAB02100001');
    catalog.answer = (url) => url.queryParameters.containsKey('filter[isrc]')
        ? FakeAppleCatalog.data([
            FakeAppleCatalog.song('5151', 'Glass Harbor', 'Paper Lamps', 200, isrc: 'JPAB02100001'),
          ])
        : null;
    expect(await codes.codeFor(song(id: '$asId')), code(5151));
    expect(catalog.asked.single.queryParameters, {'filter[isrc]': 'JPAB02100001'});
  });

  test("the store that writes the names so is asked when the own one hasn't the song", () async {
    catalog.answer = (url) => url.pathSegments[2] == 'cn'
        ? FakeAppleCatalog.found([FakeAppleCatalog.song('77', '夜航', '林小舟', 200)])
        : FakeAppleCatalog.nothing;
    expect(await codes.codeFor(song(title: '夜航', artist: '林小舟')), code(77));
    expect(catalog.stores, ['jp', 'cn']);
  });

  test('no store has the song: nothing printed, and not asked again', () async {
    catalog.answer = (_) =>
        FakeAppleCatalog.found([FakeAppleCatalog.song('1', 'Glass Harbour (Live)', 'The Paper Lamps', 200)]);
    expect(await codes.codeFor(song()), isNull);
    final requests = catalog.asked.length;
    expect(requests, lessThanOrEqualTo(4), reason: 'a few stores at most');
    expect(await codes.codeFor(song()), isNull);
    expect(catalog.asked, hasLength(requests));
  });

  test('offline or refused: nothing printed, but asked again later', () async {
    catalog.offline = true;
    expect(await codes.codeFor(song()), isNull);
    expect(catalog.asked, hasLength(1), reason: 'no use in asking the next store');
    catalog.offline = false;
    catalog.status = 429;
    expect(await codes.codeFor(song()), isNull);
    expect(catalog.asked, hasLength(2));
    catalog.status = null;
    expect(await codes.codeFor(song()), code(4242));
  });

  test('a region without an Apple store goes on to the next', () async {
    catalog.answer = (url) => url.pathSegments[2] == 'jp' ? null : FakeAppleCatalog.found([harbour]);
    expect(await codes.codeFor(song()), code(4242));
    expect(catalog.stores, ['jp', 'us']);
  });

  test('nothing is asked with Apple Music links off, or for a song not named', () async {
    enabled = false;
    expect(await codes.codeFor(song()), isNull);
    enabled = true;
    expect(await codes.codeFor(song(title: 'Track 01', artist: 'Unknown Artist')), isNull);
    expect(await codes.codeFor(song(id: '', title: '', artist: '')), isNull);
    expect(await codes.codeFor(song(seconds: 0)), isNull, reason: 'no length to tell a cover by');
    expect(catalog.asked, isEmpty);
    expect(await codes.codeFor(song()), code(4242), reason: 'on again: it is looked for after all');
  });

  test('too slow: nothing printed, and asked again later', () async {
    var slow = true;
    final late = ShareTideCodes(
      catalog: catalog.api,
      storefront: () => 'jp',
      enabled: () => slow ? Future.delayed(const Duration(milliseconds: 80), () => true) : true,
      timeout: const Duration(milliseconds: 20),
    );
    expect(await late.codeFor(song()), isNull);
    slow = false;
    await Future<void>.delayed(const Duration(milliseconds: 120));
    expect(await late.codeFor(song()), code(4242));
  });
}
