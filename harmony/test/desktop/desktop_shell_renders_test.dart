// Renders of the HarmonyOS desktop shell (Android DesktopShellRenders): Home, the album page with its
// scrapbook open on a clicked song, the Lyrics / About / Note panel, and Focus, at 1280 × 800 and
// 1440 × 900, light and dark, with the app's fonts. Off by default:
//
//   flutter test test/desktop/desktop_shell_renders_test.dart \
//     --dart-define=YOIN_SCREENSHOT_DIR=/some/dir [--dart-define=YOIN_CJK_FONT_DIR=~/Library/Fonts]
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/desktop/desktop_shell_host.dart';
import 'package:yoin/detail/detail_routes.dart';

import 'desktop_harness.dart';

void main() {
  setUpAll(loadDesktopFonts);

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
          await captureDesktop(tester, app.boundary, 'home-$tag');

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
}
