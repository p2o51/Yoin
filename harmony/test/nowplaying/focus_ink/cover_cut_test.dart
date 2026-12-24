import 'dart:typed_data';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/nowplaying/focus_ink/cover_cut.dart';

/// Android FocusCoverCutTest.
void main() {
  const band = focusWideBand;

  void mostlyClear(FocusCoverCut cut) {
    expect(cut.k - band, greaterThanOrEqualTo(focusWideClear - 1e-4));
    expect(cut.k, lessThanOrEqualTo(1.0001));
    expect(focusCutAlpha(focusWideClear, cut.k, band), closeTo(1, 1e-4));
  }

  test('softens only the overlap and keeps faces clear', () {
    const none = FocusCoverSubjects.none;
    expect(focusRightBand(none, 720, 680, 0.96), band);
    expect(focusRightBand(none, double.nan, 680, 0.96), band);
    expect(focusRightBand(none, 520, 680, 0.96), greaterThan(0.30));
    const portrait = FocusCoverSubjects([(cx: 0.75, cy: 0.42, halfW: 0.06)], []);
    expect(focusRightBand(portrait, 520, 680, 0.96), closeTo(0.15, 1e-4));
  });

  test('keeps the band narrow at the edge when nothing is known of the cover', () {
    final cut = focusCoverCut(FocusCoverSubjects.none);
    expect(cut.k, closeTo(focusCutDefault, 0.006));
    mostlyClear(cut);
    expect(band, inInclusiveRange(0.1, 0.15));
  });

  test('keeps a nine-in-a-row group clear except the outer strip', () {
    final nine = [for (var i = 0; i < 9; i++) (cx: 0.06 + i * 0.11, cy: 0.45, halfW: 0.035)];
    final cut = focusCoverCut(FocusCoverSubjects(nine, const []));
    mostlyClear(cut);
    for (final face in nine.take(8)) {
      expect(focusCutAlpha(face.cx + face.halfW, cut.k, band), closeTo(1, 0.02), reason: '$face');
    }
  });

  test('shifts the band off a face at the edge, never widens it', () {
    const face = (cx: 0.86, cy: 0.4, halfW: 0.04);
    final plain = focusCoverCut(FocusCoverSubjects.none);
    final cut = focusCoverCut(const FocusCoverSubjects([face], []));
    mostlyClear(cut);
    expect(cut.k, greaterThan(plain.k));
    expect(
      focusCutAlpha(face.cx + face.halfW, cut.k, band),
      greaterThan(focusCutAlpha(face.cx + face.halfW, plain.k, band)),
    );
  });

  test('reads a quiet stretch of the cover from its column detail', () {
    const w = 64;
    const h = 64;
    final argb = Uint32List.fromList([
      for (var i = 0; i < w * h; i++) i % w < w ~/ 2 && (i % w + i ~/ w) % 2 == 0 ? 0xFFFFFFFF : 0xFF202020,
    ]);
    final cols = focusColumnDetail(argb, w, h);
    expect(cols.reduce((a, b) => a + b) / cols.length, closeTo(1, 1e-3));
    expect(cols.first, greaterThan(1.5));
    expect(cols.last, lessThan(0.2));
    expect(focusColumnDetail(Uint32List(w * h), w, h), isEmpty);
  });

  test('without faces the detail alone moves the band toward a quiet stretch', () {
    // busy where the band stands by default, quiet at the very edge
    final cols = [for (var i = 0; i < 48; i++) i >= 41 && i < 45 ? 4.0 : 0.7];
    final cut = focusCoverCut(FocusCoverSubjects(const [], cols));
    mostlyClear(cut);
    expect(cut.k, greaterThan(focusCutDefault));
  });

  test('a wide cut keeps the band at its share of a cover that is not square', () {
    final cut = focusWideCoverCut(
      FocusCoverSubjects.none,
      const FocusCoverCut(focusCutDefault, 1),
      width: 680,
      height: 680,
      lyricLeft: 720,
      sideFeather: 1.25,
    );
    expect(cut.k, focusCutDefault);
    expect(cut.f, closeTo(1 / 1.25, 1e-9));
    expect(cut.bottom, focusWideBand);
  });
}
