/// The tips that play on the app's real pages (Android ui/tips TipAlbumPageScenes, TipScrapbookScenes,
/// TipNowPlayingPageScenes, the redrawn TipLibraryScenes): the album page, the artist page, the scrapbook and
/// its About sheet, Library, Now Playing — each in a [DemoWorld] over the demo library. The dot touches the
/// page for real ([DemoFinger.tapPage]), so what answers is the page's own control.
library;

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../data/about/album_about_store.dart';
import '../data/albumabout/album_about_models.dart';
import '../data/albumabout/yoin_album_about.dart';
import '../data/memory/memory_store.dart';
import '../detail/album_about_sheet.dart' show AlbumAboutSheetBody;
import '../detail/album_detail_screen.dart';
import '../detail/detail_strings.dart';
import '../detail/scrapbook_focus.dart';
import '../data/release/release_marks.dart' show ReleaseKindFilter;
import '../library/library_screen.dart';
import '../library/library_view_model.dart';
import '../playback/local_ratings.dart';
import '../shell/bar_suppression.dart';
import '../shell/detail_chrome.dart';
import '../shell/shell_state.dart';
import '../shell/yoin_bottom_bar.dart';
import '../shell/yoin_section.dart';
import '../theme/tokens.dart';
import 'demo_data.dart';
import 'demo_phone.dart';
import 'demo_world.dart';
import 'tip_scene_parts.dart' show DemoSpring;

/// The window's one bar in its detail pose (the page's Play split), as a detail page has it.
/// A sheet that hides the bar (ChromeBarSuppression) sends it down, as the window's chrome does.
Widget demoDetailBar(BuildContext context) => Positioned(
  left: 0,
  right: 0,
  bottom: TipSceneTokens.barBottom,
  child: Consumer(
    builder: (context, ref, _) => DemoSpring(
      target: ref.watch(barSuppressedProvider) ? 1 : 0,
      builder: (context, away) => Opacity(
        opacity: (1 - away).clamp(0.0, 1.0),
        child: Transform.translate(
          offset: Offset(0, away * (BarTokens.height + TipSceneTokens.barBottom)),
          child: YoinBottomBar(
            selected: YoinSection.home,
            onSelect: (_) {},
            detailActions: ref.watch(topDetailActionsProvider),
          ),
        ),
      ),
    ),
  ),
);

/// Jump to an artist: on the album page the artist name under the title is a link; a tap and the artist's
/// page comes in from the side with their albums — the one this was, and the other.
class AlbumArtistLinkDemo extends StatefulWidget {
  const AlbumArtistLinkDemo({super.key, required this.playing});
  final bool playing;

  @override
  State<AlbumArtistLinkDemo> createState() => _AlbumArtistLinkDemoState();
}

class _AlbumArtistLinkDemoState extends State<AlbumArtistLinkDemo> {
  final GlobalKey<DemoWorldState> _world = GlobalKey();

  Future<void> _script(DemoFinger f) async {
    _world.currentState?.popToHome();
    await f.wait(1100);
    await f.moveToText(demoAlbums[0].artist);
    await f.wait(350);
    await f.tapPage();
    await f.lift();
    await f.wait(3000);
  }

  @override
  Widget build(BuildContext context) => DemoPhone(
    playing: widget.playing,
    script: _script,
    child: DemoWorld(
      key: _world,
      home: (_) => AlbumDetailScreen(albumId: demoAlbumId(0)),
      over: demoDetailBar,
    ),
  );
}

/// The demo album's own records: the listener's review, scores on three songs, a note on the second (Android
/// TipScrapbookScenes AlbumAboutDemo's data).
Future<void> _seedHarbourRecords(DemoWorldState world, {String review = _review}) async {
  final album = demoAlbumId(0);
  final tracks = demoAlbumTracks(0);
  const now = 1791000000000;
  await world.memory.setAlbumReview(album, review, nowMs: now);
  await LocalRatingStore(world.store).write(demoProfileId, {
    for (final (i, score) in [(0, 8.2), (1, 8.8), (3, 7.6)])
      tracks[i].id: LocalRating(
        profileId: demoProfileId,
        songId: tracks[i].id.rawId,
        provider: tracks[i].id.provider,
        rating: score,
        serverRating: serverRatingFor(score),
        updatedAt: now,
      ),
  });
  await world.memory.putSongNote(
    SongNote(
      id: 'tip-n-a1',
      trackId: tracks[1].id,
      albumId: album,
      content: _bassNote,
      createdAt: now,
      updatedAt: now,
      title: tracks[1].title ?? '',
      artist: demoAlbums[0].artist,
      positionMs: 64000,
    ),
  );
}

const _review = 'Late summer, windows down.'; // i18n-allow: demo note words
const _bassNote = 'The bass walks in here'; // i18n-allow: demo note words

/// Album About: the scrapbook's About card holds what is known of the record. A tap opens its sheet — the
/// production credits as a receipt, the paragraph — and the question field under them asks a follow-up: it is
/// asked (the dots think) and answered on a card of its own.
class AlbumAboutDemo extends StatefulWidget {
  const AlbumAboutDemo({super.key, required this.playing});
  final bool playing;

  @override
  State<AlbumAboutDemo> createState() => _AlbumAboutDemoState();
}

class _AlbumAboutDemoState extends State<AlbumAboutDemo> {
  final GlobalKey<DemoWorldState> _world = GlobalKey();

  static const _blurb =
      'Recorded over three evenings in a two-room studio on the bay, warm tape synths under a borrowed acoustic '
      'guitar.'; // i18n-allow: demo paragraph
  static const _question = 'Where was it recorded?'; // i18n-allow: demo ask
  static const _answerTitle = 'Bayside, in three evenings'; // i18n-allow: demo ask
  static const _answer = 'At Harbour Sound, a two-room studio by the water.'; // i18n-allow: demo ask

  static AlbumAboutEntry _row(String kind, String key, String answer) => AlbumAboutEntry(
    provider: demoAlbumId(0).provider,
    albumId: demoAlbumId(0).rawId,
    albumDisplay: demoAlbums[0].name,
    artistDisplay: demoAlbums[0].artist,
    kind: kind,
    entryKey: key,
    answerText: answer,
    createdAt: 1,
    updatedAt: 1,
  );

  static Future<void> _seed(DemoWorldState world) async {
    await _seedHarbourRecords(world);
    await demoAiReady(world);
    await AlbumAboutStore.shared(world.store).upsertAll([
      _row(
        YoinAlbumAbout.kindCanonical,
        YoinAlbumAbout.canonCredits,
        AlbumAiCredits(
          label: const ['Harbour Records'], // i18n-allow: demo credits
          producers: [demoAlbums[0].artist, 'Theo Lind'], // i18n-allow: demo credits
          mixing: const ['June Okafor'], // i18n-allow: demo credits
          recordedTime: 'Spring 2024', // i18n-allow: demo credits
        ).encode(),
      ),
      _row(YoinAlbumAbout.kindCanonical, YoinAlbumAbout.canonBlurb, _blurb),
    ]);
    // The page opens on its scrapbook, as from a note's album mention.
    world.container.read(scrapbookFocusRequestProvider.notifier).request(demoAlbumId(0));
  }

  /// Takes the demo's question away again (the loop starts over).
  Future<void> _forget() async {
    final world = _world.currentState;
    if (world == null) return;
    await AlbumAboutStore.shared(world.store).edit<void>((rows) {
      rows.removeWhere((_, row) => row.kind == YoinAlbumAbout.kindAsk);
      return (null, true);
    });
  }

  Future<void> _script(DemoFinger f) async {
    final about = DetailStrings.of(context).scrapAbout;
    _world.currentState?.popToHome();
    await _forget();
    await f.wait(1000);
    // The About card, by its heading (the paragraph under it runs long in a big font).
    await f.moveToText(about, fx: 1.4);
    await f.wait(250);
    await f.tapPage();
    await f.lift();
    await f.wait(1500);
    const field = ValueKey('albumAboutAskField');
    await f.moveToKey(field, fx: 0.4);
    await f.wait(300);
    // The words go in as the keyboard's would (no keyboard comes up over the tip), and Send asks.
    await f.tap(() => f.widgetKeyed<TextField>(field)?.controller?.text = _question);
    await f.wait(500);
    final ask = f.widgetKeyed<TextField>(field);
    ask?.onSubmitted?.call(ask.controller?.text ?? _question);
    await f.lift();
    await f.wait(1900);
    // The answer has come: up the sheet to it.
    await f.moveToPoint(0.5, 0.8);
    await f.scrollBy(f.scrollUnder((w) => w is AlbumAboutSheetBody), 0.5, 0.4, 700);
    await f.lift();
    await f.wait(3000);
  }

  @override
  Widget build(BuildContext context) => DemoPhone(
    playing: widget.playing,
    script: _script,
    child: DemoWorld(
      key: _world,
      setup: DemoWorldSetup(
        seed: _seed,
        ai: DemoAiClient(answer: '[TITLE]$_answerTitle[/TITLE]\n[ANSWER]$_answer[/ANSWER]'),
      ),
      home: (_) => AlbumDetailScreen(albumId: demoAlbumId(0)),
      over: demoDetailBar,
    ),
  );
}

/// The window's one bar in its nav pose, Library chosen.
Widget demoLibraryBar(BuildContext context) => const Positioned(
  left: 0,
  right: 0,
  bottom: TipSceneTokens.barBottom,
  child: YoinBottomBar(selected: YoinSection.library, onSelect: _none),
);

void _none(YoinSection _) {}

/// Filter by release type: Library › Albums keeps albums, singles and EPs, compilations on one shelf; its
/// kind chips narrow it. Singles & EPs, then Albums, then All again — the real chips on the real page.
class LibraryKindFilterDemo extends StatefulWidget {
  const LibraryKindFilterDemo({super.key, required this.playing});
  final bool playing;

  @override
  State<LibraryKindFilterDemo> createState() => _LibraryKindFilterDemoState();
}

class _LibraryKindFilterDemoState extends State<LibraryKindFilterDemo> {
  final GlobalKey<DemoWorldState> _world = GlobalKey();

  /// Library on screen, on its Albums view.
  static Future<void> _seed(DemoWorldState world) async {
    final container = world.container;
    container.read(shellSectionProvider.notifier).select(YoinSection.library);
    for (var i = 0; i < 40 && container.read(libraryViewModelProvider) is! LibraryContent; i++) {
      await Future<void>.delayed(const Duration(milliseconds: 25));
    }
    await container.read(libraryViewModelProvider.notifier).selectTab(LibraryTab.albums);
  }

  LibraryContent? get _content => switch (_world.currentState?.container.read(libraryViewModelProvider)) {
    final LibraryContent content => content,
    _ => null,
  };

  LibraryViewModel? get _library => _world.currentState?.container.read(libraryViewModelProvider.notifier);

  Future<void> _script(DemoFinger f) async {
    // Library › Albums, the whole shelf.
    if (_content case final content? when content.selected != LibraryTab.albums) {
      await _library?.selectTab(LibraryTab.albums);
    }
    _library?.selectAlbumKindFilter(ReleaseKindFilter.all);
    await f.wait(1000);
    for (final kind in [ReleaseKindFilter.singlesAndEps, ReleaseKindFilter.albums, ReleaseKindFilter.all]) {
      await f.moveToKey(ValueKey('library-kind-${kind.name}'));
      await f.wait(250);
      await f.tapPage();
      await f.wait(kind == ReleaseKindFilter.all ? 1200 : 1900);
    }
    await f.lift();
  }

  @override
  Widget build(BuildContext context) => DemoPhone(
    playing: widget.playing,
    script: _script,
    child: DemoWorld(
      key: _world,
      setup: const DemoWorldSetup(seed: _seed),
      home: (_) => const LibraryScreen(),
      over: demoLibraryBar,
    ),
  );
}
