import 'package:yoin/nowplaying/focus_ink/ink_motion.dart';
import 'package:yoin/nowplaying/focus_ink/ink_text.dart';
import 'package:yoin/nowplaying/focus_ink/stage_geometry.dart';

/// A line every [lineSec].
class FixedClock extends FocusSongClock {
  const FixedClock(this.lineCount, {this.lineSec = 4.6, this.first = 0});

  @override
  final int lineCount;
  final double lineSec;
  final double first;

  @override
  double startSec(int i) => first + i * lineSec;
}

/// A line at rest.
FocusLineState restingLine(int index, int rel, double y, {double centre = 17}) => FocusLineState(
  index: index,
  rel: rel,
  cur: rel == 0 ? 1 : 0,
  scale: 1,
  y: y,
  yCenter: y + centre,
  soak: 0,
  start: 0,
  entry: 0,
  opacityIn: 1,
  advX: 0,
  advY: 0,
  exitOn: false,
  trackEntry: false,
  tone: 0,
  pos: 0,
);

List<FocusLineMetric> sameLines(int n, double height, double width) => List.filled(n, FocusLineMetric(height, width));

/// [focusStageGeometry] in the order Android's tests name it.
FocusStageGeometry stage(
  double w,
  double h,
  bool two,
  double lyricLeft,
  double lyricWidth,
  double controlsTop,
  double titleTop,
  double lyricsTop,
  double lyricsBottom,
  double coverRight,
  double coverBottom, [
  double inset = 0,
]) => focusStageGeometry(
  widthDp: w,
  heightDp: h,
  twoColumn: two,
  lyricLeftDp: lyricLeft,
  lyricWidthDp: lyricWidth,
  controlsTopDp: controlsTop,
  titleTopDp: titleTop,
  lyricsTopDp: lyricsTop,
  lyricsBottomDp: lyricsBottom,
  appCoverRightDp: coverRight,
  appCoverBottomDp: coverBottom,
  coverInsetDp: inset,
);
