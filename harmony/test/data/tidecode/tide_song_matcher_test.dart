/// Which number of Apple Music's catalogue a playing song may print (YOI-246, the cases of Android's
/// TideSongMatcherTest). A card must never open another song: in doubt there is no code.
library;

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/tidecode/tide_song_matcher.dart';

TideSong song(
  String title,
  String artist, [
  int? seconds = 240,
  String? album,
  ({String? isrc, bool? explicit}) more = (isrc: null, explicit: null),
]) => TideSong(
  title: title,
  artist: artist,
  album: album,
  durationSec: seconds,
  isrc: more.isrc,
  explicit: more.explicit,
);

TideCandidate row(
  String number,
  String title,
  String? artist, [
  int? seconds = 240,
  String? album,
  ({String? isrc, String? released, bool explicit}) more = (isrc: null, released: null, explicit: false),
]) => TideCandidate(
  number: number,
  title: title,
  artist: artist,
  album: album,
  durationSec: seconds,
  isrc: more.isrc,
  released: more.released,
  explicit: more.explicit,
);

String? number(TideSong song, List<TideCandidate> rows) => TideSongMatcher.choose(song, rows)?.number;

void main() {
  const lamps = 'The Paper Lamps';

  test('takes the same song, however its credits and edition are written', () {
    final it = row('7', 'Paper Moonrise (feat. Otto Vale)', 'Nagi Shirase & Otto Vale', 241);
    expect(number(song('Paper Moonrise', 'Nagi Shirase'), [it]), '7');
    expect(number(song('paper moonrise - feat. Otto Vale', 'Nagi Shirase, Otto Vale'), [it]), '7');
    expect(
      number(song('Paper Moonrise', 'Nagi Shirase'), [
        row('7', 'Paper Moonrise (Remastered 2011)', 'Nagi Shirase', 239),
      ]),
      '7',
    );
    expect(
      number(song('Paper Moonrise - 2011 Remaster', 'Nagi Shirase'), [row('7', 'Paper Moonrise', 'Nagi Shirase', 239)]),
      '7',
    );
    expect(number(song('Café Tide', lamps), [row('7', 'Cafe Tide', 'Paper Lamps')]), '7');
  });

  test('never takes another recording', () {
    final plain = song('Glass Harbour', lamps, 240, 'Tidewater');
    for (final title in [
      'Glass Harbour (Live)',
      'Glass Harbour - Live at the Pier',
      'Glass Harbour (Remix)',
      'Glass Harbour (Mono Tide Remix)',
      'Glass Harbour (Instrumental)',
      'Glass Harbour (伴奏)',
      'Glass Harbour (现场版)',
      'Glass Harbour (Acoustic Version)',
      'Glass Harbour (Cover)',
      'Glass Harbour (Demo)',
      'Glass Harbour (2019 Mix)',
      'Glass Harbour (Sped Up)',
      'Glass Harbour (TV Size)',
      "Glass Harbour (The Lamps' Version)",
      'Glass Harbour (粤语版)',
      'Glass Harbour (Ten Minute Version)',
      'Glass Harbours',
      'Glass Harbour II',
    ]) {
      expect(number(plain, [row('7', title, lamps, 240, 'Tidewater')]), isNull, reason: title);
      expect(number(song(title, lamps), [row('7', 'Glass Harbour', lamps)]), isNull, reason: '$title playing');
    }
  });

  test('takes the same version, wherever the word for it stands', () {
    final live = song('Glass Harbour - Live', lamps, 240, 'Lamps on the Pier');
    expect(number(live, [row('7', 'Glass Harbour (Live)', lamps)]), '7');
    expect(number(song('晴れ (伴奏)', '遠野リツ'), [row('7', '晴れ (Instrumental)', '遠野リツ')]), '7');
    // The album alone says that it is a concert.
    final concert = row('7', 'Glass Harbour', lamps, 240, 'Live at the Pier');
    expect(number(song('Glass Harbour', lamps, 240, 'Tidewater'), [concert]), isNull);
    expect(number(song('Glass Harbour', lamps, 240, 'Live at the Pier'), [concert]), '7');
    expect(number(song('夜航', '林小舟', 240, '夜航'), [row('7', '夜航', '林小舟', 240, '夜航 世界巡回演唱会')]), isNull);
  });

  test('reads the version beside its credits', () {
    final edit = row(
      '7',
      'Glass Harbour (feat. Otto Vale & Nagi Shirase) [Radio Edit]',
      '$lamps, Otto Vale & Nagi Shirase',
      208,
    );
    expect(number(song('Glass Harbour (Radio Edit - feat. Otto Vale and Nagi Shirase)', lamps, 208), [edit]), '7');
    expect(number(song('Glass Harbour (feat. Otto Vale)', lamps, 208), [edit]), isNull);
  });

  test("takes a concert's song called live by one service only, on the same album alone", () {
    final live = row('7', '夜航 (Live)', '林小舟', 240, '2004 小舟演唱会 (Live)');
    expect(number(song('夜航', '林小舟', 240, '2004 小舟演唱会'), [live]), '7');
    expect(number(song('夜航', '林小舟', 240, '2019 地表巡回演唱会'), [live]), isNull, reason: 'another concert');
    expect(number(song('夜航', '林小舟', 240, '夜航'), [live]), isNull);
  });

  test('knows an artist who writes the name in two scripts', () {
    TideCandidate by(String artist) => row('7', '泡沫之外', artist);
    expect(number(song('泡沫之外', 'X.Z.L.林小舟'), [by('林小舟')]), '7');
    expect(number(song('泡沫之外', 'X.Z.L.林小舟'), [by('X.Z.L.')]), '7');
    expect(number(song('泡沫之外', '林小舟'), [by('Xiao Zhou 林小舟')]), '7');
    expect(number(song('泡沫之外', 'DJ林小'), [by('林小舟')]), isNull);
    expect(number(song('泡沫之外', 'DJ 林小舟'), [by('DJ')]), isNull, reason: 'two letters name nobody');
  });

  test('wants the artist and the length', () {
    final plain = song('Hello', 'Otto Vale');
    expect(number(plain, [row('7', 'Hello', 'Mono Tide')]), isNull);
    expect(number(plain, [row('7', 'Hello', null)]), isNull);
    expect(number(plain, [row('7', 'Hello', 'Otto Vale', 244)]), isNull, reason: 'four seconds off');
    expect(number(plain, [row('7', 'Hello', 'Otto Vale', 243)]), '7');
    expect(number(plain, [row('7', 'Hello', 'Otto Vale', null)]), isNull);
    expect(number(song('Hello', 'Otto Vale', null), [row('7', 'Hello', 'Otto Vale')]), isNull);
    // A cover under a name in another script can't be told from the artist's own.
    expect(number(song('晴天', 'Jay Chou'), [row('7', '晴天', '周杰伦')]), isNull);
    expect(number(song('Hello', 'Various Artists'), [row('7', 'Hello', 'Various Artists')]), isNull);
  });

  test('goes by the ISRC before the names', () {
    final playing = song('夜に駆ける', 'YOASOBI', 261, null, (isrc: 'JPP302000001', explicit: null));
    TideCandidate coded(String number, String title, String artist, int seconds, String isrc) =>
        row(number, title, artist, seconds, null, (isrc: isrc, released: null, explicit: false));
    final other = coded('1', '夜に駆ける', 'YOASOBI', 261, 'JPP302000009');
    expect(number(playing, [other, coded('2', 'Racing into the Night', 'ヨアソビ', 258, 'jpp302000001')]), '2');
    // A code tagged on the wrong file: the length gives it away.
    expect(number(playing, [coded('2', 'Racing into the Night', 'ヨアソビ', 200, 'jpp302000001')]), isNull);
  });

  test('picks one number by a fixed rule when the song is on several releases', () {
    TideCandidate on(String number, String? album, String? released) =>
        row(number, 'Citron', 'Otto Vale', 240, album, (isrc: null, released: released, explicit: false));
    final single = on('30', 'Citron - Single', '2018-02-01');
    final album = on('20', 'Peel', '2018-09-14');
    final best = on('10', 'Best Of', '2022-01-01');
    for (final rows in [
      [single, album, best],
      [best, album, single],
      [album, best, single],
    ]) {
      expect(number(song('Citron', 'Otto Vale', 240, 'Peel'), rows), '20', reason: 'the album that plays');
      expect(number(song('Citron', 'Otto Vale', 240, 'Peel (Deluxe Edition)'), rows), '20');
      expect(number(song('Citron', 'Otto Vale'), rows), '30', reason: 'else the first release');
      expect(number(song('Citron', 'Otto Vale', 240, 'Somewhere else'), rows), '30');
    }
    final undated = on('5', null, null);
    expect(number(song('Citron', 'Otto Vale'), [undated, single]), '30');
    expect(number(song('Citron', 'Otto Vale'), [on('11', null, null), undated]), '5');
  });

  test('keeps the words the listener hears, clean or explicit', () {
    TideCandidate said(String number, {required bool explicit}) =>
        row(number, 'Citron', 'Otto Vale', 240, null, (isrc: null, released: '2018-01-01', explicit: explicit));
    TideSong playing(bool? explicit) => song('Citron', 'Otto Vale', 240, null, (isrc: null, explicit: explicit));
    final clean = said('1', explicit: false);
    final explicit = said('2', explicit: true);
    expect(number(playing(true), [clean, explicit]), '2');
    expect(number(playing(false), [clean, explicit]), '1');
    expect(number(playing(null), [clean, explicit]), '2', reason: 'unknown: the song as it was made');
    expect(number(playing(true), [clean]), '1', reason: 'the only one there is');
  });

  test('asks for nothing when the song is not named', () {
    for (final unnamed in [
      song('', 'Otto Vale'),
      song('Citron', ''),
      song('Citron', 'Unknown Artist'),
      song('Citron', '[Unknown Artist]'),
      song('Citron', '<unknown>'),
      song('Citron', '未知艺术家'),
      song('Track 01', 'Unknown'),
      song('Citron', 'Otto Vale', null),
      song('Citron', 'Otto Vale', 0),
      song('Citron', 'Various Artists'),
    ]) {
      expect(TideSongMatcher.askable(unnamed), isFalse, reason: '${unnamed.title} / ${unnamed.artist}');
    }
    expect(TideSongMatcher.askable(song('Citron', 'Otto Vale')), isTrue);
    expect(
      TideSongMatcher.askable(song('Citron', 'Otto Vale', null, null, (isrc: 'JPP302000001', explicit: null))),
      isTrue,
    );
  });

  test("asks the stores where the names are written so, the listener's own first", () {
    for (final (title, artist, own, stores) in [
      ('Hello', 'Otto Vale', 'jp', ['jp', 'us']),
      ('夜の庭', 'Otto Vale', 'us', ['us', 'jp']),
      ('夜の庭', '白瀬ナギ', 'us', ['us', 'jp']),
      ('夜航', 'Otto Vale', 'cn', ['cn', 'jp', 'us']),
      ('夜航', '林小舟', 'cn', ['cn', 'tw', 'jp']),
      ('雨停之前', '陈默然', 'jp', ['jp', 'cn', 'tw']),
      ('봄밤', '린', 'cn', ['cn', 'kr']),
      ('Hello', 'Otto Vale', 'us', ['us']),
    ]) {
      expect(TideSongMatcher.stores(song(title, artist), own), stores, reason: '$title $own');
    }
  });
}
