import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/nowplaying/focus_ink/ink_math.dart';
import 'package:yoin/nowplaying/focus_ink/ink_motion.dart';
import 'package:yoin/nowplaying/focus_ink/ink_params.dart';
import 'package:yoin/nowplaying/focus_ink/ink_text.dart';
import 'package:yoin/nowplaying/focus_ink/stage_geometry.dart';

import 'focus_support.dart';

/// The lines' timing, against Android's FocusInkMotionTest.
void main() {
  const clock = FixedClock(20);
  final metrics = sameLines(20, 27 * 1.24, 200);
  // the prototype's phone (412 x 915): window from 495, PAUSE row at 694
  const frame = FocusLyricFrame(winTop: 495, winBottom: 808, row1: 694, lyricX: 28, lyricWidth: 356);

  List<FocusLineState> at(double t, {bool reduced = false, FocusTrackPhase track = FocusTrackPhase.none}) =>
      focusLineStates(clock, metrics, frame, t, reducedMotion: reduced, track: track);
  FocusLineState rel(List<FocusLineState> lines, int r) => lines.singleWhere((l) => l.rel == r);

  test('keeps three sung lines and the full tablet window', () {
    final tablet = frame.copyWith(winTop: 90, winBottom: 735, row1: 711, history: 3, edgeFade: 1);
    final lines = focusLineStates(clock, metrics, tablet, clock.startSec(5) + 0.2);
    expect(rel(lines, -4).exitOn, isTrue);
    expect(lines.where((l) => l.rel >= -3 && l.rel <= -1 && !l.exitOn).length, 3);
    expect(lines.any((l) => l.rel >= 7), isTrue);
    final settled = focusLineStates(clock, metrics, tablet, clock.startSec(5) + 2.0);
    expect(rel(settled, -3).y, closeTo(90, 0.01));
    final original = focusLineStates(clock, metrics, tablet.copyWith(history: 1), clock.startSec(5) + 2.0);
    final step = metrics.first.heightDp * 0.875 + FocusInkParams.gap;
    expect(rel(settled, 0).y, closeTo(rel(original, 0).y + 2 * step, 0.01));
  });

  test('stirs at the new line, even before any line has left', () {
    List<FocusStir> arrival(double period, {bool reduced = false}) {
      final lines = focusLineStates(FixedClock(20, lineSec: period), metrics, frame, .18, reducedMotion: reduced);
      return focusStirs(lines, metrics, frame, trackOn: false);
    }

    final opening = arrival(4);
    expect(opening.length, 2);
    expect(opening.last.cy, greaterThan(opening.first.cy));
    final slow = opening.first;
    expect(slow.amp, greaterThan(0));
    expect(slow.cy, greaterThan(frame.winTop));
    expect(arrival(.5).single.amp, lessThan(slow.amp));
    expect(arrival(4, reduced: true), isEmpty);
    expect(focusStirs(at(2.5), metrics, frame, trackOn: false), isEmpty);
  });

  test('stirs at the lowest entering phrase and varies the current origin', () {
    final lines = at(clock.startSec(5) + .35);
    final current = rel(lines, 0);
    final first = rel(lines, 1).copyWith(entry: .5, opacityIn: 1);
    final last = rel(lines, 2).copyWith(entry: .5, opacityIn: 1);
    final stirs = focusStirs([current, first, last], metrics, frame, trackOn: false);
    expect(stirs.length, 2);
    expect(stirs.last.cy, greaterThan(last.yCenter));
    expect(stirs.last.amp, inInclusiveRange(.01, stirs.first.amp));
    final other = focusStirs([current.copyWith(index: 6)], metrics, frame, trackOn: false);
    expect((stirs.first.cx - other.first.cx).abs(), greaterThan(20));
    expect(focusStirs(at(4.7, reduced: true), metrics, frame, trackOn: false), isEmpty);
  });

  test('limits the stirs during rapid changes and track swaps', () {
    for (final period in [.35, .6, 1.0, 4.6]) {
      final song = FixedClock(20, lineSec: period);
      for (var step = 1; step <= 100; step++) {
        final lines = focusLineStates(song, metrics, frame, period * (4 + step * .05));
        expect(focusStirs(lines, metrics, frame, trackOn: true).length, lessThanOrEqualTo(2));
        expect(focusStirs(lines, metrics, frame, trackOn: false).length, lessThanOrEqualTo(period < .8 ? 2 : 3));
      }
    }
  });

  test('keeps dense lines continuous, and limits overlapping exits', () {
    for (final interval in [0.4, 0.6, 0.8, 1.0]) {
      final fast = FixedClock(metrics.length, lineSec: interval);
      final change = fast.startSec(10);
      final before = {for (final l in focusLineStates(fast, metrics, frame, change - 1e-6)) l.index: l};
      final after = focusLineStates(fast, metrics, frame, change);
      for (final line in after.where((l) => l.index >= 7 && l.index <= 11)) {
        expect(line.y, closeTo(before[line.index]!.y, 0.001));
        expect(line.scale, closeTo(before[line.index]!.scale, 0.001));
      }
      expect(after.where((l) => l.exitOn).length, lessThanOrEqualTo(2));
      expect(after.where((l) => l.exitOn).every((l) => l.stirStrength < 1), isTrue);
    }
  });

  test('eases like the prototype', () {
    expect(focusEase(0), 0);
    expect(focusEase(1), 1);
    expect(focusEase(0.5), closeTo(1 - 0.125, 1e-12));
    expect(sstep(0, 1, 0.5), closeTo(0.5, 1e-12));
    expect(sstep(0, 0.16, 0.5), 1);
  });

  test('rests the line just sung at the window top once the scroll has settled', () {
    final lines = at(5 * 4.6 + FocusInkParams.scrollSec + 0.1);
    final sung = rel(lines, -1);
    final current = rel(lines, 0);
    expect(sung.y, closeTo(495, 0.01));
    expect(current.cur, closeTo(1, 1e-6));
    expect(current.scale, closeTo(1, 1e-6));
    expect(sung.cur, closeTo(0, 1e-6));
    const sR = FocusInkParams.fsRest / FocusInkParams.fsActive;
    expect(current.y, closeTo(495 + 27 * 1.24 * sR + 13, 0.01));
  });

  test('bleeds the leaving line in place at once when the line changes', () {
    final leaving = rel(at(5 * 4.6 + 0.1), -2);
    expect(leaving.exitOn, isTrue);
    expect(leaving.soak, closeTo(0.1 / FocusInkParams.exitDur, 1e-6));
    expect(leaving.start, closeTo(sstep(0, 0.16, 0.1), 1e-6));
    expect(leaving.advX, greaterThan(0));
    final later = at(5 * 4.6 + FocusInkParams.exitDur + 0.05);
    expect(later.any((l) => l.index == leaving.index && l.rel <= -3), isFalse);
  });

  test('gathers the new line out of the ink as it rises behind the pause row', () {
    final entering = at(5 * 4.6 + 0.1).where((l) => l.entry > 0).single;
    expect(entering.rel, greaterThanOrEqualTo(1));
    final settled = at(5 * 4.6 + FocusInkParams.enDur + 0.01).firstWhere((l) => l.index == entering.index);
    expect(settled.entry, 0);
    expect(at(5 * 4.6 + 2).every((l) => l.rel < 1 || l.y < frame.row1 + FocusInkParams.emerge), isTrue);
  });

  test('flattens to the hierarchy', () {
    final lines = at(5 * 4.6 + 2);
    expect(rel(lines, 0).tone, closeTo(0, 1e-9));
    expect(rel(lines, 1).tone, closeTo(0.05, 1e-9));
    expect(rel(lines, -1).tone, closeTo(0.09, 1e-9));
    expect(rel(lines, 2).tone, closeTo(0.05, 1e-9));
    expect(rel(lines, 3).tone, closeTo(0.09, 1e-9));
  });

  test('shows a still frame with reduced motion', () {
    final lines = at(5 * 4.6 + 0.05, reduced: true);
    expect(rel(lines, 0).cur, 1);
    expect(lines.where((l) => l.rel <= -2).every((l) => l.soak == 1), isTrue);
    expect(lines.every((l) => l.entry == 0), isTrue);
  });

  test('follows real timestamps when lines are uneven', () {
    const uneven = FocusLineStarts([0, 1, 1.5, 6, 7]);
    expect(uneven.lineAt(-0.5), -1);
    expect(uneven.lineAt(1.7), 2);
    expect(uneven.lineAt(99), 4);
    final lines = focusLineStates(uneven, metrics.sublist(0, 5), frame, 2);
    expect(lines.firstWhere((l) => l.index == 0).soak, closeTo(0.5 / FocusInkParams.exitDur, 1e-6));
  });

  test('staggers the old words and the new at a track change', () {
    final lines = at(5 * 4.6 + 2, track: const FocusTrackPhase(old: true, m: 0.3));
    expect(lines.every((l) => l.exitOn), isTrue);
    expect(rel(lines, -1).soak, greaterThan(rel(lines, 1).soak));
    final gathering = at(0.9, track: const FocusTrackPhase(incoming: true, m: 0.8));
    expect(gathering.where((l) => l.rel >= -1).every((l) => l.trackEntry && l.entry > 0), isTrue);
  });

  test('hashes like the prototype', () {
    expect(focusHash(''), 0x811C9DC5.toSigned(32));
    expect(focusHash('a'), 0xE40C292C.toSigned(32));
  });

  test('grows a wet line\'s quad on the side its ink drifts', () {
    final lines = at(5 * 4.6 + 1);
    final leaving = rel(lines, -2);
    final box = focusLineBox(leaving, metrics[leaving.index], frame, 2.625);
    expect(focusLineQuad(box, leaving)[2], greaterThan(box[2] + 48));
    final still = rel(lines, 0);
    final b2 = focusLineBox(still, metrics[still.index], frame, 2.625);
    expect(focusLineQuad(b2, still), b2);
    expect(lines.any((l) => l.y > frame.winBottom + 10), isFalse);
  });

  test('keeps a line too tall to wait off the title as it becomes the current one', () {
    final tall = [...metrics]..[1] = const FocusLineMetric(340, 300);
    final phone = frame.copyWith(wholePhraseEntry: true, topGone: 420);
    final from = clock.startSec(1);
    for (var step = 0; step <= 200; step++) {
      final line = focusLineStates(clock, tall, phone, from + step * .01).singleWhere((l) => l.index == 1);
      final over = line.y + tall[1].heightDp * line.scale - phone.winBottom;
      if (over > 20) expect(line.opacityIn, lessThan(.05), reason: 'over by $over dp at ${step * 10} ms');
    }
    final rest = focusLineStates(clock, tall, phone, from + 2.5).singleWhere((l) => l.index == 1);
    expect(rest.opacityIn, closeTo(1, .001));
    expect(rest.y + tall[1].heightDp, lessThanOrEqualTo(phone.winBottom));
  });

  test('shows the current line whatever the height of the one before', () {
    final tall = [...metrics];
    for (var i = 3; i <= 5; i++) {
      tall[i] = const FocusLineMetric(460, 300);
    }
    final phone = frame.copyWith(wholePhraseEntry: true, topGone: 420);
    for (var i = 3; i <= 6; i++) {
      FocusLineState? first;
      for (var step = 1; step <= 150 && first == null; step++) {
        first = focusLineStates(
          clock,
          tall,
          phone,
          clock.startSec(i) + step * .01,
        ).where((l) => l.index == i && l.opacityIn > .05).firstOrNull;
      }
      final line = rel(focusLineStates(clock, tall, phone, clock.startSec(i) + 2.5), 0);
      expect(line.index, i);
      expect(first!.y, greaterThanOrEqualTo(line.y - 1));
      expect(line.opacityIn, closeTo(1, .001));
      expect(line.y + tall[i].heightDp, lessThanOrEqualTo(phone.winBottom));
    }
  });

  group('second notes', () {
    const lh = FocusInkParams.fsActive * FocusInkParams.lineHeight;
    const window = FocusLyricFrame(winTop: 442, winBottom: 813, row1: 694, lyricX: 24, lyricWidth: 364, emergeAt: 797);
    const song = FixedClock(12, lineSec: 4);
    final rows = sameLines(12, lh, 300);

    test('runs the lyrics down to the title, fading out, and clears them under the controls', () {
      final under = focusLyricCut(window.row1 + 40, window);
      final atTitle = focusLyricCut(window.winBottom - 6, window);
      expect(focusLyricCut(window.winTop + 10, window), closeTo(1, 1e-4));
      expect(focusLyricCut(window.row1 - 30, window), closeTo(1, 1e-4));
      expect(under, inInclusiveRange(0.2, 0.98));
      expect(atTitle, lessThan(under));
      expect(atTitle, lessThan(0.05));
      expect(focusLineStates(song, rows, window, 4.5).any((l) => l.y > window.row1), isTrue);
      expect(
        focusLineStates(song, rows, window, 4.5, controlsShown: 1).any((l) => l.y > window.row1 && l.opacityIn > 0),
        isFalse,
      );
    });

    test('shows whole phrases without a mask on portrait phones', () {
      final phone = stage(400, 890, false, 40, 320, 694, 813, 428, 813, 0, 0).frame;
      expect(phone.wholePhraseEntry, isTrue);
      expect(focusLyricCut(798, phone), 1);
      final wrapped = [...rows]..[7] = const FocusLineMetric(2 * lh, 300);
      List<FocusLineState> lines(double sec) => focusLineStates(song, wrapped, phone, sec);
      expect(lines(6).any((l) => l.index == 7), isFalse);
      expect(lines(8.5).any((l) => l.index == 7 && l.entry > 0), isTrue);
      for (var tick = 60; tick <= 120; tick++) {
        for (final l in lines(tick / 10).where((l) => l.rel > 0 && l.opacityIn > 0)) {
          expect(l.y + wrapped[l.index].heightDp * l.scale, lessThanOrEqualTo(phone.winBottom));
        }
      }
      expect(lines(10).any((l) => l.index == 7 && l.opacityIn == 1), isTrue);
    });

    test('stops the lines and walks the sung line down at the song\'s end', () {
      expect(focusEndShift(442, 700, 480, 900), closeTo(0, 0.01));
      expect(focusEndShift(442, 700, 480, 640), closeTo(60, 0.01));
      double yOf(double t, int i) => focusLineStates(song, rows, window, t).firstWhere((l) => l.index == i).y;
      final lastA = yOf(song.startSec(10) + 2, 11);
      final lastB = yOf(song.startSec(11) + 2, 11);
      expect(lastB, closeTo(lastA, lh * 0.5));
      expect(lastB, greaterThan(yOf(song.startSec(10) + 2, 10) + lh * 0.5));
    });
  });

  group('continuity', () {
    const density = 2.625;
    const dt = 1 / 120;
    const lh = FocusInkParams.fsActive * FocusInkParams.lineHeight;
    // uneven timing, and lines 2 and 4 wrap to two rows
    const song = FocusLineStarts([0, 3.1, 5, 9.4, 11, 14.2, 18, 19.6, 23.5, 27]);
    final rows = [for (var i = 0; i < 10; i++) FocusLineMetric(i == 2 || i == 4 ? 2 * lh : lh, 300)];
    const window = FocusLyricFrame(winTop: 442, winBottom: 813, row1: 694, lyricX: 24, lyricWidth: 364);

    Map<int, ({List<double> box, FocusLineState line})> poses(double t) => {
      for (final l in focusLineStates(song, rows, window, t))
        l.index: (box: focusLineBox(l, rows[l.index], window, density), line: l),
    };

    test('moves every line continuously through line changes', () {
      Map<int, ({List<double> box, FocusLineState line})>? prev;
      var frames = 0;
      for (var t = 2.0; t < 21; t += dt) {
        final now = poses(t);
        final k = song.lineAt(t);
        final from = poses(song.startSec(k));
        final to = poses((song.startSec(k) + 1).clamp(0, song.startSec(k + 1) - 1e-6));
        for (final MapEntry(key: i, value: a) in (prev ?? const {}).entries) {
          final b = now[i];
          if (b == null) continue;
          for (var j = 0; j < 4; j++) {
            final travel = ((to[i]?.box ?? b.box)[j] - (from[i]?.box ?? a.box)[j]).abs();
            final limit = 3 * travel / FocusInkParams.scrollSec * dt * 1.05 * density + 1.2;
            expect((b.box[j] - a.box[j]).abs() * density, lessThanOrEqualTo(limit), reason: 'line $i box[$j] at $t');
          }
          expect((b.line.scale - a.line.scale).abs(), lessThanOrEqualTo(0.02), reason: 'line $i scale at $t');
          expect((b.line.tone - a.line.tone).abs(), lessThanOrEqualTo(0.01), reason: 'line $i tone at $t');
        }
        prev = now;
        frames++;
      }
      expect(frames, greaterThan(2000));
    });

    test('starts from the old pose and ends on the new one at every change', () {
      for (var k = 1; k < song.lineCount - 1; k++) {
        final change = song.startSec(k);
        final after = poses(change);
        for (final MapEntry(key: i, value: a) in poses(change - 1e-6).entries) {
          final b = after[i];
          if (b == null) continue;
          for (var j = 0; j < 4; j++) {
            expect(b.box[j], closeTo(a.box[j], 0.6 / density), reason: 'line $i at change $k box[$j]');
          }
          expect(b.line.scale, closeTo(a.line.scale, 1e-3));
          expect(b.line.tone, closeTo(a.line.tone, 2e-3));
        }
        // once the glide is done the lines sit on whole device pixels
        for (final p in poses((change + 1).clamp(0, song.startSec(k + 1) - 1e-6)).values) {
          if (p.line.moving) continue;
          for (var j = 0; j < 2; j++) {
            final px = p.box[j] * density;
            expect(px, closeTo(px.roundToDouble(), 1e-3));
          }
        }
      }
    });

    test('keeps two-row lines whole while they move', () {
      for (final t in [4.9, 5.0, 5.2, 5.6, 6.0]) {
        final p = poses(t)[2]!;
        expect(p.box[3], closeTo((rows[2].heightDp + 2 * FocusInkParams.pad) * p.line.scale, 1e-3));
      }
    });

    test('joins the tone steps smoothly', () {
      expect(focusTone(0, 0), closeTo(0.05, 1e-9));
      expect(focusTone(1, 0), closeTo(0.05, 1e-9));
      expect(focusTone(2, 0), closeTo(0.09, 1e-6));
      expect(focusTone(3, 0), closeTo(0.30, 1e-6));
      expect(focusTone(1, 1), 0);
      var p = focusTone(0, 0);
      for (var i = 1; i <= 400; i++) {
        final v = focusTone(i / 100, 0);
        expect((v - p).abs(), lessThan(0.01));
        p = v;
      }
    });
  });

  group('the ground under the sung line', () {
    const lh = FocusInkParams.fsActive * FocusInkParams.lineHeight;
    const window = FocusLyricFrame(
      winTop: 442,
      winBottom: 813,
      row1: 694,
      lyricX: 24,
      lyricWidth: 364,
      emergeAt: 797,
      topGone: 430,
    );
    const song = FixedClock(12, lineSec: 4);
    final rows = [for (var i = 0; i < 12; i++) FocusLineMetric(i % 3 == 1 ? 2 * lh : lh, 300)];

    test('the bed runs from the first line, and follows without a jump', () {
      expect(focusInkBed(const [], window), isNull);
      List<double>? last;
      for (var tick = 60; tick <= 1200; tick++) {
        final lines = focusLineStates(song, rows, window, tick / 60);
        final current = rel(lines, 0);
        final bed = focusInkBed(lines, window)!;
        expect(bed[0], lessThan(bed[1]));
        if (current.cur > 0.99) expect(bed[1], lessThanOrEqualTo(current.y));
        if (last != null) expect((bed[1] - last[1]).abs(), lessThan(12), reason: 'at ${tick / 60}');
        last = bed;
      }
    });

    test('the ground takes in both lines through a line change', () {
      List<double>? last;
      for (var tick = 60; tick <= 1200; tick++) {
        final lines = focusLineStates(song, rows, window, tick / 60);
        final box = focusSungBox(lines, rows, const [], window)!;
        for (final l in lines.where((l) => l.cur > 0.5 && l.opacityIn > 0.5)) {
          expect(box[1], lessThanOrEqualTo(l.y + 1));
          expect(box[3], greaterThanOrEqualTo(l.y + rows[l.index].heightDp * l.scale - 1));
        }
        if (last != null) {
          expect((box[1] - last[1]).abs(), lessThan(12));
          expect((box[3] - last[3]).abs(), lessThan(12));
        }
        last = box;
      }
      expect(last![4], closeTo(1, 0.01));
    });

    test('a line run up onto the cover fades whole', () {
      final resting = focusLineStates(song, rows, window, 10).firstWhere((l) => l.rel < 0 && !l.exitOn);
      double shown(FocusLineState l) => focusWholeLines([l], rows, window, 0).single.opacityIn;
      double at(double y) => shown(resting.copyWith(y: y, opacityIn: 1));
      expect(at(442), 1);
      expect(at(430), 0);
      expect(at(436), inInclusiveRange(0.1, 0.9));
      expect(shown(resting.copyWith(y: 429, exitOn: true, opacityIn: 1)), 0);
      final high = focusInkBed([
        resting.copyWith(y: 200, opacityIn: 1),
        resting.copyWith(y: 442, opacityIn: 1),
      ], window)!;
      expect(high[1], greaterThan(425));
    });
  });
}
