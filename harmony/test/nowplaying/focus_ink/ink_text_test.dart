import 'package:flutter/painting.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/nowplaying/focus_ink/ink_motion.dart';
import 'package:yoin/nowplaying/focus_ink/ink_params.dart';
import 'package:yoin/nowplaying/focus_ink/ink_text.dart';

import 'focus_support.dart';

/// 10 dp per character.
double _mono(String s) => s.length * 10;

String _solid(String s) => s.replaceAll(RegExp(r'\s'), '');

void main() {
  const rest = FocusInkParams.fsRest / FocusInkParams.fsActive;

  test('reduces only portrait phone type', () {
    expect(focusActiveSize(320, portraitPhone: true), closeTo(20.8, 0.001));
    expect(focusActiveSize(320, portraitPhone: true) * rest, closeTo(18.2, 0.001));
    expect(focusActiveSize(320), closeTo(22.4, 0.001));
    expect(focusActiveSize(520), closeTo(25.6, 0.001));
  });

  test('follows the height when the two-column window is short', () {
    for (final column in [320.0, 520.0]) {
      expect(focusActiveSize(column, twoColumnHeightDp: 300), closeTo(17, 0.001));
      expect(focusActiveSize(column, twoColumnHeightDp: 360), closeTo(18, 0.001));
      expect(focusActiveSize(column, twoColumnHeightDp: 411), closeTo(20.55, 0.001));
    }
    expect(focusActiveSize(320, twoColumnHeightDp: 360) * rest, closeTo(15.75, 0.001));
  });

  test('reaches the usual size without a jump as the window grows past short', () {
    for (final column in [320.0, 520.0]) {
      final usual = focusActiveSize(column);
      expect(focusActiveSize(column, twoColumnHeightDp: 479), closeTo(usual, 0.1));
      for (final h in [480.0, 528.0, 701.0, 800.0]) {
        expect(focusActiveSize(column, twoColumnHeightDp: h), usual);
      }
      var last = focusActiveSize(column, twoColumnHeightDp: 200);
      for (var h = 201; h <= 520; h++) {
        final size = focusActiveSize(column, twoColumnHeightDp: h.toDouble());
        expect(size - last, inInclusiveRange(0, 0.0901), reason: '$h dp');
        last = size;
      }
    }
  });

  test('keeps the title under the sung line when the window is short', () {
    double title(double h, [double column = 320]) =>
        focusShortTitleSize(22, focusActiveSize(column, twoColumnHeightDp: h), h);
    expect(title(360), closeTo(17.1, 0.01));
    expect(title(411), closeTo(19.52, 0.01));
    for (final column in [320.0, 520.0]) {
      var last = title(200, column);
      for (var h = 201; h <= 520; h++) {
        final size = title(h.toDouble(), column);
        final sung = focusActiveSize(column, twoColumnHeightDp: h.toDouble());
        expect(size - last, inInclusiveRange(-0.001, 0.0901), reason: '$h dp');
        expect(size, inInclusiveRange(sung * 0.85, sung), reason: '$h dp');
        last = size;
      }
    }
    for (final h in [480.0, 528.0, 701.0, 800.0]) {
      expect(title(h), 22);
    }
    expect(focusShortTitleSize(22, double.nan, 360), 22);
  });

  test('gives the stack the smaller row when the two-column window is short', () {
    double row(double h, double column) => stage(914, h, true, 330, column, 300, 280, 80, h - 46, 0, 0).frame.rowDp;
    expect(row(411, 520), closeTo(20.55 * 1.5, 0.01));
    expect(row(480, 520), closeTo(38.4, 0.01));
    expect(row(800, 520), closeTo(38.4, 0.01));
    expect(row(479, 320), closeTo(row(480, 320), 0.2));
  });

  test('wraps', () {
    for (final (text, width, rows) in [
      ('we let the lanterns go', 110.0, ['we let the', 'lanterns go']),
      // no stranded short word
      ('we turn the page', 140.0, ['we turn', 'the page']),
      (
        'I watch it drift beyond the bridge, past the cranes and the sleeping cargo ships',
        390.0,
        ['I watch it drift beyond the', 'bridge, past the cranes and', 'the sleeping cargo ships'],
      ),
      // a break inside a word stays
      ('abcdefghijkl mn op qr', 100.0, ['abcdefghij', 'kl mn', 'op qr']),
      ('把今天折成一张薄纸', 50.0, ['把今天折成', '一张薄纸']),
      ('我们把黄昏折成小船，顺着河流一直漂到看不见的地方', 220.0, ['我们把黄昏折成小船，', '顺着河流一直漂到看不见的地方']),
      ('顺着河流一直漂到看不见的地方', 120.0, ['顺着河流一直漂', '到看不见的地方']),
      ('夜が明けるまで、ずっと歌っていたい', 150.0, ['夜が明けるまで、', 'ずっと歌っていたい']),
      ('今晚的harbour没有灯也没有人', 150.0, ['今晚的harbour', '没有灯也没有人']),
      ('晚风 paper lanterns 再见', 170.0, ['晚风 paper', 'lanterns 再见']),
      // a word wider than the column fills the row it starts on, then breaks by character
      ('ab cdefghij', 50.0, ['ab cd', 'efghi', 'j']),
    ]) {
      expect(focusWrap(text, width, _mono), rows);
    }
    final three = focusWrap('我们把黄昏折成小船顺着河流一直漂到看不见的地方', 110, _mono);
    expect(three.length, 3);
    expect(three.every((r) => r.length == 7 || r.length == 8), isTrue, reason: '$three');
  });

  test('never starts a row with closing punctuation', () {
    for (final line in [
      '慢一点，再慢一点，让这首歌留在桥上。',
      '他说：「灯火一盏一盏熄灭」，只剩下我们！',
      '「夜が明けるまで、ずっと歌っていたい」と、彼女は言った。',
      'ずっとそばにいて、キャンドルのひかりがきえるまで…',
      '我把OK写在窗上（像从前一样），然后say goodbye。',
    ]) {
      for (var chars = 5; chars <= 24; chars++) {
        final rows = focusWrap(line, chars * 10, _mono);
        expect(_solid(rows.join()), _solid(line));
        expect(rows.skip(1).any((r) => '，。、！」）…っゃー'.contains(r[0])), isFalse, reason: '$rows');
        expect(rows.take(rows.length - 1).any((r) => '「（'.contains(r[r.length - 1])), isFalse, reason: '$rows');
        expect(rows.every((r) => r.length <= chars), isTrue, reason: '$chars: $rows');
      }
    }
  });

  test('measures the block when laid out', () {
    final laid = focusLayoutLines(['one two three', 'x'], 80, 27, _mono);
    expect(laid[0].rows.length, 2);
    expect(laid[0].metric.heightDp, closeTo(2 * 27 * FocusInkParams.lineHeight, 1e-4));
    expect(laid[1].rows.length, 1);
    expect(laid[1].metric.widthDp, 10);
  });

  test('holds the neighbours when choosing atlas windows', () {
    expect(focusBoldWindow(4, 20), const FocusLineRange(3, 6));
    expect(focusBoldWindow(0, 20), const FocusLineRange(0, 2));
    expect(focusAtlasWindow(const [], 10), FocusLineRange.empty);
  });

  test('measures with a painter, and wraps what it measures', () {
    // (the test font: every glyph as wide as it is high)
    final measure = FocusTextPainterMeasure(const TextStyle(fontSize: 10));
    expect(measure('abc'), closeTo(30, 0.5));
    final song = FocusTrackLyrics.laidOut(
      key: 'a',
      starts: const [0, 4],
      texts: const ['we let the lanterns go', 'x'],
      columnWidthDp: 110,
      activeSizeDp: 10,
      measure: measure.call,
    );
    expect(song.layouts.first.rows, ['we let the', 'lanterns go']);
    expect(song.metrics.first.heightDp, closeTo(30, 1e-9));
    expect(song.lineAt(5), 1);
  });
}
