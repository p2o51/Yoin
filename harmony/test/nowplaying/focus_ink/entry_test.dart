import 'dart:math' as math;

import 'package:flutter/physics.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/nowplaying/focus_ink/entry.dart';
import 'package:yoin/nowplaying/focus_ink/ink_motion.dart';
import 'package:yoin/nowplaying/focus_ink/track_change.dart';
import 'package:yoin/theme/motion.dart';
import 'package:yoin/theme/tokens.dart';

import 'focus_support.dart';

typedef _Frame = ({double t, double app, double e, FocusHandover ho, List<double> cover});

void main() {
  const rest = [24.0, 110.0, 300.0, 300.0];
  const full = [0.0, 0.0, 412.0, 412.0];

  group('the timeline', () {
    test('is the app card at rest and Focus at one', () {
      final at0 = focusEntry(0);
      expect([at0.geo, at0.melt, at0.fray], [0, 0, 0]);
      expect(focusEntryRect(rest, full, at0), rest);
      final at1 = focusEntry(1);
      expect(at1.on, isFalse);
      expect([at1.geo, at1.melt], [1, 1]);
      for (final v in [at1.soak, at1.spin, at1.stir]) {
        expect(v, closeTo(0, 1e-5));
      }
      expect(focusEntryRect(rest, full, at1), full);
    });

    test('runs in its order', () {
      FocusEntry at(double sec) => focusEntry(sec / focusEntryRefSec);
      final r = focusEntryRect(rest, full, at(0.14));
      expect(r[2], lessThan(rest[2]));
      expect(r[1], greaterThan(rest[1]));
      expect(at(0.30).chrome, closeTo(1, 1e-6));
      expect(at(0.5 * focusEntryRefSec).oldLyrics, closeTo(1, 1e-6));
      expect(at(0.05).oldLyrics, closeTo(0, 1e-6));
      expect(at(0.6).melt, greaterThan(at(0.6).geo));
      expect(at(0.45).fray, closeTo(1, 1e-6));
      expect(at(0.12).geo, lessThan(0.02));
      expect(at(0.35 * focusEntryRefSec).soak, closeTo(1, 0.01));
      expect(at(0.08).soak, closeTo(0, 1e-4));
      for (var k = 1; k <= 19; k++) {
        final en = focusEntry(k / 20);
        final [damp, ink] = focusEntryFronts(en, focusEntryRect(rest, full, en), 412, 915);
        expect(damp, greaterThanOrEqualTo(ink));
      }
      final en = at(0.45);
      expect(en.lyr(0), greaterThan(en.lyr(1)));
      expect(en.lyr(1), greaterThan(en.lyr(2)));
      expect(at(0.45 + 0.06 * focusEntryRefSec).lyr(1), closeTo(en.lyr(0), 1e-4));
      bool partly(double v) => v >= 0.2 && v <= 0.8;
      expect(
        [for (var k = 1; k < 100; k++) focusEntry(k / 100)].any((x) => partly(x.oldLyrics) && partly(x.lyr(0))),
        isTrue,
      );
    });

    test('moves one way', () {
      var prev = focusEntry(0);
      for (var i = 1; i <= 200; i++) {
        final en = focusEntry(i / 200);
        expect(en.melt, greaterThanOrEqualTo(prev.melt - 1e-6));
        expect(en.geo, greaterThanOrEqualTo(prev.geo - 1e-6));
        expect(en.ink, greaterThanOrEqualTo(prev.ink - 1e-6));
        expect(en.damp, greaterThanOrEqualTo(prev.damp - 1e-6));
        prev = en;
      }
    });

    test('surfaces a line with the ink, but never waits for a far front', () {
      final line = restingLine(3, 0, 500, centre: 20);
      final early = focusEntry(0.24);
      final cover = focusEntryRect(rest, full, early);
      final foot = cover[1] + cover[3];
      expect(focusEntryLines([line], early, cover, inkFront: 0, dir: 1).single.entryOp, closeTo(0, 1e-6));
      expect(focusEntryLines([line], early, cover, inkFront: 520 - foot + 200, dir: 1).single.entryOp, greaterThan(0));
      final later = focusEntry(0.5);
      final far = focusEntryLines([line], later, focusEntryRect(rest, full, later), inkFront: 0, dir: 1).single;
      expect(far.entryOp, greaterThan(0.5));
      expect(far.entry, greaterThan(0));
    });

    test('stirs once at the cover\'s edge, not over a track change', () {
      final en = focusEntry(.6);
      final stirs = focusEntryStirs(const [], en, full, trackOn: false);
      expect(stirs.single.amp, greaterThan(0));
      expect(focusEntryStirs(const [], en, full, trackOn: true), isEmpty);
      expect(focusEntryStirs(const [], focusEntry(.6, reduced: true), full, trackOn: false), isEmpty);
      expect(focusEntryStirs(const [], focusEntry(1), full, trackOn: false), isEmpty);
    });
  });

  group('the hand-off', () {
    const dt = 1 / 120;
    const focusCover = [52.0, 70.0, 308.0, 308.0];
    double appSpring(double t, double from, double to) => to + (from - to) * (1 + 30 * t) * math.exp(-30 * t);
    List<double> appCoverAt(double f) => [for (var i = 0; i < 4; i++) rest[i] + (focusCover[i] - rest[i]) * f];

    List<_Frame> run(FocusInkHandoff h, double from, double to, double seconds) {
      final out = <_Frame>[];
      var t = 0.0;
      while (t < seconds) {
        t += dt;
        final app = appSpring(t, from, to);
        final e = h.step(app, dt, reduced: false, appCover: appCoverAt(app), appLyricsTop: 440);
        out.add((
          t: t,
          app: app,
          e: e,
          ho: focusHandover(e, artReady: true, hasLyrics: true, glyphsFailed: false, poolReady: true),
          cover: focusEntryRect(h.restCover!, full, h.entry(reduced: false)),
        ));
      }
      return out;
    }

    FocusInkHandoff atRest() => FocusInkHandoff()..step(0, dt, reduced: false, appCover: rest, appLyricsTop: 520);

    test('sinks the app card from the first frame, never growing first', () {
      final h = atRest();
      expect(h.restCover, rest);
      final frames = run(h, 0, 1, 2.2);
      expect(frames.first.ho.drawing, isTrue);
      expect(frames.first.ho.coverOwned, 1);
      for (var i = 0; i < 4; i++) {
        expect(frames.first.cover[i], closeTo(rest[i], 1));
      }
      for (final f in frames) {
        if (f.app > 0.001) expect(f.ho.coverOwned, 1);
        if (f.t < 0.09) {
          expect(f.cover[2], lessThanOrEqualTo(rest[2] + 1e-3));
          expect(f.cover[1], greaterThanOrEqualTo(rest[1] - 1e-3));
        }
      }
      expect(frames.where((f) => f.t >= 0.33).every((f) => f.ho.lyricsOwned >= 0.999), isTrue);
      expect(frames.firstWhere((f) => f.e >= 1).t, inInclusiveRange(0.52, 0.60));
      expect(frames.last.cover, full);
      for (var i = 1; i < frames.length; i++) {
        for (var k = 0; k < 4; k++) {
          expect((frames[i].cover[k] - frames[i - 1].cover[k]).abs(), lessThan(4));
        }
      }
    });

    test('leaves faster', () {
      final h = atRest();
      run(h, 0, 1, 2.2);
      final back = run(h, 1, 0, 1.5);
      final lastDrawn = back.lastWhere((f) => f.ho.drawing);
      for (var i = 0; i < 4; i++) {
        expect(lastDrawn.cover[i], closeTo(rest[i], 2));
      }
      expect(back.every((f) => !f.ho.drawing || f.ho.coverOwned == 1), isTrue);
      expect(back.firstWhere((f) => f.e <= 0).t, inInclusiveRange(0.15, 0.30));
      expect(back[2].cover[2], lessThan(full[2] - 0.5));
      expect(back.firstWhere((f) => f.app < 0.01).ho.drawing, isTrue);
      expect(back.last.ho.drawing, isFalse);
    });

    test('turns round mid-way without a seam', () {
      final h = atRest();
      final enter = run(h, 0, 1, 0.27);
      final turned = run(h, enter.last.app, 0, 1.5);
      final all = [...enter, ...turned];
      for (var i = 1; i < all.length; i++) {
        expect((all[i].e - all[i - 1].e).abs(), lessThanOrEqualTo(dt * 14));
      }
      expect(turned.last.ho.drawing, isFalse);
    });

    test('cross-fades quickly when animations are off', () {
      final h = FocusInkHandoff();
      var t = 0.0;
      while (h.e < 1 && t < 2) {
        t += dt;
        h.step(1, dt, reduced: true, appCover: rest, appLyricsTop: 0);
      }
      expect(t, inInclusiveRange(0.33, 0.5));
    });

    test('keeps its progress and latches the new window when the window turns', () {
      final h = FocusInkHandoff()..step(0, dt, reduced: false, appCover: rest, appLyricsTop: 500);
      for (var i = 0; i < 120; i++) {
        h.step(1, dt, reduced: false, appCover: focusCover, appLyricsTop: 500);
      }
      expect(h.e, 1);
      expect(h.focusLyricsTop, 500);
      h.relayout();
      expect(h.restCover, isNull);
      h.step(1, dt, reduced: false, appCover: focusCover, appLyricsTop: 96);
      expect(h.e, 1);
      expect(h.focusLyricsTop, 96);
    });

    test('wants the shown cover again when skipped away and back', () {
      String? held(String key, String? pending, String? shown) => focusHeldArt(key, pending, shown, (s) => s);
      expect(held('first', 'next', 'first'), 'first');
      expect(held('next', 'next', 'first'), 'next');
      expect(held('third', 'next', 'first'), isNull);
    });
  });

  group('the way out', () {
    const dt = 1 / 60;
    FocusInkHandoff inFocus() {
      final h = FocusInkHandoff();
      for (var i = 0; i < 200; i++) {
        h.step(1, dt, reduced: false);
      }
      return h;
    }

    List<double> run(FocusInkHandoff h, double focus, int frames, [int hz = 60]) => [
      for (var i = 0; i < frames; i++) h.step(focus, 1 / hz, reduced: false),
    ];

    final lines = [
      for (var rank = -2; rank <= 12; rank++)
        restingLine(rank + 2, rank, 120.0 + rank * 42, centre: 16).copyWith(exitOn: rank < -1),
    ];
    FocusLineState rel(List<FocusLineState> l, int r) => l.firstWhere((l) => l.rel == r);

    test('moves the block to the measured row and hands it off once', () {
      var center = 136.0;
      var alpha = 1.0;
      for (var i = 100; i >= 0; i--) {
        final en = focusEntry(i / 100, outward: true);
        final shifted = focusReturnLines(lines, en.lyricReturnProgress, (r) => 320.0 + r * 42);
        final current = rel(shifted, 0);
        expect(current.yCenter, greaterThanOrEqualTo(center));
        expect(rel(shifted, 1).yCenter - current.yCenter, closeTo(42, 0.001));
        center = current.yCenter;
        final ho = focusHandover(
          en.e,
          artReady: true,
          hasLyrics: true,
          glyphsFailed: false,
          poolReady: true,
          outward: true,
        );
        expect(ho.lyricsOwned, lessThanOrEqualTo(alpha));
        alpha = ho.lyricsOwned;
        if (i <= 32) expect(center, closeTo(320, 0.001));
        expect(focusReturnLines(lines, en.lyricReturnProgress, (_) => double.nan), lines);
      }
      expect(alpha, 0);
    });

    test('lines the list has no row for keep their distance', () {
      for (var step = 1; step <= 10; step++) {
        final shifted = focusReturnLines(lines, step / 10, (r) => r.abs() <= 1 ? 180.0 + r * 84 : double.nan)
          ..sort((a, b) => a.rel.compareTo(b.rel));
        for (var i = 1; i < shifted.length; i++) {
          expect(shifted[i].yCenter - shifted[i - 1].yCenter, greaterThanOrEqualTo(42 - 0.001));
        }
      }
    });

    test('the list takes over only after the lines have landed', () {
      for (var i = 100; i >= 0; i--) {
        final en = focusEntry(i / 100, outward: true);
        if (focusReturnInkShare(en.e) < 1) expect(en.lyricReturnProgress, 1);
      }
    });

    test('runs on the stage\'s settle spring at any refresh rate', () {
      final spring = SpringSimulation(YoinSprings.of(MotionTokens.stageSettle), 1, 0, 0);
      for (final hz in [60, 90, 120]) {
        final exit = run(inFocus(), 0, hz ~/ 2, hz);
        for (final (f, x) in exit.indexed) {
          expect(x, closeTo(math.max(0, spring.x((f + 1) / hz)), 0.02), reason: '$hz Hz, frame $f');
        }
        expect(exit.last, 0);
      }
    });

    test('moves from its first frame, and never jumps', () {
      final h = inFocus();
      var last = h.entry(reduced: false).geo;
      final steps = [
        for (var i = 0; i < 30; i++)
          () {
            h.step(0, dt, reduced: false);
            final now = h.entry(reduced: false).geo;
            final d = last - now;
            last = now;
            return d;
          }(),
      ];
      expect(steps.first, greaterThan(0.05));
      expect(last, 0);
      expect(steps.every((s) => s >= 0 && s < 0.3), isTrue);
      expect(focusEntry(0.97, outward: true).lyricReturnProgress, greaterThan(0));
    });

    test('an entry caught half-way turns round at its own speed', () {
      for (final hz in [60, 90, 120]) {
        final h = FocusInkHandoff();
        final inward = run(h, 1, hz ~/ 4, hz);
        final speed = inward.last - inward[inward.length - 2];
        final out = run(h, 0, hz, hz);
        expect((out[0] - inward.last - speed).abs(), lessThan(0.6 * 60 / hz * 0.3 + 0.02));
        expect(out.last, 0);
      }
    });

    test('leaving caught half-way comes back in without a jump', () {
      final h = inFocus();
      run(h, 0, 6);
      final back = run(h, 1, 60);
      expect(back.last, 1);
      for (var i = 1; i < back.length; i++) {
        expect((back[i] - back[i - 1]).abs(), lessThan(0.12));
      }
    });

    test('reduced motion cross-fades over its own time', () {
      final h = inFocus();
      final out = [for (var i = 0; i < 24; i++) h.step(0, dt, reduced: true)];
      expect(out.last, closeTo(0, 0.01));
      expect(out[10], greaterThan(0.4));
    });
  });

  test('late lyrics replay the lines\' part of the entry; a re-lay does not', () {
    FocusTrackLyrics song(String key) => FocusTrackLyrics(key: key, starts: const [0, 4], layouts: const []);
    final arrival = FocusEntryArrival();
    final open = focusEntry(1);
    final first = song('a');
    expect(arrival.step(first, open, 0.1, ready: false, plain: false), same(open));
    final en = arrival.step(first, open, 0.1, ready: true, plain: false);
    expect(en.e, closeTo(0.1 / focusEntrySec, 1e-9));
    for (var i = 0; i < 6; i++) {
      arrival.step(first, open, 0.1, ready: true, plain: false);
    }
    expect(arrival.running, isFalse);
    expect(arrival.step(song('a'), open, 0.1, ready: true, plain: false), same(open));
    arrival.step(song('b'), open, 0.1, ready: true, plain: false);
    expect(arrival.running, isTrue);
    // leaving takes the lines with the stage
    final out = focusEntry(.9, outward: true);
    expect(arrival.step(first, out, 0.1, ready: true, plain: false), same(out));
    // under a track change or reduced motion there is no replay
    expect(FocusEntryArrival().step(first, open, 0.1, ready: true, plain: true), same(open));
  });

  test('Focus waits for the player to rise, and is dropped while it leaves', () {
    expect(focusEntryDecision(risen: false, leaving: false), FocusEntryDecision.afterRise);
    expect(focusEntryDecision(risen: true, leaving: false), FocusEntryDecision.now);
    expect(focusEntryDecision(risen: true, leaving: true), FocusEntryDecision.drop);
    expect(focusEntryDecision(risen: false, leaving: true), FocusEntryDecision.drop);
  });
}
