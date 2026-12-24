import 'dart:math' as math;

/// Slider position p in 0..1 <-> vocal gain g, the Dart port of :shared `SingGainCurve` (checked against
/// `golden/sing-mix.json`): equal slider steps are roughly equal steps in loudness, g = 10^(-28 * (1 - p) / 20), and
/// the last [knee] of travel fades to true silence, so p = 0 is no vocals and p = 1 the song itself.
abstract final class SingGainCurve {
  /// The slider spans this many dB above the silent knee.
  static const double rangeDb = 28;

  /// Below this position the gain falls linearly from its knee value to 0.
  static const double knee = 0.05;

  /// Where Sing settles when it turns on.
  static const double defaultGain = 0.12;
  static final double defaultPosition = positionFor(defaultGain);

  /// Gains in here snap to [defaultGain].
  static const double snapLowGain = 0.10;
  static const double snapHighGain = 0.135;

  static final double _kneeGain = _dbCurve(knee);

  static double gainFor(double position) {
    final p = position.clamp(0.0, 1.0);
    return p >= knee ? _dbCurve(p) : _kneeGain * p / knee;
  }

  static double positionFor(double gain) {
    final g = gain.clamp(0.0, 1.0);
    final p = g >= _kneeGain ? 1 + 20 * math.log(g) / math.ln10 / rangeDb : g / _kneeGain * knee;
    return p.clamp(0.0, 1.0);
  }

  /// [position], or [defaultPosition] when its gain falls in the snap zone.
  static double snap(double position) {
    final p = position.clamp(0.0, 1.0);
    final g = gainFor(p);
    return g >= snapLowGain && g <= snapHighGain ? defaultPosition : p;
  }

  static double _dbCurve(double p) => math.pow(10, -rangeDb * (1 - p) / 20).toDouble();
}
