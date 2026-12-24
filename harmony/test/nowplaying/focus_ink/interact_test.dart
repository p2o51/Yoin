import 'dart:ui';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/nowplaying/focus_ink/ink_motion.dart';
import 'package:yoin/nowplaying/focus_ink/ink_params.dart';
import 'package:yoin/nowplaying/focus_ink/interact.dart';
import 'package:yoin/nowplaying/focus_ink/stage_geometry.dart';

import 'focus_support.dart';

void main() {
  final a = List.filled(24, 0.0);
  final b = List.filled(24, 0.0);
  final c = List.filled(24, 0.0);
  const frame = FocusLyricFrame(winTop: 500, winBottom: 800, row1: 700, lyricX: 28, lyricWidth: 356);
  final metrics = sameLines(20, 34, 300);
  final before = [for (var i = 4; i <= 9; i++) restingLine(i, i - 5, 500.0 + (i - 4) * 47)];

  test('spreads a ring from the key, pushing out on play and drawing in on pause', () {
    FocusInkInteractions()
      ..ripple(100, 700, FocusRipple.play)
      ..step(0.5, playing: true)
      ..fill(a, b, c);
    expect(b[0], 2);
    expect(a[2], closeTo(120, 0.5));
    expect(a[3], 46);
    expect(b[2], greaterThan(0));
    FocusInkInteractions()
      ..ripple(100, 700, FocusRipple.pause)
      ..step(0.5, playing: false)
      ..fill(a, b, c);
    expect(b[2], lessThan(0));
  });

  test('sweeps right for next and left for previous, on a faster ring', () {
    FocusInkInteractions()
      ..ripple(200, 700, FocusRipple.next)
      ..ripple(200, 700, FocusRipple.previous)
      ..step(0.25, playing: true)
      ..fill(a, b, c);
    expect(a[2], closeTo(240 * 2.2 * 0.25, 0.5));
    expect(c[0], greaterThan(0));
    expect(c[4], lessThan(0));
  });

  test('drags the ink with the lyrics when a line is tapped', () {
    final ix = FocusInkInteractions()
      ..seekLine(before, metrics, frame, fromIdx: 5, toIdx: 8, settledY: (i) => 547.0 + (i - 8) * 47, reduced: false);
    final glide = ix.seek!;
    expect(glide.period, closeTo(FocusInkParams.scrollSec + 0.07 * 2, 1e-9));
    ix.fill(a, b, c);
    expect(b[0], 1);
    expect(a[2], 118);
    expect(b[1], lessThan(0));
    expect(b[2], greaterThan(0));
    expect(b[2].abs(), lessThanOrEqualTo(2.6 * 2 / (glide.period + 0.6) + 1e-3));
    final far = FocusInkInteractions()
      ..seekLine(before, metrics, frame, fromIdx: 5, toIdx: 19, settledY: (_) => null, reduced: false);
    expect(far.seek!.period, closeTo(FocusInteractParams.seekMaxSec, 1e-9));
  });

  test('glides the lines from where they were to their new places', () {
    final ix = FocusInkInteractions()
      ..seekLine(before, metrics, frame, fromIdx: 5, toIdx: 7, settledY: (i) => 547.0 + (i - 7) * 47, reduced: false);
    final after = [for (var i = 6; i <= 11; i++) restingLine(i, i - 7, 500.0 + (i - 6) * 47)];
    double y(List<FocusLineState> l, int i) => l.firstWhere((l) => l.index == i).y;
    final t0 = focusSeekLines(after, ix.seek);
    expect(y(t0, 7), closeTo(y(before, 7), 1e-3));
    expect(y(t0, 11), greaterThan(y(after, 11)));
    for (var i = 0; i < 200; i++) {
      ix.step(1 / 120, playing: true);
    }
    final done = focusSeekLines(after, ix.seek);
    for (final l in after) {
      expect(y(done, l.index), closeTo(l.y, 0.5));
    }
  });

  test('the settled places are where the lines rest once the line is current', () {
    const clock = FixedClock(20);
    final settled = focusSeekSettled(clock, metrics, frame, 7, controlsShown: 0);
    final rest = focusLineStates(clock, metrics, frame, clock.startSec(7) + 2);
    expect(settled[7], closeTo(rest.firstWhere((l) => l.index == 7).y, 0.01));
  });

  test('slows the pool to a quarter when paused', () {
    final ix = FocusInkInteractions();
    void run(int n, bool playing) {
      for (var i = 0; i < n; i++) {
        ix.step(1 / 120, playing: playing);
      }
    }

    run(144, false);
    expect(ix.flowK, inExclusiveRange(0.25, 0.3));
    run(600, false);
    expect(ix.flowK, closeTo(FocusInteractParams.pauseFlow, 1e-3));
    run(600, true);
    expect(ix.flowK, closeTo(1, 1e-3));
  });

  test('cuts with a fade-in and moves no ink with reduced motion', () {
    final ix = FocusInkInteractions()
      ..seekLine(before, metrics, frame, fromIdx: 5, toIdx: 8, settledY: (_) => 0, reduced: true);
    expect(ix.active, isFalse);
    expect(ix.seek, isNull);
    expect(ix.reducedFade, 0);
    for (var i = 0; i < 43; i++) {
      ix.step(1 / 120, playing: true);
    }
    expect(ix.reducedFade, closeTo(1, 1e-6));
  });

  test('keeps at most six impulses, and lets them go', () {
    final ix = FocusInkInteractions();
    for (var i = 0; i < 9; i++) {
      ix.push(10.0 * i, 100, total: 24, sg: 70, period: 0.6);
    }
    expect(ix.count, FocusInteractParams.maxImpulses);
    for (var i = 0; i < 1500; i++) {
      ix.step(1 / 120, playing: true);
    }
    expect(ix.active, isFalse);
  });

  group('taps', () {
    const clock = FixedClock(20);
    FocusLyricTap? tap(double x, double y) => focusLyricTap(before, metrics, frame, x, y, clock);

    test('mean the line drawn under the finger', () {
      final on = tap(100, 555)!;
      expect(on.line, 5);
      expect(on.startMs, 23000);
      expect(on.onText, isTrue);
      // beside the words, in the line's row
      expect(tap(350, 555)!.onText, isFalse);
      // the gap between two lines belongs to the nearer one
      expect(tap(100, 584)!.line, 5);
      expect(tap(5, 555), isNull);
      expect(tap(100, 460), isNull);
    });

    test('pass a line all but gone', () {
      final gone = [before.first.copyWith(opacityIn: .2), ...before.skip(1)];
      expect(focusLyricTap(gone, metrics, frame, 100, 515, clock), isNull);
    });

    FocusTapAction act({
      double stage = 1,
      bool controls = false,
      bool cover = false,
      bool column = true,
      double shown = 1,
      FocusLyricTap? line,
    }) => focusTapAction(
      stageProgress: stage,
      poolActive: true,
      onControls: controls,
      onCover: cover,
      onColumn: column,
      controlsShown: shown,
      line: line,
    );

    test('go to the controls, the cover, a line, or the ink, in that order', () {
      final words = tap(100, 555);
      final row = tap(350, 555);
      expect(act(stage: .9, line: words), FocusTapAction.pass);
      expect(act(controls: true, line: words), FocusTapAction.pass);
      expect(act(cover: true), FocusTapAction.pass);
      expect(act(cover: true, line: row), FocusTapAction.pass);
      expect(act(cover: true, line: words), FocusTapAction.seek);
      expect(act(line: row, shown: 0), FocusTapAction.seek);
      expect(act(shown: 0), FocusTapAction.summon);
      expect(act(shown: 0, column: false), FocusTapAction.summon);
      expect(act(), FocusTapAction.stir);
      expect(act(column: false), FocusTapAction.none);
    });

    test('near play are the controls\' while they show or fade', () {
      const controls = Rect.fromLTRB(63, 1700, 1017, 2030);
      bool on(double y, double shown, [Rect? r = controls]) => focusTapOnControls(300, y, r, shown: shown, margin: 42);
      expect(on(1800, 1), isTrue);
      expect(on(1670, 1), isTrue);
      expect(on(1670, 0.3), isTrue);
      expect(on(1670, 0), isFalse);
      expect(on(1500, 1), isFalse);
      expect(on(1800, 1, null), isFalse);
    });
  });

  test('a double tap never unlikes', () {
    final gate = FocusLikeGate();
    bool like(String id, bool starred, int now) => gate.shouldLike(id, starred: starred, nowMs: now);
    expect(like('a', true, 0), isFalse);
    expect(like('a', true, 10000), isFalse);
    expect(like('b', false, 0), isTrue);
    expect(like('b', false, 400), isFalse);
    expect(like('b', true, 800), isFalse);
    expect(like('b', false, 5000), isTrue);
    expect(like('c', false, 5100), isTrue);
  });
}
