import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/nowplaying/focus_ink/pull_back.dart';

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

  test('leaves at the finger\'s speed, within reason', () {
    expect(focusPullDepartureSpeed(1200, 2400), .5);
    expect(focusPullDepartureSpeed(-300, 2400), 0);
    expect(focusPullDepartureSpeed(90000, 2400), 5);
    expect(focusPullDepartureSpeed(900, 0), 0);
    expect(focusDismissFade(0), 0);
    expect(focusDismissFade(1), 1);
  });
}
