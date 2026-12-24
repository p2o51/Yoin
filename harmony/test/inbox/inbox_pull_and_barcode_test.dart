// The Inbox's pull lets go when the reading ends, and a barcode that couldn't be looked up says so.
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/inbox/inbox_models.dart';
import 'package:yoin/data/inbox/inbox_providers.dart';
import 'package:yoin/data/inbox/inbox_repository.dart';
import 'package:yoin/data/inbox/musicbrainz_barcode.dart';
import 'package:yoin/inbox/inbox_add_sheet.dart';
import 'package:yoin/inbox/inbox_pane.dart';
import 'package:yoin/library/library_screen.dart';
import 'package:yoin/platform/inbox/inbox_host.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/shell/shell_state.dart';
import 'package:yoin/shell/yoin_section.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/ui/component/yoin_loading_indicator.dart';

import '../support/fake_playback_engine.dart';
import '../support/inbox_fakes.dart';
import '../support/library_fake_source.dart';

class _ScanningHost implements InboxHost {
  const _ScanningHost();
  @override
  bool get canPickImages => false;
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
  @override
  bool get canScan => true;
  @override
  Future<BarcodeScan> scanBarcode() async => const BarcodeScanned('4988031519660');
}

Future<void> _settle(WidgetTester tester) async {
  for (var i = 0; i < 20; i++) {
    await tester.pump(const Duration(milliseconds: 100));
  }
}

Future<void> _pump(WidgetTester tester, Widget body, {http.Client? musicBrainz}) async {
  var seq = 0;
  final repository = InboxRepository(MemoryInboxBookStorage(), newId: () => 'e${seq++}', debug: false);
  for (var i = 0; i < 3; i++) {
    await repository.add(InboxDraft(kind: InboxKind.song, title: 'Song $i', artist: 'A', origin: InboxOrigin.searched));
  }
  final container = ProviderContainer(
    overrides: [
      activeSourceProvider.overrideWith((ref) async => LibraryFakeSource()),
      keyValueStoreProvider.overrideWithValue(InMemoryStore()),
      secretStoreProvider.overrideWithValue(InMemoryStore()),
      activityLogProvider.overrideWith((ref) async => null),
      playbackEngineProvider.overrideWithValue(FakePlaybackEngine()),
      inboxRepositoryProvider.overrideWithValue(repository),
      inboxAccountsProvider.overrideWithValue(FakeInboxAccounts({})),
      inboxHostProvider.overrideWithValue(const _ScanningHost()),
      if (musicBrainz != null)
        musicBrainzBarcodeProvider.overrideWithValue(MusicBrainzBarcodeClient(musicBrainz, clock: () => 0)),
    ],
  );
  addTearDown(container.dispose);
  container.read(shellSectionProvider.notifier).select(YoinSection.library);
  await tester.pumpWidget(
    UncontrolledProviderScope(
      container: container,
      child: MaterialApp(theme: yoinTheme(Brightness.light), home: Scaffold(body: body)),
    ),
  );
  container.read(libraryInboxOnProvider.notifier).set(true);
  await _settle(tester);
}

void main() {
  testWidgets('should_letTheIndicatorGo_when_theInboxHasBeenRead', (tester) async {
    await _pump(tester, const LibraryScreen());
    final pull = find.byKey(const ValueKey('library-pull-inbox'));
    final spinner = find.descendant(of: pull, matching: find.byType(YoinLoadingIndicator));
    for (var round = 0; round < 2; round++) {
      final finger = await tester.startGesture(tester.getCenter(pull));
      for (var i = 0; i < 12; i++) {
        await finger.moveBy(const Offset(0, 40));
        await tester.pump(const Duration(milliseconds: 16));
      }
      expect(spinner, findsOneWidget, reason: 'round $round');
      await finger.up();
      await _settle(tester);
      expect(spinner, findsNothing, reason: 'round $round');
    }
  });

  testWidgets('should_offerRetry_when_theBarcodeCannotBeLookedUp', (tester) async {
    var calls = 0;
    await _pump(
      tester,
      const InboxAddSheet(),
      musicBrainz: MockClient((_) async => ++calls == 1 ? http.Response('', 503) : http.Response('{"releases":[]}', 200)),
    );
    await tester.tap(find.text('Scan album barcode'));
    await _settle(tester);
    expect(find.text("Couldn't connect. Try again."), findsOneWidget);
    await tester.tap(find.text('Retry'));
    await _settle(tester);
    expect(calls, 2);
    expect(find.text("Couldn't connect. Try again."), findsNothing);
  });
}
