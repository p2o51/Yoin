import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/nowplaying/focus_ink/ink_motion.dart';
import 'package:yoin/nowplaying/focus_ink/ink_params.dart';
import 'package:yoin/nowplaying/focus_ink/ink_text.dart';
import 'package:yoin/nowplaying/focus_ink/track_change.dart';

import 'focus_support.dart';

void main() {
  const dt = 1 / 60;

  test('lets go, then gathers', () {
    final tc = FocusTrackChange()..request(1);
    expect(tc.begin(reducedMotion: false), isTrue);
    var swaps = 0;
    var t = 0.0;
    while (tc.on && t < 5) {
      if (tc.step(dt)) {
        swaps++;
        expect(tc.m, closeTo(FocusInkParams.swapAt, 0.02));
        expect(tc.paletteSpread, closeTo(-0.15, 0.01));
      }
      t += dt;
    }
    expect(swaps, 1);
    expect(t, closeTo(FocusInkParams.trDur, 0.05));
    expect(tc.lingerOn, isTrue);
    while (tc.linger < FocusInkParams.trLinger * 0.16) {
      tc.step(dt);
    }
    expect(tc.paletteSpread, closeTo(-0.15 + 1.3 * 0.66, 0.02));
    for (var i = 0; i < FocusInkParams.trLinger * 60; i++) {
      tc.step(dt);
    }
    expect(tc.lingerOn, isFalse);
    expect(tc.paletteSpread, 2);
    expect(tc.spin, closeTo(FocusInkParams.trSpin, 1e-3));
  });

  test('keeps the type\'s tone until the pool has turned', () {
    final tc = FocusTrackChange();
    expect(tc.typeTurn, 1);
    tc.begin(reducedMotion: false);
    while (!tc.step(dt)) {}
    expect(tc.typeTurn, 0);
    expect(tc.lineTurn, 0);
    var last = 0.0;
    var turned = double.nan;
    for (var i = 0; i < 120; i++) {
      tc.step(dt);
      expect(tc.typeTurn, greaterThanOrEqualTo(last));
      expect(tc.lineTurn, greaterThanOrEqualTo(tc.typeTurn));
      expect(tc.typeTurn - last, lessThan(0.2));
      if (tc.paletteSpread < 0.4) expect(tc.typeTurn, 0);
      last = tc.typeTurn;
      if (turned.isNaN && last >= 1) turned = tc.linger;
    }
    expect(turned, inInclusiveRange(0.8, 1.3));
    tc.settle();
    expect(tc.typeTurn, 1);
  });

  test('cuts without animation with reduced motion', () {
    final tc = FocusTrackChange();
    expect(tc.begin(reducedMotion: true), isTrue);
    expect(tc.on, isFalse);
    expect(tc.phase, same(FocusTrackPhase.none));
  });

  test('another skip hurries the running change', () {
    final tc = FocusTrackChange()..begin(reducedMotion: false);
    tc.step(dt);
    expect(tc.begin(reducedMotion: false), isFalse);
    final before = tc.m;
    tc.step(dt);
    expect(tc.m - before, closeTo(dt / (FocusInkParams.trDur * 0.35), 1e-9));
  });

  test('leaves behind what is really in the pool when the next change comes early', () {
    FocusPoolInks inks(double l) =>
        (area: List.filled(4, [l, .01, .02]), shares: const [.3, .6, .9], accent: [l, 0, 0]);
    final navy = inks(.2);
    final paper = inks(.9);
    expect(focusInksInPool(navy, paper, -.15).area[0][0], closeTo(.2, 1e-9));
    expect(focusInksInPool(navy, paper, .5).area[3][0], closeTo(.55, 1e-9));
    expect(focusInksInPool(navy, paper, 2).accent[0], closeTo(.9, 1e-9));
  });

  group('the lyrics\' own change', () {
    const layout = FocusLineLayout(['x'], FocusLineMetric(38.4, 100));
    final old = FocusTrackLyrics(key: 'a', starts: const [0, 4], layouts: const [layout, layout]);

    test('without glyphs for the old song only the new one rises', () {
      final swap = FocusLyricSwap()..start(from: old, fromReady: false, fromSec: 5, toKey: 'b', direction: 1);
      expect(swap.old, isNull);
      expect(swap.entering('b'), isTrue);
      swap.step(0.2, inReady: false);
      expect(swap.inDrop, closeTo(1, 1e-4));
      expect(swap.inAlpha, closeTo(0, 1e-4));
      for (var i = 0; i < 20; i++) {
        swap.step(dt, inReady: true);
      }
      expect(swap.inDrop, lessThan(1));
      expect(swap.inAlpha, greaterThan(0));
      for (var i = 0; i < 240; i++) {
        swap.step(dt, inReady: true);
      }
      expect(swap.entering('b'), isFalse);
    });

    test('the old lines drift up a quarter of the window; the new wait for them', () {
      final swap = FocusLyricSwap()..start(from: old, fromReady: true, fromSec: 5, toKey: 'b', direction: 1);
      expect(swap.old, same(old));
      final line = restingLine(0, 0, 400);
      expect(swap.outLines([line], 300).single.y, closeTo(400, 1e-9));
      expect(swap.outLines([line], 300).single.set, 1);
      var t = 0.0;
      var lastAlpha = 1.0;
      while (swap.leaving && t < 3) {
        swap.step(dt, inReady: true);
        t += dt;
        expect(swap.outAlpha, lessThanOrEqualTo(lastAlpha + 1e-9));
        lastAlpha = swap.outAlpha;
        // never two legible songs in the same rows
        if (swap.inAlpha > 0) expect(swap.outAlpha, lessThanOrEqualTo(FocusLyricSwap.inGate + 0.01));
      }
      expect(swap.outLift, 1);
      expect(t, lessThan(1));
      for (var i = 0; i < 60; i++) {
        swap.step(dt, inReady: true);
      }
      expect(swap.inKey, isNull);
      expect(FocusLyricSwap.totalSec, inInclusiveRange(0.2, 1.2));
    });

    test('keeps every leaving line while the coming song waits unseen', () {
      const max = 16;
      FocusLineState line(int i, double y, double alpha, [int set = 0]) =>
          restingLine(i, i - 2, y).copyWith(entryOp: alpha, set: set);
      final leaving = [for (var i = 0; i < 12; i++) line(i, 300 + i * 30, 0.6, 1)];
      final coming = [for (var i = 0; i < 14; i++) line(i, 420 + i * 30, 0)];
      final packed = focusSwapLines(coming, leaving, max);
      expect(packed.length, 12);
      expect(packed.every((l) => l.set == 1), isTrue);
      final shown = [for (var i = 0; i < 14; i++) line(i, 420 + i * 30, 0.3)];
      final both = focusSwapLines(shown, leaving, max);
      expect(both.length, max);
      expect(both.where((l) => l.set == 1).length, greaterThanOrEqualTo(max ~/ 2));
      expect(both.any((l) => l.set == 0), isTrue);
    });
  });
}
