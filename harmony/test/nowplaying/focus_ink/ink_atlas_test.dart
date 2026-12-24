import 'dart:ui' as ui;

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/nowplaying/focus_ink/ink_atlas.dart';
import 'package:yoin/nowplaying/focus_ink/ink_images.dart';
import 'package:yoin/nowplaying/focus_ink/ink_uniforms.dart';

import 'ink_scene.dart';

void main() {
  late bool fonts;
  setUpAll(() async {
    TestWidgetsFlutterBinding.ensureInitialized();
    fonts = await loadInkFonts();
  });

  InkAtlasBuilder builder({double dpr = 2, bool light = true, List<InkAtlasLine>? lines}) => InkAtlasBuilder(
        lines: lines ?? InkScene.lines,
        type: InkScene.type,
        width: 380,
        devicePixelRatio: dpr,
        lightType: light,
      );

  test('both weights of a row put every letter in the same place', () async {
    // where each upright, separate letter stands (px): the middles of the runs of inked columns
    Future<List<double>> middles(String row, {required bool bold}) async {
      final p = inkRowParagraph(row, InkScene.type, bold: bold, scale: 4);
      final image = picture(1400, 200, (c) => c.drawParagraph(p, const ui.Offset(20, 10)));
      p.dispose();
      final px = await pixels(image);
      image.dispose();
      final out = <double>[];
      int? from;
      for (var x = 0; x < 1400; x++) {
        final ink = [for (var y = 0; y < 200; y++) px[(y * 1400 + x) * 4 + 3]].any((a) => a > 100);
        if (ink) {
          from ??= x;
        } else if (from != null) {
          out.add((from + x - 1) / 2);
          from = null;
        }
      }
      return out;
    }

    for (final row in ['I o H O x A T', 'HIOHOIH fi', if (fonts) '\u4E2D I \u65E5 o']) {
      final a = await middles(row, bold: true);
      final b = await middles(row, bold: false);
      expect(a.length, greaterThan(3));
      expect(b.length, a.length, reason: row);
      for (var i = 0; i < a.length; i++) {
        expect(b[i], closeTo(a[i], 2.5), reason: '$row, letter $i (4 px per dp)');
      }
    }
  });

  test('a row keeps the length the wrap measured, and joined scripts read their own way', () {
    expect(inkRowDirection('\u0645\u0631\u062D\u0628\u0627 hello'), ui.TextDirection.rtl);
    expect(inkRowDirection('(\u05E9\u05DC\u05D5\u05DD)'), ui.TextDirection.rtl);
    expect(inkRowDirection('hello \u0645\u0631\u062D\u0628\u0627'), ui.TextDirection.ltr);
    expect(inkRowDirection('\u6625\u98CE'), ui.TextDirection.ltr);
    expect(inkRowDirection('123 \u{1F60A}'), ui.TextDirection.ltr);
    expect(inkJoinsLetters('\u0645\u0631'), isTrue);
    expect(inkJoinsLetters('\u0928\u092E'), isTrue);
    expect(inkJoinsLetters('caf\u00E9 \u6625'), isFalse);
    // a bidi row: its first letters stand at the right
    final p = inkRowParagraph('\u0645\u0631\u062D\u0628\u0627', InkScene.type, bold: false, scale: 1);
    expect(p.getGlyphInfoAt(0)!.graphemeClusterLayoutBounds.left, greaterThan(p.getGlyphInfoAt(4)!.graphemeClusterLayoutBounds.left));
    p.dispose();
  });

  test('slots, ranges and three masks', () async {
    final live = InkImage.live;
    final b = builder();
    final atlas = (await b.build(regular: (first: 0, last: 4), bold: (first: 1, last: 2)))!;
    expect(InkImage.live - live, 2);
    await keep(atlas.regular, 'atlas_regular');
    await keep(atlas.bold!, 'atlas_bold');
    expect(atlas.holds((first: 0, last: 4), (first: 1, last: 2)), isTrue);
    expect(atlas.holds((first: 0, last: 4), (first: 0, last: 2)), isFalse);
    expect(atlas.slot(0)!.bold, isNull);
    expect(atlas.slot(9), isNull);
    final slot = atlas.slot(1)!;
    expect(slot.regular.height, closeTo((InkScene.lines[1].height + 60) * 2 * .875, 1e-3));
    expect(slot.bold!.width, closeTo((380 + 60) * 2, 1e-3));

    final px = await pixels(atlas.regular);
    final w = atlas.regular.width;
    int peak(int channel, ui.Rect r) {
      var most = 0;
      for (var y = r.top.toInt(); y < r.bottom; y++) {
        for (var x = r.left.toInt(); x < r.right; x++) {
          final v = px[(y * w + x) * 4 + channel];
          if (v > most) most = v;
        }
      }
      return most;
    }

    for (var i = 0; i < 5; i++) {
      if (i >= 2 && !fonts) continue;
      final r = atlas.slot(i)!.regular;
      expect(peak(0, r), greaterThan(200), reason: 'line $i, sharp');
      expect(peak(1, r), inInclusiveRange(60, 254), reason: 'line $i, blurred a little');
      expect(peak(2, r), inInclusiveRange(20, 220), reason: 'line $i, blurred more');
      expect(peak(3, r), 255);
      // nothing sharp reaches into the padding's outer half
      expect(peak(0, ui.Rect.fromLTWH(r.left, r.top, r.width, 14)), 0, reason: 'line $i');
    }
    atlas.dispose();
    atlas.dispose();
    b.dispose();
    expect(InkImage.live, live);
  });

  test('an overtaken build gives nothing back, and leaves nothing behind', () async {
    final live = InkImage.live;
    final b = builder();
    final first = b.build(regular: (first: 0, last: 4), bold: (first: 0, last: 1));
    final second = b.build(regular: (first: 1, last: 4), bold: (first: 1, last: 2));
    expect(await first, isNull);
    final atlas = await second;
    expect(atlas, isNotNull);
    atlas!.dispose();
    final third = b.build(regular: (first: 0, last: 4), bold: (first: 0, last: 1));
    b.dispose();
    expect(await third, isNull);
    expect(InkImage.live, live);
  });

  test('a song too long for one texture says how far it goes', () async {
    final lines = [for (var i = 0; i < 60; i++) const InkAtlasLine(['Hold on'], 38.4)];
    final b = builder(lines: lines, dpr: 3);
    final atlas = (await b.build(regular: (first: 0, last: 59), bold: (first: 0, last: 1)))!;
    expect(atlas.regular.height, lessThanOrEqualTo(InkAtlasBuilder.maxHeight));
    expect(atlas.holds((first: 0, last: 20), (first: 0, last: 1)), isTrue);
    expect(atlas.holds((first: 0, last: 59), (first: 0, last: 1)), isFalse);
    atlas.dispose();
    b.dispose();
  });

  test('a colour glyph keeps its shading in either ink', () async {
    if (!fonts) return;
    for (final light in [true, false]) {
      final b = builder(light: light, lines: const [InkAtlasLine(['\u{1F60A}'], 38.4)]);
      final atlas = (await b.build(regular: (first: 0, last: 0), bold: (first: 0, last: 0)))!;
      final px = await pixels(atlas.regular);
      final w = atlas.regular.width;
      final k = 2 * .875;
      final values = <int>[];
      for (var y = (InkParams.pad + 8) * k; y < (InkParams.pad + 30) * k; y++) {
        for (var x = (InkParams.pad + 6) * k; x < (InkParams.pad + 24) * k; x++) {
          values.add(px[(y.toInt() * w + x.toInt()) * 4]);
        }
      }
      values.sort();
      expect(values[values.length ~/ 10] + 20, lessThan(values[values.length * 9 ~/ 10]), reason: 'light $light');
      expect(values.last, greaterThan(100));
      atlas.dispose();
      b.dispose();
    }
  });
}
