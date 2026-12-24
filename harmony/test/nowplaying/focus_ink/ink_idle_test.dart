import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/nowplaying/focus_ink/ink_idle.dart';
import 'package:yoin/nowplaying/focus_ink/ink_motion.dart';
import 'package:yoin/nowplaying/focus_ink/ink_params.dart';
import 'package:yoin/nowplaying/focus_ink/stage_geometry.dart';

import 'focus_support.dart';

void main() {
  FocusIdleCount idleCount(WidgetTester tester) {
    final start = tester.binding.clock.now();
    final state = FocusIdleCount(clock: () => tester.binding.clock.now().difference(start).inMilliseconds);
    addTearDown(state.dispose);
    return state;
  }

  Future<void> after(WidgetTester tester, int ms) => tester.pump(Duration(milliseconds: ms));

  testWidgets('hides after the count when nothing touches the player', (tester) async {
    final state = idleCount(tester)..track(eligible: true, idleMs: 3000);
    await after(tester, 2999);
    expect(state.idle, isFalse);
    await after(tester, 2);
    expect(state.idle, isTrue);
  });

  testWidgets('a touch restarts the count', (tester) async {
    final state = idleCount(tester)..track(eligible: true, idleMs: 3000);
    await after(tester, 2000);
    state.onInteraction();
    await after(tester, 2000);
    expect(state.idle, isFalse);
    await after(tester, 1100);
    expect(state.idle, isTrue);
  });

  testWidgets('shows and hides again when touched while idle', (tester) async {
    final state = idleCount(tester)..track(eligible: true, idleMs: 3000);
    await after(tester, 3001);
    expect(state.idle, isTrue);
    state.onInteraction();
    expect(state.idle, isFalse);
    await after(tester, 3001);
    expect(state.idle, isTrue);
  });

  for (final wait in [500, 5000]) {
    testWidgets('hides sooner when the tap was for a lyric line ($wait ms in)', (tester) async {
      final state = idleCount(tester)..track(eligible: true);
      await after(tester, wait);
      expect(state.idle, wait > 4000);
      state.onPassingTap();
      // the same tap passes the touch tracker as it lifts
      state.onInteraction();
      await after(tester, 3);
      state.onInteraction();
      expect(state.idle, isFalse);
      await after(tester, 1990);
      expect(state.idle, isFalse);
      await after(tester, 20);
      expect(state.idle, isTrue);
    });
  }

  testWidgets('counts in full again when touched after a passing tap', (tester) async {
    final state = idleCount(tester)..track(eligible: true);
    await after(tester, 1000);
    state.onPassingTap();
    await after(tester, 1000);
    state.onInteraction();
    await after(tester, 3900);
    expect(state.idle, isFalse);
    await after(tester, 200);
    expect(state.idle, isTrue);
    state.onInteraction();
    await after(tester, 3900);
    expect(state.idle, isFalse);
    state.track(eligible: false);
  });

  testWidgets('never hides while paused or with a screen reader', (tester) async {
    final paused = idleCount(tester)
      ..track(eligible: false)
      ..onPassingTap();
    final reader = idleCount(tester)
      ..track(eligible: true, idleMs: null)
      ..onPassingTap();
    await after(tester, 20000);
    expect(paused.idle, isFalse);
    expect(reader.idle, isFalse);
  });

  testWidgets('starts a fresh count when it may hide again', (tester) async {
    final state = idleCount(tester)..track(eligible: true);
    await after(tester, 4001);
    expect(state.idle, isTrue);
    state.track(eligible: false);
    expect(state.idle, isFalse);
    await after(tester, 10000);
    state.track(eligible: true);
    expect(state.idle, isFalse);
    await after(tester, 4001);
    expect(state.idle, isTrue);
  });

  testWidgets('a held key keeps the controls', (tester) async {
    final state = idleCount(tester)
      ..track(eligible: true)
      ..holdAwake(true);
    await after(tester, 20000);
    expect(state.idle, isFalse);
    state.holdAwake(false);
    await after(tester, 4001);
    expect(state.idle, isTrue);
  });

  testWidgets('entering Focus hides them at once; a pause inside it counts in full', (tester) async {
    final entry = FocusEntryIdle()..focusChanged(true, 1000);
    expect(entry.firstIdleMs(1200), focusEnterIdleMs);
    expect(entry.firstIdleMs(2501), focusIdleMs);
    final state = idleCount(tester)..track(eligible: true, firstIdleMs: entry.firstIdleMs(1200));
    await after(tester, 2);
    expect(state.idle, isTrue);
    state.onInteraction();
    await after(tester, 3900);
    expect(state.idle, isFalse);
    state.track(eligible: false);
  });

  testWidgets('hidden only once no part of a key shows', (tester) async {
    var shown = 0.4;
    final state = idleCount(tester)
      ..shownAlpha = (() => shown)
      ..track(eligible: true);
    await after(tester, 4001);
    expect(state.idle, isTrue);
    expect(state.hidden, isFalse);
    shown = 0;
    expect(state.hidden, isTrue);
  });

  test('may hide only in Focus, playing, with nothing being picked', () {
    bool eligible({
      bool immersive = true,
      bool playing = true,
      bool selecting = false,
      bool synced = true,
      bool keeps = true,
    }) => focusIdleEligible(
      immersive: immersive,
      playing: playing,
      selecting: selecting,
      hasSyncedLyrics: synced,
      keepsLyrics: keeps,
    );
    expect(eligible(), isTrue);
    expect(eligible(selecting: true), isFalse);
    expect(eligible(playing: false), isFalse);
    expect(eligible(immersive: false), isFalse);
    // a layout without the lines keeps the controls, unless there are none to miss
    expect(eligible(keeps: false), isFalse);
    expect(eligible(keeps: false, synced: false), isTrue);
  });

  test('a first tap where the controls stood only wakes them, but never the cover\'s', () {
    bool swallowed(double y, {bool hidden = true, bool cover = false}) =>
        focusWakeTapSwallowed(hidden: hidden, downY: y, height: 800, band: 200, onCover: cover);
    expect(swallowed(700), isTrue);
    expect(swallowed(500), isFalse);
    expect(swallowed(700, hidden: false), isFalse);
    expect(swallowed(700, cover: true), isFalse);
  });

  test('hidden controls come back with the cover on the way out', () {
    expect(focusIdleAmount(1, 1), 1);
    expect(focusIdleAmount(1, 0.4), 0.4);
    expect(focusIdleAmount(0, 0.9), 0);
    expect(focusIdleAmount(1, 0), 0);
  });

  test('the keys are never drawn over a line on its way out', () {
    const lh = FocusInkParams.fsActive * FocusInkParams.lineHeight;
    const frame = FocusLyricFrame(
      winTop: 442,
      winBottom: 813,
      row1: 694,
      lyricX: 24,
      lyricWidth: 364,
      emergeAt: 797,
      topGone: 430,
    );
    final metrics = sameLines(12, lh, 300);
    final under = focusLineStates(
      const FixedClock(12, lineSec: 4),
      metrics,
      frame,
      10,
    ).firstWhere((l) => l.rel > 0).copyWith(y: 690, opacityIn: 1);
    for (var step = 0; step <= 20; step++) {
      final shown = step / 20;
      final line = focusWholeLines([under], metrics, frame, shown).single.opacityIn;
      expect(line == 0 || focusKeysAlpha(1 - shown) == 0, isTrue, reason: 'shown $shown');
    }
    expect(focusKeysAlpha(0), 1);
  });

  test('lays out the centred composition when a song has no lyrics', () {
    double target(bool lines, bool loading, bool held, double last) =>
        focusLyricsLaidTarget(hasLines: lines, loading: loading, loadingHeld: held, last: last);
    expect(target(true, false, false, 0), 1);
    expect(target(false, false, false, 1), 0);
    expect(target(false, true, false, 1), 1);
    expect(target(false, true, false, 0), 0);
    expect(target(false, true, true, 1), 0);
  });

  testWidgets('a slow fetch counts as none until the lines arrive', (tester) async {
    final laid = FocusLyricsLaid();
    addTearDown(laid.dispose);
    laid.update(songId: 'a', hasLines: true, loading: false);
    expect(laid.target, 1);
    laid.update(songId: 'b', hasLines: false, loading: true);
    await after(tester, 1100);
    expect(laid.target, 1);
    await after(tester, 200);
    expect(laid.target, 0);
    laid.update(songId: 'b', hasLines: true, loading: false);
    expect(laid.target, 1);
    laid.update(songId: 'c', hasLines: false, loading: true);
    laid.update(songId: 'c', hasLines: true, loading: false);
    await after(tester, 2000);
    expect(laid.target, 1);
  });

  test('the cover stands higher with lyrics; the top bar retreats', () {
    expect(focusPortraitInset(0), closeTo(.08, 1e-12));
    expect(focusPortraitInset(1), closeTo(.05, 1e-12));
    expect(focusRetreat(0), (alpha: 1.0, lift: 0.0, takesTaps: true));
    expect(focusRetreat(1), (alpha: 0.0, lift: 10.0, takesTaps: false));
  });
}
