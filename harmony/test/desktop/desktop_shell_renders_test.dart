// Renders of the HarmonyOS desktop shell (Android DesktopShellRenders): Home, the album page with its
// scrapbook open on a clicked song, the Lyrics / About / Note panel, and Focus, at 1280 × 800 and
// 1440 × 900, light and dark, with the app's fonts; the playback bar on its own (bar-*), also at the
// narrowest shell, 960 × 640, where the volume slider steps out. Off by default:
//
//   flutter test test/desktop/desktop_shell_renders_test.dart \
//     --dart-define=YOIN_SCREENSHOT_DIR=/some/dir [--dart-define=YOIN_CJK_FONT_DIR=~/Library/Fonts]
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/desktop/desktop_player_bar.dart';
import 'package:yoin/desktop/desktop_shell_host.dart';
import 'package:yoin/detail/detail_routes.dart';
import 'package:yoin/playback/playhead.dart';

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

  for (final brightness in Brightness.values) {
    testWidgets('desktop bar 960x640-${brightness.name}', skip: desktopScreenshotDir.isEmpty, (tester) async {
      final app = await pumpDesktopApp(tester, size: const Size(960, 640), brightness: brightness, frames: 80);
      await seekForRender(tester, app);
      await captureDesktopPart(tester, app.boundary, find.byType(DesktopPlayerBar), 'bar-960x640-${brightness.name}');
      await finishDesktopApp(tester, app);
    });
  }
}
