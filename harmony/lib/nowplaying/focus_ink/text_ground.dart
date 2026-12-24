/// The ink that comes up under type (Android FocusTextGround.kt, and the ground colours of FocusInkUniforms.kt): under
/// the title, the artist and the About facts, and under the line being sung. These change the pool, never the letters.
library;

import 'dart:math' as math;

import 'package:flutter/foundation.dart';

import 'ink_color.dart';

/// The type the app sets over the ink (dp), how much of its ground shows ([shown]), and its faintest [ink]; [aside]
/// is the fact set up the side of a cover (left, top, right, bottom), showing by [asideShown]. The shader brings the
/// paper's ink up under it where the ground is too dark for dark type, or too bright for light type.
@immutable
final class FocusTextGround {
  const FocusTextGround({
    required this.left,
    required this.top,
    required this.right,
    required this.bottom,
    required this.shown,
    required this.ink,
    this.aside,
    this.asideShown = 0,
    this.thinning = focusTextGroundUnder,
  });

  final double left;
  final double top;
  final double right;
  final double bottom;
  final double shown;
  final Rgb ink;
  final List<double>? aside;
  final double asideShown;

  /// How fast the ground thins out sideways, × its distance.
  final double thinning;

  /// Everything the drawn ground depends on but its colour; a change means the base must be drawn again.
  int get signature =>
      Object.hash(left, top, right, bottom, shown, aside == null ? null : Object.hashAll(aside!), asideShown, thinning);
}

/// The ground for a title's block at [left], [top], [bottom] (dp, stage-local) whose type is [width] wide, with the
/// About facts ([about], showing by [aboutShown]) or, with the controls, the song's times ([times], by [timesShown])
/// over it. By [beside] (0..1) the cover stands next to it, not over it: the ground then ends short of the picture.
/// It runs on past the window's foot and the side it stands at, so no end of it shows there.
FocusTextGround? focusTextGround({
  required double left,
  required double top,
  required double bottom,
  required double width,
  ({double top, double width})? about,
  double aboutShown = 0,
  required double windowWidth,
  double shown = 1,
  required Rgb ink,
  List<double>? aside,
  double asideShown = 0,
  ({double top, double width})? times,
  double timesShown = 0,
  double beside = 0,
}) {
  if (!(left + top + bottom + width).isFinite || width <= 0) return null;
  final k = aboutShown.clamp(0.0, 1.0);
  final t = timesShown.clamp(0.0, 1.0);
  double up(({double top, double width})? block, double by) =>
      block == null ? top : top + (math.min(block.top, top) - top) * by;
  double out(({double top, double width})? block, double by) =>
      block == null ? width : math.max(width, width + (block.width - width) * by);
  final first = math.min(up(about, k), up(times, t));
  final right = left + math.max(out(about, k), out(times, t));
  final near = left <= windowWidth - right;
  return FocusTextGround(
    left: near ? -_groundOff : left,
    top: first,
    right: near ? right : windowWidth + _groundOff,
    bottom: bottom + _groundOff,
    shown: shown,
    ink: ink,
    aside: aside,
    asideShown: aside == null ? 0 : asideShown,
    thinning: focusTextGroundUnder + (focusTextGroundBeside - focusTextGroundUnder) * beside.clamp(0.0, 1.0),
  );
}

/// Where a fact [length] long stands in the strip [spine] (x y w h): up its middle from its foot, inside its end
/// fades.
List<double> focusSpineInk(List<double> spine, double length) {
  final mid = spine[0] + spine[2] / 2;
  final foot = spine[1] + spine[3] - _spineEnd;
  return [mid - _spineHalfLine, math.max(foot - length, spine[1] + _spineEnd), mid + _spineHalfLine, foot];
}

const double _spineEnd = 20;
const double _spineHalfLine = 9;
const double _groundOff = 1000;

/// [FocusTextGround.thinning] under a cover, and beside one.
const double focusTextGroundUnder = 0.34;
const double focusTextGroundBeside = 1.5;

/// The luminance a ground needs for type of [ink] (light on a [dark] one) to read at 4.5:1, with a little to spare
/// for the grain.
double focusTextNeed(Rgb ink, {required bool dark}) {
  final lum = relativeLuminance(ink) + 0.05;
  return dark ? math.max(lum / 4.5 - 0.05, 0) / _needSpareDark : (4.5 * lum - 0.05) * _needSpare;
}

/// The [paper]'s ink that comes up under type whose ground must be at [need]: lit past it, or deepened below it.
Rgb focusTextPaper(Rgb paper, double need, {required bool dark}) =>
    dark ? focusPaperAt(paper, need * _groundDeep, dark: true) : focusPaperLit(paper, need * _groundHead);

/// A grey's relative luminance as the shader reckons it (gamma 2).
double focusGroundLum(double luminance) {
  final s = linearToSrgb(luminance);
  return s * s;
}

const double _needSpare = 1.06;

/// (more on a dark ground: there the shader's gamma 2 takes a strong colour for darker than it is)
const double _needSpareDark = 1.16;
const double _groundHead = 1.4;
const double _groundDeep = 0.65;

/// The [paper] at a luminance that carries the current line's type: thinned under dark type, deepened under light.
Rgb focusSungGround(Rgb paper, {required bool dark}) => focusPaperAt(paper, dark ? 0.095 : 0.33, dark: dark);

/// The [paper] thinned ([dark]: deepened) as far as it takes to reach [luminance].
Rgb focusPaperAt(Rgb paper, double luminance, {required bool dark}) {
  final lum = relativeLuminance(paper);
  if (dark ? lum <= luminance : lum >= luminance) return paper;
  final end = dark ? 0.0 : 1.0;
  Rgb at(double t) => [for (final v in paper) v + (end - v) * t];
  var low = 0.0;
  var high = 1.0;
  for (var i = 0; i < 16; i++) {
    final mid = (low + high) / 2;
    final l = relativeLuminance(at(mid));
    if (dark ? l > luminance : l < luminance) {
      low = mid;
    } else {
      high = mid;
    }
  }
  return at(high);
}

/// The [paper] lit up in its own hue to [luminance] (thinned on from where a channel is full): never paler ink than
/// its own.
Rgb focusPaperLit(Rgb paper, double luminance) {
  final most = paper.reduce(math.max);
  if (relativeLuminance(paper) >= luminance || most <= 0) return focusPaperAt(paper, luminance, dark: false);
  Rgb at(double k) => [for (final v in paper) math.min(v * k, 1)];
  var low = 1.0;
  var high = 1 / most;
  if (relativeLuminance(at(high)) < luminance) return focusPaperAt(at(high), luminance, dark: false);
  for (var i = 0; i < 16; i++) {
    final mid = (low + high) / 2;
    if (relativeLuminance(at(mid)) < luminance) {
      low = mid;
    } else {
      high = mid;
    }
  }
  return at(high);
}
