import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/nowplaying/focus_ink/ink_motion.dart';
import 'package:yoin/nowplaying/focus_ink/ink_text.dart';
import 'package:yoin/nowplaying/focus_ink/lyric_scroll.dart';
import 'package:yoin/nowplaying/focus_ink/song_clock.dart';
import 'package:yoin/nowplaying/focus_ink/stage_geometry.dart';

import 'focus_support.dart';

const _lines = 60;
const _clock = FixedClock(_lines, lineSec: 3.2, first: 2);
// one, two and three rows
final _metrics = [for (var i = 0; i < _lines; i++) FocusLineMetric(34.0 * (1 + i % 3), 300)];
const _frame = FocusLyricFrame(winTop: 400, winBottom: 760, row1: 640, lyricX: 28, lyricWidth: 356);
const _dt = 1 / 60;

/// Plays a time per frame and keeps each frame's lines.
class _Run {
  final scroll = FocusLyricScroll();
  final frames = <List<FocusLineState>>[];
  final place = <double>[];

  void step(
    double sec, {
    required bool scrubbing,
    bool jumped = false,
    bool reduced = false,
    FocusLineRange? held,
    bool old = false,
  }) {
    final at = old
        ? double.nan
        : scroll.step(
            _dt,
            _clock,
            sec,
            scrubbing: scrubbing,
            jumped: jumped,
            reduced: reduced,
            held: held,
            above: 2,
            below: 3,
          );
    frames.add(
      focusLineStates(_clock, _metrics, _frame, sec, reducedMotion: reduced, scroll: at, calmBefore: scroll.calmBefore),
    );
    place.add(at.isNaN ? focusScrollPose(_clock, sec, calmBefore: scroll.calmBefore) : at);
  }

  bool _seen(FocusLineState l) => l.opacityIn * l.entryOp * (1 - l.soak) > 0.05;

  /// The most a line in sight moves between two frames (dp).
  double maxStep([int from = 1]) {
    var most = 0.0;
    for (var f = from; f < frames.length; f++) {
      final was = {for (final l in frames[f - 1].where(_seen)) l.index: l.y};
      for (final l in frames[f].where(_seen)) {
        final y = was[l.index];
        if (y != null && (l.y - y).abs() > most) most = (l.y - y).abs();
      }
    }
    return most;
  }

  /// The finger reports every other frame.
  void drag(double from, double to, int count, {bool reduced = false, bool old = false}) {
    for (var f = 0; f < count; f++) {
      step(from + (to - from) * (f ~/ 2 * 2) / (count - 1), scrubbing: true, reduced: reduced, old: old);
    }
  }

  void play(double from, int count, {bool old = false}) {
    for (var f = 0; f < count; f++) {
      step(from + f * _dt, scrubbing: false, old: old);
    }
  }
}

void main() {
  test('slides with the finger instead of stepping from line to line', () {
    for (final (from, to) in [(20.0, 90.0), (120.0, 60.0)]) {
      final now = _Run()
        ..play(from - 1, 60)
        ..drag(from, to, 110);
      final before = _Run()
        ..play(from - 1, 60, old: true)
        ..drag(from, to, 110, old: true);
      expect(before.maxStep(), greaterThan(80));
      expect(now.maxStep(), lessThan(36));
      expect((now.place.last - _clock.lineAt(to)).abs(), lessThan(2.5));
    }
  });

  test('settles without a jump, and plays on from there', () {
    final r = _Run()
      ..play(19, 60)
      ..drag(20, 70.3, 90);
    final released = r.frames.length;
    r.play(70.3, 240);
    expect(r.maxStep(released), lessThan(36));
    expect(r.scroll.on, isFalse);
    expect(r.maxStep(r.frames.length - 180), lessThan(12));
    expect(r.place.last, closeTo(_clock.lineAt(70.3 + 239 * _dt), 1));
  });

  test('rests in exactly the clock\'s pose when it hands back', () {
    final sec = _clock.startSec(20) + 1.4;
    final r = _Run()..drag(30, sec, 40);
    for (var f = 0; r.scroll.on && f < 300; f++) {
      r.step(sec, scrubbing: false);
    }
    expect(r.scroll.on, isFalse);
    List<FocusLineState> seen(List<FocusLineState> l) =>
        l.where((l) => l.opacityIn * l.entryOp * (1 - l.soak) > 0.02).toList();
    final carried = seen(r.frames[r.frames.length - 2]);
    final own = seen(r.frames.last);
    expect(carried.map((l) => l.index), own.map((l) => l.index));
    for (var i = 0; i < own.length; i++) {
      expect(carried[i].y, closeTo(own[i].y, 0.5));
      expect(carried[i].cur, closeTo(own[i].cur, 0.02));
    }
    expect(r.frames.last.any((l) => l.exitOn && l.soak < 1), isFalse);
  });

  test('makes no ink of the lines it passes', () {
    final r = _Run()..drag(20, 90, 80);
    expect(r.frames.skip(1).every((f) => !f.any((l) => l.exitOn || l.entry > 0)), isTrue);
  });

  test('never leaves the lines whose glyphs are drawn on a sweep across the song', () {
    // the drawing is twelve frames behind the finger
    for (final (from, to) in [(3.0, 190.0), (190.0, 3.0)]) {
      final r = _Run();
      final asked = <FocusLineRange>[];
      final at = _clock.lineAt(from);
      var held = FocusLineRange((at - 4).clamp(0, _lines - 1), (at + 5).clamp(0, _lines - 1));
      for (var f = 0; f < 60; f++) {
        final sec = from + (to - from) * (f / 21).clamp(0, 1);
        asked.add(focusCarriedWindow(_clock.lineAt(sec), above: 2, below: 3, lineCount: _lines));
        if (asked.length > 12) held = asked.removeAt(0);
        r.step(sec, scrubbing: f < 22, held: held);
        final shown = r.frames.last.where((l) => l.opacityIn * l.entryOp > 0.05 && l.rel >= -1 && l.rel <= 2);
        expect(shown, isNotEmpty, reason: 'frame $f');
        expect(shown.every((l) => held.contains(l.index)), isTrue, reason: 'frame $f of $held');
      }
      expect(r.place.last, closeTo(_clock.lineAt(to), 0.6));
    }
  });

  test('keeps the rows in place when it skips ahead', () {
    final r = _Run()
      ..step(3, scrubbing: false)
      ..step(170, scrubbing: true);
    final moved = r.place[1] - r.place[0];
    expect(moved - moved.roundToDouble(), closeTo(0, 0.35));
    expect(_clock.lineAt(170) - r.place[1], lessThanOrEqualTo(5.01));
  });

  test('cuts to the line with reduced motion', () {
    final r = _Run()..drag(20, 60, 30, reduced: true);
    for (final f in r.frames) {
      expect(f.firstWhere((l) => l.rel == 0).cur, 1);
    }
    expect(r.place.last, closeTo(_clock.lineAt(60 - 40 / 29), 1));
  });

  test('slides to a seek too when the song jumps', () {
    final r = _Run()..play(30, 60);
    final at = r.frames.length;
    r.step(80, scrubbing: false, jumped: true);
    expect(r.scroll.on, isTrue);
    r.play(80 + _dt, 90);
    expect(r.scroll.on, isFalse);
    expect(r.maxStep(at + 1), lessThan(80));
  });

  group('the song clock', () {
    const song = FixedClock(5, lineSec: 2);

    test('does not run on to another lyric when the player stalls', () {
      expect(song.interpolatedTime(1, 1.2), closeTo(1.2, 0.0001));
      expect(song.lineAt(song.interpolatedTime(1.95, 9)), 0);
      expect(song.lineAt(song.interpolatedTime(2, 2.1)), 1);
    });

    test('runs on between reports, draws near a small error, and jumps to a far one', () {
      final c = FocusStageClock();
      double step(int ms, double now) => c.step(dt: _dt, reportedMs: ms, playing: true, nowSec: now, lyrics: song);
      expect(step(1000, 0), 1);
      expect(c.jumped, isFalse);
      expect(step(1000, _dt), closeTo(1 + _dt, 1e-9));
      expect(step(1100, 2 * _dt), closeTo(1 + _dt + (1.1 - 1 - _dt) * .25, 1e-9));
      expect(c.jumped, isFalse);
      expect(step(5000, 3 * _dt), 5);
      expect(c.jumped, isTrue);
    });

    test('a tapped line holds against the player\'s stale reports', () {
      final c = FocusStageClock()..step(dt: _dt, reportedMs: 1000, playing: true, nowSec: 0, lyrics: song);
      c.seekTo(6, 0);
      expect(song.lineAt(c.songSec), 3);
      expect(c.step(dt: _dt, reportedMs: 1300, playing: true, nowSec: .3, lyrics: song), greaterThan(6));
      expect(c.jumped, isFalse);
      // it arrives: taken as any small correction
      c.step(dt: _dt, reportedMs: 6050, playing: true, nowSec: .5, lyrics: song);
      expect(c.jumped, isFalse);
      // past the hold a far report counts again
      c.step(dt: _dt, reportedMs: 1000, playing: true, nowSec: 1.6, lyrics: song);
      expect(c.jumped, isTrue);
    });

    test('follows the finger exactly while scrubbing', () {
      final c = FocusStageClock()..step(dt: _dt, reportedMs: 1000, playing: true, nowSec: 0, lyrics: song);
      expect(c.step(dt: _dt, reportedMs: 7300, playing: true, nowSec: _dt, lyrics: song, scrubbing: true), 7.3);
      expect(c.jumped, isFalse);
    });

    test('lets the current line settle after a pause, then holds', () {
      final c = FocusStageClock();
      const slow = FixedClock(5, lineSec: 10);
      var at = c.motion(slow, 10.2, _dt, playing: true, carried: false);
      expect(at, 10.2);
      for (var i = 0; i < 300; i++) {
        at = c.motion(slow, 10.2, _dt, playing: false, carried: false);
      }
      expect(at, closeTo(12.4, 1e-9));
      // on play the song catches up: never back
      expect(c.motion(slow, 10.3, _dt, playing: true, carried: false), closeTo(12.4, 1e-9));
      expect(c.motion(slow, 12.6, _dt, playing: true, carried: false), 12.6);
      expect(c.motion(slow, 3, _dt, playing: true, carried: true), 3);
    });
  });
}
