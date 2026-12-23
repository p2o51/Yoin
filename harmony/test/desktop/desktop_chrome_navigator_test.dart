// The desktop title row and Now Playing panel sit beside the app Navigator, not in it: what they open must find it.
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/about/song_about_store.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/notes/note_backlinks.dart';
import 'package:yoin/data/profile/profile.dart';
import 'package:yoin/desktop/desktop_history.dart';
import 'package:yoin/desktop/desktop_now_playing.dart';
import 'package:yoin/desktop/desktop_shell_host.dart';
import 'package:yoin/detail/album_desktop_page.dart';
import 'package:yoin/detail/detail_routes.dart';
import 'package:yoin/home/home_account_switcher.dart';
import 'package:yoin/notes/editor/mention_picker.dart';
import 'package:yoin/notes/note_mentions.dart';
import 'package:yoin/nowplaying/about_widgets.dart';
import 'package:yoin/shell/desktop_shortcuts.dart';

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
    // Short of the pane's top: no scrim shows round its corners.
    final pane = tester.getRect(find.byType(Navigator).first);
    final sheet = tester.getRect(find.byType(BottomSheet));
    expect(sheet.top - pane.top, closeTo(48, 0.5));
    expect(sheet.bottom, pane.bottom);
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

  testWidgets('should_askSwitchAndOpen_when_aLinkInThePanelIsAnotherAccounts', (tester) async {
    final app = await pumpDesktopApp(tester, size: const Size(1440, 900), onSwitchPrepare: () async {});
    final profiles = app.container.read(profileRepositoryProvider);
    final first = (await profiles.activeProfile())!.id;
    await profiles.add(
      provider: MediaId.providerSubsonic,
      displayName: 'Second',
      credentials: const SubsonicCredentials(baseUrl: 'https://two.test', username: 'den', password: 'p'),
    );
    final second = (await profiles.activeProfile())!.id;
    await profiles.setActive(first);
    app.container
      ..invalidate(homeAccountsProvider)
      ..invalidate(mentionAccountsProvider);
    await desktopFrames(tester, 10);
    controls(tester).panelOpen = true;
    await desktopFrames(tester, 40);
    final link = BacklinkAlbumNote(
      noteId: 'n',
      albumId: MediaId.subsonic('al0'),
      albumName: 'Glass Orchard',
      albumArtist: 'The Meridians',
    );
    fire(
      app.container
          .read(noteMentionsProvider.notifier)
          .openSource(tester.element(find.byType(DesktopNowPlayingPanel)), link, profileId: second),
    );
    await desktopFrames(tester, 40);
    expect(tester.takeException(), isNull);
    await tester.tap(find.text('Switch and open'));
    await desktopFrames(tester, 10);
    // The switch stops the music, and the panel goes with it.
    controls(tester).panelOpen = false;
    await desktopFrames(tester, 80);
    expect(tester.takeException(), isNull);
    expect((await profiles.activeProfile())!.id, second);
    expect(find.byType(AlbumDesktopPage), findsOneWidget);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_closeTheAccountCardFirst_when_escIsPressedOverTheOpenPanel', (tester) async {
    final app = await pumpDesktopApp(tester, size: const Size(1440, 900));
    // While a note is being written: the card takes the keys from it.
    controls(tester).writeNote();
    await desktopFrames(tester, 40);
    expect(isTypingIntoTextField(), isTrue);
    await tester.tap(find.byType(HomeAccountButton));
    await desktopFrames(tester, 40);
    await tester.sendKeyEvent(LogicalKeyboardKey.escape);
    await desktopFrames(tester, 40);
    expect(find.text('Manage accounts'), findsNothing);
    expect(controls(tester).panelOpen, isTrue);
    await tester.sendKeyEvent(LogicalKeyboardKey.escape);
    await desktopFrames(tester, 40);
    expect(controls(tester).panelOpen, isFalse);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_goHomeWithNothingAhead_when_anotherAccountIsPickedOverAPage', (tester) async {
    final app = await pumpDesktopApp(tester, onSwitchPrepare: () async {});
    final profiles = app.container.read(profileRepositoryProvider);
    final first = (await profiles.activeProfile())!.id;
    await profiles.add(
      provider: MediaId.providerSubsonic,
      displayName: 'Second',
      credentials: const SubsonicCredentials(baseUrl: 'https://two.test', username: 'den', password: 'p'),
    );
    await profiles.setActive(first);
    app.container.invalidate(homeAccountsProvider);
    await desktopFrames(tester, 10);
    final history = DesktopHistory.instance;
    fire(DetailRoutes.openAlbum(desktopNavigatorContext(), desktopAlbum().id));
    await desktopFrames(tester, 40);
    fire(DetailRoutes.openAlbum(desktopNavigatorContext(), desktopAlbum().id));
    await desktopFrames(tester, 40);
    await tester.tap(find.byTooltip('Back').first);
    await desktopFrames(tester, 40);
    expect(find.byType(AlbumDesktopPage), findsOneWidget);
    expect(history.canGoForward, isTrue);
    await tester.tap(find.byType(HomeAccountButton));
    await desktopFrames(tester, 40);
    await tester.tap(find.text('den'));
    await desktopFrames(tester, 80);
    expect(tester.takeException(), isNull);
    expect((await profiles.activeProfile())!.displayName, 'Second');
    expect(find.byType(AlbumDesktopPage), findsNothing);
    expect(history.canGoBack, isFalse);
    expect(history.canGoForward, isFalse);
    await finishDesktopApp(tester, app);
  });
}
