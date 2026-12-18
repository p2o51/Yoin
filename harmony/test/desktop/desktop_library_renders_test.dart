// Renders of the Library panel (YOI-93, the Mac's yoi93-boards-v2) at 1280 × 800 in Chinese: the rail (Home in
// two columns), the open panel at 320 and 480 (Home in one column), the full-screen Library, the panel's search,
// and 320 in the dark. Off by default:
//
//   flutter test test/desktop/desktop_library_renders_test.dart \
//     --dart-define=YOIN_SCREENSHOT_DIR=/some/dir [--dart-define=YOIN_CJK_FONT_DIR=~/Library/Fonts]
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/desktop/desktop_shell_host.dart';

import 'desktop_harness.dart';

void main() {
  setUpAll(loadDesktopFonts);

  DesktopShellControls controls(WidgetTester tester) =>
      tester.widget<DesktopShellHost>(find.byType(DesktopShellHost)).controls;

  Future<void> width(WidgetTester tester, double w) async {
    controls(tester)
      ..dragLibrary(w)
      ..endLibraryDrag();
    await desktopFrames(tester, 40);
  }

  testWidgets('library panel boards', skip: desktopScreenshotDir.isEmpty, (tester) async {
    final app = await pumpDesktopApp(tester, brightness: Brightness.light, lang: 'zh', playing: false, frames: 80);
    await captureDesktop(tester, app.boundary, 'yoi93h-1-collapsed');
    await width(tester, 320);
    await captureDesktop(tester, app.boundary, 'yoi93h-2-320');
    await width(tester, 480);
    await captureDesktop(tester, app.boundary, 'yoi93h-3-480');
    await width(tester, 320);
    await tester.tap(find.byKey(const ValueKey('desktop-library-full-screen')));
    await desktopFrames(tester, 60);
    await captureDesktop(tester, app.boundary, 'yoi93h-4-full-screen');
    await tester.tap(find.byKey(const ValueKey('desktop-library-exit-full-screen')));
    await desktopFrames(tester, 40);
    await tester.tap(find.byKey(const ValueKey('desktop-library-search')));
    await desktopFrames(tester, 10);
    await tester.enterText(find.byKey(const ValueKey('desktop-library-search-field')), 'Playlist');
    await desktopFrames(tester, 20);
    await captureDesktop(tester, app.boundary, 'yoi93h-5-search');
    await finishDesktopApp(tester, app);
  });

  testWidgets('library panel board dark', skip: desktopScreenshotDir.isEmpty, (tester) async {
    final app = await pumpDesktopApp(tester, brightness: Brightness.dark, lang: 'zh', playing: false, frames: 80);
    await width(tester, 320);
    await captureDesktop(tester, app.boundary, 'yoi93h-6-dark-320');
    await finishDesktopApp(tester, app);
  });
}
