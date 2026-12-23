// Sing in the desktop shell: its key in the panel's pill and in Focus's, and alone where the song has no lyrics.
import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/desktop/desktop_lyric_tools.dart';
import 'package:yoin/desktop/desktop_shell_host.dart';
import 'package:yoin/nowplaying/sing_key.dart';
import 'package:yoin/platform/playback/playback_engine.dart';

import '../desktop/desktop_harness.dart';
import 'sing_harness.dart';

final _pill = find.byType(DesktopLyricToolPill);
Finder _in(Finder where, Finder what) => find.descendant(of: where, matching: what);
final _search = find.byKey(const ValueKey('lyrics-tool-search'));

void main() {
  Future<(DesktopApp, SingFakeEngine)> pump(
    WidgetTester tester, {
    bool supported = true,
    bool focus = false,
    bool lyrics = true,
  }) async {
    final engine = SingFakeEngine(supported: supported);
    final app = await pumpDesktopApp(tester, engine: engine, lyrics: lyrics ? null : const {'t4': null});
    final controls = tester.widget<DesktopShellHost>(find.byType(DesktopShellHost)).controls..openPanel();
    if (focus) controls.focusOpen = true;
    await desktopFrames(tester, 40);
    return (app, engine);
  }

  Finder pill({required bool focus}) => _in(
    find.byType(focus ? DesktopFocusLyricTools : DesktopPanelLyricTools),
    _pill,
  );

  for (final focus in [false, true]) {
    testWidgets('should_leadThePillAndOpen_when_the${focus ? 'FocusRoom' : 'Panel'}IsUp', (tester) async {
      final (app, engine) = await pump(tester, focus: focus);
      final here = pill(focus: focus);
      final key = _in(here, find.byType(SingKey));
      final side = focus ? 40.0 : 36.0;
      expect(tester.getSize(key), Size(side, side));
      expect(tester.getTopLeft(key).dx, lessThan(tester.getTopLeft(_in(here, _search)).dx));
      final mouse = await tester.createGesture(kind: PointerDeviceKind.mouse);
      await mouse.addPointer(location: tester.getCenter(key) - const Offset(0, 1));
      await mouse.moveTo(tester.getCenter(key));
      await desktopFrames(tester, 20);
      await mouse.down(tester.getCenter(key));
      await mouse.up();
      await desktopFrames(tester, 4);
      expect(engine.asked, ['on 0.120']);
      engine.says(SingPhase.on);
      await desktopFrames(tester, 40);
      expect(tester.getSize(key).width, closeTo(side * 124 / 52, 0.5));
      // The mouse sets the level where it presses.
      final box = tester.getRect(key);
      await mouse.moveTo(box.centerLeft + Offset(box.width * 0.8, 0));
      await mouse.down(box.centerLeft + Offset(box.width * 0.8, 0));
      await mouse.up();
      await desktopFrames(tester, 4);
      expect(singOf(app.container).position, closeTo(0.8, 0.02));
      // Its microphone turns it off.
      await mouse.moveTo(box.centerLeft + const Offset(12, 0));
      await mouse.down(box.centerLeft + const Offset(12, 0));
      await mouse.up();
      await desktopFrames(tester, 30);
      expect(singOf(app.container).enabled, isFalse);
      expect(tester.getSize(key).width, closeTo(side, 0.5));
      await mouse.removePointer();
      await finishDesktopApp(tester, app);
    });
  }

  testWidgets('should_stayRedForAMoment_when_itFails', (tester) async {
    final (app, engine) = await pump(tester);
    final key = _in(pill(focus: false), find.byType(SingKey));
    double red() => tester
        .widgetList<CustomPaint>(_in(key, find.byType(CustomPaint)))
        .map((p) => p.painter)
        .whereType<SingKeyPainter>()
        .single
        .error;
    engine.fails();
    await desktopFrames(tester, 30);
    expect(red(), greaterThan(0.9), reason: 'a second later');
    await desktopFrames(tester, 60);
    expect(red(), lessThan(0.05));
    await tester.pump(const Duration(seconds: 6));
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_leaveThePillAsItWas_when_theDeviceCant', (tester) async {
    final (app, _) = await pump(tester, supported: false);
    final here = pill(focus: false);
    expect(_in(here, find.byType(SingKey)), findsNothing);
    expect(tester.getTopLeft(_in(here, _search)).dx - tester.getTopLeft(here).dx, 4);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_keepOnlySing_when_theSongHasNoLyrics', (tester) async {
    final (app, _) = await pump(tester, lyrics: false);
    final here = pill(focus: false);
    expect(tester.getSize(here), const Size(44, 44));
    expect(_in(here, find.byType(SingKey)).hitTestable(), findsOneWidget);
    expect(_in(here, _search).hitTestable(), findsNothing);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_leaveNoPill_when_noLyricsAndNoSing', (tester) async {
    final (app, _) = await pump(tester, lyrics: false, supported: false);
    expect(_in(pill(focus: false), _search).hitTestable(), findsNothing);
    await finishDesktopApp(tester, app);
  });
}
