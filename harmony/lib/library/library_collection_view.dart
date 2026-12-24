import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../desktop/desktop_item_menu.dart';
import '../desktop/desktop_layout.dart' show DesktopShellScope;
import '../data/model/model.dart';
import '../data/release/release_marks.dart';
import '../detail/detail_strings.dart';
import '../detail/detail_track_menu.dart';
import '../detail/playback_projection.dart';
import '../detail/playlist_detail_view_model.dart' show playlistHeroCover;
import '../detail/release_kind_labels.dart';
import '../home/home_ui_state.dart' show HomeCardKind;
import '../home/widgets/home_artwork.dart' show BackdropCover;
import '../nowplaying/haptics.dart';
import '../playback/playback_context.dart';
import '../playback/playback_controller.dart';
import '../theme/motion.dart';
import '../theme/tokens.dart';
import '../ui/adaptive/yoin_window_info.dart';
import '../ui/component/cover_band_badges.dart';
import '../ui/component/empty_state_panel.dart';
import '../ui/component/equalizer_glyph.dart';
import '../ui/component/explicit_badge.dart';
import '../ui/component/media_artwork.dart';
import '../ui/component/meta_line.dart';
import '../ui/component/seam/seam.dart';
import '../ui/component/song_list_item.dart' show HorizontalSpringReveal, SpringColorBuilder;
import '../ui/component/spring_cross_fade.dart';
import '../ui/component/yoin_fast_scroller.dart';
import '../ui/component/yoin_loading_indicator.dart';
import 'library_cells.dart';
import 'library_collection.dart';
import 'library_grid_anchor.dart';
import 'library_morph_cell.dart';
import 'library_palette_gate.dart';
import 'library_sort.dart';
import 'library_strings.dart';
import 'library_view_model.dart';
import 'library_views.dart';
import 'new_playlist_fab.dart';

/// The collection's one scroll view (tests find it by this key).
const libraryCollectionKey = PageStorageKey<String>('library-collection');

/// Library's collection (Android LibraryCollection): every view in ONE grid, the chips filtering it
/// (Spotify's Your Library, owner 2026-12-02). A filter switch is a change of the grid's cells, not of
/// page: cells the new view doesn't list fade out, the ones it shares glide to their new places on the
/// spatial spring, and its own fade in. Every view is a grid of shape-backed covers (Recents' cards:
/// Home's backdrop shapes, artists round) by default; [layout] turns the whole collection to rows, the
/// cells morphing between the two ([LibraryMorphCell]). With reduced motion both are a plain fade.
///
/// Each view comes back where it was left: a switch records the first row shown and returns to the next
/// view's own (the top for one not yet seen). At the top of both, nothing scrolls, so the switch is seen
/// whole.
class LibraryCollectionView extends ConsumerStatefulWidget {
  const LibraryCollectionView({
    super.key,
    required this.state,
    required this.model,
    required this.layout,
    required this.onLayoutChange,
    this.animateLayout = true,
    this.canCreatePlaylist = false,
  });

  final LibraryContent state;
  final LibraryCollectionModel model;
  final LibraryLayout layout;
  final ValueChanged<LibraryLayout> onLayoutChange;

  /// A layout change morphs; false snaps it (the stored layout arriving).
  final bool animateLayout;

  /// The service makes playlists: Playlists offers New playlist.
  final bool canCreatePlaylist;

  @override
  ConsumerState<LibraryCollectionView> createState() => _LibraryCollectionViewState();
}

/// Where a view was left: the first item of its top row (null: the head) and how far past it.
typedef _Place = ({String? key, double offset, double width});

class _LibraryCollectionViewState extends ConsumerState<LibraryCollectionView> with TickerProviderStateMixin {
  final _controller = LibraryGridScrollController();
  late final _motion = LibraryCollectionMotion(this);
  final _places = <LibraryTab, _Place>{};
  final _stackKey = GlobalKey(debugLabel: 'library collection');

  /// 0 = grid, 1 = list; the cells' glide and this are the same spring, so a cover resizes on the very
  /// curve that carries it to its new slot.
  late final SpringValue _morph = SpringValue(
    vsync: this,
    initial: widget.layout == LibraryLayout.list ? 1 : 0,
    spring: YoinSprings.defaultSpatial,
  );

  /// Cells leaving on a switch, drawn where they were while they fade out.
  List<_Ghost> _ghosts = const [];

  /// The last build's geometry, for ghosts drawn after it changed.
  _Geometry? _geometry;

  @override
  void initState() {
    super.initState();
    _motion.fade.animation.addStatusListener(_onFadeStatus);
  }

  @override
  void dispose() {
    _motion.dispose();
    _morph.dispose();
    _controller.dispose();
    super.dispose();
  }

  void _onFadeStatus(AnimationStatus status) {
    if (status.isAnimating || _ghosts.isEmpty || !mounted) return;
    setState(() => _ghosts = const []);
  }

  /// Out of sight (its clocks standing still), or in the very frame it is shown again: what changed behind Home comes
  /// in that frame, all at once, and is laid out in place. It used to play out over the page as it faded in.
  bool _arriving = false;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (!TickerMode.valuesOf(context).enabled) {
      _arriving = true;
    } else if (_arriving) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted) _arriving = !TickerMode.valuesOf(context).enabled;
      });
    }
  }

  bool get _reduceMotion => MediaQuery.maybeDisableAnimationsOf(context) ?? false;

  @override
  void didUpdateWidget(LibraryCollectionView old) {
    super.didUpdateWidget(old);
    final tabChanged = old.state.selected != widget.state.selected;
    final layoutChanged = old.layout != widget.layout;
    final cellsChanged = !_sameKeys(old.model.cells, widget.model.cells);
    if (tabChanged) _keepPlace(old);
    if (!tabChanged && !layoutChanged && !cellsChanged) return;
    final animate = !_arriving && (!layoutChanged || widget.animateLayout);
    final reduce = _reduceMotion;
    final target = widget.layout == LibraryLayout.list ? 1.0 : 0.0;
    if (layoutChanged) {
      animate && !reduce ? _morph.animateTo(target) : _morph.snapTo(target);
    }
    if (!animate) return;
    // The order read on coming back to the Library: in place, under the page's own fade.
    if (!tabChanged && !layoutChanged && old.state.arrival != widget.state.arrival) return;
    _beginSwitch(old, reduce: reduce, layoutChanged: layoutChanged);
  }

  /// Records where [old]'s view was left and asks for the new view's own place.
  void _keepPlace(LibraryCollectionView old) {
    final anchor = _controller.anchor;
    final pixels = _controller.hasClients ? _controller.position.pixels : 0.0;
    final oldItems = old.model.cells.skip(old.model.leadingItems).toList();
    if (pixels <= 0) {
      _places.remove(old.state.selected);
    } else {
      final key = anchor.index >= 0 && anchor.index < oldItems.length ? oldItems[anchor.index].key : null;
      _places[old.state.selected] = (key: key, offset: anchor.offset, width: anchor.width);
    }
    final saved = _places[widget.state.selected];
    var index = -1;
    var offset = 0.0;
    if (saved != null) {
      final items = widget.model.cells.skip(widget.model.leadingItems).toList();
      final found = saved.key == null ? -1 : items.indexWhere((c) => c.key == saved.key);
      if (saved.key == null || found >= 0) {
        index = found;
        // Back at the width it was left at it lands exactly; at another, its row comes to the top.
        offset = saved.width == _geometry?.width ? saved.offset : 0;
      }
    }
    anchor.restoreTo(index, offset);
  }

  void _beginSwitch(LibraryCollectionView old, {required bool reduce, required bool layoutChanged}) {
    final box = _stackKey.currentContext?.findRenderObject() as RenderBox?;
    final geometry = _geometry;
    if (box == null || !box.hasSize || !box.attached || geometry == null) return;
    final origin = box.localToGlobal(Offset.zero);
    final viewport = origin & box.size;
    final shown = {
      for (final MapEntry(:key, :value) in _motion.snapshot().entries)
        if (value.overlaps(viewport)) key: value,
    };
    final newKeys = {for (final c in widget.model.cells) c.key};
    final oldCells = {for (final c in old.model.cells) c.key: c};
    const head = LibraryHeadCell();
    final glide = <String, Rect>{};
    final stay = <String>{head.key};
    final leaving = <String, Rect>{};
    for (final MapEntry(:key, :value) in shown.entries) {
      if (key == head.key) continue;
      final shared = newKeys.contains(key);
      if (reduce && layoutChanged) {
        // A plain cross-fade of the two layouts.
        leaving[key] = value;
      } else if (!shared) {
        leaving[key] = value;
      } else if (reduce) {
        stay.add(key);
      } else {
        glide[key] = value;
      }
    }
    final env = geometry.env;
    final oldTab = old.state.selected;
    final progress = AlwaysStoppedAnimation<double>(_morph.value);
    _ghosts = [
      for (final MapEntry(:key, :value) in leaving.entries)
        if (oldCells[key] case final cell?)
          _Ghost(
            rect: value.shift(-origin),
            builder: (context) => _cellBody(context, cell, env, oldTab, old.state, progress),
          ),
    ];
    // Grid to list and back, the cells resize themselves on [_morph].
    _motion.begin(glideFrom: glide, stay: stay, resize: !layoutChanged);
  }

  static bool _sameKeys(List<LibraryCell> a, List<LibraryCell> b) {
    if (identical(a, b)) return true;
    if (a.length != b.length) return false;
    for (var i = 0; i < a.length; i++) {
      if (a[i].key != b[i].key) return false;
    }
    return true;
  }

  void _maybeLoadMore(ScrollMetrics metrics) {
    if (widget.state.selected != LibraryTab.songs || widget.state.songsMore != SongsMore.available) return;
    if (metrics.extentAfter <= metrics.viewportDimension) ref.read(libraryViewModelProvider.notifier).loadMoreSongs();
  }

  @override
  Widget build(BuildContext context) {
    final state = widget.state;
    final model = widget.model;
    final tab = state.selected;
    final strings = LibraryStrings.of(context);
    final bottom = libraryBottomPadding(context);
    final window = YoinWindowInfo.of(context);
    final scaler = MediaQuery.textScalerOf(context);
    return LayoutBuilder(
      builder: (context, constraints) {
        final width = constraints.maxWidth;
        final list = widget.layout == LibraryLayout.list;
        final gridColumns = libraryViewGridColumns(
          width: width,
          height: constraints.maxHeight,
          itemCount: model.itemCount,
          bottom: bottom,
          sortRow: true,
          compactHeight: window.isCompactHeight,
          scaler: scaler,
        );
        final listColumns = libraryListColumns(width, compactHeight: window.isCompactHeight);
        final gridWidth = _span(width, gridColumns);
        final rowWidth = _span(width, listColumns);
        final columns = list ? listColumns : gridColumns;
        final extent = list ? LibraryTokens.listThumb : libraryCellExtent(gridWidth, scaler);
        final gap = list ? LibraryTokens.listRowGap : LibraryTokens.gridGutterV;
        final viewport = constraints.maxHeight.isFinite ? constraints.maxHeight - LibraryTokens.gridTopPadding - bottom : 480.0;
        final statusHeight = math.max(
          LibraryTokens.statusMinHeight,
          viewport - LibraryTokens.sparseSortRow - LibraryTokens.gridGutterV,
        );
        final env = _CellEnv(
          list: list,
          gridWidth: gridWidth,
          rowWidth: rowWidth,
          statusHeight: statusHeight,
          progress: _morph.animation,
        );
        final geometry = _Geometry(width: width, env: env);
        _geometry = geometry;
        final anchor = _controller.anchor
          ..layOut(
            LibraryGridLayout(width: width, columns: columns, stride: extent + gap, top: LibraryTokens.gridTopPadding),
            model.itemCount,
          );

        Widget flip(LibraryCell cell, Widget child) =>
            LibraryFlipCell(key: ValueKey(cell.key), motion: _motion, cellKey: cell.key, child: child);

        final leading = model.cells.take(model.leadingItems).toList();
        final slivers = <Widget>[
          SliverPadding(
            padding: const EdgeInsets.fromLTRB(16, LibraryTokens.gridTopPadding, 16, 0),
            sliver: SliverToBoxAdapter(
              child: LibraryGridHead(
                anchor: anchor,
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [for (final cell in leading) flip(cell, _cellBody(context, cell, env, tab, state, env.progress))],
                ),
              ),
            ),
          ),
        ];
        // The rest: runs of items in the grid, each wide line on its own.
        var run = <LibraryCell>[];
        void flush() {
          if (run.isEmpty) return;
          final cells = run;
          run = <LibraryCell>[];
          slivers.add(
            SliverPadding(
              padding: const EdgeInsets.symmetric(horizontal: 16),
              sliver: SliverGrid.builder(
                gridDelegate: SliverGridDelegateWithFixedCrossAxisCount(
                  crossAxisCount: columns,
                  crossAxisSpacing: LibraryTokens.gridGutterH,
                  mainAxisSpacing: gap,
                  mainAxisExtent: extent,
                ),
                itemCount: cells.length,
                findChildIndexCallback: (key) {
                  final k = (key as ValueKey<String>).value;
                  final i = cells.indexWhere((c) => c.key == k);
                  return i < 0 ? null : i;
                },
                itemBuilder: (context, i) => flip(cells[i], _cellBody(context, cells[i], env, tab, state, env.progress)),
              ),
            ),
          );
        }

        for (final cell in model.cells.skip(model.leadingItems)) {
          if (!cell.wide) {
            run.add(cell);
            continue;
          }
          flush();
          slivers.add(
            SliverPadding(
              padding: const EdgeInsets.symmetric(horizontal: 16),
              sliver: SliverToBoxAdapter(child: flip(cell, _cellBody(context, cell, env, tab, state, env.progress))),
            ),
          );
        }
        flush();
        slivers.add(SliverPadding(padding: EdgeInsets.only(bottom: bottom)));

        final scroll = NotificationListener<ScrollMetricsNotification>(
          onNotification: (n) {
            _maybeLoadMore(n.metrics);
            return false;
          },
          child: NotificationListener<ScrollUpdateNotification>(
            onNotification: (n) {
              _maybeLoadMore(n.metrics);
              return false;
            },
            child: YoinFastScroller(
              controller: _controller,
              itemCount: model.itemCount,
              columns: columns,
              enabled: libraryHasFastScroller(tab),
              marks: libraryMarks(strings, model.sections),
              bottomInset: bottom,
              onJumped: () => anchor.jumped(_controller.position.pixels, [for (final s in model.sections) s.startIndex]),
              // Covers take their colour only while the grid rests (Android libraryColorGate).
              child: LibraryPaletteGate(
                child: CustomScrollView(
                  key: libraryCollectionKey,
                  controller: _controller,
                  physics: libraryScrollPhysics,
                  slivers: slivers,
                ),
              ),
            ),
          ),
        );
        final canCreate = tab == LibraryTab.playlists && widget.canCreatePlaylist && state.shownPlaylists != null;
        return Stack(
          key: _stackKey,
          fit: StackFit.expand,
          children: [
            scroll,
            if (_ghosts.isNotEmpty)
              IgnorePointer(
                child: ExcludeSemantics(
                  child: ClipRect(
                    child: FadeTransition(
                      opacity: _motion.fade.animation.drive(_OneMinus()),
                      child: Stack(
                        children: [
                          for (final g in _ghosts) Positioned.fromRect(rect: g.rect, child: Builder(builder: g.builder)),
                        ],
                      ),
                    ),
                  ),
                ),
              ),
            PositionedDirectional(
              end: PlaylistFabTokens.endMargin,
              bottom: bottom,
              child: SpringPresence(
                visible: canCreate,
                hiddenScale: 0.8,
                child: NewPlaylistFab(controller: _controller),
              ),
            ),
          ],
        );
      },
    );
  }

  /// One cell's content: a wide line, or an item's morph cell.
  Widget _cellBody(
    BuildContext context,
    LibraryCell cell,
    _CellEnv env,
    LibraryTab tab,
    LibraryContent state,
    Animation<double> progress,
  ) {
    final strings = LibraryStrings.of(context);
    final vm = ref.read(libraryViewModelProvider.notifier);
    final inAll = tab == LibraryTab.all;
    return switch (cell) {
      LibraryHeadCell() => LibraryCollectionHead(
        tab: tab,
        // A view without orders (Songs, Favorites) shows none; the head keeps the last one while it fades.
        sort: state.sorts[tab] ?? librarySortOptions(tab).firstOrNull ?? LibrarySort.recents,
        layout: widget.layout,
        onLayoutChange: widget.onLayoutChange,
      ),
      LibrarySectionCell(:final section) => _SectionTitle(switch (section) {
        LibraryFavoritesSection.artists => strings.favoritesSectionArtists,
        LibraryFavoritesSection.albums => strings.favoritesSectionAlbums,
        LibraryFavoritesSection.songs => strings.favoritesSectionSongs,
      }),
      LibraryStatusCell(tab: final statusTab, :final loading) => SizedBox(
        height: env.statusHeight,
        // One line for every view's: a filter switch cross-fades the message in place.
        child: SpringCrossFade(
          childKey: (statusTab, loading),
          child: loading
              ? const Center(child: YoinLoadingIndicator())
              : EmptyStatePanel(message: _emptyText(strings, statusTab), physics: const NeverScrollableScrollPhysics()),
        ),
      ),
      LibraryFootCell(:final more) => LibrarySongsFoot(more: more, onRetry: vm.loadMoreSongs),
      LibraryArtistCell(:final artist) => _ArtistCell(
        artist: artist,
        inAll: inAll,
        env: env,
        progress: progress,
        onTap: () => openLibraryItem(context, ref, LibraryArtistItem(artist)),
      ),
      LibraryAlbumCell(:final album) => _AlbumCell(
        album: album,
        inAll: inAll,
        env: env,
        progress: progress,
        onTap: () => openLibraryItem(context, ref, LibraryAlbumItem(album)),
      ),
      LibraryPlaylistCell(:final playlist) => _PlaylistCell(
        playlist: playlist,
        inAll: inAll,
        env: env,
        progress: progress,
        onTap: () => openLibraryItem(context, ref, LibraryPlaylistItem(playlist)),
      ),
      LibrarySongCell(:final track, :final index, :final favorite) => _SongCell(
        track: track,
        env: env,
        progress: progress,
        onTap: () {
          final playback = ref.read(playbackControllerProvider.notifier);
          if (favorite) {
            playback.playTracks(
              state.favorites?.tracks ?? [track],
              startIndex: index,
              context: const FavoritesPlaybackContext(),
            );
          } else {
            playback.playTracks(state.songs ?? [track], startIndex: index);
          }
        },
      ),
    };
  }
}

String _emptyText(LibraryStrings s, LibraryTab tab) => switch (tab) {
  LibraryTab.all => s.emptyAll,
  LibraryTab.playlists => s.emptyPlaylists,
  LibraryTab.artists => s.emptyArtists,
  LibraryTab.albums => s.emptyAlbums,
  LibraryTab.songs => s.emptySongs,
  LibraryTab.favorites => s.emptyFavorites,
};

/// A cell's width when [columns] share [width] inside the page's 16 margins.
double _span(double width, int columns) =>
    math.max(1, (width - 32 - LibraryTokens.gridGutterH * (columns - 1)) / columns);

/// List rows: one column on a phone (Compact, not a landscape handset); past it, as many
/// [LibraryTokens.listMinWidth] rows as fit side by side (Android libraryListCells).
int libraryListColumns(double width, {required bool compactHeight}) {
  if (width < 600 && !compactHeight) return 1;
  return math.max(1, ((width - 32 + LibraryTokens.gridGutterH) / (LibraryTokens.listMinWidth + LibraryTokens.gridGutterH)).floor());
}

/// What every cell of one build shares.
@immutable
class _CellEnv {
  const _CellEnv({
    required this.list,
    required this.gridWidth,
    required this.rowWidth,
    required this.statusHeight,
    required this.progress,
  });

  final bool list;
  final double gridWidth;
  final double rowWidth;
  final double statusHeight;
  final Animation<double> progress;
}

class _Geometry {
  _Geometry({required this.width, required this.env});

  final double width;
  final _CellEnv env;
}

class _Ghost {
  const _Ghost({required this.rect, required this.builder});

  final Rect rect;
  final WidgetBuilder builder;
}

class _OneMinus extends Animatable<double> {
  @override
  double transform(double t) => (1 - t).clamp(0.0, 1.0);
}

// ── Motion ────────────────────────────────────────────────────────────────

/// The collection's switch motion, shared by its cells ([LibraryFlipCell]): where each cell showed before
/// a switch, so the cells two views share glide from there to their new places on the spatial spring
/// ([place]), while the cells new to the screen fade in on the effects spring ([fade]).
class LibraryCollectionMotion {
  LibraryCollectionMotion(TickerProvider vsync)
    : place = SpringValue(vsync: vsync, initial: 1, spring: YoinSprings.defaultSpatial),
      fade = SpringValue(vsync: vsync, initial: 1, spring: YoinSprings.defaultEffects) {
    place.animation.addStatusListener(_settle);
    fade.animation.addStatusListener(_settle);
  }

  final SpringValue place;
  final SpringValue fade;

  final Map<String, RenderLibraryFlipCell> _live = {};
  Map<String, Rect> _from = const {};

  /// Each gliding cell's way to its new place: how far off it started, and how large against its new size (a view
  /// with fewer columns has larger cells).
  final Map<String, ({Offset shift, double scale})> _delta = {};
  bool _resize = false;
  Set<String> _stay = const {};
  bool _active = false;

  /// A switch is playing out.
  bool get active => _active;

  /// Where each cell on screen shows now (global), as it is drawn: mid-glide, where the glide has it.
  Map<String, Rect> snapshot() => {
    for (final MapEntry(:key, :value) in _live.entries)
      if (value.attached && value.hasSize)
        key: (value.localToGlobal(Offset.zero) + _poseOf(value).shift) & (value.size * _poseOf(value).scale),
  };

  /// Starts a switch: the cells in [glideFrom] glide from those global places (and with [resize] from those sizes),
  /// [stay] stay as they are, every other cell drawn fades in.
  void begin({required Map<String, Rect> glideFrom, required Set<String> stay, required bool resize}) {
    // Snapping settles the springs (and their status listeners) first; the switch starts after.
    place.snapTo(0);
    fade.snapTo(0);
    place.animateTo(1);
    fade.animateTo(1);
    _from = Map.of(glideFrom);
    _delta.clear();
    _stay = stay;
    _resize = resize;
    _active = true;
    for (final cell in _live.values) {
      cell.markNeedsPaint();
    }
  }

  void _settle(AnimationStatus status) {
    if (place.animation.isAnimating || fade.animation.isAnimating) return;
    _active = false;
    _from = const {};
    _delta.clear();
  }

  static const _atRest = (shift: Offset.zero, scale: 1.0);

  /// How far from its laid-out place [cell] draws now, and how large against its laid-out size.
  ({Offset shift, double scale}) _poseOf(RenderLibraryFlipCell cell) {
    if (!_active || _stay.contains(cell.cellKey)) return _atRest;
    var delta = _delta[cell.cellKey];
    if (delta == null) {
      final from = _from.remove(cell.cellKey);
      if (from == null || !cell.attached) return _atRest;
      delta = (
        shift: from.topLeft - cell.localToGlobal(Offset.zero),
        scale: _resize && cell.size.width > 0 ? from.width / cell.size.width : 1.0,
      );
      _delta[cell.cellKey] = delta;
    }
    final left = 1 - place.value;
    return (shift: delta.shift * left, scale: math.max(0.01, 1 + (delta.scale - 1) * left));
  }

  /// How opaque [cell] draws now: new to the screen, it fades in.
  double _opacityOf(RenderLibraryFlipCell cell) {
    final key = cell.cellKey;
    if (!_active || _stay.contains(key) || _delta.containsKey(key) || _from.containsKey(key)) return 1;
    return fade.value.clamp(0.0, 1.0);
  }

  void dispose() {
    place.dispose();
    fade.dispose();
  }
}

/// One cell of the collection in its [motion]: drawn where the switch has it, its laid-out place known.
class LibraryFlipCell extends SingleChildRenderObjectWidget {
  const LibraryFlipCell({super.key, required this.motion, required this.cellKey, super.child});

  final LibraryCollectionMotion motion;
  final String cellKey;

  @override
  RenderLibraryFlipCell createRenderObject(BuildContext context) => RenderLibraryFlipCell(motion, cellKey);

  @override
  void updateRenderObject(BuildContext context, RenderLibraryFlipCell renderObject) {
    renderObject
      ..motion = motion
      ..cellKey = cellKey;
  }
}

class RenderLibraryFlipCell extends RenderProxyBox {
  RenderLibraryFlipCell(this._motion, this._cellKey);

  LibraryCollectionMotion _motion;
  String _cellKey;

  LibraryCollectionMotion get motion => _motion;
  set motion(LibraryCollectionMotion value) {
    if (identical(value, _motion)) return;
    if (attached) _detachFrom(_motion);
    _motion = value;
    if (attached) _attachTo(_motion);
  }

  String get cellKey => _cellKey;
  set cellKey(String value) {
    if (value == _cellKey) return;
    if (attached && identical(_motion._live[_cellKey], this)) _motion._live.remove(_cellKey);
    _cellKey = value;
    if (attached) _motion._live[_cellKey] = this;
  }

  void _attachTo(LibraryCollectionMotion m) {
    m._live[_cellKey] = this;
    m.place.animation.addListener(markNeedsPaint);
    m.fade.animation.addListener(markNeedsPaint);
  }

  void _detachFrom(LibraryCollectionMotion m) {
    if (identical(m._live[_cellKey], this)) m._live.remove(_cellKey);
    m.place.animation.removeListener(markNeedsPaint);
    m.fade.animation.removeListener(markNeedsPaint);
  }

  @override
  void attach(PipelineOwner owner) {
    super.attach(owner);
    _attachTo(_motion);
  }

  @override
  void detach() {
    _detachFrom(_motion);
    super.detach();
  }

  @override
  void paint(PaintingContext context, Offset offset) {
    final child = this.child;
    if (child == null) return;
    final pose = _motion._poseOf(this);
    final at = offset + pose.shift;
    final opacity = _motion._opacityOf(this);
    if (pose.scale != 1) {
      context.pushTransform(
        needsCompositing,
        at,
        Matrix4.diagonal3Values(pose.scale, pose.scale, 1),
        (context, offset) => context.paintChild(child, offset),
      );
    } else if (opacity >= 1) {
      context.paintChild(child, at);
    } else if (opacity > 0) {
      context.pushOpacity(at, (opacity * 255).round(), (context, offset) => context.paintChild(child, offset));
    }
  }

  @override
  bool hitTestChildren(BoxHitTestResult result, {required Offset position}) {
    return result.addWithPaintTransform(
      transform: _poseTransform,
      position: position,
      hitTest: (result, position) => super.hitTestChildren(result, position: position),
    );
  }

  Matrix4 get _poseTransform {
    final (:shift, :scale) = _motion._poseOf(this);
    return Matrix4.diagonal3Values(scale, scale, 1)..setTranslationRaw(shift.dx, shift.dy, 0);
  }

  @override
  void applyPaintTransform(RenderBox child, Matrix4 transform) {
    transform.multiply(_poseTransform);
  }
}

/// [child] fading in and out (and scaling from [hiddenScale]) on the effects / spatial springs as
/// [visible] changes (Compose AnimatedVisibility with fadeIn + scaleIn); hidden, it takes no touches.
class SpringPresence extends StatefulWidget {
  const SpringPresence({super.key, required this.visible, required this.child, this.hiddenScale = 1});

  final bool visible;
  final double hiddenScale;
  final Widget child;

  @override
  State<SpringPresence> createState() => _SpringPresenceState();
}

class _SpringPresenceState extends State<SpringPresence> with TickerProviderStateMixin {
  late final SpringValue _alpha = SpringValue(
    vsync: this,
    initial: widget.visible ? 1 : 0,
    spring: YoinSprings.defaultEffects,
  );
  late final SpringValue _scale = SpringValue(
    vsync: this,
    initial: widget.visible ? 1 : widget.hiddenScale,
    spring: YoinSprings.standardDefaultSpatial,
  );

  @override
  void didUpdateWidget(SpringPresence old) {
    super.didUpdateWidget(old);
    if (old.visible == widget.visible) return;
    final reduce = MediaQuery.maybeDisableAnimationsOf(context) ?? false;
    _alpha.animateTo(widget.visible ? 1 : 0);
    final scale = widget.visible ? 1.0 : widget.hiddenScale;
    reduce ? _scale.snapTo(scale) : _scale.animateTo(scale);
  }

  @override
  void dispose() {
    _alpha.dispose();
    _scale.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => AnimatedBuilder(
    animation: Listenable.merge([_alpha.animation, _scale.animation]),
    child: widget.child,
    builder: (context, child) {
      final alpha = _alpha.value.clamp(0.0, 1.0);
      if (alpha <= 0.001 && !widget.visible) return const SizedBox.shrink();
      return IgnorePointer(
        ignoring: !widget.visible,
        child: ExcludeSemantics(
          excluding: !widget.visible,
          child: Opacity(
            opacity: alpha,
            child: Transform.scale(scale: _scale.value, child: child),
          ),
        ),
      );
    },
  );
}

// ── The head ─────────────────────────────────────────────────────────────

/// The head of Library's collection, Spotify's "↕ Recents ……… ⊞" (Android LibraryCollectionHead): the
/// view's order on the left (only where it offers two or more, [LibrarySortRow]) and the grid / list
/// switch at the right end, on every view. One line for every filter (one key), so a filter switch
/// leaves it in place: the order's name cross-fades, and a view without orders lets it fade out.
class LibraryCollectionHead extends StatefulWidget {
  const LibraryCollectionHead({
    super.key,
    required this.tab,
    required this.sort,
    required this.layout,
    required this.onLayoutChange,
  });

  final LibraryTab tab;
  final LibrarySort sort;
  final LibraryLayout layout;
  final ValueChanged<LibraryLayout> onLayoutChange;

  @override
  State<LibraryCollectionHead> createState() => _LibraryCollectionHeadState();
}

class _LibraryCollectionHeadState extends State<LibraryCollectionHead> {
  // The last order shown stays while the label fades out.
  late LibraryTab _tab = widget.tab;
  late LibrarySort _sort = widget.sort;

  bool _offersSort(LibraryTab tab) => librarySortOptions(tab).length >= 2;

  @override
  Widget build(BuildContext context) {
    final shown = _offersSort(widget.tab);
    if (shown) {
      _tab = widget.tab;
      _sort = widget.sort;
    }
    return ConstrainedBox(
      constraints: const BoxConstraints(minHeight: LibraryTokens.sparseSortRow),
      child: Row(
        children: [
          Expanded(
            child: Align(
              alignment: AlignmentDirectional.centerStart,
              child: SpringPresence(
                visible: shown,
                child: SpringCrossFade(
                  // A different order (or the same name in another view's menu) cross-fades.
                  childKey: (_sort, librarySortOptions(_tab).length),
                  fit: StackFit.loose,
                  child: LibrarySortRow(tab: _tab, sort: _sort),
                ),
              ),
            ),
          ),
          LibraryLayoutToggle(layout: widget.layout, onLayoutChange: widget.onLayoutChange),
        ],
      ),
    );
  }
}

/// Grid ↔ list, at the sort row's end (Android LibraryLayoutToggle; Spotify's Your Library). The mark is
/// the layout a tap switches to: rows while the grid shows, cards while the list does.
class LibraryLayoutToggle extends StatelessWidget {
  const LibraryLayoutToggle({super.key, required this.layout, required this.onLayoutChange});

  final LibraryLayout layout;
  final ValueChanged<LibraryLayout> onLayoutChange;

  @override
  Widget build(BuildContext context) {
    final strings = LibraryStrings.of(context);
    final next = layout == LibraryLayout.grid ? LibraryLayout.list : LibraryLayout.grid;
    final label = next == LibraryLayout.list ? strings.layoutShowList : strings.layoutShowGrid;
    final rtl = Directionality.of(context) == TextDirection.rtl;
    final colors = Theme.of(context).colorScheme;
    return Transform.translate(
      // The mark's own edge sits on the page's: the button's padding reaches into the margin.
      offset: Offset(rtl ? -LibraryTokens.layoutTogglePressBleed : LibraryTokens.layoutTogglePressBleed, 0),
      child: SeamFade(
        fontSize: LibraryTokens.layoutToggleIcon,
        child: IconButton(
          key: const ValueKey('library-layout-toggle'),
          tooltip: label,
          onPressed: () {
            YoinHaptics.tick();
            onLayoutChange(next);
          },
          icon: SpringCrossFade(
            childKey: next,
            fit: StackFit.loose,
            child: _ScaleIn(
              key: ValueKey(next),
              child: Icon(
                next == LibraryLayout.list ? YoinSymbols.viewList : YoinSymbols.viewCards,
                size: LibraryTokens.layoutToggleIcon,
                color: colors.onSurfaceVariant,
              ),
            ),
          ),
        ),
      ),
    );
  }
}

/// Grows from 0.6 on the standard spatial spring as it first shows (the switch's new mark).
class _ScaleIn extends StatefulWidget {
  const _ScaleIn({super.key, required this.child});

  final Widget child;

  @override
  State<_ScaleIn> createState() => _ScaleInState();
}

class _ScaleInState extends State<_ScaleIn> with SingleTickerProviderStateMixin {
  late final SpringValue _scale = SpringValue(vsync: this, initial: 0.6, spring: YoinSprings.standardDefaultSpatial);

  @override
  void initState() {
    super.initState();
    _scale.animateTo(1);
  }

  @override
  void dispose() {
    _scale.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => ScaleTransition(scale: _scale.animation, child: widget.child);
}

/// Favorites' group title (SectionHeader with the grid's own margin: no second 16).
class _SectionTitle extends StatelessWidget {
  const _SectionTitle(this.text);

  final String text;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.only(top: SearchTokens.sectionHeaderTop, bottom: SearchTokens.sectionHeaderBottom),
      child: SeamFade(
        fontSize: theme.textTheme.labelLarge?.fontSize ?? 14,
        child: Text(text, style: theme.textTheme.labelLarge?.copyWith(color: theme.colorScheme.onSurfaceVariant)),
      ),
    );
  }
}

// ── Cells ─────────────────────────────────────────────────────────────────

class _CellText extends StatelessWidget {
  const _CellText(this.text, {this.title = false});

  final String text;
  final bool title;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final style = title
        ? theme.textTheme.titleSmall?.copyWith(color: theme.colorScheme.onSurface)
        : theme.textTheme.bodySmall?.copyWith(color: theme.colorScheme.onSurfaceVariant);
    return SeamFade(
      fontSize: style?.fontSize ?? 14,
      child: Text(text, maxLines: 1, overflow: TextOverflow.ellipsis, softWrap: false, style: style),
    );
  }
}

/// "Kind · creator": a row's line in All, where the kinds mix (Spotify's).
class _KindLine extends StatelessWidget {
  const _KindLine({required this.kind, this.creator});

  final String kind;
  final String? creator;

  @override
  Widget build(BuildContext context) => SeamFade(
    fontSize: Theme.of(context).textTheme.bodySmall?.fontSize ?? 12,
    child: MetaLine(
      groups: [
        MetaPlain(kind),
        if (creator?.trim().isNotEmpty ?? false) MetaMuted(creator!.trim()),
      ],
    ),
  );
}

/// Round, as everywhere (Recents' artists): no backdrop shape behind a portrait.
class _ArtistCell extends ConsumerWidget {
  const _ArtistCell({
    required this.artist,
    required this.inAll,
    required this.env,
    required this.progress,
    required this.onTap,
  });

  final Artist artist;
  final bool inAll;
  final _CellEnv env;
  final Animation<double> progress;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final strings = LibraryStrings.of(context);
    final count = artist.albumCount;
    return LibraryMorphCell(
      progress: progress,
      list: env.list,
      gridWidth: env.gridWidth,
      rowWidth: env.rowWidth,
      centered: true,
      semanticsLabel: artist.name,
      onTap: onTap,
      // The desktop shell's right click: the cover's menu (YOI-93).
      onLongPress: DesktopShellScope.of(context)
          ? () => openDesktopItemMenu(
              context,
              DesktopMenuItem(
                kind: DesktopItemKind.artist,
                id: artist.id,
                title: artist.name,
                cover: artist.coverArt,
                onOpen: onTap,
              ),
            )
          : null,
      artwork: SeamDissolve(
        round: true,
        child: MediaArtwork(
          url: libraryCoverUrl(ref, artist.coverArt),
          fallbackIcon: YoinSymbols.artist,
          circle: true,
          decodeWidth: (env.gridWidth * MediaQuery.devicePixelRatioOf(context)).round(),
        ),
      ),
      title: _CellText(artist.name, title: true),
      gridSubtitle: count == null ? null : _CellText(strings.artistGridAlbumCount(count)),
      listSubtitle: inAll
          ? _CellText(strings.kindArtist)
          : count == null
          ? null
          : _CellText(strings.artistRowAlbumCount(count)),
    );
  }
}

/// Home's album shape behind the cover; the kind, the version tag and the "E" on the shape's band in the
/// grid, at the row's end in the list.
class _AlbumCell extends ConsumerWidget {
  const _AlbumCell({
    required this.album,
    required this.inAll,
    required this.env,
    required this.progress,
    required this.onTap,
  });

  final Album album;
  final bool inAll;
  final _CellEnv env;
  final Animation<double> progress;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final strings = LibraryStrings.of(context);
    final kindTag = releaseKindTag(DetailStrings.of(context), album.releaseType);
    final hasEndMarks = album.version != null || album.isExplicit || (kindTag != null && !inAll);
    final artist = album.artist?.trim();
    // The name alone: the kind, the version and the "E" are marks of their own.
    final name = ReleaseMarks.nameWithoutKindSuffix(albumTitleWithoutVersion(album.name, album.version), album.releaseType);
    return LibraryMorphCell(
      progress: progress,
      list: env.list,
      gridWidth: env.gridWidth,
      rowWidth: env.rowWidth,
      semanticsLabel: name,
      onTap: onTap,
      onLongPress: DesktopShellScope.of(context)
          ? () => openDesktopItemMenu(
              context,
              DesktopMenuItem(
                kind: DesktopItemKind.album,
                id: album.id,
                title: album.name,
                subtitle: artist,
                cover: album.coverArt,
                artistId: album.artistId,
                onOpen: onTap,
              ),
            )
          : null,
      artwork: BackdropCover(
        cover: album.coverArt,
        kind: HomeCardKind.album,
        size: env.gridWidth,
        requestSize: libraryCoverRequestSize,
        version: album.version,
        explicit: album.isExplicit,
        kindTag: kindTag,
        pressMorph: false,
        bandOpacity: progress.drive(_OneMinus()),
      ),
      title: _CellText(name, title: true),
      gridSubtitle: artist == null || artist.isEmpty ? null : _CellText(artist),
      listSubtitle: inAll
          ? _KindLine(kind: kindTag ?? strings.kindAlbum, creator: artist)
          : artist == null || artist.isEmpty
          ? null
          : _CellText(artist),
      trailing: hasEndMarks
          ? RowEndBadges(
              version: album.version,
              explicit: album.isExplicit,
              // All's line already names the kind.
              kind: inAll ? null : kindTag,
            )
          : null,
    );
  }
}

/// Home's playlist shape behind the cover (Recents' playlists).
class _PlaylistCell extends ConsumerWidget {
  const _PlaylistCell({
    required this.playlist,
    required this.inAll,
    required this.env,
    required this.progress,
    required this.onTap,
  });

  final Playlist playlist;
  final bool inAll;
  final _CellEnv env;
  final Animation<double> progress;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final strings = LibraryStrings.of(context);
    final owner = playlist.owner?.trim();
    final hasOwner = owner != null && owner.isNotEmpty;
    final p = playlist;
    final meta = <MetaGroup>[
      if (hasOwner) MetaPlain(owner),
      if (p.songCount != null) MetaStat('${p.songCount}', strings.playlistTrackUnit(p.songCount!)),
      if ((p.durationSec ?? 0) > 0)
        durationMetaGroup(p.durationSec!, hourUnit: strings.durationHourUnit, minuteUnit: strings.durationMinuteUnit),
    ];
    return LibraryMorphCell(
      progress: progress,
      list: env.list,
      gridWidth: env.gridWidth,
      rowWidth: env.rowWidth,
      semanticsLabel: playlist.name,
      onTap: onTap,
      onLongPress: DesktopShellScope.of(context)
          ? () => openDesktopItemMenu(
              context,
              DesktopMenuItem(
                kind: DesktopItemKind.playlist,
                id: playlist.id,
                title: playlist.name,
                subtitle: hasOwner ? owner : null,
                cover: playlistHeroCover(playlist),
                onOpen: onTap,
              ),
            )
          : null,
      artwork: BackdropCover(
        cover: playlistHeroCover(playlist),
        kind: HomeCardKind.playlist,
        letterName: playlist.name,
        size: env.gridWidth,
        requestSize: libraryCoverRequestSize,
        pressMorph: false,
      ),
      title: _CellText(playlist.name, title: true),
      gridSubtitle: _CellText(hasOwner ? owner : strings.playlistFallback),
      listSubtitle: inAll
          ? _KindLine(kind: strings.playlistFallback, creator: owner)
          : SeamFade(
              fontSize: Theme.of(context).textTheme.bodySmall?.fontSize ?? 12,
              child: MetaLine(groups: meta.isEmpty ? [MetaPlain(strings.playlistFallback)] : meta),
            ),
    );
  }
}

/// Home's song circle behind the cover. The song playing now says so: its title in the accent, the
/// equalizer before it. A long press opens the song's sheet.
class _SongCell extends ConsumerWidget {
  const _SongCell({required this.track, required this.env, required this.progress, required this.onTap});

  final Track track;
  final _CellEnv env;
  final Animation<double> progress;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final text = theme.textTheme;
    final play = ref.watch(trackPlayStateProvider(track.id));
    final cover = track.coverArt ?? (track.albumId == null ? null : CoverSourceRelative(track.albumId!.rawId));
    final title = track.title ?? '';
    final artist = track.artist?.trim() ?? '';
    final album = track.album?.trim() ?? '';
    final duration = formatTrackDuration(track.durationSec);
    return LibraryMorphCell(
      progress: progress,
      list: env.list,
      gridWidth: env.gridWidth,
      rowWidth: env.rowWidth,
      semanticsLabel: title,
      onTap: () {
        YoinHaptics.contextClick();
        onTap();
      },
      onLongPress: () => openTrackMenu(context, track),
      artwork: BackdropCover(
        cover: cover,
        kind: HomeCardKind.song,
        size: env.gridWidth,
        requestSize: libraryCoverRequestSize,
        pressMorph: false,
        songId: track.id,
      ),
      title: SeamFade(
        fontSize: text.titleSmall?.fontSize ?? 14,
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            HorizontalSpringReveal(
              visible: play.current,
              child: Padding(
                padding: const EdgeInsetsDirectional.only(end: 6),
                child: EqualizerGlyph(playing: play.playing, semanticsLabel: LibraryStrings.of(context).cdNowPlaying),
              ),
            ),
            Flexible(
              child: SpringColorBuilder(
                color: play.current ? colors.primary : colors.onSurface,
                builder: (color) => Text(
                  title,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  softWrap: false,
                  style: text.titleSmall?.copyWith(color: color),
                ),
              ),
            ),
            if (track.isExplicit)
              Padding(
                padding: const EdgeInsetsDirectional.only(start: ReleaseMarks.gapDp),
                child: ExplicitBadge(textStyle: text.titleSmall),
              ),
          ],
        ),
      ),
      gridSubtitle: artist.isEmpty ? null : _CellText(artist),
      listSubtitle: artist.isEmpty && album.isEmpty
          ? null
          : SeamFade(
              fontSize: text.bodySmall?.fontSize ?? 12,
              child: MetaLine(
                overflow: MetaOverflow.share,
                groups: [if (artist.isNotEmpty) MetaPlain(artist), if (album.isNotEmpty) MetaMuted(album)],
              ),
            ),
      trailing: duration.isEmpty
          ? null
          : SeamFade(
              fontSize: text.labelLarge?.fontSize ?? 14,
              child: Text(
                duration,
                style: text.labelLarge?.copyWith(
                  color: colors.onSurfaceVariant,
                  fontFeatures: const [FontFeature.tabularFigures()],
                ),
              ),
            ),
    );
  }
}
