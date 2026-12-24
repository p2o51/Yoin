import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/nowplaying/focus_ink/background_clock.dart';
import 'package:yoin/nowplaying/focus_ink/tiers.dart';

void main() {
  const vsync120 = 8333333;
  const vsync60 = 16666667;

  group('a missed vsync', () {
    test('is not a 60 Hz one after the panel ran at 120 Hz', () {
      expect(focusVsyncMissed(vsync60, vsync120), isFalse);
    });

    test('is a skipped 60 Hz one', () {
      expect(focusVsyncMissed(2 * vsync60, vsync120), isTrue);
      expect(focusVsyncMissed(2 * vsync60, vsync60), isTrue);
      expect(focusVsyncMissed(vsync60 + 1000000, vsync60), isFalse);
      expect(focusVsyncMissed(vsync60 * 17 ~/ 10, vsync60), isTrue);
    });

    test('is not judged before any gap was seen', () {
      expect(focusVsyncMissed(100000000, null), isFalse);
    });
  });

  group('the governor', () {
    int run(FocusInkGovernor g, int from, int count, int Function(int i) gap) {
      var now = from;
      for (var i = 0; i < count; i++) {
        g.step(now, active: true);
        now += gap(i);
      }
      return now;
    }

    test('steps down when frames keep missing, to the last rung and no further', () {
      final g = FocusInkGovernor(FocusInkTier.normal);
      expect(g.levelIndex, 1);
      var now = run(g, 1, 200, (_) => vsync60);
      expect(g.levelIndex, 1);
      now = run(g, now, 200, (i) => i % 5 == 0 ? 3 * vsync60 : vsync60);
      expect(g.levelIndex, 2);
      run(g, now, 2000, (i) => i % 5 == 0 ? 3 * vsync60 : vsync60);
      expect(g.levelIndex, focusInkLevels.length - 1);
    });

    test('counts nothing while the stage is away', () {
      final g = FocusInkGovernor(FocusInkTier.normal);
      var now = run(g, 1, 60, (_) => vsync60);
      g.step(now, active: false);
      now += 5000000000;
      run(g, now, 200, (_) => vsync60);
      expect(g.levelIndex, 1);
    });
  });

  test('renders the pool less often while paused, and the lines on every vsync while anything moves', () {
    final level = focusInkLevels[FocusInkTier.normal.startLevel];
    expect(focusInkPace(.25), .4);
    expect(focusPoolPeriodNs(level, 1), 50000000);
    expect(focusPoolPeriodNs(level, .4), 125000000);
    expect(focusDrawGapNs(level, 1, moving: true), 0);
    expect(focusDrawGapNs(level, 1, moving: false), 31333333);
    expect(focusPoolPx(400, 800, .5), .5);
    expect(focusPoolPx(1280, 800, .5), lessThan(.33));
  });

  group('the background clock', () {
    List<int> backgroundFrames(double hz, {int jitterNs = 0}) {
      final clock = FocusInkBackgroundClock();
      final vsync = 1e9 ~/ hz;
      final out = <int>[];
      for (var i = 0; i < (2 * hz).round(); i++) {
        final now = 5000000000 + i * vsync + (i.isEven ? -jitterNs : jitterNs);
        final due = clock.due(now);
        if (due) out.add(now);
        clock.drew(now, background: due);
      }
      return out;
    }

    test('draws at 30 Hz on any panel', () {
      for (final hz in [60.0, 90.0, 120.0]) {
        expect(backgroundFrames(hz).length, 60, reason: '$hz Hz');
      }
      expect(backgroundFrames(144).length, 58);
      expect(backgroundFrames(60, jitterNs: 500000).length, 60);
      expect(backgroundFrames(120, jitterNs: 500000).length, 60);
    });

    test('is never sooner than the period less its slack', () {
      for (final hz in [60.0, 90.0, 120.0, 144.0]) {
        final frames = backgroundFrames(hz, jitterNs: 300000);
        for (var i = 1; i < frames.length; i++) {
          expect(frames[i] - frames[i - 1], greaterThanOrEqualTo(focusBackgroundFrameNs - focusBackgroundSlackNs));
        }
      }
    });

    test('is due at once before any draw and after a reset', () {
      final clock = FocusInkBackgroundClock();
      expect(clock.due(1000), isTrue);
      clock.drew(1000, background: true);
      expect(clock.due(1000 + vsync120), isFalse);
      clock.reset();
      expect(clock.due(1000 + vsync120), isTrue);
    });

    test('owes the background until a draw takes it', () {
      final clock = FocusInkBackgroundClock()..drew(1000000, background: true);
      expect(clock.owed, isFalse);
      clock.drew(9000000, background: false);
      expect(clock.owed, isTrue);
      clock.drew(35000000, background: true);
      expect(clock.owed, isFalse);
    });

    test('counts time, not frames', () {
      expect(focusBackgroundDue(50000000, 1), isTrue);
      expect(focusBackgroundDue(1 + 25000000, 1), isFalse);
    });
  });
}
