// Full-window Focus on the ink (DesktopFocusInk): the way in and out of the playback bar's cover, the stand-in room, who
// shows the lyrics, the mouse, and a window being resized.
import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/desktop/desktop_focus_ink.dart';
import 'package:yoin/desktop/desktop_lyric_tools.dart';
import 'package:yoin/desktop/desktop_now_playing.dart';
import 'package:yoin/desktop/desktop_player_bar.dart';
import 'package:yoin/nowplaying/focus_ink/focus_desktop_plan.dart';
import 'package:yoin/nowplaying/focus_ink/focus_ink_host.dart';
import 'package:yoin/nowplaying/focus_ink/ink_color.dart';
import 'package:yoin/nowplaying/focus_ink/key_inks.dart';
import 'package:yoin/nowplaying/now_playing_background.dart';
import 'package:yoin/nowplaying/sing_key.dart';
import 'package:yoin/playback/now_playing_state.dart';
import 'package:yoin/platform/playback/playback_engine.dart';
import 'package:yoin/sing/sing_controller.dart';
import 'package:yoin/ui/component/cover_art.dart';

import '../sing/sing_harness.dart';
import 'desktop_focus_harness.dart';
import 'desktop_harness.dart';

void main() {
  setUpAll(loadDesktopFonts);

  group('Plan', () {
    FocusInkPlan plan(Size size, {Rect? from}) => focusDesktopPlan(
      size: size,
      top: 100,
      barTop: size.height - 80,
      titleHeight: 60,
      titleInk: 200,
      from: from,
    );

    test('should_setTheLyricsBesideTheCover_when_theWindowIsWide', () {
      for (final size in const [Size(1100, 700), Size(1440, 960), Size(1920, 1200)]) {
        final p = plan(size);
        expect(p.twoColumn, isTrue);
        expect(p.lyricLeft, closeTo(size.width * .53, .01));
        expect(p.lyricLeft + p.lyricWidth, lessThanOrEqualTo(size.width - 24));
        expect(p.title.bottom, lessThan(size.height - 80), reason: 'over the bar');
        expect(p.lyricsBottom, lessThan(size.height - 80));
        expect(p.eased(1).lyricsBottom, size.height - 40, reason: 'the bar is away');
      }
    });

    test('should_haveOneColumn_when_theWindowIsNearSquareOrUpright', () {
      for (final size in const [Size(1000, 940), Size(960, 1200)]) {
        final p = plan(size);
        expect(p.twoColumn, isFalse);
        expect(p.lyricsBottom, p.title.top);
        expect(p.focusCover.bottom, lessThan(p.title.top));
      }
    });

    test('should_growFromTheMiddleOfItsPlace_when_nothingSaysWhereTheCoverIs', () {
      final p = plan(const Size(1440, 960));
      expect(p.restCover.center, p.focusCover.center);
      final bar = const Rect.fromLTWH(1300, 890, 56, 56);
      expect(plan(const Size(1440, 960), from: bar).restCover, bar);
    });
  });

  testWidgets('should_growOutOfTheBarsCoverAndBackIntoIt_when_focusOpensAndCloses', (tester) async {
    final b = await pumpDesktopFocus(tester);
    await b.prepared();
    b.controls.focusOpen = true;
    await tester.pump();
    final cover = tester.getRect(
      find.descendant(of: find.byKey(const ValueKey('desktop-bar-cover')), matching: find.byType(CoverArt)),
    );
    expect(b.host.plan!.restCover.topLeft, within(distance: .5, from: cover.topLeft));
    expect(b.host.plan!.restCover.width, closeTo(cover.width, .5));
    var last = 0.0;
    for (var i = 0; i < 50; i++) {
      await b.run(33);
      expect(b.host.stage.value, greaterThanOrEqualTo(last));
      last = b.host.stage.value;
      expect(find.byType(NowPlayingBackground), findsNothing, reason: 'no stand-in: the ink was at hand');
    }
    expect(last, 1);
    expect(b.host.route, FocusInkRoute.ink);
    b.controls.focusOpen = false;
    for (var i = 0; i < 60; i++) {
      await b.run(33);
      expect(b.host.stage.value, lessThanOrEqualTo(last));
      last = b.host.stage.value;
      expect(
        find.byType(DesktopFocus),
        last > 0 || b.host.drive.focus.value > .001 ? findsOneWidget : findsNothing,
        reason: 'kept as long as the ink shows',
      );
    }
    expect(last, 0);
    expect(find.byType(DesktopFocus), findsNothing);
    await b.close();
  });

  testWidgets('should_standOnTheRoomThenTakeOver_when_theInkComesLate', (tester) async {
    final b = await pumpDesktopFocus(tester);
    b.controls.focusOpen = true;
    // (no time for the cover's reading yet)
    for (var i = 0; i < 40; i++) {
      await tester.pump(const Duration(milliseconds: 33));
    }
    expect(b.stage.prepared, isFalse, reason: 'the cover is read off the test clock');
    expect(find.byType(NowPlayingBackground), findsOneWidget);
    expect(b.host.route, FocusInkRoute.app);
    await b.until(() => b.host.stage.value >= 1, what: 'the ink takes over');
    await b.run(100);
    expect(find.byType(NowPlayingBackground), findsNothing);
    expect(b.host.route, FocusInkRoute.ink);
    await b.close();
  });

  testWidgets('should_handTheLyricsToTheListAndBack_when_theWheelReadsOn', (tester) async {
    final b = await pumpDesktopFocus(tester, positionMs: 21000);
    await b.open();
    expect(b.host.listShown.value, 0);
    final column = Offset(b.host.plan!.lyricLeft + 60, 400);
    final mouse = TestPointer(1, PointerDeviceKind.mouse);
    await tester.sendEventToBinding(mouse.hover(column));
    await tester.sendEventToBinding(mouse.scroll(const Offset(0, 120)));
    await b.run(600);
    final session = tester.widget<DesktopFocus>(find.byType(DesktopFocus)).lyricTools;
    expect(session.follow.value, isFalse);
    expect(b.host.listShown.value, greaterThan(.95));
    // Back by itself, four seconds after the last turn of the wheel.
    await b.run(6200, step: 100);
    expect(session.follow.value, isTrue);
    expect(b.host.listShown.value, lessThan(.05));
    await b.close();
  });

  testWidgets('should_useTheList_while_pickingLines_or_withATranslation', (tester) async {
    final b = await pumpDesktopFocus(tester, positionMs: 21000);
    await b.open();
    final session = tester.widget<DesktopFocus>(find.byType(DesktopFocus)).lyricTools;
    session.tools.select();
    await b.run(600);
    expect(session.selecting, isTrue);
    expect(b.host.listShown.value, greaterThan(.95));
    // Esc: out of picking first, then out of Focus.
    await tester.sendKeyEvent(LogicalKeyboardKey.escape);
    await b.run(1300);
    expect(session.selecting, isFalse);
    expect(b.controls.focusOpen, isTrue);
    expect(b.host.listShown.value, lessThan(.05));
    session.tools.actions.onTranslate();
    await b.run(800);
    expect(b.host.listShown.value, greaterThan(.95));
    expect(find.text('海上升起雾气，第 5 句'), findsOneWidget);
    session.tools.actions.onTranslate();
    await b.run(1300);
    expect(b.host.listShown.value, lessThan(.05));
    await tester.sendKeyEvent(LogicalKeyboardKey.escape);
    await b.run(100);
    expect(b.controls.focusOpen, isFalse);
    await b.run(1500);
    await b.close();
  });

  testWidgets('should_seekToTheLine_when_clicked_and_standOut_when_hovered', (tester) async {
    final b = await pumpDesktopFocus(tester, positionMs: 21000);
    await b.open();
    await b.run(400);
    final x = b.host.plan!.lyricLeft + 40;
    double? y;
    for (var at = 100.0; at < 650 && y == null; at += 4) {
      if (b.host.lineAt!(Offset(x, at))?.line == 7) y = at;
    }
    expect(y, isNotNull);
    final mouse = await tester.createGesture(kind: PointerDeviceKind.mouse);
    await mouse.addPointer(location: Offset(x, y! + 2));
    await mouse.moveTo(Offset(x, y));
    await b.run(100);
    expect(b.host.hoverLine, 7);
    await mouse.moveTo(const Offset(30, 30));
    await b.run(100);
    expect(b.host.hoverLine, isNull);
    await tester.tapAt(Offset(x, y), kind: PointerDeviceKind.mouse);
    await b.run(500);
    expect(b.app.player.calls, contains('seekTo:28000'));
    await b.close();
  });

  testWidgets('should_drawForTheNewSizeAtOnce_when_theWindowIsResized', (tester) async {
    final b = await pumpDesktopFocus(tester, positionMs: 21000);
    await b.open();
    for (final size in const [Size(1300, 820), Size(1360, 860), Size(1000, 940), Size(1200, 700)]) {
      await b.resize(size);
      expect(b.stage.drawnSize, size, reason: 'the very frame that shows the new size');
      expect(b.host.stage.value, 1);
      expect(tester.getSize(find.byType(DesktopFocusInk)), size);
      expect(find.byType(NowPlayingBackground), findsNothing);
    }
    await b.run(800);
    expect(b.host.plan!.twoColumn, isTrue);
    expect(b.host.plan!.restCover.bottom, closeTo(tester.getRect(find.byType(DesktopPlayerBar)).bottom - 8, 2));
    await b.close();
  });

  testWidgets('should_leaveNothingBehind_when_thePlayerIsEmptied', (tester) async {
    final b = await pumpDesktopFocus(tester);
    await b.open();
    final host = b.host;
    final exit = find.byTooltip('Exit Focus');
    expect(exit, findsOneWidget);
    b.app.player.emit(NowPlayingState.idle);
    await b.run(1500);
    expect(host.stage.value, 0);
    b.controls.focusOpen = false;
    await b.run(1500);
    expect(exit, findsNothing);
    expect(find.byType(DesktopFocus), findsNothing);
    await b.close();
  });

  testWidgets('should_goStraightThere_when_motionIsReduced', (tester) async {
    final b = await pumpDesktopFocus(tester, reduced: true);
    await b.prepared();
    b.controls.focusOpen = true;
    await b.run(500);
    expect(b.host.stage.value, 1);
    b.controls.focusOpen = false;
    await b.run(500);
    expect(find.byType(DesktopFocus), findsNothing);
    await b.close();
  });

  testWidgets('should_inkTheVocalLevel_when_singIsOnOverTheInk', (tester) async {
    final engine = SingFakeEngine();
    final b = await pumpDesktopFocus(tester, brightness: Brightness.light, engine: engine);
    await b.open();
    await b.app.container.read(singControllerProvider.notifier).enter();
    engine.says(SingPhase.on);
    await b.run(700);
    final keys = b.host.look.value!.keys;
    Color colour(Rgb c) => Color.from(alpha: 1, red: c[0], green: c[1], blue: c[2]);
    final painter = tester
        .widgetList<CustomPaint>(
          find.descendant(of: find.byType(DesktopFocusLyricTools), matching: find.byType(CustomPaint)),
        )
        .map((p) => p.painter)
        .whereType<SingKeyPainter>()
        .single;
    expect(painter.open, 1);
    expect(painter.track, isSameColorAs(colour(focusKeyTrack(keys)), threshold: .01));
    expect(painter.onTrack, isSameColorAs(colour(keys.quiet.glyph), threshold: .01));
    expect(painter.fill, isSameColorAs(colour(keys.strong.fill), threshold: .01));
    expect(painter.onFill, isSameColorAs(colour(keys.strong.glyph), threshold: .01));
    await b.shoot('focus_ink_sing', dpr: 1);
    await b.close();
  });
}
