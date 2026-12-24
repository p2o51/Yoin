/// Where a cover's side dissolves into the pool on wide layouts (Android FocusInkSubjects.kt, YOI-65): a narrow band
/// at the cover's outer edge, which the cover's faces and its detail per column only shift.
///
/// HarmonyOS has no face detector here, so [FocusCoverSubjects.faces] stays empty and the detail alone decides.
library;

import 'dart:math' as math;
import 'dart:typed_data';

import 'package:flutter/foundation.dart';

/// A face on the cover (uv, 0..1 of the cover's width / height): its centre and half its width.
typedef FocusFace = ({double cx, double cy, double halfW});

/// What the stage knows of a cover's subjects. [columns]: detail per column, mean 1 (empty = unknown).
@immutable
final class FocusCoverSubjects {
  const FocusCoverSubjects(this.faces, this.columns);

  static const none = FocusCoverSubjects([], []);

  final List<FocusFace> faces;
  final List<double> columns;
}

/// Where a dissolving right edge stands ([k], a share of the cover's width: the edge the dissolve is measured from),
/// how wide its band and wander are ([f], times the layout's), and the bottom edge's dissolve depth ([bottom], a share
/// of the cover's height; null = the layout's own).
@immutable
final class FocusCoverCut {
  const FocusCoverCut(this.k, this.f, [this.bottom]);

  static const full = FocusCoverCut(1, 1);

  final double k;
  final double f;
  final double? bottom;

  @override
  bool operator ==(Object other) =>
      other is FocusCoverCut && other.k == k && other.f == f && other.bottom == bottom;

  @override
  int get hashCode => Object.hash(k, f, bottom);

  @override
  String toString() => 'FocusCoverCut($k, $f, $bottom)';
}

/// The wide layouts' dissolve band: this share of the cover's width (right) / height (bottom).
const double focusWideBand = 0.11;

/// At least this share of the cover stays fully clear (no dissolve at all) on wide layouts.
const double focusWideClear = 0.85;

/// The band's edge by default (the dissolve runs from this less the band to about the rect's edge).
const double focusCutDefault = focusWideClear + focusWideBand;

const double _faceWeight = 3;
const double _detailWeight = 0.6;
const double _shiftWeight = 0.4;

/// Only widens the wash where the enlarged tablet print extends into the lyric column ([lyricLeft], dp from the
/// cover's left; [side] the cover's width, [edge] its cut's [FocusCoverCut.k]).
double focusRightBand(FocusCoverSubjects subjects, double lyricLeft, double side, double edge) {
  if (!lyricLeft.isFinite || side <= lyricLeft || side <= 0) return focusWideBand;
  final overlap = 1 - lyricLeft / side;
  var faceEnd = 0.0;
  for (final (i, face) in subjects.faces.indexed) {
    final end = face.cx + face.halfW;
    if (i == 0 || end > faceEnd) faceEnd = end;
  }
  return math.min(focusWideBand + overlap, edge - faceEnd).clamp(focusWideBand, 0.36);
}

/// [cut] (a cover's own, [focusCoverCut]) in a layout whose cover is [width] by [height] dp beside lyrics starting
/// [lyricLeft] dp from its left (NaN: none beside it), its sides dissolving [sideFeather] times the bottom's depth.
/// The bottom keeps its short dissolve. For layouts whose right edge alone runs into the pool; others keep
/// [FocusCoverCut.full].
FocusCoverCut focusWideCoverCut(
  FocusCoverSubjects subjects,
  FocusCoverCut cut, {
  required double width,
  required double height,
  required double lyricLeft,
  required double sideFeather,
}) {
  if (width <= 1 || height <= 1) return FocusCoverCut.full;
  final band = focusRightBand(subjects, lyricLeft, width, cut.k);
  return FocusCoverCut(cut.k, band * width / (focusWideBand * height * sideFeather), focusWideBand);
}

/// The cover's opacity at [x] (share of its width) for a right edge at [k] with a dissolve [sD] deep (the cover
/// pass's profile).
double focusCutAlpha(double x, double k, double sD) {
  final v = (((k - x) / sD + 0.5) / 1.5).clamp(0.0, 1.0);
  return v * v * (3 - 2 * v);
}

double _ambiguity(double a) => 4 * a * (1 - a);

/// Where the narrow band ([band], a share of the cover's width) stands for a cover with [subjects]: from
/// [focusCutDefault] up to the rect's edge (never left of it: the clear share is kept), shifted off a face that would
/// sit in it and toward a quiet stretch. The band's width never changes; its fully clear part ends at k less [band].
FocusCoverCut focusCoverCut(FocusCoverSubjects subjects, {double band = focusWideBand}) {
  if (band <= 0) return FocusCoverCut.full;
  final cols = subjects.columns;
  final kMin = focusWideClear + band;
  var best = kMin;
  var bestCost = double.infinity;
  for (var step = 0; ; step++) {
    final k = kMin + step * 0.005;
    if (k > 1.0001) break;
    var cost = 0.0;
    for (final face in subjects.faces) {
      final x0 = face.cx - face.halfW;
      final x1 = face.cx + face.halfW;
      var lo = 1.0;
      var hi = 0.0;
      for (var s = 0; s <= 12; s++) {
        final a = focusCutAlpha(x0 + (x1 - x0) * s / 12, k, band);
        lo = math.min(lo, a);
        hi = math.max(hi, a);
      }
      cost += _faceWeight * math.min(1 - lo, hi) * (face.halfW / 0.06).clamp(0.6, 1.6);
    }
    if (cols.isNotEmpty) {
      var num = 0.0;
      var den = 0.0;
      for (var c = 0; c < cols.length; c++) {
        final amb = _ambiguity(focusCutAlpha((c + 0.5) / cols.length, k, band));
        num += cols[c] * amb;
        den += amb;
      }
      if (den > 1e-3) cost += _detailWeight * (num / den - 1);
    }
    cost += _shiftWeight * ((k - kMin) / band) * ((k - kMin) / band);
    if (cost < bestCost - 1e-5) {
      bestCost = cost;
      best = k;
    }
  }
  return FocusCoverCut(best, 1);
}

/// The cover's detail per column ([n] columns, mean 1, lightly smoothed): luminance edge energy over the picture's
/// upper four fifths (its foot dissolves into the pool anyway). [argb] is [w] by [h].
List<double> focusColumnDetail(Uint32List argb, int w, int h, {int n = 48}) {
  if (w < 3 || h < 3 || argb.length < w * h) return const [];
  double lum(int p) => (((p >> 16) & 0xFF) * 0.299 + ((p >> 8) & 0xFF) * 0.587 + (p & 0xFF) * 0.114) / 255;
  final raw = Float64List(n);
  final rows = math.max((h * 0.8).toInt(), 2);
  for (var y = 1; y < rows; y++) {
    for (var x = 1; x < w; x++) {
      final l = lum(argb[y * w + x]);
      final e = (l - lum(argb[y * w + x - 1])).abs() + (l - lum(argb[(y - 1) * w + x])).abs();
      raw[math.min(n - 1, x * n ~/ w)] += e;
    }
  }
  final smooth = Float64List(n);
  var total = 0.0;
  for (var i = 0; i < n; i++) {
    var s = 0.0;
    var c = 0;
    for (var j = math.max(0, i - 2); j <= math.min(n - 1, i + 2); j++) {
      s += raw[j];
      c++;
    }
    smooth[i] = s / c;
    total += smooth[i];
  }
  final mean = total / n;
  if (mean <= 1e-6) return const [];
  for (var i = 0; i < n; i++) {
    smooth[i] /= mean;
  }
  return smooth;
}
