// Sing's states as pictures, for review: --dart-define=YOIN_SCREENSHOT_DIR=<dir> (skipped without it).
import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/desktop/desktop_shell_host.dart';
import 'package:yoin/nowplaying/sing_key.dart';
import 'package:yoin/platform/playback/playback_engine.dart';
import 'package:yoin/sing/sing_controller.dart';

import '../desktop/desktop_harness.dart';
import 'sing_harness.dart';

void main() {
  setUpAll(loadDesktopFonts);
  final skip = desktopScreenshotDir.isEmpty;

  for (final (name, size, brightness, lang) in [
    ('phone_light', const Size(412, 892), Brightness.light, 'en'),
    ('phone_dark', const Size(360, 780), Brightness.dark, 'zh'),
    ('tablet_light', const Size(1280, 800), Brightness.light, 'en'),
    ('landscape_dark', const Size(844, 390), Brightness.dark, 'en'),
  ]) {
    testWidgets('render $name', skip: skip, (tester) async {
      final app = await pumpSingPlayer(tester, size: size, brightness: brightness, lang: lang);
      Future<void> shot(String state) => singShot(tester, app.boundary, '${name}_$state');
      await shot('1_off');
      await tester.tap(find.byKey(const ValueKey('sing-key')));
      await singFrames(tester, 700);
      await shot('2_preparing');
      app.engine.says(SingPhase.on);
      await singFrames(tester, 240);
      await shot('3_opening');
      await singFrames(tester);
      await shot('4_on');
      final sing = app.container.read(singControllerProvider.notifier);
      sing.setPosition(0.75);
      await singFrames(tester);
      await shot('5_on_high');
      sing.setPosition(0.1);
      await singFrames(tester);
      await shot('6_on_low');
      sing.setPosition(0.5);
      await app.stepBack();
      await shot('7_column_on');
      app.overlay.expandStage();
      await singFrames(tester);
      sing.exit();
      await singFrames(tester);
      await tester.tap(find.byKey(const ValueKey('sing-key')));
      await singFrames(tester, 300);
      app.engine.fails();
      await singFrames(tester, 128);
      await shot('8_failed');
      await singFrames(tester);
      if (size.width < 500) {
        await app.stepBack();
        sing.enter();
        await singFrames(tester, 700);
        await shot('9_column_preparing');
        app.engine.says(SingPhase.on);
        await singFrames(tester);
        await tester.longPress(find.byKey(const ValueKey('np-stage-cover')));
        await singFrames(tester);
        await shot('10_menu');
      }
    });
  }

  for (final (name, focus, brightness, lyrics) in [
    ('pc_panel_dark', false, Brightness.dark, true),
    ('pc_panel_light', false, Brightness.light, true),
    ('pc_focus_dark', true, Brightness.dark, true),
    ('pc_nolyrics_light', false, Brightness.light, false),
  ]) {
    testWidgets('render $name', skip: skip, (tester) async {
      final engine = SingFakeEngine();
      final app = await pumpDesktopApp(
        tester,
        engine: engine,
        brightness: brightness,
        lyrics: lyrics ? null : const {'t4': null},
      );
      final controls = tester.widget<DesktopShellHost>(find.byType(DesktopShellHost)).controls..openPanel();
      controls.focusOpen = focus;
      await desktopFrames(tester, 40);
      final mouse = await tester.createGesture(kind: PointerDeviceKind.mouse);
      final key = find.byType(SingKey).hitTestable();
      await mouse.addPointer(location: const Offset(640, 300));
      await mouse.moveTo(const Offset(641, 300));
      await desktopFrames(tester, 20);
      Future<void> shot(String state) => captureDesktop(tester, app.boundary, '${name}_$state');
      await shot('1_off');
      await mouse.moveTo(tester.getCenter(key));
      await desktopFrames(tester, 40);
      await shot('2_tip');
      await mouse.down(tester.getCenter(key));
      await mouse.up();
      await desktopFrames(tester, 20);
      await shot('3_preparing');
      engine.says(SingPhase.on);
      await desktopFrames(tester, 40);
      await shot('4_on');
      app.container.read(singControllerProvider.notifier).setPosition(0.8);
      await desktopFrames(tester, 20);
      await shot('5_on_high');
      await mouse.removePointer();
      await finishDesktopApp(tester, app);
    });
  }
}
