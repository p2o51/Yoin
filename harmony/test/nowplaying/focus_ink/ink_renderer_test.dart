import 'dart:typed_data';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/nowplaying/focus_ink/ink_atlas.dart';
import 'package:yoin/nowplaying/focus_ink/ink_images.dart';
import 'package:yoin/nowplaying/focus_ink/ink_renderer.dart';
import 'package:yoin/nowplaying/focus_ink/ink_shaders.dart';
import 'package:yoin/nowplaying/focus_ink/ink_tiles.dart';
import 'package:yoin/nowplaying/focus_ink/ink_uniforms.dart';

import 'ink_scene.dart';

void main() {
  late InkProgramSet programs;
  late InkTiles tiles;

  setUpAll(() async {
    TestWidgetsFlutterBinding.ensureInitialized();
    await loadInkFonts();
    programs = (await InkPrograms.instance.load())!;
    tiles = await InkTiles.load();
  });

  Future<(FocusInkRenderer, InkAtlas)> make(InkScene scene) async {
    final builder = InkAtlasBuilder(
      lines: InkScene.lines,
      type: InkScene.type,
      width: scene.lyricWidth,
      devicePixelRatio: scene.dpr,
      lightType: !scene.light,
    );
    final atlas = (await builder.build(regular: (first: 0, last: 4), bold: (first: 0, last: 2)))!;
    builder.dispose();
    return (FocusInkRenderer(programs, tiles), atlas);
  }

  for (final (name, wide, light) in [('wide', true, false), ('phone', false, false), ('wide_light', true, true), ('phone_light', false, true)]) {
    test('every pass draws: $name', () async {
      final scene = InkScene(wide: wide, light: light);
      final (renderer, atlas) = await make(scene);
      final t = InkTextures(cover: scene.textures, atlas: atlas);
      renderer.prepare(scene.frame(time: 39.95), t, const InkSchedule(now: 1));
      renderer.prepare(scene.frame(), t, const InkSchedule(now: 1.05));
      final settled = shot(renderer, scene.size, scene.dpr);
      await keep(settled, name);
      final a = await pixels(settled);

      renderer.prepare(scene.frame(withLines: false), t, const InkSchedule(now: 1.05));
      final bare = shot(renderer, scene.size, scene.dpr);
      final b = await pixels(bare);
      final lines = ui.Rect.fromLTWH(scene.lyricX * scene.dpr, (wide ? 150 : 442) * scene.dpr, 300 * scene.dpr, 200 * scene.dpr);
      expect((meanLuma(a, settled.width, lines) - meanLuma(b, bare.width, lines)).abs(), greaterThan(4), reason: 'the lines show');

      // the cover drawn straight onto the canvas is the one that was in the image
      renderer.prepare(scene.frame(), t, const InkSchedule(now: 1.05, coverMoving: true));
      final direct = shot(renderer, scene.size, scene.dpr);
      await keep(direct, '${name}_direct');
      expect(difference(a, await pixels(direct)), lessThan(.6), reason: 'no jump between the cached and the direct cover');

      for (final i in [settled, bare, direct]) {
        i.dispose();
      }
      renderer.dispose();
      atlas.dispose();
      scene.dispose();
    });
  }

  test('entry, track change and a ripple draw', () async {
    final scene = InkScene();
    final other = InkScene(light: true);
    final (renderer, atlas) = await make(scene);
    final before = InkTextures(cover: scene.textures, atlas: atlas);
    Future<void> keepOne(String name, InkFrame f, InkTextures t, {bool moving = true}) async {
      renderer.prepare(f, t, InkSchedule(now: 1, coverMoving: moving));
      final i = shot(renderer, scene.size, scene.dpr);
      expect((await pixels(i)).any((v) => v != 0), isTrue);
      await keep(i, name);
      i.dispose();
    }

    await keepOne(
      'entry',
      scene.frame(
        melt: .4,
        corner: 10,
        entry: const InkEntry(e: .45, placed: .5, fray: .6, soak: .3, dampFront: 420, inkFront: 260),
      ),
      before,
    );
    await keepOne('entry_reduced', scene.frame(entry: const InkEntry(e: .5, placed: 1, reduced: true)), before);
    await keepOne(
      'track_change',
      scene.frame(track: const InkTrackChange(m: .5, swapped: true, seed: 11, wave: 1.2)),
      InkTextures(cover: other.textures, sinking: scene.textures, rising: other.textures, atlas: atlas),
    );
    final places = Float32List(24)..setAll(0, [700, 300, 60, 40]);
    final speeds = Float32List(24)..setAll(0, [2, .6, 1, 1]);
    final carry = Float32List(24)..setAll(0, [0, 0, 1.4, 3]);
    await keepOne(
      'ripple',
      scene.frame(impulses: InkImpulses(places: places, speeds: speeds, carry: carry)),
      before,
      moving: false,
    );
    renderer.dispose();
    atlas.dispose();
    scene.dispose();
    other.dispose();
  });

  test('the status bar\'s shade runs across the whole width, and there is none without a status bar', () async {
    final scene = InkScene();
    final renderer = FocusInkRenderer(programs, tiles);
    final t = InkTextures(cover: scene.textures);
    Future<List<int>> at({required bool bar}) async {
      renderer.prepare(scene.frame(statusBar: bar, withLines: false), t, const InkSchedule(now: 1));
      final i = shot(renderer, scene.size, scene.dpr);
      final px = await pixels(i);
      if (bar) await keep(i, 'status_bar');
      i.dispose();
      return px;
    }

    final off = await at(bar: false);
    final on = await at(bar: true);
    final w = (scene.size.width * scene.dpr).ceil();
    double shade(double x) {
      final r = ui.Rect.fromLTWH(x * scene.dpr, 0, 12, 12);
      return meanLuma(on, w, r) / meanLuma(off, w, r);
    }

    final shades = [for (var x = 10.0; x < 950; x += 20) shade(x)];
    for (final s in shades) {
      expect(s, lessThan(.75), reason: 'shaded all the way: $shades');
    }
    // no step at the cover's right edge, nor anywhere
    for (var i = 1; i < shades.length; i++) {
      expect((shades[i] - shades[i - 1]).abs(), lessThan(.06), reason: 'at ${10 + 20 * i} dp: $shades');
    }
    final below = ui.Rect.fromLTWH(0, 90 * scene.dpr, w.toDouble(), 40);
    expect(meanLuma(on, w, below), closeTo(meanLuma(off, w, below), .5));
    renderer.dispose();
    scene.dispose();
  });

  test('images live only as long as they are used', () async {
    final scene = InkScene(dpr: .25);
    final base = InkImage.live;
    int mine() => InkImage.live - base;
    final renderer = FocusInkRenderer(programs, tiles);
    final t = InkTextures(cover: scene.textures);
    // at rest: only the first pool texture is made ready (and the 1 px stand-in)
    renderer.prepare(scene.frame(), t, const InkSchedule(now: 0, drawing: false));
    expect(mine(), 2);
    for (var i = 1; i <= 40; i++) {
      renderer.prepare(scene.frame(time: 40 + i / 30), t, InkSchedule(now: i / 30, coverMoving: i % 7 == 0));
      expect(mine(), lessThanOrEqualTo(4), reason: 'two pool textures, the background, the stand-in');
    }
    // a new cover, a new size
    final other = InkScene(light: true, dpr: .25);
    renderer.prepare(scene.frame(time: 50), InkTextures(cover: other.textures), const InkSchedule(now: 2));
    expect(mine(), 3);
    renderer.prepare(scene.frame(time: 50.1, stage: const ui.Size(700, 500)), InkTextures(cover: other.textures), const InkSchedule(now: 2.1));
    expect(mine(), 3);
    renderer.suspend();
    expect(mine(), 0);
    renderer.suspend();
    expect(renderer.prepare(scene.frame(), t, const InkSchedule(now: 3)), isTrue, reason: 'it comes back');
    expect(mine(), 3);
    renderer.dispose();
    expect(mine(), 0);
    scene.dispose();
    other.dispose();
  });

  test('a frame that says nothing new draws nothing', () async {
    final scene = InkScene(dpr: .25);
    final (renderer, atlas) = await make(scene);
    final t = InkTextures(cover: scene.textures, atlas: atlas);
    var repaints = 0;
    renderer.addListener(() => repaints++);
    renderer.prepare(scene.frame(), t, const InkSchedule(now: 1));
    expect((renderer.debugPasses, repaints), ((pool: 1, background: 1), 1));
    // time stands still (reduced motion, or frozen): everything due, nothing drawn
    for (var i = 1; i < 30; i++) {
      expect(renderer.prepare(scene.frame(), t, InkSchedule(now: 1 + i / 30)), isFalse);
    }
    expect((renderer.debugPasses, repaints), ((pool: 1, background: 1), 1));
    // it moves on, but neither image is due
    expect(renderer.prepare(scene.frame(time: 41), t, const InkSchedule(now: 3, poolDue: false, backgroundDue: false)), isFalse);
    expect(renderer.owesBackground, isTrue);
    expect((renderer.debugPasses, repaints), ((pool: 1, background: 1), 1));
    // a line changing is drawn at the display's rate, with no new image
    expect(renderer.prepare(scene.frame(time: 41, current: .5), t, const InkSchedule(now: 3, poolDue: false, backgroundDue: false)), isTrue);
    expect((renderer.debugPasses, repaints), ((pool: 1, background: 1), 2));
    // at rest
    renderer.suspend();
    renderer.prepare(scene.frame(), t, const InkSchedule(now: 4, drawing: false));
    expect(renderer.debugPasses.background, 1);
    final nothing = shot(renderer, scene.size, scene.dpr);
    expect((await pixels(nothing)).every((v) => v == 0), isTrue);
    nothing.dispose();
    renderer.dispose();
    atlas.dispose();
    scene.dispose();
  });

  testWidgets('the painter follows the renderer; the still pool stands in without shaders', (tester) async {
    final scene = InkScene(dpr: .25);
    final renderer = FocusInkRenderer(programs, tiles);
    await tester.pumpWidget(Center(child: CustomPaint(size: scene.size, painter: FocusInkPainter(renderer))));
    renderer.prepare(scene.frame(withLines: false), InkTextures(cover: scene.textures), const InkSchedule(now: 1));
    expect(tester.binding.hasScheduledFrame, isTrue);
    await tester.pump();
    await tester.pumpWidget(const SizedBox());
    renderer.dispose();
    scene.dispose();
    final focus = ValueNotifier<double>(1);
    final still = InkStillPoolPainter(
      inks: const InkStillInks(
        area: [
          [.3, .05, -.07],
          [.4, .1, -.04],
          [.3, .02, -.09],
          [.5, .08, .03],
        ],
        accent: [.7, .13, .09],
        lightness: .3,
      ),
      focus: focus,
    );
    await tester.runAsync(() async {
      final i = picture(412, 915, (c) => still.paint(c, const ui.Size(412, 915)));
      final px = await pixels(i);
      expect(px[3], 255);
      expect(px[0] + px[1] + px[2], greaterThan(20));
      await keep(i, 'still_pool');
      i.dispose();
      focus.value = 0;
      final gone = picture(412, 915, (c) => still.paint(c, const ui.Size(412, 915)));
      expect((await pixels(gone)).every((v) => v == 0), isTrue);
      gone.dispose();
    });
  });
}
