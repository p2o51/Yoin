/// Memories (ShellOverlayUp): the album-first journal pulled down from Home
/// (Android ui/memories MemoriesScreen + showcase/MemoriesShowcase,
/// MemoriesGestures, MemoriesMorph, MemoriesTopBar).
///
/// Two controllers and nothing else moves the page: the outer q
/// ([MemoriesRevealController], the retreat to Home) and the inner p
/// ([MemoriesDiaryController], card ⇄ diary). Every vertical drag is handed
/// to exactly one of them when it starts:
///  · top bar, up → q on the bar rule (56 dp / 450 dp/s); down with the
///    diary open → p, the diary's handle (1:1);
///  · card body, up → q on the body rule (112 dp / 600 dp/s); down → p's
///    rubber band below the card (0.3×, −90 dp), capped at the card;
///  · diary body → its own scroll; a pull past the top feeds p (the first
///    24 dp at half speed); a new upward drag that starts at the end is q.
/// Horizontal drags page the deck (from the bar too). HarmonyOS back has no
/// progress: it commits through the same controllers (title edit → card,
/// diary → card, card → Home). While a title is being edited no drag pages
/// the deck or moves q / p.
///
/// p drives the card ⇄ diary morph ([MemoriesDiaryDeck], memories_morph.dart):
/// whichever input moved p — the bar handle, the diary's pull, a button or
/// back — the same flight scrubs, forward or back.
library;

import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/foundation.dart';
import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'package:flutter/physics.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../data/model/model.dart';
import '../detail/detail_routes.dart';
import '../nowplaying/haptics.dart';
import '../nowplaying/player_snapshot.dart';
import '../playback/playback_context.dart';
import '../playback/playback_controller.dart';
import '../playback/playhead.dart';
import '../theme/motion.dart';
import '../theme/theme.dart';
import '../theme/tokens.dart';
import '../ui/component/cover_art.dart';
import '../ui/component/doodle/empty_doodles.dart';
import '../ui/component/meta_line.dart';
import '../ui/component/spring_cross_fade.dart';
import 'copy/memory_copy.dart';
import 'memories_layout.dart';
import 'memories_morph.dart';
import 'memories_motion.dart';
import 'memories_reveal_scope.dart';
import 'memories_strings.dart';
import 'memories_ui_state.dart';
import 'other_profiles.dart';
import 'memories_view_model.dart';
import 'memory_card_face.dart';
import 'memory_diary.dart';
import 'emblem/groove_tilt.dart';
import 'memory_emblem_slot.dart';
import 'memories_aurora.dart';
import 'memory_palettes.dart';
import 'memory_spread.dart';
import 'memory_title_editor.dart';
import 'palette/memory_palette.dart';
import '../app/providers.dart';
import '../theme/playback_theme.dart';
import '../platform/sensors/motion_sensors.dart';

/// The host's pose for Memories: the page rides q up and out
/// (translationY = −q·H, its only displacement), or under reduced motion
/// fades in place (alpha 1 − q). Unmounted while closed, so every opening
/// awards its emblems again.
class MemoriesLayer extends ConsumerWidget {
  const MemoriesLayer({super.key, required this.reveal});

  final MemoriesRevealController reveal;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final reduced = MediaQuery.disableAnimationsOf(context);
    reveal.reducedMotion = reduced;
    return AnimatedBuilder(
      animation: reveal,
      builder: (context, child) {
        if (!reveal.isVisible && reveal.settleTarget != 0) return const SizedBox.shrink();
        final q = reveal.fraction;
        return LayoutBuilder(
          builder: (context, c) => reduced
              ? Opacity(opacity: (1 - q).clamp(0.0, 1.0), child: child)
              : Transform.translate(offset: Offset(0, -q * c.maxHeight), child: child),
        );
      },
      child: MemoriesSurface(reveal: reveal),
    );
  }
}

/// Home behind Memories: scale 0.94 / alpha 0.5 under the open deck, up to
/// 1 / 1 as Memories retreats, scaled from its top centre; reduced motion
/// keeps the alpha only.
class MemoriesHomeBehind extends StatelessWidget {
  const MemoriesHomeBehind({super.key, required this.reveal, required this.child});

  final MemoriesRevealController reveal;
  final Widget child;

  @override
  Widget build(BuildContext context) {
    final reduced = MediaQuery.disableAnimationsOf(context);
    return AnimatedBuilder(
      animation: reveal,
      child: child,
      builder: (context, child) {
        // One tree shape whatever q is: Home's state (scroll, the pull in progress) never rebuilds.
        final q = reveal.fraction.clamp(0.0, 1.0);
        final alpha = MemoriesTokens.homeBehindAlpha + (1 - MemoriesTokens.homeBehindAlpha) * q;
        final scale = reduced ? 1.0 : MemoriesTokens.homeBehindScale + (1 - MemoriesTokens.homeBehindScale) * q;
        // Open (or heading open), Memories covers Home: readers skip what lies under it.
        return ExcludeSemantics(
          excluding: reveal.ownsBack,
          child: Opacity(
            opacity: alpha,
            child: Transform.scale(scale: scale, alignment: Alignment.topCenter, child: child),
          ),
        );
      },
    );
  }
}

class MemoriesSurface extends ConsumerStatefulWidget {
  const MemoriesSurface({super.key, required this.reveal});

  final MemoriesRevealController reveal;

  @override
  ConsumerState<MemoriesSurface> createState() => _MemoriesSurfaceState();
}

enum _Route { dismissBar, dismissBody, cardBand, diaryHandle, diaryPull, diaryEndDismiss }

class _MemoriesSurfaceState extends ConsumerState<MemoriesSurface> with TickerProviderStateMixin {
  late final MemoriesDiaryController _p = MemoriesDiaryController(vsync: this);
  late final MemoriesDiaryDeck _morph = MemoriesDiaryDeck(diary: _p, vsync: this);
  PageController? _pages;
  final Map<int, ScrollController> _scrolls = {};
  final MemoryAwards _awards = MemoryAwards();

  /// The deck's tilt sensor (Android rememberGrooveTilt), read by the resting card's emblem only.
  late final GrooveTiltController _tilt = GrooveTiltController(sensors: ref.read(motionSensorsProvider), vsync: this);
  late final MemoryPalettes _palettes = MemoryPalettes(vsync: this);
  late final MemoriesRevealHandle _handle = ref.read(memoriesRevealHandleProvider);
  final MemoryTitleEditor _titles = MemoryTitleEditor();

  /// The deck is (partly) on screen: the aurora paints (Android auroraVisible, q < 0.999).
  late final ValueNotifier<bool> _auroraVisible = ValueNotifier(
    widget.reveal.fraction < MemoriesAuroraTokens.hiddenReveal,
  );
  late final MemoryTitleEditing _titleEditing = MemoryTitleEditing(
    editor: _titles,
    onSave: (memory, title) => ref.read(memoriesViewModelProvider.notifier).saveTitle(memory, title),
    onRestore: (memory) => ref.read(memoriesViewModelProvider.notifier).restoreTitle(memory),
  );

  /// The container's height when a title edit began: the keyboard shrinks the
  /// page while it is up, and the tier must not change under the field.
  double? _heightAtEdit;

  _Route? _route;
  double _height = 800;
  bool _reduced = false;
  int _settledPage = 0;

  // Raw pointer bookkeeping for the diary routes (the scroll owns the drag
  // until a pull past its edge hands it over).
  int? _pointer;
  bool _scrolledAtDown = false;
  bool _atEndAtDown = false;
  final VelocityTracker _diaryVelocity = VelocityTracker.withKind(PointerDeviceKind.touch);
  Drag? _barPageDrag;

  @override
  void initState() {
    super.initState();
    _handle.deckBack = _back;
    _awards.tilt = _tilt;
    _p.addListener(_onDiary);
    _titles.addListener(_onTitles);
    widget.reveal.addListener(_onReveal);
    scheduleMicrotask(() {
      if (!mounted) return;
      final focus = _handle.pendingFocus;
      _handle.pendingFocus = null;
      ref.read(memoriesViewModelProvider.notifier).ensureLoaded(focus: focus);
    });
  }

  @override
  void dispose() {
    if (identical(_handle.deckBack, _back)) _handle.deckBack = null;
    widget.reveal.removeListener(_onReveal);
    _p.removeListener(_onDiary);
    _morph.dispose();
    _p.dispose();
    _titles.removeListener(_onTitles);
    _titles.dispose();
    _auroraVisible.dispose();
    _pages?.dispose();
    for (final s in _scrolls.values) {
      s.dispose();
    }
    _awards.tilt = null;
    _awards.dispose();
    _tilt.dispose();
    _palettes.dispose();
    super.dispose();
  }

  /// The container is a spread: no diary state, back has one level.
  bool _spread = false;

  @visibleForTesting
  MemoriesDiaryController get debugDiary => _p;

  @visibleForTesting
  MemoriesDiaryDeck get debugMorph => _morph;

  void _onTitles() {
    if (!_titles.isEditing) FocusManager.instance.primaryFocus?.unfocus();
    if (mounted) setState(() {});
  }

  void _back() {
    // The TitleEdit level: back cancels an open title first.
    if (_titles.isEditing) {
      _titles.end();
    } else if (!_spread && _p.isDiaryLevel) {
      _p.close();
    } else {
      widget.reveal.close();
    }
  }

  void _onReveal() {
    _awards.revealChanged(widget.reveal.fraction, settling: widget.reveal.isSettling);
    // Flips once per opening / closing, not per frame.
    _auroraVisible.value = widget.reveal.fraction < MemoriesAuroraTokens.hiddenReveal;
  }

  // The diary's text returns to its top, unseen, once the card is back: the deck does it (frozen collapse).
  void _onDiary() => _awards.diaryChanged(_p.fraction);

  ScrollController _scrollFor(int index) => _scrolls.putIfAbsent(index, ScrollController.new);

  PageController _pagesFor(int initial) {
    final pages = _pages ??= PageController(initialPage: initial)..addListener(_onPage);
    _morph.pages = pages;
    return pages;
  }

  void _onPage() {
    final page = _pages?.page;
    if (page == null) return;
    final rounded = page.round();
    if ((page - rounded).abs() < 0.001 && rounded != _settledPage) {
      // Leaving a page: its diary scroll starts from the top next time.
      final old = _scrolls[_settledPage];
      if (old != null && old.hasClients) old.jumpTo(0);
      _settledPage = rounded;
      ref.read(memoriesViewModelProvider.notifier).setCurrentPage(rounded);
    }
    _awards.pageChanged(page);
  }

  // ---------------------------------------------------------------- vertical router

  void _verticalStart(bool bar) {
    _route = null;
    _held = _titles.isEditing;
    _barZone = bar;
    _awards.dragStarted();
  }

  bool _barZone = false;

  /// A drag that began while a title was open moves nothing.
  bool _held = false;

  void _verticalUpdate(DragUpdateDetails d) {
    if (_held) return;
    final dy = d.delta.dy;
    if (_route == null) {
      if (dy == 0) return;
      final diaryLevel = !_spread && _p.isDiaryLevel;
      if (_spread) {
        // A spread has no diary state: every vertical drag on the left page or the bar is Home's.
        _route = _barZone ? _Route.dismissBar : _Route.dismissBody;
      } else if (_barZone) {
        _route = diaryLevel && dy > 0 ? _Route.diaryHandle : _Route.dismissBar;
      } else {
        _route = dy < 0 ? _Route.dismissBody : _Route.cardBand;
      }
      if (_route == _Route.diaryHandle) _p.startPull();
      if (_route == _Route.cardBand) _p.startPull(ceiling: 0);
    }
    _routeDelta(dy);
  }

  void _routeDelta(double dy) {
    switch (_route) {
      case _Route.dismissBar || _Route.dismissBody || _Route.diaryEndDismiss:
        widget.reveal.dragBy(dy, _height);
      case _Route.cardBand || _Route.diaryHandle || _Route.diaryPull:
        _p.pullBy(dy);
      case null:
        break;
    }
  }

  void _verticalEnd(double velocityY) {
    final route = _route;
    _route = null;
    _awards.dragEnded();
    switch (route) {
      case _Route.dismissBar:
        _commitIfClosing(widget.reveal.settleDismiss(velocityY, _height, DismissRule.bar.afterSlop(kTouchSlop)));
      case _Route.dismissBody || _Route.diaryEndDismiss:
        _commitIfClosing(widget.reveal.settleDismiss(velocityY, _height, DismissRule.body.afterSlop(kTouchSlop)));
      case _Route.cardBand || _Route.diaryHandle || _Route.diaryPull:
        _p.releasePull(velocityY);
      case null:
        break;
    }
  }

  void _commitIfClosing(Future<double> settle) {
    if (widget.reveal.settleTarget == 1) YoinHaptics.confirm();
    unawaited(settle);
  }

  // ---------------------------------------------------------------- diary raw routes

  void _diaryDown(PointerDownEvent e, int page) {
    if (_pointer != null || _titles.isEditing) return;
    _pointer = e.pointer;
    _diaryVelocity.addPosition(e.timeStamp, e.position);
    final s = _scrolls[page];
    final pos = s != null && s.hasClients ? s.position : null;
    _scrolledAtDown = (pos?.pixels ?? 0) > 0.5;
    _atEndAtDown =
        pos != null && (_spread || (_p.fraction >= 0.99 && !_p.isSettling)) && pos.pixels >= pos.maxScrollExtent - 0.5;
    _awards.dragStarted();
  }

  void _diaryMove(PointerMoveEvent e) {
    if (e.pointer != _pointer) return;
    _diaryVelocity.addPosition(e.timeStamp, e.position);
    if (_route == _Route.diaryPull || _route == _Route.diaryEndDismiss) _routeDelta(e.delta.dy);
  }

  void _diaryUp(PointerEvent e) {
    if (e.pointer != _pointer) return;
    _pointer = null;
    final v = _diaryVelocity.getVelocity().pixelsPerSecond.dy;
    if (_route == _Route.diaryPull || _route == _Route.diaryEndDismiss) {
      _verticalEnd(v);
    } else {
      _awards.dragEnded();
    }
  }

  /// The diary's scroll ran past an edge under the finger: past the top
  /// hands the drag to p, past the end (a drag that started there) to q.
  bool _diaryOverscroll(OverscrollNotification n, ScrollController scroll) {
    if (n.dragDetails == null || _route != null || _pointer == null) return false;
    if (n.overscroll < 0 && _spread) return false;
    if (n.overscroll < 0) {
      _route = _Route.diaryPull;
      _p.startPull(banded: true, fromScrolled: _scrolledAtDown);
    } else if (n.overscroll > 0 && _atEndAtDown) {
      _route = _Route.diaryEndDismiss;
    } else {
      return false;
    }
    // The scroll lets go of this drag; the raw pointer carries it from here.
    scroll.jumpTo(scroll.offset);
    _routeDelta(-n.overscroll);
    return true;
  }

  // ---------------------------------------------------------------- actions

  /// Go to album. Another account's memory: its album is that account's, so
  /// Yoin switches there first (the deck keeps the card in view across the
  /// switch) and opens the album once the account is in use; the first time,
  /// the one-off notice asks before switching (Android rememberMemoryAlbumOpen).
  void _openAlbum(MemoryEntry memory) {
    final owner = memory.otherProfile;
    if (owner == null) {
      DetailRoutes.openAlbum(context, memory.albumId);
      return;
    }
    final container = ProviderScope.containerOf(context, listen: false);
    requestAccountSwitch(
      context,
      owner: owner,
      // The album's own name, as Android's notice says it (not the memory's title).
      subject: memory.albumName,
      purpose: AccountSwitchPurpose.openAlbum,
      proceed: () => switchAccountThen(
        container,
        owner.id,
        provider: memory.albumId.provider,
        onLanded: (_) {
          if (mounted) DetailRoutes.openAlbum(context, memory.albumId);
        },
      ),
    );
  }

  AlbumPlaybackContext _context(MemoryEntry m) =>
      AlbumPlaybackContext(albumId: m.albumId, name: m.albumName, artist: m.artistName, cover: m.coverArt);

  void _playTrack(MemoryEntry m, MemoryTrack t) {
    YoinHaptics.click();
    _play(m, t, startPositionMs: 0);
  }

  void _playNote(MemoryEntry m, MemoryTrack t, MemoryWriting note) {
    YoinHaptics.click();
    _play(m, t, startPositionMs: note.positionMs ?? 0);
  }

  /// Plays [t] in [m]'s queue. Another account's track: switch there (as
  /// Home's other-accounts shelf does), then play once its source is up.
  void _play(MemoryEntry m, MemoryTrack t, {required int startPositionMs}) {
    final container = ProviderScope.containerOf(context, listen: false);
    Future<void> play() => container
        .read(playbackControllerProvider.notifier)
        .playTracks(
          m.playbackSongs,
          startIndex: t.playbackIndex,
          context: _context(m),
          startPositionMs: startPositionMs,
        );
    final owner = m.otherProfile;
    if (owner == null) {
      play();
      return;
    }
    requestAccountSwitch(
      context,
      owner: owner,
      subject: t.title.isEmpty ? m.albumName : t.title,
      purpose: AccountSwitchPurpose.play,
      proceed: () => switchAccountThen(container, owner.id, provider: t.trackId.provider, onLanded: (_) => play()),
    );
  }

  // ---------------------------------------------------------------- build

  @override
  Widget build(BuildContext context) {
    _reduced = MediaQuery.disableAnimationsOf(context);
    _p.reducedMotion = _reduced;
    _morph.reduced = _reduced;
    _awards.reducedMotion = _reduced;
    final state = ref.watch(memoriesViewModelProvider);
    final colors = Theme.of(context).colorScheme;
    final dark = Theme.of(context).brightness == Brightness.dark;
    final top = MediaQuery.paddingOf(context).top;
    return LayoutBuilder(
      builder: (context, c) {
        _height = c.maxHeight;
        if (_titles.isEditing) {
          _heightAtEdit ??= c.maxHeight;
        } else {
          _heightAtEdit = null;
        }
        final layoutHeight = _heightAtEdit ?? c.maxHeight;
        final layout = memoriesLayoutFor(c.maxWidth, layoutHeight);
        _spread = layout.isSpread;
        final memories = state is MemoriesContent ? state.memories : const <MemoryEntry>[];
        _awards.sync(memories);
        _morph.retain([for (final m in memories) m.sessionId]);
        final source = ref.watch(activeSourceProvider).value;
        final fallback = MemoryPalette.fallback(colors.primary);
        for (final m in memories) {
          final cover = m.coverArt;
          _palettes.request(
            m,
            cover == null ? null : source?.resolveCoverUrl(cover, size: NetworkCoverColorLoader.decodeSize),
            fallback,
          );
        }
        if (state is MemoriesContent) {
          final pages = _pagesFor(state.currentPage);
          if (!pages.hasClients) _settledPage = state.currentPage;
        }
        return MemoryPaletteScope(
          palettes: _palettes,
          child: Material(
            color: colors.surface,
            child: Stack(
              fit: StackFit.expand,
              children: [
                if (memories.isNotEmpty)
                  Positioned.fill(
                    child: _DeckAurora(memories: memories, pages: _pages!, dark: dark, visible: _auroraVisible),
                  ),
                switch (state) {
                  MemoriesContent() => _heldOverKeyboard(
                    context,
                    _deck(context, state, layout, top, dark),
                    c.maxHeight,
                  ),
                  _ => GestureDetector(
                    behavior: HitTestBehavior.opaque,
                    onVerticalDragStart: (_) => _verticalStart(false),
                    onVerticalDragUpdate: (d) {
                      _route ??= _Route.dismissBody;
                      _routeDelta(d.delta.dy);
                    },
                    onVerticalDragEnd: (d) => _verticalEnd(d.velocity.pixelsPerSecond.dy),
                    // Nothing kept yet: the blank polaroid, waiting; couldn't load: the cut cable. Each
                    // over the empty and error pages' one quiet line (MemoriesEmptyState / MemoriesErrorState).
                    child: Padding(
                      padding: MediaQuery.paddingOf(
                        context,
                      ).add(const EdgeInsets.symmetric(horizontal: DoodleTokens.linePaddingH)),
                      child: SpringCrossFade(
                        childKey: state.runtimeType,
                        child: switch (state) {
                          MemoriesEmpty() => EmptyDoodleColumn(
                            doodle: EmptyDoodle.memories,
                            reserve: DoodleTokens.oneLineReserve,
                            child: EmptyStateLine(MemoriesStrings.of(context).emptyTitle),
                          ),
                          MemoriesError() => EmptyDoodleColumn(
                            doodle: EmptyDoodle.offline,
                            reserve: DoodleTokens.memoriesErrorReserve,
                            child: EmptyStateLine(MemoriesStrings.of(context).errorLoad),
                          ),
                          _ => const SizedBox.expand(),
                        },
                      ),
                    ),
                  ),
                },
                Positioned(
                  left: 0,
                  right: 0,
                  top: 0,
                  height: top + MemoriesTokens.barHeight,
                  child: _TopBar(
                    memories: memories,
                    pages: _pages,
                    diary: _p,
                    deck: _morph,
                    spread: layout.isSpread,
                    layout: layout,
                    dark: dark,
                    statusTop: top,
                    reducedMotion: _reduced,
                    onHome: () {
                      YoinHaptics.click();
                      widget.reveal.close();
                    },
                    onCloseDiary: () {
                      YoinHaptics.click();
                      _p.close();
                    },
                    onPage: (i) => _pages?.animateToPageSpring(i, _reduced),
                    onVerticalStart: () => _verticalStart(true),
                    onVerticalUpdate: _verticalUpdate,
                    onVerticalEnd: _verticalEnd,
                    onHorizontalStart: (d) =>
                        _barPageDrag = _titles.isEditing ? null : _pages?.position.drag(d, () => _barPageDrag = null),
                    onHorizontalUpdate: (d) => _barPageDrag?.update(d),
                    onHorizontalEnd: (d) {
                      _barPageDrag?.end(d);
                      _barPageDrag = null;
                    },
                  ),
                ),
              ],
            ),
          ),
        );
      },
    );
  }

  /// While a title is edited the keyboard shrinks the page; the deck keeps
  /// the height it had (Android's card isn't resized by the IME, it rises
  /// over it) and is told the keyboard's room as its bottom inset, so the
  /// card lifts its whole face — Cancel and Save included, laid out and
  /// tappable — above the keyboard instead of squeezing under it.
  Widget _heldOverKeyboard(BuildContext context, Widget deck, double height) {
    // One tree shape either way: the deck's PageView must never remount (its controller would attach twice).
    var held = _heightAtEdit ?? height;
    // The diary scrolls: its own field scrolls clear of the keyboard as the page shrinks.
    if (held < height || (!_spread && _p.fraction >= 0.5)) held = height;
    final media = MediaQuery.of(context);
    final covered = held - height;
    return ClipRect(
      child: OverflowBox(
        alignment: Alignment.topCenter,
        minHeight: held,
        maxHeight: held,
        child: MediaQuery(
          data: media.copyWith(
            viewInsets: media.viewInsets.copyWith(bottom: math.max(media.viewInsets.bottom, covered)),
          ),
          child: deck,
        ),
      ),
    );
  }

  Widget _deck(BuildContext context, MemoriesContent state, MemoriesLayout layout, double top, bool dark) {
    final pages = _pagesFor(state.currentPage);
    final spreadFit = layout.isSpread
        ? fitSpreadDeck(
            state.memories,
            layout,
            (_heightAtEdit ?? _height) - top - MemoriesTokens.barHeight,
            navBottom: MediaQuery.paddingOf(context).bottom,
          )
        : null;
    // A desktop window pages the deck by mouse and trackpad drags too (a deck is flipped, not scrolled).
    return ScrollConfiguration(
      behavior: ScrollConfiguration.of(context).copyWith(dragDevices: PointerDeviceKind.values.toSet()),
      child: PageView.builder(
        controller: pages,
        itemCount: state.memories.length,
        // A title being edited holds the deck still.
        physics: _titles.isEditing
            ? const NeverScrollableScrollPhysics()
            : const PageScrollPhysics(parent: ClampingScrollPhysics()),
        itemBuilder: (context, index) {
          final memory = state.memories[index];
          return _MemoryPage(
            key: ValueKey(memory.sessionId),
            memory: memory,
            index: index,
            count: state.memories.length,
            pages: pages,
            layout: layout,
            spreadFit: spreadFit,
            statusTop: top,
            dark: dark,
            morph: _morph.morphFor(memory.sessionId, index),
            phase: _morph.phase,
            scroll: _scrollFor(index),
            awards: _awards,
            reducedMotion: _reduced,
            onCardVerticalStart: () => _verticalStart(false),
            onCardVerticalUpdate: _verticalUpdate,
            onCardVerticalEnd: _verticalEnd,
            onDiaryDown: (e) => _diaryDown(e, index),
            onDiaryMove: _diaryMove,
            onDiaryUp: _diaryUp,
            onDiaryOverscroll: (n) => _diaryOverscroll(n, _scrollFor(index)),
            onOpenDiary: () {
              _awards.diaryOpening(memory);
              _p.open();
            },
            onOpenAlbum: () => _openAlbum(memory),
            onPlayTrack: (t) => _playTrack(memory, t),
            onPlayNote: (t, n) => _playNote(memory, t, n),
            onSaveReview: (text) => ref.read(memoriesViewModelProvider.notifier).saveReview(memory, text),
            // Another account's memory is read-only here: its title isn't edited.
            titleEditing: memory.isFromOtherProfile ? null : _titleEditing,
            current: index == state.currentPage,
          );
        },
      ),
    );
  }
}

extension on PageController {
  void animateToPageSpring(int page, bool reduced) {
    if (!hasClients) return;
    if (reduced) {
      jumpToPage(page);
      return;
    }
    final target = page * position.viewportDimension;
    final sim = SpringSimulation(YoinSprings.defaultSpatial, position.pixels, target, 0);
    // A one-off spring ride on the page's own position (no tween).
    final ctrl = AnimationController.unbounded(vsync: position.context.vsync, value: position.pixels);
    ctrl.addListener(() => position.jumpTo(ctrl.value));
    ctrl.animateWith(sim).whenCompleteOrCancel(ctrl.dispose);
  }
}

/// The deck's ground: the surface, with the aurora in the cards' palettes
/// over it, turned and re-tinted by the deck's position (DeckAurora).
class _DeckAurora extends StatelessWidget {
  const _DeckAurora({required this.memories, required this.pages, required this.dark, required this.visible});

  final List<MemoryEntry> memories;
  final PageController pages;
  final bool dark;
  final ValueListenable<bool> visible;

  double _position() => pages.hasClients && pages.position.haveDimensions
      ? (pages.page ?? pages.initialPage.toDouble())
      : pages.initialPage.toDouble();

  @override
  Widget build(BuildContext context) {
    // Rebuilt when a cover's palette lands (MemoryPaletteScope); the pager only repaints it.
    final palettes = [for (final m in memories) memoryPaletteFor(context, m)];
    final ground = Theme.of(context).colorScheme.surface;
    return ValueListenableBuilder<bool>(
      valueListenable: visible,
      builder: (context, shown, _) => MemoriesAurora(
        palettes: palettes,
        position: _position,
        repaint: pages,
        visible: shown,
        dark: dark,
        ground: ground,
      ),
    );
  }
}

class _MemoryPage extends ConsumerWidget {
  const _MemoryPage({
    super.key,
    required this.memory,
    required this.index,
    required this.count,
    required this.pages,
    required this.layout,
    this.spreadFit,
    required this.statusTop,
    required this.dark,
    required this.morph,
    required this.phase,
    required this.scroll,
    required this.awards,
    required this.reducedMotion,
    required this.onCardVerticalStart,
    required this.onCardVerticalUpdate,
    required this.onCardVerticalEnd,
    required this.onDiaryDown,
    required this.onDiaryMove,
    required this.onDiaryUp,
    required this.onDiaryOverscroll,
    required this.onOpenDiary,
    required this.onOpenAlbum,
    required this.onPlayTrack,
    required this.onPlayNote,
    required this.onSaveReview,
    this.titleEditing,
    this.current = false,
  });

  /// The deck's title editor.
  final MemoryTitleEditing? titleEditing;

  /// This is the page the deck rests on: its titles can open.
  final bool current;

  final MemoryEntry memory;
  final int index;
  final int count;
  final PageController pages;
  final MemoriesLayout layout;

  /// Set: the container is a spread (two pages, no morph).
  final SpreadFit? spreadFit;
  final double statusTop;
  final bool dark;

  /// This page's share of the card ⇄ diary morph.
  final MemoryPageMorph morph;

  /// Which side of p's thresholds the deck is on (the page rebuilds only when it changes).
  final ValueListenable<MemoriesDiaryPhase> phase;
  final ScrollController scroll;
  final MemoryAwards awards;
  final bool reducedMotion;
  final VoidCallback onCardVerticalStart;
  final void Function(DragUpdateDetails) onCardVerticalUpdate;
  final void Function(double velocity) onCardVerticalEnd;
  final void Function(PointerDownEvent) onDiaryDown;
  final void Function(PointerMoveEvent) onDiaryMove;
  final void Function(PointerEvent) onDiaryUp;
  final bool Function(OverscrollNotification) onDiaryOverscroll;
  final VoidCallback onOpenDiary;
  final VoidCallback onOpenAlbum;
  final void Function(MemoryTrack) onPlayTrack;
  final void Function(MemoryTrack, MemoryWriting) onPlayNote;
  final Future<bool> Function(String) onSaveReview;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final strings = MemoriesStrings.of(context);
    final tones = memoryTonesFor(context, memory, dark);
    final barBottom = statusTop + MemoriesTokens.barHeight;
    final now = ref.watch(memoriesClockProvider)();
    final today = ref.watch(memoriesDayOfProvider)(now);
    final playingId = ref.watch(playerSnapshotProvider.select((s) => s.track?.id));
    // The account in use plays: another account's notes never light (Android memoriesPlayhead).
    final playingHere =
        playingId != null && !memory.isFromOtherProfile && memory.diaryTracks.any((t) => t.track.trackId == playingId);
    final litNote = playingHere
        ? ref.watch(playheadProvider.select((h) => memoryLitNoteId(memory, playingId, h.positionMs)))
        : null;

    final fit = spreadFit;
    if (fit != null) {
      return _spreadPage(context, fit, tones, today, playingHere ? playingId : null, litNote, barBottom);
    }
    morph.scroll = scroll;
    return LayoutBuilder(
      builder: (context, c) {
        final colors = Theme.of(context).colorScheme;
        final kind = memory.memoryTitleKind;
        final artist = memory.artistName ?? '';
        final barAlbum = memoriesBarAlbumStyle();
        final barRoom =
            c.maxWidth -
            memoriesBarSlotEnd(layout, count) -
            layout.slotBStart -
            MemoriesTokens.slotBChevronGap -
            MemoriesTokens.slotBChevron;
        morph.spec = MemoryPageMorphSpec(
          titleKind: kind,
          cardTitleFont: memoryCardTitleStyleFor(kind, layout, colors.onSurface).fontSize!,
          diaryTitleFont: memoryDiaryTitleStyle(kind, layout.type, colors.onSurface).fontSize!,
          statusTop: statusTop,
          barCoverStart: layout.barCoverStart,
          slotBStart: layout.slotBStart,
          barTitleWidth: math.min(_textWidth(memory.albumName, barAlbum), math.max(0.0, barRoom)),
          barLines: artist.isNotEmpty || memory.year != null
              ? MemoriesTokens.barAlbumLine + MemoriesTokens.barArtistLine
              : MemoriesTokens.barAlbumLine,
        );
        return ValueListenableBuilder<MemoriesDiaryPhase>(
          valueListenable: phase,
          builder: (context, phase, _) {
            final diaryOpen = phase.open;
            return Stack(
              key: morph.pageKey,
              fit: StackFit.expand,
              children: [
                // The diary lies under the card, composed from the morph's first frame; the card's pieces fly
                // over it into the bar and its head.
                if (phase.composed)
                  Positioned.fill(
                    child: IgnorePointer(
                      ignoring: !diaryOpen,
                      child: ExcludeSemantics(
                        excluding: !diaryOpen,
                        child: MorphLayer(
                          listenable: morph,
                          pose: morph.diaryViewport,
                          child: Listener(
                            onPointerDown: onDiaryDown,
                            onPointerMove: onDiaryMove,
                            onPointerUp: onDiaryUp,
                            onPointerCancel: onDiaryUp,
                            child: NotificationListener<OverscrollIndicatorNotification>(
                              // No stretch at either edge: past the top is p's, past the end is q's.
                              onNotification: (n) {
                                n.disallowIndicator();
                                return false;
                              },
                              child: NotificationListener<OverscrollNotification>(
                                onNotification: onDiaryOverscroll,
                                child: MemoryDiary(
                                  memory: memory,
                                  tones: tones,
                                  layout: layout,
                                  morph: morph,
                                  scroll: scroll,
                                  topInset: barBottom,
                                  emblem: MemoryEmblemSlot(
                                    memory: memory,
                                    size: MemoriesTokens.diaryEmblem,
                                    awards: awards,
                                    diary: true,
                                  ),
                                  today: today,
                                  reducedMotion: reducedMotion,
                                  interactive: diaryOpen,
                                  playingTrackId: playingHere ? playingId : null,
                                  litNoteId: litNote,
                                  onPlayTrack: onPlayTrack,
                                  onPlayNote: onPlayNote,
                                  onOpenAlbum: onOpenAlbum,
                                  onSaveReview: onSaveReview,
                                  titleEditing: titleEditing,
                                  neoDb: true,
                                ),
                              ),
                            ),
                          ),
                        ),
                      ),
                    ),
                  ),
                // The card, over the diary: its cover, title and 96 fly; the rest drops away.
                Positioned(
                  left: 0,
                  right: 0,
                  top: barBottom,
                  bottom: 0,
                  child: IgnorePointer(
                    ignoring: diaryOpen,
                    child: ExcludeSemantics(
                      excluding: diaryOpen,
                      child: GestureDetector(
                        behavior: HitTestBehavior.translucent,
                        onVerticalDragStart: (_) => onCardVerticalStart(),
                        onVerticalDragUpdate: onCardVerticalUpdate,
                        onVerticalDragEnd: (d) => onCardVerticalEnd(d.velocity.pixelsPerSecond.dy),
                        child: Semantics(
                          label: strings.cdPage(index + 1, count, memory.memoryTitle),
                          child: MemoryCardFace(
                            memory: memory,
                            tones: tones,
                            layout: layout,
                            morph: morph,
                            atCard: phase.atCard,
                            emblem: MemoryEmblemSlot(
                              memory: memory,
                              size: layout.seal,
                              awards: awards,
                              diary: false,
                              captionAlpha: morph.captionAlpha,
                            ),
                            onOpenDiary: onOpenDiary,
                            onOpenAlbum: onOpenAlbum,
                            titleEditing: titleEditing,
                            titleEnabled: current && !diaryOpen,
                          ),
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

  Widget _spreadPage(
    BuildContext context,
    SpreadFit fit,
    MemoryPaletteTones tones,
    MemoryDay today,
    MediaId? playing,
    String? litNote,
    double barBottom,
  ) {
    final strings = MemoriesStrings.of(context);
    final goBottom = fit.coverTop + spreadExtent(memory, layout, fit.cover, fit.seal, fit.tightness);
    return Semantics(
      label: strings.paneMemory(memory.memoryTitle),
      child: Stack(
        fit: StackFit.expand,
        children: [
          // Left page: card body.
          Positioned(
            left: 0,
            top: barBottom,
            bottom: 0,
            width: layout.leftPage,
            child: GestureDetector(
              behavior: HitTestBehavior.translucent,
              onVerticalDragStart: (_) => onCardVerticalStart(),
              onVerticalDragUpdate: onCardVerticalUpdate,
              onVerticalDragEnd: (d) => onCardVerticalEnd(d.velocity.pixelsPerSecond.dy),
              child: MemorySpreadExhibit(
                memory: memory,
                tones: tones,
                layout: layout,
                fit: fit,
                emblem: MemoryEmblemSlot(memory: memory, size: fit.seal, awards: awards, diary: false),
                onOpenAlbum: onOpenAlbum,
                titleEditing: titleEditing,
                titleEnabled: current,
              ),
            ),
          ),
          // Right page: the diary from your entry on.
          Positioned(
            left: layout.leftPage,
            right: 0,
            top: barBottom,
            bottom: 0,
            child: Listener(
              onPointerDown: onDiaryDown,
              onPointerMove: onDiaryMove,
              onPointerUp: onDiaryUp,
              onPointerCancel: onDiaryUp,
              child: NotificationListener<OverscrollIndicatorNotification>(
                onNotification: (n) {
                  n.disallowIndicator();
                  return false;
                },
                child: NotificationListener<OverscrollNotification>(
                  onNotification: onDiaryOverscroll,
                  child: MemoryDiary(
                    memory: memory,
                    tones: tones,
                    layout: layout,
                    scroll: scroll,
                    topInset: 0,
                    emblem: const SizedBox.shrink(),
                    today: today,
                    reducedMotion: reducedMotion,
                    interactive: true,
                    playingTrackId: playing,
                    litNoteId: litNote,
                    onPlayTrack: onPlayTrack,
                    onPlayNote: onPlayNote,
                    onOpenAlbum: onOpenAlbum,
                    onSaveReview: onSaveReview,
                    neoDb: true,
                    spread: MemorySpreadRight(
                      coverTop: fit.coverTop,
                      goBottom: goBottom,
                      leadingParagraph: layout.landscape,
                    ),
                  ),
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }
}

/// "Last heard Nov 23" on the bar's one line. Where the words don't fit beside the dots (a phone, another year's date,
/// large type), the day alone, smaller if it has to be: never cut. It is read out whole.
class _LastHeard extends StatelessWidget {
  const _LastHeard({required this.sentence, required this.day, required this.style});

  final String sentence;
  final String day;
  final TextStyle style;

  @override
  Widget build(BuildContext context) => LayoutBuilder(
    builder: (context, constraints) {
      final words = TextPainter(
        text: TextSpan(text: sentence, style: DefaultTextStyle.of(context).style.merge(style)),
        textDirection: Directionality.of(context),
        textScaler: MediaQuery.textScalerOf(context),
        locale: Localizations.maybeLocaleOf(context),
        maxLines: 1,
      )..layout();
      final fits = words.width <= constraints.maxWidth;
      words.dispose();
      if (fits) return Text(sentence, style: style, maxLines: 1);
      return FittedBox(
        fit: BoxFit.scaleDown,
        alignment: AlignmentDirectional.centerStart,
        child: Text(day, style: style, maxLines: 1, semanticsLabel: sentence),
      );
    },
  );
}

/// Where the bar's page slots end, from the right: clear of the page dots.
double memoriesBarSlotEnd(MemoriesLayout layout, int count) {
  final dotsWidth = count <= 1 ? 0.0 : MemoriesTokens.dotBox + (count - 1) * MemoriesTokens.dotPitch;
  return layout.dotsEnd - MemoriesTokens.dotOverhang + dotsWidth + MemoriesTokens.slotClearOfDots;
}

double _textWidth(String text, TextStyle style) {
  final painter = TextPainter(
    text: TextSpan(text: text, style: style),
    textDirection: TextDirection.ltr,
    maxLines: 1,
  )..layout();
  final w = painter.width;
  painter.dispose();
  return w;
}

/// The note the playhead is inside, on the playing song: the latest anchored
/// note at or before [positionMs].
String? memoryLitNoteId(MemoryEntry memory, MediaId? trackId, int positionMs) {
  if (trackId == null) return null;
  String? lit;
  var best = -1;
  for (final group in memory.diaryTracks) {
    if (group.track.trackId != trackId) continue;
    for (final n in group.notes) {
      final at = n.positionMs;
      if (at != null && at <= positionMs && at > best) {
        best = at;
        lit = n.noteId;
      }
    }
  }
  return lit;
}

/// The shared top bar: the "⌃ Home" pill and the page dots, with each
/// page's slots riding its parallax (slot A "Memories / Last heard", slot B
/// the diary's 40 dp cover, album and ⌄). Drags that start here page the
/// deck (horizontal) or go to the router as the bar zone (vertical).
class _TopBar extends ConsumerWidget {
  const _TopBar({
    required this.memories,
    required this.pages,
    required this.diary,
    required this.deck,
    this.spread = false,
    required this.layout,
    required this.dark,
    required this.statusTop,
    required this.reducedMotion,
    required this.onHome,
    required this.onCloseDiary,
    required this.onPage,
    required this.onVerticalStart,
    required this.onVerticalUpdate,
    required this.onVerticalEnd,
    required this.onHorizontalStart,
    required this.onHorizontalUpdate,
    required this.onHorizontalEnd,
  });

  final List<MemoryEntry> memories;
  final PageController? pages;
  final MemoriesDiaryController diary;

  /// The card ⇄ diary morph: a page's bar cover flies with its card's, and the pill follows the current
  /// page's cover flight (fp, which waits in the bar through a frozen collapse).
  final MemoriesDiaryDeck deck;

  /// A spread has no diary state: the bar keeps slot A and the pill its label.
  final bool spread;
  final MemoriesLayout layout;
  final bool dark;
  final double statusTop;
  final bool reducedMotion;
  final VoidCallback onHome;
  final VoidCallback onCloseDiary;
  final void Function(int) onPage;
  final VoidCallback onVerticalStart;
  final void Function(DragUpdateDetails) onVerticalUpdate;
  final void Function(double) onVerticalEnd;
  final void Function(DragStartDetails) onHorizontalStart;
  final void Function(DragUpdateDetails) onHorizontalUpdate;
  final void Function(DragEndDetails) onHorizontalEnd;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final colors = Theme.of(context).colorScheme;
    final strings = MemoriesStrings.of(context);
    final now = ref.watch(memoriesClockProvider)();
    final dayOf = ref.watch(memoriesDayOfProvider);
    final count = memories.length;
    final dotsWidth = count <= 1 ? 0.0 : MemoriesTokens.dotBox + (count - 1) * MemoriesTokens.dotPitch;
    return GestureDetector(
      behavior: HitTestBehavior.opaque,
      onVerticalDragStart: (_) => onVerticalStart(),
      onVerticalDragUpdate: onVerticalUpdate,
      onVerticalDragEnd: (d) => onVerticalEnd(d.velocity.pixelsPerSecond.dy),
      onHorizontalDragStart: pages == null ? null : onHorizontalStart,
      onHorizontalDragUpdate: pages == null ? null : onHorizontalUpdate,
      onHorizontalDragEnd: pages == null ? null : onHorizontalEnd,
      child: AnimatedBuilder(
        animation: Listenable.merge([diary, deck, ?pages]),
        builder: (context, _) {
          final p = spread ? 0.0 : diary.fraction.clamp(0.0, 1.0);
          // The pill makes room for the bar cover, so it follows the cover's flight (Android diaryProgress = fp).
          final fp = spread ? 0.0 : deck.fp;
          final page = pages != null && pages!.hasClients && pages!.position.haveDimensions
              ? (pages!.page ?? 0)
              : (pages?.initialPage.toDouble() ?? 0);
          final width = MediaQuery.sizeOf(context).width;
          final slotEnd = memoriesBarSlotEnd(layout, count);
          // The Home pill: 88 → 36 over the cover's flight, its label first.
          final pillWidth = lerpDouble(
            MemoriesTokens.pillWidth,
            MemoriesTokens.pillWidthDiary,
            smoothstep(0, MemoriesTokens.pillNarrowTo, fp),
          );
          return Padding(
            padding: EdgeInsets.only(top: statusTop),
            child: Stack(
              children: [
                // A page's slots ride the swipe toward the pill: they fade out
                // at its trailing edge, never showing beside or under it.
                Positioned.fill(
                  child: ShaderMask(
                    blendMode: BlendMode.dstIn,
                    shaderCallback: (bounds) {
                      final (a, b) = memoriesBarSlotMaskStops(bounds.width, layout.pillStart + pillWidth);
                      return LinearGradient(
                        colors: const [Color(0x00000000), Color(0x00000000), Color(0xFF000000), Color(0xFF000000)],
                        stops: [0, a, b, 1],
                      ).createShader(bounds);
                    },
                    child: Stack(
                      children: [
                        for (var i = 0; i < count; i++)
                          if ((i - page).abs() < 1.6)
                            _PageSlots(
                              memory: memories[i],
                              morph: spread ? null : deck.morphAt(i),
                              rel: i - page,
                              width: width,
                              p: p,
                              layout: layout,
                              dark: dark,
                              slotEnd: slotEnd,
                              pillEnd: layout.pillStart + pillWidth,
                              reducedMotion: reducedMotion,
                              lastHeard: memories[i].lastHeardAt == null
                                  ? null
                                  : strings.chromeDate(dayOf(memories[i].lastHeardAt!), dayOf(now)),
                              onCloseDiary: onCloseDiary,
                            ),
                      ],
                    ),
                  ),
                ),
                Positioned(
                  left: layout.pillStart,
                  top: (MemoriesTokens.barHeight - MemoriesTokens.pillHeight) / 2,
                  child: Semantics(
                    button: true,
                    label: strings.cdCloseHome,
                    excludeSemantics: true,
                    child: SizedBox(
                      width: pillWidth,
                      height: MemoriesTokens.pillHeight,
                      child: Material(
                        color: colors.surfaceContainerHigh,
                        shape: const StadiumBorder(),
                        clipBehavior: Clip.antiAlias,
                        child: InkWell(
                          onTap: onHome,
                          child: Padding(
                            padding: const EdgeInsetsDirectional.only(start: 9),
                            child: Row(
                              children: [
                                Icon(YoinSymbols.chevronUp, size: 18, color: colors.onSurface),
                                const SizedBox(width: 3),
                                Flexible(
                                  child: Opacity(
                                    opacity: 1 - smoothstep(0, MemoriesTokens.pillLabelFadeTo, fp),
                                    child: Text(
                                      strings.topbarHome,
                                      style: gsf(
                                        14,
                                        weight: 600,
                                        height: 1,
                                        letterSpacing: 0,
                                      ).copyWith(color: colors.onSurface),
                                      maxLines: 1,
                                      softWrap: false,
                                      overflow: TextOverflow.clip,
                                    ),
                                  ),
                                ),
                              ],
                            ),
                          ),
                        ),
                      ),
                    ),
                  ),
                ),
                // Page dots: 32×48 boxes on an 18 dp pitch; a tap lands on the nearest dot.
                if (count > 1)
                  Positioned(
                    right: layout.dotsEnd - MemoriesTokens.dotOverhang,
                    top: (MemoriesTokens.barHeight - MemoriesTokens.hitHeight) / 2,
                    width: dotsWidth,
                    height: MemoriesTokens.hitHeight,
                    child: GestureDetector(
                      behavior: HitTestBehavior.opaque,
                      onTapUp: (d) {
                        YoinHaptics.tick();
                        onPage(
                          nearestDot(d.localPosition.dx, count, MemoriesTokens.dotPitch, MemoriesTokens.dotBox / 2),
                        );
                      },
                      child: CustomPaint(
                        painter: _DotsPainter(
                          count: count,
                          page: page,
                          current: memoryTonesFor(context, memories[page.round().clamp(0, count - 1)], dark).dot,
                          other: colors.onSurfaceVariant.withValues(alpha: 0.38),
                        ),
                      ),
                    ),
                  ),
              ],
            ),
          );
        },
      ),
    );
  }
}

class _DotsPainter extends CustomPainter {
  _DotsPainter({required this.count, required this.page, required this.current, required this.other});

  final int count;
  final double page;
  final Color current;
  final Color other;

  @override
  void paint(Canvas canvas, Size size) {
    for (var i = 0; i < count; i++) {
      final w = (1 - (i - page).abs()).clamp(0.0, 1.0);
      final d = lerpDouble(MemoriesTokens.dotSize, MemoriesTokens.dotSizeCurrent, w);
      final c = Offset(MemoriesTokens.dotBox / 2 + i * MemoriesTokens.dotPitch, size.height / 2);
      canvas.drawCircle(c, d / 2, Paint()..color = Color.lerp(other, current, w)!);
    }
  }

  @override
  bool shouldRepaint(_DotsPainter old) =>
      old.page != page || old.count != count || old.current != current || old.other != other;
}

class _PageSlots extends StatelessWidget {
  const _PageSlots({
    required this.memory,
    this.morph,
    required this.rel,
    required this.width,
    required this.p,
    required this.layout,
    required this.dark,
    required this.slotEnd,
    required this.pillEnd,
    required this.reducedMotion,
    required this.lastHeard,
    required this.onCloseDiary,
  });

  final MemoryEntry memory;

  /// The page's morph: the bar cover is the card cover's twin on its flight. Null: it fades in.
  final MemoryPageMorph? morph;

  /// This page's distance from the deck's position (+ = to the right).
  final double rel;
  final double width;
  final double p;
  final MemoriesLayout layout;
  final bool dark;
  final double slotEnd;

  /// The Home pill's trailing edge right now (it narrows with the diary).
  final double pillEnd;
  final bool reducedMotion;

  /// The day it was last heard, as the bar writes it.
  final String? lastHeard;
  final VoidCallback onCloseDiary;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final strings = MemoriesStrings.of(context);
    final visible = barVisibility(rel);
    if (visible <= 0) return const SizedBox.shrink();
    // The page itself moves −rel·W; the slots add 0.6·W·rel, travelling at 40%.
    final dx = rel * width - barParallax(rel, width);
    // Leaving toward the pill, the slots are gone by the time they reach it.
    final leave = memoriesBarSlotLeave(
      travel: -dx,
      restStart: p > 0.5 ? layout.barCoverStart : layout.slotAStart,
      pillEnd: pillEnd,
    );
    if (leave <= 0) return const SizedBox.shrink();
    final slotA = reducedMotion
        ? 1 - smoothstep(0, MemoriesTokens.reducedSwap, p)
        : 1 - smoothstep(0, MemoriesTokens.slotAFadeTo, p);
    final slotB = reducedMotion
        ? smoothstep(MemoriesTokens.reducedSwap, 1, p)
        : smoothstep(MemoriesTokens.slotBFadeFrom, MemoriesTokens.slotBFadeTo, p);
    final coverAlpha = reducedMotion ? slotB : smoothstep(MemoriesTokens.coverSwapFrom, MemoriesTokens.coverSwapTo, p);
    final morph = this.morph;
    final artist = memory.artistName ?? '';
    final year = memory.year?.toString();
    return Positioned.fill(
      child: Transform.translate(
        offset: Offset(dx, 0),
        child: Opacity(
          opacity: visible * leave,
          child: Stack(
            children: [
              if (slotA > 0.001)
                Positioned(
                  left: layout.slotAStart,
                  right: slotEnd,
                  top: 0,
                  bottom: 0,
                  child: IgnorePointer(
                    child: Opacity(
                      opacity: slotA,
                      child: Transform.translate(
                        offset: Offset(0, reducedMotion ? 0 : -MemoriesTokens.slotALift * p),
                        child: Column(
                          mainAxisAlignment: MainAxisAlignment.center,
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Text(
                              strings.topbarMemories,
                              style: gsf(
                                15,
                                weight: 600,
                                height: 1.25,
                                letterSpacing: 0,
                              ).copyWith(color: colors.onSurface),
                              maxLines: 1,
                              overflow: TextOverflow.clip,
                            ),
                            if (lastHeard case final day?)
                              _LastHeard(
                                sentence: strings.topbarLastHeard(day),
                                day: day,
                                style: gsf(
                                  12,
                                  weight: 500,
                                  height: 1.35,
                                  letterSpacing: 0,
                                ).copyWith(color: colors.onSurfaceVariant),
                              ),
                          ],
                        ),
                      ),
                    ),
                  ),
                ),
              if (p > 0.001) ...[
                // The bar's cover: in flight the card cover's twin (same path, same size), handed over by alpha.
                Positioned(
                  left: layout.barCoverStart,
                  top: (MemoriesTokens.barHeight - MemoriesTokens.barCover) / 2,
                  child: GestureDetector(
                    onTap: p >= 0.5 ? onCloseDiary : null,
                    child: morph == null
                        ? Opacity(
                            opacity: coverAlpha,
                            child: CoverArt(
                              cover: memory.coverArt,
                              size: MemoriesTokens.barCover,
                              radius: MemoriesTokens.coverCornerBar,
                              requestSize: 128,
                            ),
                          )
                        : MorphLayer(
                            listenable: morph,
                            pose: morph.barCover,
                            child: CoverArt(
                              cover: memory.coverArt,
                              size: MemoriesTokens.barCover,
                              // The layer rounds it (the card's corner as it lands, then 4 dp).
                              radius: 0,
                              requestSize: 128,
                            ),
                          ),
                  ),
                ),
                Positioned(
                  left: layout.slotBStart,
                  right: slotEnd,
                  top: 0,
                  bottom: 0,
                  child: Opacity(
                    opacity: slotB,
                    child: Transform.translate(
                      offset: Offset(0, reducedMotion ? 0 : (1 - slotB) * MemoriesTokens.slotBDrop),
                      child: Semantics(
                        button: p >= 0.5,
                        label: strings.cdBarAlbum(memory.albumName, artist.isNotEmpty ? artist : (year ?? '')),
                        hint: strings.cdCloseDiary,
                        excludeSemantics: true,
                        child: GestureDetector(
                          behavior: HitTestBehavior.opaque,
                          onTap: p >= 0.5 ? onCloseDiary : null,
                          child: Row(
                            children: [
                              Expanded(
                                child: Column(
                                  mainAxisAlignment: MainAxisAlignment.center,
                                  crossAxisAlignment: CrossAxisAlignment.start,
                                  children: [
                                    Text(
                                      memory.albumName,
                                      style: memoriesBarAlbumStyle().copyWith(color: colors.onSurface),
                                      maxLines: 1,
                                      overflow: TextOverflow.fade,
                                      softWrap: false,
                                    ),
                                    MetaLine(
                                      style: gsf(13, weight: 500, height: 1.3, letterSpacing: 0),
                                      color: colors.onSurfaceVariant,
                                      overflow: MetaOverflow.share,
                                      groups: [
                                        if (artist.isNotEmpty) MetaPlain(artist),
                                        if (year != null) MetaMuted(year),
                                      ],
                                    ),
                                  ],
                                ),
                              ),
                              const SizedBox(width: MemoriesTokens.slotBChevronGap),
                              Icon(
                                YoinSymbols.chevronDown,
                                size: MemoriesTokens.slotBChevron,
                                color: colors.onSurfaceVariant,
                              ),
                            ],
                          ),
                        ),
                      ),
                    ),
                  ),
                ),
              ],
            ],
          ),
        ),
      ),
    );
  }
}
