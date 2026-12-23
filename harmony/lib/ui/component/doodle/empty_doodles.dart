import 'package:flutter/material.dart';

import '../../../theme/tokens.dart';
import 'doodle.dart';

/// The empty, waiting and error states' doodles (EmptyDoodles.kt; owner
/// 2026-12-02: "find other places it could go; draw separate ones"), in the
/// hand of the Note page's doodles ([Doodle]). Each says what its state is:
/// - [lyricsMissing]: a lyric sheet with its title and nothing under it but
///   blank dashes, a pencil laid down at the end of them (no lyrics);
/// - [noResults]: a magnifier over an empty record sleeve, three dots in the
///   lens (Library search found nothing);
/// - [emptyLibrary]: a record crate holding only its divider card (Library, a
///   view with nothing in it);
/// - [offline]: a plug whose cable is cut on its way to a note, sparks at the
///   cut (a page that could not load);
/// - [memories]: a blank polaroid taped up over an envelope, a caret on its
///   caption (Memories, nothing kept yet);
/// - [emptyPlaylist]: a cassette with a blank label and an empty window (a
///   playlist with no songs);
/// - [elsewhere]: two record sleeves, one passing its record over, three
///   service dots on the other, arrows both ways (links to and from friends'
///   music apps; see [ElsewhereDoodle]).
/// Decorative: the words beside each doodle say the same, so it carries no semantics.
enum EmptyDoodle { lyricsMissing, noResults, emptyLibrary, offline, memories, emptyPlaylist, elsewhere }

final Map<EmptyDoodle, List<DoodleMark>> _marks = {};

/// [doodle]'s marks, in the order they draw in (built once).
List<DoodleMark> emptyDoodleMarks(EmptyDoodle doodle) => _marks.putIfAbsent(doodle, () => _build(doodle));

/// [doodle], drawing itself in (still under reduced motion). Size it at the
/// box's aspect ratio ([doodleSize]).
class EmptyStateDoodle extends StatelessWidget {
  const EmptyStateDoodle({super.key, required this.doodle});

  final EmptyDoodle doodle;

  @override
  Widget build(BuildContext context) => Doodle(marks: emptyDoodleMarks(doodle), restartKey: doodle);
}

/// The doodle for links between Yoin and friends' music apps (ElsewhereDoodle).
class ElsewhereDoodle extends StatelessWidget {
  const ElsewhereDoodle({super.key});

  @override
  Widget build(BuildContext context) => const EmptyStateDoodle(doodle: EmptyDoodle.elsewhere);
}

/// [child] in a column with [doodle] over it, [spacing] apart, placed at
/// [alignment] in the box it is given. The doodle is as wide as [widest]
/// allows and drops out when the box can't hold it over [reserve] (the room
/// [child] needs): a landscape phone, a short window, the keyboard up
/// (EmptyDoodleColumn). In a box that may grow, its least height is the one that counts.
class EmptyDoodleColumn extends StatelessWidget {
  const EmptyDoodleColumn({
    super.key,
    required this.doodle,
    required this.reserve,
    required this.child,
    this.widest = DoodleTokens.maxWidth,
    this.spacing = DoodleTokens.gap,
    this.alignment = Alignment.center,
    this.crossAxisAlignment = CrossAxisAlignment.center,
  });

  final EmptyDoodle doodle;
  final double reserve;
  final Widget child;
  final double widest;
  final double spacing;
  final AlignmentGeometry alignment;
  final CrossAxisAlignment crossAxisAlignment;

  @override
  Widget build(BuildContext context) => LayoutBuilder(
    builder: (context, constraints) {
      final room = constraints.hasBoundedHeight ? constraints.maxHeight : constraints.minHeight;
      final placed = constraints.hasBoundedWidth && (constraints.hasBoundedHeight || room > 0);
      final size = placed
          ? doodleSize(constraints.maxWidth, room, reserve: reserve + spacing, widest: widest)
          : null;
      final column = Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: crossAxisAlignment,
        children: [
          if (size != null) ...[
            SizedBox.fromSize(
              size: size,
              child: EmptyStateDoodle(doodle: doodle),
            ),
            SizedBox(height: spacing),
          ],
          child,
        ],
      );
      if (!placed) return column;
      return Align(alignment: alignment, child: column);
    },
  );
}

/// The empty and error pages' one line under the doodle: bodyLarge,
/// onSurfaceVariant, centred, no panel behind it (owner 2026-12-02).
class EmptyStateLine extends StatelessWidget {
  const EmptyStateLine(this.text, {super.key});

  final String text;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Text(
      text,
      textAlign: TextAlign.center,
      style: theme.textTheme.bodyLarge?.copyWith(color: theme.colorScheme.onSurfaceVariant),
    );
  }
}

// All coordinates are in the 260 × 170 box. Paper fills pop first, outlines
// draw round, writing and details follow, motion ticks and sparkles last — the
// order the Note doodles draw in.
List<DoodleMark> _build(EmptyDoodle doodle) => switch (doodle) {
  EmptyDoodle.lyricsMissing => _lyricsMissing(),
  EmptyDoodle.noResults => _noResults(),
  EmptyDoodle.emptyLibrary => _emptyLibrary(),
  EmptyDoodle.offline => _offline(),
  EmptyDoodle.memories => _memories(),
  EmptyDoodle.emptyPlaylist => _emptyPlaylist(),
  EmptyDoodle.elsewhere => _elsewhere(),
};

const _primary = DoodleInk.primary;
const _secondary = DoodleInk.secondary;
const _tertiary = DoodleInk.tertiary;
const _paper = DoodleInk.paper;
const _outline = DoodleInk.outline;

List<DoodleMark> _lyricsMissing() => [
  // The sheet, tilted the other way from the Note page's sticky note.
  DoodleFill(
    'M50 20 C95 21 141 29 186 30 C184 70 179 109 178 148 C133 144 87 145 42 140 C45 100 46 59 50 20 Z',
    _paper,
    delayMs: 0,
  ),
  DoodleLine(
    'M50 20 C95 21 141 29 186 30 C184 70 179 109 178 148',
    _secondary,
    width: DoodleWeight.outline,
    delayMs: 100,
    long: true,
  ),
  DoodleLine(
    'M178 148 C133 144 87 145 42 140 C45 100 46 59 50 20',
    _secondary,
    width: DoodleWeight.outline,
    delayMs: 550,
    long: true,
  ),
  // The title, written; under it only blanks.
  DoodleLine('M64 48 C88 44 118 50 150 47', _primary, width: DoodleWeight.line, delayMs: 1000),
  DoodleLine('M62 78 C67 77.6 72 78.2 78 77.8', _outline, width: DoodleWeight.line, delayMs: 1300),
  DoodleLine('M90 78.4 C95 78 100 78.6 106 78.2', _outline, width: DoodleWeight.line, delayMs: 1400),
  DoodleLine('M118 78.6 C123 78.2 128 78.8 134 78.4', _outline, width: DoodleWeight.line, delayMs: 1500),
  DoodleLine('M60 104 C65 103.6 70 104.2 76 103.8', _outline, width: DoodleWeight.line, delayMs: 1600),
  DoodleLine('M88 104.4 C93 104 98 104.6 104 104.2', _outline, width: DoodleWeight.line, delayMs: 1700),
  // The pencil, laid down where the next line would start.
  DoodleFill('M120 112 L129.7 97.9 L185.4 58.9 L192.2 68.7 L136.5 107.7 Z', _paper, delayMs: 1850),
  DoodleLine(
    'M120 112 L129.7 97.9 L185.4 58.9 L192.2 68.7 L136.5 107.7 L120 112',
    _secondary,
    width: DoodleWeight.outline,
    delayMs: 1900,
    long: true,
  ),
  DoodleLine('M129.7 97.9 L136.5 107.7', _secondary, width: DoodleWeight.outline, delayMs: 2300),
  DoodleFill('M120 112 L126.2 110.4 L123.7 106.8 Z', _primary, delayMs: 2350),
  DoodleFill('M185.4 58.9 L192.2 68.7 L184 74.4 L177.2 64.6 Z', _tertiary, delayMs: 2400),
  DoodleLine('M200 50 l7 -7', _tertiary, width: DoodleWeight.outline, delayMs: 2600),
  DoodleLine('M206 64 l10 -1', _tertiary, width: DoodleWeight.outline, delayMs: 2700),
];

List<DoodleMark> _noResults() => [
  // The sleeve, with its round die-cut and nothing in it.
  DoodleFill(
    'M40 28 C76 25 112 25 148 22 C150 58 151 96 154 132 C118 133 82 137 46 138 C44 102 42 64 40 28 Z',
    _paper,
    delayMs: 0,
  ),
  DoodleLine(
    'M40 28 C76 25 112 25 148 22 C150 58 151 96 154 132',
    _secondary,
    width: DoodleWeight.outline,
    delayMs: 100,
    long: true,
  ),
  DoodleLine(
    'M154 132 C118 133 82 137 46 138 C44 102 42 64 40 28',
    _secondary,
    width: DoodleWeight.outline,
    delayMs: 550,
    long: true,
  ),
  DoodleLine(doodleCircle(97, 80, 15), _outline, width: DoodleWeight.outline, delayMs: 900),
  // The magnifier over its edge.
  DoodleLine(
    'M160 66 C176.6 65 190 79.4 190 96 C190 112.6 176.6 126 160 126 C143.4 126 130 112.6 130 96 C130 79.4 143.4 66.6 160 66',
    _primary,
    width: DoodleWeight.ribbon,
    delayMs: 1100,
    long: true,
  ),
  DoodleLine('M182 118 C190 126 200 136 208 144', _secondary, width: DoodleWeight.bold, delayMs: 1800),
  DoodleLine('M142 90 C143 82 148 76 155 74', _tertiary, width: DoodleWeight.outline, delayMs: 2050),
  // Three dots in the lens: looked, nothing.
  DoodleFill(doodleDot(149, 101, 2.6), _outline, delayMs: 2250),
  DoodleFill(doodleDot(160, 101, 2.6), _outline, delayMs: 2350),
  DoodleFill(doodleDot(171, 101, 2.6), _outline, delayMs: 2450),
  DoodleLine('M196 62 l8 -8', _tertiary, width: DoodleWeight.outline, delayMs: 2600),
  DoodleLine('M202 78 l10 -2', _tertiary, width: DoodleWeight.outline, delayMs: 2700),
];

List<DoodleMark> _emptyLibrary() => [
  // Back rim and sides of the crate (behind everything).
  DoodleLine(
    'M56 84 L76 62 C122 61 168 60 214 58 L200 80',
    _secondary,
    width: DoodleWeight.outline,
    delayMs: 900,
    long: true,
  ),
  // The divider card, the only thing in it (its foot hidden by the front).
  DoodleFill(
    'M116 92 L119 52 L130 52 C131 44 134 41 140 41 L152 42 C157 42 159 46 159 53 L172 54 L169 94 Z',
    _paper,
    delayMs: 1400,
  ),
  DoodleLine(
    'M116 92 L119 52 L130 52 C131 44 134 41 140 41 L152 42 C157 42 159 46 159 53 L172 54 L169 94',
    _primary,
    width: DoodleWeight.line,
    delayMs: 1500,
    long: true,
  ),
  // The front.
  DoodleFill(
    'M56 84 C104 83 152 81 200 80 C199 102 197 124 196 146 C150 147 106 147 60 148 C59 126 57 106 56 84 Z',
    _paper,
    delayMs: 0,
  ),
  DoodleLine(
    'M56 84 C104 83 152 81 200 80 C199 102 197 124 196 146',
    _secondary,
    width: DoodleWeight.outline,
    delayMs: 100,
    long: true,
  ),
  DoodleLine(
    'M196 146 C150 147 106 147 60 148 C59 126 57 106 56 84',
    _secondary,
    width: DoodleWeight.outline,
    delayMs: 550,
    long: true,
  ),
  DoodleLine('M214 58 C213 80 211 102 210 124 L196 146', _secondary, width: DoodleWeight.outline, delayMs: 1250),
  DoodleLine('M58 120 C104 119 150 118 197 116', _outline, width: DoodleWeight.outline, delayMs: 2000),
  DoodleLine('M112 98 C124 96.6 140 96.6 152 97', _outline, width: DoodleWeight.bold, delayMs: 2150),
  // A sparkle over it, and dust.
  DoodleFill.path(doodleSparkle(const Offset(226, 34), 10), _tertiary, delayMs: 2350, rotationDegrees: 12),
  DoodleLine('M96 40 l-4 -9', _tertiary, width: DoodleWeight.outline, delayMs: 2500),
  DoodleLine('M82 50 l-9 -4', _tertiary, width: DoodleWeight.outline, delayMs: 2600),
];

List<DoodleMark> _offline() => [
  // The plug.
  DoodleFill(
    'M44 88 C53 87 61 87 70 86 C71 95 71 105 72 114 C63 115 55 115 46 116 C45 106 45 97 44 88 Z',
    _paper,
    delayMs: 0,
  ),
  DoodleLine(
    'M44 88 C53 87 61 87 70 86 C71 95 71 105 72 114 C63 115 55 115 46 116 C45 106 45 97 44 88',
    _secondary,
    width: DoodleWeight.outline,
    delayMs: 100,
    long: true,
  ),
  DoodleLine('M44 95 L30 95.5', _secondary, width: DoodleWeight.line, delayMs: 650),
  DoodleLine('M45 108 L31 108.5', _secondary, width: DoodleWeight.line, delayMs: 750),
  // Its cable, cut halfway; the rest of it runs on into the note.
  DoodleLine(
    'M72 100 C86 100 90 82 104 84 C114 86 114 100 120 98',
    _primary,
    width: DoodleWeight.ribbon,
    delayMs: 900,
    long: true,
  ),
  DoodleLine(
    'M142 92 C150 88 152 112 166 114 C176 116 180 120 190 122',
    _primary,
    width: DoodleWeight.ribbon,
    delayMs: 1500,
    long: true,
  ),
  DoodleFill('M190 124 a10 7.5 0 1 0 20 0 a10 7.5 0 1 0 -20 0 Z', _secondary, delayMs: 2000, rotationDegrees: -22),
  DoodleLine('M209 121 L208 76', _secondary, width: DoodleWeight.line, delayMs: 2100),
  DoodleLine('M208 76 C220 80 226 90 220 102', _secondary, width: DoodleWeight.line, delayMs: 2350),
  // Sparks at the cut.
  DoodleLine('M126 86 l-3 -9', _tertiary, width: DoodleWeight.outline, delayMs: 2550),
  DoodleLine('M131 96 l6 -1', _tertiary, width: DoodleWeight.outline, delayMs: 2650),
  DoodleLine('M136 104 l3 9', _tertiary, width: DoodleWeight.outline, delayMs: 2750),
];

List<DoodleMark> _memories() => [
  // An envelope behind (it arrives after the polaroid, so it reads as tucked under it).
  DoodleFill(
    'M150 64 C177 66 203 70 230 72 C229 91 227 109 226 128 C199 126 173 124 146 122 C147 103 149 83 150 64 Z',
    _paper,
    delayMs: 1300,
  ),
  DoodleLine(
    'M150 64 C177 66 203 70 230 72 C229 91 227 109 226 128 C199 126 173 124 146 122 C147 103 149 83 150 64',
    _secondary,
    width: DoodleWeight.outline,
    delayMs: 1400,
    long: true,
  ),
  DoodleLine(
    'M150 66 C163 77 177 88 190 98 C203 90 216 82 229 74',
    _secondary,
    width: DoodleWeight.outline,
    delayMs: 1800,
  ),
  // The polaroid, blank.
  DoodleFill(
    'M48 26 C85 23 121 21 158 18 C161 62 163 106 166 150 C129 153 93 155 56 158 C53 114 51 70 48 26 Z',
    _paper,
    delayMs: 0,
  ),
  DoodleLine(
    'M48 26 C85 23 121 21 158 18 C161 62 163 106 166 150',
    _secondary,
    width: DoodleWeight.outline,
    delayMs: 100,
    long: true,
  ),
  DoodleLine(
    'M166 150 C129 153 93 155 56 158 C53 114 51 70 48 26',
    _secondary,
    width: DoodleWeight.outline,
    delayMs: 550,
    long: true,
  ),
  DoodleLine(
    'M60 36 C89 34 119 32 148 30 C150 59 152 89 154 118 C125 120 95 122 66 124 C64 95 62 65 60 36',
    _outline,
    width: DoodleWeight.outline,
    delayMs: 900,
    long: true,
  ),
  // A bit of tape, a glint in the empty photo, and a caret on the caption, waiting.
  DoodleFill('M88 13 L128 8 L130 24 L90 29 Z', _outline, delayMs: 2000),
  DoodleFill.path(doodleSparkle(const Offset(126, 58), 10), _tertiary, delayMs: 2150, rotationDegrees: 12),
  DoodleLine('M236 58 l8 -8', _tertiary, width: DoodleWeight.outline, delayMs: 2300),
  DoodleLine('M242 74 l10 -2', _tertiary, width: DoodleWeight.outline, delayMs: 2400),
  DoodleCaret('M76 131 L77 147', _primary, width: DoodleWeight.line, delayMs: 2500),
];

List<DoodleMark> _emptyPlaylist() => [
  // The cassette.
  DoodleFill(
    'M40 38 C98 36 156 34 214 32 C216 69 217 105 218 142 C160 144 102 146 44 148 C43 111 41 75 40 38 Z',
    _paper,
    delayMs: 0,
  ),
  DoodleLine(
    'M40 38 C98 36 156 34 214 32 C216 69 217 105 218 142',
    _secondary,
    width: DoodleWeight.outline,
    delayMs: 100,
    long: true,
  ),
  DoodleLine(
    'M218 142 C160 144 102 146 44 148 C43 111 41 75 40 38',
    _secondary,
    width: DoodleWeight.outline,
    delayMs: 550,
    long: true,
  ),
  DoodleFill(doodleDot(52, 48, 2.4), _outline, delayMs: 900),
  DoodleFill(doodleDot(203, 43, 2.4), _outline, delayMs: 950),
  // Its label, blank but for the line a name would go on.
  DoodleLine(
    'M58 52 C104 50 150 48 196 46 C197 63 197 80 198 98 C152 99 106 101 60 102 C59 85 59 69 58 52',
    _secondary,
    width: DoodleWeight.outline,
    delayMs: 1050,
    long: true,
  ),
  DoodleLine('M72 80 C110 79 148 77 184 76', _outline, width: DoodleWeight.line, delayMs: 1550),
  // The window, its reels with no tape wound on them.
  DoodleLine(
    'M90 112 C114 111 140 111 166 110 C167 116 167 122 168 128 C142 129 116 129 92 130 C91 124 91 118 90 112',
    _secondary,
    width: DoodleWeight.outline,
    delayMs: 1750,
  ),
  DoodleLine(doodleCircle(110, 120, 6.5), _primary, width: DoodleWeight.line, delayMs: 2050),
  DoodleLine(doodleCircle(148, 119.5, 6.5), _primary, width: DoodleWeight.line, delayMs: 2150),
  DoodleLine(
    'M80 147 L88 134 C118 133 146 133 174 132 L182 145',
    _secondary,
    width: DoodleWeight.outline,
    delayMs: 2300,
  ),
  DoodleLine('M222 26 l8 -8', _tertiary, width: DoodleWeight.outline, delayMs: 2500),
  DoodleLine('M228 42 l10 -2', _tertiary, width: DoodleWeight.outline, delayMs: 2600),
];

List<DoodleMark> _elsewhere() => [
  // A record half out of the left sleeve (behind it), on its way over.
  DoodleFill(doodleDot(106, 88, 26), _secondary, delayMs: 600),
  DoodleLine(doodleCircle(106, 88, 17), _outline, width: DoodleWeight.outline, delayMs: 700),
  DoodleFill(doodleDot(106, 88, 6), _tertiary, delayMs: 800),
  DoodleFill(
    'M24 52 C52 49 78 47 106 44 C108 71 110 99 112 126 C85 129 57 131 30 134 C28 107 26 79 24 52 Z',
    _paper,
    delayMs: 0,
  ),
  DoodleLine(
    'M24 52 C52 49 78 47 106 44 C108 71 110 99 112 126 C85 129 57 131 30 134 C28 107 26 79 24 52',
    _secondary,
    width: DoodleWeight.outline,
    delayMs: 100,
    long: true,
  ),
  // The friend's sleeve, three service dots on it.
  DoodleFill(
    'M150 40 C177 43 205 45 232 48 C230 75 228 103 226 130 C199 127 171 125 144 122 C146 95 148 67 150 40 Z',
    _paper,
    delayMs: 950,
  ),
  DoodleLine(
    'M150 40 C177 43 205 45 232 48 C230 75 228 103 226 130 C199 127 171 125 144 122 C146 95 148 67 150 40',
    _secondary,
    width: DoodleWeight.outline,
    delayMs: 1050,
    long: true,
  ),
  DoodleFill(doodleDot(171, 86, 4.5), _primary, delayMs: 1550),
  DoodleFill(doodleDot(187, 87, 4.5), _secondary, delayMs: 1650),
  DoodleFill(doodleDot(203, 88, 4.5), _tertiary, delayMs: 1750),
  // Passed over, and passed back.
  DoodleLine('M66 34 C96 12 146 10 186 28', _primary, width: DoodleWeight.ribbon, delayMs: 1900, long: true),
  DoodleLine('M186 28 l-5 -9', _primary, width: DoodleWeight.ribbon, delayMs: 2400),
  DoodleLine('M186 28 l-10 2', _primary, width: DoodleWeight.ribbon, delayMs: 2450),
  DoodleLine('M194 144 C164 164 108 164 74 146', _tertiary, width: DoodleWeight.ribbon, delayMs: 2550, long: true),
  DoodleLine('M74 146 l10 -1', _tertiary, width: DoodleWeight.ribbon, delayMs: 3050),
  DoodleLine('M74 146 l4.5 9', _tertiary, width: DoodleWeight.ribbon, delayMs: 3100),
];
