// The desktop title row and Now Playing panel sit beside the app Navigator, not in it: what they open must find it.
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/about/song_about_store.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/desktop/desktop_now_playing.dart';
import 'package:yoin/desktop/desktop_shell_host.dart';
import 'package:yoin/detail/album_desktop_page.dart';
import 'package:yoin/home/home_account_switcher.dart';
import 'package:yoin/notes/editor/mention_picker.dart';
import 'package:yoin/notes/note_mentions.dart';
import 'package:yoin/nowplaying/about_widgets.dart';

import 'desktop_harness.dart';

void main() {
  DesktopShellControls controls(WidgetTester tester) =>
      tester.widget<DesktopShellHost>(find.byType(DesktopShellHost)).controls;

  testWidgets('should_openTheAccountCard_when_theTitleRowsAvatarIsClicked', (tester) async {
    final app = await pumpDesktopApp(tester);
    await tester.tap(find.byType(HomeAccountButton));
    await desktopFrames(tester, 40);
    expect(tester.takeException(), isNull);
    expect(find.text('Manage accounts'), findsOneWidget);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_openTheMentionPicker_when_atIsTypedInThePanelsNote', (tester) async {
    final app = await pumpDesktopApp(tester, size: const Size(1440, 900));
    controls(tester).writeNote();
    await desktopFrames(tester, 40);
    tester.testTextInput.enterText('@');
    await desktopFrames(tester, 40);
    expect(tester.takeException(), isNull);
    expect(find.byType(MentionPicker), findsOneWidget);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_openTheAlbum_when_aLinkInThePanelsNoteIsClicked', (tester) async {
    final app = await pumpDesktopApp(tester, size: const Size(1440, 900));
    controls(tester).panelOpen = true;
    await desktopFrames(tester, 40);
    final panel = tester.element(find.byType(DesktopNowPlayingPanel));
    await app.container.read(noteMentionsProvider.notifier).openAlbumScrapbook(panel, MediaId.subsonic('al0'));
    await desktopFrames(tester, 60);
    expect(tester.takeException(), isNull);
    expect(find.byType(AlbumDesktopPage), findsOneWidget);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_openTheRowsSheet_when_aFactInThePanelIsLongPressed', (tester) async {
    final app = await pumpDesktopApp(tester, size: const Size(1440, 900));
    controls(tester).panelOpen = true;
    await desktopFrames(tester, 40);
    final entry = SongAboutEntry(
      titleKey: 'satellites',
      artistKey: 'the meridians',
      albumKey: 'glass orchard',
      titleDisplay: 'Satellites',
      artistDisplay: 'The Meridians',
      albumDisplay: 'Glass Orchard',
      kind: 'ask',
      entryKey: 'a',
      answerText: 'Written on a night train',
      createdAt: 0,
      updatedAt: 0,
    );
    fire(
      showAboutEntrySheet(
        tester.element(find.byType(DesktopNowPlayingPanel)),
        entry: entry,
        label: 'Origin',
        actions: AboutEntryActions(canManage: () => true, onManage: (_) {}, onRegenerate: (_) {}),
      ),
    );
    await desktopFrames(tester, 40);
    expect(tester.takeException(), isNull);
    expect(find.text('Written on a night train'), findsOneWidget);
    await finishDesktopApp(tester, app);
  });
}
