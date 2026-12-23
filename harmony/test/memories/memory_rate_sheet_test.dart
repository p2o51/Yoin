import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/notes/editor/note_editor_controller.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/memory/memory_store.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/data/profile/profile.dart';
import 'package:yoin/data/profile/profile_repository.dart';
import 'package:yoin/memories/memory_rate_sheet.dart';
import 'package:yoin/memories/palette/memory_palette.dart';
import 'package:yoin/platform/storage/stores.dart';

import '../support/library_fake_source.dart';

const _creds = SubsonicCredentials(baseUrl: 'https://m.test', username: 'u', password: 'p');

void main() {
  late InMemoryStore kv;
  late ProfileRepository repo;
  late Profile profile;
  final album = MediaId.subsonic('al');

  setUp(() async {
    kv = InMemoryStore();
    repo = ProfileRepository(kv, InMemoryStore());
    profile = await repo.add(provider: MediaId.providerSubsonic, displayName: 'Home', credentials: _creds);
  });

  Future<void> pumpSheet(WidgetTester tester) async {
    final source = LibraryFakeSource();
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          keyValueStoreProvider.overrideWithValue(kv),
          profileRepositoryProvider.overrideWithValue(repo),
          activeSourceProvider.overrideWith((ref) async => source),
        ],
        child: MaterialApp(
          home: Builder(
            builder: (context) => Scaffold(
              body: TextButton(
                onPressed: () =>
                    showAlbumRateSheet(context, albumId: album, albumName: 'Blue', palette: MemoryPaletteSamples.m1),
                child: const Text('open'),
              ),
            ),
          ),
        ),
      ),
    );
    await tester.pump();
    await tester.tap(find.text('open'));
    await tester.pumpAndSettle();
  }

  testWidgets('should_saveReview_when_sheetClosed', (tester) async {
    await pumpSheet(tester);
    await tester.enterText(find.byType(TextField), 'Rain on the window.');
    await tester.pump();
    // Closing the sheet saves (there is no Save button).
    Navigator.of(tester.element(find.byType(AlbumRateSheet))).pop();
    await tester.pumpAndSettle();

    final row = await MemoryStore(kv, profileId: profile.id).albumRating(album);
    expect(row?.review, 'Rain on the window.');
  });

  testWidgets('should_keepReview_when_closedUntouched', (tester) async {
    await MemoryStore(kv, profileId: profile.id).setAlbumReview(album, 'Kept.', nowMs: 1);
    await pumpSheet(tester);
    expect(find.text('Kept.'), findsOneWidget);
    Navigator.of(tester.element(find.byType(AlbumRateSheet))).pop();
    await tester.pumpAndSettle();

    final row = await MemoryStore(kv, profileId: profile.id).albumRating(album);
    expect(row?.review, 'Kept.');
    expect(row?.reviewUpdatedAt, 1);
  });

  testWidgets('should_holdAndKeepAndroidMarkup_when_reviewClosedUntouched', (tester) async {
    const review = '# 天堂\n- 吉他像雾\n**后来**在 [@Andromeda](yoin:track/applemusic:1445555555?a=Weyes%20Blood) 里 _轻_';
    await MemoryStore(kv, profileId: profile.id).setAlbumReview(album, review, nowMs: 1);
    await pumpSheet(tester);
    // The field edits the stored text as written: the markup, not its drawing.
    expect((tester.widget<TextField>(find.byType(TextField)).controller! as NoteEditorController).storedText, review);
    Navigator.of(tester.element(find.byType(AlbumRateSheet))).pop();
    await tester.pumpAndSettle();

    final row = await MemoryStore(kv, profileId: profile.id).albumRating(album);
    expect(row?.review, review);
    expect(row?.reviewUpdatedAt, 1);
  });

  testWidgets('should_storeScore_when_barDragged', (tester) async {
    await pumpSheet(tester);
    final bar = find.byWidgetPredicate((w) => w is Semantics && (w.properties.slider ?? false));
    final box = tester.getRect(bar);
    await tester.dragFrom(Offset(box.left + 4, box.center.dy), Offset(box.width * 0.85 - 4, 0));
    await tester.pumpAndSettle();

    final row = await MemoryStore(kv, profileId: profile.id).albumRating(album);
    expect(row?.rating, closeTo(8.5, 0.11));
    Navigator.of(tester.element(find.byType(AlbumRateSheet))).pop();
    await tester.pumpAndSettle();
  });

  group('the bar', () {
    late List<double> rated;
    late List<bool> active;
    late double? shown;
    late int cancelled;

    /// The bar inside a list, as in both sheets: a vertical swipe over it scrolls.
    Future<Rect> pumpBar(WidgetTester tester) async {
      rated = [];
      active = [];
      shown = 7;
      cancelled = 0;
      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: StatefulBuilder(
              builder: (context, setState) => ListView(
                children: [
                  const SizedBox(height: 200),
                  HorizontalRatingBar(
                    rating: shown,
                    fill: Colors.teal,
                    onFill: Colors.white,
                    onChanged: (v) => setState(() => shown = v),
                    onActive: active.add,
                    onRated: rated.add,
                    onCancelled: () => cancelled++,
                  ),
                  const SizedBox(height: 2000),
                ],
              ),
            ),
          ),
        ),
      );
      return tester.getRect(find.byType(HorizontalRatingBar));
    }

    testWidgets('should_keepTheScore_when_aScrollStartsOnTheBar', (tester) async {
      final bar = await pumpBar(tester);
      await tester.dragFrom(bar.center, const Offset(0, -120));
      await tester.pumpAndSettle();
      expect(rated, isEmpty);
      expect(shown, 7);
      // Held first (past the tap's 100 ms), then scrolled.
      final after = tester.getRect(find.byType(HorizontalRatingBar));
      final finger = await tester.startGesture(after.center);
      await tester.pump(const Duration(milliseconds: 300));
      await finger.moveBy(const Offset(0, 60));
      await finger.moveBy(const Offset(0, 60));
      await finger.up();
      await tester.pumpAndSettle();
      expect(rated, isEmpty);
      expect(shown, 7);
      expect(active, isEmpty);
    });

    testWidgets('should_keepTheScore_when_aQuickSlantedSwipeArrivesAsOneStep', (tester) async {
      final bar = await pumpBar(tester);
      final finger = await tester.startGesture(bar.center);
      // Past both touch slops at once, mostly upwards.
      await finger.moveBy(const Offset(24, -90));
      await finger.moveBy(const Offset(20, -90));
      await finger.up();
      await tester.pumpAndSettle();
      expect(rated, isEmpty);
      expect(shown, 7);
      expect(tester.getTopLeft(find.byType(HorizontalRatingBar)).dy, lessThan(bar.top), reason: 'the list scrolled');
    });

    testWidgets('should_rateOnce_when_tappedQuicklyOrSlowly', (tester) async {
      final bar = await pumpBar(tester);
      final at = Offset(bar.left + bar.width * 0.5, bar.center.dy);
      await tester.tapAt(at);
      expect(rated, [5.0]);
      final finger = await tester.startGesture(at);
      await tester.pump(const Duration(milliseconds: 300));
      expect(rated, hasLength(1), reason: 'a press alone is no rating');
      await finger.up();
      await tester.pump();
      expect(rated, [5.0, 5.0]);
    });

    testWidgets('should_rateOnTheLift_when_draggedSideways', (tester) async {
      final bar = await pumpBar(tester);
      final finger = await tester.startGesture(Offset(bar.left + bar.width * 0.2, bar.center.dy));
      await finger.moveBy(Offset(bar.width * 0.3, 0));
      await finger.moveBy(Offset(bar.width * 0.3, 0));
      await tester.pump();
      expect(shown, closeTo(8, 0.11));
      expect(rated, isEmpty);
      expect(active, [true]);
      await finger.up();
      await tester.pump();
      expect(rated.single, closeTo(8, 0.11));
      expect(active, [true, false]);
    });

    testWidgets('should_keepNothing_when_theSystemTakesTheDrag', (tester) async {
      final bar = await pumpBar(tester);
      final finger = await tester.startGesture(Offset(bar.left + bar.width * 0.2, bar.center.dy));
      await finger.moveBy(Offset(bar.width * 0.3, 0));
      await finger.moveBy(Offset(bar.width * 0.3, 0));
      await finger.cancel();
      await tester.pump();
      expect(rated, isEmpty);
      expect(cancelled, 1);
      expect(active, [true, false], reason: 'the lift comes down');
    });
  });
}
