// The bar's hold-to-rate geometry and hit test (bar v3e; Android DesktopRateHoldTest, the Mac's
// RateHoldTest), in logical pixels from the heart's top-left corner.
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/desktop/desktop_rate_hold.dart';
import 'package:yoin/theme/tokens.dart';

void main() {
  const foot = DesktopRateGeometry.barBottom;
  const height = DesktopShellTokens.rateBarHeight;
  const ringTop = DesktopRateGeometry.ringTop;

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
    final onRing = desktopRateHit(17, ringTop + 17, rated: true);
    expect(onRing.clear, isTrue);
    expect(onRing.inBar, isFalse);
    expect(onRing.outcome, isA<DesktopRateCleared>());
    // The ring's slop: just outside its edge still clears.
    expect(desktopRateHit(-3, ringTop - 3, rated: true).clear, isTrue);
    final unrated = desktopRateHit(17, ringTop + 17, rated: false);
    expect(unrated.clear, isFalse);
    expect(unrated.inBar, isFalse);
    expect(unrated.outcome, isA<DesktopRateCancelled>());
  });

  test('should_cancel_when_releasedElsewhere', () {
    expect(desktopRateHit(-200, -60, rated: true).outcome, isA<DesktopRateCancelled>());
    // Still on the heart: neither the ring nor the bar.
    expect(desktopRateHit(14, 14, rated: true).outcome, isA<DesktopRateCancelled>());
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
