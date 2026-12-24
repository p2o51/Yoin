import 'dart:ui' show lerpDouble;

import 'package:flutter/material.dart';
import 'package:flutter/physics.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../data/model/model.dart';
import '../data/search/memory_search.dart';
import '../data/search/note_open_target.dart';
import '../data/search/search_filter.dart';
import '../data/source/music_source.dart' show LibraryMembership;
import '../detail/detail_routes.dart';
import '../detail/detail_track_menu.dart';
import '../detail/scrapbook_focus.dart';
import '../memories/ledger/memory_ledger_view_model.dart';
import '../memories/other_profiles.dart';
import '../playback/playback_controller.dart';
import '../shell/bar_suppression.dart';
import '../theme/motion.dart';
import '../theme/tokens.dart';
import '../ui/adaptive/yoin_window_info.dart';
import '../ui/component/doodle/empty_doodles.dart';
import '../ui/component/empty_state_panel.dart';
import '../ui/component/expressive_segment_chip.dart';
import '../settings/settings_components.dart' show SpringReveal;
import '../ui/component/seam/seam.dart';
import '../ui/component/spring_cross_fade.dart';
import '../ui/component/track_library_button.dart';
import '../ui/component/user_message.dart';
import '../ui/component/yoin_loading_indicator.dart';
import '../ui/navigation/pane/detail_pane.dart';
import 'library_cells.dart';
import 'library_palette_gate.dart';
import 'library_grid_anchor.dart';
import 'library_search.dart';
import 'library_search_memories.dart';
import 'library_search_tiles.dart';
import 'library_sort.dart';
import 'library_strings.dart';
import 'library_views.dart';
import '../openin/unresolved_link_note.dart';
import 'playlist_deletions.dart';
import 'playlist_writes.dart' show playlistAccountProvider;
import 'search_note_playback.dart';

/// Opens the full-screen search, morphing out of the pill at [pillRect]
/// (global). Its own route: the back arrow and the system back both pop it
/// through the same spring (no PopScope). On a Wide window a result opens in
/// the detail column like the grid's: the search collapses first and keeps
/// its query (adaptive-principles §5).
Future<void> openLibrarySearch(BuildContext context, Rect pillRect) =>
    Navigator.of(context).push(_SearchRoute(pillRect: pillRect));

/// The desktop shell's search (YOI-93; desktopApp Route.Search under the title row's SearchBox): the
/// results fill the stage, fading and settling down from its top edge — under the title row's field,
/// where typing happens — never morphing out of Library's pill. [showField] puts a field on the page
/// itself (a window too narrow for the title row's field, where search is a round key). Esc, the stage's
/// Back and Home close it; [tapGroup] makes a press on the page count as inside the title row's field.
DesktopLibrarySearchRoute openDesktopLibrarySearch(
  NavigatorState navigator, {
  required bool showField,
  Object? tapGroup,
}) {
  final route = DesktopLibrarySearchRoute(showField: showField, tapGroup: tapGroup);
  navigator.push(route);
  return route;
}

/// The desktop shell's search page ([openDesktopLibrarySearch]).
class DesktopLibrarySearchRoute extends PageRoute<void> with DetailPaneYieldingRoute<void> {
  DesktopLibrarySearchRoute({required this.showField, this.tapGroup})
    // The title row's field keeps the keyboard while the page comes up.
    : super(
        settings: const RouteSettings(name: librarySearchRouteName),
        requestFocus: showField,
      );

  final bool showField;
  final Object? tapGroup;

  /// How far above its place the page starts, and the scale it settles from (about its top edge).
  static const double rise = 12;
  static const double scaleFrom = 0.985;

  @override
  bool get opaque => true;
  @override
  bool get maintainState => true;
  @override
  Color? get barrierColor => null;
  @override
  String? get barrierLabel => null;
  @override
  Duration get transitionDuration => const Duration(milliseconds: 180);

  /// Comes and goes on the slow effects spring (a whole page): closing is as visible as opening, and one turned around midway keeps its speed.
  /// Reduced motion: there, or gone, at once.
  @override
  Simulation? createSimulation({required bool forward}) {
    final context = navigator?.context;
    if (context != null && MediaQuery.disableAnimationsOf(context)) return _AtOnce(forward ? 1 : 0);
    return SpringSimulation(
      YoinSprings.of(MotionTokens.expressiveSlowEffects),
      controller?.value ?? (forward ? 0 : 1),
      forward ? 1 : 0,
      controller?.velocity ?? 0,
      tolerance: const Tolerance(distance: 0.001, velocity: 0.01),
    );
  }

  @override
  Widget buildPage(BuildContext context, Animation<double> animation, Animation<double> secondaryAnimation) {
    final page = ColoredBox(
      color: Theme.of(context).colorScheme.surfaceContainerHigh,
      child: LibrarySearchSurface(showField: showField),
    );
    return tapGroup == null ? page : TapRegion(groupId: tapGroup, child: page);
  }

  @override
  Widget buildTransitions(
    BuildContext context,
    Animation<double> animation,
    Animation<double> secondaryAnimation,
    Widget child,
  ) {
    if (MediaQuery.disableAnimationsOf(context)) return child;
    return AnimatedBuilder(
      animation: animation,
      child: child,
      builder: (context, child) {
        final t = animation.value;
        return Opacity(
          opacity: t.clamp(0.0, 1.0),
          child: Transform.translate(
            offset: Offset(0, -rise * (1 - t)),
            child: Transform.scale(scale: lerpDouble(scaleFrom, 1, t)!, alignment: Alignment.topCenter, child: child),
          ),
        );
      },
    );
  }
}

/// Already at [end].
class _AtOnce extends Simulation {
  _AtOnce(this.end);

  final double end;

  @override
  double x(double time) => end;
  @override
  double dx(double time) => 0;
  @override
  bool isDone(double time) => true;
}

/// A search type chip's label.
String librarySearchFilterLabel(LibraryStrings s, LibrarySearchFilter f) => switch (f) {
  LibrarySearchFilter.all => s.searchFilterAll,
  LibrarySearchFilter.songs => s.tabSongs,
  LibrarySearchFilter.albums => s.tabAlbums,
  LibrarySearchFilter.memories => s.searchFilterMemories,
  LibrarySearchFilter.artists => s.tabArtists,
  LibrarySearchFilter.playlists => s.tabPlaylists,
};

/// The search route's name: Esc in its field leaves the search (Android/Mac).
const librarySearchRouteName = 'library-search';

class _SearchRoute extends PageRoute<void> with DetailPaneYieldingRoute<void> {
  _SearchRoute({required this.pillRect}) : super(settings: const RouteSettings(name: librarySearchRouteName));

  final Rect pillRect;

  @override
  bool get opaque => false;
  @override
  bool get maintainState => true;
  @override
  Color? get barrierColor => null;
  @override
  String? get barrierLabel => null;
  @override
  Duration get transitionDuration => const Duration(milliseconds: 400);

  @override
  Simulation? createSimulation({required bool forward}) => SpringSimulation(
    YoinSprings.standardDefaultSpatial,
    controller?.value ?? (forward ? 0 : 1),
    forward ? 1 : 0,
    controller?.velocity ?? 0,
    tolerance: const Tolerance(distance: 0.001, velocity: 0.01),
  );

  @override
  Widget buildPage(BuildContext context, Animation<double> animation, Animation<double> secondaryAnimation) =>
      // The bar has no place over search (it would flip the section under it).
      const ChromeBarSuppression(child: LibrarySearchSurface());

  @override
  Widget buildTransitions(
    BuildContext context,
    Animation<double> animation,
    Animation<double> secondaryAnimation,
    Widget child,
  ) {
    final colors = Theme.of(context).colorScheme;
    final reduce = MediaQuery.disableAnimationsOf(context);
    return LayoutBuilder(
      builder: (context, constraints) {
        final full = Offset.zero & constraints.biggest;
        return AnimatedBuilder(
          animation: animation,
          child: child,
          builder: (context, child) {
            // One progress: the container morphs pill → full screen.
            final t = animation.value;
            final rect = reduce ? full : Rect.lerp(pillRect, full, t)!;
            final radius = reduce ? 0.0 : lerpDouble(28, 0, t.clamp(0.0, 1.0))!;
            return Stack(
              children: [
                Positioned.fromRect(
                  rect: rect,
                  child: ClipRSuperellipse(
                    borderRadius: BorderRadius.circular(radius),
                    child: ColoredBox(
                      color: colors.surfaceContainerHigh,
                      child: Opacity(
                        opacity: ((t - 0.2) / 0.8).clamp(0.0, 1.0),
                        child: OverflowBox(
                          alignment: Alignment.topLeft,
                          minWidth: full.width,
                          maxWidth: full.width,
                          minHeight: full.height,
                          maxHeight: full.height,
                          // The content stays at screen coordinates; only the window onto it grows.
                          child: Transform.translate(offset: -rect.topLeft, child: child),
                        ),
                      ),
                    ),
                  ),
                ),
              ],
            );
          },
        );
      },
    );
  }
}

/// Where the search's Artists and Albums grids were left, one exact anchor
/// per scope and type (Android LibrarySearchScrollMemory.gridAnchor). Kept
/// beside the query, not in the surface: a result opened in the detail
/// column collapses the surface with its query kept, and the grid comes back
/// where it was left. Another query's results (none, when the search ends)
/// forget them all; typing alone doesn't, the old grid is still on show.
final class LibrarySearchGridAnchors {
  final _anchors = <(LibrarySearchScope, LibrarySearchFilter), LibraryGridAnchor>{};

  /// The anchor of [scope]'s [filter] grid.
  LibraryGridAnchor of(LibrarySearchScope scope, LibrarySearchFilter filter) =>
      _anchors.putIfAbsent((scope, filter), () => LibraryGridAnchor(exact: true));

  /// Every grid starts at the top again.
  void forget() {
    for (final anchor in _anchors.values) {
      anchor.reset();
    }
  }
}

/// The search grids' anchors, forgotten when the results are another query's.
final librarySearchGridAnchorsProvider = Provider<LibrarySearchGridAnchors>((ref) {
  final anchors = LibrarySearchGridAnchors();
  ref.listen(librarySearchProvider.select((s) => s.resultsQuery), (previous, query) {
    if (previous != query) anchors.forget();
  });
  return anchors;
});

/// The expanded search: field, type chips, results.
class LibrarySearchSurface extends ConsumerStatefulWidget {
  const LibrarySearchSurface({super.key, this.showField = true});

  /// The field and its back arrow at the top; the desktop shell types in its title row instead.
  final bool showField;

  @override
  ConsumerState<LibrarySearchSurface> createState() => _LibrarySearchSurfaceState();
}

class _LibrarySearchSurfaceState extends ConsumerState<LibrarySearchSurface> {
  final _field = TextEditingController();
  late final LibrarySearchNotifier _search = ref.read(librarySearchProvider.notifier);
  final _scrolls = <(LibrarySearchScope, LibrarySearchFilter), ScrollController>{};

  /// The route this surface lives on (read while mounted; dispose can't).
  DetailPaneYieldingRoute<dynamic>? _route;

  @override
  void initState() {
    super.initState();
    // A search that stepped aside for the detail column comes back as it
    // was, the kept query selected so typing replaces it (QA r2_22).
    _session = _search.session;
    final kept = ref.read(librarySearchProvider).query;
    _seeded = kept.isNotEmpty;
    _keyboardAway = ref.read(librarySearchProvider).keyboardAway;
    _field.value = TextEditingValue(
      text: kept,
      selection: TextSelection(baseOffset: 0, extentOffset: kept.length),
    );
  }

  /// The field opened on a kept query.
  bool _seeded = false;

  /// The search's opening this surface shows ([LibrarySearchNotifier.session]).
  int _session = 0;

  /// Opened by a music link already searching: the keyboard stays away from the results.
  bool _keyboardAway = false;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final route = ModalRoute.of(context);
    _route = route is DetailPaneYieldingRoute ? route : null;
  }

  @override
  void dispose() {
    // Collapsing clears the query and the type filter — unless a result
    // went to the detail column, which keeps them (adaptive-principles §5).
    // After the frame: Riverpod forbids changing a provider while the tree
    // is being finalised.
    if (!(_route?.handedToColumn ?? false)) Future.microtask(() => _search.clearSession(_session));
    _field.dispose();
    for (final c in _scrolls.values) {
      c.dispose();
    }
    super.dispose();
  }

  /// One scroll per scope and type. The Artists and Albums grids keep an
  /// exact anchor ([LibrarySearchGridAnchors]): after a rotation or a resize,
  /// back at the width they were left at, they land exactly there; a type or
  /// scope switched away from and back, or the surface come back from the
  /// detail column, finds its place too.
  ScrollController _scrollFor(LibrarySearchScope scope, LibrarySearchFilter f) => _scrolls.putIfAbsent(
    (scope, f),
    () => switch (f) {
      LibrarySearchFilter.artists || LibrarySearchFilter.albums => LibraryGridScrollController(
        exact: true,
        anchor: ref.read(librarySearchGridAnchorsProvider).of(scope, f),
      ),
      LibrarySearchFilter.all ||
      LibrarySearchFilter.songs ||
      LibrarySearchFilter.memories ||
      LibrarySearchFilter.playlists => ScrollController(),
    },
  );

  @override
  Widget build(BuildContext context) {
    final state = ref.watch(librarySearchProvider);
    final strings = LibraryStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    // A music link turned into keywords: the field shows them, the keyboard goes (Android searchLinkRewrite).
    ref.listen(librarySearchProvider.select((s) => s.linkRewrite), (previous, rewrite) {
      if (rewrite == null || rewrite.serial == previous?.serial) return;
      _field.value = TextEditingValue(text: rewrite.text, selection: TextSelection.collapsed(offset: rewrite.text.length));
      FocusScope.of(context).unfocus();
    });
    // A link on the service being searched opens its page.
    ref.listen(librarySearchProvider.select((s) => s.linkNavigation), (previous, navigation) {
      if (navigation == null || navigation.serial == previous?.serial) return;
      _field.clear();
      FocusScope.of(context).unfocus();
      switch (navigation.target) {
        case SearchLinkTarget.album:
          DetailRoutes.openAlbum(context, navigation.id);
        case SearchLinkTarget.artist:
          DetailRoutes.openArtist(context, navigation.id);
        case SearchLinkTarget.playlist:
          DetailRoutes.openPlaylist(context, navigation.id);
      }
    });
    // Another query's rows start at the top; typing alone leaves the old ones where they are until those land.
    // (The grids' anchors forget their places with them: librarySearchGridAnchorsProvider.)
    ref.listen(librarySearchProvider.select((s) => (s.rows.query, s.memoryRows.query)), (previous, queries) {
      for (final MapEntry(key: (_, filter), value: c) in _scrolls.entries) {
        final moved = filter == LibrarySearchFilter.memories ? previous?.$2 != queries.$2 : previous?.$1 != queries.$1;
        if (moved && c.hasClients) c.jumpTo(0);
      }
    });
    return Material(
      type: MaterialType.transparency,
      child: Column(
        children: [
          if (!widget.showField)
            const SizedBox(height: SearchTokens.filterRowPaddingV)
          else
            LibrarySearchFieldRow(
              controller: _field,
              autofocus: !_keyboardAway,
              selectAllOnFocus: _seeded,
              hint: state.scope == LibrarySearchScope.catalog
                  ? strings.searchPlaceholderAppleMusic
                  : strings.searchPlaceholder,
              searching: state.isSearching,
              hasQuery: state.query.isNotEmpty,
              onChanged: _search.search,
              onSubmitted: _search.submit,
              onClear: () => _search.search(''),
            ),
          LibrarySearchFilterRow(
            filters: state.filters,
            selected: state.filter,
            onFilter: _search.setFilter,
            scope: state.scope,
            onScope: state.canSearchCatalog ? _search.setScope : null,
          ),
          // Open in Yoin with a link nothing could be read off: say so, and offer it in the browser.
          SpringReveal(
            visible: state.unresolvedUrl != null && state.query.isEmpty,
            child: UnresolvedLinkNote(url: state.unresolvedUrl ?? ''),
          ),
          Expanded(
            // The results go under the filter row through the chrome seam, in the user's style.
            child: ChromeSeam(
              background: SeamBackground([colors.surfaceContainerHigh]),
              child: SpringCrossFade(
                childKey: (state.scope, state.filter, librarySearchPhase(state)),
                child: LibrarySearchResults(
                  state: state,
                  scrollFor: _scrollFor,
                  taps: LibrarySearchTaps(
                    actions: _actions,
                    onSong: _playSong,
                    onItem: (context, item) => openLibraryItem(context, ref, item),
                    onRetry: _search.retry,
                    onAddToLibrary: _search.addToLibrary,
                    onMore: _search.loadMore,
                    onMoreRetry: () => _search.loadMore(retry: true),
                  ),
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }

  SearchTileActions _actions(SearchResults r) => SearchTileActions(
    onSong: (track) {
      final i = r.tracks.indexWhere((t) => t.id == track.id);
      _playSong(r.tracks, i < 0 ? 0 : i);
    },
    onSongLongPress: (track) => openTrackMenu(context, track),
    onNote: _openNote,
    onAlbum: (album, memory) {
      // An album holding a memory opens on its scrapbook (page 2).
      if (memory != null) ScrapbookFocusRequest.request(ProviderScope.containerOf(context, listen: false), album.id);
      openLibraryItem(context, ref, LibraryAlbumItem(album));
    },
    onLedgerAlbum: (album) {
      final id = MediaId(album.provider, album.albumId);
      _openInAccount(album.profileId, album.name, album.provider, () {
        ScrapbookFocusRequest.request(ProviderScope.containerOf(context, listen: false), id);
        DetailRoutes.openAlbum(context, id);
      });
    },
    onArtist: (artist) => openLibraryItem(context, ref, LibraryArtistItem(artist)),
    onPlaylist: (playlist) => openLibraryItem(context, ref, LibraryPlaylistItem(playlist)),
    onShowAll: (section) => _search.setFilter(searchFilterFor(section)),
  );

  /// Where a note leads is the search core's (noteOpenTarget, the same
  /// Android and iOS follow); playing, switching and opening are here.
  void _openNote(NoteSearchHit note, Track? track) {
    final container = ProviderScope.containerOf(context, listen: false);
    final target = noteOpenTarget(
      note,
      track == null ? null : (provider: track.id.provider, rawId: track.id.rawId),
      ref.read(librarySearchProvider).ledger.activeProfileId,
    );
    switch (target.action) {
      case NoteOpenAction.playSong:
        if (track == null) return;
        final seek = target.seekToMs;
        final playing = container.read(playbackControllerProvider.notifier).playTracks([track]);
        if (seek != null) playing.then((_) => seekWhenCurrent(container, track.id.rawId, seek));
      case NoteOpenAction.openAlbum:
        final album = target.album;
        if (album == null) return;
        final song = target.song;
        _openInAccount(target.profileId, target.subject ?? '', album.provider, () {
          final albumId = MediaId(album.provider, album.rawId);
          ScrapbookFocusRequest.request(container, song == null ? albumId : MediaId(song.provider, song.rawId));
          DetailRoutes.openAlbum(context, albumId);
        });
      case NoteOpenAction.none:
        return;
    }
  }

  /// Runs [open] in [profileId]'s account: at once in the account in use;
  /// another account's switches there first behind the one-off notice the
  /// Memories deck and the ledger use (Android openInAccount), when Yoin can
  /// switch to it. An account the ledger no longer knows opens here, as on Android.
  void _openInAccount(String profileId, String subject, String provider, VoidCallback open) {
    final ledger = ref.read(memoryLedgerProvider).value;
    final active = ref.read(librarySearchProvider).ledger.activeProfileId ?? ledger?.activeProfileId;
    final owner = ledger?.profile(profileId);
    if (owner == null || profileId == active) {
      open();
      return;
    }
    if (!owner.canSwitch) return;
    final container = ProviderScope.containerOf(context, listen: false);
    requestAccountSwitch(
      context,
      owner: owner.asOther,
      subject: subject,
      purpose: AccountSwitchPurpose.openAlbum,
      proceed: () => switchAccountThen(
        container,
        owner.id,
        provider: provider,
        onLanded: (_) {
          if (mounted) open();
        },
      ),
    );
  }

  void _playSong(List<Track> tracks, int index) =>
      ref.read(playbackControllerProvider.notifier).playTracks(tracks, startIndex: index);
}

/// The search's field row (Library search, and the @ picker over a note):
/// back, the field, then Clear while it holds text, the small loader before
/// it while searching (Android SearchFieldEnd).
class LibrarySearchFieldRow extends StatelessWidget {
  const LibrarySearchFieldRow({
    super.key,
    required this.controller,
    required this.hint,
    required this.searching,
    required this.hasQuery,
    required this.onChanged,
    required this.onClear,
    this.onSubmitted,
    this.autofocus = true,
    this.selectAllOnFocus = false,
  });

  final TextEditingController controller;
  final String hint;
  final bool searching;
  final bool hasQuery;
  final ValueChanged<String> onChanged;
  final ValueChanged<String>? onSubmitted;

  /// After the field was cleared by its Clear button.
  final VoidCallback onClear;
  final bool autofocus;
  final bool selectAllOnFocus;

  @override
  Widget build(BuildContext context) {
    final strings = LibraryStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    return SafeArea(
      bottom: false,
      child: SizedBox(
        height: 56 + 16,
        child: Row(
          children: [
            const SizedBox(width: 4),
            IconButton(
              tooltip: strings.cdCloseSearch,
              icon: const Icon(YoinSymbols.back),
              onPressed: () => Navigator.of(context).maybePop(),
            ),
            Expanded(
              child: TextField(
                controller: controller,
                autofocus: autofocus,
                selectAllOnFocus: selectAllOnFocus,
                textInputAction: TextInputAction.search,
                style: Theme.of(context).textTheme.bodyLarge,
                onChanged: onChanged,
                onSubmitted: onSubmitted,
                decoration: InputDecoration.collapsed(
                  hintText: hint,
                  hintStyle: Theme.of(context).textTheme.bodyLarge?.copyWith(color: colors.onSurfaceVariant),
                ),
              ),
            ),
            if (hasQuery) ...[
              // Its place is kept, so the words don't move as it comes and goes.
              LibrarySearchFieldLoader(searching: searching),
              IconButton(
                tooltip: strings.cdClearSearch,
                icon: const Icon(YoinSymbols.close),
                onPressed: () {
                  controller.clear();
                  onClear();
                },
              ),
            ],
            const SizedBox(width: 4),
          ],
        ),
      ),
    );
  }
}

/// The small loader at a search field's end, fading in while its search runs.
class LibrarySearchFieldLoader extends StatelessWidget {
  const LibrarySearchFieldLoader({super.key, required this.searching, this.size = 18});

  final bool searching;
  final double size;

  @override
  Widget build(BuildContext context) => SizedBox.square(
    dimension: size,
    child: SpringCrossFade(
      childKey: searching,
      child: searching ? YoinLoadingIndicator(size: size, contained: false) : const SizedBox.shrink(),
    ),
  );
}

/// The search's chip row: the scope pair (catalogue | library) when [onScope]
/// is set (a service with a catalogue), a hairline, then the type chips.
class LibrarySearchFilterRow extends StatelessWidget {
  const LibrarySearchFilterRow({
    super.key,
    required this.filters,
    required this.selected,
    required this.onFilter,
    this.scope = LibrarySearchScope.library,
    this.onScope,
  });

  final List<LibrarySearchFilter> filters;
  final LibrarySearchFilter selected;
  final ValueChanged<LibrarySearchFilter> onFilter;
  final LibrarySearchScope scope;
  final ValueChanged<LibrarySearchScope>? onScope;

  @override
  Widget build(BuildContext context) {
    final strings = LibraryStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    final onScope = this.onScope;
    Widget divider() => SizedBox(
      height: LibraryTokens.searchScopeDividerHeight,
      child: VerticalDivider(width: 1, thickness: 1, color: colors.outlineVariant),
    );
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: SearchTokens.filterRowPaddingV),
      child: SingleChildScrollView(
        scrollDirection: Axis.horizontal,
        padding: const EdgeInsets.symmetric(horizontal: 16),
        // The scope pair (catalogue | library, where the service has a catalogue), a hairline, the types.
        child: Row(
          children: [
            if (onScope != null) ...[
              for (final (i, s) in const [LibrarySearchScope.catalog, LibrarySearchScope.library].indexed) ...[
                if (i > 0) const SizedBox(width: LibraryTokens.chipGap),
                ExpressiveSegmentChip(
                  label: s == LibrarySearchScope.catalog ? strings.searchScopeAppleMusic : strings.searchScopeLibrary,
                  selected: scope == s,
                  onTap: () => onScope(s),
                ),
              ],
              const SizedBox(width: LibraryTokens.chipGap),
              divider(),
              const SizedBox(width: LibraryTokens.chipGap),
            ],
            for (final (i, f) in filters.indexed) ...[
              if (i > 0) const SizedBox(width: LibraryTokens.chipGap),
              ExpressiveSegmentChip(
                label: librarySearchFilterLabel(strings, f),
                selected: selected == f,
                onTap: () => onFilter(f),
              ),
            ],
          ],
        ),
      ),
    );
  }
}

/// What a tap on a search result does: the Library search opens and plays;
/// the @ picker mentions it.
final class LibrarySearchTaps {
  const LibrarySearchTaps({
    required this.actions,
    required this.onSong,
    required this.onItem,
    required this.onRetry,
    this.onSongLongPress,
    this.onAddToLibrary,
    this.onMore,
    this.onMoreRetry,
  });

  /// The All and Memories pages' taps, for these results.
  final SearchTileActions Function(SearchResults results) actions;

  /// A row of the Songs list: the list and the one tapped.
  final void Function(List<Track> tracks, int index) onSong;

  /// A grid cell or a playlist row, from where it was tapped.
  final void Function(BuildContext context, LibraryItem item) onItem;

  /// The error line's Retry.
  final VoidCallback onRetry;

  /// A held song row; null = the song sheet.
  final ValueChanged<Track>? onSongLongPress;

  /// A catalogue song row's Add to library; null = no button.
  final ValueChanged<Track>? onAddToLibrary;

  /// A type's list is near its end: read on; null = the first rows are all there is.
  final VoidCallback? onMore;

  /// The next page that couldn't be read, once more.
  final VoidCallback? onMoreRetry;
}

/// The rows [s]'s chip lists: the Memories' own can be a query ahead of the service's.
LibrarySearchRows _rowsFor(LibrarySearchState s) => s.filter == LibrarySearchFilter.memories ? s.memoryRows : s.rows;

/// Which face the results show: what a cross-fade between them keys on.
/// Rows found by the last query are still 'results' while the next is asked;
/// "nothing found" is an answer, so it isn't said while one is awaited; the
/// error page is only for a failure with nothing found on the device either
/// (Android SearchResultsContent).
String librarySearchPhase(LibrarySearchState s) {
  final rows = _rowsFor(s);
  final found = rows.results;
  final nothing = found == null && s.results == null && rows.memories.isEmpty && s.memories.isEmpty;
  if (nothing && !s.isSearching && s.error == null) return 'none';
  final empty = switch (s.filter) {
    LibrarySearchFilter.all => (found?.isEmpty ?? true) && rows.memories.isEmpty,
    LibrarySearchFilter.memories => rows.memories.isEmpty,
    LibrarySearchFilter.artists => found?.artists.isEmpty ?? true,
    LibrarySearchFilter.albums => found?.albums.isEmpty ?? true,
    LibrarySearchFilter.songs => found?.tracks.isEmpty ?? true,
    LibrarySearchFilter.playlists => found?.playlists.isEmpty ?? true,
  };
  if (!empty) return 'results';
  // The Memories are on this device: their own empty line waits for the typed words to be read, not for the
  // service, and the service's failure takes nothing from them.
  if (s.filter == LibrarySearchFilter.memories) return rows.answersTyped ? 'results' : 'none';
  if (s.isSearching) return 'searching';
  if (s.error != null) return 'error';
  return found == null ? 'none' : 'empty';
}

/// The search's results for [state]: the All page's tiles, the Memories list,
/// the Songs list, the Artists and Albums grids, Playlists; the error line and
/// the empty state. [taps] decide what a result does.
class LibrarySearchResults extends ConsumerStatefulWidget {
  const LibrarySearchResults({
    super.key,
    required this.state,
    required this.taps,
    required this.scrollFor,
  });

  final LibrarySearchState state;
  final LibrarySearchTaps taps;

  /// The scroll of a scope's type; a [LibraryGridScrollController] for Artists and Albums.
  final ScrollController Function(LibrarySearchScope scope, LibrarySearchFilter filter) scrollFor;

  @override
  ConsumerState<LibrarySearchResults> createState() => _LibrarySearchResultsState();
}

class _LibrarySearchResultsState extends ConsumerState<LibrarySearchResults> {
  @override
  Widget build(BuildContext context) => _results(context, widget.state, LibraryStrings.of(context));

  Widget _results(BuildContext context, LibrarySearchState state, LibraryStrings strings) {
    final phase = librarySearchPhase(state);
    if (phase == 'searching') return const Center(child: YoinLoadingIndicator());
    if (phase == 'error') {
      // The cut cable over a quiet line (not alarm red, owner 2026-12-02), where there is room for it.
      return Padding(
        padding: const EdgeInsets.symmetric(horizontal: DoodleTokens.linePaddingH),
        child: EmptyDoodleColumn(
          doodle: EmptyDoodle.offline,
          reserve: DoodleTokens.libraryErrorReserve,
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              // The failure's own line (connectivity, the server's words), else Search failed.
              EmptyStateLine(userMessageText(context, state.error, strings.errorSearch)),
              TextButton(onPressed: widget.taps.onRetry, child: Text(strings.searchRetry)),
            ],
          ),
        ),
      );
    }
    if (phase == 'none') return const SizedBox.shrink();
    final rows = _rowsFor(state);
    // A playlist deleted on its page (or on its way out) leaves the results too.
    final base = rows.results ?? const SearchResults();
    final shownPlaylists = ref
        .watch(playlistDeletionsProvider)
        .visible(base.playlists, ref.watch(playlistAccountProvider).value);
    final r = identical(shownPlaylists, base.playlists)
        ? base
        : SearchResults(tracks: base.tracks, albums: base.albums, artists: base.artists, playlists: shownPlaylists);
    final bottom = SearchTokens.resultsBottomReserve + MediaQuery.paddingOf(context).bottom;
    final controller = widget.scrollFor(state.scope, state.filter);
    final window = YoinWindowInfo.of(context);
    final columns = state.filter == LibrarySearchFilter.all ? searchTileColumns(window) : SearchTokens.tileMinColumns;
    final page = _pageFor(state, rows, r, columns);
    final empty = switch (state.filter) {
      LibrarySearchFilter.all => page.isEmpty,
      LibrarySearchFilter.memories => false, // its own empty line
      LibrarySearchFilter.artists => r.artists.isEmpty,
      LibrarySearchFilter.albums => r.albums.isEmpty,
      LibrarySearchFilter.songs => r.tracks.isEmpty,
      LibrarySearchFilter.playlists => r.playlists.isEmpty,
    };
    if (empty) return EmptyStatePanel(message: strings.emptySearch, doodle: EmptyDoodle.noResults);
    final error = state.error;
    return Column(
      children: [
        // The failure over what was found on this device, with the way to ask again.
        SpringReveal(
          visible: error != null,
          child: error == null
              ? null
              : _SearchFailureLine(
                  message: userMessageText(context, error, strings.errorSearch),
                  onRetry: widget.taps.onRetry,
                ),
        ),
        Expanded(
          child: NotificationListener<ScrollMetricsNotification>(
            // Rows landing, or a window too tall for the first of them.
            onNotification: (n) {
              if (n.depth == 0) _nearEnd(n.metrics);
              return false;
            },
            child: NotificationListener<ScrollNotification>(
              onNotification: (n) {
                if (n.depth == 0) _nearEnd(n.metrics);
                return false;
              },
              child: _list(context, state, r, page, rows.query, controller, columns, bottom),
            ),
          ),
        ),
      ],
    );
  }

  void _nearEnd(ScrollMetrics metrics) {
    if (!metrics.hasContentDimensions) return;
    if (metrics.extentAfter <= metrics.viewportDimension) widget.taps.onMore?.call();
  }

  /// After a type's last row: why its next page isn't there, and the way to ask again.
  Widget _end(BuildContext context, LibrarySearchState state) {
    final error = state.moreErrors[state.filter];
    final onRetry = widget.taps.onMoreRetry;
    return SpringReveal(
      visible: error != null && onRetry != null,
      child: error == null || onRetry == null
          ? null
          : _SearchFailureLine(
              message: userMessageText(context, error, LibraryStrings.of(context).errorSearch),
              onRetry: onRetry,
            ),
    );
  }

  /// The chosen type's list, for the [query] its rows answer.
  Widget _list(
    BuildContext context,
    LibrarySearchState state,
    SearchResults r,
    LibrarySearchPage page,
    String query,
    ScrollController controller,
    int columns,
    double bottom,
  ) {
    switch (state.filter) {
      case LibrarySearchFilter.artists:
        return _grid(
          context,
          state,
          [for (final a in r.artists) LibraryArtistItem(a)],
          controller as LibraryGridScrollController,
          bottom,
        );
      case LibrarySearchFilter.albums:
        return _grid(
          context,
          state,
          [for (final a in r.albums) LibraryAlbumItem(a)],
          controller as LibraryGridScrollController,
          bottom,
        );
      case LibrarySearchFilter.songs:
        return ListView.builder(
          controller: controller,
          padding: EdgeInsets.only(bottom: bottom),
          itemCount: r.tracks.length + 1,
          itemBuilder: (context, i) => i == r.tracks.length
              ? _end(context, state)
              : _songRow(
                  state,
                  r.tracks[i],
                  key: ValueKey('${r.tracks[i].id}#$i'),
                  onTap: () => widget.taps.onSong(r.tracks, i),
                ),
        );
      case LibrarySearchFilter.playlists:
        return ListView(
          controller: controller,
          padding: EdgeInsets.only(bottom: bottom),
          children: [for (final p in r.playlists) _playlistRow(context, p), _end(context, state)],
        );
      case LibrarySearchFilter.memories:
        return SearchMemoriesList(
          page: page,
          query: query,
          actions: widget.taps.actions(r),
          controller: controller,
          bottom: bottom,
        );
      case LibrarySearchFilter.all:
        return SearchAllTiles(
          page: page,
          query: query,
          actions: widget.taps.actions(r),
          controller: controller,
          columns: columns,
          bottom: bottom,
        );
    }
  }

  // ---------------------------------------------------------------- the tiled page

  (Object?, Object?, Object?, String, int, Object?, Object?)? _pageKey;
  LibrarySearchPage _page = LibrarySearchPage.empty;

  /// The All page and the Memories list, rebuilt only when what they read changes.
  LibrarySearchPage _pageFor(LibrarySearchState state, LibrarySearchRows rows, SearchResults results, int columns) {
    final key = (
      results,
      rows.memories,
      state.ledger,
      rows.query,
      columns,
      state.pinnedBest,
      state.pinnedRelevantKeys,
    );
    final was = _pageKey;
    if (was != null &&
        identical(was.$1, key.$1) &&
        identical(was.$2, key.$2) &&
        identical(was.$3, key.$3) &&
        was.$4 == key.$4 &&
        was.$5 == key.$5 &&
        identical(was.$6, key.$6) &&
        identical(was.$7, key.$7)) {
      return _page;
    }
    _pageKey = key;
    return _page = buildLibrarySearchPage(
      rows.query,
      results,
      rows.memories,
      state.ledger,
      columns: columns,
      pinnedBest: state.pinnedBest,
      pinnedRelevantKeys: state.pinnedRelevantKeys,
    );
  }

  /// A song row; in the catalogue, with Add to library and the line it leaves
  /// under the row (Android SearchSongRow).
  Widget _songRow(LibrarySearchState state, Track track, {required Key key, required VoidCallback onTap}) {
    final held = widget.taps.onSongLongPress;
    final onLongPress = held == null ? null : () => held(track);
    final add = widget.taps.onAddToLibrary;
    if (add == null || !state.canAddToLibrary || state.scope != LibrarySearchScope.catalog) {
      return LibrarySongRow(key: key, track: track, onTap: onTap, onLongPress: onLongPress);
    }
    final membership = state.membership[track.id] ?? LibraryMembership.unknown;
    final feedback = state.feedback[track.id];
    return Column(
      key: key,
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        LibrarySongRow(
          track: track,
          onTap: onTap,
          onLongPress: onLongPress,
          trailing: TrackLibraryButton(
            membership: membership,
            working: state.adding.contains(track.id),
            onPressed: () => add(track),
          ),
        ),
        SpringReveal(
          visible: feedback != null,
          child: feedback == null
              ? null
              : _AddFeedbackLine(
                  feedback: feedback,
                  added: membership == LibraryMembership.added,
                  failure: state.addFailures[track.id],
                ),
        ),
      ],
    );
  }

  Widget _playlistRow(BuildContext context, Playlist p) => LibraryListRow(
    key: ValueKey('playlist:${p.id}'),
    url: libraryCoverUrl(ref, p.coverArt),
    fallbackIcon: YoinSymbols.playlist,
    letterName: p.name,
    title: p.name,
    onTap: () => widget.taps.onItem(context, LibraryPlaylistItem(p)),
  );

  /// A result grid: the usual cells, however few the results.
  Widget _grid(
    BuildContext context,
    LibrarySearchState state,
    List<LibraryItem> items,
    LibraryGridScrollController controller,
    double bottom,
  ) {
    return LayoutBuilder(
      builder: (context, constraints) {
        final width = constraints.maxWidth;
        final columns = libraryGridColumns(width);
        final cell = (width - 32 - LibraryTokens.gridGutterH * (columns - 1)) / columns;
        final extent = libraryCellExtent(cell, MediaQuery.textScalerOf(context));
        controller.anchor.layOut(
          LibraryGridLayout(
            width: width,
            columns: columns,
            stride: extent + LibraryTokens.gridGutterV,
            top: LibraryTokens.gridTopPadding,
          ),
          items.length,
        );
        // Covers take their colour only while the grid rests (Android libraryColorGate).
        return LibraryPaletteGate(
          child: _EndedGrid(
            controller: controller,
            padding: const EdgeInsets.fromLTRB(16, LibraryTokens.gridTopPadding, 16, 0),
            end: Padding(padding: EdgeInsets.only(bottom: bottom), child: _end(context, state)),
            gridDelegate: SliverGridDelegateWithFixedCrossAxisCount(
              crossAxisCount: columns,
              crossAxisSpacing: LibraryTokens.gridGutterH,
              mainAxisSpacing: LibraryTokens.gridGutterV,
              mainAxisExtent: extent,
            ),
            itemCount: items.length,
            itemBuilder: (context, i) => _cell(context, items[i]),
          ),
        );
      },
    );
  }

  Widget _cell(BuildContext context, LibraryItem item) {
    void open() => widget.taps.onItem(context, item);
    return switch (item) {
      LibraryArtistItem(:final artist) => ArtistGridCell(key: ValueKey(item.key), artist: artist, onTap: open),
      LibraryAlbumItem(:final album) => AlbumGridCell(key: ValueKey(item.key), album: album, onTap: open),
      LibraryPlaylistItem(:final playlist) => PlaylistGridCell(
        key: ValueKey(item.key),
        playlist: playlist,
        onTap: open,
      ),
    };
  }
}

/// The results' grid with [end] after its last row, across it.
class _EndedGrid extends GridView {
  _EndedGrid({
    required super.controller,
    required super.padding,
    required super.gridDelegate,
    required super.itemBuilder,
    required super.itemCount,
    required this.end,
  }) : super.builder();

  final Widget end;

  @override
  List<Widget> buildSlivers(BuildContext context) => [
    ...super.buildSlivers(context),
    SliverToBoxAdapter(child: end),
  ];
}

/// The service's failure over the rows found on this device, with the way to
/// ask it again (Android SearchFailureLine).
class _SearchFailureLine extends StatelessWidget {
  const _SearchFailureLine({required this.message, required this.onRetry});

  final String message;
  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsetsDirectional.only(start: SearchTokens.tilePageSide, end: 4),
      child: Row(
        children: [
          Expanded(
            child: Text(
              message,
              style: theme.textTheme.bodyMedium!.copyWith(color: theme.colorScheme.onSurfaceVariant),
            ),
          ),
          TextButton(onPressed: onRetry, child: Text(LibraryStrings.of(context).searchRetry)),
        ],
      ),
    );
  }
}

/// The line under a song after Add to library: Added (primary), waiting for
/// Apple Music, or that it couldn't (error).
class _AddFeedbackLine extends StatelessWidget {
  const _AddFeedbackLine({required this.feedback, required this.added, this.failure});

  final LibraryAddFeedback feedback;
  final bool added;

  /// What the failed add threw: its own line when it has one.
  final Object? failure;

  @override
  Widget build(BuildContext context) {
    final strings = LibraryStrings.of(context);
    final colors = Theme.of(context).colorScheme;
    final (String text, Color color) = added
        ? (strings.searchAdded, colors.primary)
        : switch (feedback) {
            LibraryAddFeedback.added => (strings.searchAdded, colors.primary),
            LibraryAddFeedback.pending => (strings.feedbackApplePending, colors.onSurfaceVariant),
            LibraryAddFeedback.failed => (userMessageText(context, failure, strings.errorAddSong), colors.error),
          };
    return Padding(
      padding: const EdgeInsetsDirectional.only(
        start: LibraryTokens.libraryAddFeedbackStart,
        end: LibraryTokens.rowPaddingH,
        bottom: LibraryTokens.libraryAddFeedbackBottom,
      ),
      child: Text(text, style: Theme.of(context).textTheme.bodySmall!.copyWith(color: color)),
    );
  }
}
