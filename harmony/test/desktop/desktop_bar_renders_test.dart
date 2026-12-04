// Renders of the playback bar v3e (as Android's DesktopPlayerBarUiTest PNGs and the Mac's BottomBarUiTest):
// idle playing and paused, the long-press at 8.6, the pointer over the clear button, the cleared song's Undo,
// the panel open, an unrated song — light and dark, at 1280 and 1000 wide; and Home's Activities with the
// newest card in the wide slot. Off by default:
//
//   flutter test test/desktop/desktop_bar_renders_test.dart \
//     --dart-define=YOIN_SCREENSHOT_DIR=/some/dir [--dart-define=YOIN_CJK_FONT_DIR=~/Library/Fonts]
import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/desktop/desktop_rate_hold.dart';
import 'package:yoin/nowplaying/now_playing_view_model.dart';
import 'package:yoin/playback/playhead.dart';
import 'package:yoin/theme/tokens.dart';

import 'desktop_harness.dart';

void main() {
  setUpAll(loadDesktopFonts);

  Future<void> seek(WidgetTester tester, DesktopApp app) async {
    app.container
        .read(playheadProvider.notifier)
        .update(Playhead(positionMs: 36000, sampledAtMs: DateTime.now().millisecondsSinceEpoch, durationMs: 247000));
    await desktopFrames(tester, 10);
  }

  Offset heartAt(WidgetTester tester, double x, double y) =>
      tester.getRect(find.byKey(const ValueKey('desktop-heart'))).topLeft + Offset(x, y);

  Future<TestGesture> hold(WidgetTester tester) async {
    final gesture = await tester.startGesture(
      tester.getCenter(find.byKey(const ValueKey('desktop-heart'))),
      kind: PointerDeviceKind.mouse,
      buttons: kPrimaryMouseButton,
    );
    await tester.pump(const Duration(milliseconds: DesktopShellTokens.rateHoldMs + 40));
    return gesture;
  }

  Future<void> moveTo(WidgetTester tester, TestGesture gesture, Offset to) async {
    for (var i = 0; i < 6; i++) {
      await gesture.moveTo(to + Offset(0, (5 - i) * 4.0));
      await tester.pump(const Duration(milliseconds: 16));
    }
    await desktopFrames(tester, 40);
  }

  for (final size in const [Size(1280, 800), Size(1000, 700)]) {
    for (final brightness in Brightness.values) {
      final tag = '${brightness.name}-${size.width.toInt()}';
      testWidgets('bar v3e $tag', skip: desktopScreenshotDir.isEmpty, (tester) async {
        final app = await pumpDesktopApp(tester, size: size, brightness: brightness, frames: 80);
        await seek(tester, app);
        final vm = app.container.read(nowPlayingViewModelProvider.notifier);
        await vm.commitRating(9.2);
        await desktopFrames(tester, 20);
        await captureDesktopBottom(tester, app.boundary, 'bar-v3e-idle-playing-unliked-$tag');
        // Liked (the other platforms' shots): the heart on its vivid ground.
        await tester.tap(find.byKey(const ValueKey('desktop-heart')));
        await desktopFrames(tester, 30);
        await captureDesktopBottom(tester, app.boundary, 'bar-v3e-idle-playing-$tag');

        // Long-press, then up into the bar at 8.6 (16 right of the heart's centre, the prototype's demo).
        var gesture = await hold(tester);
        await moveTo(
          tester,
          gesture,
          heartAt(tester, 30, DesktopRateGeometry.barBottom - 0.862 * DesktopShellTokens.rateBarHeight),
        );
        await captureDesktopBottom(tester, app.boundary, 'bar-v3e-long-press-rate-8.6-$tag');
        // On the ring: the clear button, hot.
        await moveTo(tester, gesture, tester.getCenter(find.byKey(const ValueKey('desktop-bar-ring'))));
        await captureDesktopBottom(tester, app.boundary, 'bar-v3e-pointer-over-clear-$tag');
        // Off both: cancel.
        await moveTo(tester, gesture, heartAt(tester, -300, -80));
        await gesture.up();
        await desktopFrames(tester, 40);

        // Paused: the play key's circle.
        await tester.tap(find.byKey(const ValueKey('desktop-bar-play')));
        await desktopFrames(tester, 40);
        await captureDesktopBottom(tester, app.boundary, 'bar-v3e-paused-$tag');
        await tester.tap(find.byKey(const ValueKey('desktop-bar-play')));
        await desktopFrames(tester, 40);

        // The panel open: the arrow turned.
        await tester.tap(find.byKey(const ValueKey('desktop-bar-cover')));
        await desktopFrames(tester, 50);
        await captureDesktopBottom(tester, app.boundary, 'bar-v3e-panel-open-$tag');
        await tester.tap(find.byKey(const ValueKey('desktop-bar-cover')));
        await desktopFrames(tester, 50);

        // Released on the clear button: Undo for 5 s.
        gesture = await hold(tester);
        await moveTo(tester, gesture, tester.getCenter(find.byKey(const ValueKey('desktop-bar-ring'))));
        await gesture.up();
        // The pointer leaves the ring (no tooltip over the snackbar).
        await gesture.moveTo(heartAt(tester, -300, 20));
        await desktopFrames(tester, 40);
        await captureDesktopBottom(tester, app.boundary, 'bar-v3e-cleared-undo-$tag');
        await tester.pump(const Duration(seconds: 6));
        await desktopFrames(tester, 40);

        // Unrated: the dashed ring; held, the ring stays a ring.
        await gesture.removePointer();
        await captureDesktopBottom(tester, app.boundary, 'bar-v3e-idle-unrated-$tag');
        gesture = await hold(tester);
        await moveTo(tester, gesture, tester.getCenter(find.byKey(const ValueKey('desktop-bar-ring'))));
        await captureDesktopBottom(tester, app.boundary, 'bar-v3e-unrated-pointer-on-ring-$tag');
        await moveTo(tester, gesture, heartAt(tester, -300, -80));
        await gesture.up();
        await desktopFrames(tester, 20);

        // Home's Activities: the newest card in the wide slot, 3 : 2.
        await captureDesktop(tester, app.boundary, 'home-activities-$tag');
        await finishDesktopApp(tester, app);
      });
    }
  }
}
