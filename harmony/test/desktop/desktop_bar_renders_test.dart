// Renders of the playback bar v3f (owner 2026-12-05, YOI-43; as Android's DesktopPlayerBarUiTest PNGs and
// the Mac's BottomBarUiTest): idle playing and paused, the ring long-pressed (armed under the press), up in
// the bar at 8.6, back over the clear button, the cleared song's Undo, the heart long-pressed into Add to
// playlist, the panel open, an unrated song — light and dark, at 1280 and 1000 wide; and Home's Activities
// with the newest card in the wide slot. Off by default:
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

  const ringKey = ValueKey('desktop-bar-ring');
  const heartKey = ValueKey('desktop-heart');

  Future<void> seek(WidgetTester tester, DesktopApp app) async {
    app.container
        .read(playheadProvider.notifier)
        .update(Playhead(positionMs: 36000, sampledAtMs: DateTime.now().millisecondsSinceEpoch, durationMs: 247000));
    await desktopFrames(tester, 10);
  }

  Offset ringAt(WidgetTester tester, double x, double y) => tester.getRect(find.byKey(ringKey)).topLeft + Offset(x, y);
  Offset onRing(WidgetTester tester) => tester.getCenter(find.byKey(ringKey));

  Future<TestGesture> hold(WidgetTester tester, ValueKey<String> key) async {
    final gesture = await tester.startGesture(
      tester.getCenter(find.byKey(key)),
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

  Offset at86(WidgetTester tester) =>
      ringAt(tester, 30, DesktopRateGeometry.barBottom - 0.862 * DesktopShellTokens.rateBarHeight);

  for (final size in const [Size(1280, 800), Size(1000, 700)]) {
    for (final brightness in Brightness.values) {
      final tag = '${brightness.name}-${size.width.toInt()}';
      testWidgets('bar v3f $tag', skip: desktopScreenshotDir.isEmpty, (tester) async {
        final app = await pumpDesktopApp(tester, size: size, brightness: brightness, frames: 80, playlistWrites: true);
        await seek(tester, app);
        final vm = app.container.read(nowPlayingViewModelProvider.notifier);
        await vm.commitRating(9.2);
        await desktopFrames(tester, 20);
        await captureDesktopBottom(tester, app.boundary, 'bar-v3f-idle-playing-unliked-$tag');
        // Liked (the other platforms' shots): the heart on its vivid ground.
        await tester.tap(find.byKey(heartKey));
        await desktopFrames(tester, 30);
        await captureDesktopBottom(tester, app.boundary, 'bar-v3f-idle-playing-$tag');

        // The ring long-pressed: the bar rises, the ring under the press is the armed clear button.
        var gesture = await hold(tester, ringKey);
        await desktopFrames(tester, 40);
        await captureDesktopBottom(tester, app.boundary, 'bar-v3f-ring-long-press-$tag');
        // Up into the bar at 8.6 (16 right of the ring's centre, the prototype's demo).
        await moveTo(tester, gesture, at86(tester));
        await captureDesktopBottom(tester, app.boundary, 'bar-v3f-ring-rate-8.6-$tag');
        // Back on the ring: the clear button, hot.
        await moveTo(tester, gesture, onRing(tester));
        await captureDesktopBottom(tester, app.boundary, 'bar-v3f-pointer-over-clear-$tag');
        // Off both: cancel.
        await moveTo(tester, gesture, ringAt(tester, -300, -80));
        await gesture.up();
        await desktopFrames(tester, 40);

        // The heart long-pressed: Add to playlist.
        gesture = await hold(tester, heartKey);
        await gesture.up();
        await gesture.removePointer();
        await desktopFrames(tester, 50);
        await captureDesktop(tester, app.boundary, 'bar-v3f-heart-long-press-playlist-$tag');
        final navigator = Navigator.of(desktopNavigatorContext());
        navigator.pop();
        await desktopFrames(tester, 50);

        // Paused: the play key's circle.
        await tester.tap(find.byKey(const ValueKey('desktop-bar-play')));
        await desktopFrames(tester, 40);
        await captureDesktopBottom(tester, app.boundary, 'bar-v3f-paused-$tag');
        await tester.tap(find.byKey(const ValueKey('desktop-bar-play')));
        await desktopFrames(tester, 40);

        // The panel open: the arrow turned.
        await tester.tap(find.byKey(const ValueKey('desktop-bar-cover')));
        await desktopFrames(tester, 50);
        await captureDesktopBottom(tester, app.boundary, 'bar-v3f-panel-open-$tag');
        await tester.tap(find.byKey(const ValueKey('desktop-bar-cover')));
        await desktopFrames(tester, 50);

        // Up into the bar and back down, released on the clear button: Undo for 5 s.
        gesture = await hold(tester, ringKey);
        await moveTo(tester, gesture, at86(tester));
        await moveTo(tester, gesture, onRing(tester));
        await gesture.up();
        // The pointer leaves the ring (no tooltip over the snackbar).
        await gesture.moveTo(ringAt(tester, -300, 20));
        await desktopFrames(tester, 40);
        await captureDesktopBottom(tester, app.boundary, 'bar-v3f-cleared-undo-$tag');
        await tester.pump(const Duration(seconds: 6));
        await desktopFrames(tester, 40);

        // Unrated: the dashed ring; held, the ring stays a ring.
        await gesture.removePointer();
        await captureDesktopBottom(tester, app.boundary, 'bar-v3f-idle-unrated-$tag');
        gesture = await hold(tester, ringKey);
        await moveTo(tester, gesture, at86(tester));
        await moveTo(tester, gesture, onRing(tester));
        await captureDesktopBottom(tester, app.boundary, 'bar-v3f-unrated-pointer-on-ring-$tag');
        await moveTo(tester, gesture, ringAt(tester, -300, -80));
        await gesture.up();
        await desktopFrames(tester, 20);

        // Home's Activities: the newest card in the wide slot, 3 : 2.
        await captureDesktop(tester, app.boundary, 'home-activities-$tag');
        await finishDesktopApp(tester, app);
      });
    }
  }
}
