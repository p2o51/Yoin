import 'dart:math' as math;

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/inbox/image/image_song.dart';
import 'package:yoin/data/inbox/image/image_text.dart';
import 'package:yoin/data/inbox/image/word_tiles.dart';
import 'package:yoin/inbox/image/inbox_image_words.dart';

/// Where words and names are on the picture, from the recognizer's lines (Android's InboxImageWordsTest).
void main() {
  const lines = [
    OcrLine('最近在听', 0, 0, 400, 100),
    OcrLine('糸 - 中島みゆき', 100, 200, 900, 300),
    OcrLine('Night Swim', 100, 400, 700, 500),
    OcrLine('by The Meridians', 100, 520, 700, 580),
  ];

  List<WordTile> tiles() {
    final out = <WordTile>[];
    var start = 0;
    for (final (i, line) in lines.indexed) {
      for (final m in RegExp(r'[\p{L}\p{N}]+', unicode: true).allMatches(line.text)) {
        out.add(WordTile(out.length, m[0]!, start + m.start, start + m.end, i));
      }
      start += line.text.length + 1;
    }
    return out;
  }

  Matcher near(double value, [double by = 1.5]) => moreOrLessEquals(value, epsilon: by);

  test('should_lieAlongTheLine_when_thePictureWasTakenAtAnAngle', () {
    // A line 400 long and 40 high, 10° down to the right, and the upright box round it.
    final cos = math.cos(10 * math.pi / 180), sin = math.sin(10 * math.pi / 180);
    final wide = 400 * cos + 40 * sin, high = 400 * sin + 40 * cos;
    final line = OcrLine('最近在听', 100, 100, (100 + wide).toInt(), (100 + high).toInt(), angle: 10);
    final whole = boxOf(line, 0, 4);
    expect(whole.height, near(40), reason: 'as high as its letters');
    expect(whole.width, near(400));
    final first = boxOf(line, 0, 1), last = boxOf(line, 3, 4);
    expect(last.center.dy - first.center.dy, near(300 * sin), reason: 'three letters apart along the line');
    expect(last.center.dx - first.center.dx, near(300 * cos));
    expect(tiltOf(line), 10);

    // Its far end is on the stroke, what is right above it isn't.
    final mark = (rect: markBox(line, (line: 0, start: 0, end: 4)), tilt: tiltOf(line));
    final end = whole.center + Offset(190 * cos, 190 * sin);
    expect(distanceTo(mark, end), 0);
    expect(distanceTo(mark, end - const Offset(0, 60)), greaterThan(10));
  });

  test('should_leaveALineAsItIs_when_itHardlyLeans_orRunsDown', () {
    expect(boxOf(const OcrLine('最近在听', 0, 0, 400, 100, angle: .6), 0, 2), boxOf(lines[0], 0, 2));
    const down = OcrLine('最近在听', 0, 0, 40, 160), turned = OcrLine('最近在听', 0, 0, 40, 160, angle: 90);
    expect(boxOf(turned, 0, 2), boxOf(down, 0, 2));
    expect(tiltOf(turned), 0);
  });

  test('should_shareTheLineOut_byItsLettersWidths', () {
    final first = boxOf(lines[0], 0, 2);
    expect(first.left, 0);
    expect(first.right, near(200, .5), reason: 'half of four full-width letters');
    expect(boxOf(const OcrLine('mi', 0, 0, 100, 40), 0, 1).width, greaterThan(60), reason: 'an m is wider than an i');
  });

  test('should_goDownTheLine_when_itIsWrittenThatWay', () {
    final box = boxOf(const OcrLine('夜に駆ける', 0, 0, 40, 200), 0, 1);
    expect(box.width, 40);
    expect(box.height, near(40, .5));
  });

  test('should_keepWordsApart_when_theyTouch', () {
    final spots = wordSpots(
      const [OcrLine('晚风电台', 0, 0, 400, 100)],
      const [WordTile(0, '晚风', 0, 2, 0), WordTile(1, '电台', 2, 4, 0)],
    );
    expect(spots[0].box.right, lessThan(spots[1].box.left));
  });

  test('should_findTheWordUnderTheFinger_orTheOneBesideIt', () {
    final spots = wordSpots(lines, tiles());
    final swim = spots.firstWhere((s) => s.text == 'Swim');
    expect(wordAt(spots, swim.box.center, 10), swim);
    expect(wordAt(spots, Offset(swim.box.right + 8, swim.box.center.dy), 10), swim);
    expect(wordAt(spots, const Offset(2000, 2000), 10), isNull);
  });

  List<String> said(List<OcrLine> lines, List<LineSpan> spans) => [
    for (final s in spans) lines[s.line].text.substring(s.start, s.end),
  ];

  test('should_markTheTitleWithItsArtist_when_theyStandTogether', () {
    expect(nameSpans(lines, const [1], '糸', '中島みゆき'), [(line: 1, start: 0, end: lines[1].text.length)]);
  });

  test('should_markTheTitleAlone_when_theArtistIsOnAnotherLine', () {
    expect(nameSpans(lines, const [2, 3], 'night swim', 'The Meridians'), [(line: 2, start: 0, end: 10)]);
  });

  test('should_markOnlyTheName_when_itIsInASentence', () {
    const own = [OcrLine('今天一直在听 Night Swim，停不下来', 0, 0, 900, 50)];
    expect(said(own, nameSpans(own, const [0], 'Night Swim', null)), ['Night Swim']);
  });

  test('should_markTitleAndArtistApart_when_aWordStandsBetween', () {
    const own = [OcrLine('听 YOASOBI 的《アイドル！》吧', 0, 0, 900, 50)];
    expect(said(own, nameSpans(own, const [0], 'アイドル', 'YOASOBI')), ['YOASOBI', 'アイドル！']);
  });

  test('should_markBothLines_when_aTitleIsBroken', () {
    const own = [OcrLine('さよーなら', 0, 0, 100, 20), OcrLine('またいつか！', 0, 30, 100, 50)];
    expect(nameSpans(own, const [0, 1], 'さよーならまたいつか！', null), hasLength(2));
  });

  test('should_markOnlyTheName_when_itGoesOnInTheNextLine', () {
    const own = [OcrLine('听到水野ハル的《また明日の駅', 0, 0, 900, 50), OcrLine('で》，前奏一出来', 0, 60, 900, 110)];
    expect(said(own, nameSpans(own, const [0, 1], 'また明日の駅で', null)), ['また明日の駅', 'で']);
  });

  test('should_markBothPlaces_when_thePictureNamesItTwice', () {
    const twice = [
      OcrLine('听到水野ハル的《また明日の駅', 0, 0, 900, 50),
      OcrLine('で》，前奏一出来', 0, 60, 900, 110),
      OcrLine('また明日の駅で - 水野ハル', 0, 300, 700, 350),
    ];
    expect(said(twice, nameSpans(twice, const [0, 1, 2], 'また明日の駅で', '水野ハル')), ['また明日の駅', 'で', 'また明日の駅で - 水野ハル']);
    const read = ImagePlace('また明日の駅で', '水野ハル', [2], []);
    const both = [
      read,
      ImagePlace('また明日の駅 で', null, [0, 1], [ImageSpan(0, 8, 14), ImageSpan(1, 0, 1)]),
      ImagePlace('また明日の駅で', null, [2], []),
    ];
    expect(said(twice, spansOf(twice, both)), ['また明日の駅で - 水野ハル', 'また明日の駅', 'で'], reason: 'each word once');
    expect(
      spansOf(twice, const [read, ImagePlace('typed', null, [], [])]),
      hasLength(1),
      reason: 'nothing to mark for typed words',
    );
  });

  test('should_markTheWholeLine_when_theNameWasReadOtherwise', () {
    expect(nameSpans(lines, const [3], 'Meridian Song', null), [(line: 3, start: 0, end: lines[3].text.length)]);
    expect(nameSpans(lines, const [], 'Nowhere', null), isEmpty, reason: 'nothing to go by');
  });

  test('should_takeTheNamesOwnWords', () {
    final all = tiles();
    final words = tilesIn(lines, all, const [(line: 2, start: 0, end: 10)]);
    expect([for (final i in words) all[i].text], ['Night', 'Swim']);
  });
}
