// The window's own sheets (Queue, Devices, Keyboard shortcuts) beside the title row and the bar, which stay in reach.
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/desktop/desktop_shell_host.dart';
import 'package:yoin/detail/album_desktop_page.dart';
import 'package:yoin/detail/detail_routes.dart';
import 'package:yoin/nowplaying/note_logic.dart';
import 'package:yoin/nowplaying/queue_sheet.dart';
import 'package:yoin/shell/desktop_shortcuts.dart';
import 'package:yoin/ui/component/yoin_dialog.dart';

import 'desktop_harness.dart';

void main() {
  DesktopShellControls controls(WidgetTester tester) =>
      tester.widget<DesktopShellHost>(find.byType(DesktopShellHost)).controls;

  testWidgets('should_putTheSheetAwayAndKeepThePanel_when_escPressed', (tester) async {
    final app = await pumpDesktopApp(tester);
    controls(tester).panelOpen = true;
    await desktopFrames(tester, 40);
    await tester.tap(find.byTooltip('Queue'));
    await desktopFrames(tester, 40);
    expect(find.byType(QueueSheet), findsOneWidget);
    await tester.sendKeyEvent(LogicalKeyboardKey.escape);
    await desktopFrames(tester, 40);
    expect(find.byType(QueueSheet), findsNothing);
    expect(controls(tester).panelOpen, isTrue);
    await tester.sendKeyEvent(LogicalKeyboardKey.escape);
    await desktopFrames(tester, 40);
    expect(controls(tester).panelOpen, isFalse);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_showOneSheetAtATime_when_keysPressedInTurn', (tester) async {
    final app = await pumpDesktopApp(tester);
    final shortcuts = find.byTooltip('Keyboard shortcuts');
    await tester.tap(shortcuts);
    await desktopFrames(tester, 40);
    expect(find.byType(AlertDialog), findsOneWidget);
    // The same key puts it away.
    await tester.tap(shortcuts);
    await desktopFrames(tester, 40);
    expect(find.byType(AlertDialog), findsNothing);
    // Another key takes its place.
    await tester.tap(shortcuts);
    await desktopFrames(tester, 40);
    await tester.tap(find.byTooltip('Queue'));
    await desktopFrames(tester, 40);
    expect(find.byType(AlertDialog), findsNothing);
    expect(find.byType(QueueSheet), findsOneWidget);
    await tester.tap(find.byTooltip('Queue'));
    await desktopFrames(tester, 40);
    expect(find.byType(QueueSheet), findsNothing);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_leaveFocus_when_aSheetIsOpenedFromTheBar', (tester) async {
    final app = await pumpDesktopApp(tester);
    controls(tester).focusOpen = true;
    await desktopFrames(tester, 60);
    await tester.tap(find.byTooltip('Queue'));
    await desktopFrames(tester, 40);
    expect(controls(tester).focusOpen, isFalse);
    expect(find.byType(QueueSheet), findsOneWidget);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_leaveTheDialogUnderneath_when_aKeysSheetIsPutAway', (tester) async {
    final app = await pumpDesktopApp(tester);
    fire(showYoinDialog<void>(context: desktopNavigatorContext(), builder: (_) => const Dialog(child: TextField())));
    await desktopFrames(tester, 40);
    await tester.enterText(find.descendant(of: find.byType(Dialog), matching: find.byType(TextField)), 'half a line');
    await tester.tap(find.byTooltip('Queue'));
    await desktopFrames(tester, 40);
    await tester.tap(find.byTooltip('Queue'));
    await desktopFrames(tester, 40);
    expect(find.byType(QueueSheet), findsNothing);
    expect(find.text('half a line'), findsOneWidget);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_openAtOnce_when_aPageWasOpenedOverTheSheet', (tester) async {
    final app = await pumpDesktopApp(tester);
    await tester.tap(find.byTooltip('Queue'));
    await desktopFrames(tester, 40);
    fire(DetailRoutes.openAlbum(desktopNavigatorContext(), desktopAlbum().id));
    await desktopFrames(tester, 60);
    await tester.tap(find.byTooltip('Queue'));
    await desktopFrames(tester, 40);
    expect(find.byType(QueueSheet), findsOneWidget);
    await tester.sendKeyEvent(LogicalKeyboardKey.escape);
    await desktopFrames(tester, 40);
    expect(find.byType(QueueSheet), findsNothing);
    expect(find.byType(AlbumDesktopPage), findsOneWidget);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_notWriteAgain_when_thePanelIsReopenedAfterANotePress', (tester) async {
    final app = await pumpDesktopApp(tester, size: const Size(1440, 900));
    final controls = tester.widget<DesktopShellHost>(find.byType(DesktopShellHost)).controls;
    bool typing() => isTypingIntoTextField();
    controls.writeNote();
    await desktopFrames(tester, 40);
    expect(typing(), isTrue);
    controls.panelOpen = false;
    await desktopFrames(tester, 60);
    expect(typing(), isFalse);
    controls.panelOpen = true;
    await desktopFrames(tester, 40);
    expect(controls.page, NowPlayingDetailPage.note);
    expect(typing(), isFalse);
    controls.writeNote();
    await desktopFrames(tester, 40);
    expect(typing(), isTrue);
    await finishDesktopApp(tester, app);
  });
}
