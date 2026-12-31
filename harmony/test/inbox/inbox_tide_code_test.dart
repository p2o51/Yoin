// A picture with a tide code coming into the Inbox (YOI-246, Android InboxViewModelPasteTest / InboxPicturesTest): one
// picture alone is its song's link, kept as if pasted; no code, none found or several pictures stay pictures, and
// nothing given is lost when the page goes meanwhile.
import 'dart:async';
import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/inbox/image/inbox_images.dart';
import 'package:yoin/data/inbox/inbox_models.dart';
import 'package:yoin/data/inbox/inbox_providers.dart';
import 'package:yoin/data/openin/music_link.dart';
import 'package:yoin/data/openin/music_link_metadata.dart';
import 'package:yoin/data/openin/open_in_coordinator.dart';
import 'package:yoin/data/tidecode/tide_code_links.dart';
import 'package:yoin/data/tidecode/tide_code_providers.dart';
import 'package:yoin/inbox/image/inbox_image_keep.dart';
import 'package:yoin/inbox/share_receipt.dart';
import 'package:yoin/platform/inbox/inbox_host.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/theme/theme.dart';

import '../support/fake_playback_engine.dart';
import '../support/inbox_fakes.dart';
import '../support/inbox_picture_bench.dart';

const TideCodeItem _harbour = (
  url: 'https://music.apple.com/jp/song/9001',
  metadata: MusicLinkMetadata(
    kind: MusicLinkKind.track,
    title: 'Glass Harbour',
    artist: 'The Paper Lamps',
    durationSec: 200,
  ),
);

class _Picker implements InboxHost {
  List<Map<Object?, Object?>> picks = const [];

  @override
  bool get canPickImages => true;
  @override
  Future<List<Map<Object?, Object?>>> pickImages({int max = 10}) async => picks;
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

void main() {
  late PictureBench bench;
  late FakeLinkLookup lookup;
  late List<String> read;
  TideCodeItem? code;
  Completer<void>? held;
  final picker = _Picker();

  setUp(() {
    bench = PictureBench()..open();
    lookup = FakeLinkLookup();
    read = [];
    code = null;
    held = null;
  });
  tearDown(() => bench.close());

  Map<Object?, Object?> file(ImageIntake i) => {
    'kind': 'image',
    'status': i.status,
    'name': i.name,
    'path': i.path,
    'hash': i.hash,
    'mime': i.mimeType,
    'width': i.width,
    'height': i.height,
    'size': i.sizeBytes,
  };

  Future<(ProviderContainer, BuildContext)> pump(WidgetTester tester) async {
    final container = ProviderContainer(
      overrides: [
        activeSourceProvider.overrideWith((ref) async => bench.nav),
        keyValueStoreProvider.overrideWithValue(InMemoryStore()),
        secretStoreProvider.overrideWithValue(InMemoryStore()),
        activityLogProvider.overrideWith((ref) async => null),
        playbackEngineProvider.overrideWithValue(FakePlaybackEngine()),
        inboxRepositoryProvider.overrideWithValue(bench.repository),
        inboxImagesProvider.overrideWithValue(bench.images),
        inboxAccountsProvider.overrideWithValue(bench),
        inboxHostProvider.overrideWithValue(picker),
        musicLinkLookupProvider.overrideWithValue(lookup),
        tidePictureItemProvider.overrideWithValue((path) async {
          read.add(path);
          await held?.future;
          return code;
        }),
      ],
    );
    addTearDown(container.dispose);
    await tester.pumpWidget(
      UncontrolledProviderScope(
        container: container,
        child: MaterialApp(
          theme: yoinTheme(Brightness.light),
          home: const Scaffold(body: Text('wall')),
        ),
      ),
    );
    return (container, tester.element(find.text('wall')));
  }

  Future<void> settle(WidgetTester tester) async {
    for (var i = 0; i < 20; i++) {
      await tester.runAsync(() => Future<void>.delayed(const Duration(milliseconds: 1)));
      await tester.pump(const Duration(milliseconds: 50));
    }
  }

  InboxEntry only() => bench.repository.items.single.entry;

  testWidgets('one picture with a code is its song, kept as a pasted link is', (tester) async {
    final (container, context) = await pump(tester);
    final card = bench.picture('card');
    code = _harbour;
    var covered = 0;
    unawaited(takeInboxImages(container, context, [file(card)], origin: InboxOrigin.shared, onLink: () => covered++));
    await settle(tester);
    expect(only().kind, InboxKind.song);
    expect(only().linkUrl, _harbour.url);
    expect((only().title, only().artist), ('Glass Harbour', 'The Paper Lamps'));
    expect(lookup.reads, isEmpty, reason: 'the code said what it names: the link is not read again');
    expect(find.byType(ShareReceipt), findsOneWidget);
    expect(find.text('Glass Harbour'), findsOneWidget);
    expect(covered, 1);
    expect(File(card.path!).existsSync(), isFalse, reason: 'no picture was kept');
  });

  testWidgets('a picked picture is looked at too; the same song again is the entry already there', (tester) async {
    final (container, context) = await pump(tester);
    code = _harbour;
    for (var i = 0; i < 2; i++) {
      picker.picks = [file(bench.picture('pick$i'))];
      unawaited(pickInboxImages(container, context));
      await settle(tester);
      Navigator.of(tester.element(find.byType(ShareReceipt))).pop();
      await settle(tester);
    }
    expect(only().linkUrl, _harbour.url);
  });

  testWidgets('without a code, or with one whose song is not found, the picture is kept', (tester) async {
    final (container, context) = await pump(tester);
    final photo = bench.picture('photo');
    unawaited(takeInboxImages(container, context, [file(photo)], origin: InboxOrigin.pasted));
    await settle(tester);
    expect(read, [photo.path]);
    expect(only().kind, InboxKind.image);
    expect(bench.hashes(only().id), ['photo']);
    expect(find.byType(ShareReceipt), findsNothing);
  });

  testWidgets('several pictures are one entry of pictures: none is looked at for a code', (tester) async {
    final (container, context) = await pump(tester);
    code = _harbour;
    unawaited(
      takeInboxImages(container, context, [
        file(bench.picture('a')),
        file(bench.picture('b')),
      ], origin: InboxOrigin.shared),
    );
    await settle(tester);
    expect(read, isEmpty);
    expect(bench.hashes(only().id), ['a', 'b']);
  });

  testWidgets('a page that is gone meanwhile loses neither the song nor the picture', (tester) async {
    for (final found in [_harbour, null]) {
      final (container, context) = await pump(tester);
      held = Completer();
      code = found;
      unawaited(
        takeInboxImages(container, context, [
          file(bench.picture('late${found == null}')),
        ], origin: InboxOrigin.picked),
      );
      // The page goes; the app, and what it keeps, stays.
      await tester.pumpWidget(UncontrolledProviderScope(container: container, child: const SizedBox()));
      held!.complete();
      await settle(tester);
    }
    final kinds = {for (final i in bench.repository.items) i.entry.kind};
    expect(kinds, {InboxKind.song, InboxKind.image});
  });
}
