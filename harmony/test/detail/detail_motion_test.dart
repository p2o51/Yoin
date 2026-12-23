import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/memory/memory_store.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/source/music_source.dart';
import 'package:yoin/detail/detail_routes.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/playback/playback_controller.dart';
import 'package:yoin/settings/ai_settings_screen.dart' show AiSpringSwap;
import 'package:yoin/theme/theme.dart';

import '../support/fake_playback_engine.dart';
import '../support/library_fake_source.dart';

final _album = LibraryFixtures.album(
  'al1',
  name: 'Blue',
  artist: 'Joni',
  tracks: [for (var i = 1; i <= 4; i++) LibraryFixtures.track('t$i', artist: 'Joni', number: i)],
);

MediaId _t(int i) => MediaId.subsonic('t$i');

final _artist = ArtistDetail(
  id: MediaId.subsonic('ar1'),
  name: 'Joni Mitchell',
  albums: [
    for (var i = 0; i < 4; i++)
      Album(
        id: MediaId.subsonic('ra$i'),
        name: i == 3 ? 'The EP' : 'Record $i',
        year: 1980 - i,
        releaseType: i == 3 ? ReleaseType.ep : ReleaseType.album,
      ),
  ],
);

/// Every song has ten timed lines.
class _LyricSource extends LibraryFakeSource implements MusicMetadata {
  _LyricSource() : super(albumDetails: {_album.id: _album}, artistDetails: {_artist.id: _artist});

  @override
  Set<Capability> get capabilities => {...super.capabilities, Capability.lyrics};

  @override
  MusicMetadata get metadata => this;

  @override
  Future<TrackNames?> alternateNames(Track track) async => null;

  @override
  Future<Lyrics?> getLyrics(Track track) async =>
      SyncedLyrics([for (var i = 0; i < 10; i++) LyricLine(1000 * (i + 1), 'line $i')]);
}

SongNote _note(String id, int track, {int? at}) => SongNote(
  id: id,
  trackId: _t(track),
  albumId: _album.id,
  content: 'note $id',
  createdAt: 0,
  updatedAt: 0,
  positionMs: at,
);

Future<void> _settle(WidgetTester tester) async {
  for (var i = 0; i < 20; i++) {
    await tester.pump(const Duration(milliseconds: 100));
  }
}

Future<void> _midway(WidgetTester tester, [int ms = 60]) async {
  await tester.pump();
  await tester.pump(const Duration(milliseconds: 16));
  await tester.pump(Duration(milliseconds: ms));
}

Future<void> _close(WidgetTester tester) async {
  await tester.pumpWidget(const SizedBox());
  await tester.pump(const Duration(milliseconds: 1));
  await tester.pump(const Duration(milliseconds: 1));
}

Future<void> _open(WidgetTester tester, MemoryStore store, void Function(BuildContext) open) async {
  tester.view.physicalSize = const Size(420, 1600);
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.reset);
  final c = ProviderContainer(
    overrides: [
      activeSourceProvider.overrideWith((ref) async => _LyricSource()),
      keyValueStoreProvider.overrideWithValue(InMemoryStore()),
      secretStoreProvider.overrideWithValue(InMemoryStore()),
      activityLogProvider.overrideWith((ref) async => null),
      memoryStoreProvider.overrideWith((ref) async => store),
      playbackEngineProvider.overrideWithValue(FakePlaybackEngine()),
    ],
  );
  addTearDown(c.dispose);
  c.listen(playbackControllerProvider, (_, _) {});
  await tester.pumpWidget(
    UncontrolledProviderScope(
      container: c,
      child: MaterialApp(
        theme: yoinTheme(Brightness.light),
        home: Builder(
          builder: (context) => Scaffold(
            body: Center(
              child: TextButton(onPressed: () => open(context), child: const Text('open')),
            ),
          ),
        ),
      ),
    ),
  );
  await tester.tap(find.text('open'));
  await _settle(tester);
}

Future<void> _openScrapbook(WidgetTester tester, MemoryStore store) async {
  await _open(tester, store, (context) => DetailRoutes.openAlbum(context, _album.id));
  await tester.drag(find.byType(PageView), const Offset(-400, 0), warnIfMissed: false);
  await _settle(tester);
}

void main() {
  MemoryStore memories() => MemoryStore(InMemoryStore(), profileId: 'p');

  testWidgets('should_crossFadeTheReleases_andSpringTheirHeight_when_theFilterChanges', (tester) async {
    await _open(tester, memories(), (context) => DetailRoutes.openArtist(context, _artist.id));
    final albums = find.text('Albums');
    final list = find.byType(AiSpringSwap);
    final tall = tester.getSize(list).height;
    await tester.tap(albums);
    await _midway(tester, 40);
    expect(find.text('The EP'), findsOneWidget, reason: 'the old rows are fading out');
    final between = tester.getSize(list).height;
    await _settle(tester);
    final low = tester.getSize(list).height;
    expect(find.text('The EP'), findsNothing);
    expect(low, lessThan(tall - 20));
    expect(between, inExclusiveRange(low, tall));
    await _close(tester);
  });

  testWidgets('should_moveThePapersOver_when_aSongGetsItsFirstNote_andLosesIt', (tester) async {
    final store = memories();
    await store.setAlbumReview(_album.id, 'Late-night record.', nowMs: 1);
    await store.putSongNote(_note('a', 1));
    await store.putSongNote(_note('c', 3));
    await _openScrapbook(tester, store);
    double top() => tester.getTopLeft(find.text('note c')).dy;
    final before = top();
    unawaited(store.putSongNote(_note('b', 2)));
    // The store's word reaches the page over a few microtasks.
    await tester.pump();
    await tester.pump();
    expect(top(), closeTo(before, 2), reason: 'shown where it was');
    await tester.pump(const Duration(milliseconds: 16));
    await tester.pump(const Duration(milliseconds: 60));
    final between = top();
    final opacity = tester
        .widgetList<FadeTransition>(find.ancestor(of: find.text('note b'), matching: find.byType(FadeTransition)))
        .fold<double>(1, (a, f) => a * f.opacity.value);
    expect(opacity, inExclusiveRange(0, 1));
    await _settle(tester);
    final after = top();
    expect(after, greaterThan(before + 40));
    expect(between, inExclusiveRange(before, after));

    unawaited(store.deleteSongNote('b'));
    await tester.pump();
    await _midway(tester);
    expect(find.text('note b'), findsOneWidget, reason: 'fading out where it was');
    expect(top(), inExclusiveRange(before, after));
    await _settle(tester);
    expect(find.text('note b'), findsNothing);
    expect(top(), closeTo(before, 0.5));
    await _close(tester);
  });

  testWidgets('should_unfoldTheLyricLines_andSpringTheSheet_when_allLyricsIsTapped', (tester) async {
    final store = memories();
    await store.setAlbumReview(_album.id, 'Late-night record.', nowMs: 1);
    await store.putSongNote(_note('a', 2, at: 1500));
    await _openScrapbook(tester, store);
    await tester.longPress(find.text('Song t2').first);
    await _settle(tester);
    await tester.tap(find.text('Note · 1'));
    await _settle(tester);
    expect(find.text('line 9'), findsNothing);
    double sheet() => tester.getSize(find.byType(BottomSheet)).height;
    final low = sheet();
    await tester.tap(find.text('All lyrics'));
    await _midway(tester);
    final between = sheet();
    await _settle(tester);
    final tall = sheet();
    expect(find.text('line 9'), findsOneWidget);
    expect(between, inExclusiveRange(low, tall));
    await tester.tap(find.text('Notes only'));
    await _midway(tester);
    expect(find.text('line 9'), findsOneWidget, reason: 'folding away');
    expect(sheet(), inExclusiveRange(low, tall));
    await _settle(tester);
    expect(find.text('line 9'), findsNothing);
    expect(sheet(), closeTo(low, 1));
    await _close(tester);
  });
}
