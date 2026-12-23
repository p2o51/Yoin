// The window's own sheets (Queue, Devices, Keyboard shortcuts) beside the title row and the bar, which stay in reach.
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/desktop/desktop_shell_host.dart';
import 'package:yoin/nowplaying/queue_sheet.dart';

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
}
