import 'sing_gain_curve.dart';

/// Where a drag along the vocal level has got to: the [level], how far past the top it pulls (0–1), and whether that
/// was far enough to turn Sing off.
typedef SingSlideStep = ({double level, double pull, bool leave});

/// A drag along the vocal level (Android SingCapsuleDismissState). Down or left it stops at 0 % and never turns Sing
/// off, however far the finger goes. Up or right past 100 % (the song as it is) it stretches a little, and
/// [threshold] past that point Sing goes off at once: the drag is over.
class SingSlide {
  SingSlide({this.threshold = 28});

  /// How far past the top turns Sing off (dp).
  final double threshold;

  double _start = SingGainCurve.defaultPosition;

  void begin(double level) => _start = level.clamp(0.0, 1.0);

  /// The capsule under a finger: it has moved [dx] (right is up) from where it went down.
  SingSlideStep drag(double dx, double track) => _at(_start * _track(track) + dx, _track(track));

  /// The level under the finger or the mouse, not clamped: above 1 past the top end.
  SingSlideStep at(double raw, double track) => _at(raw * _track(track), _track(track));

  static double _track(double track) => track < 1 ? 1 : track;

  SingSlideStep _at(double along, double track) {
    final past = along - track;
    if (past >= threshold) return (level: 1, pull: 0, leave: true);
    if (past > 0) return (level: 1, pull: past / threshold, leave: false);
    return (level: SingGainCurve.snap(along / track), pull: 0, leave: false);
  }
}
