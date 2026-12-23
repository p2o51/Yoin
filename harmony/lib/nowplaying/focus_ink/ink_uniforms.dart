// One frame of the Focus ink as plain values, and every uniform the four passes read from it (Android
// FocusInkUniforms.kt focusInkUniforms). Lengths are logical pixels ("dp") on the stage unless a comment says
// otherwise; the pool works in its own texture's px, the other passes in the screen's device px.
//
// The value classes are this file's own on purpose: whoever has the palette, the geometry and the lines copies them
// in here, and the renderer knows nothing else.
import 'dart:math' as math;
import 'dart:ui' show Offset, Rect, Size;

import 'package:flutter/foundation.dart';

import 'ink_shaders.dart';

/// An OKLab colour (L, a, b) or an sRGB one (r, g, b; 0..1): three numbers, as the field that holds it says.
typedef InkColour = List<double>;

// ---- what a frame is made of --------------------------------------------------------------------------------------

/// The palette as it shows this frame.
@immutable
class InkInks {
  const InkInks({
    required this.area,
    this.shares = const [.28, .53, .76],
    required this.accent,
    required this.paper,
    required this.current,
    required this.rest,
    required this.inverse,
    required this.dark,
    this.solid = 0,
  });

  /// The four area inks, OKLab, paper first.
  final List<InkColour> area;

  /// Cumulative shares of the first three inks.
  final List<double> shares;

  /// The accent ink, OKLab.
  final InkColour accent;

  /// The paper (Android `water`: the first area ink), sRGB.
  final InkColour paper;

  /// The current line's type and the other lines', sRGB.
  final InkColour current;
  final InkColour rest;

  /// The pigment opposite to the type's, sRGB: the thin rim round the current line on a hostile ground.
  final InkColour inverse;

  /// Light type on a dark paper. It comes from the cover, not from the app's theme.
  final bool dark;

  /// How far the cover's rim is one flat colour, 0..1.
  final double solid;
}

/// The song before's inks while they linger in the pool after a track change.
@immutable
class InkLingering {
  const InkLingering({required this.area, required this.shares, required this.accent, required this.spread, required this.seed});

  /// As [InkInks.area], [InkInks.shares], [InkInks.accent].
  final List<InkColour> area;
  final List<double> shares;
  final InkColour accent;

  /// How far the new inks have spread, -.15..1.15 (Android FocusTrackChange.paletteSpread).
  final double spread;

  /// Where their front starts, any number, one per change.
  final double seed;
}

/// How the cover and the pool meet in one window (Android FocusInkLayout). Edge lists are left, top, right, bottom.
@immutable
class InkStageLayout {
  const InkStageLayout({
    required this.edges,
    required this.far,
    required this.pivot,
    this.direction = 1,
    this.patternScale = 1,
    this.sideFeather = 1,
    this.bottomFeather = 1,
    this.bleedWobble = 1,
    this.bleedReach = 1,
    this.bleedSwirl = 1,
    this.flowTear = 0,
    this.inkEnd = double.infinity,
  });

  /// How far each cover edge dissolves into the pool, 0..1.
  final List<double> edges;

  /// Which sides of the cover's rect the colour spill treats as reaching past the screen, 0..1.
  final List<double> far;

  /// The point the pool turns about.
  final Offset pivot;

  /// 1: clockwise (one column), -1: the other way (two columns).
  final double direction;

  /// The ink pattern's size; 1 is a phone's.
  final double patternScale;

  /// The side edges' dissolve depth x the bottom's, and the bottom's x the edge shape's.
  final double sideFeather;
  final double bottomFeather;

  /// The cover's colours spilling into the pool: the front's wobble, its reach, how far the flow swirls it, all x.
  final double bleedWobble;
  final double bleedReach;
  final double bleedSwirl;

  /// How much the pool's ink tears the cover's dissolving edge, 0..1.
  final double flowTear;

  /// The x where the cover's running ink ends at the latest (two columns: a little into the lyrics).
  final double inkEnd;
}

/// The cover edge's own shape for one cover (Android FocusEdgeShape).
@immutable
class InkEdgeShape {
  const InkEdgeShape({this.seedX = 0, this.seedY = 0, this.undulation = 1, this.tendrils = .6, this.depth = 1});
  final double seedX;
  final double seedY;
  final double undulation;
  final double tendrils;

  /// The bottom dissolve's depth x [InkParams.coverFadeBottom].
  final double depth;
}

/// Where the cover's dissolving right edge stands (Android FocusCoverCut).
@immutable
class InkCoverCut {
  const InkCoverCut({this.right = 1, this.band = 1, this.bottom});

  /// The edge's place as a share of the cover's width, and its band's width x the layout's.
  final double right;
  final double band;

  /// The bottom dissolve's depth as a share of the cover's height, in place of the edge shape's; null: the shape's.
  final double? bottom;
}

/// Where the cover pass samples a cover, inside its white or black bars (Android focusMatteSampling).
@immutable
class InkCoverSampling {
  const InkCoverSampling({this.map = const Rect.fromLTWH(0, 0, 1, 1), this.clip = const Rect.fromLTRB(0, 0, 1, 1)});

  /// The picture's part that fills the cover's rect (uv 0..1), and the part no sample may leave.
  final Rect map;
  final Rect clip;
}

/// A change of cover in flight: the old one sinks while the new one rises (Android FocusTrackChange). The renderer
/// takes the old cover's textures as A and the new one's as B.
@immutable
class InkTrackChange {
  const InkTrackChange({required this.m, required this.swapped, required this.seed, required this.wave});

  /// The change's progress, 0..1.
  final double m;

  /// Whether the lines already belong to the new song (m past .45).
  final bool swapped;

  /// Any number, one per change.
  final double seed;

  /// The swell the sinking cover makes in the pool (1.2 sin(pi m)).
  final double wave;
}

/// One lyric line's state this frame (Android FocusLineState with its metric).
@immutable
class InkLine {
  const InkLine({
    required this.index,
    required this.y,
    required this.height,
    required this.width,
    this.leaving = false,
    this.current = 0,
    this.scale = .875,
    this.tone = 0,
    this.shown = 1,
    this.shownButIn,
    this.entry = 0,
    this.exit = false,
    this.start = 0,
    this.soak = 0,
    this.drift = Offset.zero,
    this.moving = false,
  });

  /// The line's place in its song: its glyphs in the atlas, and its noise.
  final int index;

  /// It belongs to the song before: its glyphs come from the old atlas.
  final bool leaving;

  /// The block's top on the stage, at [scale].
  final double y;

  /// The block's height and its widest row's width at the CURRENT line's type size (unscaled).
  final double height;
  final double width;

  /// 0 at rest .. 1 the line being sung: weight, size and colour.
  final double current;

  /// Drawn size against the current line's: .875 at rest .. 1.
  final double scale;

  /// How far its ink takes the pool's colour, 0..1 (lines further away are fainter).
  final double tone;

  /// How much of it shows, but for its drying ([soak]): its fade-in, its surfacing on entry, its fade at an edge.
  final double shown;

  /// [shown] without the fade-in, where they differ: the bed under the lines lets go of a leaving line by it.
  final double? shownButIn;

  /// Still gathering out of the ink: 1 loose .. 0 a finished line.
  final double entry;

  /// It is on its way out: [start] how far it has begun to loosen while it still rests, [soak] how far it has dried.
  final bool exit;
  final double start;
  final double soak;

  /// Where its loose ink drifts to.
  final Offset drift;

  /// Between two places: not snapped to device pixels, so it glides without steps.
  final bool moving;

  double get centre => y + height * scale / 2;
}

/// The lyric window (Android FocusLyricFrame, what the drawing needs of it).
@immutable
class InkLyricWindow {
  const InkLyricWindow({
    required this.left,
    required this.width,
    required this.top,
    required this.bottom,
    required this.controlsTop,
    this.edgeFade = 0,
    this.wholePhrases = false,
    this.topGone,
  });

  /// The lines' left edge and the column's width.
  final double left;
  final double width;

  /// The window: the line just sung rests at [top]; [bottom] is just above the title.
  final double top;
  final double bottom;

  /// The transport's first row.
  final double controlsTop;

  /// 0..1: two columns, whose lines fade each as a whole.
  final double edgeFade;

  /// Lines come and go whole: no fade along the column's foot.
  final bool wholePhrases;

  /// The cover's foot where the lines run under it; null: no edge.
  final double? topGone;

  static const none = InkLyricWindow(left: 0, width: 0, top: 0, bottom: 0, controlsTop: 0, wholePhrases: true);
}

/// A leaving line's swell in the pool (Android FocusStir).
@immutable
class InkStir {
  const InkStir({required this.centre, required this.radii, required this.amount, this.soak = 0, this.seed = 0});
  final Offset centre;
  final Size radii;
  final double amount;
  final double soak;
  final double seed;
}

/// Up to six interactions alive in the pool (Android FocusInkInteractions.fill): four numbers each.
@immutable
class InkImpulses {
  const InkImpulses({required this.places, required this.speeds, required this.carry});

  /// Origin x, y, size a, size b.
  final Float32List places;

  /// Type (1 seek, 2 ripple, 3 push; 0 none), then this instant's speeds (dp/s or rad/s).
  final Float32List speeds;

  /// Carry x, y (dp/s), relax rate (1/s), seed.
  final Float32List carry;
}

/// Entering or leaving Focus (Android FocusEntry and focusEntryFronts); null once settled.
@immutable
class InkEntry {
  const InkEntry({
    required this.e,
    required this.placed,
    this.fray = 0,
    this.soak = 0,
    this.dampFront = 0,
    this.inkFront = 0,
    this.outward = false,
    this.reduced = false,
    this.focusCover,
  });

  /// The one progress, 0..1.
  final double e;

  /// How far the cover has gone to its Focus rect, 0..1 (Android geo).
  final double placed;

  /// The card's fray and the soak wave through it, 0..1.
  final double fray;
  final double soak;

  /// The damp front and the colour ink's behind it: how far from the cover they are.
  final double dampFront;
  final double inkFront;

  /// Leaving: the pool stays under the cover until it drains.
  final bool outward;

  /// Reduced motion: a plain fade by [e], no fronts.
  final bool reduced;

  /// Focus's own cover rect; null: where the cover is now.
  final Rect? focusCover;
}

/// The type the app sets over the ink (Android FocusTextGround): the shaders bring the paper's ink up under it where
/// the ground would not carry it.
@immutable
class InkTextGround {
  const InkTextGround({
    required this.block,
    required this.ink,
    this.shown = 1,
    this.thinning = .34,
    this.aside,
    this.asideShown = 0,
  });

  /// The title's block with what stands with it.
  final Rect block;

  /// Its faintest type's colour, sRGB.
  final InkColour ink;
  final double shown;

  /// How fast the ground thins sideways: .34 under a cover, 1.5 beside one.
  final double thinning;

  /// A fact set up the side of a cover.
  final Rect? aside;
  final double asideShown;
}

/// The heart where the cover was double-tapped.
@immutable
class InkLike {
  const InkLike({required this.at, required this.seconds, this.still = false});
  final Offset at;

  /// Since the tap.
  final double seconds;

  /// Reduced motion: it fades in and out in place.
  final bool still;
}

/// Everything the four passes read for one frame, but the textures.
@immutable
class InkFrame {
  const InkFrame({
    required this.size,
    required this.devicePixelRatio,
    required this.poolPx,
    required this.inks,
    required this.fieldTime,
    required this.poolSeed,
    required this.cover,
    required this.layout,
    this.spin = 0,
    this.flow = 1,
    this.quality = 1,
    this.lingering,
    this.coverOn = true,
    this.coverShown = 1,
    this.edge = const InkEdgeShape(),
    this.cut = const InkCoverCut(),
    this.samplingA = const InkCoverSampling(),
    this.samplingB,
    this.track,
    this.coverCorner = 0,
    this.melt = 1,
    this.lines = const [],
    this.window = InkLyricWindow.none,
    this.lyricsAlpha = 1,
    this.stirs = const [],
    this.impulses,
    this.entry,
    this.text,
    this.like,
    this.statusBar = false,
    this.coverTopLuminance = 0,
  });

  /// The stage, and the screen's px per dp.
  final Size size;
  final double devicePixelRatio;

  /// The pool texture's px per dp ([inkPoolPx]).
  final double poolPx;

  final InkInks inks;

  /// The pool's clock (s; it starts at 14 and stands still under reduced motion), and what a track change or an entry
  /// adds to every layer's angle (rad).
  final double fieldTime;
  final double spin;

  /// The pool's pace: 1 playing, down to .25 paused. The history turns with it.
  final double flow;

  /// Two numbers per cover (Android focusPoolSeed).
  final Offset poolSeed;

  /// 1, or 0 on the low tiers: no granulation, one blur for the blots.
  final double quality;

  final InkLingering? lingering;

  /// The cover's rect now.
  final Rect cover;

  /// There is a picture to draw.
  final bool coverOn;

  /// How much of it shows: under 1 only as it moves, when a song without a picture follows it or comes before it.
  final double coverShown;
  final InkStageLayout layout;
  final InkEdgeShape edge;
  final InkCoverCut cut;

  /// Where cover A, and through a change cover B (null: as A), are sampled.
  final InkCoverSampling samplingA;
  final InkCoverSampling? samplingB;
  final InkTrackChange? track;

  /// The cover's corner radius (dp), and how far it has melted into the pool: one progress drives both.
  final double coverCorner;
  final double melt;

  final List<InkLine> lines;
  final InkLyricWindow window;

  /// The ink lyrics' share of the hand-over from the app's own list, 0..1.
  final double lyricsAlpha;

  /// Up to three swells (two while a cover sinks).
  final List<InkStir> stirs;
  final InkImpulses? impulses;
  final InkEntry? entry;
  final InkTextGround? text;
  final InkLike? like;

  /// The system's status bar is drawn over the stage: the ink under it is shaded across the whole width for its
  /// icons. False on a desktop and wherever it is hidden.
  final bool statusBar;

  /// The mean luminance of the cover's top (0..1): under .42 the shade darkens, else it lightens.
  final double coverTopLuminance;
}

// ---- the numbers of Android's FocusInkParams the uniforms need ----------------------------------------------------

abstract final class InkParams {
  static const trRaw = .6;
  static const natRev = 34.0;
  static const natDiff = .6;
  static const natIrr = .6;
  static const rough = .5;
  static const gran = .4;
  static const flow = 1.7;
  static const coverStill = .9;
  static const calm = .45;
  static const stirCover = .55;
  static const bleedSoft = 1.2;
  static const accent = .85;
  static const accentArea = .66;
  static const accentEdge = .14;
  static const edgeFlow = .7;
  static const scrim = .55;

  /// The status bar's shade ends this far (dp) below the window's top.
  static const scrimHeight = 72.0;
  static const coverFadeBottom = .30;
  static const grainLight = .042;
  static const grainDark = .055;
  static const paperGrain = .87;
  static const rippleInk = .55;

  /// Room round a line's glyphs in the atlas and on the stage (dp, at the current line's size).
  static const pad = 30.0;

  /// The rest lines' type against the current one's: 22.4 / 25.6.
  static const restScale = .875;

  /// Rows are this much of the type's size high.
  static const lineHeight = 1.5;

  /// How damp the room goes before the ink comes.
  static const damp = .14;
  static const zone = 110.0;

  /// The pool's far sides stand this far out (dp).
  static const far = 4000.0;

  /// Most lines drawn in one frame.
  static const maxLines = 16;
}

/// The pool texture's px per dp for a stage: [tierPx] (.35 on the usual tier), less on a very large window, so the
/// texture stays near 420 000 dp x that.
double inkPoolPx(Size stage, [double tierPx = .35]) =>
    math.min(tierPx, math.sqrt(420000 / math.max(1, stage.width * stage.height)) * tierPx);

// ---- the packs ----------------------------------------------------------------------------------------------------

/// One pass's floats in its shader's own order. The slots are the tables generated from the shaders, so a name that
/// isn't there doesn't compile and a value of the wrong size asserts.
class InkPack {
  InkPack(int floats) : values = Float32List(floats);
  final Float32List values;

  void f1(InkSlot s, double a) {
    assert(s.length == 1);
    values[s.at] = a;
  }

  void f2(InkSlot s, double a, double b) {
    assert(s.length == 2);
    values[s.at] = a;
    values[s.at + 1] = b;
  }

  void f3(InkSlot s, double a, double b, double c) {
    assert(s.length == 3);
    values[s.at] = a;
    values[s.at + 1] = b;
    values[s.at + 2] = c;
  }

  void f4(InkSlot s, double a, double b, double c, double d) {
    assert(s.length == 4);
    values[s.at] = a;
    values[s.at + 1] = b;
    values[s.at + 2] = c;
    values[s.at + 3] = d;
  }

  void colour(InkSlot s, InkColour c) => f3(s, c[0], c[1], c[2]);

  /// [r]'s left, top, width and height, x [k].
  void rect(InkSlot s, Rect r, double k) => f4(s, r.left * k, r.top * k, r.width * k, r.height * k);

  /// [r]'s left, top, right and bottom, x [k].
  void box(InkSlot s, Rect r, double k) => f4(s, r.left * k, r.top * k, r.right * k, r.bottom * k);

  void list(InkSlot s, List<double>? v) {
    if (v == null) {
      values.fillRange(s.at, s.at + s.length, 0);
    } else {
      assert(v.length == s.length);
      values.setRange(s.at, s.at + s.length, v);
    }
  }

  double at(InkSlot s, [int i = 0]) => values[s.at + i];
}

class PoolPack extends InkPack {
  PoolPack() : super(PoolSlots.floats);
}

class BasePack extends InkPack {
  BasePack() : super(BaseSlots.floats);
}

class CoverPack extends InkPack {
  CoverPack() : super(CoverSlots.floats);
}

/// What every line shares. [InkLineDraw] holds the rest.
class LinePack extends InkPack {
  LinePack() : super(LineSlots.floats);
}

/// One line's quad and its own uniforms, ready to draw.
class InkLineDraw {
  const InkLineDraw({required this.line, required this.box, required this.quad});
  final InkLine line;

  /// The padded glyph block, and the rect that is drawn (it may run past the block where loose ink drifts), dp.
  final Rect box;
  final Rect quad;

  /// Writes this line's slots. [regular] and [bold] are its places in the two atlases (px).
  void fill(LinePack p, double dn, Rect regular, Rect? bold) {
    p.rect(LineSlots.uBox, box, dn);
    p.rect(LineSlots.uQuad, quad, dn);
    p.rect(LineSlots.uUvR, regular, 1);
    p.rect(LineSlots.uUvB, bold ?? Rect.zero, 1);
    p.f4(LineSlots.uLA4, line.current, line.tone, line.entry, line.soak);
    p.f4(LineSlots.uLB4, line.start, line.exit ? 1 : 0, line.shown, (line.index % 97) * 7.31);
    p.f4(LineSlots.uLC4, line.drift.dx, line.drift.dy, line.scale, line.height);
  }
}

/// The lines [f] draws: those that show, at most [InkParams.maxLines]. (A line that can't show takes no place.)
List<InkLineDraw> inkLineDraws(InkFrame f) {
  final out = <InkLineDraw>[];
  if (f.lyricsAlpha <= .002) return out;
  for (final l in f.lines) {
    if (out.length == InkParams.maxLines) break;
    if (l.shown <= 1e-4) continue;
    final box = inkLineBox(l, f.window, f.devicePixelRatio);
    out.add(InkLineDraw(line: l, box: box, quad: inkLineQuad(box, l, f.window)));
  }
  return out;
}

/// The pool's uniforms. [sinceLast] is the time (s) since the pool's last texture; [history]: that texture is there
/// and the same size, so the interactions may carry it.
void fillPool(PoolPack p, InkFrame f, {double sinceLast = .05, bool history = false}) {
  final px = f.poolPx;
  final c = f.cover;
  final inks = f.inks;
  final lay = f.layout;
  final track = f.track;
  p.f3(PoolSlots.uCoordK, 0, 0, 1);
  final size = inkPoolSize(f);
  p.f2(PoolSlots.uRes, size.width, size.height);
  p.f1(PoolSlots.uPx, px);
  p.f1(PoolSlots.uTime, f.fieldTime);
  p.f1(PoolSlots.uSolid, inks.solid);
  p.rect(PoolSlots.uCover, c, px);
  const area = [PoolSlots.uA0, PoolSlots.uA1, PoolSlots.uA2, PoolSlots.uA3];
  const oldArea = [PoolSlots.uB0, PoolSlots.uB1, PoolSlots.uB2, PoolSlots.uB3];
  final old = f.lingering;
  for (var i = 0; i < 4; i++) {
    p.colour(area[i], inks.area[i]);
    p.colour(oldArea[i], (old?.area ?? inks.area)[i]);
  }
  p.colour(PoolSlots.uCum, inks.shares);
  p.colour(PoolSlots.uCumB, old?.shares ?? inks.shares);
  p.colour(PoolSlots.uAccL, inks.accent);
  p.colour(PoolSlots.uAccLB, old?.accent ?? inks.accent);
  p.f3(PoolSlots.uPalMix, old?.spread ?? 2, InkParams.trRaw, old?.seed ?? 0);
  p.f2(PoolSlots.uSeed, f.poolSeed.dx, f.poolSeed.dy);
  // three swells: the leaving lines, and the cover sinking on a track change (the last)
  const stir = [PoolSlots.uStir0, PoolSlots.uStir1, PoolSlots.uStir2];
  const stirK = [PoolSlots.uStirK0, PoolSlots.uStirK1, PoolSlots.uStirK2];
  final stirs = track == null ? 3 : 2;
  for (var i = 0; i < 3; i++) {
    if (i < stirs && i < f.stirs.length) {
      final s = f.stirs[i];
      p.f4(stir[i], s.centre.dx * px, s.centre.dy * px, s.radii.width * px, s.radii.height * px);
      p.f4(stirK[i], s.amount, s.soak, s.seed, 0);
    } else if (i == 2 && track != null) {
      p.f4(stir[i], c.center.dx * px, (c.top + c.height * .62) * px, c.width * .5 * px, c.height * .5 * px);
      p.f4(stirK[i], track.wave, track.m, track.seed, 0);
    } else {
      p.f4(stir[i], 1, 1, 1, 1);
      p.f4(stirK[i], 0, 0, 0, 0);
    }
  }
  p.f4(PoolSlots.uPoolK, InkParams.coverStill, c.bottom * px, InkParams.calm, InkParams.stirCover);
  p.f1(PoolSlots.uBleedSoft, InkParams.bleedSoft);
  final imp = f.impulses;
  p.list(PoolSlots.uImpA, imp?.places);
  p.list(PoolSlots.uImpB, imp?.speeds);
  p.list(PoolSlots.uImpC, imp?.carry);
  final carried = history && inkImpulsesAlive(imp);
  p.f4(
    PoolSlots.uAdv,
    carried ? 1 : 0,
    // (0 while nothing is carried: it would be the only number that changes under reduced motion)
    carried ? sinceLast.clamp(.016, .12) : 0,
    2 * math.pi / InkParams.natRev * f.flow * lay.direction,
    carried ? (f.fieldTime * 7.31) % 1 : 0,
  );
  p.f1(PoolSlots.uSpill, 1 - inkStep(0, .8, track?.m ?? 0));
  p.f4(PoolSlots.uNat, 1, lay.pivot.dx * px, lay.pivot.dy * px, .5 * InkParams.natIrr);
  final a = inkNaturalAngles(f.fieldTime, f.spin, lay.direction);
  p.f4(PoolSlots.uNatA, a[0], a[1], a[2], a[3]);
  p.f1(PoolSlots.uRough, InkParams.rough * inkPaperTexture(inks.solid, inks.paper));
  p.f1(PoolSlots.uStillK, 1);
  p.f1(PoolSlots.uPatS, lay.patternScale);
  p.f3(PoolSlots.uAcc, InkParams.accent, InkParams.accentArea, InkParams.accentEdge);
  // the spill's front starts where the cover's right edge now stands
  final cut = c.width * (1 - f.cut.right) * lay.edges[2].clamp(0, 1);
  const far = InkParams.far;
  p.f4(
    PoolSlots.uBleed,
    (c.left - far * lay.far[0]) * px,
    (c.top - far * lay.far[1]) * px,
    (c.width - cut + far * (lay.far[0] + lay.far[2])) * px,
    (c.height + far * (lay.far[1] + lay.far[3])) * px,
  );
  p.f1(PoolSlots.uBleedEnd, math.min(lay.inkEnd, far) * px);
  p.f3(PoolSlots.uBleedK, lay.bleedWobble, lay.bleedReach, lay.bleedSwirl);
}

/// How the two pool textures lie under a pass: A the earlier, B the later (px), and B's share.
@immutable
class InkPoolView {
  const InkPoolView({required this.a, required this.b, required this.mix});
  final Size a;
  final Size b;
  final double mix;
}

void _pool(InkPack p, InkFrame f, InkPoolView v, InkSlot mix, InkSlot scale, InkSlot size) {
  final w = f.size.width * f.devicePixelRatio;
  final h = f.size.height * f.devicePixelRatio;
  p.f1(mix, v.mix);
  p.f4(scale, v.a.width / w, v.a.height / h, v.b.width / w, v.b.height / h);
  p.f4(size, v.a.width, v.a.height, v.b.width, v.b.height);
}

double _grain(InkFrame f) =>
    (f.inks.dark ? InkParams.grainDark : InkParams.grainLight) * InkParams.paperGrain * inkPaperTexture(f.inks.solid, f.inks.paper);

/// The slots of the grounds behind type, in the base's shader and in the cover's.
typedef _Grounds = ({
  InkSlot bed,
  InkSlot sung,
  InkSlot sungK,
  InkSlot ground,
  InkSlot text,
  InkSlot textK,
  InkSlot textW,
  InkSlot textG,
  InkSlot textB,
  InkSlot textBK,
});
const _Grounds _baseGrounds = (
  bed: BaseSlots.uBed,
  sung: BaseSlots.uSung,
  sungK: BaseSlots.uSungK,
  ground: BaseSlots.uGround,
  text: BaseSlots.uText,
  textK: BaseSlots.uTextK,
  textW: BaseSlots.uTextW,
  textG: BaseSlots.uTextG,
  textB: BaseSlots.uTextB,
  textBK: BaseSlots.uTextBK,
);
const _Grounds _coverGrounds = (
  bed: CoverSlots.uBed,
  sung: CoverSlots.uSung,
  sungK: CoverSlots.uSungK,
  ground: CoverSlots.uGround,
  text: CoverSlots.uText,
  textK: CoverSlots.uTextK,
  textW: CoverSlots.uTextW,
  textG: CoverSlots.uTextG,
  textB: CoverSlots.uTextB,
  textBK: CoverSlots.uTextBK,
);

void _grounds(InkPack p, InkFrame f, _Grounds s) {
  final dn = f.devicePixelRatio;
  final share = f.lyricsAlpha * f.melt;
  final bed = f.layout.edges[3] > 0 && f.window.edgeFade <= 0 ? inkBed(f.lines, f.window) : null;
  if (bed == null) {
    p.f4(s.bed, 0, 1, 0, 0);
  } else {
    p.f4(s.bed, bed.starts * dn, bed.whole * dn, bed.amount * share, _bedWander * dn);
  }
  final sung = inkSungBox(f.lines, f.window);
  p.box(s.sung, sung?.box ?? Rect.zero, dn);
  p.f1(s.sungK, (sung?.share ?? 0) * share);
  p.colour(s.ground, inkPaperAt(f.inks.paper, f.inks.dark ? .095 : .33, dark: f.inks.dark));
  final text = f.text;
  if (text == null) {
    p.f4(s.text, 0, 0, 0, 0);
    p.f4(s.textG, 1, 1, 1, 0);
    p.f1(s.textK, 0);
    p.f1(s.textW, 1);
    p.f4(s.textB, 0, 0, 0, 0);
    p.f1(s.textBK, 0);
    return;
  }
  final need = inkTextNeed(text.ink, dark: f.inks.dark);
  final ground = inkTextPaper(f.inks.paper, need, dark: f.inks.dark);
  p.box(s.text, text.block, dn);
  p.f4(s.textG, ground[0], ground[1], ground[2], _groundLum(need));
  p.f1(s.textK, text.shown * f.melt);
  p.f1(s.textW, text.thinning);
  p.box(s.textB, text.aside ?? Rect.zero, dn);
  p.f1(s.textBK, text.aside == null ? 0 : text.asideShown * f.melt);
}

/// The scrim's strength, direction (darker / lighter) and height. A cover whose top dissolves (it floats) has none.
void _scrim(InkPack p, InkFrame f, InkSlot s, double by) => p.f3(
      s,
      f.statusBar ? InkParams.scrim * (1 - f.layout.edges[1]).clamp(0, 1) * by : 0,
      f.coverTopLuminance < .42 ? 1 : -1,
      InkParams.scrimHeight,
    );

void _like(InkPack p, InkFrame f, InkSlot at, InkSlot accent) {
  final like = f.like;
  final dn = f.devicePixelRatio;
  if (like == null) {
    p.f4(at, 0, 0, -1, 0);
  } else {
    p.f4(at, like.at.dx * dn, like.at.dy * dn, like.seconds, like.still ? 1 : 0);
  }
  // the accent, deep enough to read as ink on the paper (light enough on the dark one)
  final acc = f.inks.accent;
  p.colour(accent, inkLabToRgb([f.inks.dark ? math.max(acc[0], .66) : math.min(acc[0], .56), acc[1], acc[2]]));
}

typedef _EntrySlots = ({InkSlot a, InkSlot r, InkSlot r2, InkSlot f});

/// The entry's mask: on, 2 for the plain fade, the two fronts; the cover's rect now; its corner, direction, clock and
/// place; Focus's cover rect with every side on the screen's edge pushed far out.
void _entry(InkPack p, InkFrame f, _EntrySlots s) {
  final en = f.entry;
  final c = f.cover;
  if (en == null) {
    p.f4(s.a, 0, 0, 0, 0);
    p.rect(s.r, c, 1);
    p.f4(s.r2, 0, 0, 0, 1);
    p.rect(s.f, c, 1);
    return;
  }
  p.f4(s.a, 1, en.reduced ? 2 : 0, en.dampFront, en.reduced ? en.e : en.inkFront);
  p.rect(s.r, c, 1);
  p.f4(s.r2, 16 * (1 - en.placed), en.outward ? 1 : 0, f.fieldTime, en.placed);
  // A landscape print travels across the screen: held back under its last rect, the ink would leave a patch of the
  // old player ahead of it.
  final full = f.layout.direction < 0 ? c : en.focusCover ?? c;
  const far = InkParams.far;
  p.rect(
    s.f,
    Rect.fromLTRB(
      full.left <= .5 ? full.left - far : full.left,
      full.top <= .5 ? full.top - far : full.top,
      full.right >= f.size.width - .5 ? full.right + far : full.right,
      full.bottom >= f.size.height - .5 ? full.bottom + far : full.bottom,
    ),
    1,
  );
}

/// The base's uniforms, for a canvas whose unit is 1 / [coordScale] device px.
void fillBase(BasePack p, InkFrame f, InkPoolView pool, {double coordScale = 1}) {
  final dn = f.devicePixelRatio;
  final inks = f.inks;
  final texture = inkPaperTexture(inks.solid, inks.paper);
  p.f3(BaseSlots.uCoordK, 0, 0, coordScale);
  _pool(p, f, pool, BaseSlots.uPoolMix, BaseSlots.uPoolScale, BaseSlots.uPoolSize);
  p.f1(BaseSlots.uPx, dn);
  p.f1(BaseSlots.uGrain, _grain(f));
  p.f1(BaseSlots.uGran, f.quality > .5 ? InkParams.gran * .24 * texture * texture : 0);
  p.f1(BaseSlots.uT, f.fieldTime);
  p.rect(BaseSlots.uCovR, f.cover, dn);
  p.f1(BaseSlots.uDark, inks.dark ? 1 : 0);
  _entry(p, f, (a: BaseSlots.uEntA, r: BaseSlots.uEntR, r2: BaseSlots.uEntR2, f: BaseSlots.uEntF));
  // the damp front: light paper loses 14 %, dark loses 28 %, and takes a little of the pool's first ink
  if (f.entry == null) {
    p.f4(BaseSlots.uDampC, 0, 0, 0, 0);
  } else {
    const k = InkParams.damp * .7;
    p.f4(BaseSlots.uDampC, inks.paper[0] * k, inks.paper[1] * k, inks.paper[2] * k, inks.dark ? 2 * InkParams.damp : InkParams.damp);
  }
  p.list(BaseSlots.uImpA, f.impulses?.places);
  p.list(BaseSlots.uImpB, f.impulses?.speeds);
  p.f4(BaseSlots.uDens, inks.paper[0], inks.paper[1], inks.paper[2], InkParams.rippleInk);
  _grounds(p, f, _baseGrounds);
  _scrim(p, f, BaseSlots.uScrim, f.melt);
  _like(p, f, BaseSlots.uLike, BaseSlots.uLikeAcc);
}

/// The bottom dissolve's depth as a share of the cover's height.
double inkCoverFade(InkFrame f) => f.cut.bottom ?? InkParams.coverFadeBottom * f.edge.depth * f.layout.bottomFeather;

typedef _CoverSlots = ({InkSlot sizeA, InkSlot sizeB, InkSlot mapA, InkSlot clipA, InkSlot mapB, InkSlot clipB});

void _covers(InkPack p, InkFrame f, Size a, Size b, _CoverSlots s) {
  p.f2(s.sizeA, a.width, a.height);
  p.f2(s.sizeB, b.width, b.height);
  final sb = f.samplingB ?? f.samplingA;
  p.rect(s.mapA, f.samplingA.map, 1);
  p.box(s.clipA, f.samplingA.clip, 1);
  p.rect(s.mapB, sb.map, 1);
  p.box(s.clipB, sb.clip, 1);
}

/// The cover's uniforms. [a], [b]: the two covers' textures (px); the same one twice outside a change.
void fillCover(CoverPack p, InkFrame f, InkPoolView pool, Size a, Size b, {double coordScale = 1}) {
  final dn = f.devicePixelRatio;
  final en = f.entry;
  p.f3(CoverSlots.uCoordK, 0, 0, coordScale);
  _pool(p, f, pool, CoverSlots.uPoolMix, CoverSlots.uPoolScale, CoverSlots.uPoolSize);
  p.f1(CoverSlots.uPx, dn);
  p.f1(CoverSlots.uGrain, _grain(f));
  p.f1(CoverSlots.uT, f.fieldTime);
  p.f1(CoverSlots.uDark, f.inks.dark ? 1 : 0);
  p.rect(CoverSlots.uCovR, f.cover, dn);
  _covers(p, f, a, b, (
    sizeA: CoverSlots.uCovSizeA,
    sizeB: CoverSlots.uCovSizeB,
    mapA: CoverSlots.uCovMapA,
    clipA: CoverSlots.uCovClipA,
    mapB: CoverSlots.uCovMapB,
    clipB: CoverSlots.uCovClipB,
  ));
  p.f1(CoverSlots.uFB, inkCoverFade(f));
  p.f4(CoverSlots.uEdgeV, f.edge.seedX, f.edge.seedY, f.edge.undulation, f.edge.tendrils * f.melt);
  p.f2(CoverSlots.uEdgeT, f.fieldTime * InkParams.flow, InkParams.edgeFlow);
  p.f4(CoverSlots.uTr, f.track == null ? 0 : f.track!.m.clamp(.0001, .9999), 0, f.fieldTime, f.track?.seed ?? 0);
  p.colour(CoverSlots.uWater, f.inks.paper);
  p.f1(CoverSlots.uSolid, f.inks.solid);
  _scrim(p, f, CoverSlots.uScrim, 1);
  p.f1(CoverSlots.uBleedSoft, InkParams.bleedSoft);
  p.list(CoverSlots.uEdgeM, f.layout.edges);
  p.f1(CoverSlots.uSideK, f.layout.sideFeather);
  p.f1(CoverSlots.uFlowK, f.layout.flowTear);
  p.f2(CoverSlots.uSubj, f.cut.right, f.cut.band);
  p.rect(CoverSlots.uCovX, inkCoverReach(f), dn);
  p.f2(CoverSlots.uCovShape, f.coverCorner * dn, f.melt);
  if (en == null || en.reduced) {
    p.f3(CoverSlots.uEntC, 0, 0, en == null ? 0 : 1);
  } else {
    p.f3(CoverSlots.uEntC, en.fray * (1 - inkStep(.85, 1, en.placed)), en.soak, 1);
  }
  _grounds(p, f, _coverGrounds);
  _like(p, f, CoverSlots.uLike, CoverSlots.uLikeAcc);
}

/// What the lines share. [regular], [bold]: the glyph atlases (px).
void fillLines(LinePack p, InkFrame f, InkPoolView pool, Size a, Size b, {required Size regular, required Size bold, double coordScale = 1}) {
  final dn = f.devicePixelRatio;
  final en = f.entry;
  p.f3(LineSlots.uCoordK, 0, 0, coordScale);
  _pool(p, f, pool, LineSlots.uPoolMix, LineSlots.uPoolScale, LineSlots.uPoolSize);
  p.f4(LineSlots.uAtlasSize, regular.width, regular.height, bold.width, bold.height);
  p.f1(LineSlots.uPx, dn);
  p.f1(LineSlots.uGrain, _grain(f));
  p.f1(LineSlots.uDark, f.inks.dark ? 1 : 0);
  p.f1(LineSlots.uT, f.fieldTime);
  p.f1(LineSlots.uCovOn, f.coverOn ? 1 : 0);
  p.rect(LineSlots.uCovR, f.cover, dn);
  _covers(p, f, a, b, (
    sizeA: LineSlots.uCovSizeA,
    sizeB: LineSlots.uCovSizeB,
    mapA: LineSlots.uCovMapA,
    clipA: LineSlots.uCovClipA,
    mapB: LineSlots.uCovMapB,
    clipB: LineSlots.uCovClipB,
  ));
  p.f1(LineSlots.uFBLyr, InkParams.coverFadeBottom);
  p.f1(LineSlots.uUnderB, f.track?.swapped ?? false ? 1 : 0);
  p.colour(LineSlots.uColA, f.inks.current);
  p.colour(LineSlots.uColR, f.inks.rest);
  p.colour(LineSlots.uColInv, f.inks.inverse);
  p.f1(LineSlots.uAdapt, 1);
  p.f1(LineSlots.uPale, 1);
  p.f1(LineSlots.uZoneT, InkParams.zone * dn);
  p.f1(LineSlots.uQuality, f.quality);
  p.f1(LineSlots.uLyrAlpha, f.lyricsAlpha);
  // the ink front only delays the lines a little: past e .25-.42 they show wherever they are
  p.f1(LineSlots.uLyrInk, en == null || en.outward ? 1 : inkStep(.25, .42, en.e));
  final cut = inkLyricCut(f.window);
  p.f3(LineSlots.uLyrCut, cut.end * dn, cut.length * dn, cut.amount);
  _entry(p, f, (a: LineSlots.uEntA, r: LineSlots.uEntR, r2: LineSlots.uEntR2, f: LineSlots.uEntF));
}

// ---- the geometry and colour behind them --------------------------------------------------------------------------

/// smoothstep.
double inkStep(double a, double b, double x) {
  final t = ((x - a) / (b - a)).clamp(0.0, 1.0);
  return t * t * (3 - 2 * t);
}

/// The pool texture's size (whole px).
Size inkPoolSize(InkFrame f) => Size(
      math.max(1, (f.size.width * f.poolPx).roundToDouble()),
      math.max(1, (f.size.height * f.poolPx).roundToDouble()),
    );

bool inkImpulsesAlive(InkImpulses? i) {
  if (i == null) return false;
  for (var o = 0; o < i.speeds.length; o += 4) {
    if (i.speeds[o] > .5) return true;
  }
  return false;
}

/// The four layers' turn so far, wrapped to 2 pi: first warp, second warp, bands, lightness.
List<double> inkNaturalAngles(double fieldTime, double spin, double direction) {
  final th = (2 * math.pi / InkParams.natRev * fieldTime + spin) * direction;
  const d = InkParams.natDiff;
  return [for (final k in const [1 - .45 * d, 1 + .35 * d, 1.0, 1 - .25 * d]) (th * k).remainder(2 * math.pi)];
}

/// A flat, saturated rim magnifies the paper's texture: how much of it stays.
double inkPaperTexture(double solid, InkColour paper) {
  final chroma = (paper.reduce(math.max) - paper.reduce(math.min)).clamp(0.0, 1.0);
  return 1 - solid * (.48 + .38 * math.min(chroma / .72, 1));
}

/// A line's padded glyph block (dp). At rest it sits on whole device pixels, crisp like any text; a moving one glides.
Rect inkLineBox(InkLine l, InkLyricWindow w, double dn) {
  final pad = InkParams.pad * l.scale;
  final x = w.left - pad;
  final y = l.centre - l.height * l.scale / 2 - pad;
  return Rect.fromLTWH(
    l.moving ? x : (x * dn).roundToDouble() / dn,
    l.moving ? y : (y * dn).roundToDouble() / dn,
    (w.width + 2 * InkParams.pad) * l.scale,
    (l.height + 2 * InkParams.pad) * l.scale,
  );
}

/// The rect a line draws in: a still one just its text and a few dp, a wet one its block grown where its ink drifts.
Rect inkLineQuad(Rect box, InkLine l, InkLyricWindow w) {
  final s = l.scale;
  if (!l.exit && l.entry <= 0) {
    final pad = InkParams.pad * s;
    return Rect.fromLTWH(
      box.left + pad - 4 * s,
      box.top + pad - 6 * s,
      (math.min(l.width, w.width) + 8) * s,
      l.height * s + 12 * s,
    );
  }
  final dx = l.drift.dx;
  final left = math.max(0.0, -dx) * 1.55 + (dx < 0 ? 48 : 0);
  final right = math.max(0.0, dx) * 1.55;
  return Rect.fromLTWH(box.left - 10 - left, box.top - 26, box.width + 10 + left + right + 48, box.height + 56);
}

/// The cover pass's reach (dp): the rect grown past each dissolving edge by half its dissolve and the warp's widest
/// swing, where its dye runs on into the pool.
Rect inkCoverReach(InkFrame f) {
  const pad = 6.0;
  final c = f.cover;
  final lay = f.layout;
  if (f.melt <= .002) return c.inflate(pad);
  final scale = (c.height / 420).clamp(1.0, 1.5);
  final warp = (66 + 60) * scale + lay.flowTear * (60 * scale + 50);
  final fade = .5 * inkCoverFade(f) * c.height;
  final side = fade * lay.sideFeather + warp;
  return Rect.fromLTRB(
    c.left - side * lay.edges[0] - pad,
    c.top - side * lay.edges[1] - pad,
    math.min(c.right + side * lay.edges[2] + pad, math.max(lay.inkEnd, c.right + pad)),
    c.bottom + (fade + warp) * lay.edges[3] + pad,
  );
}

/// Where the lyrics fade out toward the title: gone at [end], over [length], by [amount].
({double end, double amount, double length}) inkLyricCut(InkLyricWindow w) {
  if (w.wholePhrases || w.edgeFade > 0) return (end: w.bottom, amount: 0, length: 1);
  final end = w.bottom - 4;
  final height = w.bottom - w.top;
  const least = 28.0;
  final long = height < 220 ? least : (height * .36).clamp(least, 260.0);
  // (where the controls sit over the column, the fade starts no higher than their top)
  return (end: end, amount: 1, length: math.min(long, math.max(end - (w.controlsTop - 16), least)));
}

/// How far a line is there to be read, for its ground: whole a little before the line is, gone as it dries.
double _seen(InkLine l, [double? shown]) => math.min(2 * (shown ?? l.shown), 1) * (1 - inkStep(0, .6, l.soak));

const double _bedMargin = 8;
const double _bedFeather = 30;
const double _bedWander = 14;
const double _bedDepth = .96;

/// The ink's bed under the lyrics: where it starts, where it is whole, how much of it there is. Null: no lines.
({double starts, double whole, double amount})? inkBed(List<InkLine> lines, InkLyricWindow w) {
  double? top;
  var strength = 0.0;
  // from the lowest up: each line lifts the bed to itself as far as it is there to be read
  for (final l in lines.reversed) {
    final there = l.exit ? _seen(l, l.shownButIn) : _seen(l);
    if (there <= 0) continue;
    top = top == null ? l.y : math.min(top, top + (l.y - top) * there);
    strength = math.max(strength, there);
  }
  if (top == null) return null;
  final gone = w.topGone;
  if (gone != null && gone.isFinite) top = math.max(top, math.min(w.top, gone + 12));
  final whole = top - _bedMargin;
  return (starts: whole - _bedFeather, whole: whole, amount: _bedDepth * strength);
}

/// The line being sung and how much of it there is. Through a line change it takes in both, each from its own middle
/// outward, so nothing jumps. Null: none.
({Rect box, double share})? inkSungBox(List<InkLine> lines, InkLyricWindow w) {
  double there(InkLine l) => l.current * _seen(l);
  var sum = 0.0;
  var middle = 0.0;
  for (final l in lines) {
    sum += there(l);
    middle += there(l) * l.centre;
  }
  if (sum <= .01) return null;
  middle /= sum;
  var top = middle;
  var bottom = middle;
  for (final l in lines) {
    final share = math.min(there(l) * 2, 1.0);
    if (share <= 0) continue;
    final half = l.height * l.scale / 2;
    top = math.min(top, middle + (l.centre - half - middle) * share);
    bottom = math.max(bottom, middle + (l.centre + half - middle) * share);
  }
  // one column's ground runs across the window; beside a cover it keeps to its side and runs on past the window's
  return (box: Rect.fromLTRB(w.edgeFade > 0 ? w.left : -1e4, top, 1e4, bottom), share: math.min(sum, 1));
}

double _toLinear(double c) => c <= .04045 ? c / 12.92 : math.pow((c + .055) / 1.055, 2.4).toDouble();
double _toSrgb(double c) {
  final v = c.clamp(0.0, 1.0);
  return v <= .0031308 ? 12.92 * v : 1.055 * math.pow(v, 1 / 2.4) - .055;
}

double _luminance(InkColour c) => .2126 * _toLinear(c[0]) + .7152 * _toLinear(c[1]) + .0722 * _toLinear(c[2]);

List<double> _labToLinear(double l0, double a, double b) {
  final l = math.pow(l0 + .3963377774 * a + .2158037573 * b, 3);
  final m = math.pow(l0 - .1055613458 * a - .0638541728 * b, 3);
  final s = math.pow(l0 - .0894841775 * a - 1.2914855480 * b, 3);
  return [
    4.0767416621 * l - 3.3077115913 * m + .2309699292 * s,
    -1.2684380046 * l + 2.6097574011 * m - .3413193965 * s,
    -.0041960863 * l - .7034186147 * m + 1.7076147010 * s,
  ];
}

/// OKLab to sRGB, keeping the lightness and giving up chroma until it fits (the shaders' lab2srgb).
InkColour inkLabToRgb(InkColour lab) {
  var a = lab[1];
  var b = lab[2];
  var c = _labToLinear(lab[0], a, b);
  for (var i = 0; i < 7 && c.any((v) => v < -.003 || v > 1.003); i++) {
    a *= .8;
    b *= .8;
    c = _labToLinear(lab[0], a, b);
  }
  return [for (final v in c) _toSrgb(v)];
}

/// The luminance a ground needs for type of [ink] to read at 4.5:1, with a little to spare for the grain.
double inkTextNeed(InkColour ink, {required bool dark}) => dark
    ? math.max((_luminance(ink) + .05) / 4.5 - .05, 0) / 1.16
    : (4.5 * (_luminance(ink) + .05) - .05) * 1.06;

/// The paper's ink that comes up under type whose ground must be at [need]: lit past it, or deepened below it.
InkColour inkTextPaper(InkColour paper, double need, {required bool dark}) =>
    dark ? inkPaperAt(paper, need * .65, dark: true) : _paperLit(paper, need * 1.4);

/// A grey's luminance as the shaders reckon it (gamma 2).
double _groundLum(double luminance) {
  final s = _toSrgb(luminance);
  return s * s;
}

/// The paper thinned ([dark]: deepened) as far as it takes to reach [luminance].
InkColour inkPaperAt(InkColour paper, double luminance, {required bool dark}) {
  final lum = _luminance(paper);
  if (dark ? lum <= luminance : lum >= luminance) return paper;
  final end = dark ? 0.0 : 1.0;
  InkColour at(double t) => [for (final c in paper) c + (end - c) * t];
  return at(_search(0, 1, (t) => dark ? _luminance(at(t)) > luminance : _luminance(at(t)) < luminance));
}

/// The paper lit up in its own hue to [luminance], thinned on from where a channel is full.
InkColour _paperLit(InkColour paper, double luminance) {
  final most = paper.reduce(math.max);
  if (_luminance(paper) >= luminance || most <= 0) return inkPaperAt(paper, luminance, dark: false);
  InkColour at(double k) => [for (final c in paper) math.min(c * k, 1)];
  final brightest = at(1 / most);
  if (_luminance(brightest) < luminance) return inkPaperAt(brightest, luminance, dark: false);
  return at(_search(1, 1 / most, (k) => _luminance(at(k)) < luminance));
}

/// The first value of [low]..[high] that isn't [short] any more.
double _search(double low, double high, bool Function(double) short) {
  for (var i = 0; i < 16; i++) {
    final mid = (low + high) / 2;
    if (short(mid)) {
      low = mid;
    } else {
      high = mid;
    }
  }
  return high;
}
