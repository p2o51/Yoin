import 'dart:typed_data';
import 'dart:ui' show Offset, Rect, Size;

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/nowplaying/focus_ink/cover_ink.dart';
import 'package:yoin/nowplaying/focus_ink/ink_color.dart';
import 'package:yoin/nowplaying/focus_ink/ink_shaders.dart';
import 'package:yoin/nowplaying/focus_ink/ink_tiles.dart';
import 'package:yoin/nowplaying/focus_ink/ink_uniforms.dart';
import 'package:yoin/nowplaying/focus_ink/text_ground.dart';

import 'ink_scene.dart';

const _window = InkLyricWindow(left: 28, width: 356, top: 440, bottom: 780, controlsTop: 840);

InkLine _line(int i, double y, {double current = 0, double shown = 1, double soak = 0, bool exit = false, double entry = 0, bool moving = false}) =>
    InkLine(index: i, y: y, height: 38.4, width: 200, current: current, scale: .875 + .125 * current, shown: shown, soak: soak, exit: exit, entry: entry, moving: moving);

void _near(List<double> a, List<double> b) {
  expect(a.length, b.length);
  for (var i = 0; i < a.length; i++) {
    expect(a[i], closeTo(b[i], 1e-6));
  }
}

void main() {
  test('the grounds and colours are the palette\'s own', () {
    for (final dark in [true, false]) {
      for (final paper in [
        [.22, .14, .33],
        [.90, .80, .66],
        [.62, .1, .1],
      ]) {
        for (final ink in [
          [.84, .76, .86],
          [.34, .24, .19],
        ]) {
          final need = inkTextNeed(ink, dark: dark);
          expect(need, closeTo(focusTextNeed(ink, dark: dark), 1e-9));
          _near(inkTextPaper(paper, need, dark: dark), focusTextPaper(paper, need, dark: dark));
        }
        _near(inkPaperAt(paper, dark ? .095 : .33, dark: dark), focusSungGround(paper, dark: dark));
        expect(inkPaperTexture(.7, paper), closeTo(focusPaperTexture(.7, paper), 1e-9));
      }
    }
    _near(inkLabToRgb(const [.6, .3, .1]), labToRgb(const [.6, .3, .1]));
  });

  test('the pool\'s texture is .35 px per dp, less on a large window', () {
    expect(inkPoolPx(const Size(412, 915)), closeTo(.35, 1e-9));
    final large = inkPoolPx(const Size(1560, 1040));
    expect(large, lessThan(.2));
    expect(1560 * 1040 * large * large, closeTo(420000 * .35 * .35, 1));
  });

  test('a line at rest sits on whole pixels, a moving one doesn\'t', () {
    final still = inkLineBox(_line(1, 500.13), _window, 3);
    expect(still.top * 3, closeTo((still.top * 3).roundToDouble(), 1e-6));
    final moving = inkLineBox(_line(1, 500.13, moving: true), _window, 3);
    expect(moving.top, closeTo(500.13 - 30 * .875, 1e-6));
    expect(still.width, closeTo((356 + 60) * .875, 1e-9));
    // still: its text and a little; wet: its block and room for the drift
    expect(inkLineQuad(still, _line(1, 500), _window).width, closeTo(208 * .875, 1e-9));
    expect(inkLineQuad(still, _line(1, 500, exit: true), _window).width, greaterThan(still.width));
  });

  test('only lines that show are drawn, sixteen at most', () {
    final scene = InkScene(dpr: .25);
    InkFrame with_(List<InkLine> lines, [double alpha = 1]) {
      final f = scene.frame();
      return InkFrame(
        size: f.size, devicePixelRatio: 1, poolPx: f.poolPx, inks: f.inks, fieldTime: 40, poolSeed: Offset.zero,
        cover: f.cover, layout: f.layout, window: _window, lines: lines, lyricsAlpha: alpha,
      );
    }

    expect(inkLineDraws(with_([_line(0, 10), _line(1, 50, shown: 0), _line(2, 90)])).map((d) => d.line.index), [0, 2]);
    expect(inkLineDraws(with_([for (var i = 0; i < 20; i++) _line(i, 40.0 * i)])).length, InkParams.maxLines);
    expect(inkLineDraws(with_([_line(0, 10)], 0)), isEmpty);
    scene.dispose();
  });

  test('the bed follows the lines, the sung box the change of line', () {
    expect(inkBed(const [], _window), isNull);
    final two = inkBed([_line(0, 440), _line(1, 500)], _window)!;
    expect(two.whole, 440 - 8);
    expect(two.starts, two.whole - 30);
    // a line that dries lets the bed down little by little
    final half = inkBed([_line(0, 440, exit: true, soak: .3), _line(1, 500)], _window)!;
    expect(half.whole, inExclusiveRange(440 - 8, 500 - 8));
    final gone = inkBed([_line(0, 440, exit: true, soak: .7), _line(1, 500)], _window)!;
    expect(gone.whole, 500 - 8);

    final one = inkSungBox([_line(0, 440), _line(1, 500, current: 1)], _window)!;
    expect(one.box.top, closeTo(500, 1e-6));
    expect(one.box.bottom, closeTo(538.4, 1e-6));
    expect(one.share, 1);
    final between = inkSungBox([_line(0, 440, current: .5), _line(1, 500, current: .5)], _window)!;
    expect(between.box.top, closeTo(440, 1e-6));
    expect(between.box.bottom, closeTo(500 + 38.4 * .9375, 1e-6));
    expect(inkSungBox([_line(0, 440)], _window), isNull);
  });

  test('the shade needs a status bar and a cover that reaches the top', () {
    final scene = InkScene(dpr: .25);
    const view = InkPoolView(a: Size(10, 10), b: Size(10, 10), mix: 1);
    double base(InkFrame f) => (BasePack()..fillFrom(f, view)).at(BaseSlots.uScrim);
    double cover(InkFrame f) {
      final p = CoverPack();
      fillCover(p, f, view, const Size(600, 600), const Size(600, 600));
      return p.at(CoverSlots.uScrim);
    }

    expect(base(scene.frame()), 0);
    expect(cover(scene.frame()), 0);
    expect(base(scene.frame(statusBar: true)), closeTo(.55, 1e-6));
    // the cover's shader takes its melt itself, the base is told
    expect(base(scene.frame(statusBar: true, melt: .5)), closeTo(.275, 1e-6));
    expect(cover(scene.frame(statusBar: true, melt: .5)), closeTo(.55, 1e-6));
    scene.dispose();
  });

  test('the pool looks back only at an equal texture, and only while an interaction lives', () {
    final scene = InkScene(dpr: .25);
    final p = PoolPack();
    final alive = InkImpulses(places: Float32List(24), speeds: Float32List(24)..[4] = 2, carry: Float32List(24));
    fillPool(p, scene.frame(impulses: alive), sinceLast: 9, history: true);
    expect(p.at(PoolSlots.uAdv), 1);
    expect(p.at(PoolSlots.uAdv, 1), closeTo(.12, 1e-6), reason: 'a pause isn\'t one long step');
    fillPool(p, scene.frame(impulses: alive), sinceLast: .05);
    expect(p.at(PoolSlots.uAdv), 0);
    fillPool(p, scene.frame(), sinceLast: .05, history: true);
    expect(p.at(PoolSlots.uAdv), 0);
    scene.dispose();
  });

  test('entry: the mask is off once settled; Focus\'s cover is open at the screen\'s edges', () {
    final scene = InkScene(wide: false, dpr: .25);
    const view = InkPoolView(a: Size(10, 10), b: Size(10, 10), mix: 1);
    final p = BasePack();
    fillBase(p, scene.frame(), view);
    expect(p.at(BaseSlots.uEntA), 0);
    fillBase(p, scene.frame(entry: const InkEntry(e: .5, placed: .5, focusCover: Rect.fromLTWH(0, 0, 412, 412))), view);
    expect(p.at(BaseSlots.uEntA), 1);
    expect(p.at(BaseSlots.uEntF), -4000);
    expect(p.at(BaseSlots.uEntF, 2), 412 + 8000);
    expect(p.at(BaseSlots.uEntF, 3), 412 + 4000);
    scene.dispose();
  });

  test('the paper\'s tiles', () {
    final grain = inkGrainTile();
    final again = inkGrainTile();
    expect(grain, again, reason: 'the same every time');
    expect(grain.length % 4, 0);
    final gran = inkGranTile();
    for (final tile in [grain, gran]) {
      final values = [for (var i = 0; i < tile.length; i += 4) tile[i]];
      final mean = values.reduce((a, b) => a + b) / values.length;
      expect(mean, inInclusiveRange(90, 165));
      expect(values.toSet().length, greaterThan(20));
      expect(tile[3], 255);
    }
  });
}

extension on BasePack {
  void fillFrom(InkFrame f, InkPoolView v) => fillBase(this, f, v);
}
