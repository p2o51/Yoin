/// Every knob of the owner's Focus v15 prototype at the value the Android build ships
/// (`FocusInkParams.kt`), under the Kotlin's names. Lengths in dp, times in seconds.
abstract final class FocusInkParams {
  // the main colour ink
  static const double acc = 0.85;
  static const double accArea = 0.66;
  static const double accEdge = 0.14;
  static const double adapt = 1.0;

  // a track change: sinks away / comes up
  static const double trDur = 1.3;
  static const double trLinger = 8.0;
  static const double trRaw = 0.6;
  static const double trWave = 1.2;
  static const double trPal = 0.5;
  static const double trSpin = 0.35;

  // the natural flow and the paper
  static const double natRev = 34.0;
  static const double natDiff = 0.6;
  static const double natIrr = 0.6;
  static const double natMorph = 1.0;
  static const double natX = 290.0;
  static const double natY = 640.0;
  static const double rough = 0.5;
  static const double gran = 0.4;

  // the pool
  static const double flow = 1.7;
  static const double coverStill = 0.9;
  static const double chroma = 1.5;
  static const double calm = 0.45;
  static const double bleedSoft = 1.2;

  /// The lyric zone's floor.
  static const double lmin = 0.835;

  // dark / the cover's edge / the top
  static const double darkL = 0.36;
  static const double edgeHard = 0.0;
  static const double edgeFlow = 0.7;
  static const double edgeTen = 0.6;
  static const double edgeVar = 0.8;
  static const double spill = 1.0;
  static const double stillLow = 1.0;
  static const double scrim = 0.55;

  // the lyrics
  static const double winTop = 495.0;

  // the top: type goes back into the ink
  static const double exitDur = 2.2;
  static const double exitDrift = 88.0;
  static const double stir = 2.75;
  static const double stirSize = 1.9;
  static const double stirCover = 0.55;

  // the foot: ink gathers into type
  static const double enDur = 1.1;
  static const double enDrift = 74.0;
  static const double emerge = 9.0;

  /// While the transport shows, the lyrics are gone this far above its first row, fading over
  /// [lyricCutFade].
  static const double lyricCutGap = 16.0;
  static const double lyricCutFade = 40.0;

  /// The scroll's cubic ease-out.
  static const double scrollSec = 1.1;

  /// The leaving line's own, gentler glide (quadratic).
  static const double leaveGlideSec = 1.3;
  static const double swapAt = 0.45;

  /// Lyric type: the current line and the rest; they follow the font scale.
  static const double fsActive = 25.6;
  static const double fsRest = 22.4;
  static const double lineHeight = 1.5;
  static const double gap = 13.0;
  static const double pad = 30.0;
  static const double lyricX = 28.0;

  /// The cover's bottom dissolve, as a share of its height (before the track's own depth).
  static const double coverFadeBottom = 0.30;
  static const double grainLight = 0.042;
  static const double grainDark = 0.055;

  /// Pattern scale reference: 420 dp is one pattern unit on a phone.
  static const double patternDp = 420.0;
}
