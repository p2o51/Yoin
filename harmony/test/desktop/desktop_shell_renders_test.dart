// Renders of the HarmonyOS desktop shell (Android DesktopShellRenders): Home, the album page with its
// scrapbook open on a clicked song, the Lyrics / About / Note panel, and Focus, at 1280 × 800 and
// 1440 × 900, light and dark, with the app's fonts; the playback bar on its own (bar-*), and at 960 × 640
// (the volume slider steps out) and 1280 × 800 in list loop and in shuffle (bar-only-*). Off by default:
//
//   flutter test test/desktop/desktop_shell_renders_test.dart \
//     --dart-define=YOIN_SCREENSHOT_DIR=/some/dir [--dart-define=YOIN_CJK_FONT_DIR=~/Library/Fonts]
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/desktop/desktop_now_playing.dart';
import 'package:yoin/desktop/desktop_player_bar.dart';
import 'package:yoin/desktop/desktop_shell_host.dart';
import 'package:yoin/detail/detail_routes.dart';
import 'package:yoin/playback/play_mode.dart';
import 'package:yoin/playback/playhead.dart';

import 'desktop_focus_harness.dart';
import 'desktop_harness.dart';

void main() {
  setUpAll(loadDesktopFonts);

  // A minute and nine seconds in (Spotify's reference frame), held, so the wave and the times read.
  Future<void> seekForRender(WidgetTester tester, DesktopApp app) async {
    app.container
        .read(playheadProvider.notifier)
        .update(Playhead(positionMs: 69000, sampledAtMs: DateTime.now().millisecondsSinceEpoch, durationMs: 200000));
    await desktopFrames(tester, 10);
  }

  DesktopShellControls controls(WidgetTester tester) =>
      tester.widget<DesktopShellHost>(find.byType(DesktopShellHost)).controls;

  for (final size in const [Size(1280, 800), Size(1440, 900)]) {
    for (final brightness in Brightness.values) {
      for (final lang in const ['en', 'zh']) {
        // Chinese at one size and one theme (the copy check); English everywhere.
        if (lang == 'zh' && (size.width != 1280 || brightness != Brightness.dark)) continue;
        final tag = '${size.width.toInt()}x${size.height.toInt()}-${brightness.name}-$lang';

        testWidgets('desktop shell $tag', skip: desktopScreenshotDir.isEmpty, (tester) async {
          final app = await pumpDesktopApp(tester, size: size, brightness: brightness, lang: lang, frames: 80);
          await seekForRender(tester, app);
          await captureDesktop(tester, app.boundary, 'home-$tag');
          await captureDesktopPart(tester, app.boundary, find.byType(DesktopPlayerBar), 'bar-$tag');

          // The right panel on its three pages.
          controls(tester).openPanel();
          await desktopFrames(tester, 40);
          await captureDesktop(tester, app.boundary, 'panel-lyrics-$tag');
          controls(tester).writeNote();
          await desktopFrames(tester, 30);
          await captureDesktop(tester, app.boundary, 'panel-note-$tag');
          controls(tester).panelOpen = false;
          await desktopFrames(tester, 30);

          // The album page, then a song clicked: the scrapbook opens beside the list.
          fire(DetailRoutes.openAlbum(desktopNavigatorContext(), desktopAlbum().id));
          await desktopFrames(tester, 60);
          await captureDesktop(tester, app.boundary, 'album-$tag');
          await tester.tap(find.text('Satellites').first);
          await desktopFrames(tester, 60);
          await captureDesktop(tester, app.boundary, 'album-scrapbook-$tag');

          // Focus over everything; the bar fades once the pointer has rested 4 s.
          controls(tester).focusOpen = true;
          await desktopFrames(tester, 40);
          await captureDesktop(tester, app.boundary, 'focus-$tag');
          await desktopFrames(tester, 160);
          await captureDesktop(tester, app.boundary, 'focus-idle-$tag');
          await finishDesktopApp(tester, app);
        });
      }
    }
  }

  // Focus on the ink: on the way in and out, open, with the bar away, reading on, with translations, picking lines, and
  // without lyrics.
  for (final size in const [Size(1100, 700), Size(1440, 960), Size(1920, 1200), Size(1000, 940)]) {
    for (final brightness in Brightness.values) {
      final tag = '${size.width.toInt()}x${size.height.toInt()}-${brightness.name}';
      testWidgets('ink focus $tag', skip: desktopScreenshotDir.isEmpty, (tester) async {
        final b = await pumpDesktopFocus(
          tester,
          size: size,
          brightness: brightness,
          positionMs: 21000,
        );
        await b.prepared();
        b.controls.focusOpen = true;
        await b.run(260);
        await captureDesktop(tester, b.app.boundary, 'ink-$tag-in');
        await b.run(1300);
        await b.shoot('ink-$tag');
        await b.run(5000, step: 100);
        await b.shoot('ink-$tag-idle');
        final session = tester.widget<DesktopFocus>(find.byType(DesktopFocus)).lyricTools;
        session.follow.value = false;
        await b.run(600);
        await b.shoot('ink-$tag-read');
        session.follow.value = true;
        await b.run(1200);
        session.tools.actions.onTranslate();
        await b.run(900);
        await b.shoot('ink-$tag-translated');
        session.tools.actions.onTranslate();
        await b.run(1200);
        b.controls.focusOpen = false;
        await b.run(200);
        await captureDesktop(tester, b.app.boundary, 'ink-$tag-out');
        await b.run(1500);
        await b.close();
      });
      testWidgets('ink focus without lyrics $tag', skip: desktopScreenshotDir.isEmpty, (tester) async {
        final b = await pumpDesktopFocus(tester, size: size, brightness: brightness, none: true);
        await b.open();
        await b.shoot('ink-$tag-alone');
        await b.close();
      });
    }
  }

  // The bar alone in every play mode (YOI-153: shuffle and repeat, each primary with the dot under it while on),
  // at the narrowest shell (no volume slider) and at 1280.
  for (final size in const [Size(960, 640), Size(1280, 800)]) {
    for (final brightness in Brightness.values) {
      final tag = '${size.width.toInt()}x${size.height.toInt()}-${brightness.name}';
      testWidgets('desktop bar $tag', skip: desktopScreenshotDir.isEmpty, (tester) async {
        final app = await pumpDesktopApp(tester, size: size, brightness: brightness, frames: 80);
        await seekForRender(tester, app);
        final bar = find.byType(DesktopPlayerBar);
        await captureDesktopPart(tester, app.boundary, bar, 'bar-only-$tag-loop');
        for (final mode in PlayMode.values) {
          fire(app.player.setMode(mode));
          await desktopFrames(tester, 40);
          await captureDesktopPart(tester, app.boundary, bar, 'bar-only-$tag-${mode.name}');
        }
        await finishDesktopApp(tester, app);
      });
    }
  }
}
