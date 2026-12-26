// What was seen going wrong between two states on the HarmonyOS PC (recorded 2026-12-23), frame by frame.
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/desktop/desktop_now_playing.dart';
import 'package:yoin/desktop/desktop_page_actions.dart';
import 'package:yoin/desktop/desktop_player_bar.dart';
import 'package:yoin/desktop/desktop_shell_host.dart';
import 'package:yoin/detail/album_desktop_hero.dart';
import 'package:yoin/detail/album_desktop_page.dart';
import 'package:yoin/detail/album_hero_marks.dart';
import 'package:yoin/detail/detail_routes.dart';
import 'package:yoin/detail/detail_track_rows.dart';
import 'package:yoin/home/home_edit.dart';
import 'package:yoin/home/home_screen.dart';
import 'package:yoin/library/library_screen.dart';
import 'package:yoin/memories/memory_rate_sheet.dart';
import 'package:yoin/shell/shell_state.dart';
import 'package:yoin/shell/yoin_section.dart';
import 'package:yoin/ui/component/cover_art.dart';

import '../support/nowplaying_fakes.dart';
import 'desktop_harness.dart';

const _frame = Duration(milliseconds: 16);

DesktopShellControls _controls(WidgetTester tester) =>
    tester.widget<DesktopShellHost>(find.byType(DesktopShellHost)).controls;

/// How opaque [finder] shows: every Opacity above it.
double _alpha(WidgetTester tester, Finder finder) {
  if (finder.evaluate().isEmpty) return 0;
  var alpha = 1.0;
  finder.evaluate().first.visitAncestorElements((e) {
    if (e.widget case Opacity(:final opacity)) alpha *= opacity;
    if (e.widget case Offstage(offstage: true)) alpha = 0;
    return true;
  });
  return alpha;
}

void main() {
  testWidgets('should_neverShowTwoPagesAtOnce_when_anAlbumOpensAndCloses', (tester) async {
    final app = await pumpDesktopApp(tester);
    final home = find.byType(HomeScreen, skipOffstage: false);
    final album = find.byType(AlbumDesktopPage, skipOffstage: false);
    Future<void> watch() async {
      for (var i = 0; i < 40; i++) {
        await tester.pump(_frame);
        final both = [_alpha(tester, home), _alpha(tester, album)]..sort();
        expect(both.first, lessThan(0.3), reason: 'frame $i: $both');
      }
    }

    fire(DetailRoutes.openAlbum(desktopNavigatorContext(), desktopAlbum().id));
    await watch();
    await desktopFrames(tester, 30);
    expect(_alpha(tester, album), 1);
    await tester.tap(find.byTooltip('Back').first);
    await watch();
    expect(_alpha(tester, home), 1);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_coverThePageBeforeItsOwnCoverShows_when_focusOpensAndCloses', (tester) async {
    final app = await pumpDesktopApp(tester);
    final focus = find.byType(DesktopFocus);
    double cover() => _alpha(tester, find.descendant(of: focus, matching: find.byType(CoverArt)));
    double room() => _alpha(tester, find.descendant(of: focus, matching: find.byType(Material)));
    Future<void> watch() async {
      for (var i = 0; i < 60; i++) {
        await tester.pump(_frame);
        // The page shows through whatever the room leaves: never together with the room's own cover.
        if (cover() > 0) expect(room(), 1, reason: 'frame $i');
      }
    }

    _controls(tester).focusOpen = true;
    await watch();
    expect(cover(), 1);
    _controls(tester).focusOpen = false;
    await watch();
    expect(focus, findsNothing);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_carryPlayAndShuffleWithThePage_when_anAlbumOpens', (tester) async {
    final app = await pumpDesktopApp(tester);
    fire(DetailRoutes.openAlbum(desktopNavigatorContext(), desktopAlbum().id));
    for (var i = 0; i < 40; i++) {
      await tester.pump(_frame);
      final keys = find.byType(DesktopPagePlayActions, skipOffstage: false);
      if (keys.evaluate().isEmpty) continue;
      expect(_alpha(tester, keys), _alpha(tester, find.byType(AlbumDesktopPage, skipOffstage: false)));
    }
    await desktopFrames(tester, 30);
    expect(find.byType(DesktopPagePlayActions), findsOneWidget);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_carryTheHeroAndLeaveTheClickedSongInPlace_when_theScrapbookOpensAndCloses', (tester) async {
    final app = await pumpDesktopApp(tester);
    fire(DetailRoutes.openAlbum(desktopNavigatorContext(), desktopAlbum().id));
    await desktopFrames(tester, 40);
    final hero = find.byType(AlbumDesktopHero);
    Finder inHero(Type type) => find.descendant(of: hero, matching: find.byType(type));
    final row = find.byType(AlbumTrackRow).at(2);
    final pieces = [inHero(CoverArt), inHero(AlbumScoreEmblem), inHero(AlbumLastPlayBlock)];
    // Where each piece stands from the cover (the page itself scrolls).
    List<Offset> places() => [for (final p in pieces) tester.getTopLeft(p) - tester.getTopLeft(pieces.first)];
    final atRest = places();
    final songAt = tester.getTopLeft(row).dy;
    final coverAt = tester.getSize(pieces.first).width;

    Future<void> watch() async {
      var last = places();
      var side = tester.getSize(pieces.first).width;
      for (var i = 0; i < 120; i++) {
        await tester.pump(const Duration(milliseconds: 8));
        final now = places();
        for (final (k, at) in now.indexed) {
          expect((at - last[k]).distance, lessThan(60), reason: 'frame $i, piece $k: ${last[k]} → $at');
        }
        final width = tester.getSize(pieces.first).width;
        expect((width - side).abs(), lessThan(12), reason: 'frame $i: the cover shrinks, it does not switch');
        expect(tester.getTopLeft(row).dy, moreOrLessEquals(songAt, epsilon: 1), reason: 'frame $i: the song clicked');
        last = now;
        side = width;
      }
    }

    await tester.tap(row);
    await tester.pump();
    await watch();
    expect(tester.getSize(pieces.first).width, lessThan(coverAt), reason: 'stacked beside the scrapbook');
    expect(places()[2].dx, moreOrLessEquals(0, epsilon: 1));
    await tester.tap(find.byKey(const ValueKey('desktop-scrapbook-close')));
    await tester.pump();
    await watch();
    await desktopFrames(tester, 20);
    for (final (k, at) in places().indexed) {
      expect((at - atRest[k]).distance, lessThan(1), reason: 'piece $k is back');
    }
    expect(tester.takeException(), isNull);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_keepHomesLayout_when_theLibraryTakesTheWindow', (tester) async {
    final app = await pumpDesktopApp(tester);
    final home = find.byType(HomeScreen, skipOffstage: false);
    final before = tester.getSize(home);
    final widths = <double>[];
    app.container.read(shellSectionProvider.notifier).select(YoinSection.library);
    for (var i = 0; i < 40; i++) {
      await tester.pump(_frame);
      if (home.evaluate().isNotEmpty) expect(tester.getSize(home), before, reason: 'frame $i');
      final both = [_alpha(tester, home), _alpha(tester, find.byType(LibraryScreen, skipOffstage: false))]..sort();
      expect(both.first, lessThan(0.3), reason: 'frame $i: $both');
      if (i > 0) widths.add(tester.getSize(find.byType(LibraryScreen)).width);
    }
    expect(widths.toSet(), hasLength(1), reason: 'the Library keeps its columns while the rail closes');
    // Back: Home takes the room it now has.
    app.container.read(shellSectionProvider.notifier).select(YoinSection.home);
    await desktopFrames(tester, 40);
    expect(tester.getSize(home), before);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_keepTheCoverAlone_when_theNextSongsLyricsAreStillRead', (tester) async {
    final app = await pumpDesktopApp(tester);
    final tracks = desktopTracks();
    // t5, t6: no lyrics.
    app.player.emit(playingState(tracks, index: 5));
    _controls(tester).focusOpen = true;
    await desktopFrames(tester, 60);
    final cover = find.descendant(of: find.byType(DesktopFocus), matching: find.byType(CoverArt)).first;
    final alone = tester.getSize(cover).width;
    app.player.emit(playingState(tracks, index: 6));
    for (var i = 0; i < 30; i++) {
      await tester.pump(i == 0 ? Duration.zero : _frame);
      expect(tester.getSize(cover).width, alone, reason: 'frame $i');
    }
    // A song with lyrics: the cover glides to its place beside them.
    app.player.emit(playingState(tracks, index: 4));
    final widths = <double>{};
    for (var i = 0; i < 60; i++) {
      await tester.pump(_frame);
      widths.add(tester.getSize(cover).width);
    }
    expect(find.byType(DesktopFollowingLyrics), findsOneWidget);
    expect(widths.length, greaterThan(5));
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_crossFadeThePlayerBar_when_editHomeOpens', (tester) async {
    final app = await pumpDesktopApp(tester);
    app.container.read(homeEditProvider.notifier).enter();
    await tester.pump();
    await tester.pump(_frame);
    await tester.pump(_frame);
    expect(find.byType(DesktopPlayerBar), findsNWidgets(2));
    await desktopFrames(tester, 40);
    expect(find.byType(DesktopPlayerBar), findsOneWidget);
    await finishDesktopApp(tester, app);
  });

  testWidgets('should_keepFocussCoverStill_when_theFirstLyricsArrive', (tester) async {
    DesktopFakeSource.lyricsDelay = const Duration(seconds: 2);
    addTearDown(() => DesktopFakeSource.lyricsDelay = null);
    final app = await pumpDesktopApp(tester, playing: false);
    app.player.emit(playingState(desktopTracks(), index: 4));
    _controls(tester).focusOpen = true;
    await desktopFrames(tester, 60);
    final cover = find.descendant(of: find.byType(DesktopFocus), matching: find.byType(CoverArt)).first;
    final before = tester.getRect(cover);
    for (var i = 0; i < 120; i++) {
      await tester.pump(_frame);
      expect(tester.getRect(cover), before, reason: 'frame $i');
    }
    await finishDesktopApp(tester, app);
  });
}
