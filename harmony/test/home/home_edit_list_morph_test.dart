import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/home/home_edit_lift.dart';
import 'package:yoin/home/home_edit_list.dart';
import 'package:yoin/theme/motion.dart';
import 'package:yoin/theme/tokens.dart';

/// Port of Android's HomeEditListMorphTest: the pinched list's fold (owner 2026-11-27) — each block morphs into
/// its strip one after another, top to bottom, on the slow spatial spring; the way back runs the same path.
void main() {
  test('should_restAtBothEnds_when_theListIsOffOrOn', () {
    for (final lane in [0.0, 0.3, 1.0]) {
      expect(homeListMorph(0, lane), 0);
      expect(homeListMorph(1, lane), closeTo(1, 1e-6));
    }
  });

  test('should_foldTopBlocksFirst_when_theListIsOnItsWay', () {
    const p = 0.4;
    final top = homeListMorph(p, 0);
    final middle = homeListMorph(p, 0.5);
    final bottom = homeListMorph(p, 1);
    expect(top > middle && middle > bottom, isTrue, reason: '$top > $middle > $bottom');
    // The bottom block waits out the spread.
    expect(homeListMorph(HomeEditListTokens.morphSpread, 1), closeTo(0, 1e-6));
    // The top block is done when the last one starts its final stretch.
    expect(homeListMorph(1 - HomeEditListTokens.morphSpread, 0), closeTo(1, 1e-6));
  });

  test('should_carryTheSpringsOvershoot_when_theListPassesOne', () {
    expect(homeListMorph(1.02, 0.5), greaterThan(1));
    // Below the feed the blocks just rest.
    expect(homeListMorph(-0.03, 0), 0);
  });

  test('should_neverGoBackwards_when_progressRises', () {
    for (final lane in [0.0, 0.25, 0.8, 1.0]) {
      var last = -1.0;
      for (var i = 0; i <= 100; i++) {
        final e = homeListMorph(i / 100, lane);
        expect(e, greaterThanOrEqualTo(last));
        last = e;
      }
    }
  });

  test('should_placeTheLane_when_aRowSitsInTheScrollArea', () {
    const area = (100.0, 1100.0);
    expect(homeListLane(50, area), 0);
    expect(homeListLane(600, area), closeTo(0.5, 1e-6));
    expect(homeListLane(2000, area), 1);
    expect(homeListLane(600, (500.0, 500.0)), 0);
  });

  test('should_useTheSlowSpatialSpring_when_theListFolds', () {
    final specs = HomeEditSpecs(reduced: false);
    expect(specs.fold.stiffness, YoinSprings.slowSpatial.stiffness);
    expect(specs.fold.damping, YoinSprings.slowSpatial.damping);
    // Reduced motion: every spatial spring is fastEffects, the fold included.
    expect(HomeEditSpecs(reduced: true).fold.stiffness, YoinSprings.fastEffects.stiffness);
  });
}
