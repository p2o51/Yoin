/// The playback bar's hold-to-rate (bar v3e, owner 2026-12-04, YOI-18; the prototype's dkRateHit /
/// dkRateWire, the Mac app's RateHold and Android's DesktopRateHold.kt). The heart never moves. Hold it
/// [DesktopShellTokens.rateHoldMs] and a standing rating bar rises above the score ring while, for a rated
/// song, the ring turns into the clear button (an unrated song has nothing to clear). Drag up into the bar
/// = the score under the pointer, live; release there = rate. Release on the clear button = clear (Undo in
/// the snackbar). Release anywhere else = cancel.
///
/// Geometry in logical pixels from the heart's top-left corner as laid out — never a scaled layer's, so a
/// press scale can't skew the score (the Mac's tests caught 8.6 read as 10 that way).
library;

import 'package:flutter/foundation.dart';

import '../theme/tokens.dart';

abstract final class DesktopRateGeometry {
  static const double heart = DesktopShellTokens.heart;
  static const double ring = DesktopShellTokens.ring;

  /// The ring's top, relative to the heart's top (negative: above it).
  static const double ringTop = -(DesktopShellTokens.ring + DesktopShellTokens.ringGap);

  /// The bar's foot, relative to the heart's top.
  static const double barBottom = ringTop - DesktopShellTokens.rateBarGap;
}

/// Where the held pointer is: on the clear button, in the bar (with the score it sets), or neither.
@immutable
final class DesktopRateHit {
  const DesktopRateHit({this.clear = false, this.inBar = false, this.draft});

  final bool clear;
  final bool inBar;
  final double? draft;

  @override
  bool operator ==(Object other) =>
      other is DesktopRateHit && other.clear == clear && other.inBar == inBar && other.draft == draft;

  @override
  int get hashCode => Object.hash(clear, inBar, draft);

  @override
  String toString() => 'DesktopRateHit(clear: $clear, inBar: $inBar, draft: $draft)';
}

/// Hit test for a pointer at ([x], [y]) from the heart's top-left corner. [rated]: only a rated song has a
/// clear button. The score is the bar's height under the pointer, in 0.1 steps, 0…10.
DesktopRateHit desktopRateHit(double x, double y, {required bool rated}) {
  const slop = DesktopShellTokens.rateClearSlop;
  const ringLeft = (DesktopRateGeometry.heart - DesktopRateGeometry.ring) / 2;
  final clear =
      rated &&
      x > ringLeft - slop &&
      x < ringLeft + DesktopRateGeometry.ring + slop &&
      y > DesktopRateGeometry.ringTop - slop &&
      y < DesktopRateGeometry.ringTop + DesktopRateGeometry.ring + slop;
  final inBar =
      !clear &&
      (x - DesktopRateGeometry.heart / 2).abs() <
          DesktopShellTokens.rateBarWidth / 2 + DesktopShellTokens.rateBarSideSlop &&
      y < DesktopRateGeometry.barBottom + DesktopShellTokens.rateBarFootSlop;
  final draft = inBar
      ? (((DesktopRateGeometry.barBottom - y) / DesktopShellTokens.rateBarHeight * 10).clamp(0.0, 10.0) * 10).round() /
            10
      : null;
  return DesktopRateHit(clear: clear, inBar: inBar, draft: draft);
}

/// What a release did.
sealed class DesktopRateOutcome {
  const DesktopRateOutcome();
}

final class DesktopRated extends DesktopRateOutcome {
  const DesktopRated(this.score);
  final double score;

  @override
  bool operator ==(Object other) => other is DesktopRated && other.score == score;

  @override
  int get hashCode => score.hashCode;
}

final class DesktopRateCleared extends DesktopRateOutcome {
  const DesktopRateCleared();
}

final class DesktopRateCancelled extends DesktopRateOutcome {
  const DesktopRateCancelled();
}

extension DesktopRateHitOutcome on DesktopRateHit {
  DesktopRateOutcome get outcome => switch (this) {
    DesktopRateHit(clear: true) => const DesktopRateCleared(),
    DesktopRateHit(inBar: true, :final draft?) => DesktopRated(draft),
    _ => const DesktopRateCancelled(),
  };
}

/// The hold's state, read by the ring, the heart and the rising bar.
class DesktopRateHold extends ChangeNotifier {
  bool _open = false;
  DesktopRateHit _hit = const DesktopRateHit();

  /// The heart is held: the bar shows (and, for a rated song, the ring is the clear button).
  bool get open => _open;
  DesktopRateHit get hit => _hit;

  void start(double x, double y, {required bool rated}) {
    _open = true;
    _hit = desktopRateHit(x, y, rated: rated);
    notifyListeners();
  }

  void move(double x, double y, {required bool rated}) {
    if (!_open) return;
    final next = desktopRateHit(x, y, rated: rated);
    if (next == _hit) return;
    _hit = next;
    notifyListeners();
  }

  /// Ends the hold; returns what the release does.
  DesktopRateOutcome release() {
    final o = _open ? _hit.outcome : const DesktopRateCancelled();
    _reset();
    return o;
  }

  /// Ends the hold without a release (the pointer was taken away, the song changed).
  void cancel() => _reset();

  void _reset() {
    if (!_open) return;
    _open = false;
    _hit = const DesktopRateHit();
    notifyListeners();
  }
}
