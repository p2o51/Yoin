// The title row in a 2-in-1 window's caption strip (Android DesktopCaptionInputTest's HarmonyOS side). On
// HarmonyOS the system title bar is hidden (`setWindowDecorVisible(false)`, YoinWindowHost), so nothing in
// the strip is the system's but its three buttons: the app draws the row there and lays its own drag
// handle UNDER the keys. Every key takes its presses (a press or drag on a key never moves the window);
// the bare stretches between the groups still drag the window and double-tap to maximize.
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/desktop/desktop_layout.dart';
import 'package:yoin/platform/window/window_caption.dart';
import 'package:yoin/shell/shell_state.dart';
import 'package:yoin/shell/yoin_section.dart';

import 'desktop_harness.dart';

/// A 2-in-1 caption that counts the window moves and maximizes the app asks for.
class _RecordingCaptionHost implements WindowCaptionHost {
  int moves = 0;
  int maximizes = 0;

  @override
  Future<WindowCaption> read() async =>
      const WindowCaption(active: true, height: 40, buttonsRight: 8, buttonsWidth: 120);
  @override
  void listen(ValueChanged<WindowCaption>? onChanged) {}
  @override
  Future<void> startMoving() async => moves++;
  @override
  Future<void> toggleMaximize() async => maximizes++;
}

void main() {
  testWidgets('should_letEveryTitleKeyTakeItsPress_when_drawnInTheCaptionStrip', (tester) async {
    final host = _RecordingCaptionHost();
    final app = await pumpDesktopApp(tester, mode: DesktopLayoutMode.auto, caption: host);
    expect(find.byTooltip('Library'), findsOneWidget, reason: 'the shell in a captioned 2-in-1 window');
    final keys = [
      find.byTooltip('Back'),
      find.byTooltip('Forward'),
      find.byTooltip('Home'),
      find.byTooltip('Library'),
      find.text('Search songs, albums, notes'),
      find.byTooltip('Keyboard shortcuts'),
      find.byTooltip('Settings'),
    ];
    for (final key in keys) {
      final rect = tester.getRect(key.first);
      expect(rect.center.dy, lessThan(40 + 4), reason: '$key sits in the caption strip');
      // A drag that starts on a key is the key's, never the window's.
      await tester.dragFrom(rect.center, const Offset(80, 0));
      await desktopFrames(tester, 4);
    }
    expect(host.moves, 0, reason: 'no key hands its press to the window drag');

    // A click on a key does the key's thing.
    await tester.tap(find.byTooltip('Library'));
    await desktopFrames(tester, 20);
    expect(app.container.read(shellSectionProvider), YoinSection.library);
    await tester.tap(find.byTooltip('Home'));
    await desktopFrames(tester, 20);
    expect(app.container.read(shellSectionProvider), YoinSection.home);
    await tester.tap(find.byTooltip('Keyboard shortcuts'));
    await desktopFrames(tester, 20);
    expect(find.byType(AlertDialog), findsOneWidget);
    await tester.tap(find.text('Close'));
    await desktopFrames(tester, 20);

    // The bare stretch between the start keys and the centre group is the window's drag handle.
    final gap = Offset(
      (tester.getRect(find.byTooltip('Forward')).right + tester.getRect(find.byTooltip('Home')).left) / 2,
      tester.getCenter(find.byTooltip('Home')).dy,
    );
    await tester.dragFrom(gap, const Offset(120, 0));
    await desktopFrames(tester, 4);
    expect(host.moves, 1);
    await tester.tapAt(gap);
    await tester.pump(const Duration(milliseconds: 60));
    await tester.tapAt(gap);
    await desktopFrames(tester, 10);
    expect(host.maximizes, 1, reason: 'double-tap the bare strip: maximize');
    await finishDesktopApp(tester, app);
  });
}
