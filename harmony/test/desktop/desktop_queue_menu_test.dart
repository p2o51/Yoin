// A queue row's right click: the desktop shell's sheet, and the touch shell's over Now Playing.
import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/desktop/desktop_layout.dart';
import 'package:yoin/detail/album_detail_screen.dart';
import 'package:yoin/nowplaying/overlay_controller.dart';
import 'package:yoin/nowplaying/queue_sheet.dart';

import 'desktop_harness.dart';

Finder _row(String label) => find.byKey(ValueKey('desktop-menu-row-$label'));

Finder _song(String title) => find.descendant(of: find.byType(QueueSheet), matching: find.text(title));

/// Now Playing's own Queue key, whichever form it takes.
final Finder _playerQueue = find.byWidgetPredicate(
  (w) => w.key == const ValueKey('np-pill-queue') || w.key == const ValueKey('np-topbar-queue'),
);

Future<void> _rightClick(WidgetTester tester, Finder finder) async {
  await tester.tap(finder, buttons: kSecondaryButton, kind: PointerDeviceKind.mouse);
  await desktopFrames(tester, 20);
}

void main() {
  setUpAll(loadDesktopFonts);

  testWidgets('should_openTheAlbumWithoutTheSheet_when_goToAlbumChosen', (tester) async {
    final app = await pumpDesktopApp(tester);
    await tester.tap(find.byTooltip('Queue'));
    await desktopFrames(tester, 40);
    await _rightClick(tester, _song('Running Lights'));
    expect(_row('Play'), findsOneWidget);
    expect(_row('Remove from queue'), findsOneWidget);
    await captureDesktop(tester, app.boundary, 'queue_row_menu');
    await tester.tap(_row('Go to album'));
    await desktopFrames(tester, 60);
    expect(find.byType(QueueSheet), findsNothing);
    expect(find.byType(AlbumDetailScreen), findsOneWidget);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_openTheRowsMenu_when_menuKeyPressedOnAFocusedRow', (tester) async {
    final app = await pumpDesktopApp(tester);
    await tester.tap(find.byTooltip('Queue'));
    await desktopFrames(tester, 40);
    Focus.of(tester.element(_song('Coastline'))).requestFocus();
    await desktopFrames(tester, 2);
    await tester.sendKeyEvent(LogicalKeyboardKey.contextMenu);
    await desktopFrames(tester, 20);
    expect(_row('Remove from queue'), findsOneWidget);
    // Esc closes the menu alone.
    await tester.sendKeyEvent(LogicalKeyboardKey.escape);
    await desktopFrames(tester, 20);
    expect(_row('Remove from queue'), findsNothing);
    expect(find.byType(QueueSheet), findsOneWidget);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_leaveNowPlayingForTheAlbum_when_rightClickedInTheTouchShell', (tester) async {
    final app = await pumpDesktopApp(tester, mode: DesktopLayoutMode.off);
    final player = tester
        .widget<NowPlayingOverlayScope>(find.byType(NowPlayingOverlayScope))
        .notifier!;
    player.openPlayer();
    await desktopFrames(tester, 60);
    await tester.tap(_playerQueue.hitTestable());
    await desktopFrames(tester, 40);
    await _rightClick(tester, _song('Running Lights'));
    await tester.tap(_row('Go to album'));
    await desktopFrames(tester, 60);
    expect(find.byType(QueueSheet), findsNothing);
    expect(player.expanded, isFalse);
    expect(find.byType(AlbumDetailScreen), findsOneWidget);
    await finishDesktopApp(tester, app);
  });
}
