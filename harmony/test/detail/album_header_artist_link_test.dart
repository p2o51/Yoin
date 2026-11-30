// Regression for the owner's 2026-11-27 report ("tapping the artist name under the album title doesn't open the
// artist page", an Apple Music album; Android AlbumHeaderArtistLinkTest): the header's artist name is a link to
// the page(s) albumArtistLinks names, on the phone and the tablet layouts alike; several pages drop a chooser
// under the meta line; no page leaves the name plain.
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/detail/artist_detail_screen.dart';
import 'package:yoin/detail/detail_routes.dart';
import 'package:yoin/detail/detail_share.dart';
import 'package:yoin/detail/reshape_scaffold.dart';
import 'package:yoin/platform/share/text_share.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/playback/playback_controller.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/ui/adaptive/yoin_window_info.dart';

import '../support/fake_playback_engine.dart';
import '../support/library_fake_source.dart';
import '../support/link_fakes.dart';

Album _album({
  required String artist,
  MediaId? artistId,
  List<ArtistCredit> credits = const [],
  MediaId? trackArtistId,
}) => Album(
  id: MediaId.subsonic('al1'),
  name: 'The College Dropout',
  artist: artist,
  artistId: artistId,
  coverArt: CoverSourceRelative('al1'),
  year: 2004,
  artistCredits: credits,
  tracks: [
    Track(id: MediaId.subsonic('t1'), title: 'Intro', artist: artist, artistId: trackArtistId, trackNumber: 1, durationSec: 19),
    Track(
      id: MediaId.subsonic('t2'),
      title: "We Don't Care",
      artist: artist,
      artistId: trackArtistId,
      trackNumber: 2,
      durationSec: 239,
    ),
  ],
  songCount: 2,
);

Future<void> _open(WidgetTester tester, Album album, {Size window = const Size(412, 915)}) async {
  tester.view.devicePixelRatio = 1;
  tester.view.physicalSize = window;
  addTearDown(tester.view.reset);
  DetailShare.resetForTest();
  final c = ProviderContainer(
    overrides: [
      activeSourceProvider.overrideWith((ref) async => LibraryFakeSource(albumDetails: {album.id: album})),
      textShareProvider.overrideWithValue(RecordingTextShare()),
      keyValueStoreProvider.overrideWithValue(InMemoryStore()),
      secretStoreProvider.overrideWithValue(InMemoryStore()),
      activityLogProvider.overrideWith((ref) async => null),
      playbackEngineProvider.overrideWithValue(FakePlaybackEngine()),
    ],
  );
  addTearDown(c.dispose);
  c.listen(playbackControllerProvider, (_, _) {});
  await tester.pumpWidget(
    UncontrolledProviderScope(
      container: c,
      child: MaterialApp(
        // No InkSparkle: this toolchain can't load its shader (the first ink of a suite throws).
        theme: yoinTheme(Brightness.light).copyWith(splashFactory: NoSplash.splashFactory),
        // The window the page lays out for (Compact phone, Medium tablet), as the app root provides it.
        builder: (context, child) => YoinWindowScope.measured(child: child!),
        home: Builder(
          builder: (context) => Scaffold(
            body: Center(
              child: TextButton(onPressed: () => DetailRoutes.openAlbum(context, album.id), child: const Text('open')),
            ),
          ),
        ),
      ),
    ),
  );
  await tester.tap(find.text('open'));
  await _settle(tester);
}

Future<void> _settle(WidgetTester tester) async {
  for (var i = 0; i < 20; i++) {
    await tester.pump(const Duration(milliseconds: 100));
  }
}

/// Unmounts the pages inside the test body (they unregister from the bar a frame later).
Future<void> _close(WidgetTester tester) async {
  await tester.pumpWidget(const SizedBox());
  await tester.pump(const Duration(milliseconds: 1));
  await tester.pump(const Duration(milliseconds: 1));
}

Finder _headerText(String text) =>
    find.descendant(of: find.byType(DetailBarHeader), matching: find.text(text, findRichText: true));

MediaId? _openedArtist(WidgetTester tester) {
  final pages = find.byType(ArtistDetailScreen);
  return pages.evaluate().isEmpty ? null : tester.widget<ArtistDetailScreen>(pages).artistId;
}

void main() {
  testWidgets('should_openTheArtistPage_when_theHeadersArtistNameIsTappedOnAPhone', (tester) async {
    await _open(tester, _album(artist: 'Kanye West', artistId: MediaId.subsonic('ar-kanye')));

    await tester.tap(_headerText('Kanye West'));
    await _settle(tester);

    expect(_openedArtist(tester), MediaId.subsonic('ar-kanye'));
    await _close(tester);
  });

  testWidgets('should_openTheArtistPage_when_theHeadersArtistNameIsTappedOnATablet', (tester) async {
    // No album artist id (an Apple Music library album without its `artists`): the tracks' agreed artist.
    await _open(
      tester,
      _album(artist: 'Kanye West', trackArtistId: MediaId.subsonic('ar-tracks')),
      window: const Size(800, 1280),
    );

    await tester.tap(_headerText('Kanye West'));
    await _settle(tester);

    expect(_openedArtist(tester), MediaId.subsonic('ar-tracks'));
    await _close(tester);
  });

  testWidgets('should_sayGoToArtist_when_theNameIsALink', (tester) async {
    final semantics = tester.ensureSemantics();
    await _open(tester, _album(artist: 'Kanye West', artistId: MediaId.subsonic('ar-kanye')));

    expect(
      tester.getSemantics(_headerText('Kanye West')),
      isSemantics(label: 'Kanye West', isButton: true, hasTapAction: true, onTapHint: 'Go to artist'),
    );
    semantics.dispose();
    await _close(tester);
  });

  testWidgets('should_offerEachArtist_when_theAlbumIsCreditedToSeveral', (tester) async {
    final jay = MediaId.subsonic('ar-jay');
    final ye = MediaId.subsonic('ar-ye');
    await _open(
      tester,
      _album(
        artist: 'JAY-Z',
        artistId: jay,
        credits: [ArtistCredit('JAY-Z', jay), ArtistCredit('Kanye West', ye)],
      ),
    );

    await tester.tap(_headerText('JAY-Z'));
    await _settle(tester);
    // Nothing opens until one is picked; the chooser hangs under the meta line, one row per artist.
    expect(_openedArtist(tester), isNull);
    final headerBottom = tester.getRect(_headerText('JAY-Z')).bottom;
    final row = find.text('Kanye West');
    expect(row, findsOneWidget);
    expect(find.text('JAY-Z'), findsNWidgets(2));
    expect(tester.getRect(row).top, greaterThan(headerBottom));

    await tester.tap(row);
    await _settle(tester);

    expect(_openedArtist(tester), ye);
    await _close(tester);
  });

  testWidgets('should_leaveTheNamePlain_when_noArtistPageIsKnown', (tester) async {
    final semantics = tester.ensureSemantics();
    await _open(tester, _album(artist: 'Various Artists'));

    final name = _headerText('Various Artists');
    expect(name, findsOneWidget);
    expect(tester.getSemantics(name).getSemanticsData().flagsCollection.isButton, isFalse);
    await tester.tap(name);
    await _settle(tester);

    expect(_openedArtist(tester), isNull);
    semantics.dispose();
    await _close(tester);
  });
}
