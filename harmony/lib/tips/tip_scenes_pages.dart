/// The tips that play on the app's real pages (Android ui/tips TipAlbumPageScenes, TipScrapbookScenes,
/// TipNowPlayingPageScenes, the redrawn TipLibraryScenes): the album page, the artist page, the scrapbook and
/// its About sheet, Library, Now Playing — each in a [DemoWorld] over the demo library. The dot touches the
/// page for real ([DemoFinger.tapPage]), so what answers is the page's own control.
library;

import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/material.dart' hide RepeatMode;
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../data/about/album_about_store.dart';
import '../data/albumabout/album_about_models.dart';
import '../data/albumabout/yoin_album_about.dart';
import '../data/memory/memory_store.dart';
import '../detail/album_about_sheet.dart' show AlbumAboutSheetBody;
import '../data/albumlink/album_link_store.dart';
import '../detail/album_detail_screen.dart';
import '../detail/detail_strings.dart';
import '../detail/scrapbook_focus.dart';
import '../data/release/release_marks.dart' show ReleaseKindFilter;
import '../data/model/model.dart';
import '../library/library_screen.dart';
import '../notes/editor/note_markup_field.dart';
import '../nowplaying/note_logic.dart' show formatNotePosition;
import '../nowplaying/now_playing_screen.dart';
import '../nowplaying/nowplaying_strings.dart';
import '../nowplaying/overlay_controller.dart';
import '../nowplaying/share_content.dart';
import '../nowplaying/share_sheet.dart' show showShareSheet;
import '../nowplaying/playhead_clock.dart';
import '../platform/playback/playback_engine.dart' show PlaybackPhase;
import '../playback/now_playing_state.dart';
import '../playback/playhead.dart';
import '../theme/playback_theme.dart';
import '../ui/adaptive/yoin_window_info.dart';
import '../ui/component/expressive/expressive_split_button.dart';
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

/// The demo song (Slow Light, Harbour Lights' first) as Now Playing plays it.
final Track demoNowPlayingTrack = () {
  final t = demoAlbumTracks(0).first;
  return Track(
    id: t.id,
    title: t.title,
    artist: t.artist,
    artistId: t.artistId,
    album: t.album,
    albumId: t.albumId,
    coverArt: t.coverArt,
    durationSec: demoSongMs ~/ 1000,
    trackNumber: 1,
    year: 2024,
    isStarred: true,
  );
}();

/// The demo song's length and where the demo picks it up.
const int demoSongMs = 214000;
const int demoStartMs = 58000;

/// The player with the demo song on, playing.
NowPlayingState demoPlayingState() => NowPlayingState(
  queue: [demoNowPlayingTrack],
  index: 0,
  phase: PlaybackPhase.ready,
  isPlaying: true,
  playWhenReady: true,
  durationMs: demoSongMs,
  positionMs: demoStartMs,
  repeat: RepeatMode.all,
);

/// The real Now Playing screen, open over the phone and Expanded (its detail pages, Android
/// DemoNowPlayingScreen), in the playing cover's colours as the app's playback theme gives it. The song's
/// playhead runs from [demoStartMs] as the player's would, a sample every half second.
class DemoNowPlayingHost extends ConsumerStatefulWidget {
  const DemoNowPlayingHost({super.key, this.expanded = true});

  final bool expanded;

  @override
  ConsumerState<DemoNowPlayingHost> createState() => DemoNowPlayingHostState();
}

class DemoNowPlayingHostState extends ConsumerState<DemoNowPlayingHost> with TickerProviderStateMixin {
  late final NowPlayingOverlayController controller = NowPlayingOverlayController(vsync: this);
  Timer? _ticks;
  int _positionMs = demoStartMs;

  /// Where the song is now.
  int get positionMs => _positionMs;

  @override
  void initState() {
    super.initState();
    _ticks = Timer.periodic(const Duration(milliseconds: 500), (_) {
      _positionMs = math.min(_positionMs + 500, demoSongMs);
      _sample();
    });
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      _sample();
      controller.openPlayer();
      if (widget.expanded) controller.expandStage();
    });
  }

  /// The song back to where the demo picks it up.
  void rewind() {
    _positionMs = demoStartMs;
    _sample();
  }

  void _sample() {
    final clock = ref.read(playheadClockProvider);
    ref
        .read(playheadProvider.notifier)
        .update(Playhead(positionMs: _positionMs, sampledAtMs: clock.nowMs, isPlaying: true, durationMs: demoSongMs));
  }

  @override
  void dispose() {
    _ticks?.cancel();
    controller.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final seed = ref.watch(playbackThemeProvider.select((t) => t.seed));
    final brightness = Theme.of(context).brightness;
    return LayoutBuilder(
      builder: (context, constraints) {
        controller.window = YoinWindowInfo.of(context);
        controller.height = constraints.maxHeight;
        return Theme(
          data: playbackThemeData(seed, brightness),
          child: Material(
            type: MaterialType.transparency,
            child: NowPlayingOverlayScope(
              controller: controller,
              child: NowPlayingScreen(controller: controller),
            ),
          ),
        );
      },
    );
  }
}

/// The demo song's notes along its timeline (Android LongPressNoteDemo demoSongNotes); the second is the one held.
List<SongNote> _demoSongNotes() => [
  for (final (id, words, at) in const [
    ('tip-n0', 'Streetlights in the intro, so quiet', 14000), // i18n-allow: demo note words
    (_heldNoteId, 'The guitar drops out right before the chorus', 42000), // i18n-allow: demo note words
    ('tip-n2', 'Harbour lights, the whole way home', 96000), // i18n-allow: demo note words
    ('tip-n3', 'That last chord holds forever', 188000), // i18n-allow: demo note words
  ])
    SongNote(
      id: id,
      trackId: demoNowPlayingTrack.id,
      albumId: demoAlbumId(0),
      content: words,
      createdAt: 1791000000000 + at,
      updatedAt: 1791000000000 + at,
      title: demoNowPlayingTrack.title ?? '',
      artist: demoNowPlayingTrack.artist ?? '',
      positionMs: at,
    ),
];

const _heldNoteId = 'tip-n1';
const _moreWords = ', every time'; // i18n-allow: demo note words

/// Edit a song note: on Now Playing's Note page a long press on a note (the ring fills) opens it in the write
/// bar, its words and its moment in the stamp; a tap on the stamp aligns that moment to now, Save files it —
/// and the note's time on the page reads this second. (HarmonyOS edits in the bar where Android opens a menu.)
class LongPressNoteDemo extends StatefulWidget {
  const LongPressNoteDemo({super.key, required this.playing});
  final bool playing;

  @override
  State<LongPressNoteDemo> createState() => _LongPressNoteDemoState();
}

class _LongPressNoteDemoState extends State<LongPressNoteDemo> {
  final GlobalKey<DemoWorldState> _world = GlobalKey();
  final GlobalKey<DemoNowPlayingHostState> _host = GlobalKey();

  static Future<void> _seed(DemoWorldState world) async {
    for (final note in _demoSongNotes()) {
      await world.memory.putSongNote(note);
    }
  }

  /// Turns the player to its Note page (a quiet tap on the tab) before the phone shows it.
  static Future<void> _toNotePage(DemoWorldState world, String tab) async {
    await Future<void>.delayed(const Duration(milliseconds: 400));
    world.tapText(tab);
    await Future<void>.delayed(const Duration(milliseconds: 400));
  }

  static bool _named(Widget w, String type) => w.runtimeType.toString() == type;

  Future<void> _script(DemoFinger f) async {
    final world = _world.currentState;
    _host.currentState?.rewind();
    await world?.memory.putSongNote(_demoSongNotes()[1]);
    await f.wait(1000);
    // The held note's row, by its time.
    await f.moveToText(formatNotePosition(_demoSongNotes()[1].positionMs!), fx: 3, last: true);
    await f.wait(250);
    await f.holdPage();
    await f.lift();
    await f.wait(500);
    // A few words more, as the keyboard would put them in (none comes up over the tip).
    final words = f.widgetOf<NoteMarkupField>()?.controller;
    for (final c in _moreWords.characters) {
      if (words == null) break;
      words.value = TextEditingValue(
        text: words.text + c,
        selection: TextSelection.collapsed(offset: words.text.length + c.length),
      );
      await f.wait(55);
    }
    await f.wait(500);
    // The stamp: the note's moment becomes now.
    await f.moveToWhere((w) => _named(w, '_StampChip'));
    await f.wait(250);
    await f.tapPage();
    await f.wait(700);
    // Save.
    await f.moveToWhere((w) => _named(w, '_SavePill'));
    await f.wait(250);
    await f.tapPage();
    await f.lift();
    await f.wait(3000);
  }

  @override
  Widget build(BuildContext context) {
    final tab = NowPlayingStrings.of(context).tabNote;
    return DemoPhone(
      playing: widget.playing,
      script: _script,
      screenWidth: TipTokens.tallScreenWidth,
      child: DemoWorld(
        key: _world,
        setup: DemoWorldSetup(player: demoPlayingState(), seed: _seed, prepare: (world) => _toNotePage(world, tab)),
        home: (_) => DemoNowPlayingHost(key: _host),
      ),
    );
  }
}

/// What the demo song can be shared as: two lyric lines, its About (credits and a paragraph), a note.
ShareContent _demoShareContent(NowPlayingStrings strings) {
  final album = demoAlbums[0];
  final labels = shareAboutLabels(strings);
  return ShareContent(
    song: ShareSong(
      songId: demoNowPlayingTrack.id.toString(),
      title: demoNowPlayingTrack.title ?? '',
      artist: album.artist,
      coverArtUrl: album.coverUrl,
      albumName: album.name,
      durationMs: demoSongMs,
    ),
    lyrics: ShareLyrics(
      lines: [
        ShareLyricLine(startMs: 4000, text: demoLyrics.rows[1].text),
        ShareLyricLine(startMs: 8000, text: demoLyrics.rows[2].text),
      ],
    ),
    about: ShareAbout(
      credits: [
        ShareCredit(labels.lyricist, album.artist),
        ShareCredit(labels.producer, '${album.artist}, Theo Lind'), // i18n-allow: demo credits
        ShareCredit(labels.year, '2024', fact: true),
      ],
      heading: strings.aboutReview,
      paragraph:
          'Recorded over three evenings in a two-room studio on the bay, warm tape synths under a borrowed '
          'acoustic guitar.', // i18n-allow: demo paragraph
    ),
    note: ShareNote(
      noteId: _heldNoteId,
      content: _demoSongNotes()[1].content,
      positionMs: 42000,
      createdAt: 1791000000000,
    ),
  );
}

/// Share as cards: on Now Playing the share sheet is up on Lyrics, the poster. A tap on Classic sets the
/// same lines as the classic card; a tap on a deep swatch turns it deep; About turns the song's credits into
/// a receipt on paper — the real sheet, its own thumbs, swatches and tabs.
class ShareCardsDemo extends StatefulWidget {
  const ShareCardsDemo({super.key, required this.playing});
  final bool playing;

  @override
  State<ShareCardsDemo> createState() => _ShareCardsDemoState();
}

class _ShareCardsDemoState extends State<ShareCardsDemo> {
  final GlobalKey<DemoWorldState> _world = GlobalKey();

  /// The sheet as a listener first sees it: Lyrics on the poster.
  static Future<void> _seed(DemoWorldState world) async {
    final layouts = world.container.read(shareLayoutStoreProvider);
    await layouts.load();
    layouts
      ..setLayout(ShareTab.lyrics, ShareLayout.lyricsPoster)
      ..setLayout(ShareTab.about, ShareLayout.aboutReceipt);
  }

  /// Opens the real share sheet over Now Playing (afresh: the loop starts on the poster again).
  Future<void> _open(DemoWorldState world, ShareContent content) async {
    world.popToHome();
    final layouts = world.container.read(shareLayoutStoreProvider);
    layouts
      ..setLayout(ShareTab.lyrics, ShareLayout.lyricsPoster)
      ..setLayout(ShareTab.about, ShareLayout.aboutReceipt);
    final navigator = world.navigator.currentContext;
    if (navigator == null) return;
    unawaited(showShareSheet(navigator, content: content, initialTab: ShareTab.lyrics, onMessage: (_) {}));
  }

  Future<void> _script(DemoFinger f) async {
    final world = _world.currentState;
    if (world != null) await _open(world, _demoShareContent(NowPlayingStrings.of(context)));
    await f.wait(1300);
    // Another layout: the same lines as the classic card.
    await f.moveToKey(ValueKey('share-thumb-${ShareLayout.lyricsClassic.storeValue}'));
    await f.wait(250);
    await f.tapPage();
    await f.wait(1400);
    // Another colour: the deep pair.
    await f.moveToKey(ValueKey('share-tone-${ShareTone.deep.kotlinName}'));
    await f.wait(250);
    await f.tapPage();
    await f.wait(1400);
    // About: the song's credits as a receipt.
    await f.moveToKey(ValueKey('share-tab-${ShareTab.about.storeKey}'));
    await f.wait(250);
    await f.tapPage();
    await f.lift();
    await f.wait(2400);
  }

  @override
  Widget build(BuildContext context) => DemoPhone(
    playing: widget.playing,
    script: _script,
    screenWidth: TipTokens.tallScreenWidth,
    child: DemoWorld(
      key: _world,
      setup: DemoWorldSetup(player: demoPlayingState(), seed: _seed),
      home: (_) => const DemoNowPlayingHost(expanded: false),
    ),
  );
}

/// Link duplicate albums: on the album page ▾ beside Play holds Link to…; it lists the albums you left records
/// on, the likely other release first. A pick links the two, and this page now shows that copy's score, review
/// and last play — notes and ratings shared across both. The real bar's menu, the real picker, the real link.
class AlbumLinksDemo extends StatefulWidget {
  const AlbumLinksDemo({super.key, required this.playing});
  final bool playing;

  @override
  State<AlbumLinksDemo> createState() => _AlbumLinksDemoState();
}

class _AlbumLinksDemoState extends State<AlbumLinksDemo> {
  final GlobalKey<DemoWorldState> _world = GlobalKey();

  static const _review = 'Bought the vinyl at the harbour market.'; // i18n-allow: demo note words

  /// What the listener left on other albums: the deluxe edition (score, review, plays two days ago, notes),
  /// and two more of theirs (Android demoLinkPickerState: Golden Hour, Low Tide).
  static Future<void> _seed(DemoWorldState world) async {
    final memory = world.memory;
    final now = DateTime.now().millisecondsSinceEpoch;
    const day = 86400000;
    Future<void> records(
      Album album, {
      required int plays,
      required int lastPlayed,
      double? score,
      String? review,
      List<String> notes = const [],
    }) async {
      for (var i = 0; i < plays; i++) {
        await memory.recordAlbumPlay(
          album.id,
          atMs: lastPlayed - (plays - 1 - i) * day,
          albumName: album.name,
          artistName: album.artist,
          coverArtKey: album.coverArt?.storageKey,
        );
      }
      if (score != null) await memory.setAlbumRating(album.id, score, nowMs: lastPlayed);
      if (review != null) await memory.setAlbumReview(album.id, review, nowMs: lastPlayed);
      for (final (i, words) in notes.indexed) {
        final track = album.tracks[i + 1];
        await memory.putSongNote(
          SongNote(
            id: 'tip-ln-${album.id.rawId}-$i',
            trackId: track.id,
            albumId: album.id,
            content: words,
            createdAt: lastPlayed,
            updatedAt: lastPlayed,
            title: track.title ?? '',
            artist: track.artist ?? '',
            positionMs: 30000 + i * 40000,
          ),
        );
      }
    }

    await records(
      demoDeluxeAlbum(),
      plays: 12,
      lastPlayed: now - 2 * day,
      score: 8.6,
      review: _review,
      notes: const ['The bonus demo is rougher, better', _bassNote], // i18n-allow: demo note words
    );
    await records(demoAlbum(4), plays: 30, lastPlayed: now - 9 * day, score: 7.9, notes: const [_bassNote]);
    await records(
      demoAlbum(2),
      plays: 8,
      lastPlayed: now - 20 * day,
      notes: const ['Rain on the window here'],
    ); // i18n-allow: demo note words
  }

  Future<void> _script(DemoFinger f) async {
    final linkAlbum = DetailStrings.of(context).menuLinkAlbum;
    final world = _world.currentState;
    world?.popToHome();
    if (world != null) await AlbumLinkStore.shared(world.store, demoProfileId).unlink(demoAlbumId(0));
    await f.wait(1000);
    // ▾ beside Play on the bar.
    await f.moveToWhere((w) => w is ExpressiveSplitButton, fx: 0.86);
    await f.wait(250);
    await f.tapPage();
    await f.wait(650);
    await f.moveToText(linkAlbum, fx: 0.4);
    await f.wait(250);
    await f.tapPage();
    await f.wait(1700);
    // The likely match, first.
    await f.moveToText(demoDeluxeAlbum().name, fx: 0.4);
    await f.wait(300);
    await f.tapPage();
    await f.lift();
    await f.wait(3200);
  }

  @override
  Widget build(BuildContext context) => DemoPhone(
    playing: widget.playing,
    script: _script,
    child: DemoWorld(
      key: _world,
      setup: const DemoWorldSetup(seed: _seed),
      home: (_) => AlbumDetailScreen(albumId: demoAlbumId(0)),
      over: demoDetailBar,
    ),
  );
}
