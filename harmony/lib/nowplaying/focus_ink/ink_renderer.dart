// Draws one Focus ink frame (Android FocusInkStage.kt, its texture route): the pool in a small texture, the base and
// the settled cover in one image at the background's 30 fps, a moving cover and the lyric lines straight onto the
// canvas at the display's rate. It has no clock: [FocusInkRenderer.prepare] does what it is told is due, and nothing
// runs between two calls.
import 'dart:ui' as ui;

import 'package:flutter/foundation.dart';
import 'package:flutter/rendering.dart';

import 'ink_atlas.dart';
import 'ink_images.dart';
import 'ink_shaders.dart';
import 'ink_tiles.dart';
import 'ink_uniforms.dart';

/// The textures one frame names. They stay the caller's, who may dispose one as soon as a later frame no longer has it.
@immutable
class InkTextures {
  const InkTextures({required this.cover, this.sinking, this.rising, this.atlas, this.oldAtlas});

  /// The song on the stage: the pool spills this cover's colours.
  final InkCoverTextures cover;

  /// While [InkFrame.track] is there: the cover on its way down and the one on its way up.
  final InkCoverTextures? sinking;
  final InkCoverTextures? rising;

  /// The lines' glyphs, and the leaving song's ([InkLine.leaving]); a line without a slot isn't drawn.
  final InkAtlas? atlas;
  final InkAtlas? oldAtlas;
}

/// What a frame may spend. The caller's clocks decide (tiers, 30 fps, pause); the renderer skips what hasn't changed.
@immutable
class InkSchedule {
  const InkSchedule({
    required this.now,
    this.poolPeriod = 1 / 20,
    this.poolDue = true,
    this.backgroundDue = true,
    this.coverMoving = false,
    this.drawing = true,
  });

  /// Any clock that only goes forward (s). Two pool textures are cross-faded by it.
  final double now;

  /// The pool's period (s): a new texture is faded in over this long.
  final double poolPeriod;
  final bool poolDue;

  /// The base and a settled cover may be drawn again.
  final bool backgroundDue;

  /// The cover's rect, its melt, a track change or the heart is under way: it is drawn every frame, not cached.
  final bool coverMoving;

  /// False at rest, to have the first pool texture ready before Focus is entered: nothing else is drawn.
  final bool drawing;
}

/// One pass's shader with its uniforms: made when first needed, let go of on [release].
class _Pass {
  _Pass(this._program);
  final ui.FragmentProgram _program;
  ui.FragmentShader? _shader;
  final Paint _paint = Paint();

  ui.FragmentShader get shader => _shader ??= _program.fragmentShader();

  /// For one draw, once every sampler is bound (Paint checks). The draw takes a copy of the uniforms.
  Paint get paint => _paint..shader = shader;

  void floats(Float32List values, [int at = 0]) {
    final s = shader;
    for (var i = 0; i < values.length; i++) {
      s.setFloat(at + i, values[i]);
    }
  }

  void sampler(int index, ui.Image image, [ui.FilterQuality quality = ui.FilterQuality.low]) =>
      shader.setImageSampler(index, image, filterQuality: quality);

  void release() {
    _paint.shader = null;
    _shader?.dispose();
    _shader = null;
  }
}

/// A line ready to draw: where, its own uniforms, and whose glyphs.
class _LineJob {
  _LineJob(this.quad, this.values, this.leaving);
  final Rect quad;
  final Float32List values;
  final bool leaving;

  bool same(_LineJob o) => leaving == o.leaving && quad == o.quad && listEquals(values, o.values);
}

/// Paints the ink. Call [prepare] each frame the stage has something to say, paint with [FocusInkPainter] (it repaints
/// when [prepare] found a change), [suspend] whenever Focus is left or the app goes to the background, [dispose] last.
class FocusInkRenderer extends ChangeNotifier {
  FocusInkRenderer(InkProgramSet programs, this._tiles)
      : _poolPass = _Pass(programs.pool),
        _basePass = _Pass(programs.base),
        _coverPass = _Pass(programs.cover),
        _linePass = _Pass(programs.line);

  final InkTiles _tiles;
  final _Pass _poolPass, _basePass, _coverPass, _linePass;

  final PoolPack _pool = PoolPack();
  final BasePack _base = BasePack();
  final CoverPack _cover = CoverPack();
  final LinePack _lines = LinePack();

  // what the pool's newest texture and the background image were drawn with
  Float32List? _poolDrawn, _baseDrawn, _coverDrawn;
  Float32List? _linesShown;
  InkCoverTextures? _poolCover;
  List<Object?> _backgroundOf = const [];
  List<Object?> _linesOf = const [];
  bool _linesDrawn = false;

  /// The two newest pool textures (A the earlier one), and when they were made.
  InkImage? _poolA, _poolB;
  double _stampA = 0, _stampB = 0;

  /// The base over the whole stage, with the cover in it while that is settled.
  InkImage? _background;
  bool _backgroundHasCover = false;
  InkImage? _blank;

  InkFrame? _frame;

  /// The size of the frame that is up.
  Size? get drawnSize => _frame?.size;
  InkTextures? _textures;
  List<_LineJob> _jobs = const [];
  bool _coverDirect = false;
  bool _drawing = false;
  bool _owed = false;
  bool _disposed = false;

  int _poolCount = 0, _backgroundCount = 0;

  /// Pool textures and backgrounds drawn since the renderer was made.
  @visibleForTesting
  ({int pool, int background}) get debugPasses => (pool: _poolCount, background: _backgroundCount);

  /// There is a pool to show: the entry's ink front may run.
  bool get poolReady => _poolB != null;

  /// The base is behind the last frame because it wasn't due: call [prepare] again, even if nothing else moves.
  bool get owesBackground => _owed;

  /// The line pass's per-line slots stand together, from uBox to uLC4.
  static final int _lineAt = LineSlots.uBox.at;
  static final int _lineFloats = LineSlots.uLC4.at + LineSlots.uLC4.length - _lineAt;

  /// Draws the off-screen images [schedule] says are due and that would change, and readies the rest of [frame].
  /// Returns whether there is something new to paint (its listeners are told).
  bool prepare(InkFrame frame, InkTextures textures, InkSchedule schedule) {
    assert(!_disposed);
    if (frame.size.isEmpty) return false;
    final last = _frame;
    if (last != null && (last.size != frame.size || last.devicePixelRatio != frame.devicePixelRatio)) _dropImages();
    _frame = frame;
    _textures = textures;
    _preparePool(frame, textures, schedule);
    if (!schedule.drawing) {
      if (_drawing) {
        _drawing = false;
        _dropBackground();
        notifyListeners();
      }
      return false;
    }
    var changed = !_drawing;
    _drawing = true;
    changed |= _prepareBackground(frame, textures, schedule);
    changed |= _prepareLines(frame, textures, schedule);
    if (changed) notifyListeners();
    return changed;
  }

  void _preparePool(InkFrame f, InkTextures t, InkSchedule s) {
    if (!s.poolDue && _poolB != null) return;
    final size = inkPoolSize(f);
    final prev = _poolB;
    final history = prev != null && prev.size == size;
    fillPool(_pool, f, sinceLast: s.now - _stampB, history: history);
    final newCover = _poolCover != t.cover;
    final drawn = _poolDrawn;
    if (!newCover && history && drawn != null && listEquals(_pool.values, drawn)) return;
    final old = t.sinking ?? t.cover;
    _poolPass
      ..floats(_pool.values)
      ..sampler(PoolSampler.uSmall.index, t.cover.small)
      ..sampler(PoolSampler.uBand.index, t.cover.band)
      ..sampler(PoolSampler.uSmallB.index, old.small)
      ..sampler(PoolSampler.uPrev.index, history ? prev.image : _blankImage);
    final next = _shootPass(_poolPass, size);
    _poolCount++;
    _poolA?.dispose();
    if (newCover) {
      // a cover's first texture: the cross-fade starts from it
      prev?.dispose();
      _poolA = null;
    } else {
      _poolA = prev;
      _stampA = _stampB;
    }
    _poolB = next;
    _stampB = s.now;
    _poolCover = t.cover;
    _poolDrawn = Float32List.fromList(_pool.values);
  }

  InkImage _shootPass(_Pass pass, Size size) =>
      inkShoot(size.width.toInt(), size.height.toInt(), (canvas) => canvas.drawRect(Offset.zero & size, pass.paint));

  InkPoolView _view(InkSchedule s) {
    final b = _poolB!;
    final a = _poolA ?? b;
    final span = _stampB - _stampA;
    final mix = _poolA == null || span <= 0 ? 1.0 : ((s.now - s.poolPeriod - _stampA) / span).clamp(0.0, 1.0);
    return InkPoolView(a: a.size, b: b.size, mix: mix);
  }

  (InkCoverTextures, InkCoverTextures) _covers(InkFrame f, InkTextures t) =>
      f.track == null ? (t.cover, t.cover) : (t.sinking ?? t.cover, t.rising ?? t.cover);

  static Size _sizeOf(ui.Image? image) => image == null ? const Size(1, 1) : Size(image.width.toDouble(), image.height.toDouble());

  bool _prepareBackground(InkFrame f, InkTextures t, InkSchedule s) {
    final (a, b) = _covers(f, t);
    final hasCover = f.coverOn && a.full != null;
    final wasDirect = _coverDirect;
    _coverDirect = hasCover && s.coverMoving;
    final view = _view(s);
    fillBase(_base, f, view);
    if (hasCover) fillCover(_cover, f, view, _sizeOf(a.full), _sizeOf(b.full), coordScale: _coverDirect ? f.devicePixelRatio : 1);
    final baked = hasCover && !_coverDirect;
    // the image already there would show the cover twice, or not at all
    final wrong = _background == null || _backgroundHasCover != baked;
    final of = [_poolA, _poolB, if (baked) ...[a, b]];
    final stale = wrong ||
        !listEquals(of, _backgroundOf) ||
        !listEquals(_base.values, _baseDrawn) ||
        (baked && !listEquals(_cover.values, _coverDrawn));
    _owed = stale && !wrong && !s.backgroundDue;
    if (!stale || _owed) return _coverDirect || wasDirect;

    final size = Size((f.size.width * f.devicePixelRatio).ceilToDouble(), (f.size.height * f.devicePixelRatio).ceilToDouble());
    _bindPools(_basePass, BaseSampler.uPoolA.index, BaseSampler.uPoolB.index);
    _basePass
      ..floats(_base.values)
      ..sampler(BaseSampler.uGrainTile.index, _tiles.grain, ui.FilterQuality.none)
      ..sampler(BaseSampler.uGranTile.index, _tiles.granulation);
    if (baked) _bindCover(a, b);
    // (freed first: two full-window images at once would be 52 MB on the largest screens)
    _background?.dispose();
    _background = inkShoot(size.width.toInt(), size.height.toInt(), (canvas) {
      canvas.drawRect(Offset.zero & size, _basePass.paint);
      if (!baked) return;
      final reach = _scaled(inkCoverReach(f), f.devicePixelRatio).intersect(Offset.zero & size);
      if (!reach.isEmpty) canvas.drawRect(reach, _coverPass.paint);
    });
    _backgroundCount++;
    _backgroundHasCover = baked;
    _backgroundOf = of;
    _baseDrawn = Float32List.fromList(_base.values);
    _coverDrawn = baked ? Float32List.fromList(_cover.values) : null;
    return true;
  }

  bool _prepareLines(InkFrame f, InkTextures t, InkSchedule s) {
    final (a, b) = _covers(f, t);
    final regular = _sizeOf(t.atlas?.regular);
    final bold = _sizeOf(t.atlas?.bold);
    fillLines(
      _lines,
      f,
      _view(s),
      _sizeOf(a.full),
      _sizeOf(b.full),
      regular: regular,
      bold: bold,
      coordScale: f.devicePixelRatio,
    );
    final jobs = <_LineJob>[];
    for (final draw in inkLineDraws(f)) {
      final slot = (draw.line.leaving ? t.oldAtlas : t.atlas)?.slot(draw.line.index);
      if (slot == null) continue;
      final quad = draw.quad.intersect(Offset.zero & f.size);
      if (quad.isEmpty) continue;
      draw.fill(_lines, f.devicePixelRatio, slot.regular, slot.bold);
      jobs.add(_LineJob(quad, Float32List.fromList(Float32List.sublistView(_lines.values, _lineAt, _lineAt + _lineFloats)), draw.line.leaving));
    }
    _lines.values.fillRange(_lineAt, _lineAt + _lineFloats, 0);
    final shown = _linesShown;
    final of = [t.atlas, t.oldAtlas, a, b];
    var same = shown != null && jobs.length == _jobs.length && listEquals(of, _linesOf);
    for (var i = 0; same && i < _lines.values.length; i++) {
      // the pool drifting under lines that stand still is worth a repaint only together with the background
      if (!s.backgroundDue && (i == LineSlots.uPoolMix.at || i == LineSlots.uT.at)) continue;
      same = _lines.values[i] == shown![i];
    }
    for (var i = 0; same && i < jobs.length; i++) {
      same = jobs[i].same(_jobs[i]);
    }
    _jobs = jobs;
    if (same) return false;
    final had = _linesDrawn;
    _linesDrawn = jobs.isNotEmpty;
    _linesOf = of;
    _linesShown = Float32List.fromList(_lines.values);
    return jobs.isNotEmpty || had;
  }

  /// Puts the last [prepare]d frame on [canvas], whose units are the stage's dp and whose origin is its corner.
  void paint(Canvas canvas) {
    final f = _frame;
    final t = _textures;
    final background = _background;
    if (!_drawing || f == null || t == null || background == null) return;
    final dpr = f.devicePixelRatio;
    canvas.drawImageRect(
      background.image,
      Offset.zero & background.size,
      Offset.zero & background.size / dpr,
      Paint()..filterQuality = ui.FilterQuality.low,
    );
    if (_coverDirect) {
      final (a, b) = _covers(f, t);
      final reach = inkCoverReach(f).intersect(Offset.zero & f.size);
      if (!reach.isEmpty) {
        _bindCover(a, b);
        final fading = f.coverShown < 1;
        if (fading) canvas.saveLayer(reach, Paint()..color = Color.fromRGBO(0, 0, 0, f.coverShown.clamp(0.0, 1.0)));
        canvas.drawRect(reach, _coverPass.paint);
        if (fading) canvas.restore();
      }
    }
    if (_jobs.isNotEmpty) _paintLines(canvas, f, t);
  }

  void _paintLines(Canvas canvas, InkFrame f, InkTextures t) {
    final (a, b) = _covers(f, t);
    _bindPools(_linePass, LineSampler.uPoolA.index, LineSampler.uPoolB.index);
    _linePass
      ..floats(_lines.values)
      ..sampler(LineSampler.uCovA.index, a.full ?? _blankImage)
      ..sampler(LineSampler.uCovB.index, b.full ?? _blankImage)
      ..sampler(LineSampler.uGrainTile.index, _tiles.grain, ui.FilterQuality.none);
    for (final (atlas, leaving) in [(t.oldAtlas, true), (t.atlas, false)]) {
      if (atlas == null) continue;
      var bound = false;
      for (final job in _jobs) {
        if (job.leaving != leaving) continue;
        if (!bound) {
          bound = true;
          final regular = _sizeOf(atlas.regular);
          final bold = _sizeOf(atlas.bold);
          _linePass
            ..sampler(LineSampler.uAtlasR.index, atlas.regular)
            ..sampler(LineSampler.uAtlasB.index, atlas.bold ?? _blankImage)
            ..floats(Float32List.fromList([regular.width, regular.height, bold.width, bold.height]), LineSlots.uAtlasSize.at);
        }
        _linePass.floats(job.values, _lineAt);
        canvas.drawRect(job.quad, _linePass.paint);
      }
    }
  }

  void _bindPools(_Pass pass, int a, int b) {
    pass
      ..sampler(a, (_poolA ?? _poolB)!.image)
      ..sampler(b, _poolB!.image);
  }

  void _bindCover(InkCoverTextures a, InkCoverTextures b) {
    _bindPools(_coverPass, CoverSampler.uPoolA.index, CoverSampler.uPoolB.index);
    _coverPass
      ..floats(_cover.values)
      ..sampler(CoverSampler.uCovA.index, a.full ?? _blankImage)
      ..sampler(CoverSampler.uCovA1.index, a.at128 ?? _blankImage)
      ..sampler(CoverSampler.uCovA2.index, a.at32 ?? _blankImage)
      ..sampler(CoverSampler.uCovB.index, b.full ?? _blankImage)
      ..sampler(CoverSampler.uCovB1.index, b.at128 ?? _blankImage)
      ..sampler(CoverSampler.uCovB2.index, b.at32 ?? _blankImage)
      ..sampler(CoverSampler.uGrainTile.index, _tiles.grain, ui.FilterQuality.none);
  }

  static Rect _scaled(Rect r, double k) => Rect.fromLTRB(r.left * k, r.top * k, r.right * k, r.bottom * k);

  ui.Image get _blankImage =>
      (_blank ??= inkShoot(1, 1, (canvas) => canvas.drawColor(const Color(0xFF000000), BlendMode.src))).image;

  void _dropBackground() {
    _background?.dispose();
    _background = null;
    _baseDrawn = _coverDrawn = _linesShown = null;
    _backgroundOf = _linesOf = const [];
    _linesDrawn = false;
    _jobs = const [];
    _coverDirect = false;
    _owed = false;
  }

  void _dropImages() {
    _dropBackground();
    _poolA?.dispose();
    _poolB?.dispose();
    _poolA = _poolB = null;
    _poolDrawn = null;
    _poolCover = null;
  }

  /// Out of Focus, or in the background: every texture and shader goes at once. The next [prepare] starts afresh.
  /// [wipe]: what it last painted goes from the screen too (a picture once recorded stays until it is painted over).
  void suspend({bool wipe = false}) {
    _dropImages();
    _blank?.dispose();
    _blank = null;
    _frame = null;
    _textures = null;
    _drawing = false;
    for (final pass in [_poolPass, _basePass, _coverPass, _linePass]) {
      pass.release();
    }
    if (wipe) notifyListeners();
  }

  @override
  void dispose() {
    suspend();
    _disposed = true;
    super.dispose();
  }
}

/// [FocusInkRenderer] as a painter: put it in a CustomPaint of the stage's own size, inside a RepaintBoundary.
class FocusInkPainter extends CustomPainter {
  FocusInkPainter(this.renderer) : super(repaint: renderer);
  final FocusInkRenderer renderer;

  @override
  void paint(Canvas canvas, Size size) => renderer.paint(canvas);

  @override
  bool shouldRepaint(FocusInkPainter oldDelegate) => renderer != oldDelegate.renderer;
}

/// The colours of the still pool.
@immutable
class InkStillInks {
  const InkStillInks({required this.area, required this.accent, required this.lightness});

  /// The compatibility palette's inks and accent, OKLab (Android focusInkPalette, for the app's own theme).
  final List<InkColour> area;
  final InkColour accent;

  /// The palette's mean lightness for that theme (Android lightMean / darkMean).
  final double lightness;
}

/// Without shaders ([InkProgramsState.unavailable]) or before they are built: the pool's colours as a still gradient,
/// under the app's own cover and lyrics (Android StillPool). [focus] is the entry's progress.
class InkStillPoolPainter extends CustomPainter {
  InkStillPoolPainter({required this.inks, required this.focus}) : super(repaint: focus);
  final InkStillInks inks;
  final ValueListenable<double> focus;

  static Color _colour(InkColour rgb, double alpha) => Color.from(alpha: alpha, red: rgb[0], green: rgb[1], blue: rgb[2]);

  @override
  void paint(Canvas canvas, Size size) {
    final alpha = inkStep(0, .35, focus.value);
    if (alpha <= 0 || size.isEmpty) return;
    final area = [
      for (final lab in inks.area) _colour(inkLabToRgb([inks.lightness, lab[1] * 1.5, lab[2] * 1.5]), alpha),
    ];
    final accent = inkLabToRgb(inks.accent);
    final all = Offset.zero & size;
    canvas.drawRect(
      all,
      Paint()
        ..shader = LinearGradient(
          begin: Alignment.topCenter,
          end: Alignment.bottomCenter,
          colors: [area[0], area[1], area[2], area[0]],
        ).createShader(all),
    );
    canvas.drawRect(
      all,
      Paint()
        ..shader = ui.Gradient.radial(
          Offset(size.width * .78, size.height * .7),
          size.width * .7,
          [_colour(accent, .55 * alpha), _colour(accent, 0)],
        ),
    );
  }

  @override
  bool shouldRepaint(InkStillPoolPainter oldDelegate) => inks != oldDelegate.inks || focus != oldDelegate.focus;
}
