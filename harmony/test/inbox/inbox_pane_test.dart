import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/inbox/inbox_models.dart';
import 'package:yoin/data/inbox/inbox_providers.dart';
import 'package:yoin/data/inbox/inbox_repository.dart';
import 'package:yoin/data/inbox/text_song_list.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/inbox/inbox_add_sheet.dart';
import 'package:yoin/inbox/inbox_pane.dart';
import 'package:yoin/inbox/inbox_text_list_page.dart';
import 'package:yoin/library/library_screen.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/shell/shell_state.dart';
import 'package:yoin/shell/yoin_section.dart';
import 'package:yoin/theme/theme.dart';

import '../support/fake_playback_engine.dart';
import '../support/inbox_fakes.dart';
import '../support/library_fake_source.dart';

Future<ProviderContainer> _pump(WidgetTester tester, InboxRepository repository, {Widget? home}) async {
  final container = ProviderContainer(
    overrides: [
      activeSourceProvider.overrideWith(
        (ref) async => LibraryFakeSource(
          albums: [LibraryFixtures.album('al1', name: 'Odelay', artist: 'Beck')],
        ),
      ),
      keyValueStoreProvider.overrideWithValue(InMemoryStore()),
      secretStoreProvider.overrideWithValue(InMemoryStore()),
      activityLogProvider.overrideWith((ref) async => null),
      playbackEngineProvider.overrideWithValue(FakePlaybackEngine()),
      inboxRepositoryProvider.overrideWithValue(repository),
      inboxAccountsProvider.overrideWithValue(FakeInboxAccounts({})),
    ],
  );
  addTearDown(container.dispose);
  container.read(shellSectionProvider.notifier).select(YoinSection.library);
  await tester.pumpWidget(
    UncontrolledProviderScope(
      container: container,
      child: MaterialApp(
        theme: yoinTheme(Brightness.light),
        home: home ?? const Scaffold(body: LibraryScreen()),
      ),
    ),
  );
  await _settle(tester);
  return container;
}

Future<void> _settle(WidgetTester tester) async {
  for (var i = 0; i < 20; i++) {
    await tester.pump(const Duration(milliseconds: 100));
  }
}

InboxRepository _repository() {
  var seq = 0;
  var now = DateTime.now().millisecondsSinceEpoch - 3600 * 1000;
  return InboxRepository(MemoryInboxBookStorage(), newId: () => 'e${seq++}', clock: () => now += 1000, debug: false);
}

InboxDraft _song(String title, {String artist = 'Artist'}) =>
    InboxDraft(kind: InboxKind.song, title: title, artist: artist, origin: InboxOrigin.searched);

void main() {
  testWidgets('should_showTheInboxFirst_andItsEmptyLine_when_itsChipIsTapped', (tester) async {
    final c = await _pump(tester, _repository());
    final inbox = find.text('Inbox');
    final artists = find.text('Artists');
    expect(inbox, findsOneWidget);
    expect(tester.getTopLeft(inbox).dx, lessThan(tester.getTopLeft(artists).dx));

    await tester.tap(inbox);
    await _settle(tester);
    expect(c.read(libraryInboxOnProvider), isTrue);
    expect(find.text('Any song you want to hear can wait here'), findsOneWidget);
    expect(find.text('Odelay'), findsNothing);

    await tester.tap(find.byTooltip('Clear filter'));
    await _settle(tester);
    expect(c.read(libraryInboxOnProvider), isFalse);
    expect(find.text('Odelay'), findsOneWidget);
  });

  testWidgets('should_listEntriesNewestFirst_withTheFootnoteAndTheFullMark', (tester) async {
    final repository = _repository();
    for (var i = 0; i < 10; i++) {
      await repository.add(_song('Song $i'));
    }
    final c = await _pump(tester, repository);
    c.read(libraryInboxOnProvider.notifier).set(true);
    await _settle(tester);
    expect(find.text('Song 9'), findsOneWidget);
    // The scrapbook's lanes read across: the newest first, at the start of the day's first line.
    expect(tester.getTopLeft(find.text('Song 9')).dx, lessThan(tester.getTopLeft(find.text('Song 8')).dx));
    expect(find.bySemanticsLabel('Inbox is full'), findsOneWidget);
    await tester.scrollUntilVisible(find.text('10/10'), 300, scrollable: find.byType(Scrollable).last);
    expect(find.text('Learn more about Yoin Inbox capacity'), findsOneWidget);
  });

  testWidgets('should_archiveTheRow_when_pulledTowardTheEnd', (tester) async {
    final repository = _repository();
    final added = await repository.add(_song('Pull me'));
    final c = await _pump(tester, repository);
    c.read(libraryInboxOnProvider.notifier).set(true);
    await _settle(tester);
    await tester.drag(find.text('Pull me'), const Offset(500, 0));
    await _settle(tester);
    expect(repository.entry(added.entryId)!.state, InboxState.discarded);
    // The free Inbox's one-time note.
    expect(
      find.text("Archived items aren't kept in the free Inbox. You can still undo for a few seconds."),
      findsOneWidget,
    );
    await tester.tap(find.text('Got it'));
    await _settle(tester);
    expect(find.text('Pull me'), findsNothing);
  });

  testWidgets('should_offerToKeepALink_orSplitAList_when_typedIntoTheAddSheet', (tester) async {
    final c = await _pump(tester, _repository());
    c.read(libraryInboxOnProvider.notifier).set(true);
    await _settle(tester);
    await tester.tap(find.byKey(const ValueKey('inbox-drop-more')));
    await _settle(tester);
    expect(find.text('Add to Inbox'), findsOneWidget);
    expect(find.text('Scan album barcode'), findsOneWidget);

    await tester.enterText(find.byType(TextField), 'https://open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b');
    await _settle(tester);
    expect(find.widgetWithText(FilledButton, 'Add to Inbox'), findsOneWidget);

    await tester.enterText(find.byType(TextField), '晴天 - 周杰伦\n后来 - 刘若英\n红豆 - 王菲');
    await _settle(tester);
    expect(find.text('Make a playlist from text · 3 songs'), findsOneWidget);
  });

  testWidgets('should_askForDigits_when_theDeviceHasNoScanner', (tester) async {
    final c = await _pump(tester, _repository());
    c.read(libraryInboxOnProvider.notifier).set(true);
    await _settle(tester);
    await tester.tap(find.byKey(const ValueKey('inbox-drop-more')));
    await _settle(tester);
    await tester.tap(find.text('Scan album barcode'));
    await _settle(tester);
    expect(find.text('Enter the barcode digits'), findsOneWidget);
  });

  testWidgets('should_keepTheTickedSongsAsAPlaylist_when_theTextListIsConfirmed', (tester) async {
    final repository = _repository();
    final list = TextSongListParser.parse('今晚：\n晴天 - 周杰伦\n后来 - 刘若英\n红豆 - 王菲');
    await _pump(
      tester,
      repository,
      home: InboxTextListPage(list: list, today: DateTime(2026, 12, 15)),
    );
    expect(find.text('今晚'), findsOneWidget);
    await tester.tap(find.text('后来'));
    await _settle(tester);
    expect(find.text('2 of 3 songs'), findsOneWidget);
    await tester.tap(find.text('Keep 2 songs in Inbox'));
    await _settle(tester);
    final entry = repository.items.single.entry;
    expect(entry.title, '今晚');
    expect(entry.origin, InboxOrigin.text);
    expect(repository.playlist(entry.id)!.tracks.map((t) => t.title), ['晴天', '红豆']);
  });

  test('should_readTheFieldAsALinkAListOrWords', () {
    expect(InboxFieldText.of('  '), isA<InboxFieldEmpty>());
    expect(InboxFieldText.of('听 https://music.163.com/song?id=1 好听'), isA<InboxFieldLink>());
    expect(InboxFieldText.of('https://n.example.org/share/AbCd1234'), isA<InboxFieldLink>());
    expect(InboxFieldText.of('1. 晴天\n2. 后来'), isA<InboxFieldList>());
    expect((InboxFieldText.of('blinding lights') as InboxFieldSearch).query, 'blinding lights');
    expect(Track(id: MediaId.subsonic('x')).id.provider, 'subsonic');
  });
}
