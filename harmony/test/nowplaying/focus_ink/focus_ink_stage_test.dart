// Focus on its ink stage in the player: who paints what, the way in and out, its taps, its songs.
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/nowplaying/focus_ink/focus_ink_host.dart';
import 'package:yoin/nowplaying/focus_ink/focus_ink_tint.dart';
import 'package:yoin/nowplaying/overlay_controller.dart';
import 'package:yoin/nowplaying/transport.dart';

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

  testWidgets('Pulled down, the ink gives way to the app\'s own cover', (tester) async {
    final b = await pumpInkFocus(tester);
    await b.open();
    await b.run(600);
    b.controller.dragDy.snapTo(nowPlayingDismissDistance / 3);
    await b.run(66);
    expect(b.host.dismissed.value, greaterThan(0));
    expect(b.host.coverOwned.value, inExclusiveRange(0, 1));
    expect(_appCover(tester), closeTo(1 - b.host.coverOwned.value, 1e-9));
    b.controller.dragDy.snapTo(0);
    await b.run(1000);
    expect(b.host.coverOwned.value, 1);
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
}
