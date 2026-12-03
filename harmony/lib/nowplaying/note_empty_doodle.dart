import 'dart:collection';
import 'dart:math' as math;

import 'package:flutter/material.dart';

import '../theme/tokens.dart';
import '../ui/component/doodle/doodle.dart';

// The Note page's empty state (NoteEmptyDoodle.kt, 2026-10-08 owner: a doodle
// instead of a prompt). Three drawings, one picked at random per song:
// - stroke: a wave pulled out of the playhead's dot that lands as a note — the
//   same idea as the progress wave and its note anchors;
// - paper: a tilted sticky note whose third line stops halfway, a caret waiting;
// - mark: the app icon's three arrows sketched in a loose circle.
//
// Drawn with the app's one doodle hand (ui/component/doodle/doodle.dart): the
// path data is the approved web prototype's, as Android has it.

/// The three drawings (NoteDoodle).
enum NoteDoodle { stroke, paper, mark }

/// How many songs' picks are remembered.
const int _rememberedPicks = 64;
final LinkedHashMap<Object, NoteDoodle> _picks = LinkedHashMap();

/// The doodle for [song]: one of the three at random the first time, the same
/// one every time after (the most recent [_rememberedPicks] songs).
NoteDoodle noteDoodleFor(Object song, {math.Random? random}) {
  final kept = _picks.remove(song);
  final pick = kept ?? NoteDoodle.values[(random ?? math.Random()).nextInt(NoteDoodle.values.length)];
  _picks[song] = pick;
  while (_picks.length > _rememberedPicks) {
    _picks.remove(_picks.keys.first);
  }
  return pick;
}

/// Forgets every pick (tests).
@visibleForTesting
void resetNoteDoodlePicks() => _picks.clear();

final Map<NoteDoodle, List<DoodleMark>> _built = {};

/// [doodle]'s marks, in the order they draw in (built once).
List<DoodleMark> noteDoodleMarks(NoteDoodle doodle) => _built.putIfAbsent(doodle, () => _marks(doodle));

// All coordinates are in the 260 × 170 box (the approved web prototype's viewBox).
List<DoodleMark> _marks(NoteDoodle doodle) => switch (doodle) {
  NoteDoodle.stroke => [
    DoodleFill('M25 104 a5 5 0 1 0 10 0 a5 5 0 1 0 -10 0 Z', DoodleInk.tertiary, delayMs: 0),
    DoodleLine(
      'M30 104 C44 78 58 128 74 104 S102 78 116 104 S144 128 158 102 S184 80 198 100',
      DoodleInk.primary,
      width: DoodleWeight.ribbon,
      delayMs: 250,
      long: true,
    ),
    DoodleFill(
      'M196 122 a10 7.5 0 1 0 20 0 a10 7.5 0 1 0 -20 0 Z',
      DoodleInk.secondary,
      delayMs: 1300,
      rotationDegrees: -22,
    ),
    DoodleLine('M215 119 L214 76', DoodleInk.secondary, width: DoodleWeight.line, delayMs: 1400),
    DoodleLine('M214 76 C226 80 232 90 226 102', DoodleInk.secondary, width: DoodleWeight.line, delayMs: 1700),
    DoodleLine('M232 66 l8 -8', DoodleInk.tertiary, width: DoodleWeight.outline, delayMs: 2000),
    DoodleLine('M240 80 l10 -2', DoodleInk.tertiary, width: DoodleWeight.outline, delayMs: 2100),
  ],
  NoteDoodle.paper => [
    DoodleFill('M56 26 L200 18 L208 132 L66 142 Z', DoodleInk.paper, delayMs: 0),
    DoodleLine(
      'M56 26 L200 18 L208 132 L184 134',
      DoodleInk.secondary,
      width: DoodleWeight.outline,
      delayMs: 100,
      long: true,
    ),
    DoodleLine('M184 134 L66 142 L56 26', DoodleInk.secondary, width: DoodleWeight.outline, delayMs: 550, long: true),
    DoodleLine('M184 134 C186 124 190 116 207 114', DoodleInk.secondary, width: DoodleWeight.outline, delayMs: 900),
    DoodleLine('M78 58 C108 52 146 56 182 50', DoodleInk.primary, width: DoodleWeight.line, delayMs: 1150),
    DoodleLine('M80 82 C116 78 150 81 186 76', DoodleInk.primary, width: DoodleWeight.line, delayMs: 1500),
    DoodleLine('M82 106 C98 103 112 105 126 102', DoodleInk.primary, width: DoodleWeight.line, delayMs: 1850),
    DoodleCaret('M134 92 L135 114', DoodleInk.tertiary, width: DoodleWeight.line, delayMs: 2150),
  ],
  NoteDoodle.mark => [
    DoodleLine(
      'M66 96 C58 52 120 30 168 44 C210 56 214 116 176 134 C138 150 76 140 66 104',
      DoodleInk.outline,
      width: DoodleWeight.outline,
      delayMs: 0,
      long: true,
    ),
    DoodleLine('M128 88 L88 56', DoodleInk.primary, width: DoodleWeight.bold, delayMs: 600),
    DoodleLine('M88 56 L106 58', DoodleInk.primary, width: DoodleWeight.bold, delayMs: 950),
    DoodleLine('M88 56 L91 74', DoodleInk.primary, width: DoodleWeight.bold, delayMs: 1050),
    DoodleLine('M128 88 L178 80', DoodleInk.secondary, width: DoodleWeight.bold, delayMs: 1200),
    DoodleLine('M178 80 L163 70', DoodleInk.secondary, width: DoodleWeight.bold, delayMs: 1550),
    DoodleLine('M178 80 L165 93', DoodleInk.secondary, width: DoodleWeight.bold, delayMs: 1650),
    DoodleLine('M128 88 L119 136', DoodleInk.tertiary, width: DoodleWeight.bold, delayMs: 1800),
    DoodleLine('M119 136 L108 123', DoodleInk.tertiary, width: DoodleWeight.bold, delayMs: 2150),
    DoodleLine('M119 136 L131 125', DoodleInk.tertiary, width: DoodleWeight.bold, delayMs: 2250),
  ],
};

/// The empty Note page's drawing, [doodle], drawing itself in on first show
/// (again when the song's pick changes). Decorative: it says nothing to a
/// screen reader (the label under it does).
class NoteEmptyDoodle extends StatelessWidget {
  const NoteEmptyDoodle({super.key, required this.doodle});

  final NoteDoodle doodle;

  @override
  Widget build(BuildContext context) => Doodle(marks: noteDoodleMarks(doodle), restartKey: doodle);
}

/// No notes on this song (NoteEmptyState): its doodle over a plain label — no
/// prompt. The doodle drops out when the region is too short for it (keyboard
/// up on a short window); the label alone still fits
/// [NowPlayingNoteTokens.emptyMinHeight].
class NoteEmptyState extends StatelessWidget {
  const NoteEmptyState({super.key, required this.doodle, required this.label});

  final NoteDoodle doodle;
  final String label;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return LayoutBuilder(
      builder: (context, constraints) {
        final width = math.min(constraints.maxWidth, NowPlayingNoteTokens.doodleMaxWidth);
        final height = width * doodleViewBoxHeight / doodleViewBoxWidth;
        final showDoodle = constraints.maxHeight >= height + NowPlayingNoteTokens.emptyMinHeight;
        return Center(
          child: ConstrainedBox(
            constraints: const BoxConstraints(minHeight: NowPlayingNoteTokens.emptyMinHeight),
            child: Column(
              mainAxisSize: MainAxisSize.min,
              mainAxisAlignment: MainAxisAlignment.center,
              children: [
                if (showDoodle) ...[
                  SizedBox(
                    width: width,
                    height: height,
                    child: NoteEmptyDoodle(doodle: doodle),
                  ),
                  const SizedBox(height: NowPlayingNoteTokens.doodleGap),
                ],
                Text(label, style: theme.textTheme.titleSmall!.copyWith(color: theme.colorScheme.onSurfaceVariant)),
              ],
            ),
          ),
        );
      },
    );
  }
}
