// The bar's hold-to-rate geometry and hit test (bar v3f, owner 2026-12-05, YOI-43: the ring holds to rate),
// in logical pixels from the ring's top-left corner.
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/desktop/desktop_rate_hold.dart';
import 'package:yoin/theme/tokens.dart';

void main() {
  const foot = DesktopRateGeometry.barBottom;
  const height = DesktopShellTokens.rateBarHeight;
  const ring = DesktopRateGeometry.ring;

  test('should_setTheScoreUnderThePointer_when_inTheBar', () {
    final top = desktopRateHit(14, foot - height, rated: true);
    expect(top.inBar, isTrue);
    expect(top.draft, 10);
    // 16 right of the ring's centre, the prototype's demo=rate.
    expect(desktopRateHit(30, foot - 0.86 * height, rated: true).draft, 8.6);
    // A little below the foot is 0.0, a score; far above clamps to 10.
    expect(desktopRateHit(14, foot + 4, rated: true).draft, 0);
    expect(desktopRateHit(14, foot - 400, rated: true).draft, 10);
    // Beside the bar, within its side slop.
    expect(desktopRateHit(14 + 24 + 27, foot - 20, rated: true).inBar, isTrue);
    expect(desktopRateHit(14 + 24 + 29, foot - 20, rated: true).inBar, isFalse);
  });

  test('should_stepTheScoreByATenth_when_thePointerMoves', () {
    const step = height / 100;
    expect(desktopRateHit(14, foot - 50 * step, rated: false).draft, 5.0);
    expect(desktopRateHit(14, foot - 51 * step, rated: false).draft, 5.1);
  });

  test('should_makeTheRingTheClearButton_only_when_theSongIsRated', () {
    final onRing = desktopRateHit(ring / 2, ring / 2, rated: true);
    expect(onRing.clear, isTrue);
    expect(onRing.inBar, isFalse);
    expect(onRing.outcome, isA<DesktopRateCleared>());
    // The ring's slop: just outside its edge still clears; the bar's foot is not the ring.
    expect(desktopRateHit(-3, -3, rated: true).clear, isTrue);
    expect(desktopRateHit(ring + 3, ring + 3, rated: true).clear, isTrue);
    expect(desktopRateHit(14, -6, rated: true).clear, isFalse);
    final unrated = desktopRateHit(ring / 2, ring / 2, rated: false);
    expect(unrated.clear, isFalse);
    expect(unrated.inBar, isFalse);
    expect(unrated.outcome, isA<DesktopRateCancelled>());
  });

  test('should_cancel_when_releasedElsewhere', () {
    expect(desktopRateHit(-200, -60, rated: true).outcome, isA<DesktopRateCancelled>());
    // The heart, under the ring: neither the ring nor the bar.
    expect(desktopRateHit(14, ring + DesktopShellTokens.ringGap + 14, rated: true).outcome, isA<DesktopRateCancelled>());
  });

  test('should_clearNothing_when_letGoOnTheRingItPressed', () {
    final h = DesktopRateHold();
    h.start(14, 14, rated: true);
    expect(h.hit.clear, isFalse, reason: 'the press that opened the hold is not on the clear button');
    h.move(16, 12, rated: true);
    expect(h.hit.clear, isFalse, reason: 'still on the ring it pressed');
    expect(h.release(), isA<DesktopRateCancelled>());
  });

  test('should_clear_when_thePointerLeavesTheRingAndComesBack', () {
    final h = DesktopRateHold();
    h.start(14, 14, rated: true);
    h.move(14, foot - 0.5 * height, rated: true);
    expect(h.hit.draft, 5);
    h.move(14, 14, rated: true);
    expect(h.hit.clear, isTrue);
    expect(h.release(), isA<DesktopRateCleared>());
    // A new hold starts on the ring again: not armed.
    h.start(14, 14, rated: true);
    expect(h.hit.clear, isFalse);
    h.cancel();
  });

  test('should_releaseOnce_when_theHoldEnds', () {
    final h = DesktopRateHold();
    expect(h.release(), isA<DesktopRateCancelled>());
    h.start(14, 14, rated: true);
    expect(h.open, isTrue);
    h.move(30, foot - 0.5 * height, rated: true);
    expect(h.release(), const DesktopRated(5));
    expect(h.open, isFalse);
    expect(h.release(), isA<DesktopRateCancelled>());
  });

  test('should_dropTheHold_when_cancelled', () {
    final h = DesktopRateHold();
    h.start(14, foot - 10, rated: true);
    h.cancel();
    expect(h.open, isFalse);
    expect(h.hit.draft, isNull);
    // A move after the hold ended changes nothing.
    h.move(14, foot - 100, rated: true);
    expect(h.hit.draft, isNull);
  });
}
