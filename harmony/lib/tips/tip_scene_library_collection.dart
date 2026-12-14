/// One Library (Android ui/tips/TipLibraryCollectionScene.kt, #436): the real Library over the demo library
/// (three playlists, the artists, the albums of every release kind), acted out in five steps with a caption
/// under the phone for each ([DemoSteps]):
///
/// 1. All at rest: every kind in one grid of shaped covers.
/// 2. Artists, then Albums: a chip is a filter, the ✕ unfolds in front of the row, the cells glide.
/// 3. Albums' release-kind tabs: Singles & EPs.
/// 4. The grid / list switch at the end of the sort row: each cover morphs into its row.
/// 5. ✕ back to All, still a list (one layout for the whole Library); the switch brings the grid back.
///
/// Every tap is a real one on the page's own chips and switch; the layout it picks is the demo world's.
library;

import 'package:flutter/material.dart';

import '../data/model/model.dart';
import '../data/release/release_marks.dart' show ReleaseKindFilter;
import '../inbox/inbox_pane.dart';
import '../library/library_filter_row.dart' show libraryTabLabel;
import '../library/library_screen.dart';
import '../library/library_collection.dart' show LibraryLayout;
import '../library/library_stores.dart' show libraryLayoutProvider, libraryOpenStoreProvider;
import '../library/library_strings.dart';
import '../library/library_view_model.dart';
import '../shell/shell_state.dart';
import '../shell/yoin_section.dart';
import '../ui/component/expressive_segment_chip.dart';
import 'demo_data.dart';
import 'demo_phone.dart';
import 'demo_steps.dart';
import 'demo_world.dart';
import 'tip_scenes_pages.dart' show demoLibraryBar;

/// The five steps' captions: Android's tip_library_collection_step_1…5 (values, values-zh-rCN).
const libraryCollectionSteps = [
  DemoStepLine('Playlists, artists, and albums in one grid', '播放列表、艺术家和专辑，都排在同一个网格里'),
  DemoStepLine('Tap a chip to filter by kind', '轻点顶部标签，只看这一类'),
  DemoStepLine('Narrow albums further by release type', '选「专辑」后，还能按发行类型再筛'),
  DemoStepLine('Use the sort row toggle to switch to a list', '点排序栏右侧图标，切换成列表'),
  DemoStepLine('Tap ✕ to show all — your layout stays', '点 ✕ 回到全部，选好的排版会一直保留'),
];

/// The demo's playlists (Android DemoPlaylists): a name and the [demoAlbums] cover it shows; Mira's own.
final List<Playlist> demoCollectionPlaylists = [
  for (final (i, (name, cover)) in const [
    ('Late Night Drive', 3), // i18n-allow: demo playlist name
    ('Sunday Slow', 4), // i18n-allow: demo playlist name
    ('Rain on the Window', 5), // i18n-allow: demo playlist name
  ].indexed)
    Playlist(
      id: MediaId.subsonic('tip-playlist-$i'),
      name: name,
      owner: 'Mira', // i18n-allow: demo account name
      coverArt: demoAlbums[cover].coverRef,
      songCount: 18 + i * 7,
      durationSec: 3600 + i * 900,
      ownedByMe: true,
    ),
];

/// All's order (Android demoAllItems), as Recents keys: each playlist, then albums with an artist after every
/// second one, up to the next playlist; the last playlist takes what is left of the queue.
List<String> demoCollectionRecents() {
  final seen = <String>{};
  final artists = [for (final a in demoAlbums) if (seen.add(a.artist)) a];
  final queue = <String>[];
  for (var i = 0; i < demoAlbums.length; i++) {
    queue.add('album:${demoAlbumId(i).rawId}');
    if (i.isOdd && i ~/ 2 < artists.length) queue.add('artist:${demoArtistId(artists[i ~/ 2]).rawId}');
  }
  return [
    for (final (i, p) in demoCollectionPlaylists.indexed) ...[
      'playlist:${p.id.rawId}',
      ...queue.sublist(
        (i * 3).clamp(0, queue.length),
        i == demoCollectionPlaylists.length - 1 ? queue.length : (i * 3 + 3).clamp(0, queue.length),
      ),
    ],
  ];
}

class LibraryCollectionDemo extends StatefulWidget {
  const LibraryCollectionDemo({super.key, required this.playing});
  final bool playing;

  @override
  State<LibraryCollectionDemo> createState() => _LibraryCollectionDemoState();
}

class _LibraryCollectionDemoState extends State<LibraryCollectionDemo> {
  final GlobalKey<DemoWorldState> _world = GlobalKey();
  int _step = 0;

  /// Library on screen, on All, its Recents as Android's demo lists All (a playlist, then albums and artists
  /// before the next one: [demoCollectionRecents]).
  static Future<void> _seed(DemoWorldState world) async {
    final container = world.container;
    final opens = container.read(libraryOpenStoreProvider);
    final now = DateTime.now().millisecondsSinceEpoch;
    for (final (i, key) in demoCollectionRecents().indexed) {
      await opens.record(demoProfileId, MediaId.providerSubsonic, key, now - i * 1000);
    }
    container.read(shellSectionProvider.notifier).select(YoinSection.library);
    for (var i = 0; i < 40 && container.read(libraryViewModelProvider) is! LibraryContent; i++) {
      await Future<void>.delayed(const Duration(milliseconds: 25));
    }
  }

  LibraryViewModel? get _library => _world.currentState?.container.read(libraryViewModelProvider.notifier);

  void _at(int step) {
    if (mounted) setState(() => _step = step);
  }

  /// The chip for [tab], as the row draws it.
  bool Function(Widget) _chip(LibraryStrings strings, LibraryTab tab) =>
      (w) => w is ExpressiveSegmentChip && w.label == libraryTabLabel(strings, tab);

  Future<void> _script(DemoFinger f) async {
    final strings = LibraryStrings.of(context);
    // 1. All at rest, as a grid.
    _at(0);
    final world = _world.currentState;
    if (world != null) {
      await _library?.selectTab(LibraryTab.all);
      _library?.selectAlbumKindFilter(ReleaseKindFilter.all);
      world.container.read(libraryLayoutProvider.notifier).choose(LibraryLayout.grid);
    }
    await f.wait(1800);
    // 2. A chip is a filter over the one collection.
    _at(1);
    await f.moveToWhere(_chip(strings, LibraryTab.artists));
    await f.wait(250);
    await f.tapPage();
    await f.wait(1500);
    await f.moveToWhere(_chip(strings, LibraryTab.albums));
    await f.wait(250);
    await f.tapPage();
    await f.wait(1300);
    // 3. Albums' release kinds.
    _at(2);
    await f.moveToKey(ValueKey('library-kind-${ReleaseKindFilter.singlesAndEps.name}'));
    await f.wait(250);
    await f.tapPage();
    await f.wait(1700);
    // 4. Grid ↔ list, at the sort row's end.
    _at(3);
    await f.moveToKey(const ValueKey('library-layout-toggle'));
    await f.wait(250);
    await f.tapPage();
    await f.wait(2000);
    // 5. Back to everything, the list kept; then the grid again.
    _at(4);
    await f.moveToWhere((w) => w is IconButton && w.tooltip == strings.cdClearFilter);
    await f.wait(250);
    await f.tapPage(() => _library?.selectAlbumKindFilter(ReleaseKindFilter.all));
    await f.wait(1600);
    await f.moveToKey(const ValueKey('library-layout-toggle'));
    await f.wait(250);
    await f.tapPage();
    await f.lift();
    await f.wait(1800);
  }

  @override
  Widget build(BuildContext context) => DemoSteps(
    step: _step,
    lines: libraryCollectionSteps,
    phone: DemoPhone(
      playing: widget.playing,
      script: _script,
      child: DemoWorld(
        key: _world,
        // The views alone: the Inbox chip would push Albums off the demo phone's row.
        setup: DemoWorldSetup(
          seed: _seed,
          playlists: demoCollectionPlaylists,
          overrides: [libraryInboxChipProvider.overrideWithValue(false)],
        ),
        home: (_) => const LibraryScreen(),
        over: demoLibraryBar,
      ),
    ),
  );
}
