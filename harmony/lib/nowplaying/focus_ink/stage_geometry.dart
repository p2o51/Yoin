import 'dart:math' as math;

import 'ink_math.dart';
import 'ink_params.dart';
import 'ink_text.dart';

/// Where the stage puts things for one window. Lengths in dp, rects as `[x, y, w, h]`.

/// Where the pool's geometry comes from: which cover edges run into the pool, which sides of the
/// cover's rect reach past the screen, the pattern's scale, how the readable zone is measured, the
/// calm band's x range and the circulation's pivot and direction. Edges are left, top, right, bottom.
class FocusInkLayout {
  const FocusInkLayout({
    required this.edges,
    required this.far,
    required this.patternScale,
    required this.general,
    required this.calmX,
    required this.pivotDp,
    required this.dir,
    this.sideFeather = 1,
    this.readable = 1,
    this.bottomFeather = 1,
    this.bleedWobble = 1,
    this.bleedReach = 1,
    this.bleedSwirl = 1,
    this.flowTear = 0,
    double? layK,
    this.inkEnd = double.infinity,
  }) : layK = layK ?? (general ? 1 : 0);

  /// The phone: cover full-bleed on top, only its bottom dissolves, the pool turns clockwise.
  factory FocusInkLayout.phone(double widthDp, double heightDp) => FocusInkLayout(
    edges: const [0, 0, 0, 1],
    far: const [1, 0, 1, 0],
    patternScale: 1,
    general: false,
    calmX: const [-1e5, 1e5],
    pivotDp: [FocusInkParams.natX / 412 * widthDp, FocusInkParams.natY / 915 * heightDp],
    dir: 1,
  );

  /// The cover fills the height on the left and only its right edge runs into the pool; the pool
  /// turns the other way so a leaving line drifts toward the cover.
  factory FocusInkLayout.wide(double lyricXDp, double widthDp, double heightDp) => FocusInkLayout(
    edges: const [0, 0, 1, 0],
    far: const [1, 1, 0, 1],
    patternScale: 1.5,
    general: true,
    calmX: [lyricXDp - 42, widthDp],
    pivotDp: [lyricXDp - 42, heightDp * 0.55],
    dir: -1,
  );

  final List<double> edges;
  final List<double> far;
  final double patternScale;
  final bool general;
  final List<double> calmX;
  final List<double> pivotDp;
  final double dir;

  /// The side edges' dissolve depth, x the bottom's.
  final double sideFeather;

  /// How much of the pool's readability holds apply.
  final double readable;

  /// The bottom edge's dissolve depth, x the edge shape's.
  final double bottomFeather;

  /// The pool's spill of the cover's edge colours: its front's wobble, its reach, its swirl.
  final double bleedWobble;
  final double bleedReach;
  final double bleedSwirl;

  /// How much the pool's ink tears the cover's dissolving edge.
  final double flowTear;

  /// The readable zone: 0 by height (the phone), 1 by distance from the cover.
  final double layK;

  /// Where the cover's running ink ends at the right at the latest.
  final double inkEnd;

  FocusInkLayout copyWith({
    List<double>? edges,
    List<double>? far,
    bool? general,
    double? layK,
    double? sideFeather,
    double? readable,
    double? bottomFeather,
    double? bleedWobble,
    double? bleedReach,
    double? bleedSwirl,
    double? flowTear,
    double? inkEnd,
  }) => FocusInkLayout(
    edges: edges ?? this.edges,
    far: far ?? this.far,
    patternScale: patternScale,
    general: general ?? this.general,
    calmX: calmX,
    pivotDp: pivotDp,
    dir: dir,
    sideFeather: sideFeather ?? this.sideFeather,
    readable: readable ?? this.readable,
    bottomFeather: bottomFeather ?? this.bottomFeather,
    bleedWobble: bleedWobble ?? this.bleedWobble,
    bleedReach: bleedReach ?? this.bleedReach,
    bleedSwirl: bleedSwirl ?? this.bleedSwirl,
    flowTear: flowTear ?? this.flowTear,
    layK: layK ?? this.layK,
    inkEnd: inkEnd ?? this.inkEnd,
  );
}

/// Every upcoming line that fits shows.
const int focusAllAhead = 1 << 30;

/// Where the lyric window sits (dp, screen coordinates).
class FocusLyricFrame {
  const FocusLyricFrame({
    required this.winTop,
    required this.winBottom,
    required this.row1,
    required this.lyricX,
    required this.lyricWidth,
    this.dir = 1,
    this.edgeFade = 0,
    this.history = 1,
    this.ahead = focusAllAhead,
    this.emergeAt = double.nan,
    this.wholePhraseEntry = false,
    this.topGone = double.nan,
    this.rowDp = FocusInkParams.fsActive * FocusInkParams.lineHeight,
  });

  /// Top of the window: the line just sung rests here.
  final double winTop;

  /// Bottom of the window (just above the title).
  final double winBottom;

  /// Top of the controls' first row; infinite where there are none over the column.
  final double row1;
  final double lyricX;
  final double lyricWidth;

  /// +1: the pool turns clockwise (phone), so loose ink drifts right.
  final double dir;

  /// 0..1: the tall two-column window's soft edges.
  final double edgeFade;

  /// Sung lines kept above the current one before the oldest dissolves.
  final int history;

  /// How many upcoming lines show.
  final int ahead;

  /// Where an upcoming line may show down to (its top above this); NaN = [row1] + emerge.
  final double emergeAt;

  /// Admit a complete phrase through its own ink animation instead of masking its bottom rows.
  final bool wholePhraseEntry;

  /// The cover's foot where the lyrics run under it: a leaving line is gone there. NaN = no edge.
  final double topGone;

  /// One row of the current line.
  final double rowDp;

  FocusLyricFrame copyWith({
    double? winTop,
    double? winBottom,
    double? row1,
    double? lyricX,
    double? lyricWidth,
    double? dir,
    double? edgeFade,
    int? history,
    int? ahead,
    double? emergeAt,
    bool? wholePhraseEntry,
    double? topGone,
    double? rowDp,
  }) => FocusLyricFrame(
    winTop: winTop ?? this.winTop,
    winBottom: winBottom ?? this.winBottom,
    row1: row1 ?? this.row1,
    lyricX: lyricX ?? this.lyricX,
    lyricWidth: lyricWidth ?? this.lyricWidth,
    dir: dir ?? this.dir,
    edgeFade: edgeFade ?? this.edgeFade,
    history: history ?? this.history,
    ahead: ahead ?? this.ahead,
    emergeAt: emergeAt ?? this.emergeAt,
    wholePhraseEntry: wholePhraseEntry ?? this.wholePhraseEntry,
    topGone: topGone ?? this.topGone,
    rowDp: rowDp ?? this.rowDp,
  );

  /// The frame the lines are masked in once they took their [room]: over the cover's foot where it
  /// now stands.
  FocusLyricFrame withRoom(FocusLineRoom room) {
    if (room == FocusLineRoom.none || !topGone.isFinite) return this;
    final slack = math.max(winTop - topGone - focusLeaveFade, 0.0);
    return copyWith(topGone: topGone - room.coverGive, winTop: winTop - room.coverGive - slack * room.drop);
  }
}

/// Room for the whole current line in a single column. Where it would run past the title or the
/// controls the lines go up by [lift]; the line before, by then over the cover, steps away ([drop]
/// 0..1); and where even that leaves no room the cover's foot gives way ([coverGive]).
class FocusLineRoom {
  const FocusLineRoom({this.lift = 0, this.drop = 0, this.coverGive = 0});

  static const FocusLineRoom none = FocusLineRoom();

  final double lift;
  final double drop;
  final double coverGive;

  FocusLineRoom toward(FocusLineRoom other, double t) => FocusLineRoom(
    lift: lift + (other.lift - lift) * t,
    drop: drop + (other.drop - drop) * t,
    coverGive: coverGive + (other.coverGive - coverGive) * t,
  );

  /// One step of the glide to [target] (the share [k] of what is left), landing on it.
  FocusLineRoom glide(FocusLineRoom target, double k) {
    final next = toward(target, k);
    final left = math.max((target.lift - next.lift).abs(), (target.coverGive - next.coverGive).abs());
    return left < 0.25 && (target.drop - next.drop).abs() < 0.01 ? target : next;
  }

  @override
  bool operator ==(Object other) =>
      other is FocusLineRoom && lift == other.lift && drop == other.drop && coverGive == other.coverGive;

  @override
  int get hashCode => Object.hash(lift, drop, coverGive);

  @override
  String toString() => 'FocusLineRoom(lift: $lift, drop: $drop, coverGive: $coverGive)';
}

/// The lyrics' alpha at [yDp]: the column's long fade down to the title.
double focusLyricCut(double yDp, FocusLyricFrame frame) {
  final [end, depth, length] = focusLyricCutLine(frame);
  final t = ((yDp - (end - length)) / length).clamp(0.0, 1.0);
  return 1 - depth * t * t * (3 - 2 * t);
}

/// `[y where the lines are gone, how much, the fade's length]`. No mask where the lines fade each as
/// a whole: phones, and beside a cover.
List<double> focusLyricCutLine(FocusLyricFrame frame) {
  // Keep a positive shader span even with zero mask strength.
  if (frame.wholePhraseEntry || frame.edgeFade > 0) return [frame.winBottom, 0, 1];
  final [end, fade] = focusLyricFadeLine(frame);
  return [end, 1, fade];
}

/// The column's fade toward its foot: `[where it ends, its length]`.
List<double> focusLyricFadeLine(FocusLyricFrame frame) {
  if (frame.wholePhraseEntry) return [frame.winBottom, 1];
  final end = frame.winBottom - 4;
  final win = frame.winBottom - frame.winTop;
  final long = win < focusLongFadeMinWindow
      ? focusLyricFadeMin
      : (win * focusLyricFadeShare).clamp(focusLyricFadeMin, focusLyricFadeMax);
  final fade = frame.edgeFade > 0
      ? long
      : math.min(long, math.max(end - (frame.row1 - FocusInkParams.lyricCutGap), focusLyricFadeMin));
  return [end, fade];
}

/// The long fade toward the title: this share of the window, within these bounds.
const double focusLyricFadeShare = 0.36;
const double focusLyricFadeMin = 28;
const double focusLyricFadeMax = 260;

/// Below this window height the column has only its two lines' room: no long fade.
const double focusLongFadeMinWindow = 220;

/// The two-column window's top edge: a line starting there is gone this far above its top.
const double lyricTopFadeGap = 64;
const double lyricTopFade = 56;

/// The cover pass's reach: the cover's rect grown past each dissolving edge by half that edge's
/// dissolve depth plus the warp's widest swing.
List<double> focusCoverReach(List<double> cover, FocusInkLayout layout, double fadeDepth, double melt) {
  const pad = focusCardFrayPad;
  if (melt <= 0.002) return [cover[0] - pad, cover[1] - pad, cover[2] + 2 * pad, cover[3] + 2 * pad];
  final scale = (cover[3] / 420).clamp(1.0, 1.5);
  final warp = coverWarpReach * scale + layout.flowTear * (60 * scale + 50);
  final bottom = 0.5 * fadeDepth * cover[3] + warp;
  final side = 0.5 * fadeDepth * cover[3] * layout.sideFeather + warp;
  final l = side * layout.edges[0];
  final t = side * layout.edges[1];
  final r = side * layout.edges[2];
  final b = bottom * layout.edges[3];
  // (never short of the cover itself)
  final right = math.min(cover[0] + cover[2] + r + pad, math.max(layout.inkEnd, cover[0] + cover[2] + pad));
  return [cover[0] - l - pad, cover[1] - t - pad, right - (cover[0] - l - pad), cover[3] + t + b + 2 * pad];
}

/// A song without lyrics is the centred composition: [k] 0..1 eases [base] (the lyric layout) into
/// it; the pool's turn and pattern stay the lyric layout's.
FocusInkLayout focusFloatingLayout(FocusInkLayout base, double k, {List<double> edges = const [1, 1, 1, 1]}) {
  if (k <= 0) return base;
  final t = k.clamp(0.0, 1.0);
  double l(double a, double b) => a + (b - a) * t;
  return base.copyWith(
    edges: [for (var i = 0; i < 4; i++) l(base.edges[i], edges[i])],
    far: [for (var i = 0; i < 4; i++) l(base.far[i], 1 - edges[i])],
    general: true,
    layK: l(base.layK, 1),
    sideFeather: l(base.sideFeather, floatingSideFeather),
    readable: l(base.readable, artFirstReadable),
    bottomFeather: l(base.bottomFeather, floatingFeather),
    bleedWobble: l(base.bleedWobble, 1),
    bleedReach: l(base.bleedReach, 1),
    bleedSwirl: l(base.bleedSwirl, 1),
    flowTear: l(base.flowTear, 0),
    inkEnd: base.inkEnd + 2000 * t,
  );
}

/// The dissolving edges of a cover flush against the window's right side ([side] 0) or left (1): the
/// one toward the text, and the foot of one that is less than the window's height ([short]).
List<double> focusSoloEdges(double side, {required bool short}) => [
  math.min(1, 2 * (1 - side)),
  0,
  math.min(1, 2 * side),
  short ? 1 : 0,
];

/// The floating cover's dissolve.
const double floatingFeather = 0.59;
const double floatingSideFeather = 0.77;

/// Past the profile's own reach: the edge warp's widest swing and the pass's last fade-out.
const double coverWarpReach = 66 + 60;

/// How far past the card's rect its fray may feather.
const double focusCardFrayPad = 6;

/// Off the phone, the pool's readability holds at this share.
const double artFirstReadable = 0.2;

const double twoColumnSideFeather = 1.8;
const double twoColumnBottomFeather = 1.35;
const double twoColumnBleedWobble = 3;
const double twoColumnBleedReach = 1.4;
const double twoColumnBleedSwirl = 2.4;
const double twoColumnFlowTear = 1;
const double cappedSideFeather = 1.45;
const double wideSideFeather = 1.3;

/// The stage's places for one window.
class FocusStageGeometry {
  const FocusStageGeometry({
    required this.coverFull,
    required this.layout,
    required this.frame,
    this.spine,
    this.about,
  });

  final List<double> coverFull;
  final FocusInkLayout layout;
  final FocusLyricFrame frame;

  /// Where the album's spine stands beside the cover, or null where the layout has none.
  final List<double>? spine;

  /// Two columns: where the About facts sit, just under the cover: `[x, top, width]`.
  final List<double>? about;
}

/// The spine's band and its clearance from the cover and the lyrics.
const double focusSpineWidth = 48;
const double focusSpineGap = 20;

/// The square / portrait-tablet cover: this share of the width, short of the spine's strip.
const double focusBigCoverMaxShare = 0.86;

/// The least room under the big cover for the lyrics.
const double focusMinLyricsRoom = 110;

/// How far above the title an upcoming line's top may still show in the big-cover layouts.
const double focusTitleClearance = 40;

/// The same in the phone / centred layouts.
const double focusTitleRunOn = 16;

/// Two lyric lines and their margin above the title.
const double focusTwoLinesDp = 150;

/// From the big cover's foot to the window top.
const double focusBigCoverLyricGap = 8;

/// Between the cover and the lyrics where a near-square window holds the cover to the room they leave.
const double focusCoverLyricGap = 24;

const double _coverInkRun = 0.13;
const double _coverInkEnd = 8;

/// Two columns: About shares the title's left edge.
const double focusAboutX = 24;

/// The About facts' room over the artist in two columns without lyrics: two rows.
const double focusSoloAboutHeight = 58;

/// The narrowest window whose capped column puts the cover top-left with the spine.
const double focusSpineMinWindow = 600;

/// At least this much for a leaving line to give way in, where the lyrics start on the cover's foot.
const double focusLeaveFade = 12;

const double _tabletLyricStart = 0.53;
const double _tabletLyricMargin = 24;

/// The inset timed lyrics leave over a column's cover, and the one without, as shares of the height.
const double focusTimedPortraitInsetFraction = 0.05;
const double focusPortraitInsetFraction = 0.08;

/// Match the single column hero's actual margins: `[x, top, width, bottom]`.
List<double>? focusPortraitAbout(double left, double top, double width) {
  if (!left.isFinite || !top.isFinite || left < 0 || width <= 2 * left || top < 64) return null;
  return [left, top - 64, width - 2 * left, top - 8];
}

/// Measure wrapped lines with the same right margin the renderer reserves.
double focusWideLyricWidth(double width, double height, double available) => height >= 600 && width > height
    ? math.min(available, width * (1 - _tabletLyricStart) - _tabletLyricMargin)
    : available;

/// The column's cover set down by [inset], its foot [give] higher: it goes back up first, and is
/// smaller only by what that leaves.
List<double> focusCoverGiving(List<double> cover, double inset, double give) {
  final up = math.min(give, inset);
  final less = math.min(give - up, cover[3] * 0.5);
  final x = cover[0] > 0.5 ? cover[0] + less / 2 : cover[0];
  return [x, cover[1] + inset - up, cover[2] - less, cover[3] - less];
}

List<double>? _spineBeside(double x, double side) {
  const top = 44.0;
  final len = side - top - 40;
  return len < 120 ? null : [x, top, focusSpineWidth, len];
}

/// The layouts, after the prototype's screens:
///  - a column: the cover full-bleed on top, capped at half the height;
///  - two columns: the cover top-left, its right and bottom edges running into the pool, the lyrics
///    in the right column, the pool turning the other way.
/// [lyricsTopDp] is the app list's top; NaN = the prototype's rule. [coverInsetDp] is how far a
/// column's cover is set down from the window's top.
FocusStageGeometry focusStageGeometry({
  required double widthDp,
  required double heightDp,
  required bool twoColumn,
  required double lyricLeftDp,
  required double lyricWidthDp,
  required double controlsTopDp,
  required double titleTopDp,
  required double lyricsTopDp,
  required double lyricsBottomDp,
  required double appCoverRightDp,
  required double appCoverBottomDp,
  double coverInsetDp = 0,
}) {
  final scale = (math.min(widthDp, heightDp) / 470).clamp(1.0, 1.9);
  if (twoColumn && !lyricLeftDp.isNaN) {
    final compactSide = math.max(math.min(math.max(appCoverRightDp, appCoverBottomDp), lyricLeftDp - 24), 120.0);
    final grow = sstep(480, 600, heightDp);
    final spare = math.max(widthDp - lyricLeftDp - lyricWidthDp - _tabletLyricMargin, 0.0);
    final lyricX = lyricLeftDp + math.min(spare, math.max(widthDp * _tabletLyricStart - lyricLeftDp, 0.0)) * grow;
    // (a near-square window's cover, and the ink that runs on past its edge, end before the lyrics)
    final square = 1 - sstep(1.3, 1.55, widthDp / heightDp);
    final clear = (lyricX - focusCoverLyricGap * (1 - square / 2)) / (1 + _coverInkRun * square);
    final tabletSide = math.min(math.max(compactSide, math.min(heightDp * 0.76, lyricLeftDp * 1.16)), clear);
    final side = compactSide + (tabletSide - compactSide) * grow;
    final bottom = lyricsBottomDp.isNaN ? heightDp - 40 : lyricsBottomDp;
    final top = (lyricsTopDp.isNaN ? 96 : lyricsTopDp + 14) + 12 * grow;
    final type = focusActiveSize(lyricWidthDp, twoColumnHeightDp: heightDp) / focusActiveSize(lyricWidthDp);
    return FocusStageGeometry(
      about: [focusAboutX, math.min(compactSide + 18, heightDp * 0.68), compactSide - focusAboutX - 8],
      coverFull: [0, 0, side, side],
      layout: FocusInkLayout(
        edges: const [0, 0, 1, 1],
        far: const [1, 1, 0, 0],
        patternScale: scale,
        general: true,
        calmX: [lyricX - 60, widthDp],
        pivotDp: [lyricX - 20, heightDp * 0.54],
        dir: -1,
        sideFeather: twoColumnSideFeather,
        readable: artFirstReadable,
        bottomFeather: twoColumnBottomFeather,
        bleedWobble: twoColumnBleedWobble,
        bleedReach: twoColumnBleedReach,
        bleedSwirl: twoColumnBleedSwirl,
        flowTear: twoColumnFlowTear,
        inkEnd: lyricX + _coverInkEnd,
      ),
      frame: FocusLyricFrame(
        winTop: top,
        winBottom: bottom,
        row1: bottom - 24,
        lyricX: lyricX,
        lyricWidth: lyricWidthDp,
        dir: -1,
        edgeFade: 1,
        history: heightDp >= 600 && widthDp > heightDp ? 3 : 1,
        rowDp: FocusInkParams.fsActive * FocusInkParams.lineHeight * type,
      ),
    );
  }
  final halfSide = math.min(widthDp, heightDp * 0.5);
  final capped = halfSide < widthDp - 1;
  // near-square and portrait-tablet windows put the cover top-left with the spine on its right, where
  // the spine has the room; else centred
  final withSpine =
      capped && widthDp >= focusSpineMinWindow && widthDp - halfSide >= focusSpineWidth + 2 * focusSpineGap;
  final titleDp = titleTopDp.isNaN ? controlsTopDp + 120 : titleTopDp;
  // the inset timed lyrics leave over the cover: its size counts only this much, so it keeps from song to song
  final held = math.min(coverInsetDp, heightDp * focusTimedPortraitInsetFraction);
  final widest = math.min(widthDp - focusSpineWidth - 2 * focusSpineGap, widthDp * focusBigCoverMaxShare);
  final spare = titleDp - focusTwoLinesDp - held - widest;
  final lyricGap = held > 0
      ? (focusCoverLyricGap + 16 - spare).clamp(focusBigCoverLyricGap, focusCoverLyricGap)
      : focusBigCoverLyricGap;
  final double side;
  if (withSpine) {
    // never so big that a short square window falls under two lines
    final room = held > 0 ? focusTwoLinesDp + held + lyricGap : focusMinLyricsRoom;
    side = math.max(halfSide, math.min(widest, titleDp - room));
  } else if (capped) {
    // the cover and the lyrics' inset over it share the half
    side = halfSide - held;
  } else {
    side = halfSide;
  }
  final FocusInkLayout layout;
  if (capped) {
    layout = FocusInkLayout(
      edges: withSpine ? const [0, 0, 1, 1] : const [1, 0, 1, 1],
      far: withSpine ? const [1, 1, 0, 0] : const [0, 1, 0, 0],
      patternScale: scale,
      general: true,
      calmX: const [-1e5, 1e5],
      pivotDp: [widthDp * 0.65, heightDp * 0.7],
      dir: 1,
      sideFeather: withSpine ? wideSideFeather : cappedSideFeather,
      readable: artFirstReadable,
    );
  } else {
    layout = FocusInkLayout.phone(widthDp, heightDp);
  }
  // the app list's top (the hand-off), but never inside the cover's dissolve
  final foot = side + coverInsetDp;
  final double winTop;
  if (withSpine) {
    winTop = math.min(foot + lyricGap, titleDp - focusTwoLinesDp);
  } else if (lyricsTopDp.isNaN) {
    winTop = (controlsTopDp - 199).clamp(foot + 40, foot + 83);
  } else {
    winTop = math.max(lyricsTopDp + 14, foot + 24);
  }
  return FocusStageGeometry(
    coverFull: [withSpine ? 0 : (widthDp - side) / 2, 0, side, side],
    layout: layout,
    spine: withSpine ? _spineBeside(side + focusSpineGap, side) : null,
    frame: FocusLyricFrame(
      winTop: winTop,
      winBottom: titleDp,
      row1: controlsTopDp,
      lyricX: lyricLeftDp.isNaN ? 24 : lyricLeftDp,
      lyricWidth: lyricWidthDp,
      // (and where the window is too short for the long fade toward the title: there it sliced the next line)
      wholePhraseEntry:
          (widthDp < focusSpineMinWindow && heightDp > widthDp) || titleDp - winTop < focusLongFadeMinWindow,
      topGone: withSpine ? winTop - focusLeaveFade : math.min(foot, winTop - focusLeaveFade),
      emergeAt: withSpine ? titleDp - focusTitleClearance : titleDp - focusTitleRunOn,
    ),
  );
}
