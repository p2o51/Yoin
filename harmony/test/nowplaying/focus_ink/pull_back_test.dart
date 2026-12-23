import 'dart:math' as math;

import 'package:flutter/physics.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/nowplaying/focus_ink/pull_back.dart';
import 'package:yoin/theme/motion.dart';

void main() {
  test('previews only the first fifth of the close, never outrunning the finger', () {
    const h = 2400.0;
    expect(focusPullTravel(0, h), 0);
    var last = 0.0;
    for (final pull in [10.0, 60.0, 240.0, 600.0, 1200.0, 5000.0]) {
      final t = focusPullTravel(pull, h);
      expect(t, lessThanOrEqualTo(pull + 1e-3));
      expect(t, lessThanOrEqualTo(h * focusPullPreviewShare + 1e-3));
      expect(t, greaterThan(last));
      last = t;
    }
    expect(focusPullTravel(10, h), closeTo(10, 0.3));
    expect(focusPullTravel(100, 0), 0);
  });

  test('closes on distance or speed, and leaves at the finger\'s', () {
    expect(focusPullCommits(240, 800), isFalse);
    expect(focusPullCommits(241, 0), isTrue);
    expect(focusPullCommits(20, 801), isTrue);
    expect(focusPullDepartureSpeed(1200, 2400), .5);
    expect(focusPullDepartureSpeed(-300, 2400), 0);
    expect(focusPullDepartureSpeed(90000, 2400), 5);
    expect(focusPullDepartureSpeed(900, 0), 0);
    expect(focusDismissFade(0), 0);
    expect(focusDismissFade(1), 1);
  });

  group('the back gesture', () {
    late int now;
    setUp(() => now = 1000);

    /// A finger at [per] progress per 16 ms event, then [rest] ms still.
    List<double> finger(FocusBackFollow back, double from, double per, int events, {int rest = 0}) {
      final seen = <double>[];
      for (var i = 0; i < events; i++) {
        seen.add(back.update((from + per * i).clamp(0.0, 1.0), touchY: 800, leftEdge: true, nowMs: now));
        now += 16;
      }
      now += rest;
      return seen;
    }

    test('the pose is the eased gesture from the first event', () {
      final seen = finger(FocusBackFollow()..begin(0), 0, 0.05, 11);
      for (final (i, pose) in seen.indexed) {
        expect(pose, closeTo(focusBackEasing.transform((0.05 * i).clamp(0, 1)), 1e-4));
      }
      expect(seen[1], greaterThan(0.05));
    });

    test('a moving finger hands its speed on, a resting one none', () {
      final back = FocusBackFollow()..begin(0);
      finger(back, 0, 0.04, 10);
      expect(back.release(now), greaterThan(0.5));
      back.begin(0);
      finger(back, 0, 0.04, 10, rest: 200);
      expect(back.release(now), 0);
    });

    test('a cancel keeps the pose and the finger\'s way back', () {
      final back = FocusBackFollow()..begin(0);
      finger(back, 0.6, -0.04, 10);
      expect(back.pose, greaterThan(0.1));
      expect(back.release(now), lessThan(-0.5));
    });

    test('caught on its way home, it goes on from there', () {
      final seen = finger(FocusBackFollow()..begin(0.5), 0, 0.05, 8);
      expect(seen.first, closeTo(0.5, 1e-4));
      for (var i = 1; i < seen.length; i++) {
        expect(seen[i], greaterThanOrEqualTo(seen[i - 1]));
      }
    });

    test('a back with no progress moves nothing', () {
      final back = FocusBackFollow()..begin(0);
      expect(back.release(now), 0);
      expect(back.pose, 0);
    });

    test('a flick hands its speed over, but only within reason', () {
      expect(focusBackReleaseVelocity(3), 3);
      expect(focusBackReleaseVelocity(-3), -3);
      expect(focusBackReleaseVelocity(double.nan), 0);
      for (final v in [4.0, 200.0]) {
        final speed = focusBackReleaseVelocity(v);
        final home = SpringSimulation(YoinSprings.standardDefaultSpatial, 0.9, 0, speed);
        final path = [for (var i = 0; i <= 30; i++) home.x(i / 60)];
        expect(path[1] - path[0], inInclusiveRange(-0.03, speed / 60));
        expect(path.reduce(math.max), lessThan(1.15));
        expect(path.last, closeTo(0, 0.02));
      }
    });

    test('the card shrinks about its centre, toward the far side of the swipe', () {
      expect(focusBackPose(0, width: 400, height: 800, fromLeft: true, corner: 24), same(FocusBackPose.rest));
      final left = focusBackPose(1, width: 400, height: 800, fromLeft: true, touchDy: 200, corner: 24);
      expect(left.scale, closeTo(.9, 1e-9));
      expect(left.dx, closeTo(400 * .1 / 2 - 8, 1e-9));
      expect(left.dy, closeTo((800 * .1 / 2 - 8) * .75, 1e-9));
      expect(left.radius, 24);
      expect(focusBackPose(1, width: 400, height: 800, fromLeft: false).dx, 0);
    });
  });
}
