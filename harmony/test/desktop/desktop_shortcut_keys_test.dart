// The desktop shell's keys for repeat, the queue, the volume and All Memories, and the list that names them.
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/desktop/desktop_layout.dart';
import 'package:yoin/desktop/desktop_shell_host.dart';
import 'package:yoin/desktop/desktop_title_row.dart';
import 'package:yoin/memories/ledger/memory_ledger_screen.dart';
import 'package:yoin/nowplaying/queue_sheet.dart';
import 'package:yoin/platform/playback/playback_engine.dart';

import '../support/playback_fakes.dart';
import 'desktop_harness.dart';

class _VolumeEngine extends PlaybackFakeQueueEngine implements OutputVolume {
  final volumes = <double>[];
  @override
  Future<void> setOutputVolume(double volume) async => volumes.add(volume);
}

const _ctrl = LogicalKeyboardKey.controlLeft;
const _alt = LogicalKeyboardKey.altLeft;
const _shift = LogicalKeyboardKey.shiftLeft;

Future<void> _keys(WidgetTester tester, List<LogicalKeyboardKey> held, LogicalKeyboardKey key, {int repeats = 0}) async {
  for (final k in held) {
    await tester.sendKeyDownEvent(k);
  }
  await tester.sendKeyDownEvent(key);
  for (var i = 0; i < repeats; i++) {
    await tester.sendKeyRepeatEvent(key);
  }
  await tester.sendKeyUpEvent(key);
  for (final k in held.reversed) {
    await tester.sendKeyUpEvent(k);
  }
  await desktopFrames(tester, 40);
}

void main() {
  setUpAll(loadDesktopFonts);

  testWidgets('should_stepRepeat_when_ctrlRPressed', (tester) async {
    final app = await pumpDesktopApp(tester);
    for (var i = 0; i < 3; i++) {
      await _keys(tester, [_ctrl], LogicalKeyboardKey.keyR);
    }
    expect(app.player.calls, ['setMode:repeatOne', 'setMode:repeatOff', 'setMode:repeatAll']);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_showAndHideTheQueue_when_ctrlAltUPressed', (tester) async {
    final app = await pumpDesktopApp(tester);
    await _keys(tester, [_ctrl, _alt], LogicalKeyboardKey.keyU);
    expect(find.byType(QueueSheet), findsOneWidget);
    await _keys(tester, [_ctrl, _alt], LogicalKeyboardKey.keyU);
    expect(find.byType(QueueSheet), findsNothing);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_turnTheVolumeAndMute_when_ctrlArrowsPressed', (tester) async {
    final engine = _VolumeEngine();
    final app = await pumpDesktopApp(tester, engine: engine);
    await _keys(tester, [_ctrl], LogicalKeyboardKey.arrowUp);
    expect(engine.volumes, isEmpty, reason: 'full already');
    await _keys(tester, [_ctrl], LogicalKeyboardKey.arrowDown, repeats: 2);
    expect(engine.volumes, [0.9, 0.8, 0.7]);
    await _keys(tester, [_ctrl, _shift], LogicalKeyboardKey.arrowDown, repeats: 2);
    expect(engine.volumes.last, 0);
    await _keys(tester, [_ctrl, _shift], LogicalKeyboardKey.arrowDown);
    expect(engine.volumes.last, 0.7);
    await _keys(tester, [_ctrl], LogicalKeyboardKey.arrowUp);
    expect(engine.volumes.last, 0.8);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_openAllMemoriesOnce_when_ctrlFourPressed', (tester) async {
    final app = await pumpDesktopApp(tester);
    tester.widget<DesktopShellHost>(find.byType(DesktopShellHost)).controls.focusOpen = true;
    await desktopFrames(tester, 40);
    await _keys(tester, [_ctrl], LogicalKeyboardKey.digit4);
    expect(find.byType(MemoryLedgerScreen), findsOneWidget);
    expect(tester.widget<DesktopShellHost>(find.byType(DesktopShellHost)).controls.focusOpen, isFalse);
    await _keys(tester, [_ctrl], LogicalKeyboardKey.digit4);
    expect(find.byType(MemoryLedgerScreen, skipOffstage: false), findsOneWidget);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_goBackToAllMemories_when_ctrlFourPressedOverASheetAboveIt', (tester) async {
    final app = await pumpDesktopApp(tester);
    await _keys(tester, [_ctrl], LogicalKeyboardKey.digit4);
    await _keys(tester, [_ctrl, _alt], LogicalKeyboardKey.keyU);
    expect(find.byType(QueueSheet), findsOneWidget);
    await _keys(tester, [_ctrl], LogicalKeyboardKey.digit4);
    expect(find.byType(MemoryLedgerScreen, skipOffstage: false), findsOneWidget);
    expect(find.byType(QueueSheet, skipOffstage: false), findsNothing);
    // The queue's key opens it again: the shell knows its sheet has gone.
    await _keys(tester, [_ctrl, _alt], LogicalKeyboardKey.keyU);
    expect(find.byType(QueueSheet), findsOneWidget);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_leaveTheKeysToTheField_when_typing', (tester) async {
    final engine = _VolumeEngine();
    final app = await pumpDesktopApp(tester, engine: engine);
    await _keys(tester, [_ctrl], LogicalKeyboardKey.keyR);
    app.player.calls.clear();
    await tester.tap(find.descendant(of: find.byType(DesktopTitleRow), matching: find.byType(TextField)));
    await desktopFrames(tester, 40);
    await _keys(tester, [_ctrl], LogicalKeyboardKey.keyR);
    await _keys(tester, [_ctrl, _alt], LogicalKeyboardKey.keyU);
    await _keys(tester, [_ctrl], LogicalKeyboardKey.arrowDown);
    await _keys(tester, [_ctrl, _shift], LogicalKeyboardKey.arrowDown);
    await _keys(tester, [_ctrl], LogicalKeyboardKey.digit4);
    expect(app.player.calls, isEmpty);
    expect(engine.volumes, isEmpty);
    expect(find.byType(QueueSheet), findsNothing);
    expect(find.byType(MemoryLedgerScreen), findsNothing);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_leaveTheVolumeAlone_when_theWindowHasNoVolumeKey', (tester) async {
    final engine = _VolumeEngine();
    final app = await pumpDesktopApp(tester, engine: engine, mode: DesktopLayoutMode.off);
    await _keys(tester, [_ctrl], LogicalKeyboardKey.arrowDown);
    await _keys(tester, [_ctrl, _shift], LogicalKeyboardKey.arrowDown);
    expect(engine.volumes, isEmpty);
    await finishDesktopApp(tester, app);
  });

  for (final lang in ['en', 'zh']) {
    testWidgets('should_listTheKeysOnOneLineEach_when_shortcutsOpenedIn_$lang', (tester) async {
      final app = await pumpDesktopApp(tester, lang: lang);
      await tester.tap(find.byTooltip(lang == 'zh' ? '键盘快捷键' : 'Keyboard shortcuts'));
      await desktopFrames(tester, 40);
      final oneLine = tester.getSize(find.text('Ctrl L')).height;
      for (final keys in ['Ctrl R', 'Ctrl Alt U', 'Ctrl ↑ / ↓', 'Ctrl Shift ↓', 'Ctrl 4']) {
        expect(find.text(keys), findsOneWidget);
        expect(tester.getSize(find.text(keys)).height, oneLine, reason: keys);
      }
      for (final label in lang == 'zh'
          ? ['循环', '队列', '增大 / 减小音量', '静音', '全部 Memories']
          : ['Repeat', 'Queue', 'Volume up / down', 'Mute', 'All Memories']) {
        expect(find.descendant(of: find.byType(AlertDialog), matching: find.text(label)), findsOneWidget);
      }
      await captureDesktop(tester, app.boundary, 'shortcut_list_$lang');
      await finishDesktopApp(tester, app);
    });
  }
}
