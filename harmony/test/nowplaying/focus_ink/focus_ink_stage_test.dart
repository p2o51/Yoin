// Focus on its ink stage in the player: who paints what, the way in and out, its taps, its songs.
import 'dart:async';
import 'dart:math' as math;
import 'dart:ui' as ui;

import 'package:flutter/foundation.dart';
import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/nowplaying/focus_ink/cover_art.dart';
import 'package:yoin/nowplaying/focus_ink/focus_ink_host.dart';
import 'package:yoin/nowplaying/focus_ink/focus_ink_taps.dart';
import 'package:yoin/nowplaying/focus_ink/focus_ink_tint.dart';
import 'package:yoin/nowplaying/focus_ink/focus_title_scale.dart';
import 'package:yoin/nowplaying/focus_ink/interact.dart';
import 'package:yoin/nowplaying/now_playing_presentation.dart';
import 'package:yoin/nowplaying/overlay_controller.dart';
import 'package:yoin/nowplaying/transport.dart';
import 'package:yoin/theme/system_bars.dart';
import 'package:yoin/theme/tokens.dart';
import 'package:yoin/ui/component/artwork_image.dart';
import 'package:yoin/nowplaying/marquee.dart';

import 'focus_stage_harness.dart';
import 'ink_scene.dart' show loadInkFonts;

double _keysAlpha(WidgetTester tester) => tester
    .widget<Opacity>(find.descendant(of: find.byType(FocusInkControls), matching: find.byType(Opacity)).first)
    .opacity;

double _appCover(WidgetTester tester) => tester
    .widget<Opacity>(
      find
          .descendant(
            of: find.byWidgetPredicate((w) => w is FocusInkOwned && w.of == FocusInkOwned.cover),
            matching: find.byType(Opacity),
          )
          .first,
    )
    .opacity;

/// The middle of the ink's cover, and of the pool under it.
Offset _onCover(InkFocusBench b) => b.stage.cover.center;

/// A plain cover of one [colour], once [gate] has opened.
class _PlainCover extends ImageProvider<_PlainCover> {
  const _PlainCover(this.colour, [this.gate]);
  final Color colour;
  final Future<void>? gate;

  @override
  Future<_PlainCover> obtainKey(ImageConfiguration configuration) => SynchronousFuture(this);

  @override
  ImageStreamCompleter loadImage(_PlainCover key, ImageDecoderCallback decode) =>
      OneFrameImageStreamCompleter(_paint());

  Future<ImageInfo> _paint() async {
    await gate;
    final recorder = ui.PictureRecorder();
    Canvas(recorder).drawColor(colour, BlendMode.src);
    return ImageInfo(image: await recorder.endRecording().toImage(128, 128));
  }
}

void main() {
  setUpAll(loadInkFonts);

  testWidgets('In and out go by one progress; the cover and the lines have one owner at a time', (tester) async {
    final b = await pumpInkFocus(tester);
    await b.prepared();
    expect(b.stage.running, isFalse, reason: 'at rest nothing runs');
    expect(b.host.coverOwned.value, 0);

    b.controller.toggleFocus();
    var before = 0.0;
    var owned = false;
    for (var i = 0; i < 90 && b.stage.progress < 1; i++) {
      await b.run(16, step: 16);
      expect(b.host.route, FocusInkRoute.ink);
      final e = b.stage.progress;
      expect(e, greaterThanOrEqualTo(before));
      expect(e - before, lessThan(.2), reason: 'nothing jumps');
      before = e;
      expect(_appCover(tester), closeTo(1 - b.host.coverOwned.value, 1e-9));
      if (owned) expect(b.host.coverOwned.value, 1, reason: 'once taken, kept');
      owned = b.host.coverOwned.value == 1;
      expect(b.host.pose.value, inInclusiveRange(0, 1));
      expect(b.host.field.value, 0, reason: 'the old field stays out');
    }
    expect(b.stage.progress, 1);
    expect(b.host.coverOwned.value, 1);
    expect(b.host.lyricsOwned.value, 1);
    expect(b.stage.lines, isNotEmpty);
    expect(b.host.pose.value, 1);

    b.controller.toggleFocus();
    before = 1;
    for (var i = 0; i < 120 && b.stage.progress > 0; i++) {
      await b.run(16, step: 16);
      final e = b.stage.progress;
      expect(e, lessThanOrEqualTo(before));
      expect(before - e, lessThan(.2));
      before = e;
      if (e > .5) expect(b.host.coverOwned.value, 1);
    }
    await b.run(700);
    expect(b.stage.progress, 0);
    expect(b.host.coverOwned.value, 0);
    expect(b.host.lyricsOwned.value, 0);
    expect(b.host.poolActive.value, isFalse);
    expect(b.host.route, FocusInkRoute.app);
    expect(b.stage.running, isFalse, reason: 'idle again');
    await b.close();
  });

  testWidgets('Turned round on the way in, it goes back from where it is', (tester) async {
    final b = await pumpInkFocus(tester);
    await b.prepared();
    b.controller.toggleFocus();
    while (b.stage.progress < .5) {
      await b.run(16, step: 16);
    }
    final at = b.stage.progress;
    final cover = b.stage.cover;
    b.controller.toggleFocus();
    await b.run(16, step: 16);
    expect(b.stage.progress, closeTo(at, .1));
    expect((b.stage.cover.center - cover.center).distance, lessThan(30));
    await b.run(1500);
    expect(b.stage.progress, 0);
    await b.close();
  });

  testWidgets('At ease the whole transport goes, the progress line with it; the first tap only brings it back', (
    tester,
  ) async {
    final b = await pumpInkFocus(tester);
    await b.open();
    await b.run(600);
    expect(_keysAlpha(tester), 0, reason: 'gone with the way in');
    expect(
      find.descendant(of: find.byType(FocusInkControls), matching: find.byType(TransportControls)),
      findsOneWidget,
    );
    final calls = b.playback.calls.length;

    // on the title's own place: nothing opens
    final taps = tester.widget<FocusInkTaps>(find.byType(FocusInkTaps));
    expect(taps.hidden(), isTrue);
    // (what the engine sends before a finger that lands away from the last one)
    tester.binding.handlePointerEvent(
      PointerHoverEvent(kind: PointerDeviceKind.touch, position: b.host.plan!.title.center),
    );
    expect(
      tester.hitTestOnBinding(b.host.plan!.title.center).path.map((e) => e.target),
      contains(tester.renderObject(find.byKey(const ValueKey('np-ink-taps')))),
    );
    await tester.tapAt(b.host.plan!.title.center);
    await b.run(500);
    expect(b.playback.calls.length, calls);
    expect(_keysAlpha(tester), 1);

    await b.run(2800);
    expect(_keysAlpha(tester), 1, reason: '4 s from the touch');
    await b.run(1600);
    expect(_keysAlpha(tester), 0);

    b.playback.emit(b.playback.state.copyWith(playWhenReady: false));
    await b.run(5500);
    expect(_keysAlpha(tester), 1, reason: 'paused, they stay');
    await b.close();
  });

  testWidgets('A tap on a line sings from there and shows the controls for 2 s', (tester) async {
    final b = await pumpInkFocus(tester, positionMs: 13000);
    await b.open();
    await b.run(600);
    await b.run(1500);
    final next = b.stage.lines.firstWhere((l) => l.rel == 1);
    await tester.tapAt(Offset(b.host.plan!.lyricLeft + 30, next.y));
    await b.run(400);
    expect(b.playback.calls, contains('seekTo:${next.index * 4000}'));
    expect(_keysAlpha(tester), 1);
    await b.run(900);
    expect(_keysAlpha(tester), 1);
    await b.run(1500);
    expect(_keysAlpha(tester), 0);
    await b.close();
  });

  testWidgets('A line just over the keys is still a line', (tester) async {
    final b = await pumpInkFocus(tester, positionMs: 13000, playing: false);
    await b.open();
    await b.run(300);
    final keys = b.host.plan!.controls;
    await tester.tapAt(Offset(keys.right - 4, keys.top - 3));
    await b.run(200);
    expect(b.controller.stage.name, 'immersive');
    expect(b.playback.calls.where((c) => c.startsWith('seekTo')), isEmpty);
    await b.close();
  });

  testWidgets('Focus to the open lyrics leaves nothing of the ink behind', (tester) async {
    final b = await pumpInkFocus(tester, playing: false);
    await b.open();
    b.controller.expandStage();
    await b.run(2000);
    expect(b.stage.running, isFalse);
    final after = await b.picture();
    b.controller.stepBackStage();
    await b.run(1500);
    b.controller.expandStage();
    await b.run(2000);
    final plain = await b.picture();
    var off = 0;
    for (var i = 0; i < plain.length; i++) {
      off += (plain[i] - after[i]).abs();
    }
    // (a cover left standing there is far more; the background moves a little)
    expect(off / plain.length, lessThan(4));
    await b.close();
  });

  testWidgets('The cover: one tap leaves, two only ever like', (tester) async {
    final b = await pumpInkFocus(tester);
    await b.open();
    await b.run(600);
    Future<void> twice() async {
      await tester.tapAt(_onCover(b));
      await tester.pump(const Duration(milliseconds: 80));
      await tester.tapAt(_onCover(b));
      await b.run(300);
    }

    await twice();
    expect(b.playback.calls.where((c) => c == 'toggleFavorite'), hasLength(1));
    expect(b.playback.state.current!.isStarred, isTrue);
    expect(b.controller.stage.name, 'immersive');
    await b.run(1000);
    await twice();
    expect(b.playback.calls.where((c) => c == 'toggleFavorite'), hasLength(1), reason: 'never unlikes');

    await b.run(1000);
    await tester.tapAt(_onCover(b));
    await b.run(1600);
    expect(b.stage.progress, 0);
    await b.close();
  });

  for (final (name, size, padding) in const [
    ('phone', Size(406, 849), EdgeInsets.only(top: 38, bottom: 28)),
    ('tablet', Size(800, 1280), EdgeInsets.only(top: 30, bottom: 28)),
  ]) {
    testWidgets('A tap on the picture\'s foot, just over the lyrics, stays in Focus: $name', (tester) async {
      final b = await pumpInkFocus(tester, size: size, padding: padding, positionMs: 13000);
      await b.open();
      await b.run(600);
      expect(_keysAlpha(tester), 0);
      final app = b.stage.coverTap;
      final picture = b.stage.cover;
      expect(app, b.host.plan!.focusCover);
      // under the app's own cover, on the picture drawn over it, clear of the first line's reach
      final at = Offset(size.width / 2, (app.bottom + picture.bottom) / 2);
      expect(picture.contains(at), isTrue);
      expect(at.dy, lessThan(b.stage.lyricFrame!.winTop - 24));
      await tester.tapAt(at);
      await b.run(500);
      expect(b.controller.stage.name, 'immersive');
      expect(_keysAlpha(tester), 1, reason: 'it brings the controls back, as anywhere on the ink');
      await tester.tapAt(at);
      await b.run(500);
      expect(b.controller.stage.name, 'immersive');
      await tester.tapAt(app.center);
      await b.run(500);
      expect(b.controller.stage.name, 'compact', reason: 'the cover itself still leaves');
      await b.run(1500);
      await b.close();
    });
  }

  testWidgets('No box is drawn round the cover on its way in or out', (tester) async {
    final b = await pumpInkFocus(
      tester,
      size: const Size(406, 849),
      padding: const EdgeInsets.only(top: 38, bottom: 28),
      dpr: 1,
      covers: const [0, 4],
      positionMs: 13000,
    );
    // The largest step near the moving cover's sides: along the row over it (the strip of its ground), beside its
    // foot, where the picture has run out into the ink (the strip of its outermost pixels), and across the light
    // band printed from side to side.
    Future<(double, double, double)> steps() async {
      final cover = b.stage.cover;
      final px = await b.picture();
      double light(int x, int y) {
        final i = (y * 406 + x.clamp(0, 405)) * 4;
        return .299 * px[i] + .587 * px[i + 1] + .114 * px[i + 2];
      }

      double at(double y) => [
        for (final side in [cover.left, cover.right])
          for (var x = side.round() - 9; x <= side.round() + 6; x++)
            (light(x + 3, y.round()) - light(x, y.round())).abs(),
      ].reduce(math.max);
      return (at(cover.top - 22), at(cover.bottom + 14), at(cover.top + cover.height * .7));
    }

    await b.prepared();
    b.controller.toggleFocus();
    var seen = 0;
    for (var i = 0; i < 24; i++) {
      await b.run(16, step: 16);
      final e = b.stage.progress;
      if (e < .15 || e > .5 || i.isOdd) continue;
      seen++;
      final (over, foot, _) = await steps();
      expect(over, lessThan(7.5), reason: 'over the cover, in at $e');
      expect(foot, lessThan(7.5), reason: 'beside its foot, in at $e');
    }
    expect(seen, greaterThan(3));
    await b.run(900);
    expect(b.stage.progress, 1);
    b.controller.toggleFocus();
    seen = 0;
    for (var i = 0; i < 12; i++) {
      await b.run(16, step: 16);
      final e = b.stage.progress;
      if (e < .35 || e > .5) continue;
      seen++;
      final (_, _, band) = await steps();
      expect(band, lessThan(70), reason: 'its sides, out at $e');
    }
    expect(seen, greaterThan(0));
    await b.run(900);
    await b.close();
  });

  for (final (name, size, padding) in const [
    ('phone', Size(406, 849), EdgeInsets.only(top: 38, bottom: 28)),
    ('tablet', Size(800, 1280), EdgeInsets.only(top: 30, bottom: 28)),
  ]) {
    testWidgets('On the way out no line runs into the transport coming up: $name', (tester) async {
      final b = await pumpInkFocus(tester, size: size, padding: padding, positionMs: 13000);
      await b.open();
      double transport() => tester.getRect(find.byType(TransportControls).first).top;
      // the current line's foot over the transport, from the frame its lines have cleared the transport's room
      double gap() {
        final line = b.stage.lines.firstWhere((l) => l.rel == 0);
        return transport() - (2 * line.yCenter - line.y);
      }

      final settled = gap();
      b.controller.toggleFocus();
      var seen = 0;
      for (var i = 0; i < 30 && b.stage.progress > .1; i++) {
        await b.run(16, step: 16);
        if (b.host.lyricsOwned.value <= 0) break;
        seen++;
        expect(gap(), greaterThan(settled - .5), reason: 'at ${b.stage.progress}');
      }
      expect(seen, greaterThan(3));
      await b.run(900);
      await b.close();
    });
  }

  testWidgets('Where nothing can be a favourite the single tap does not wait', (tester) async {
    final b = await pumpInkFocus(tester, canFavorite: false);
    await b.open();
    await b.run(600);
    await tester.tapAt(_onCover(b));
    await tester.pump(const Duration(milliseconds: 1));
    expect(b.controller.stage.name, 'compact');
    await b.run(2500);
    await b.close();
  });

  testWidgets('The cover on ink still opens its menu on a long press', (tester) async {
    final b = await pumpInkFocus(tester);
    await b.open();
    await b.run(600);
    final press = await tester.startGesture(_onCover(b));
    await b.run(700);
    await press.up();
    await b.run(600);
    expect(b.controller.stage.name, 'immersive');
    expect(find.byType(BottomSheet).evaluate().length + find.byType(ModalBarrier).evaluate().length, greaterThan(1));
    await b.close();
  });

  testWidgets('Without timed lyrics there are no lines, and the cover has the stage', (tester) async {
    final b = await pumpInkFocus(tester, lyrics: false, size: const Size(914, 411));
    await b.open();
    await b.run(900);
    expect(b.stage.lines, isEmpty);
    final solo = b.host.plan!.solo!;
    expect(b.stage.cover.left, closeTo(solo.cover[0], 2));
    expect(b.stage.cover.width, closeTo(solo.cover[2], 2));
    await b.close();
  });

  testWidgets('The next song: its cover comes up as the last one sinks, its lines take over', (tester) async {
    final b = await pumpInkFocus(tester, positionMs: 13000);
    await b.open();
    await b.run(600);
    b.playback.emit(b.playback.state.copyWith(index: 1, positionMs: 0));
    await b.playheadAt(0);
    var gap = 0;
    for (var i = 0; i < 90; i++) {
      await b.run(33);
      expect(b.host.coverOwned.value, 1);
      expect(b.stage.progress, 1);
      if (b.stage.lines.isEmpty) gap++;
    }
    expect(gap, lessThan(50));
    expect(b.stage.lines, isNotEmpty);
    expect(b.stage.toDiagnosticsNode().toStringDeep(), contains('art: "subsonic:t1"'));
    await b.close();
  });

  testWidgets('The next song starts at its first lines, though its playhead comes a moment after it', (tester) async {
    final b = await pumpInkFocus(tester, positionMs: 41000);
    await b.open();
    // (a line tapped just before holds the clock against the old song's late reports, not the new song's)
    final sung = b.stage.lines.firstWhere((l) => l.rel == 0);
    await tester.tapAt(Offset(b.stage.lyricFrame!.lyricX + 20, sung.yCenter));
    await b.run(66);
    b.playback.emit(b.playback.state.copyWith(index: 1));
    await b.run(100);
    await b.playheadAt(0);
    for (var i = 0; i < 20; i++) {
      await b.run(33);
      final live = b.stage.lines.where((l) => l.rel == 0);
      if (live.isNotEmpty) expect(live.first.index, lessThan(2));
    }
    await b.close();
  });

  testWidgets('A song without lyrics follows, and one with', (tester) async {
    final b = await pumpInkFocus(tester, without: const {1}, covers: const [3]);
    await b.open();
    await b.run(600);
    b.playback.emit(b.playback.state.copyWith(index: 1, positionMs: 0));
    await b.playheadAt(0);
    await b.run(2400);
    expect(b.stage.lines, isEmpty);
    b.playback.emit(b.playback.state.copyWith(index: 2, positionMs: 0));
    await b.playheadAt(0);
    await b.run(2400);
    expect(b.stage.lines, isNotEmpty);
    await b.close();
  });

  testWidgets('Pulled down, the whole picture leaves on the ink; let back, nothing changed', (tester) async {
    final b = await pumpInkFocus(tester);
    await b.open();
    await b.run(600);
    void whole() {
      expect(b.host.dismissed.value, 0);
      expect(b.host.coverOwned.value, 1);
      expect(_appCover(tester), 0);
    }

    b.controller.dragUpdate(nowPlayingDismissDistance / 2);
    await b.run(66);
    whole();
    b.controller.dragEnd(0);
    await b.run(1000);
    whole();
    b.controller.dragUpdate(nowPlayingDismissDistance + 10);
    b.controller.dragEnd(0);
    for (var i = 0; i < 60 && b.controller.isMounted; i++) {
      whole();
      expect(b.stage.progress, 1);
      await b.run(16, step: 16);
    }
    expect(b.controller.isMounted, isFalse);
    await b.run(600);
    expect(b.stage.progress, 0);
    await b.close();
  });

  testWidgets('The status bar\'s icons go by the cover under them, and by the page again outside Focus', (
    tester,
  ) async {
    SystemUiOverlayStyle? style() {
      final region = find.byKey(const ValueKey('np-ink-status-bar'));
      return region.evaluate().isEmpty ? null : tester.widget<AnnotatedRegion<SystemUiOverlayStyle>>(region).value;
    }

    for (final (colour, under) in const [(Color(0xFFF4F0E4), Brightness.light), (Color(0xFF202838), Brightness.dark)]) {
      final b = await pumpInkFocus(tester, loader: FocusCoverArtLoader(provider: (_, _) => _PlainCover(colour)));
      expect(style(), isNull);
      await b.open();
      await b.run(100);
      expect(style(), yoinStatusBarStyle(under));
      b.controller.toggleFocus();
      await b.run(1500);
      expect(style(), isNull);
      await b.close();
    }
  });

  testWidgets('A cover still on its way is never taken for the new song\'s', (tester) async {
    final gate = Completer<void>();
    final b = await pumpInkFocus(
      tester,
      loader: FocusCoverArtLoader(
        provider: (url, width) => url.endsWith('4')
            ? _PlainCover(const Color(0xFF204080), gate.future)
            : artworkImageProvider(url, cacheWidth: width),
      ),
    );
    await b.prepared();
    b.playback.emit(b.playback.state.copyWith(index: 1, positionMs: 0));
    await b.run(400);
    expect(b.stage.prepared, isFalse, reason: 'the last song\'s cover is no cover of this one');
    gate.complete();
    await b.prepared();
    await b.close();
  });

  testWidgets('A line that runs over the cover is a line there', (tester) async {
    final b = await pumpInkFocus(tester, positionMs: 13000);
    await b.open();
    await b.run(600);
    final at = _onCover(b);
    b.host.lineAt = (p) => FocusLyricTap(line: 2, startSec: 8, xDp: p.dx, yDp: p.dy, onText: true);
    await tester.tapAt(at);
    await b.run(600);
    expect(b.controller.stage, NowPlayingStage.immersive);
    expect(b.playback.calls, contains('seekTo:8000'));
    await b.close();
  });

  testWidgets('In a short window the title stays under the line being sung', (tester) async {
    double height(WidgetTester tester) =>
        tester.getRect(find.descendant(of: find.byType(FocusTitleScale), matching: find.byType(Marquee))).height;
    final b = await pumpInkFocus(tester, size: const Size(780, 360));
    final rest = height(tester);
    await b.open();
    expect(height(tester), lessThan(rest * .9));
    expect(b.host.plan!.titleInk, greaterThan(0));
    expect(tester.takeException(), isNull);
    b.controller.toggleFocus();
    await b.run(1500);
    expect(height(tester), closeTo(rest, 1e-6));
    await b.close();
  });

  testWidgets('The format tags stand about 4 s after the player opens, once', (tester) async {
    final b = await pumpInkFocus(tester);
    expect(b.host.formatShown.value, isTrue);
    await b.run(3000);
    expect(b.host.formatShown.value, isTrue);
    await b.run(1000);
    expect(b.host.formatShown.value, isFalse);
    b.playback.emit(b.playback.state.copyWith(index: 1));
    await b.run(300);
    expect(b.host.formatShown.value, isFalse);
    await b.close();
  });

  testWidgets('A screen reader keeps the controls and the app\'s own labels', (tester) async {
    final semantics = tester.ensureSemantics();
    final b = await pumpInkFocus(tester, screenReader: true, positionMs: 13000);
    await b.open();
    await b.run(5000);
    expect(_keysAlpha(tester), 1);
    expect(find.bySemanticsLabel(RegExp('Turn to Light')), findsWidgets);
    expect(find.bySemanticsLabel(RegExp('Hold on to every word')), findsWidgets);
    await b.close();
    semantics.dispose();
  });

  testWidgets('A key reached by the keyboard brings the controls back and keeps them', (tester) async {
    final b = await pumpInkFocus(tester);
    await b.open();
    await b.run(600);
    expect(_keysAlpha(tester), 0);
    FocusManager.instance.highlightStrategy = FocusHighlightStrategy.alwaysTraditional;
    addTearDown(() => FocusManager.instance.highlightStrategy = FocusHighlightStrategy.automatic);
    bool inKeys() {
      final at = FocusManager.instance.primaryFocus?.context;
      return at != null && at.findAncestorWidgetOfExactType<FocusInkControls>() != null;
    }

    for (var i = 0; i < 30 && !inKeys(); i++) {
      await tester.sendKeyEvent(LogicalKeyboardKey.tab);
      await b.run(33);
    }
    expect(inKeys(), isTrue);
    await b.run(5500);
    expect(_keysAlpha(tester), 1);
    await b.close();
  });

  testWidgets('Reduced motion: it crosses over and then stands still', (tester) async {
    final b = await pumpInkFocus(tester, reduced: true);
    await b.prepared();
    b.controller.toggleFocus();
    await b.run(700);
    expect(b.stage.progress, 1);
    expect(b.host.coverOwned.value, 1);
    expect(b.stage.lines, isNotEmpty);
    b.controller.toggleFocus();
    await b.run(900);
    expect(b.stage.progress, 0);
    expect(b.host.coverOwned.value, 0);
    await b.close();
  });

  testWidgets('In the background it stops, and picks up again', (tester) async {
    final b = await pumpInkFocus(tester);
    await b.open();
    expect(b.stage.running, isTrue);
    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.inactive);
    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.hidden);
    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.paused);
    expect(b.stage.running, isFalse);
    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.hidden);
    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.inactive);
    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.resumed);
    await b.run(100);
    expect(b.stage.running, isTrue);
    expect(b.stage.progress, 1);
    await b.close();
  });

  for (final (name, size) in [
    ('two columns', const Size(1280, 800)),
    ('short landscape', const Size(914, 411)),
    ('near square', const Size(841, 701)),
    ('tablet portrait', const Size(800, 1280)),
  ]) {
    testWidgets('$name: Focus opens on the ink and rests again', (tester) async {
      final b = await pumpInkFocus(tester, size: size, dpr: .3);
      if (name == 'two columns') expect(b.controller.frame.presentation, NowPlayingPresentation.dualPane);
      await b.open();
      expect(b.host.coverOwned.value, 1);
      expect(b.host.lyricsOwned.value, 1);
      expect(b.stage.lines, isNotEmpty);
      final column = b.host.plan!;
      expect(column.lyricLeft + column.lyricWidth, lessThanOrEqualTo(size.width + .5));
      b.controller.toggleFocus();
      await b.run(1500);
      expect(b.host.route, FocusInkRoute.app);
      expect(b.stage.running, isFalse);
      expect(tester.takeException(), isNull);
      await b.close();
    });
  }

  testWidgets('the spine in Focus: its ground follows the length of the fact it shows', (tester) async {
    final b = await pumpInkFocus(
      tester,
      size: const Size(800, 1280),
      padding: const EdgeInsets.only(top: 24, bottom: 16),
      dpr: .3,
    );
    final state = b.playback.state;
    b.playback.emit(
      state.copyWith(
        queue: [
          for (final t in state.queue)
            Track(
              id: t.id,
              title: t.title,
              artist: t.artist,
              album: t.album,
              albumId: t.albumId,
              coverArt: t.coverArt,
              durationSec: t.durationSec,
              genre: 'Instrumental hip hop',
              year: 2003,
            ),
        ],
      ),
    );
    await b.open();
    await b.run(1000);
    final first = b.host.spineInk.value;
    expect(first, greaterThan(0));
    final lengths = {first.round()};
    for (var i = 0; i < 4; i++) {
      await b.run(NowPlayingEffectTokens.spineDwellMs ~/ 2, step: 150);
      lengths.add(b.host.spineInk.value.round());
    }
    expect(lengths.length, greaterThan(1), reason: 'a shorter fact has a shorter ground: $lengths');
    expect(tester.takeException(), isNull);
    await b.close();
  });

  testWidgets('two columns without lyrics: the title and the keys stand together, with room for the facts', (
    tester,
  ) async {
    final b = await pumpInkFocus(
      tester,
      size: const Size(1280, 800),
      padding: const EdgeInsets.only(top: 24),
      dpr: .3,
      lyrics: false,
      lang: 'zh',
      playing: false,
    );
    expect(b.controller.frame.presentation, NowPlayingPresentation.dualPane);
    await b.open();
    await b.run(1000);
    expect(tester.takeException(), isNull);
    expect(b.stage.lines, isEmpty);
    await b.close();
  });
}
