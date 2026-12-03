/// The song sheet's record row (Android TrackMenu.kt TrackMenuRecordRow, owner 2026-12-03): the song's
/// notes and About counts inside a thin rating bar, its score at the bar's end, and the note button to
/// its Scrapbook. Replaces the sheet's "View in Scrapbook" row.
library;

import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter/semantics.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../../nowplaying/haptics.dart';
import '../../nowplaying/now_playing_chrome.dart';
import '../../nowplaying/nowplaying_strings.dart';
import '../../nowplaying/rating_and_heart.dart' show formatRating, ratingAtFraction;
import '../../theme/motion.dart';
import '../../theme/tokens.dart';
import 'component_strings.dart';

/// What the record row reads, live: non-blank notes, About entries (questions and the listener's own), the score.
@immutable
final class TrackMenuRecordCounts {
  const TrackMenuRecordCounts({this.notes = 0, this.about = 0});
  final int notes;
  final int about;

  @override
  bool operator ==(Object other) => other is TrackMenuRecordCounts && other.notes == notes && other.about == about;

  @override
  int get hashCode => Object.hash(notes, about);
}

/// The record row's content: the song ([songId]), its counts and score, what a committed score writes, and the
/// way to its Scrapbook (null: there is none, and no button).
@immutable
final class TrackMenuRecord {
  const TrackMenuRecord({
    required this.songId,
    required this.notes,
    required this.about,
    required this.rating,
    required this.onRatingCommit,
    this.onRatingClear,
    this.onOpenScrapbook,
  });

  final String songId;
  final int notes;
  final int about;
  final double? rating;
  final ValueChanged<double> onRatingCommit;
  final VoidCallback? onRatingClear;
  final VoidCallback? onOpenScrapbook;
}

/// "4 notes, 2 About" ("4 条笔记，2 条关于"): a part that is 0 is left out, and with both 0 there are no words.
String? trackMenuRecordLine(int notes, int about, ComponentStrings strings) {
  final parts = [if (notes > 0) strings.recordNotes(notes), if (about > 0) strings.recordAbout(about)];
  return switch (parts.length) {
    0 => null,
    1 => parts.single,
    _ => strings.recordBoth(parts[0], parts[1]),
  };
}

/// The record row's rating bar, for tests.
const Key trackMenuRecordBarKey = ValueKey('trackMenuRecordBar');

/// The row above the sheet's buttons (owner 2026-12-03, c.png): Now Playing's rating bar lying down and thinner,
/// the counts inside its start and the score inside its end, both split along the fill's edge as Now Playing's
/// number is (onSurfaceVariant over the track, onPrimary over the fill), so they read on a cover's colours too;
/// unrated, an empty track and no number. It rates as Now Playing's does, draft then commit: a tap or a sideways
/// drag past touch slop (a vertical swipe still scrolls or drags the sheet), written once as the finger lifts. At
/// its end, the note button to the song's Scrapbook.
class TrackMenuRecordRow extends StatefulWidget {
  const TrackMenuRecordRow({super.key, required this.record});

  final TrackMenuRecord record;

  @override
  State<TrackMenuRecordRow> createState() => _TrackMenuRecordRowState();
}

class _TrackMenuRecordRowState extends State<TrackMenuRecordRow> {
  double? _draft;
  bool _cleared = false;
  bool _held = false;

  @override
  void didUpdateWidget(TrackMenuRecordRow oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.record.songId != widget.record.songId) {
      _draft = null;
      _cleared = false;
      _held = false;
    } else if (oldWidget.record.rating != widget.record.rating && !_held) {
      // The stored score moved (the commit landed, or a write elsewhere): it is what the bar shows again.
      _draft = null;
      _cleared = false;
    }
  }

  @override
  Widget build(BuildContext context) {
    final record = widget.record;
    final line = trackMenuRecordLine(record.notes, record.about, ComponentStrings.of(context));
    final shown = _draft ?? (_cleared ? null : record.rating);
    return Row(
      children: [
        Expanded(
          child: TrackMenuRecordBar(
            key: trackMenuRecordBarKey,
            rating: shown,
            startLabel: line,
            onChanged: (value) => setState(() {
              _draft = value;
              _cleared = false;
            }),
            onActive: (active) {
              _held = active;
              if (!active && _draft != null) record.onRatingCommit(_draft!);
            },
            onClear: switch (record.onRatingClear) {
              null => null,
              final clear => () {
                setState(() {
                  _draft = null;
                  _cleared = true;
                });
                clear();
              },
            },
          ),
        ),
        if (record.onOpenScrapbook case final open?) ...[
          const SizedBox(width: SheetTokens.trackMenuRecordGap),
          _NoteButton(onTap: open),
        ],
      ],
    );
  }
}

/// The note button at the row's end (Android FilledTonalIconButton): the song's cards on its album's second page.
class _NoteButton extends StatelessWidget {
  const _NoteButton({required this.onTap});
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    const size = SheetTokens.trackMenuRecordHeight;
    return IconButton.filledTonal(
      onPressed: onTap,
      style: IconButton.styleFrom(
        backgroundColor: colors.surfaceContainerHigh,
        foregroundColor: colors.onSurfaceVariant,
        fixedSize: const Size.square(size),
        minimumSize: const Size.square(size),
        padding: EdgeInsets.zero,
        tapTargetSize: MaterialTapTargetSize.shrinkWrap,
      ),
      icon: Icon(YoinSymbols.note, semanticLabel: ComponentStrings.of(context).viewInScrapbook),
    );
  }
}

/// The record row's bar: Now Playing's rating bar lying down ([SheetTokens.trackMenuRecordHeight] across), filled
/// from the start to rating / 10 on the default spatial spring, 0.1 a step. Unlike Now Playing's it waits: a tap
/// rates, a drag along it rates once past touch slop, and a vertical swipe goes to the sheet. [onActive] is true
/// while a finger sets it and false as it lifts (where the caller commits). [startLabel] sits at its start and the
/// number at its end, each drawn twice and split along the fill's edge.
class TrackMenuRecordBar extends StatefulWidget {
  const TrackMenuRecordBar({
    super.key,
    required this.rating,
    required this.onChanged,
    required this.onActive,
    this.startLabel,
    this.onClear,
  });

  final double? rating;
  final ValueChanged<double> onChanged;
  final ValueChanged<bool> onActive;
  final String? startLabel;

  /// The accessibility action "Clear rating" while the bar holds a score. Null: no clear.
  final VoidCallback? onClear;

  @override
  State<TrackMenuRecordBar> createState() => _TrackMenuRecordBarState();
}

class _TrackMenuRecordBarState extends State<TrackMenuRecordBar> with TickerProviderStateMixin {
  late final SpringValue _fill = SpringValue(
    vsync: this,
    initial: _fractionOf(widget.rating),
    spring: YoinSprings.defaultSpatial,
  );
  late final SpringValue _labelShown = SpringValue(
    vsync: this,
    initial: widget.rating == null ? 0 : 1,
    spring: YoinSprings.defaultEffects,
  );

  String _lastLabel = '';
  bool _held = false;

  /// The last value set by this press (the first one sets the baseline silently; each 0.1 after it ticks).
  double? _lastSnapped;
  double _width = 1;

  static double _fractionOf(double? rating) => ((rating ?? 0) / 10).clamp(0.0, 1.0);

  @override
  void initState() {
    super.initState();
    if (widget.rating != null) _lastLabel = formatRating(widget.rating!);
  }

  @override
  void didUpdateWidget(TrackMenuRecordBar oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.rating != widget.rating) _sync();
  }

  @override
  void dispose() {
    _fill.dispose();
    _labelShown.dispose();
    super.dispose();
  }

  bool get _reduced => MediaQuery.disableAnimationsOf(context);

  void _sync() {
    final rating = widget.rating;
    if (rating != null) _lastLabel = formatRating(rating);
    final room = NowPlayingChrome.ratingLabelFits(_width, vertical: false);
    final fill = _fractionOf(rating);
    final label = rating != null && (room || _held) ? 1.0 : 0.0;
    if (_reduced) {
      _fill.snapTo(fill);
      _labelShown.snapTo(label);
    } else {
      _fill.animateTo(fill);
      _labelShown.animateTo(label);
    }
  }

  double _valueAt(double dx) {
    final rtl = Directionality.of(context) == TextDirection.rtl;
    final along = rtl ? _width - dx : dx;
    return ratingAtFraction(along / _width);
  }

  void _apply(double dx) {
    final value = _valueAt(dx);
    if (_lastSnapped != null && value != _lastSnapped) YoinHaptics.tick();
    _lastSnapped = value;
    widget.onChanged(value);
  }

  void _start() {
    _held = true;
    _lastSnapped = null;
    widget.onActive(true);
  }

  void _end() {
    if (!_held) return;
    _held = false;
    widget.onActive(false);
    _sync();
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final text = Theme.of(context).textTheme;
    final strings = NowPlayingStrings.of(context);
    final rating = widget.rating;
    return LayoutBuilder(
      builder: (context, constraints) {
        final width = math.max(1.0, constraints.maxWidth);
        if (width != _width) {
          _width = width;
          WidgetsBinding.instance.addPostFrameCallback((_) {
            if (mounted) _sync();
          });
        }
        return Semantics(
          container: true,
          slider: true,
          label: widget.startLabel,
          value: rating == null ? strings.ratingUnrated : strings.ratingState(formatRating(rating)),
          customSemanticsActions: widget.onClear != null && rating != null
              ? <CustomSemanticsAction, VoidCallback>{
                  CustomSemanticsAction(label: strings.ratingClear): widget.onClear!,
                }
              : null,
          child: GestureDetector(
            behavior: HitTestBehavior.opaque,
            // Lifted before any drag: a tap, which still rates.
            onTapUp: (d) {
              _start();
              _apply(d.localPosition.dx);
              _end();
            },
            onHorizontalDragStart: (d) {
              _start();
              _apply(d.localPosition.dx);
            },
            onHorizontalDragUpdate: (d) => _apply(d.localPosition.dx),
            onHorizontalDragEnd: (_) => _end(),
            onHorizontalDragCancel: _end,
            child: SizedBox(
              height: SheetTokens.trackMenuRecordHeight,
              width: double.infinity,
              child: AnimatedBuilder(
                animation: Listenable.merge([_fill.animation, _labelShown.animation]),
                builder: (context, _) => CustomPaint(
                  painter: _RecordBarPainter(
                    fraction: _fill.value.clamp(0.0, 1.0),
                    trackColor: colors.surfaceContainerHighest,
                    fillColor: colors.primary,
                    startLabel: widget.startLabel,
                    startStyle: text.labelLarge!,
                    number: _lastLabel,
                    numberAlpha: _labelShown.value.clamp(0.0, 1.0),
                    numberStyle: text.titleMedium!.copyWith(fontFeatures: const [FontFeature.tabularFigures()]),
                    trackLabelColor: colors.onSurfaceVariant,
                    fillLabelColor: colors.onPrimary,
                    textDirection: Directionality.of(context),
                    textScaler: MediaQuery.textScalerOf(context),
                  ),
                  child: const SizedBox.expand(),
                ),
              ),
            ),
          ),
        );
      },
    );
  }
}

/// The track, the fill's capsule from the start, and both labels drawn twice: the track's colours, then the
/// fill's inside the fill's own outline (its rounded end included).
class _RecordBarPainter extends CustomPainter {
  const _RecordBarPainter({
    required this.fraction,
    required this.trackColor,
    required this.fillColor,
    required this.startLabel,
    required this.startStyle,
    required this.number,
    required this.numberAlpha,
    required this.numberStyle,
    required this.trackLabelColor,
    required this.fillLabelColor,
    required this.textDirection,
    required this.textScaler,
  });

  final double fraction;
  final Color trackColor;
  final Color fillColor;
  final String? startLabel;
  final TextStyle startStyle;
  final String number;
  final double numberAlpha;
  final TextStyle numberStyle;
  final Color trackLabelColor;
  final Color fillLabelColor;
  final TextDirection textDirection;
  final TextScaler textScaler;

  bool get _rtl => textDirection == TextDirection.rtl;

  /// The fill's capsule at [fraction] (null: none), trimmed to the track while it is shorter than the bar is thick.
  Path? _fillPath(Size size) {
    if (fraction <= 0) return null;
    final w = size.width * fraction;
    final left = _rtl ? size.width - w : 0.0;
    final rect = Rect.fromLTWH(left, 0, w, size.height);
    final fill = Path()..addRRect(RRect.fromRectAndRadius(rect, Radius.circular(math.min(w, size.height) / 2)));
    if (w >= size.height) return fill;
    final track = Path()..addRRect(RRect.fromRectAndRadius(Offset.zero & size, Radius.circular(size.height / 2)));
    return Path.combine(PathOperation.intersect, track, fill);
  }

  void _paintLabels(Canvas canvas, Size size, Color color) {
    final start = startLabel;
    if (start != null && start.isNotEmpty) {
      final room = size.width - SheetTokens.trackMenuRecordStartPadding - SheetTokens.trackMenuRecordStartEndReserve;
      if (room > 0) {
        final tp = TextPainter(
          text: TextSpan(
            text: start,
            style: startStyle.copyWith(color: color),
          ),
          textDirection: textDirection,
          textScaler: textScaler,
          maxLines: 1,
          ellipsis: '…',
        )..layout(maxWidth: room);
        final x = _rtl
            ? size.width - SheetTokens.trackMenuRecordStartPadding - tp.width
            : SheetTokens.trackMenuRecordStartPadding;
        tp.paint(canvas, Offset(x, (size.height - tp.height) / 2));
      }
    }
    if (numberAlpha > 0.001 && number.isNotEmpty) {
      final tp = TextPainter(
        text: TextSpan(
          text: number,
          style: numberStyle.copyWith(color: color.withValues(alpha: color.a * numberAlpha)),
        ),
        textDirection: textDirection,
        textScaler: textScaler,
        maxLines: 1,
      )..layout();
      // The whole score inside the end cap, flush to its padding.
      final x = _rtl
          ? SheetTokens.trackMenuRecordScoreEndPadding
          : size.width - SheetTokens.trackMenuRecordScoreEndPadding - tp.width;
      tp.paint(canvas, Offset(x, (size.height - tp.height) / 2));
    }
  }

  @override
  void paint(Canvas canvas, Size size) {
    if (size.isEmpty) return;
    final track = RRect.fromRectAndRadius(Offset.zero & size, Radius.circular(size.height / 2));
    canvas.drawRRect(track, Paint()..color = trackColor);
    final fill = _fillPath(size);
    if (fill != null) canvas.drawPath(fill, Paint()..color = fillColor);
    _paintLabels(canvas, size, trackLabelColor);
    if (fill != null) {
      canvas.save();
      canvas.clipPath(fill);
      _paintLabels(canvas, size, fillLabelColor);
      canvas.restore();
    }
  }

  @override
  bool shouldRepaint(_RecordBarPainter old) =>
      old.fraction != fraction ||
      old.trackColor != trackColor ||
      old.fillColor != fillColor ||
      old.startLabel != startLabel ||
      old.startStyle != startStyle ||
      old.number != number ||
      old.numberAlpha != numberAlpha ||
      old.numberStyle != numberStyle ||
      old.trackLabelColor != trackLabelColor ||
      old.fillLabelColor != fillLabelColor ||
      old.textDirection != textDirection ||
      old.textScaler != textScaler;
}
