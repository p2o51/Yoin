// Share in the desktop panel (YOI-82): an About paragraph's menu and a note opened for editing offer it as Now
// Playing does, and the sheet opens over the window on that tab.
import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/ai/ai_client.dart';
import 'package:yoin/data/ai/ai_settings.dart';
import 'package:yoin/data/memory/memory_store.dart';
import 'package:yoin/desktop/desktop_now_playing.dart';
import 'package:yoin/desktop/desktop_shell_host.dart';
import 'package:yoin/nowplaying/note_logic.dart';
import 'package:yoin/nowplaying/share_content.dart';
import 'package:yoin/nowplaying/share_sheet.dart';
import 'package:yoin/platform/storage/stores.dart';

import '../support/fake_ai_client.dart';
import 'desktop_harness.dart';

const _about = '''
[CREATION_TIME]1971[/CREATION_TIME]
[CREATION_LOCATION]N/A[/CREATION_LOCATION]
[LYRICIST]Ada Quill[/LYRICIST]
[COMPOSER]N/A[/COMPOSER]
[PRODUCER]N/A[/PRODUCER]
[REVIEW]A quiet record.[/REVIEW]''';

Future<void> _click(WidgetTester tester, Finder finder, {int buttons = kPrimaryButton}) async {
  final at = tester.getCenter(finder);
  final mouse = await tester.createGesture(kind: PointerDeviceKind.mouse, buttons: buttons);
  await mouse.addPointer(location: at);
  await mouse.down(at);
  await mouse.up();
  await mouse.removePointer();
  await desktopFrames(tester, 40);
}

void main() {
  setUpAll(loadDesktopFonts);

  Future<DesktopApp> open(WidgetTester tester, NowPlayingDetailPage page) async {
    final notes = MemoryStore(InMemoryStore(), profileId: 'p');
    final track = desktopTracks()[4];
    await notes.putSongNote(
      SongNote(id: 'n1', trackId: track.id, content: 'Clap here', createdAt: 1, updatedAt: 1, positionMs: 1000),
    );
    final app = await pumpDesktopApp(
      tester,
      overrides: [
        memoryStoreProvider.overrideWith((ref) async => notes),
        aiClientProvider.overrideWithValue(FakeAiClient(reply: _about)),
      ],
    );
    await AiSettingsStore(
      app.container.read(keyValueStoreProvider),
      app.container.read(secretStoreProvider),
    ).write(const AiSettings(provider: AiProvider.qwen, qwenKey: 'q'));
    app.container.invalidate(aiSettingsProvider);
    tester.widget<DesktopShellHost>(find.byType(DesktopShellHost)).controls.openPanel();
    await desktopFrames(tester, 40);
    tester.widget<DesktopNowPlayingPanel>(find.byType(DesktopNowPlayingPanel)).onPageChange(page);
    await desktopFrames(tester, 60);
    return app;
  }

  ShareSheet sheet(WidgetTester tester) => tester.widget<ShareSheet>(find.byType(ShareSheet));

  testWidgets('should_shareTheParagraph_when_anAboutRowsMenuAsks', (tester) async {
    final app = await open(tester, NowPlayingDetailPage.about);
    final panel = find.byType(DesktopNowPlayingPanel);
    await _click(tester, find.descendant(of: panel, matching: find.text('A quiet record.')), buttons: kSecondaryButton);
    await _click(tester, find.text('Share as image'));
    expect(sheet(tester).initialTab, ShareTab.about);
    expect(find.descendant(of: find.byType(ShareSheet), matching: find.textContaining('A quiet record.')), findsWidgets);
    expect(tester.takeException(), isNull);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_shareTheNote_when_openedForEditingAndUntouched', (tester) async {
    final app = await open(tester, NowPlayingDetailPage.note);
    final panel = find.byType(DesktopNowPlayingPanel);
    await tester.longPress(find.descendant(of: panel, matching: find.text('Clap here')).first);
    await desktopFrames(tester, 40);
    await _click(tester, find.byKey(const ValueKey('note-share')));
    expect(sheet(tester).initialTab, ShareTab.note);
    expect(find.descendant(of: find.byType(ShareSheet), matching: find.textContaining('Clap here')), findsWidgets);
    expect(tester.takeException(), isNull);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_deleteTheNoteWithUndo_when_itsMenuAsks', (tester) async {
    final app = await open(tester, NowPlayingDetailPage.note);
    final panel = find.byType(DesktopNowPlayingPanel);
    final line = find.descendant(of: panel, matching: find.text('Clap here'));
    await _click(tester, line.first, buttons: kSecondaryButton);
    await captureDesktop(tester, app.boundary, 'note_menu');
    await _click(tester, find.byKey(const ValueKey('desktop-menu-row-Delete')));
    expect(line, findsNothing);
    await _click(tester, find.descendant(of: panel, matching: find.text('Undo')));
    expect(line, findsOneWidget);
    await tester.longPress(line);
    await desktopFrames(tester, 40);
    await captureDesktop(tester, app.boundary, 'note_edit_card');
    await _click(tester, find.byKey(const ValueKey('note-delete')));
    expect(line, findsNothing);
    expect(find.descendant(of: panel, matching: find.text('Undo')), findsOneWidget);
    expect(tester.takeException(), isNull);
    await finishDesktopApp(tester, app);
  });
}
