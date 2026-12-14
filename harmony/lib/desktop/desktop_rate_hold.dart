/// The playback bar's hold-to-rate (bar v3f, owner 2026-12-05, YOI-43: "long-press the score ring for the
/// rating bar; the heart's long-press is the playlist"). The ring never moves. Hold it
/// [DesktopShellTokens.rateHoldMs] (touch or mouse) and a standing rating bar rises above it while, for a
/// rated song, the ring itself turns into the clear button (an unrated song has nothing to clear). Drag up
/// into the bar = the score under the pointer, live; release there = rate. Release on the clear button =
/// clear (Undo in the snackbar). Release anywhere else = cancel.
///
/// The press that opens the hold lands on the ring, so the clear button only takes a release once the
/// pointer has left the ring and come back: a long-press let go where it started clears nothing.
///
/// Geometry in logical pixels from the ring's top-left corner as laid out — never a scaled layer's, so the
/// clear button's swell can't skew the score (the Mac's tests caught 8.6 read as 10 that way).
library;

import 'package:flutter/foundation.dart';

import '../theme/tokens.dart';

abstract final class DesktopRateGeometry {
  static const double ring = DesktopShellTokens.ring;

  /// The bar's foot, relative to the ring's top.
  static const double barBottom = -DesktopShellTokens.rateBarGap;
}

/// Whether ([x], [y]) from the ring's top-left corner is on the ring, give or take
/// [DesktopShellTokens.rateClearSlop].
bool desktopOnRing(double x, double y) {
  const slop = DesktopShellTokens.rateClearSlop;
  return x > -slop && x < DesktopRateGeometry.ring + slop && y > -slop && y < DesktopRateGeometry.ring + slop;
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

/// Hit test for a pointer at ([x], [y]) from the ring's top-left corner. [rated]: only a rated song's ring
/// is a clear button. The score is the bar's height under the pointer, in 0.1 steps, 0…10.
DesktopRateHit desktopRateHit(double x, double y, {required bool rated}) {
  final clear = rated && desktopOnRing(x, y);
  final inBar =
      !clear &&
      (x - DesktopRateGeometry.ring / 2).abs() <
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

/// The hold's state, read by the ring and the rising bar.
class DesktopRateHold extends ChangeNotifier {
  bool _open = false;
  bool _leftRing = false;
  DesktopRateHit _hit = const DesktopRateHit();

  /// The ring is held: the bar shows (and, for a rated song, the ring is the clear button).
  bool get open => _open;
  DesktopRateHit get hit => _hit;

  void start(double x, double y, {required bool rated}) {
    _open = true;
    _leftRing = !desktopOnRing(x, y);
    _hit = _test(x, y, rated: rated);
    notifyListeners();
  }

  void move(double x, double y, {required bool rated}) {
    if (!_open) return;
    if (!_leftRing && !desktopOnRing(x, y)) _leftRing = true;
    final next = _test(x, y, rated: rated);
    if (next == _hit) return;
    _hit = next;
    notifyListeners();
  }

  /// The pointer still on the ring it pressed is on neither the clear button nor the bar.
  DesktopRateHit _test(double x, double y, {required bool rated}) {
    final hit = desktopRateHit(x, y, rated: rated);
    return hit.clear && !_leftRing ? const DesktopRateHit() : hit;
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
    _leftRing = false;
    _hit = const DesktopRateHit();
    notifyListeners();
  }
}
